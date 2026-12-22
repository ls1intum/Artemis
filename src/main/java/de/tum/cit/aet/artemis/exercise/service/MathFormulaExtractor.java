package de.tum.cit.aet.artemis.exercise.service;

import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Extracts LaTeX math formulas from markdown and restores them as KaTeX-renderable placeholders.
 * <p>
 * Three responsibilities:
 * <ul>
 * <li>{@link #applyCompatibility(String)}: ports the Angular {@code FormulaCompatibilityPlugin} so authors
 * can write lines that mix inline math with surrounding text using {@code $$...$$}.</li>
 * <li>{@link #extract(String, List)}: replaces display and inline formulas with opaque placeholders so
 * downstream CommonMark rendering does not mangle them.</li>
 * <li>{@link #restore(String, List)}: replaces placeholders with {@code <span class="katex-formula">} elements
 * that the client-side KaTeX script picks up.</li>
 * </ul>
 */
public final class MathFormulaExtractor {

    private static final String PLACEHOLDER_PREFIX = "\u0000MATH_";

    private static final String PLACEHOLDER_SUFFIX = "\u0000";

    /** Parsed formula held between extraction and restoration. */
    public record Formula(String latex, boolean displayMode) {
    }

    private MathFormulaExtractor() {
    }

    /**
     * Normalizes authoring quirks so downstream extraction sees a consistent formula syntax.
     * If a line contains {@code $$...$$} mixed with surrounding text, rewrite every {@code $$} on that
     * line to a single {@code $} (making it inline math). Also normalizes {@code \\begin}/{@code \\end}
     * to {@code \begin}/{@code \end}.
     * <p>
     * Split on LF alone, and the body of the formula may hold no dollar sign, because this mirrors the client's
     * {@code FormulaCompatibilityPlugin} - {@code text.split('\n')} and {@code /.+\$\$[^$]+\$\$|\$\$[^$]+\$\$.+/} - and
     * the two renderers have to agree on what an author's markdown means. Text on the other side of a bare carriage
     * return does not count as surrounding text, because the client's {@code .} matches no line terminator either; see
     * {@link #usesInlineConvention}.
     *
     * @param markdown the markdown source
     * @return the markdown with formula-authoring quirks normalized
     */
    public static String applyCompatibility(String markdown) {
        String[] lines = markdown.split("\n", -1);
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < lines.length; i++) {
            String line = lines[i];
            if (usesInlineConvention(withoutCarriageReturn(line))) {
                line = line.replace("$$", "$");
            }
            if (line.contains("\\\\begin") || line.contains("\\\\end")) {
                line = line.replace("\\\\begin", "\\begin").replace("\\\\end", "\\end");
            }
            if (i > 0) {
                sb.append("\n");
            }
            sb.append(line);
        }
        return sb.toString();
    }

    /**
     * Replaces display and inline math formulas with opaque placeholders appended to {@code formulas}.
     * Display math is extracted before inline math so {@code $$...$$} does not get split by the inline pattern.
     *
     * @param markdown the markdown to process
     * @param formulas the list to append extracted formulas to; placeholders in the return value are
     *                     indexed by position in this list
     * @return markdown with formulas replaced by placeholders
     */
    public static String extract(String markdown, List<Formula> formulas) {
        String text = extractDisplayMath(markdown, formulas);
        StringBuilder result = new StringBuilder(text.length());
        int copied = 0;
        int open = -1;
        for (int i = 0; i < text.length(); i++) {
            char current = text.charAt(i);
            if (current == '\n' || current == '\r' || current == '\0') {
                open = -1;
            }
            else if (current == '\\' && i + 1 < text.length() && (text.charAt(i + 1) == '$' || text.charAt(i + 1) == '\\')) {
                i++;
            }
            else if (current == '$') {
                if (text.startsWith("$$", i)) {
                    open = -1;
                    i++;
                }
                else if (open >= 0 && !Character.isWhitespace(text.charAt(i - 1)) && (i + 1 == text.length() || !Character.isDigit(text.charAt(i + 1)))) {
                    result.append(text, copied, open).append(PLACEHOLDER_PREFIX).append(formulas.size()).append(PLACEHOLDER_SUFFIX);
                    formulas.add(new Formula(text.substring(open + 1, i), false));
                    copied = i + 1;
                    open = -1;
                }
                else {
                    open = i + 1 < text.length() && !Character.isWhitespace(text.charAt(i + 1)) ? i : -1;
                }
            }
        }
        return result.append(text, copied, text.length()).toString();
    }

    /**
     * Scan each line once. A display can span consecutive nonblank lines. Its opening delimiter must start
     * the first line and its closing delimiter must end the last. A new complete display supersedes an
     * unmatched opening delimiter. Copy untouched spans directly to retain CR, LF and CRLF.
     */
    private static String extractDisplayMath(String markdown, List<Formula> formulas) {
        StringBuilder result = new StringBuilder(markdown.length());
        int open = -1;
        int copied = 0;
        int start = 0;
        while (start < markdown.length()) {
            int end = indexOfLineTerminator(markdown, start);
            if (end < 0) {
                end = markdown.length();
            }
            String line = markdown.substring(start, end);
            if (line.isBlank()) {
                open = -1;
            }
            if (line.startsWith("$$") && (open < 0 || line.length() > 2)) {
                open = start;
            }
            int closing = line.indexOf("$$", open == start ? 2 : 0);
            if (open >= 0 && closing >= 0) {
                if (closing + 2 == line.length()) {
                    String latex = markdown.substring(open + 2, end - 2).trim();
                    if (!latex.isEmpty()) {
                        result.append(markdown, copied, open).append(PLACEHOLDER_PREFIX).append(formulas.size()).append(PLACEHOLDER_SUFFIX);
                        formulas.add(new Formula(latex, true));
                        copied = end;
                    }
                }
                open = -1;
            }
            start = end + (markdown.startsWith("\r\n", end) ? 2 : 1);
        }
        return result.append(markdown, copied, markdown.length()).toString();
    }

    /**
     * @param text the text to scan
     * @param from where to start scanning
     * @return the index of the next CR or LF at or after {@code from}, or {@code -1} when the rest holds neither
     */
    private static int indexOfLineTerminator(String text, int from) {
        for (int position = from; position < text.length(); position++) {
            char character = text.charAt(position);
            if (character == '\n' || character == '\r') {
                return position;
            }
        }
        return -1;
    }

    /**
     * Whether a line uses the inline convention, i.e. holds a {@code $$...$$} formula that shares its line with other
     * text.
     * <p>
     * A bare carriage return ends the text that can surround a formula, even though the line was split on LF alone. The
     * client's {@code /.+\$\$[^$]+\$\$|\$\$[^$]+\$\$.+/} says the same with {@code .}, which matches no line terminator in
     * either language, so {@code before\r$$x^2$$\rafter} is not the inline convention for it either. It matters beyond
     * matching the client: {@link #extractDisplayMath} ends a line on a bare CR, so rewriting such a formula to single
     * dollars here would turn display math into inline math before the extraction ever saw it.
     * <p>
     * A match anywhere in the line rewrites the whole line, including across a carriage return, because that is what the
     * client does with the line it tested.
     *
     * @param line the line to inspect, without a trailing carriage return
     * @return true if any carriage-return-delimited segment of the line uses the inline convention
     */
    private static boolean usesInlineConvention(String line) {
        for (String segment : line.split("\r", -1)) {
            int[] span = findInlineConventionSpan(segment);
            // The inline convention means the formula shares its segment with other text, i.e. the span does not cover it.
            if (span != null && (span[0] > 0 || span[1] < segment.length())) {
                return true;
            }
        }
        return false;
    }

    /**
     * Finds the first {@code $$...$$} span whose body holds at least one character and no dollar sign - the shape that the
     * inline convention of {@link #applyCompatibility} rewrites to single dollars.
     * <p>
     * A body with a dollar sign is deliberately excluded, as it was by the pattern this replaces. Rewriting such a formula
     * to {@code $...$} would hand the inline pattern a body it cannot represent, and the formula would come out cut off at
     * the inner dollar - worse than leaving the line as the author wrote it.
     *
     * @param line the line to scan, without its line terminator
     * @return the index of the opening {@code $$} and the index just past the closing one, or {@code null} when the line
     *         holds no such span
     */
    private static int[] findInlineConventionSpan(String line) {
        int open = line.indexOf("$$");
        while (open >= 0) {
            int bodyEnd = open + 2;
            while (bodyEnd < line.length() && line.charAt(bodyEnd) != '$') {
                bodyEnd++;
            }
            boolean closed = bodyEnd + 1 < line.length() && line.charAt(bodyEnd) == '$' && line.charAt(bodyEnd + 1) == '$';
            if (bodyEnd > open + 2 && closed) {
                return new int[] { open, bodyEnd + 2 };
            }
            // Try the next opening delimiter, the way the engine retried each start position.
            open = line.indexOf("$$", open + 1);
        }
        return null;
    }

    /**
     * @param line a line as split on {@code \n}
     * @return the line without a trailing carriage return, so that a CRLF document is treated like an LF one
     */
    private static String withoutCarriageReturn(String line) {
        return line.endsWith("\r") ? line.substring(0, line.length() - 1) : line;
    }

    /**
     * Matches a rendered but still empty formula placeholder, capturing its attributes as written.
     * <p>
     * Deliberately indifferent to attribute order and to whitespace between the tags: the element is written by
     * {@link #restore} but reaches this point through CommonMark and jsoup, and a serializer that reordered the attributes
     * or inserted whitespace would otherwise turn the fallback off silently rather than visibly.
     */
    private static final Pattern EMPTY_FORMULA_SPAN = Pattern.compile("<span([^>]*\\bclass=\"katex-formula\"[^>]*)>\\s*</span>");

    /** Reads the escaped formula source out of the attributes captured by {@link #EMPTY_FORMULA_SPAN}. */
    private static final Pattern DATA_FORMULA_ATTRIBUTE = Pattern.compile("\\bdata-formula=\"([^\"]*)\"");

    /**
     * Copies each formula's source into its placeholder as visible text, so that a document rendered without JavaScript
     * shows the formula source instead of nothing.
     * <p>
     * This deliberately runs <em>after</em> CommonMark rather than in {@link #restore}: inside the markdown the text would
     * be parsed as markdown, which strips the backslashes (turning {@code x\,dx} into {@code x,dx}) and reads underscores
     * as emphasis. The escaped attribute value is copied verbatim rather than unescaped and re-escaped, because HTML
     * attribute escaping is already valid as element text.
     * <p>
     * KaTeX replaces the element's content when it renders, so this text is only ever seen when no script runs.
     *
     * @param html the rendered HTML
     * @return the HTML with every formula placeholder carrying its own source as text
     */
    public static String fillFormulaSourceAsFallback(String html) {
        Matcher matcher = EMPTY_FORMULA_SPAN.matcher(html);
        StringBuilder result = new StringBuilder();
        while (matcher.find()) {
            String attributes = matcher.group(1);
            Matcher source = DATA_FORMULA_ATTRIBUTE.matcher(attributes);
            if (!source.find()) {
                // No source to show. Left as it is, which the next appendReplacement copies over unchanged.
                continue;
            }
            String escapedSource = source.group(1);
            // The opening tag is reproduced as written, so nothing depends on how the attributes were spelled.
            matcher.appendReplacement(result, Matcher.quoteReplacement("<span" + attributes + ">" + escapedSource + "</span>"));
        }
        matcher.appendTail(result);
        return result.toString();
    }

    /** A part of a text that holds placeholders: plain text, or a formula that {@link #extract} took out. */
    public sealed interface Segment {

        /** @param text the text between two formulas */
        record Text(String text) implements Segment {
        }

        /** @param formula the formula at this position */
        record FormulaAt(Formula formula) implements Segment {
        }
    }

    /**
     * Cuts a text, which was part of the markdown given to {@link #extract}, at the placeholders.
     *
     * @param text     the text holding placeholders
     * @param formulas the list {@link #extract} appended to
     * @return the text and formula parts in the order of the text; a placeholder that was not handed out stays in the text
     */
    public static List<Segment> splitAtFormulas(String text, List<Formula> formulas) {
        return IndexedPlaceholders.split(text, PLACEHOLDER_PREFIX, PLACEHOLDER_SUFFIX, formulas.size(), Segment.Text::new, index -> new Segment.FormulaAt(formulas.get(index)));
    }

    /**
     * Puts the formulas back as the source they were written as, for text that is not math, such as a code block.
     * The delimiters are the ones of the formula's mode; spaces inside {@code $$ $$} are not restored.
     *
     * @param text     the text holding placeholders
     * @param formulas the list {@link #extract} appended to
     * @return the text with every placeholder replaced by {@code $latex$} or {@code $$latex$$}
     */
    public static String restoreAsSource(String text, List<Formula> formulas) {
        return IndexedPlaceholders.replaceAll(text, PLACEHOLDER_PREFIX, PLACEHOLDER_SUFFIX, formulas.size(), index -> {
            Formula formula = formulas.get(index);
            String delimiter = formula.displayMode() ? "$$" : "$";
            return delimiter + formula.latex() + delimiter;
        });
    }

    /**
     * Replaces the placeholders produced by {@link #extract} with {@code <span class="katex-formula">}
     * elements that client-side KaTeX can render. The LaTeX source is HTML-escaped for attribute context.
     *
     * @param html     the HTML containing placeholders
     * @param formulas the list of formulas indexed by placeholder position
     * @return the HTML with placeholders replaced by KaTeX-ready span elements
     */
    public static String restore(String html, List<Formula> formulas) {
        return IndexedPlaceholders.replaceAll(html, PLACEHOLDER_PREFIX, PLACEHOLDER_SUFFIX, formulas.size(), index -> {
            Formula formula = formulas.get(index);
            return "<span class=\"katex-formula\" data-formula=\"" + HtmlEscaper.escapeAttribute(formula.latex()) + "\" data-display-mode=\"" + formula.displayMode()
                    + "\"></span>";
        });
    }
}
