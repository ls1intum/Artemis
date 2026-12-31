package de.tum.cit.aet.artemis.core.service.markdown;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import java.util.List;
import java.util.Locale;
import java.util.stream.Collectors;
import java.util.stream.IntStream;

import org.jsoup.Jsoup;
import org.jsoup.nodes.Element;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.context.support.StaticMessageSource;

import de.tum.cit.aet.artemis.core.service.markdown.MarkdownRenderingService.RenderedText;
import de.tum.cit.aet.artemis.core.service.markdown.MarkdownRenderingService.Text;
import de.tum.cit.aet.artemis.core.service.markdown.MathRenderingService.Outcome;

class MarkdownRenderingServiceTest {

    private final MathRenderingService math = mock(MathRenderingService.class);

    private final StaticMessageSource messages = new StaticMessageSource();

    private final MarkdownRenderingService service = new MarkdownRenderingService(math, messages, "https://artemis.example.org", "");

    private void answerFormulasWith(Outcome outcome) {
        when(math.render(any(), anyBoolean())).thenAnswer(invocation -> ((List<?>) invocation.getArgument(0)).stream().map(_ -> outcome).toList());
    }

    private List<RenderedText> render(String... markdown) {
        return service.render(List.of(markdown).stream().map(text -> new Text(text, MarkdownFormat.STANDARD)).toList(), Locale.ENGLISH, false);
    }

    @Test
    void shouldRenderTheFormulasOfAllTextsInOneCall() {
        answerFormulasWith(new Outcome("<svg/>", 1, 1, 0.2, null));

        var rendered = render("a $x$ `$code$`", "b", "c $y$ and $z$");

        assertThat(rendered).allMatch(RenderedText::complete);
        assertThat(rendered.get(0).html()).contains("alt=\"x\"", "<code>$code$</code>").doesNotContain("alt=\"y\"");
        assertThat(rendered.get(1).html()).isEqualTo("<p>b</p>");
        assertThat(rendered.get(2).html()).contains("alt=\"y\"", "alt=\"z\"").doesNotContain("alt=\"x\"");
        verify(math, times(1)).render(any(), anyBoolean());
    }

    @Test
    void repeatedFormulaImagesShareThePageLimitAcrossTexts() {
        // Three identical images occupy exactly 12 MiB after Base64 encoding.
        answerFormulasWith(new Outcome("<svg>" + " ".repeat(3 * 1024 * 1024 - 11) + "</svg>", 1, 1, 0.2, null));

        var rendered = render("$x$ $x$", "$x$", "$x$", "plain text");

        assertThat(rendered).extracting(RenderedText::complete).containsExactly(true, true, false, true);
        assertThat(rendered.get(2).html()).contains("$x$").doesNotContain("data:image");
    }

    @Test
    void shouldShareOneRenderingBudgetAcrossThePage() {
        answerFormulasWith(new Outcome("<svg/>", 1, 1, 0.2, null));
        String manyFormulas = IntStream.range(0, 200).mapToObj(i -> "$x_{" + i + "}$").collect(Collectors.joining(" "));

        render(manyFormulas, manyFormulas);

        verify(math, times(1)).render(any(), anyBoolean());
    }

    @Test
    void shouldKeepTheClassesOfEveryElement() {
        assertThat(render("<ul class=\"a\"><li class=\"b\">c</li></ul>").getFirst().html()).contains("<ul class=\"a\">", "<li class=\"b\">");
    }

    @Test
    void shouldKeepTheAttributesThatChangeHowATableLooks() {
        String html = render("<table border=\"1\"><tr bgcolor=\"red\"><td valign=\"top\">a</td></tr></table>\n\n<p hidden>b</p>").getFirst().html();
        assertThat(html).contains("border=\"1\"", "bgcolor=\"red\"", "valign=\"top\"", "<p hidden");
    }

    @Test
    void shouldNotCallTheFormulaServiceWithoutFormulas() {
        assertThat(render("**a**").getFirst().html()).isEqualTo("<p><strong>a</strong></p>");
        verifyNoInteractions(math);
    }

    @ParameterizedTest
    @ValueSource(strings = { "UNAVAILABLE", "LIMIT" })
    void shouldTellWhichTextsMissTheirFormulas(String reason) {
        answerFormulasWith(new Outcome(null, 0, 0, 0, reason));

        var rendered = render("a $x$", "b");

        assertThat(rendered.get(0).complete()).isFalse();
        assertThat(rendered.get(0).html()).contains("$x$");
        assertThat(rendered.get(1).complete()).isTrue();
    }

    @Test
    void shouldKeepSingleLineBreaksOnlyWhereTheyAreWanted() {
        var rendered = service.render(List.of(new Text("a\nb", MarkdownFormat.LINE_BREAKS), new Text("a\nb", MarkdownFormat.STANDARD)), Locale.ENGLISH, false);

        assertThat(rendered.get(0).html()).containsPattern("a\\s*<br>\\s*b");
        assertThat(rendered.get(1).html()).doesNotContain("<br>");
    }

    @Test
    void shouldShowHtmlAsTextWhenItIsNotAllowed() {
        String text = "**a** <b onclick=\"x()\">b</b> <https://example.org> `<i>` <!-- c -->\n\n<svg viewBox=\"0 0 1 1\"></svg>\n\n1 < 2";
        var body = Jsoup.parseBodyFragment(service.render(List.of(new Text(text, MarkdownFormat.NO_HTML)), Locale.ENGLISH, false).getFirst().html()).body();

        assertThat(body.text()).isEqualTo("a <b onclick=\"x()\">b</b> https://example.org <i> <!-- c --> <svg viewBox=\"0 0 1 1\"></svg> 1 < 2");
        assertThat(body.select("b, i, svg, img")).isEmpty();
        assertThat(body.select("a[href=https://example.org]")).hasSize(1);
        assertThat(body.select("strong")).hasSize(1);
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', textBlock = """
            \\<br/> not a tag                | <br/> not a tag
            <foo@example.org> writes        | foo@example.org writes
            <b>`<host>`</b>                | <b><host></b>
            [a](<b)c> and <a href="`">`     | [a](<b)c> and <a href="">
            $x$ <span data-formula="0"> a   | $x$ <span data-formula="0"> a
            """)
    void shouldReadHtmlAsOrdinaryCharacters(String markdown, String expected) {
        answerFormulasWith(new Outcome(null, 0, 0, 0, "UNSUPPORTED"));
        String html = service.render(List.of(new Text(markdown, MarkdownFormat.NO_HTML)), Locale.ENGLISH, false).getFirst().html();

        assertThat(Jsoup.parseBodyFragment(html).text()).isEqualTo(expected);
    }

    @Test
    void shouldKeepLinesThatLookLikeDefinitionsOfLinksInTextsAboutCode() {
        String text = "[0]: value\n\n`a[0]`";
        String html = service.render(List.of(new Text(text, MarkdownFormat.CODE_ONLY)), Locale.ENGLISH, false).getFirst().html();

        assertThat(html).isEqualTo("<p>[0]: value</p>\n<p><code>a[0]</code></p>");
    }

    @Test
    void shouldKeepEverythingButCodeAsTyped() {
        String text = "i<n and j>0, n*n*2, arr[i](j), $$a + $$b &amp; - x\n# y\n\n``a ` b`` and `<b>`\n\n```java\nint *a;\n```";
        String html = service.render(List.of(new Text(text, MarkdownFormat.CODE_ONLY)), Locale.ENGLISH, false).getFirst().html();
        var body = Jsoup.parseBodyFragment(html).body();

        assertThat(body.children()).extracting(Element::tagName).containsExactly("p", "p", "pre");
        assertThat(body.child(0).wholeText()).isEqualTo("i<n and j>0, n*n*2, arr[i](j), $$a + $$b &amp; - x\n# y");
        assertThat(body.child(1).select("code").eachText()).containsExactly("a ` b", "<b>");
        assertThat(body.child(2).selectFirst("code.language-java").wholeText()).isEqualTo("int *a;\n");
        verifyNoInteractions(math);
    }

    @Test
    void shouldNotAcceptPlaceholdersOfTheAuthor() {
        assertThat(render("\0MATH_0\0 \0CODE_BLOCK_0\0 <span data-formula=\"0\">a</span>").getFirst().html()).doesNotContain("artemis-math").doesNotContain("\0");
    }
}
