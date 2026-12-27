package de.tum.cit.aet.artemis.exercise.service;

import static de.tum.cit.aet.artemis.core.config.Constants.PROFILE_CORE;

import java.io.IOException;
import java.io.InputStream;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Base64;
import java.util.HashMap;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.function.UnaryOperator;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

import org.commonmark.ext.autolink.AutolinkExtension;
import org.commonmark.ext.gfm.alerts.AlertsExtension;
import org.commonmark.ext.gfm.strikethrough.StrikethroughExtension;
import org.commonmark.ext.gfm.tables.TablesExtension;
import org.commonmark.parser.Parser;
import org.commonmark.renderer.html.HtmlRenderer;
import org.jsoup.Jsoup;
import org.jsoup.safety.Safelist;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.MessageSource;
import org.springframework.context.annotation.Lazy;
import org.springframework.context.annotation.Profile;
import org.springframework.core.io.ClassPathResource;
import org.springframework.stereotype.Service;

import tools.jackson.core.JacksonException;
import tools.jackson.databind.json.JsonMapper;

import de.tum.cit.aet.artemis.core.exception.BadRequestAlertException;
import de.tum.cit.aet.artemis.core.service.FileService;
import de.tum.cit.aet.artemis.core.util.FilePathConverter;
import de.tum.cit.aet.artemis.core.util.FileUtil;
import de.tum.cit.aet.artemis.core.util.ImageHostPolicy;
import de.tum.cit.aet.artemis.exercise.domain.MathMode;
import de.tum.cit.aet.artemis.exercise.dto.RenderedProblemStatementDTO;
import de.tum.cit.aet.artemis.exercise.dto.RenderedProblemStatementDTO.MathDiagnosticDTO;
import de.tum.cit.aet.artemis.exercise.dto.ResultSummaryInputDTO;
import de.tum.cit.aet.artemis.exercise.dto.TestFeedbackInputDTO;
import de.tum.cit.aet.artemis.notification.service.notifications.MarkdownRelativeToAbsolutePathAttributeProvider;
import de.tum.cit.aet.artemis.programming.service.PlantUmlService;

/**
 * Stateless renderer for problem-statement markdown.
 * <p>
 * The client sends markdown plus optional test feedback, and this service returns a self-contained HTML
 * document ready for embedding. The pipeline, in order, is:
 * <ol>
 * <li>Mask fenced and inline code blocks so downstream passes do not process their contents.</li>
 * <li>Extract PlantUML diagrams, render them server-side via {@link PlantUmlService}, sanitize the SVG,
 * and replace each diagram with an opaque placeholder.</li>
 * <li>Apply math compatibility rewrites and extract math formulas to placeholders.</li>
 * <li>Expand {@code [task]} syntax into HTML task spans with feedback data.</li>
 * <li>Strip remaining {@code <testid>} wrappers from prose (code blocks are still masked, so code
 * examples keep theirs).</li>
 * <li>Restore masked code blocks; then restore math-formula placeholders.</li>
 * <li>Render CommonMark and re-inject the sanitized SVGs.</li>
 * <li>Wrap everything in a full HTML document, include KaTeX / embedded CSS / interactive JS as needed,
 * and compute a content hash.</li>
 * </ol>
 */
@Profile(PROFILE_CORE)
@Lazy
@Service
public class ProblemStatementRenderingService {

    private static final Logger log = LoggerFactory.getLogger(ProblemStatementRenderingService.class);

    /** The fixed pixel size PlantUML writes into a rendered diagram, which is dropped so the diagram scales. */
    private static final Pattern FIXED_SVG_SIZE = Pattern.compile("style=\"width:\\d+px;height:\\d+px;");

    private static final String RENDERER_VERSION = "1.1.0";

    /**
     * KaTeX is served from the client's own copy, the one declared in {@code package.json} and copied out of
     * {@code node_modules} by the Angular build. The server used to pull a second copy as a webjar, which meant shipping
     * two versions of the same library - and the webjar's generated POM carried an npm version range, which Gradle cannot
     * resolve without asking the repository for a version list on every build.
     */
    private static final String KATEX_BASE_PATH = "/assets/katex";

    private static final int MAX_PLANTUML_DIAGRAMS = 10;

    private static final @Nullable String INTERACTIVE_JS = loadClasspathResource("problem-statement-js/interactive.js");

    private static final @Nullable String EMBEDDED_CSS = loadClasspathResource("problem-statement-css/embedded.css");

    private static final @Nullable String DARK_MODE_CSS = loadClasspathResource("problem-statement-css/dark-mode.css");

    private static final @Nullable String KATEX_AUTO_RENDER_JS = loadClasspathResource("problem-statement-js/katex-auto-render.js");

    private static final int MAX_INLINE_IMAGES = 20;

    private static final long MAX_INLINE_FILE_SIZE = 5L * 1024 * 1024;

    private static final long MAX_INLINE_TOTAL_SIZE = 10L * 1024 * 1024;

    private static final String MARKDOWN_FILE_API_PATH = "/api/core/files/markdown/";

    private static final Map<String, String> INLINE_IMAGE_MIME_TYPES = Map.of("png", "image/png", "jpg", "image/jpeg", "jpeg", "image/jpeg", "gif", "image/gif", "webp",
            "image/webp");

    private static final String CODE_BLOCK_PLACEHOLDER_PREFIX = "\u0000CODE_BLOCK_";

    private static final String CODE_BLOCK_PLACEHOLDER_SUFFIX = "\u0000";

    private static final Pattern PLANTUML_PATTERN = Pattern.compile("@startuml([\\s\\S]*?)@enduml");

    private static final String SVG_PLACEHOLDER_PREFIX = "<span class=\"artemis-svg-placeholder\" data-svg-index=\"";

    private static final String SVG_PLACEHOLDER_SUFFIX = "\"></span>";

    private static final Safelist HTML_SAFELIST = buildSafelist();

    private static final List<org.commonmark.Extension> COMMONMARK_EXTENSIONS = List.of(TablesExtension.create(), StrikethroughExtension.create(), AutolinkExtension.create(),
            AlertsExtension.builder().allowCustomTitles(true).build());

    private static final Parser COMMONMARK_PARSER = Parser.builder().extensions(COMMONMARK_EXTENSIONS).build();

    private final PlantUmlService plantUmlService;

    private final JsonMapper objectMapper;

    private final MessageSource messageSource;

    private final FileService fileService;

    private final String serverUrl;

    private final String allowedImageHosts;

    private final HtmlRenderer commonMarkRenderer;

    private final MathRenderingService mathRenderingService;

    private final boolean serverMathEnabled;

    public ProblemStatementRenderingService(PlantUmlService plantUmlService, JsonMapper objectMapper, MessageSource messageSource, FileService fileService,
            @Value("${server.url}") String serverUrl, @Value("${info.allowedImageHosts:}") String allowedImageHosts, MathRenderingService mathRenderingService,
            @Value("${artemis.math-renderer.html-enabled:false}") boolean serverMathEnabled) {
        this.mathRenderingService = mathRenderingService;
        this.serverMathEnabled = serverMathEnabled;
        this.plantUmlService = plantUmlService;
        this.objectMapper = objectMapper;
        this.messageSource = messageSource;
        this.fileService = fileService;
        this.serverUrl = serverUrl;
        this.allowedImageHosts = allowedImageHosts;
        this.commonMarkRenderer = HtmlRenderer.builder().extensions(COMMONMARK_EXTENSIONS)
                .attributeProviderFactory(_ -> new MarkdownRelativeToAbsolutePathAttributeProvider(serverUrl)).build();
    }

    /**
     * Renders the given markdown into a self-contained HTML document.
     *
     * @param markdown      the raw problem statement markdown
     * @param testResults   client-provided test results keyed by test id, or {@code null}
     * @param resultSummary client-provided submission summary, or {@code null}
     * @param locale        the locale for user-visible text (task stats, modal labels)
     * @param darkMode      if {@code true}, PlantUML renders in dark theme and the container carries a dark marker class
     * @param includeJs     if {@code true}, the interactive feedback modal JS is included
     * @param includeCss    if {@code true}, embedded CSS and KaTeX CSS are included
     * @param inlineImages  if {@code true}, images are embedded as Base64 data URIs; otherwise they stay as absolute URLs
     * @param requestedMode only an explicit server request opts into SVGs
     * @return the rendered problem statement DTO
     */
    public RenderedProblemStatementDTO render(String markdown, @Nullable Map<Long, TestFeedbackInputDTO> testResults, @Nullable ResultSummaryInputDTO resultSummary, Locale locale,
            boolean darkMode, boolean includeJs, boolean includeCss, boolean inlineImages, @Nullable MathMode requestedMode) {
        return render(markdown, testResults, resultSummary, locale, darkMode, includeJs, includeCss, inlineImages, requestedMode, UnaryOperator.identity());
    }

    /**
     * Renders a draft, resolving references outside code spans and fenced blocks.
     *
     * @param markdown          the raw problem statement markdown
     * @param testResults       client-provided test results keyed by test id, or {@code null}
     * @param resultSummary     client-provided submission summary, or {@code null}
     * @param locale            the locale for user-visible text (task stats, modal labels)
     * @param darkMode          if {@code true}, PlantUML renders in dark theme and the container carries a dark marker class
     * @param includeJs         if {@code true}, the interactive feedback modal JS is included
     * @param includeCss        if {@code true}, embedded CSS and KaTeX CSS are included
     * @param inlineImages      if {@code true}, images are embedded as Base64 data URIs; otherwise they stay as absolute URLs
     * @param requestedMode     only an explicit server request opts into SVGs
     * @param resolveReferences resolves authorized task and diagram references in the draft
     * @return the rendered problem statement DTO
     */
    public RenderedProblemStatementDTO render(String markdown, @Nullable Map<Long, TestFeedbackInputDTO> testResults, @Nullable ResultSummaryInputDTO resultSummary, Locale locale,
            boolean darkMode, boolean includeJs, boolean includeCss, boolean inlineImages, @Nullable MathMode requestedMode, UnaryOperator<String> resolveReferences) {
        boolean serverMath = serverMathEnabled && requestedMode == MathMode.SERVER_SVG;
        MathMode mode = serverMath ? MathMode.SERVER_SVG : MathMode.LEGACY;
        String version = serverMath ? "2.1.0+" + MathRenderingService.VERSION : RENDERER_VERSION;
        var diagnostics = new ArrayList<MathDiagnosticDTO>();

        if (markdown == null || markdown.isBlank()) {
            return new RenderedProblemStatementDTO("", computeHash(serverMath ? version : ""), version, null, mode, diagnostics);
        }

        // 1. Mask code blocks so downstream passes skip over them.
        List<String> codeBlocks = new ArrayList<>();
        String processed = MarkdownCodeMask.mask(markdown, codeBlocks, index -> CODE_BLOCK_PLACEHOLDER_PREFIX + index + CODE_BLOCK_PLACEHOLDER_SUFFIX);

        processed = resolveReferences.apply(processed);

        // 2. Extract PlantUML diagrams. The sanitized SVG is held out and re-injected after CommonMark.
        List<String> inlineSvgs = new ArrayList<>();
        processed = extractPlantUmlDiagrams(processed, inlineSvgs, testResults, darkMode, serverMath);

        // 3. Normalize math notation, then extract formulas (still while code blocks are masked).
        processed = MathFormulaExtractor.applyCompatibility(processed);
        List<MathFormulaExtractor.Formula> mathFormulas = new ArrayList<>();
        processed = MathFormulaExtractor.extract(processed, mathFormulas);

        // 4. Expand tasks.
        processed = extractTasks(processed, testResults, locale);

        // 5. Strip leftover <testid>N</testid> wrappers in prose/PlantUML placeholders. Code blocks are
        // still masked, so their contents stay untouched and display as written.
        processed = ProblemStatementTask.TESTID_PATTERN.matcher(processed).replaceAll("$1");

        // 6. Restore masked content.
        processed = restoreCodeBlocks(processed, codeBlocks);
        mathFormulas.replaceAll(formula -> new MathFormulaExtractor.Formula(restoreCodeBlocks(formula.latex(), codeBlocks), formula.displayMode()));
        // A nonce prevents authored spans (including ones encoded as HTML entities) from requesting trusted images.
        String marker = "<span data-formula=\"" + UUID.randomUUID() + "-";
        String suffix = "\"></span>";
        if (serverMath) {
            processed = IndexedPlaceholders.replaceAll(processed, MathFormulaExtractor.PLACEHOLDER_PREFIX, MathFormulaExtractor.PLACEHOLDER_SUFFIX, mathFormulas.size(),
                    index -> marker + index + suffix);
        }
        else {
            processed = MathFormulaExtractor.restore(processed, mathFormulas);
        }

        // 7. CommonMark → sanitized HTML.
        String html = renderWithCommonMark(processed);

        // 7a. Give each formula its source as visible text, for readers whose document carries no script. It has to happen
        // here rather than in restore(): inside the markdown the source would be parsed as markdown and mangled.
        // Only without JavaScript: where KaTeX runs it overwrites the element anyway, and the source would be visible for
        // as long as the script takes to get there.
        if (!serverMath && !includeJs && !mathFormulas.isEmpty()) {
            html = MathFormulaExtractor.fillFormulaSourceAsFallback(html);
        }

        // 7b. Process images based on requested mode.
        if (inlineImages) {
            html = inlineMarkdownImages(html);
        }

        if (serverMath && !mathFormulas.isEmpty()) {
            var images = mathRenderingService.render(mathFormulas, darkMode);
            var output = new FormulaOutput(locale, diagnostics);
            html = IndexedPlaceholders.replaceAll(html, marker, suffix, mathFormulas.size(), index -> output.image(mathFormulas.get(index), images.get(index)));
        }

        // 8. Inject the earlier PlantUML SVGs (jsoup's HTML safelist would strip them, so we inject afterwards).
        html = IndexedPlaceholders.replaceAll(html, SVG_PLACEHOLDER_PREFIX, SVG_PLACEHOLDER_SUFFIX, inlineSvgs.size(), inlineSvgs::get);

        String containerClass = darkMode ? "artemis-problem-statement artemis-problem-statement--dark" : "artemis-problem-statement";
        String resultAttr = buildResultAttribute(resultSummary);
        html = "<div class=\"" + containerClass + "\"" + resultAttr + ">" + html + "</div>";

        if (includeCss) {
            StringBuilder css = new StringBuilder();
            if (!serverMath && !mathFormulas.isEmpty()) {
                css.append("<link rel=\"stylesheet\" href=\"").append(HtmlEscaper.escapeAttribute(serverUrl)).append(KATEX_BASE_PATH).append("/katex.min.css\">");
            }
            if (EMBEDDED_CSS != null) {
                css.append("<style>").append(EMBEDDED_CSS).append("</style>");
            }
            if (darkMode && DARK_MODE_CSS != null) {
                css.append("<style>").append(DARK_MODE_CSS).append("</style>");
            }
            html = css + html;
        }

        // Only legacy clients need KaTeX. Task interactions are independent of math.
        if (!serverMath && includeJs && !mathFormulas.isEmpty()) {
            html += "<script src=\"" + HtmlEscaper.escapeAttribute(serverUrl) + KATEX_BASE_PATH + "/katex.min.js\"></script>";
            if (KATEX_AUTO_RENDER_JS != null) {
                html += "<script>" + KATEX_AUTO_RENDER_JS + "</script>";
            }
        }

        String interactiveScript = includeJs ? buildLocalizedScript(locale) : null;
        String contentHash = computeContentHash(serverMath ? version + html : html, interactiveScript, inlineImages);

        String bodyClass = " class=\"artemis-ssr-body" + (darkMode ? " artemis-ssr-body--dark" : "") + "\"";
        String document = "<!DOCTYPE html><html lang=\"" + HtmlEscaper.escapeAttribute(locale.toLanguageTag()) + "\"><head><meta charset=\"UTF-8\">"
                + "<meta name=\"viewport\" content=\"width=device-width, initial-scale=1.0\"></head><body" + bodyClass + ">" + html
                + (interactiveScript != null ? "<script>" + interactiveScript + "</script>" : "") + "</body></html>";

        return new RenderedProblemStatementDTO(document, contentHash, version, interactiveScript, mode, diagnostics);
    }

    /** Bound repeated images as well as distinct formulas. Build markup only after author HTML and ordinary image URLs have been sanitized. */
    private final class FormulaOutput {

        private final Locale locale;

        private final List<MathDiagnosticDTO> diagnostics;

        private int remainingBytes = 12 * 1024 * 1024;

        private int occurrence;

        private FormulaOutput(Locale locale, List<MathDiagnosticDTO> diagnostics) {
            this.locale = locale;
            this.diagnostics = diagnostics;
        }

        private String image(MathFormulaExtractor.Formula formula, MathRenderingService.Outcome outcome) {
            int index = occurrence++;
            String delimiter = formula.displayMode() ? "$$" : "$";
            String source = delimiter + formula.latex() + delimiter;
            if (outcome.svg() == null || 4 * ((outcome.svg().length() + 2) / 3) > remainingBytes) {
                String code = outcome.error() == null ? "LIMIT" : outcome.error();
                diagnostics.add(new MathDiagnosticDTO(index, code));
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

    private String extractPlantUmlDiagrams(String markdown, List<String> inlineSvgs, @Nullable Map<Long, TestFeedbackInputDTO> testResults, boolean darkMode, boolean asImages) {
        Matcher matcher = PLANTUML_PATTERN.matcher(markdown);
        StringBuilder sb = new StringBuilder();
        int diagramIndex = 0;

        while (matcher.find()) {
            if (diagramIndex >= MAX_PLANTUML_DIAGRAMS) {
                matcher.appendReplacement(sb, Matcher.quoteReplacement("<div class=\"alert alert-warning\">Diagram limit exceeded</div>"));
                continue;
            }

            String fullMatch = matcher.group(0);
            String diagramId = "uml-" + diagramIndex;
            String svg = renderPlantUml(fullMatch, testResults, darkMode);
            if (svg == null) {
                inlineSvgs.add("<div class=\"alert alert-danger\">Failed to render diagram</div>");
            }
            else if (asImages) {
                // Script-free readers can allow ordinary images without adding SVG elements to the host document.
                String labels = Jsoup.parseBodyFragment(svg).select("text").text();
                String encoded = Base64.getEncoder().encodeToString(svg.getBytes(StandardCharsets.UTF_8));
                inlineSvgs.add("<img alt=\"" + HtmlEscaper.escapeAttribute(labels) + "\" src=\"data:image/svg+xml;base64," + encoded + "\">");
            }
            else {
                inlineSvgs.add(svg);
            }

            String replacement = "<div class=\"artemis-diagram\" data-diagram-id=\"" + diagramId + "\">" + SVG_PLACEHOLDER_PREFIX + diagramIndex + SVG_PLACEHOLDER_SUFFIX
                    + "</div>";

            matcher.appendReplacement(sb, Matcher.quoteReplacement(replacement));
            diagramIndex++;
        }
        matcher.appendTail(sb);
        return sb.toString();
    }

    /**
     * Draws a PlantUML diagram of a problem statement.
     *
     * @param source      the PlantUML source including {@code @startuml} and {@code @enduml}
     * @param testResults the test results by test id that color the diagram, null if there is no result
     * @param darkMode    whether the diagram is drawn in the dark theme
     * @return the sanitized SVG, null if the diagram cannot be drawn
     */
    public @Nullable String renderPlantUml(String source, @Nullable Map<Long, TestFeedbackInputDTO> testResults, boolean darkMode) {
        String resolvedSource = PlantUmlTaskColorResolver.resolve(source, testResults);
        // Strip <testid> wrappers inside PlantUML — the layout engine does not understand them.
        resolvedSource = PlantUmlTaskColorResolver.stripTestIdWrappers(resolvedSource);
        try {
            String rawSvg = plantUmlService.generateSvg(resolvedSource, darkMode);
            rawSvg = rawSvg.replace("preserveAspectRatio=\"none\"", "preserveAspectRatio=\"xMidYMid meet\"");
            rawSvg = FIXED_SVG_SIZE.matcher(rawSvg).replaceFirst("style=\"");
            rawSvg = rawSvg.replace("background:#FFFFFF;", "");
            return SvgSanitizer.sanitize(rawSvg);
        }
        catch (BadRequestAlertException e) {
            // The diagram itself is not supported (e.g. it uses a directive other than !theme or !pragma): nothing on the server failed
            log.warn("A diagram of a problem statement was not rendered: {}", e.getMessage());
            return null;
        }
        catch (Exception e) {
            log.error("Failed to generate the SVG of a diagram of a problem statement", e);
            return null;
        }
    }

    private String extractTasks(String markdown, @Nullable Map<Long, TestFeedbackInputDTO> testResults, Locale locale) {
        Matcher matcher = ProblemStatementTask.PATTERN.matcher(markdown);
        StringBuilder sb = new StringBuilder();

        while (matcher.find()) {
            ProblemStatementTask task = ProblemStatementTask.of(matcher, testResults);
            boolean hasFeedback = testResults != null && !task.testIds().isEmpty();
            matcher.appendReplacement(sb, Matcher.quoteReplacement(buildTaskHtml(task, matcher.group("tests"), hasFeedback ? testResults : null, locale)));
        }
        matcher.appendTail(sb);
        return sb.toString();
    }

    private String buildTaskHtml(ProblemStatementTask task, String references, @Nullable Map<Long, TestFeedbackInputDTO> testResults, Locale locale) {
        String taskName = task.name();
        List<Long> testIds = task.testIds();
        String testStatus = task.status().name().toLowerCase(Locale.ROOT).replace('_', '-');
        String testIdsStr = testIds.stream().map(String::valueOf).collect(Collectors.joining(","));

        StringBuilder html = new StringBuilder();
        html.append("<span class=\"artemis-task artemis-task-").append(testStatus).append("\" data-task-name=\"").append(HtmlEscaper.escapeAttribute(taskName))
                .append("\" data-test-ids=\"").append(testIdsStr).append("\" data-test-refs=\"").append(HtmlEscaper.escapeAttribute(references)).append("\" data-test-status=\"")
                .append(testStatus).append("\"");

        if (testResults != null) {
            html.append(" data-feedback=\"").append(buildFeedbackJson(testIds, testResults)).append("\"");
        }

        html.append(">");
        String iconClass = switch (testStatus) {
            case "success" -> "fa-check-circle artemis-icon-success";
            case "fail" -> "fa-times-circle artemis-icon-fail";
            default -> "fa-circle artemis-icon-no-result"; // not-executed, no-result, no-tests
        };
        html.append("<i class=\"fa ").append(iconClass).append("\"></i> ");
        html.append(HtmlEscaper.escapeText(taskName));
        if (testResults != null && !testIds.isEmpty()) {
            String statsText = messageSource.getMessage("exercise.problemStatement.taskStats", new Object[] { task.passedTests(), testIds.size() }, locale);
            html.append(" <span class=\"artemis-task-stats\">").append(HtmlEscaper.escapeText(statsText)).append("</span>");
        }
        else if ("no-result".equals(testStatus)) {
            String text = messageSource.getMessage("exercise.problemStatement.noResult", null, locale);
            html.append(" <span class=\"artemis-task-no-result-text\">").append(HtmlEscaper.escapeText(text)).append("</span>");
        }
        else if ("no-tests".equals(testStatus)) {
            String text = messageSource.getMessage("exercise.problemStatement.noTests", null, locale);
            html.append(" <span class=\"artemis-task-no-result-text\">").append(HtmlEscaper.escapeText(text)).append("</span>");
        }
        html.append("</span><br>");
        return html.toString();
    }

    private String buildFeedbackJson(List<Long> testIds, Map<Long, TestFeedbackInputDTO> testResults) {
        List<Map<String, Object>> feedbackList = new ArrayList<>();
        for (Long testId : testIds) {
            TestFeedbackInputDTO detail = testResults.get(testId);
            if (detail != null) {
                Map<String, Object> entry = new LinkedHashMap<>();
                entry.put("name", detail.testName());
                entry.put("passed", detail.passed());
                if (detail.credits() != null) {
                    entry.put("credits", detail.credits());
                }
                if (detail.message() != null && !detail.message().isBlank()) {
                    entry.put("message", detail.message());
                }
                feedbackList.add(entry);
            }
        }
        try {
            return HtmlEscaper.escapeAttribute(objectMapper.writeValueAsString(feedbackList));
        }
        catch (JacksonException e) {
            log.error("Failed to serialize feedback JSON", e);
            return "[]";
        }
    }

    private String buildResultAttribute(@Nullable ResultSummaryInputDTO resultSummary) {
        if (resultSummary == null) {
            return "";
        }
        try {
            return " data-result=\"" + HtmlEscaper.escapeAttribute(objectMapper.writeValueAsString(resultSummary)) + "\"";
        }
        catch (JacksonException e) {
            log.error("Failed to serialize result summary JSON", e);
            return "";
        }
    }

    private String renderWithCommonMark(String markdown) {
        String html = commonMarkRenderer.render(COMMONMARK_PARSER.parse(markdown));
        String cleanedHtml = Jsoup.clean(html, serverUrl, HTML_SAFELIST);
        ImageHostPolicy imageHostPolicy = ImageHostPolicy.of(allowedImageHosts, serverUrl);
        if (imageHostPolicy.isOpen()) {
            return cleanedHtml;
        }
        var document = Jsoup.parseBodyFragment(cleanedHtml);
        imageHostPolicy.removeDisallowedImages(document.body());
        document.outputSettings().prettyPrint(false);
        return document.body().html();
    }

    private record ResolvedMarkdownImage(String filename, String mime, Path realPath) {
    }

    /**
     * An image that was uploaded to a markdown text.
     *
     * @param mime    the media type, one of PNG, JPEG, GIF and WebP
     * @param content the bytes of the file
     */
    public record MarkdownImage(String mime, byte[] content) {

        @Override
        public boolean equals(Object other) {
            return other instanceof MarkdownImage that && Objects.equals(mime, that.mime) && Arrays.equals(content, that.content);
        }

        @Override
        public int hashCode() {
            return 31 * Objects.hashCode(mime) + Arrays.hashCode(content);
        }

        @Override
        public String toString() {
            return "MarkdownImage[mime=" + mime + ", content=" + content.length + " bytes]";
        }
    }

    /**
     * Reads an image of a markdown text from the files of this server. An address of another server or of any other file is not read.
     *
     * @param src      the address of the image as written in the markdown text
     * @param maxBytes the largest file to read
     * @return the image, null if the address is not an uploaded image of this server, the file is missing or it is too large
     */
    public @Nullable MarkdownImage readMarkdownImage(String src, long maxBytes) {
        Path basePath = FilePathConverter.getMarkdownFilePath();
        try {
            ResolvedMarkdownImage resolved = resolveMarkdownImageSrc(src, serverUrl + MARKDOWN_FILE_API_PATH, basePath, basePath.toRealPath());
            if (resolved == null || Files.size(resolved.realPath()) > Math.min(maxBytes, MAX_INLINE_FILE_SIZE)) {
                return null;
            }
            byte[] content = fileService.getFileForPath(resolved.realPath());
            return content == null ? null : new MarkdownImage(resolved.mime(), content);
        }
        catch (IOException e) {
            log.warn("Could not read an image of a markdown text: {}", e.getMessage());
            return null;
        }
    }

    private @Nullable ResolvedMarkdownImage resolveMarkdownImageSrc(String src, String absolutePrefix, Path basePath, Path baseReal) {
        String filename;
        if (src.startsWith(absolutePrefix)) {
            filename = src.substring(absolutePrefix.length());
        }
        else if (src.startsWith(MARKDOWN_FILE_API_PATH)) {
            filename = src.substring(MARKDOWN_FILE_API_PATH.length());
        }
        else {
            return null;
        }

        try {
            filename = URLDecoder.decode(filename.split("[?#]")[0], StandardCharsets.UTF_8);
        }
        catch (IllegalArgumentException e) {
            return null;
        }

        if (!FileUtil.sanitizeFilename(filename).equals(filename) || filename.contains("..")) {
            return null;
        }

        String ext = filename.substring(filename.lastIndexOf('.') + 1).toLowerCase(Locale.ROOT);
        String mime = INLINE_IMAGE_MIME_TYPES.get(ext);
        if (mime == null) {
            return null;
        }

        Path resolved = basePath.resolve(filename);
        try {
            Path fileReal = resolved.toRealPath();
            if (!fileReal.startsWith(baseReal)) {
                return null;
            }
            return new ResolvedMarkdownImage(filename, mime, fileReal);
        }
        catch (IOException e) {
            return null;
        }
    }

    private record InlineImage(String dataUri, long rawBytes) {
    }

    private String inlineMarkdownImages(String html) {
        var doc = Jsoup.parseBodyFragment(html);
        var images = doc.select("img[src]");
        if (images.isEmpty()) {
            return html;
        }

        Path basePath = FilePathConverter.getMarkdownFilePath();
        Path baseReal;
        try {
            baseReal = basePath.toRealPath();
        }
        catch (IOException e) {
            return html;
        }

        var cache = new HashMap<String, InlineImage>();
        int inlinedCount = 0;
        long emittedBytes = 0;
        String absolutePrefix = serverUrl + MARKDOWN_FILE_API_PATH;

        for (var img : images) {
            String src = img.attr("src");
            ResolvedMarkdownImage resolved = resolveMarkdownImageSrc(src, absolutePrefix, basePath, baseReal);
            if (resolved == null) {
                continue;
            }

            InlineImage cached = cache.get(resolved.filename());
            if (cached != null) {
                if (inlinedCount >= MAX_INLINE_IMAGES || emittedBytes + cached.rawBytes() > MAX_INLINE_TOTAL_SIZE) {
                    continue;
                }
                img.attr("src", cached.dataUri());
                emittedBytes += cached.rawBytes();
                inlinedCount++;
                continue;
            }

            if (inlinedCount >= MAX_INLINE_IMAGES) {
                continue;
            }

            try {
                long size = Files.size(resolved.realPath());
                if (size > MAX_INLINE_FILE_SIZE || emittedBytes + size > MAX_INLINE_TOTAL_SIZE) {
                    continue;
                }
                byte[] bytes = fileService.getFileForPath(resolved.realPath());
                if (bytes == null) {
                    continue;
                }
                String dataUri = "data:" + resolved.mime() + ";base64," + Base64.getEncoder().encodeToString(bytes);
                img.attr("src", dataUri);
                cache.put(resolved.filename(), new InlineImage(dataUri, size));
                emittedBytes += size;
                inlinedCount++;
            }
            catch (IOException e) {
                log.warn("Could not inline markdown image {}: {}", resolved.filename(), e.getMessage());
            }
        }

        doc.outputSettings().prettyPrint(false);
        return doc.body().html();
    }

    private static String restoreCodeBlocks(String markdown, List<String> codeBlocks) {
        return IndexedPlaceholders.replaceAll(markdown, CODE_BLOCK_PLACEHOLDER_PREFIX, CODE_BLOCK_PLACEHOLDER_SUFFIX, codeBlocks.size(), codeBlocks::get);
    }

    private static Safelist buildSafelist() {
        Safelist safelist = Safelist.relaxed();
        safelist.addAttributes("div", "class", "data-diagram-id", "data-result");
        safelist.addAttributes("span", "class", "data-task-name", "data-test-ids", "data-test-refs", "data-test-status", "data-feedback", "data-svg-index", "data-formula",
                "data-display-mode");
        safelist.addAttributes("code", "class");
        safelist.addAttributes("pre", "class");
        safelist.addAttributes("p", "class");
        safelist.addAttributes("i", "class");
        // The formatting that the Markdown editor offers and that the web app has always shown.
        safelist.addTags("del", "s", "ins", "mark", "kbd", "center", "font", "hr", "details", "summary", "video", "source");
        safelist.addAttributes("font", "color");
        safelist.addAttributes("div", "align").addAttributes("p", "align");
        safelist.addAttributes("details", "open");
        safelist.addAttributes("video", "src", "controls", "width", "height").addProtocols("video", "src", "http", "https");
        safelist.addAttributes("source", "src", "type").addProtocols("source", "src", "http", "https");
        return safelist;
    }

    private String computeContentHash(String html, @Nullable String interactiveScript, boolean inlineImages) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            digest.update(RENDERER_VERSION.getBytes(StandardCharsets.UTF_8));
            digest.update((byte) 0);
            digest.update(html.getBytes(StandardCharsets.UTF_8));
            digest.update((byte) 0);
            if (interactiveScript != null) {
                digest.update(interactiveScript.getBytes(StandardCharsets.UTF_8));
            }
            digest.update((byte) 0);
            digest.update((inlineImages ? "INLINE" : "URL").getBytes(StandardCharsets.UTF_8));
            digest.update((byte) 0);
            digest.update(allowedImageHosts.getBytes(StandardCharsets.UTF_8));
            digest.update((byte) 0);
            return HexFormat.of().formatHex(digest.digest());
        }
        catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 not available", e);
        }
    }

    private static String computeHash(String input) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] hash = digest.digest(input.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(hash);
        }
        catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 not available", e);
        }
    }

    private @Nullable String buildLocalizedScript(Locale locale) {
        if (INTERACTIVE_JS == null) {
            return null;
        }
        String prefix = "exercise.problemStatement.modal.";
        Map<String, String> i18n = new LinkedHashMap<>();
        for (String key : List.of("feedbackTitle", "close", "score", "points", "of", "submitted", "commit", "failedTests", "passedTests")) {
            i18n.put(key, messageSource.getMessage(prefix + key, null, key, locale));
        }
        try {
            // Escape the slash in any "</" sequence: the JSON is emitted inside a <script> element, and an unescaped
            // "</script>" in a translation would terminate it. "<\\/" is an equivalent JSON escape. The sequence holds no
            // letter, so this covers "</ScRiPt>" as well - the parser only needs the "</" to start looking for a tag name.
            String json = objectMapper.writeValueAsString(i18n).replace("</", "<\\/");
            return "var __i18n = " + json + ";\n" + INTERACTIVE_JS;
        }
        catch (JacksonException e) {
            log.error("Failed to serialize i18n JSON for interactive script", e);
            return INTERACTIVE_JS;
        }
    }

    private static @Nullable String loadClasspathResource(String path) {
        try (InputStream is = new ClassPathResource(path).getInputStream()) {
            return new String(is.readAllBytes(), StandardCharsets.UTF_8);
        }
        catch (IOException e) {
            String consequence = switch (path) {
                case "problem-statement-js/interactive.js" -> "interactive feedback modal will not be injected";
                case "problem-statement-js/katex-auto-render.js" -> "client-side KaTeX auto-rendering will not run; formulas will appear as empty placeholders";
                case "problem-statement-css/embedded.css" -> "embedded styling is missing; rendered output will inherit the consumer's CSS only";
                case "problem-statement-css/dark-mode.css" -> "dark mode overrides are unavailable; dark-mode requests will fall back to light styling";
                default -> "asset not loaded";
            };
            log.error("Could not load classpath resource {} — consequence: {}", path, consequence, e);
            return null;
        }
    }
}
