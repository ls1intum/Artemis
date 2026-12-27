package de.tum.cit.aet.artemis.exam.service.summary;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;

import org.jspecify.annotations.Nullable;

import de.tum.cit.aet.artemis.exam.dto.summary.pdf.ExamSummaryDocumentDTO.TruncationDTO;

/**
 * Cuts a text that is too long for the document, and keeps how much is missing and the hash of the full text, so that the document never shortens anything silently.
 */
final class ExamSummaryTextLimiter {

    /** The most characters of an answer of a student. Artemis accepts answers of 30,000 characters, so this only cuts what was stored under older limits. */
    static final int MAX_ANSWER_LENGTH = 100_000;

    /** The most characters of one feedback. The output of a failing test can be megabytes long. */
    static final int MAX_FEEDBACK_LENGTH = 10_000;

    /** The most characters of a markdown text. */
    static final int MAX_MARKDOWN_LENGTH = 200_000;

    /**
     * @param text       the text that is printed
     * @param truncation what is left out, null if the text is complete
     */
    record LimitedText(@Nullable String text, @Nullable TruncationDTO truncation) {
    }

    private ExamSummaryTextLimiter() {
    }

    static LimitedText limit(@Nullable String text, int maxLength) {
        if (text == null || text.length() <= maxLength) {
            return new LimitedText(text, null);
        }
        // a surrogate pair at the cut stays whole
        int end = Character.isHighSurrogate(text.charAt(maxLength - 1)) ? maxLength - 1 : maxLength;
        return new LimitedText(text.substring(0, end), new TruncationDTO(text.length() - end, sha256(text)));
    }

    static String sha256(String text) {
        return HexFormat.of().formatHex(digest().digest(text.getBytes(StandardCharsets.UTF_8)));
    }

    static MessageDigest digest() {
        try {
            return MessageDigest.getInstance("SHA-256");
        }
        catch (NoSuchAlgorithmException e) {
            // SHA-256 is required of every Java platform
            throw new IllegalStateException(e);
        }
    }
}
