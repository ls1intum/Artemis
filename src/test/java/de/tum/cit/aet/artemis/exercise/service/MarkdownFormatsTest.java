package de.tum.cit.aet.artemis.exercise.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.List;
import java.util.Locale;

import org.jsoup.Jsoup;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.context.support.StaticMessageSource;

import de.tum.cit.aet.artemis.core.service.FileService;
import de.tum.cit.aet.artemis.core.service.markdown.MarkdownRenderingService;
import de.tum.cit.aet.artemis.core.service.markdown.MathRenderingService;
import de.tum.cit.aet.artemis.core.service.markdown.MathRenderingService.Outcome;
import de.tum.cit.aet.artemis.core.util.JsonObjectMapper;
import de.tum.cit.aet.artemis.exercise.domain.MathMode;
import de.tum.cit.aet.artemis.programming.service.PlantUmlService;

/** The Markdown formats that authors use in Artemis. The browser rendered all of them, so the server has to keep them. */
class MarkdownFormatsTest {

    private static final String SERVER_URL = "https://artemis.example.org";

    private ProblemStatementRenderingService service;

    @BeforeEach
    void setUp() {
        var math = mock(MathRenderingService.class);
        when(math.render(any(), anyBoolean())).thenAnswer(invocation -> ((List<?>) invocation.getArgument(0)).stream().map(_ -> new Outcome("<svg/>", 1, 1, 0.2, null)).toList());
        var messages = new StaticMessageSource();
        messages.setUseCodeAsDefaultMessage(true);
        service = new ProblemStatementRenderingService(mock(PlantUmlService.class), JsonObjectMapper.get(), messages, mock(FileService.class), SERVER_URL, "",
                new MarkdownRenderingService(math, messages, SERVER_URL, ""), true);
    }

    private String render(String markdown) {
        String html = service.render(markdown, null, null, Locale.ENGLISH, false, false, false, false, MathMode.SERVER_SVG).html();
        return Jsoup.parse(html).selectFirst(".artemis-problem-statement").html().replaceAll(">\\s+<", "><");
    }

    @ParameterizedTest
    @ValueSource(strings = { "<abbr title=\"t\">a</abbr>", "<samp>a</samp>", "<var>a</var>", "<span id=\"y\" class=\"x\">a</span>", "<font size=\"5\">a</font>",
            "<a name=\"n\">a</a>", "<audio controls src=\"https://example.org/a.mp3\"></audio>", "<img src=\"data:image/png;base64,iVBORw0KGgo=\">" })
    void shouldKeepInlineHtml(String html) {
        var expected = Jsoup.parseBodyFragment(html).body().child(0);
        assertThat(Jsoup.parseBodyFragment(render("text " + html)).select(expected.tagName())).anySatisfy(element -> {
            assertThat(element.text()).isEqualTo(expected.text());
            expected.attributes().forEach(attribute -> assertThat(element.attr(attribute.getKey())).isEqualTo(attribute.getValue()));
        });
    }

    @ParameterizedTest
    @ValueSource(strings = { "<h2 align=\"center\">a</h2>", "<section>a</section>", "<article>a</article>", "<aside>a</aside>",
            "<figure><img src=\"https://example.org/a.png\"><figcaption>a</figcaption></figure>", "<ol type=\"a\" start=\"3\" reversed><li value=\"7\">a</li></ol>" })
    void shouldKeepBlockHtml(String html) {
        assertThat(Jsoup.parseBodyFragment(render(html)).body().child(0).hasSameValue(Jsoup.parseBodyFragment(html).body().child(0))).as(html).isTrue();
    }

    @Test
    void shouldRenderAnAlertInsideAList() {
        assertThat(render("1. Step\n\n    > [!TIP]\n    > Use it")).contains("<li>").contains("markdown-alert-tip").doesNotContain("[!TIP]");
    }

    @Test
    void shouldStrikeThroughOnlyBetweenTwoTildes() {
        assertThat(render("H~2~O takes ~5 to ~10 minutes, ~~never~~")).contains("H~2~O takes ~5 to ~10 minutes, <del>never</del>");
    }

    @Test
    void shouldKeepALinkToASectionOnThePage() {
        assertThat(render("[go](#top)")).contains("href=\"#top\"");
    }

    @Test
    void shouldRenderTheNameOfATask() {
        var task = Jsoup.parseBodyFragment(render("1. [task][Use `\"a\"`, **b** & $x$](1)")).selectFirst("li > .artemis-task");

        assertThat(task).isNotNull();
        assertThat(task.attr("data-task-name")).isEqualTo("Use `\"a\"`, **b** & $x$");
        assertThat(task.select("code").text()).isEqualTo("\"a\"");
        assertThat(task.select("strong").text()).isEqualTo("b");
        assertThat(task.select(".artemis-math img").attr("alt")).isEqualTo("x");
    }

    @Test
    void shouldRenderFormulasInsideListsAndQuotes() {
        assertThat(render("1. a\n\n    $$\n    x\n    $$\n2. b\n\n> $$\n> y\n> $$")).contains("alt=\"x\"").contains("alt=\"y\"").contains("<blockquote>").doesNotContain("$$ ");
    }

    @Test
    void shouldShowADrawingAsAnImage() {
        String html = render("a <svg width=\"10\" height=\"10\" onload=\"bad()\"><text>Label</text><script>bad()</script></svg> b");
        var image = Jsoup.parseBodyFragment(html).selectFirst("img[src^=data:image/svg+xml;base64,]");

        assertThat(image).isNotNull();
        assertThat(image.attr("alt")).isEqualTo("Label");
        assertThat(new String(Base64.getDecoder().decode(image.attr("src").split(",")[1]), StandardCharsets.UTF_8)).contains("xmlns=\"http://www.w3.org/2000/svg\"")
                .doesNotContain("bad()");
    }

    @Test
    void shouldRemoveScripts() {
        assertThat(render("<img src=\"x\" onerror=\"bad()\"><a href=\"javascript:bad()\">a</a><script>bad()</script><audio src=\"javascript:bad()\"></audio>"))
                .doesNotContain("bad()");
    }
}
