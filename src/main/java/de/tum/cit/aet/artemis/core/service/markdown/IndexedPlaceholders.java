package de.tum.cit.aet.artemis.core.service.markdown;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Function;
import java.util.function.IntFunction;

/**
 * Substitutes {@code <prefix><index><suffix>} placeholders in a single pass.
 * <p>
 * The renderer masks code blocks, formulas and diagrams as placeholders and puts them back afterwards. Doing that with one
 * {@link String#replace} per placeholder costs a pass over the whole document each time, which is quadratic in the number
 * of placeholders: a 60 KB line of alternating dollar signs produces one formula per pair and took over two seconds to put
 * back, against eight milliseconds for every other input of that size. Scanning once is linear.
 * <p>
 * The code block and formula placeholders are delimited by NUL, which {@code ProblemStatementRenderRequestDTO} rejects in
 * the request, so a document cannot bring its own. The PlantUML SVG placeholder is a plain {@code <span>} carrying
 * {@code data-svg-index}, which the safelist keeps, so an author who writes that span by hand does get an SVG substituted
 * into it. That is unchanged behaviour and bounded by {@code count}: an index that was never handed out stays as text, and
 * a hand-written one can only reproduce a diagram that the same document already renders.
 */
public final class IndexedPlaceholders {

    private IndexedPlaceholders() {
    }

    /**
     * @param text        the text holding the placeholders
     * @param prefix      the placeholder prefix, immediately followed by the decimal index
     * @param suffix      the placeholder suffix
     * @param count       how many placeholders were handed out; a higher index is not one of ours and stays as text
     * @param replacement supplies the replacement for an index
     * @return the text with every placeholder replaced
     */
    public static String replaceAll(String text, String prefix, String suffix, int count, IntFunction<String> replacement) {
        if (count == 0) {
            return text;
        }
        StringBuilder result = new StringBuilder(text.length());
        int copiedUpTo = 0;
        int start = text.indexOf(prefix);
        while (start >= 0) {
            int indexStart = start + prefix.length();
            int indexEnd = text.indexOf(suffix, indexStart);
            int index = indexEnd < 0 ? -1 : parseIndex(text, indexStart, indexEnd, count);
            if (index < 0) {
                // Not a placeholder of ours. Skipped over, so that the search cannot get stuck on it.
                start = text.indexOf(prefix, indexStart);
                continue;
            }
            result.append(text, copiedUpTo, start).append(replacement.apply(index));
            copiedUpTo = indexEnd + suffix.length();
            start = text.indexOf(prefix, copiedUpTo);
        }
        result.append(text, copiedUpTo, text.length());
        return result.toString();
    }

    /**
     * Cuts the text at its placeholders.
     *
     * @param text            the text holding the placeholders
     * @param prefix          the placeholder prefix, immediately followed by the decimal index
     * @param suffix          the placeholder suffix
     * @param count           how many placeholders were handed out; a higher index is not one of ours and stays as text
     * @param textPart        makes a part from the text between two placeholders; it is not called for an empty text
     * @param placeholderPart makes a part from the index of a placeholder
     * @param <T>             the type of the parts
     * @return the parts in the order of the text
     */
    static <T> List<T> split(String text, String prefix, String suffix, int count, Function<String, T> textPart, IntFunction<T> placeholderPart) {
        List<T> parts = new ArrayList<>();
        int copiedUpTo = 0;
        int start = count == 0 ? -1 : text.indexOf(prefix);
        while (start >= 0) {
            int indexStart = start + prefix.length();
            int indexEnd = text.indexOf(suffix, indexStart);
            int index = indexEnd < 0 ? -1 : parseIndex(text, indexStart, indexEnd, count);
            if (index < 0) {
                start = text.indexOf(prefix, indexStart);
                continue;
            }
            if (start > copiedUpTo) {
                parts.add(textPart.apply(text.substring(copiedUpTo, start)));
            }
            parts.add(placeholderPart.apply(index));
            copiedUpTo = indexEnd + suffix.length();
            start = text.indexOf(prefix, copiedUpTo);
        }
        if (copiedUpTo < text.length()) {
            parts.add(textPart.apply(text.substring(copiedUpTo)));
        }
        return parts;
    }

    /**
     * @return the decimal number between the two positions, or {@code -1} when it is not a number below {@code count}
     */
    private static int parseIndex(String text, int from, int to, int count) {
        if (from == to || to - from > 9) {
            return -1;
        }
        int index = 0;
        for (int position = from; position < to; position++) {
            int digit = Character.digit(text.charAt(position), 10);
            if (digit < 0) {
                return -1;
            }
            index = index * 10 + digit;
        }
        return index < count ? index : -1;
    }
}
