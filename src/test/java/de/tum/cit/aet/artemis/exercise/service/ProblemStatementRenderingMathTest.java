package de.tum.cit.aet.artemis.exercise.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import org.jsoup.Jsoup;
import org.junit.jupiter.api.Test;
import org.springframework.context.support.StaticMessageSource;

import de.tum.cit.aet.artemis.core.exception.ServiceUnavailableException;
import de.tum.cit.aet.artemis.core.service.FileService;
import de.tum.cit.aet.artemis.core.service.markdown.MarkdownRenderingService;
import de.tum.cit.aet.artemis.core.service.markdown.MathFormulaExtractor.Formula;
import de.tum.cit.aet.artemis.core.service.markdown.MathRenderingService;
import de.tum.cit.aet.artemis.core.service.markdown.MathRenderingService.Outcome;
import de.tum.cit.aet.artemis.core.util.JsonObjectMapper;
import de.tum.cit.aet.artemis.exercise.domain.MathMode;
import de.tum.cit.aet.artemis.exercise.dto.TestFeedbackInputDTO;
import de.tum.cit.aet.artemis.programming.service.PlantUmlService;

class ProblemStatementRenderingMathTest {

    private final MathRenderingService math = mock(MathRenderingService.class);

    private final PlantUmlService diagrams = mock(PlantUmlService.class);

    private final StaticMessageSource messages = new StaticMessageSource();

    private final ProblemStatementRenderingService service = new ProblemStatementRenderingService(diagrams, JsonObjectMapper.get(), messages, mock(FileService.class),
            "https://artemis.example.org", "", new MarkdownRenderingService(math, messages, "https://artemis.example.org", ""), true);

    @Test
    void omittedModePreservesLegacyOutputAndRestoresCode() {
        var result = service.render("$$x + `example`$$", null, null, Locale.ENGLISH, false, false, false, false, null);
        assertThat(result.mathMode()).isEqualTo(MathMode.LEGACY);
        assertThat(result.html()).contains("example").doesNotContain("CODE_BLOCK_", "data:image/svg");
    }

    @Test
    void render_keepsTheFormattingOfTheMarkdownEditor() {
        String source = """
                ~~old~~ <ins>new</ins> <u>line</u> <font color="red">red</font> see https://example.org/a_b_c

                ---

                > [!WARNING] Read this
                > Body

                <img src="/api/core/files/markdown/a.png" width="300" onerror="bad()">

                <details><summary>Hint</summary>

                **Text**

                </details>

                <video controls src="https://example.org/v.mp4" onplay="bad()"></video>
                """;

        var body = Jsoup.parse(service.render(source, null, null, Locale.ENGLISH, false, false, false, false, MathMode.SERVER_SVG).html());

        assertThat(body.select("del").text()).isEqualTo("old");
        assertThat(body.select("ins").text()).isEqualTo("new");
        assertThat(body.select("u").text()).isEqualTo("line");
        assertThat(body.select("font[color=red]").text()).isEqualTo("red");
        assertThat(body.select("a").attr("href")).isEqualTo("https://example.org/a_b_c");
        assertThat(body.select("hr")).hasSize(1);
        assertThat(body.select(".markdown-alert-warning > .markdown-alert-title").text()).isEqualTo("Read this");
        assertThat(body.select("img[width=300]").attr("src")).isEqualTo("https://artemis.example.org/api/core/files/markdown/a.png");
        assertThat(body.select("details > summary").text()).isEqualTo("Hint");
        assertThat(body.select("details strong").text()).isEqualTo("Text");
        assertThat(body.select("video[controls]").attr("src")).isEqualTo("https://example.org/v.mp4");
        assertThat(body.html()).doesNotContain("bad()");
    }

    @Test
    void render_preservesCodeAndNamedTestReferences() {
        messages.addMessage("exercise.problemStatement.noResult", Locale.ENGLISH, "No result");
        String source = "~~~java\n$x$\n~~~\n\n    $indented$\n\n``a ` $inline$``\n\n[task][A](<testid>1</testid>,fails)\n\n````\n```\n$unclosed$";
        String html = service.render(source, null, null, Locale.ENGLISH, false, false, false, false, MathMode.SERVER_SVG).html();
        assertThat(html).contains("$x$", "$indented$", "$inline$", "$unclosed$").doesNotContain("data-formula");
        assertThat(org.jsoup.Jsoup.parse(html).select(".artemis-task").attr("data-test-refs")).isEqualTo("<testid>1</testid>,fails");
    }

    @Test
    void render_serverSvg_isolatesTheColoredDiagramAndKeepsTheTaskInteractive() {
        String source = "@startuml\nclass Käse #testsColor(<testid>42</testid>)\n@enduml";
        var feedback = Map.of(42L, new TestFeedbackInputDTO(42L, "test", true, null, null));
        messages.addMessage("exercise.problemStatement.taskStats", Locale.ENGLISH, "{0} of {1}");
        when(diagrams.generateSvg("@startuml\nclass Käse #green\n@enduml", false)).thenReturn("""
                <svg xmlns="http://www.w3.org/2000/svg"><line style="stroke:green;stroke-dasharray:5,5"/><text>Käse</text><script>bad()</script></svg>
                """);

        var html = service.render("[task][A](<testid>42</testid>)\n\n" + source, feedback, null, Locale.ENGLISH, false, false, false, false, MathMode.SERVER_SVG).html();

        var body = Jsoup.parse(html);
        assertThat(body.select("svg, script")).isEmpty();
        assertThat(body.select(".artemis-task").attr("data-test-ids")).isEqualTo("42");
        var image = body.select("img");
        assertThat(image.attr("alt")).isEqualTo("Käse");
        String prefix = "data:image/svg+xml;base64,";
        assertThat(image.attr("src")).startsWith(prefix);
        String svg = new String(Base64.getDecoder().decode(image.attr("src").substring(prefix.length())), StandardCharsets.UTF_8);
        assertThat(svg).contains("stroke:green", "stroke-dasharray:5,5", "Käse").doesNotContain("script", "bad()");
    }

    @Test
    void render_serverSvg_isCompleteWithoutScripts() {
        var formulas = List.of(new Formula("\\frac{1}{2}", false), new Formula("\\unknown{<b>}", false));
        when(math.render(formulas, true)).thenReturn(List.of(new Outcome("<svg/>", 1.25, 2, 0.3, null), new Outcome(null, 0, 0, 0, "UNSUPPORTED_COMMAND")));
        String source = "Read $\\frac{1}{2}$ and $\\unknown{<b>}$ with `$code$`.\n\n<span data-formula=\"0\"></span>";
        var result = service.render(source, null, null, Locale.ENGLISH, true, false, true, false, MathMode.SERVER_SVG);
        assertThat(result.html()).containsOnlyOnce("data:image/svg+xml;base64,").contains("font-size:1.21em;", "vertical-align:-0.3em", "$\\unknown{&lt;b&gt;}$", "$code$")
                .doesNotContain("katex", "<script");
        assertThat(result.mathDiagnostics().getFirst().code()).isEqualTo("UNSUPPORTED_COMMAND");
        assertThat(result.contentHash()).isEqualTo(service.render(source, null, null, Locale.ENGLISH, true, false, true, false, MathMode.SERVER_SVG).contentHash());
    }

    @Test
    void render_transientFailureReportsSource() {
        when(math.render(List.of(new Formula("x", false)), false)).thenReturn(List.of(new Outcome(null, 0, 0, 0, "UNAVAILABLE")));
        var result = service.render("$x$", null, null, Locale.ENGLISH, false, false, false, false, MathMode.SERVER_SVG);
        assertThat(result.html()).contains("$x$");
        assertThat(result.mathDiagnostics().getFirst().code()).isEqualTo("UNAVAILABLE");
    }

    @Test
    void temporaryDiagramFailureDoesNotProduceACacheableWebStatement() {
        String source = "@startuml\nclass Example\n@enduml";
        when(diagrams.generateSvg(source, false)).thenThrow(new IllegalStateException("Renderer unavailable"));

        assertThatThrownBy(() -> service.render(source, null, null, Locale.ENGLISH, false, false, false, false, MathMode.SERVER_SVG))
                .isInstanceOf(ServiceUnavailableException.class);
    }
}
