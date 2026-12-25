package com.bw.ardenner.invoicemanager;

import com.bw.ardenner.FileState;
import com.bw.ardenner.I18n;
import com.bw.ardenner.FolderWatcher;
import com.bw.ardenner.JsonFile;
import com.bw.ardenner.Log;
import com.bw.ardenner.PdfStandardProfile;
import com.bw.ardenner.Preferences;
import com.bw.ardenner.SafeFile;
import com.bw.ardenner.SignatureCheck;
import com.bw.ardenner.Trust;
import com.bw.ardenner.invoice.InvoiceData;
import com.bw.ardenner.invoice.InvoiceEntry;
import com.bw.ardenner.invoice.InvoiceFiles;
import com.bw.ardenner.invoice.InvoiceScan;
import com.bw.ardenner.invoice.Party;
import com.bw.ardenner.invoice.Role;
import com.bw.ardenner.letter.LetterData;
import com.bw.ardenner.letter.LetterFiles;
import com.bw.ardenner.template.TemplateFile;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.fasterxml.jackson.databind.node.ObjectNode;

import java.io.IOException;
import java.math.BigDecimal;
import java.net.InetAddress;
import java.nio.charset.StandardCharsets;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.Files;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.nio.file.attribute.BasicFileAttributes;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

/**
 * A business whose documents are kept in one folder.
 * <pre>
 * business.json   the {@link BusinessSettings}, and the own identities (sellers) as "parties", in the format of
 *                 {@link InvoiceData#loadParties(Path)}
 * contacts.json   the address book, in the same format
 * ledger.json     the payments, reminders and dates of e-mails, see {@link Ledger}
 * invoices/2026/  the issued invoices, never changed: per invoice the PDF, also the XML or a folder with attachments
 * drafts/         invoices that aren't finished, see {@link InvoiceDraft}
 * letters/2026/   the letters, also the payment reminders
 * letters/mailmerge/  the files with all letters of a mail merge, e.g. to print them
 * received/2026/  the received invoices, as they came, and beside a PDF without invoice data the values the user typed,
 *                 see {@link TypedInvoice}
 * templates/      the templates of the business
 * trust.pem       the own certificates the business trusts for signatures, see {@link #trust()}
 * .lock           while the business is open in a program
 * .invoice-cache.json   what was read from the invoices, see {@link InvoiceCache}
 * .received-cache.json  the same for the received invoices
 * </pre>
 * The invoices are the truth: what can be read from them (numbers, amounts, buyers) isn't stored again, only kept in
 * the cache.<br>
 * The settings can only be read here. They are changed in a draft, see {@link #edit} and {@link #save}.
 */
public final class Business {

    public static final String SETTINGS_FILE = "business.json";
    public static final String CONTACTS_FILE = "contacts.json";
    public static final String LEDGER_FILE = "ledger.json";
    public static final String TRUST_FILE = Trust.CERTIFICATES_FILE;
    public static final String LOCK_FILE = ".lock";
    public static final String CACHE_FILE = ".invoice-cache.json";
    public static final String RECEIVED_CACHE_FILE = ".received-cache.json";
    private static final ObjectMapper MAPPER = new ObjectMapper().enable(SerializationFeature.INDENT_OUTPUT);
    private final Path folder;
    /**
     * The settings in use. This object is never changed, only replaced by another one, see {@link #save}.
     */
    private volatile BusinessSettings settings = new BusinessSettings();

    /**
     * A business in this folder. Nothing is read or written, see {@link #open} and {@link #create}.
     */
    public Business(Path folder) {
        this.folder = folder.toAbsolutePath().normalize();
    }

    // ---------------------------------------------------------------- files

    public Path folder() {
        return folder;
    }

    /**
     * The settings, also the own identities (the sellers).
     */
    public Path settingsFile() {
        return folder.resolve(SETTINGS_FILE);
    }

    /**
     * The address book (the buyers).
     */
    public Path contactsFile() {
        return folder.resolve(CONTACTS_FILE);
    }

    /**
     * The own certificates the business trusts for signatures, see {@link #trust()}.
     */
    public Path trustFile() {
        return folder.resolve(TRUST_FILE);
    }

    /**
     * The payments, see {@link Ledger}.
     */
    public Path ledgerFile() {
        return folder.resolve(LEDGER_FILE);
    }

    public Ledger loadLedger() throws IOException {
        Ledger ledger = Ledger.load(ledgerFile());
        // After reading: a folder that is gone has no payments, but the business still has them.
        check(folder);
        return ledger;
    }

    public Path invoicesFolder() {
        return folder.resolve("invoices");
    }

    public Path lettersFolder() {
        return folder.resolve("letters");
    }

    /**
     * The files with all letters of a mail merge to the contacts, e.g. to print them. In the letter folder, so the
     * letter list shows them.
     */
    public Path mailMergeFolder() {
        return lettersFolder().resolve("mailmerge");
    }

    public Path templatesFolder() {
        return folder.resolve("templates");
    }

    /**
     * The invoices that aren't finished, see {@link InvoiceDraft}. It is made with the first one.
     */
    public Path draftsFolder() {
        return folder.resolve("drafts");
    }

    /**
     * The invoices the business received.
     */
    public Path receivedFolder() {
        return folder.resolve("received");
    }

    /**
     * Where an invoice is stored: in the folder of the year of its date, named after its number.
     * Characters that can't be in a file name are replaced by "_".
     */
    public Path invoiceFile(String number, LocalDate date) {
        return invoicesFolder().resolve(String.valueOf(date.getYear()))
                .resolve(InvoiceFiles.fileName(number) + ".pdf");
    }

    /**
     * The registered businesses (see {@link Preferences#getBusinesses()}) that can be read, the one opened last first.
     */
    public static List<Business> registered() {
        List<Business> list = new ArrayList<>();
        for (String folder : Preferences.getInstance().getBusinesses()) {
            try {
                Path f = Path.of(folder);
                if (isBusiness(f))
                    list.add(open(f));
            } catch (Exception e) {
                Log.debug("Business %s: %s", folder, e.getMessage());
            }
        }
        return list;
    }

    /**
     * The businesses parties are chosen from: the registered ones, and the {@link #defaultBusiness()} last. Those that
     * can't be read are left out.
     */
    public static List<Business> offered() {
        List<Business> list = registered();
        try {
            list.add(defaultBusiness());
        } catch (IOException e) {
            Log.error("Default business: %s", e.getMessage());
        }
        return list;
    }

    /**
     * The folder of the default business, in the settings directory.
     */
    private static Path defaultFolder() {
        return Preferences.settingsDirectory().resolve("private").toAbsolutePath().normalize();
    }

    /**
     * The private own data and contacts ("Private"), also for a user who hasn't created a business: it keeps nothing
     * else, it has no invoices and is not registered, so it can't be opened in the Invoice Manager. It is offered
     * beside the businesses, a new business can be made as a copy of it. It is made when it is needed first, contacts
     * that are there already stay; its name is that of the language of the program.
     *
     * @throws IOException If it can't be read or made.
     */
    public static Business defaultBusiness() throws IOException {
        Path folder = defaultFolder();
        if (isBusiness(folder))
            return open(folder);
        Business b = new Business(folder);
        SafeFile.createFolder(folder);
        b.write(new BusinessSettings(), MAPPER.createObjectNode());
        InvoiceData.saveParties(b.settingsFile(), List.of());
        // Only the settings may be missing.
        if (!SafeFile.exists(b.contactsFile()))
            InvoiceData.saveParties(b.contactsFile(), List.of());
        return b;
    }

    /**
     * True for the {@link #defaultBusiness()}: invoices and letters can't be filed in it.
     */
    public boolean isDefault() {
        return folder.equals(defaultFolder());
    }

    /**
     * The sellers or the buyers of the business: its identities or its address book.
     */
    public Path partiesFile(Role role) {
        return role == Role.SELLER ? settingsFile() : contactsFile();
    }

    /**
     * True if the folder has the settings of a business.
     */
    public static boolean isBusiness(Path folder) {
        return Files.isRegularFile(folder.resolve(SETTINGS_FILE));
    }

    /**
     * The business that keeps the file as an issued or a received invoice: the file is in its invoice folder or its
     * folder of received invoices. Such files are never changed. Found by the folders, the business need not be
     * registered. If its settings can't be read it keeps the file nevertheless: then only the folder names it.
     *
     * @return The business, null if the file is in no such folder.
     */
    public static Business keeping(Path file) {
        Path f = file.toAbsolutePath().normalize();
        for (Path folder = f.getParent(); folder != null; folder = folder.getParent()) {
            if (!isBusiness(folder))
                continue;
            Business b = new Business(folder);
            if (!f.startsWith(b.invoicesFolder()) && !f.startsWith(b.receivedFolder()))
                return null;
            try {
                b.reload();
            } catch (IOException e) {
                Log.error("Business %s: %s", folder, e.getMessage());
                b.settings = b.read(MAPPER.createObjectNode());
            }
            return b;
        }
        return null;
    }

    // ---------------------------------------------------------------- settings

    /**
     * Reads the settings of the business in the folder.
     *
     * @throws IOException If the folder is no business or the settings can't be read.
     */
    public static Business open(Path folder) throws IOException {
        Business b = new Business(folder);
        b.reload();
        return b;
    }

    /**
     * Reads the settings again, e.g. after another program changed them. If that fails, the business keeps those it
     * has.
     */
    public void reload() throws IOException {
        settings = edit();
    }

    /**
     * A draft of the settings to change, read from the file: changes another program made meanwhile are in it. Nothing
     * else sees the changes until {@link #save} has written them. If something fails before that, the draft is simply
     * dropped.<br>
     * First ask the user, then make the draft, change it and save it at once.
     *
     * @throws IOException If the folder is no business or the settings can't be read.
     */
    public BusinessSettings edit() throws IOException {
        return read(content());
    }

    /**
     * Writes a changed draft, see {@link #edit}. Only when that has worked the business uses the new settings, else it
     * goes on with those it has. Other content of the file, e.g. the identities, is kept.
     *
     * @throws IOException Also if the file is gone or damaged: it isn't made anew, the identities would be lost.
     */
    public void save(BusinessSettings draft) throws IOException {
        write(draft, content());
    }

    /**
     * The content of the settings file as it is now.
     */
    private ObjectNode content() throws IOException {
        check(folder);
        return JsonFile.read(settingsFile());
    }

    /**
     * @param root The content of the file that is kept, empty for a new business.
     */
    private void write(BusinessSettings draft, ObjectNode root) throws IOException {
        draft.write(root);
        SafeFile.write(settingsFile(), os -> MAPPER.writeValue(os, root));
        // Not the draft itself: whoever made it could still change it.
        settings = read(root);
    }

    /**
     * Checks that the folder is still a business. One that was moved or removed meanwhile, or is on a drive that isn't
     * connected any more, looks empty when it is read, and it would be made again with only the new file in it when
     * something is stored.
     *
     * @throws IOException If it isn't, the message says what is missing.
     */
    public static void check(Path folder) throws IOException {
        if (!Files.isDirectory(folder))
            throw new IOException(I18n.t("file.noFolder", folder));
        if (!isBusiness(folder))
            throw new IOException(I18n.t("load.notExist", folder.resolve(SETTINGS_FILE)));
    }

    /**
     * Makes a folder in the folder of the business if it isn't there.
     *
     * @throws IOException Also if the business itself is gone, see {@link #check}.
     */
    public void createFolder(Path subfolder) throws IOException {
        check(folder);
        SafeFile.createFolder(subfolder);
    }

    private BusinessSettings read(JsonNode root) {
        BusinessSettings s = BusinessSettings.read(root);
        if (s.name == null)
            s.name = folder.getFileName() == null ? folder.toString() : folder.getFileName().toString();
        return s;
    }

    /**
     * The name; that of the {@link #defaultBusiness()} is in the language of the program.
     */
    public String name() {
        return isDefault() ? I18n.t("business.default") : settings.name;
    }

    // The other settings in use, see the fields and methods of that name in BusinessSettings.

    public String invoicePattern() {
        return settings.invoicePattern;
    }

    public int nextInvoiceCounter(int year) {
        return settings.nextInvoiceCounter(year);
    }

    public String proposeInvoiceNumber(LocalDate date, Set<String> used) {
        return settings.proposeInvoiceNumber(date, used);
    }

    public String customerPattern() {
        return settings.customerPattern;
    }

    public int lastCustomerNumber() {
        return settings.lastCustomerNumber;
    }

    public String lastSeller() {
        return settings.lastSeller;
    }

    public int paymentDays() {
        return settings.paymentDays;
    }

    public List<ReminderLevel> reminderLevels() {
        return List.copyOf(settings.reminderLevels);
    }

    public BigDecimal interestRate() {
        return settings.interestRate;
    }

    public PdfStandardProfile letterPdfStandard() {
        return settings.letterPdfStandard;
    }

    public boolean emailLink() {
        return settings.emailLink;
    }

    public EmailTexts emailTexts(Locale language) {
        return settings.emailTexts(language);
    }

    public boolean vatOnReceipts() {
        return settings.vatOnReceipts;
    }

    public Boolean javaRoots() {
        return settings.javaRoots;
    }

    public Boolean euTrustedLists() {
        return settings.euTrustedLists;
    }

    public Boolean onlineRevocation() {
        return settings.onlineRevocation;
    }

    public List<BusinessSettings.Recurring> recurring() {
        return List.copyOf(settings.recurring);
    }

    public BusinessSettings.Recurring recurringOf(String invoice) {
        return settings.recurringOf(invoice);
    }

    /**
     * How signatures are checked in the business: the switches of the program unless the business overrides them, and
     * the own certificates of the program and those of the business (in {@link #trustFile()}, so they are part of the
     * backup).
     *
     * @throws IOException If own certificates can't be read: signatures made with them would not be trusted.
     */
    public Trust trust() throws IOException {
        Trust program = Trust.program();
        BusinessSettings s = settings;
        return new Trust(s.javaRoots != null ? s.javaRoots : program.javaRoots(),
                s.euTrustedLists != null ? s.euTrustedLists : program.euTrustedLists(),
                s.onlineRevocation != null ? s.onlineRevocation : program.onlineRevocation(),
                new SignatureCheck.OwnCertificates(program.own().program(), name(), Trust.read(trustFile())));
    }

    /**
     * The PDF files in the template folder and its subfolders, sorted by path. Whether they are templates isn't
     * checked.
     */
    public List<Path> templateFiles() throws IOException {
        List<Path> result = new ArrayList<>();
        for (Path f : FolderWatcher.files(templatesFolder(), true))
            if (f.getFileName().toString().toLowerCase(Locale.ROOT).endsWith(".pdf"))
                result.add(f.toAbsolutePath());
        return result;
    }

    /**
     * The templates of the business for a kind of document, e.g. {@code "invoice"}: those of its template folder that
     * {@link TemplateFile#isFor} offers for it.
     *
     * @throws IOException If the folder can't be read.
     */
    public List<Path> templates(String document) throws IOException {
        List<Path> result = new ArrayList<>();
        for (Path f : templateFiles())
            if (TemplateFile.isFor(f, document))
                result.add(f);
        return result;
    }

    /**
     * Copies the templates of another business into the template folder. Files that are there already stay.
     */
    public void copyTemplatesFrom(Business source) throws IOException {
        Path from = source.templatesFolder();
        for (Path f : FolderWatcher.files(from, true)) {
            Path target = templatesFolder().resolve(from.relativize(f).toString());
            if (Files.exists(target))
                continue;
            SafeFile.createFolder(target.getParent());
            SafeFile.write(target, os -> Files.copy(f, os));
        }
    }

    /**
     * Makes the folders and files of a new business, with its first settings and identity.
     *
     * @param identity The seller. It is stored as preset of a seller only.
     * @throws IOException If the folder is a business already, or writing failed.
     */
    public void create(BusinessSettings first, Party identity) throws IOException {
        if (isBusiness(folder))
            throw new IOException("Already a business folder: " + folder);
        SafeFile.createFolder(invoicesFolder());
        SafeFile.createFolder(lettersFolder());
        SafeFile.createFolder(templatesFolder());
        SafeFile.createFolder(receivedFolder());
        write(first, MAPPER.createObjectNode());
        Party seller = identity.copy();
        seller.asSeller = true;
        seller.asBuyer = false;
        InvoiceData.saveParties(settingsFile(), List.of(seller));
        if (!SafeFile.exists(contactsFile()))
            InvoiceData.saveParties(contactsFile(), List.of());
    }

    // ---------------------------------------------------------------- invoices

    /**
     * The invoices in the invoice folder, with all their files, see {@link InvoiceFiles#group}. Hidden files and
     * files whose name starts with "~" (e.g. lock files of office programs) are left out.<br>
     * Only files that are new or changed since the last time are read, the others come from the cache.<br>
     * A PDF without invoice data has the values the user typed, see {@link TypedInvoice}, if there are any.
     */
    public synchronized List<InvoiceFiles> readInvoices() throws IOException {
        return read(invoicesFolder(), folder().resolve(CACHE_FILE));
    }

    /**
     * The received invoices, as {@link #readInvoices()} reads the issued ones.
     */
    public synchronized List<InvoiceFiles> readReceived() throws IOException {
        return read(receivedFolder(), folder().resolve(RECEIVED_CACHE_FILE));
    }

    private static List<InvoiceFiles> read(Path folder, Path cacheFile) throws IOException {
        Map<Path, InvoiceEntry> read = new LinkedHashMap<>();
        InvoiceCache cache = InvoiceCache.load(cacheFile);
        InvoiceCache next = new InvoiceCache();
        boolean changed = false;
        for (Path file : FolderWatcher.files(folder, true)) {
            if (!InvoiceFiles.isInvoiceFormat(file)) {
                // The typed values belong to their PDF.
                if (!TypedInvoice.isFile(file))
                    read.put(file, null);
                continue;
            }
            String key = folder.relativize(file).toString().replace('\\', '/');
            BasicFileAttributes attrs;
            try {
                attrs = Files.readAttributes(file, BasicFileAttributes.class);
            } catch (NoSuchFileException e) {
                // Removed since the folder was listed.
                continue;
            }
            long size = attrs.size(), modified = attrs.lastModifiedTime().toMillis();
            InvoiceCache.Read cached = cache.find(key, size, modified);
            InvoiceEntry entry;
            if (cached != null)
                entry = cached.entry() == null ? null : cached.entry().withFile(file);
            else {
                entry = InvoiceScan.read(file);
                changed = true;
            }
            next.put(key, size, modified, entry);
            InvoiceEntry typed = entry != null && entry.isReadable() ? null : TypedInvoice.readEntry(file);
            read.put(file, typed != null ? typed : entry);
        }
        if (changed || next.size() != cache.size())
            next.save(cacheFile);
        return InvoiceFiles.group(folder, read, true);
    }

    /**
     * The invoice numbers there are, also those of invoices whose files differ.
     */
    public static Set<String> numbers(List<InvoiceFiles> invoices) {
        Set<String> numbers = new HashSet<>();
        for (InvoiceFiles i : invoices)
            if (i.data().number() != null)
                numbers.add(i.data().number().trim());
        return numbers;
    }

    /**
     * Stores an invoice that was generated for the business, see {@link #invoiceFile}. The caller checks before that
     * its number is not used, and notes it in the settings afterwards, see {@link BusinessSettings#invoiceStored}.
     *
     * @param pdf     The invoice.
     * @param invoice Its data, see {@link InvoiceScan#readPdf}. It must have a number.
     * @return The file.
     * @throws java.nio.file.FileAlreadyExistsException If there is a file of that name.
     */
    public Path storeInvoice(byte[] pdf, InvoiceEntry invoice) throws IOException {
        LocalDate date = invoice.issueDate() == null ? LocalDate.now() : invoice.issueDate();
        Path file = invoiceFile(invoice.number(), date);
        if (Files.exists(file))
            throw new FileAlreadyExistsException(file.toString());
        createFolder(file.getParent());
        SafeFile.write(file, os -> os.write(pdf));
        return file;
    }

    /**
     * Copies a received invoice into the folder of the year of its date, named after the seller and the number; the
     * file stays as it is. The caller checks before that it is an e-invoice, see {@link InvoiceScan#read}, or has the
     * values from the user, see {@link #storeReceived(Path, TypedInvoice)}.
     *
     * @return The copy.
     * @throws FileAlreadyExistsException If the invoice is there already.
     */
    public Path storeReceived(Path source, InvoiceEntry invoice) throws IOException {
        LocalDate date = invoice.issueDate() == null ? LocalDate.now() : invoice.issueDate();
        String name = source.getFileName().toString();
        int dot = name.lastIndexOf('.');
        String extension = dot < 0 ? "" : name.substring(dot).toLowerCase(Locale.ROOT);
        String base = (invoice.seller() == null ? "" : invoice.seller() + " ")
                + (invoice.number() == null ? name.substring(0, dot < 0 ? name.length() : dot) : invoice.number());
        Path file = receivedFolder().resolve(String.valueOf(date.getYear()))
                .resolve(InvoiceFiles.fileName(base.trim()) + extension);
        copyReceived(source, file);
        return file;
    }

    /**
     * Copies a file that belongs to a received invoice beside it, e.g. the PDF that was sent with an XRechnung.
     *
     * @param source  One of the files of the invoice.
     * @param invoice The invoice as it was received.
     * @param copy    The file with its data in the folder of the business.
     * @return The copy of the file.
     * @throws FileAlreadyExistsException If there is a file with its name already.
     */
    public Path storeReceived(Path source, InvoiceFiles invoice, Path copy) throws IOException {
        Path file = copy.resolveSibling(invoice.nameBeside(source, copy));
        copyReceived(source, file);
        return file;
    }

    private void copyReceived(Path source, Path file) throws IOException {
        if (Files.exists(file))
            throw new FileAlreadyExistsException(file.toString());
        createFolder(file.getParent());
        SafeFile.write(file, os -> Files.copy(source, os));
    }

    /**
     * Copies a received PDF without invoice data into the folder of the business, with the values the user typed
     * beside it.
     *
     * @return The copy.
     * @throws FileAlreadyExistsException If there is a file with its name already.
     */
    public Path storeReceived(Path source, TypedInvoice values) throws IOException {
        Path file = storeReceived(source, values.entry(source));
        try {
            values.write(file);
        } catch (IOException e) {
            // Both files or none.
            SafeFile.delete(file);
            throw e;
        }
        return file;
    }

    /**
     * The drafts, the last one first. One that can't be read has the reason, see {@link InvoiceDraft#problem}.
     *
     * @throws IOException If the folder can't be read.
     */
    public List<InvoiceDraft> readDrafts() throws IOException {
        List<InvoiceDraft> drafts = new ArrayList<>();
        for (Path f : FolderWatcher.files(draftsFolder(), false))
            if (f.getFileName().toString().toLowerCase(Locale.ROOT).endsWith(".json"))
                drafts.add(InvoiceDraft.readEntry(f, folder));
        drafts.sort(Comparator.comparing((InvoiceDraft d) -> d.saved).reversed());
        return drafts;
    }

    public InvoiceDraft readDraft(Path file) throws IOException {
        return InvoiceDraft.read(file, folder);
    }

    /**
     * Stores a draft. The caller checks before that the file it replaces wasn't changed meanwhile.
     *
     * @param file The file, null for a new one: it is named after the time.
     * @return The file as it is now.
     */
    public FileState storeDraft(InvoiceDraft draft, Path file) throws IOException {
        createFolder(draftsFolder());
        Path target = file;
        String name = draft.saved.format(DateTimeFormatter.ofPattern("yyyy-MM-dd HH.mm.ss"));
        for (int i = 1; target == null || file == null && Files.exists(target); ++i)
            target = draftsFolder().resolve(name + (i == 1 ? "" : " (" + i + ")") + ".json");
        byte[] json = draft.toJson(folder);
        SafeFile.write(target, os -> os.write(json));
        draft.file = target;
        return FileState.written(target, json);
    }

    /**
     * Stores a letter in the folder of the year of its date. If the name is taken, a number is added, e.g.
     * "name (2).pdf".
     *
     * @param letter The data of the letter, stored beside the PDF, see {@link LetterFiles}. May be null.
     * @param name The name without ".pdf".
     * @return The file.
     */
    public Path storeLetter(byte[] pdf, LetterData letter, String name, LocalDate date) throws IOException {
        Path folder = lettersFolder().resolve(String.valueOf(date.getYear()));
        createFolder(folder);
        String base = InvoiceFiles.fileName(name);
        Path file = folder.resolve(base + ".pdf");
        for (int i = 2; Files.exists(file); ++i)
            file = folder.resolve(base + " (" + i + ").pdf");
        SafeFile.write(file, os -> os.write(pdf));
        if (letter != null)
            try {
                LetterFiles.write(file, letter);
            } catch (IOException e) {
                // Both files or none.
                SafeFile.delete(file);
                throw e;
            }
        return file;
    }

    /**
     * The name a letter is stored under, without ".pdf": its date, recipient and subject, at most 120 characters.
     *
     * @param letter The letter, null if its data isn't known: then only today.
     */
    public static String letterName(LetterData letter) {
        LocalDate date = letter != null && letter.date != null ? letter.date : LocalDate.now();
        String subject = letter == null || letter.subject == null || letter.subject.isBlank() ? null
                : letter.subject.trim();
        String recipient = letter == null ? null : letter.recipient.fullName();
        String name = date + (recipient == null ? "" : " " + recipient) + (subject == null ? "" : " - " + subject);
        return name.length() > 120 ? name.substring(0, 120).trim() : name;
    }

    /**
     * Replaces a stored letter. The file keeps its name and folder, also if the letter has another date or subject now.
     */
    public void replaceLetter(Path file, byte[] pdf, LetterData letter) throws IOException {
        byte[] before = Files.readAllBytes(file);
        SafeFile.write(file, os -> os.write(pdf));
        try {
            LetterFiles.write(file, letter);
        } catch (IOException e) {
            // Both files or none.
            SafeFile.write(file, os -> os.write(before));
            throw e;
        }
    }

    /**
     * The PDF files in the letter folder and its subfolders, sorted by path.
     */
    public List<Path> letterFiles() throws IOException {
        List<Path> result = new ArrayList<>();
        for (Path f : FolderWatcher.files(lettersFolder(), true))
            if (f.getFileName().toString().toLowerCase(Locale.ROOT).endsWith(".pdf"))
                result.add(f);
        return result;
    }

    /**
     * Writes all files of the business into a ZIP file, with the folder of the business as top folder. The lock and
     * the caches are left out.
     *
     * @throws IOException Also if the business itself is gone, see {@link #check}, or a file or folder of it can't be
     *                     read: a backup has everything. A file that is replaced stays then.
     */
    public void backup(Path zip) throws IOException {
        Path base = folder.getFileName() == null ? Path.of("business") : folder.getFileName();
        List<Path> files = FolderWatcher.files(folder, true);
        check(folder);
        SafeFile.write(zip, os -> {
            try (ZipOutputStream out = new ZipOutputStream(os)) {
                for (Path f : files) {
                    if (f.equals(zip.toAbsolutePath().normalize()))
                        continue;
                    String entry = base.resolve(folder.relativize(f)).toString().replace('\\', '/');
                    ZipEntry e = new ZipEntry(entry);
                    try {
                        e.setLastModifiedTime(Files.getLastModifiedTime(f));
                    } catch (NoSuchFileException gone) {
                        // Removed since the files were listed, unless all of them are gone.
                        check(folder);
                        continue;
                    }
                    out.putNextEntry(e);
                    Files.copy(f, out);
                    out.closeEntry();
                }
            }
        });
    }

    /**
     * A value that changes when a file of the business is added, removed or changed (the lock and the caches don't
     * count): another program may have stored an invoice, a payment or a letter.
     */
    public long signature() {
        return FolderWatcher.signature(folder, true);
    }

    // ---------------------------------------------------------------- lock

    /**
     * Who has the business open, if it isn't this program: the content of the lock file. Null if there is none, or it is
     * the one of this program. A program that crashed leaves its lock behind, so the user decides.
     */
    public String lockOwner() {
        Path file = folder.resolve(LOCK_FILE);
        if (!Files.exists(file))
            return null;
        try {
            String text = Files.readString(file, StandardCharsets.UTF_8).trim();
            return text.lines().findFirst().orElse("").equals(lockId()) ? null : text;
        } catch (IOException e) {
            return null;
        }
    }

    /**
     * Marks the business as open by this program.
     */
    public void lock() throws IOException {
        String text = lockId() + "\n" + LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm")) + "\n";
        Files.writeString(folder.resolve(LOCK_FILE), text, StandardCharsets.UTF_8);
    }

    /**
     * Removes the mark of this program, the one of another program stays.
     */
    public void unlock() {
        Path file = folder.resolve(LOCK_FILE);
        try {
            if (Files.exists(file) && Files.readString(file, StandardCharsets.UTF_8).lines().findFirst().orElse("").equals(lockId()))
                Files.delete(file);
        } catch (IOException e) {
            // Left behind, the next program asks.
        }
    }

    /**
     * User, computer and process of this program.
     */
    static String lockId() {
        String host;
        try {
            host = InetAddress.getLocalHost().getHostName();
        } catch (IOException e) {
            host = "?";
        }
        return System.getProperty("user.name") + "@" + host + " (" + ProcessHandle.current().pid() + ")";
    }
}
