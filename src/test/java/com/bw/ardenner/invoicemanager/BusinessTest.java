package com.bw.ardenner.invoicemanager;

import com.bw.ardenner.FileState;
import com.bw.ardenner.invoice.InvoiceData;
import com.bw.ardenner.invoice.InvoiceFiles;
import com.bw.ardenner.invoice.Party;
import com.bw.ardenner.letter.LetterData;
import com.bw.ardenner.letter.LetterFiles;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * The folder, the settings and the numbers of a business. All data is made up.
 */
class BusinessTest {

    @TempDir
    Path dir;

    private static final LocalDate DAY_2026 = LocalDate.of(2026, 5, 4);

    private static Party seller() {
        Party p = new Party();
        p.name = "Lumi Handel GmbH";
        p.city = "Musterstadt";
        p.iban = "DE02120300000000202051";
        return p;
    }

    @Test
    void proposesTheNextFreeNumber() {
        BusinessSettings m = new BusinessSettings();
        Assertions.assertEquals("RE-2026-0001", m.proposeInvoiceNumber(DAY_2026, Set.of()));
        Assertions.assertEquals("RE-2026-0003", m.proposeInvoiceNumber(DAY_2026, Set.of("RE-2026-0001", "RE-2026-0002")));
        m.lastInvoiceNumbers.put(2026, 41);
        Assertions.assertEquals("RE-2026-0042", m.proposeInvoiceNumber(DAY_2026, Set.of()));
        Assertions.assertEquals("RE-2027-0001", m.proposeInvoiceNumber(LocalDate.of(2027, 1, 2), Set.of()),
                "with a year in the pattern the counter starts again");
    }

    @Test
    void createsAndOpens() throws Exception {
        Path folder = dir.resolve("Lumi");
        Business m = new Business(folder);
        BusinessSettings settings = new BusinessSettings();
        settings.name = "Lumi Handel";
        settings.invoicePattern = "L{YY}-{NNN}";
        settings.setNextInvoiceCounter(2026, 8);
        settings.lastCustomerNumber = 20;
        settings.emailEnglish = new EmailTexts("Invoice {invoice}", "{greeting}\n\n{unknown}", "");
        settings.emailLink = true;
        m.create(settings, seller());

        Assertions.assertTrue(Business.isBusiness(folder));
        Assertions.assertTrue(Files.isDirectory(m.invoicesFolder()));
        Assertions.assertTrue(Files.isDirectory(m.lettersFolder()));
        Assertions.assertTrue(Files.isDirectory(m.templatesFolder()));
        Assertions.assertTrue(Files.exists(m.contactsFile()));
        List<Party> identities = InvoiceData.loadParties(m.settingsFile());
        Assertions.assertEquals(1, identities.size());
        Assertions.assertEquals("Lumi Handel GmbH", identities.get(0).name);
        Assertions.assertTrue(identities.get(0).asSeller);
        Assertions.assertFalse(identities.get(0).asBuyer, "an identity is no buyer");

        Business o = Business.open(folder);
        Assertions.assertEquals("Lumi Handel", o.name());
        Assertions.assertEquals(settings.emailEnglish, o.emailTexts(Locale.ENGLISH), "an emptied text stays empty");
        Assertions.assertEquals(settings.emailGerman, o.emailTexts(Locale.GERMAN));
        Assertions.assertTrue(o.emailLink());
        Assertions.assertEquals("L{YY}-{NNN}", o.invoicePattern());
        Assertions.assertEquals("L26-008", o.proposeInvoiceNumber(DAY_2026, Set.of()));
        Assertions.assertEquals(20, o.lastCustomerNumber());
        ReminderLevel first = o.reminderLevels().get(0);
        Assertions.assertEquals(ReminderLevel.defaultTexts(1, Locale.GERMAN), first.texts(Locale.GERMAN));
        Assertions.assertEquals(ReminderLevel.defaultTexts(1, Locale.ENGLISH), first.texts(Locale.ENGLISH));
        Assertions.assertNotEquals(first.texts(Locale.GERMAN), first.texts(Locale.ENGLISH),
                "the reminder texts are kept in both languages");

        Assertions.assertThrows(IOException.class, () -> new Business(folder).create(settings, seller()),
                "already a business");
    }

    @Test
    void usesChangedSettingsOnlyOnceTheyAreSaved() throws Exception {
        Business m = new Business(dir);
        BusinessSettings settings = new BusinessSettings();
        settings.name = "Lumi Handel";
        m.create(settings, seller());

        BusinessSettings draft = m.edit();
        draft.paymentDays = 30;
        draft.setRecurring("RE-2026-0001", 1, DAY_2026);
        Assertions.assertEquals(14, m.paymentDays(), "only changed in the draft");
        Assertions.assertEquals(List.of(), m.recurring());

        // Saving fails: there is a folder in place of the file.
        byte[] saved = Files.readAllBytes(m.settingsFile());
        Files.delete(m.settingsFile());
        Files.createDirectories(m.settingsFile().resolve("folder"));
        Assertions.assertThrows(IOException.class, () -> m.save(draft));
        Assertions.assertThrows(IOException.class, m::reload);
        Assertions.assertThrows(IOException.class, () -> m.storeLetter(new byte[0], null, "Letter", DAY_2026));
        Assertions.assertFalse(Files.exists(m.lettersFolder().resolve("2026")), "nothing stored in what is no business");
        Assertions.assertEquals(14, m.paymentDays(), "as before");
        Assertions.assertEquals(List.of(), m.recurring());
        Assertions.assertEquals("Lumi Handel", m.name());
        Files.delete(m.settingsFile().resolve("folder"));
        Files.delete(m.settingsFile());
        Files.write(m.settingsFile(), saved);

        // What another program changed meanwhile stays.
        Business other = Business.open(dir);
        BusinessSettings theirs = other.edit();
        theirs.setRecurring("RE-2026-0002", 3, DAY_2026);
        other.save(theirs);
        BusinessSettings mine = m.edit();
        mine.paymentDays = 30;
        m.save(mine);
        mine.paymentDays = 60;
        for (Business b : List.of(m, Business.open(dir))) {
            Assertions.assertEquals(30, b.paymentDays(), "a draft changes nothing any more once it is saved");
            Assertions.assertEquals(3, b.recurringOf("RE-2026-0002").months());
        }
        Assertions.assertEquals(1, InvoiceData.loadParties(m.settingsFile()).size(), "the own data stay");
    }

    /**
     * What the user changed is put into what another program changed meanwhile.
     */
    @Test
    void storesALetterWithItsDataOrNotAtAll() throws Exception {
        Business m = new Business(dir);
        m.create(new BusinessSettings(), seller());
        LetterData letter = new LetterData();
        byte[] first = {1}, second = {2};
        Path file = m.storeLetter(first, letter, "Letter", DAY_2026);

        // The data can't be written: there is a folder in place of the file.
        Path data = LetterFiles.dataFile(file);
        Files.delete(data);
        Files.createDirectories(data.resolve("folder"));
        Assertions.assertThrows(IOException.class, () -> m.replaceLetter(file, second, letter));
        Assertions.assertArrayEquals(first, Files.readAllBytes(file), "as before");
        Files.delete(file);
        Assertions.assertThrows(IOException.class, () -> m.storeLetter(first, letter, "Letter", DAY_2026));
        Assertions.assertFalse(Files.exists(file), "no letter without its data");
    }

    @Test
    void receivedPdfHasTheValuesTheUserTyped() throws Exception {
        Business m = new Business(dir.resolve("Lumi"));
        BusinessSettings settings = new BusinessSettings();
        settings.name = "Lumi Handel";
        m.create(settings, seller());
        Path pdf = dir.resolve("scan.pdf");
        try (PDDocument doc = new PDDocument()) {
            doc.addPage(new PDPage());
            doc.save(pdf.toFile());
        }
        TypedInvoice typed = new TypedInvoice();
        typed.seller = "Stadtwerke Beispiel";
        typed.number = "S 77";
        typed.date = DAY_2026;
        typed.amount = new BigDecimal("142.80");
        typed.iban = "DE02120300000000202051";
        Path stored = m.storeReceived(pdf, typed);
        Assertions.assertEquals("2026/Stadtwerke Beispiel S 77.pdf",
                m.receivedFolder().relativize(stored).toString().replace('\\', '/'));
        Assertions.assertArrayEquals(Files.readAllBytes(pdf), Files.readAllBytes(stored), "the PDF isn't changed");

        // Read twice: the second time the PDF comes from the cache, the typed values never do.
        for (String amount : new String[]{"142.80", "-20.00"}) {
            typed.amount = new BigDecimal(amount);
            typed.write(stored);
            List<InvoiceFiles> received = m.readReceived();
            Assertions.assertEquals(1, received.size());
            InvoiceFiles i = received.get(0);
            Assertions.assertEquals(List.of(stored), i.files(), "the file with the values isn't one of the invoice");
            Assertions.assertTrue(i.withData().isEmpty());
            Assertions.assertTrue(i.data().typed());
            Assertions.assertEquals("S 77", i.data().number());
            Assertions.assertEquals(new BigDecimal(amount), i.data().payable());
            Assertions.assertEquals(amount.startsWith("-"), i.data().isCreditNote());
        }

        // The next word looks like a part of the IBAN, a line without the right check digits is none.
        Assertions.assertEquals(Set.of("DE02120300000000202051", "FR1420041010050500013M02606"), TypedInvoice.ibans("""
                Bitte auf DE02 1203 0000 0000 2020 51 BIC BYLADEM1001 oder
                FR14\u00a02004\u00a01010\u00a00505\u00a00001\u00a03M02\u00a0606 DE00 1203 0000 0000 2020 51"""));
    }

    /**
     * What the user typed so far is in the draft, also what the XML of the profile has no place for or what isn't valid
     * yet.
     */
    @Test
    void draftKeepsAnUnfinishedInvoice() throws Exception {
        Business m = new Business(dir.resolve("Lumi"));
        m.create(new BusinessSettings(), seller());
        for (String profile : new String[]{InvoiceData.PROFILE_EN16931, InvoiceData.PROFILE_MINIMUM}) {
            InvoiceData d = new InvoiceData();
            d.profile = profile;
            d.totals();
            d.seller.copyFrom(seller());
            d.seller.termsTemplate = "Zahlbar bis {dueDate}";
            d.number = "RE-7";
            d.issueDate = DAY_2026;
            d.businessPaymentDays = 14;
            d.updateDueDate();
            d.note = "Erste Zeile\nzweite";
            d.buyer.name = "Kunde Muster AG";
            d.buyer.language = "en";
            InvoiceData.Line line = new InvoiceData.Line("Beratung", null, "HUR", null, BigDecimal.ZERO);
            line.discountPercent = new BigDecimal("5");
            d.lines.add(line);
            d.lines.add(new InvoiceData.Line(null, new BigDecimal("2"), "C62", new BigDecimal("100.00"),
                    new BigDecimal("19")));
            d.vatAmounts.add(new InvoiceData.VatAmount(new BigDecimal("100"), new BigDecimal("19")));
            d.vatAmounts.add(new InvoiceData.VatAmount(new BigDecimal("50"), new BigDecimal("7")));
            d.discount.percent = new BigDecimal("10");
            d.cashDiscountPercent = new BigDecimal("2");

            InvoiceDraft draft = new InvoiceDraft();
            draft.data = d;
            draft.step = 3;
            draft.template = m.templatesFolder().resolve("Brief.pdf");
            draft.recurring = new BusinessSettings.Recurring("RE-1", 1, DAY_2026);
            FileState stored = m.storeDraft(draft, null);
            Assertions.assertFalse(stored.isChanged());
            Assertions.assertTrue(Files.readString(draft.file).contains("\"templates/Brief.pdf\""),
                    "the folder of the business may be at another place");

            InvoiceDraft read = m.readDrafts().get(0);
            Assertions.assertNull(read.problem);
            Assertions.assertEquals(draft.template, read.template);
            Assertions.assertEquals(draft.recurring, read.recurring);
            Assertions.assertEquals(3, read.step);
            InvoiceData r = read.data;
            Assertions.assertEquals(profile, r.profile);
            Assertions.assertEquals(d.toDraft(), r.toDraft());
            r.businessPaymentDays = 14;
            Assertions.assertEquals(d.check(), r.check());
            Assertions.assertNull(r.lines.get(0).quantity);
            Assertions.assertNull(r.lines.get(0).price);
            Assertions.assertNull(r.zeroVat, "not chosen yet");
            Assertions.assertEquals(2, r.vatAmounts.size());
            Assertions.assertEquals(new BigDecimal("2"), r.cashDiscountPercent);
            Assertions.assertNull(r.paymentTerms, "the text of the template still follows the due date");
            Assertions.assertEquals("Erste Zeile\nzweite", r.note);
            // MINIMUM has no due date.
            r.profile = InvoiceData.PROFILE_EN16931;
            r.issueDate = DAY_2026.plusDays(3);
            Assertions.assertTrue(r.updateDueDate(), "the user didn't choose the due date");
            Assertions.assertEquals(DAY_2026.plusDays(17), r.dueDate);

            // The same file again, and a damaged one.
            m.storeDraft(read, read.file);
            Files.writeString(m.draftsFolder().resolve("damaged.json"), "{");
            List<InvoiceDraft> drafts = m.readDrafts();
            Assertions.assertEquals(2, drafts.size());
            Assertions.assertEquals(1, drafts.stream().filter(x -> x.problem != null).count());
            Files.delete(read.file);
            Files.delete(m.draftsFolder().resolve("damaged.json"));
        }
    }

    @Test
    void isNotEmptyWhenItsFolderIsGone() throws Exception {
        Path folder = dir.resolve("Lumi"), away = dir.resolve("away"), zip = dir.resolve("backup.zip");
        Business m = new Business(folder);
        m.create(new BusinessSettings(), seller());
        Ledger ledger = new Ledger();
        ledger.add(new Ledger.Payment("RE-1", DAY_2026, BigDecimal.TEN, null));
        ledger.save(m.ledgerFile());
        m.backup(zip);
        byte[] backup = Files.readAllBytes(zip);

        Files.move(folder, away);
        Assertions.assertThrows(IOException.class, m::loadLedger, "not a business without payments");
        Assertions.assertThrows(IOException.class, () -> m.backup(zip), "not an empty backup");
        Assertions.assertArrayEquals(backup, Files.readAllBytes(zip), "the last backup stays");
        Assertions.assertFalse(Files.exists(folder));

        Files.move(away, folder);
        Assertions.assertEquals(1, m.loadLedger().payments().size());
    }

    @Test
    void neverTakesADamagedFileForAnEmptyOne() throws Exception {
        Business m = new Business(dir.resolve("Lumi"));
        m.create(new BusinessSettings(), seller());
        // E.g. cut off, or a payment without its date.
        String damaged = "{\"payments\": [{\"invoice\": \"RE-1\", \"amount\": \"10\"}], \"parties\": [7]";
        for (Path file : List.of(m.ledgerFile(), m.contactsFile(), m.settingsFile()))
            for (String content : List.of(damaged, damaged + "}", "")) {
                byte[] before = Files.exists(file) ? Files.readAllBytes(file) : null;
                Files.writeString(file, content);
                if (file.equals(m.ledgerFile())) {
                    Assertions.assertThrows(IOException.class, m::loadLedger, content);
                } else {
                    Assertions.assertThrows(IOException.class, () -> InvoiceData.loadParties(file), content);
                    if (!content.endsWith("}")) {
                        Assertions.assertThrows(IOException.class, () -> InvoiceData.saveParties(file, List.of()));
                        Assertions.assertEquals(content, Files.readString(file), "not replaced");
                    }
                }
                if (before == null)
                    Files.delete(file);
                else
                    Files.write(file, before);
            }
        Assertions.assertEquals(1, InvoiceData.loadParties(m.settingsFile()).size());

        // Changes start from the file: what this version doesn't know stays.
        Files.writeString(m.ledgerFile(), "{\"later\": {\"a\": 1}}");
        Ledger ledger = m.loadLedger();
        ledger.add(new Ledger.Payment(" RE-1 ", DAY_2026, new BigDecimal("10.00"), " "));
        ledger.save(m.ledgerFile());
        Assertions.assertTrue(Files.readString(m.ledgerFile()).contains("\"later\""));
        Assertions.assertEquals(ledger.paymentsOf("RE-1"), m.loadLedger().paymentsOf("RE-1"), "as it was added");
    }

    @Test
    void mergesReminderLevelsAndEmailTexts() {
        ReminderLevel.Texts text = new ReminderLevel.Texts("Subject", "Text");
        ReminderLevel.Texts otherText = new ReminderLevel.Texts("Other subject", "Text");
        ReminderLevel first = new ReminderLevel(7, 7, BigDecimal.ZERO, text, text);
        ReminderLevel last = new ReminderLevel(14, 7, new BigDecimal("5"), text, text);
        ReminderLevel fee = new ReminderLevel(7, 7, BigDecimal.TEN, text, text);
        List<ReminderLevel> before = List.of(first, last);

        Assertions.assertEquals(List.of(new ReminderLevel(9, 7, BigDecimal.TEN, text, otherText), last),
                ReminderLevel.merge(before, List.of(fee, new ReminderLevel(14, 7, new BigDecimal("5.00"), text, text)),
                        List.of(new ReminderLevel(9, 7, BigDecimal.ZERO, text, otherText), last)),
                "values of the same level");
        Assertions.assertEquals(List.of(first, last, first, fee),
                ReminderLevel.merge(before, List.of(first, last, fee), List.of(first, last, first)), "both added one");
        Assertions.assertEquals(List.of(fee),
                ReminderLevel.merge(before, List.of(first), List.of(fee, last)), "removed here");
        Assertions.assertEquals(List.of(first),
                ReminderLevel.merge(before, before, List.of(first)), "removed by the other program");
        Assertions.assertEquals(List.of(first, fee),
                ReminderLevel.merge(before, List.of(first, fee), List.of(first)), "removed there, but changed here");

        Assertions.assertEquals(new EmailTexts("Mine", "Theirs", "Letter"), EmailTexts.merge(
                new EmailTexts("Subject", "Text", "Letter"), new EmailTexts("Mine", "Text", "Letter"),
                new EmailTexts("Subject", "Theirs", "Letter")));
    }

    @Test
    void lock() throws Exception {
        Business m = new Business(dir);
        Assertions.assertNull(m.lockOwner());
        m.lock();
        Assertions.assertNull(m.lockOwner(), "the own lock");
        m.unlock();
        Assertions.assertFalse(Files.exists(dir.resolve(Business.LOCK_FILE)));

        Files.writeString(dir.resolve(Business.LOCK_FILE), "someone@elsewhere (1)\n2026-01-01 10:00\n", StandardCharsets.UTF_8);
        Assertions.assertTrue(m.lockOwner().startsWith("someone@elsewhere"));
        m.unlock();
        Assertions.assertTrue(Files.exists(dir.resolve(Business.LOCK_FILE)), "the lock of another program stays");
        m.lock();
        Assertions.assertNull(m.lockOwner(), "taken over");
    }
}
