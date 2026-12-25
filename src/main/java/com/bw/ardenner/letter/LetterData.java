package com.bw.ardenner.letter;

import com.bw.ardenner.Errors;
import com.bw.ardenner.I18n;
import com.bw.ardenner.invoice.Party;
import com.fasterxml.jackson.annotation.JsonIgnore;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.annotation.JsonPropertyOrder;
import com.fasterxml.jackson.annotation.JsonSetter;
import com.fasterxml.jackson.annotation.Nulls;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.ObjectReader;
import com.fasterxml.jackson.databind.ObjectWriter;

import java.io.IOException;
import java.time.LocalDate;

/**
 * A letter: sender, recipient, the information block (references, date) and the text with subject, salutation, closing
 * and signer. Text values are null or blank if not set.<br>
 * The subject, the salutation, the text, the closing and the signer may contain fields ({@link com.bw.ardenner.template.TextTemplate}),
 * e.g. the name of the recipient.
 */
@JsonPropertyOrder({"format", "version", "language", "template", "date", "yourReference", "ourReference", "subject",
        "salutation", "body", "closing", "signer", "sender", "recipient"})
public class LetterData {

    /**
     * The value of "format", it tells the data of a letter from other JSON files.
     */
    public static final String FORMAT = "ardenner-letter";

    /**
     * The version this program writes and reads.
     */
    public static final int VERSION = 1;

    private static final ObjectMapper MAPPER = new ObjectMapper()
            .configure(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES, false)
            .setDefaultPropertyInclusion(JsonInclude.Value.construct(JsonInclude.Include.NON_EMPTY, JsonInclude.Include.NON_EMPTY));
    private static final ObjectWriter WRITER = MAPPER.writerFor(LetterData.class).withDefaultPrettyPrinter();
    private static final ObjectReader READER = MAPPER.readerFor(LetterData.class);

    // Of the parties only what belongs to the letter: not the settings of a preset (its label, the payment defaults,
    // the text templates of a seller and the roles).
    @JsonSetter(nulls = Nulls.SKIP)
    @JsonIgnoreProperties({"label", "paymentTerms", "paymentDays", "referenceTemplate", "termsTemplate",
            "noteTemplate", "asSeller", "asBuyer"})
    public Party sender = new Party();

    @JsonSetter(nulls = Nulls.SKIP)
    @JsonIgnoreProperties({"label", "paymentTerms", "paymentDays", "referenceTemplate", "termsTemplate",
            "noteTemplate", "asSeller", "asBuyer"})
    public Party recipient = new Party();

    @JsonIgnore
    public LocalDate date;

    public String yourReference;
    public String ourReference;
    public String subject;
    public String salutation;
    public String body;
    public String closing;
    public String signer;

    /**
     * The printed language ("de" or "en").
     */
    public String language = "de";

    /**
     * The file name of the template the letter was written with, null for the empty page. Only the name: the folder
     * would tell the recipient about the computer of the sender.
     */
    public String template;

    /**
     * Thrown if the data of a letter can't be read.
     */
    public static class LetterException extends IOException {
        public LetterException(String message) {
            super(message);
        }
    }

    @JsonProperty("format")
    private String jsonFormat() {
        return FORMAT;
    }

    @JsonProperty("version")
    private int jsonVersion() {
        return VERSION;
    }

    // The date as text: Jackson needs an additional module for java.time.
    @JsonProperty("date")
    private String jsonDate() {
        return date == null ? null : date.toString();
    }

    @JsonProperty("date")
    private void jsonDate(String text) {
        date = text == null ? null : LocalDate.parse(text);
    }

    /**
     * The data as JSON.
     */
    public byte[] toJson() {
        try {
            return WRITER.writeValueAsBytes(this);
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
    }

    /**
     * Reads the data of a letter.
     *
     * @throws LetterException If it is no letter or not valid.
     */
    public static LetterData fromJson(byte[] json) throws LetterException {
        JsonNode root;
        try {
            root = MAPPER.readTree(json);
        } catch (IOException e) {
            throw new LetterException(Errors.reason(e));
        }
        if (root == null || !root.isObject() || !FORMAT.equals(root.path("format").asText(null)))
            throw new LetterException(I18n.t("letter.invalid"));
        if (root.path("version").asInt(VERSION) > VERSION)
            throw new LetterException(I18n.t("letter.newerVersion"));
        try {
            return READER.readValue(root);
        } catch (IOException e) {
            throw new LetterException(I18n.t("letter.invalid"));
        }
    }
}
