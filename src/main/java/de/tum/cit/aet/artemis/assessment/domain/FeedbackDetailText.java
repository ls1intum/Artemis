package de.tum.cit.aet.artemis.assessment.domain;

import static de.tum.cit.aet.artemis.core.config.Constants.FEEDBACK_DETAIL_TEXT_SOFT_MAX_LENGTH;
import static de.tum.cit.aet.artemis.core.config.Constants.FEEDBACK_PREVIEW_TEXT_MAX_LENGTH;

import org.apache.commons.lang3.StringUtils;
import org.jspecify.annotations.Nullable;

import de.tum.cit.aet.artemis.assessment.config.FeedbackConfiguration;
import de.tum.cit.aet.artemis.core.config.Constants;

/**
 * Splits the detail text of a feedback into what is kept inline and what is kept as long feedback.
 * <p>
 * A text of up to {@link Constants#FEEDBACK_DETAIL_TEXT_SOFT_MAX_LENGTH} characters stays inline. Of a longer one only a short preview stays inline.
 *
 * @param detailText the inline text: the whole text, or the preview of a long one
 * @param longText   the text of the long feedback, {@code null} if the whole text is inline
 */
public record FeedbackDetailText(@Nullable String detailText, @Nullable String longText) {

    private static final String PREVIEW_MARKER = " [...]";

    private static final String TRUNCATION_MARKER = "\n\n[Feedback truncated: exceeded maximum length]";

    /**
     * Applies the length rules to a detail text.
     *
     * @param text the whole detail text, may be {@code null}
     * @return the inline text and, for a long text, the long feedback
     */
    public static FeedbackDetailText of(@Nullable String text) {
        if (text == null || text.length() <= FEEDBACK_DETAIL_TEXT_SOFT_MAX_LENGTH) {
            return new FeedbackDetailText(text, null);
        }
        String preview = StringUtils.truncate(text, FEEDBACK_PREVIEW_TEXT_MAX_LENGTH - PREVIEW_MARKER.length()) + PREVIEW_MARKER;
        return new FeedbackDetailText(preview, limitLongText(text));
    }

    public boolean isLong() {
        return longText != null;
    }

    /**
     * Cuts a long text off at the configured maximum length (default: 20,000) and appends a marker that says so.
     * <p>
     * Feedback is normally well below 1,000 characters. Very long texts almost always come from faulty test cases (e.g. infinite loops, excessive logging or repeated stack
     * traces). They do not help students, but would take a lot of space in the database.
     */
    private static String limitLongText(String text) {
        int maxLength = FeedbackConfiguration.getMaxFeedbackLengthStatic();
        if (text.length() <= maxLength) {
            return text;
        }
        return text.substring(0, Math.max(0, maxLength - TRUNCATION_MARKER.length())) + TRUNCATION_MARKER;
    }
}
