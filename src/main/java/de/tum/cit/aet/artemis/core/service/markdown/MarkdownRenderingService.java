package de.tum.cit.aet.artemis.core.service.markdown;

import static de.tum.cit.aet.artemis.core.config.Constants.PROFILE_CORE;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.commonmark.Extension;
import org.commonmark.ext.autolink.AutolinkExtension;
import org.commonmark.ext.gfm.alerts.AlertsExtension;
import org.commonmark.ext.gfm.strikethrough.StrikethroughExtension;
import org.commonmark.ext.gfm.tables.TablesExtension;
import org.commonmark.node.FencedCodeBlock;
import org.commonmark.parser.Parser;
import org.commonmark.renderer.html.HtmlRenderer;
import org.jsoup.Jsoup;
import org.jsoup.nodes.Document;
import org.jsoup.nodes.Element;
import org.jsoup.safety.Safelist;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.MessageSource;
import org.springframework.context.annotation.Lazy;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Service;

import de.tum.cit.aet.artemis.core.service.markdown.MathFormulaExtractor.Formula;
import de.tum.cit.aet.artemis.core.service.markdown.MathRenderingService.Outcome;
import de.tum.cit.aet.artemis.core.util.ImageHostPolicy;

/**
 * Renders the Markdown dialect of Artemis as sanitized HTML: CommonMark with tables, strikethrough, alerts and links, formulas and drawings. Problem statements add tasks and
 * PlantUML diagrams on top of it, see {@code ProblemStatementRenderingService}.
 */
@Profile(PROFILE_CORE)
@Lazy
@Service
public class MarkdownRenderingService {

    /** The most formulas that {@link MathRenderingService} draws in one call. */
    private static final int FORMULAS_PER_CALL = 256;

    private static final String SVG_PLACEHOLDER_PREFIX = "<span class=\"artemis-svg-placeholder\" data-svg-index=\"";

    private static final String PLACEHOLDER_SUFFIX = "\"></span>";

    private static final Pattern DRAWING = Pattern.compile("<svg[\\s>][\\s\\S]*?</svg>", Pattern.CASE_INSENSITIVE);

    private static final Safelist HTML_SAFELIST = buildSafelist();

    private static final List<Extension> EXTENSIONS = List.of(TablesExtension.create(), StrikethroughExtension.builder().requireTwoTildes(true).build(), AutolinkExtension.create(),
            AlertsExtension.builder().allowCustomTitles(true).allowNestedAlerts(true).build());

    private static final Parser PARSER = Parser.builder().extensions(EXTENSIONS).build();

    private static final Parser PARSER_WITHOUT_HTML = HtmlAsTextParser.configure(Parser.builder().extensions(EXTENSIONS)).build();

    private static final Parser CODE_ONLY_PARSER = Parser.builder().enabledBlockTypes(Set.of(FencedCodeBlock.class)).inlineParserFactory(_ -> new CodeOnlyInlineParser()).build();

    /** Stands for an opening bracket in a text about code, in which the parser would otherwise read and remove definitions of links. */
    private static final char BRACKET = '\uE000';

    private final MathRenderingService mathRenderingService;

    private final MessageSource messageSource;

    private final String serverUrl;

    private final ImageHostPolicy imageHostPolicy;

    private final HtmlRenderer renderer;

    private final HtmlRenderer rendererWithLineBreaks;

    public MarkdownRenderingService(MathRenderingService mathRenderingService, MessageSource messageSource, @Value("${server.url}") String serverUrl,
            @Value("${info.allowedImageHosts:}") String allowedImageHosts) {
        this.mathRenderingService = mathRenderingService;
        this.messageSource = messageSource;
        this.serverUrl = serverUrl;
        this.imageHostPolicy = ImageHostPolicy.of(allowedImageHosts, serverUrl);
        this.renderer = rendererBuilder(serverUrl).build();
        this.rendererWithLineBreaks = rendererBuilder(serverUrl).softbreak("<br>\n").build();
    }

    private static HtmlRenderer.Builder rendererBuilder(String serverUrl) {
        return HtmlRenderer.builder().extensions(EXTENSIONS).attributeProviderFactory(_ -> new MarkdownRelativeToAbsolutePathAttributeProvider(serverUrl));
    }

    /**
     * A text to render.
     *
     * @param markdown the Markdown as the author wrote it
     * @param format   how to read it
     */
    public record Text(String markdown, MarkdownFormat format) {
    }

    /**
     * A rendered text.
     *
     * @param html     the sanitized HTML
     * @param complete false if the formula service did not answer, so that the HTML shows the source of formulas
     */
    public record RenderedText(String html, boolean complete) {
    }

    /** A formula, counted in reading order, that is shown as its source, and the reason. */
    public record FormulaIssue(int occurrence, String code) {
    }

    /**
     * Renders the texts of a page together, so that all their formulas need as few calls of the formula service as possible.
     *
     * @param texts    the texts
     * @param locale   the language of messages about formulas
     * @param darkMode whether formulas are drawn for the dark theme
     * @return the rendered texts in the same order
     */
    public List<RenderedText> render(List<Text> texts, Locale locale, boolean darkMode) {
        String marker = newFormulaMarker();
        List<Formula> formulas = new ArrayList<>();
        List<String> documents = new ArrayList<>();
        for (Text text : texts) {
            if (text.format() == MarkdownFormat.CODE_ONLY) {
                documents.add(toHtml(text.markdown(), text.format()));
                continue;
            }
            List<String> code = new ArrayList<>();
            List<String> drawings = new ArrayList<>();
            int firstFormula = formulas.size();
            // NUL delimits the placeholders, so a text cannot bring its own
            String source = text.markdown().replace('\0', '\uFFFD');
            source = text.format() == MarkdownFormat.NO_HTML ? MarkdownCodeMask.maskWithoutHtml(source, code) : extractDrawings(MarkdownCodeMask.mask(source, code), drawings);
            source = MathFormulaExtractor.extract(MathFormulaExtractor.applyCompatibility(source), formulas);
            formulas.subList(firstFormula, formulas.size()).replaceAll(formula -> new Formula(MarkdownCodeMask.restore(formula.latex(), code), formula.displayMode()));
            source = markFormulas(MarkdownCodeMask.restore(source, code), marker, formulas.size());
            documents.add(insertDrawings(toHtml(source, text.format()), drawings));
        }
        List<List<FormulaIssue>> issues = texts.stream().map(_ -> (List<FormulaIssue>) new ArrayList<FormulaIssue>()).toList();
        List<String> html = insertFormulas(documents, marker, formulas, locale, darkMode, issues);
        List<RenderedText> rendered = new ArrayList<>();
        for (int i = 0; i < html.size(); i++) {
            rendered.add(new RenderedText(html.get(i), issues.get(i).stream().noneMatch(issue -> "UNAVAILABLE".equals(issue.code()))));
        }
        return rendered;
    }

    /**
     * Converts Markdown, in which formulas and drawings are already replaced by placeholders, to sanitized HTML.
     *
     * @param markdown the Markdown
     * @param format   how to read it
     * @return the sanitized HTML
     */
    public String toHtml(String markdown, MarkdownFormat format) {
        String html = switch (format) {
            case STANDARD -> renderer.render(PARSER.parse(markdown));
            case LINE_BREAKS -> rendererWithLineBreaks.render(PARSER.parse(markdown));
            case NO_HTML -> renderer.render(PARSER_WITHOUT_HTML.parse(markdown));
            case CODE_ONLY -> renderer.render(CODE_ONLY_PARSER.parse(markdown.replace('[', BRACKET))).replace(BRACKET, '[');
        };
        // Without this setting, the sanitizer joins the spaces and line breaks of the text, which some pages show as typed.
        var output = new Document.OutputSettings().prettyPrint(false);
        // The sanitizer makes every address absolute. A link to a section of the text has to stay on the page.
        String cleanedHtml = Jsoup.clean(html, serverUrl, HTML_SAFELIST, output).replace("href=\"" + serverUrl + "#", "href=\"#").stripTrailing();
        if (imageHostPolicy.isOpen()) {
            return cleanedHtml;
        }
        var document = Jsoup.parseBodyFragment(cleanedHtml);
        imageHostPolicy.removeDisallowedImages(document.body());
        document.outputSettings().prettyPrint(false);
        return document.body().html();
    }

    /** @return the start of a placeholder that no author can guess, so that a text cannot ask for the image of another formula */
    public static String newFormulaMarker() {
        return HtmlAsTextParser.FORMULA_START + UUID.randomUUID() + "-";
    }

    /**
     * Turns the formula placeholders of {@link MathFormulaExtractor} into elements that survive the conversion to HTML.
     *
     * @param markdown the Markdown with placeholders
     * @param marker   the marker of this document
     * @param count    the number of formulas
     * @return the Markdown with an element for each formula
     */
    public static String markFormulas(String markdown, String marker, int count) {
        return IndexedPlaceholders.replaceAll(markdown, MathFormulaExtractor.PLACEHOLDER_PREFIX, MathFormulaExtractor.PLACEHOLDER_SUFFIX, count,
                index -> marker + index + PLACEHOLDER_SUFFIX);
    }

    /**
     * Draws the formulas and puts them into the documents. The images are added after the HTML of the author has been sanitized.
     *
     * @param documents the HTML documents with the elements of {@link #markFormulas}
     * @param marker    the marker of the documents
     * @param formulas  the formulas of all documents
     * @param locale    the language of messages about formulas
     * @param darkMode  whether formulas are drawn for the dark theme
     * @param issues    a list for each document, to which its formula problems are added
     * @return the documents with their formulas
     */
    public List<String> insertFormulas(List<String> documents, String marker, List<Formula> formulas, Locale locale, boolean darkMode, List<List<FormulaIssue>> issues) {
        if (formulas.isEmpty()) {
            return documents;
        }
        List<Outcome> outcomes = new ArrayList<>();
        // A single statement keeps the limit of the formula service. Several texts on one page must not take formulas away from each other.
        int perCall = documents.size() == 1 ? formulas.size() : FORMULAS_PER_CALL;
        for (int from = 0; from < formulas.size(); from += perCall) {
            outcomes.addAll(mathRenderingService.render(formulas.subList(from, Math.min(formulas.size(), from + perCall)), darkMode));
        }
        List<String> result = new ArrayList<>();
        for (int i = 0; i < documents.size(); i++) {
            var output = new FormulaOutput(locale, issues.get(i));
            result.add(
                    IndexedPlaceholders.replaceAll(documents.get(i), marker, PLACEHOLDER_SUFFIX, formulas.size(), index -> output.image(formulas.get(index), outcomes.get(index))));
        }
        return result;
    }

    /**
     * Takes out the drawings that an author wrote as SVG. They are shown as images, so that they cannot affect the page around them.
     *
     * @param markdown the Markdown with masked code
     * @param images   the list to append the images to
     * @return the Markdown with a placeholder for each drawing
     */
    public static String extractDrawings(String markdown, List<String> images) {
        Matcher matcher = DRAWING.matcher(markdown);
        StringBuilder result = new StringBuilder();
        while (matcher.find()) {
            String svg = SvgSanitizer.sanitize(matcher.group());
            images.add(svg == null ? "" : drawingAsImage(svg));
            matcher.appendReplacement(result, Matcher.quoteReplacement(drawingPlaceholder(images.size() - 1)));
        }
        return matcher.appendTail(result).toString();
    }

    /**
     * @param svg a sanitized drawing
     * @return an image element with the drawing, described by its labels
     */
    public static String drawingAsImage(String svg) {
        Element drawing = Jsoup.parse(svg, "", org.jsoup.parser.Parser.xmlParser()).selectFirst("svg");
        String labels = drawing == null ? "" : drawing.select("text").text();
        String source = svg;
        if (drawing != null && !drawing.hasAttr("xmlns")) {
            // Inside HTML the namespace is optional, a separate image is not shown without it
            source = drawing.attr("xmlns", "http://www.w3.org/2000/svg").outerHtml();
        }
        return "<img alt=\"" + HtmlEscaper.escapeAttribute(labels) + "\" src=\"data:image/svg+xml;base64,"
                + Base64.getEncoder().encodeToString(source.getBytes(StandardCharsets.UTF_8)) + "\">";
    }

    /**
     * @param index the position of the drawing in the list of the document
     * @return the element that {@link #insertDrawings} replaces by the drawing
     */
    public static String drawingPlaceholder(int index) {
        return SVG_PLACEHOLDER_PREFIX + index + PLACEHOLDER_SUFFIX;
    }

    /**
     * @param html     the sanitized HTML with placeholders
     * @param drawings the drawings
     * @return the HTML with the drawings, which the sanitizer would have removed
     */
    public static String insertDrawings(String html, List<String> drawings) {
        return IndexedPlaceholders.replaceAll(html, SVG_PLACEHOLDER_PREFIX, PLACEHOLDER_SUFFIX, drawings.size(), drawings::get);
    }

    /** Bound repeated images as well as distinct formulas. Build markup only after author HTML and ordinary image URLs have been sanitized. */
    private final class FormulaOutput {

        private final Locale locale;

        private final List<FormulaIssue> issues;

        private int remainingBytes = 12 * 1024 * 1024;

        private int occurrence;

        private FormulaOutput(Locale locale, List<FormulaIssue> issues) {
            this.locale = locale;
            this.issues = issues;
        }

        private String image(Formula formula, Outcome outcome) {
            int index = occurrence++;
            String delimiter = formula.displayMode() ? "$$" : "$";
            String source = delimiter + formula.latex() + delimiter;
            if (outcome.svg() == null || 4 * ((outcome.svg().length() + 2) / 3) > remainingBytes) {
                String code = outcome.error() == null ? "LIMIT" : outcome.error();
                issues.add(new FormulaIssue(index, code));
                String reason = messageSource.getMessage("exercise.problemStatement.math." + code, null, code, locale);
                return "<span class=\"artemis-math-error\" title=\"" + HtmlEscaper.escapeAttribute(reason) + "\" data-math-error=\"" + code + "\">" + HtmlEscaper.escapeText(source)
                        + "</span>";
            }
            String encoded = Base64.getEncoder().encodeToString(outcome.svg().getBytes(StandardCharsets.US_ASCII));
            remainingBytes -= encoded.length();
            String style = "width:" + outcome.widthEm() + "em;height:auto;max-width:none;vertical-align:bottom";
            // The same size as the formulas that KaTeX renders in the browser.
            String wrapper = "font-size:1.21em;" + (formula.displayMode() ? "display:block;text-align:center;overflow-x:auto"
                    : "display:inline-block;max-width:100%;overflow-x:auto;line-height:0;vertical-align:" + (-outcome.depthEm()) + "em");
            return "<span class=\"artemis-math\" style=\"" + wrapper + "\"><img alt=\"" + HtmlEscaper.escapeAttribute(formula.latex()) + "\" title=\""
                    + HtmlEscaper.escapeAttribute(source) + "\" style=\"" + style + "\" src=\"data:image/svg+xml;base64," + encoded + "\"></span>";
        }
    }

    private static Safelist buildSafelist() {
        Safelist safelist = Safelist.relaxed();
        safelist.addAttributes("div", "data-diagram-id", "data-result");
        safelist.addAttributes("span", "data-task-name", "data-test-ids", "data-test-refs", "data-test-status", "data-feedback", "data-svg-index", "data-formula",
                "data-display-mode");
        // The formatting that the Markdown editor offers and that the web app has always shown.
        safelist.addTags("del", "s", "ins", "mark", "kbd", "center", "font", "hr", "details", "summary", "video", "audio", "source", "abbr", "samp", "var", "dfn", "time", "bdi",
                "bdo", "wbr", "figure", "figcaption", "picture", "section", "article", "aside", "header", "footer", "main", "nav", "address", "big", "tt", "menu");
        safelist.addAttributes(":all", "class", "id", "title", "dir", "lang", "role", "tabindex", "aria-label", "hidden");
        // The number of a source in an answer of Iris, which the web app makes clickable.
        safelist.addAttributes("sup", "data-n");
        safelist.addAttributes("a", "name");
        safelist.addAttributes("font", "color", "size", "face");
        for (String tag : List.of("div", "p", "h1", "h2", "h3", "h4", "h5", "h6", "hr", "table", "thead", "tbody", "tfoot", "tr", "td", "th")) {
            safelist.addAttributes(tag, "align");
        }
        for (String tag : List.of("table", "thead", "tbody", "tfoot", "tr", "td", "th")) {
            safelist.addAttributes(tag, "valign", "bgcolor", "height");
        }
        safelist.addAttributes("table", "border", "cellpadding", "cellspacing").addAttributes("hr", "width");
        safelist.addAttributes("audio", "loop", "muted", "autoplay").addAttributes("video", "loop", "muted", "autoplay");
        safelist.addAttributes("a", "download");
        safelist.addAttributes("ol", "reversed").addAttributes("li", "value");
        safelist.addProtocols("img", "src", "data");
        safelist.addAttributes("audio", "src", "controls").addProtocols("audio", "src", "http", "https");
        safelist.addAttributes("video", "poster").addProtocols("video", "poster", "http", "https");
        safelist.addAttributes("source", "srcset", "media");
        safelist.addAttributes("details", "open");
        safelist.addAttributes("video", "src", "controls", "width", "height").addProtocols("video", "src", "http", "https");
        safelist.addAttributes("source", "src", "type").addProtocols("source", "src", "http", "https");
        return safelist;
    }
}
