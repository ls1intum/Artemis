package de.tum.cit.aet.artemis.core.config;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.charset.StandardCharsets;

import org.junit.jupiter.api.Test;
import org.springframework.core.io.ByteArrayResource;
import org.springframework.core.io.ClassPathResource;

class IndexHtmlInlineScriptsTest {

    /** The script that the Angular build adds when it inlines critical CSS. */
    private static final String STYLESHEET_SWAP = "document.querySelectorAll('link[data-beasties-media]').forEach(function(l){l.media=l.getAttribute('data-beasties-media');l.removeAttribute('data-beasties-media')})";

    private static final String STYLESHEET_SWAP_HASH = "'sha256-LMY6wYoFV9I4wWzxaq1N/dTpl4iurQktw706UCHK3vM='";

    @Test
    void hashSourcesOf_hashesTheInlineScriptOfTheBuild() {
        String html = "<html><body><script src=\"main-ABC.js\" type=\"module\"></script><script>" + STYLESHEET_SWAP + "</script></body></html>";

        assertThat(IndexHtmlInlineScripts.hashSourcesOf(html)).containsExactly(STYLESHEET_SWAP_HASH);
    }

    @Test
    void hashSourcesOf_hashesTheExactTextBetweenTheTagsIncludingWhitespace() {
        assertThat(IndexHtmlInlineScripts.hashSourcesOf("<script>alert(1)</script>")).containsExactly("'sha256-bhHHL3z2vDgxUt0W3dWQOrprscmda2Y5pLsLg4GF+pI='");
        assertThat(IndexHtmlInlineScripts.hashSourcesOf("<script>\n  alert(1)\n</script>")).containsExactly("'sha256-BjA0ROBfupHLCiW2gRrYiELX3ecfNFbiR7URMIXYaeU='");
    }

    @Test
    void hashSourcesOf_skipsScriptsThatNeedNoHash() {
        String html = """
                <script src="main.js"></script>
                <script type="module" src="main.js"></script>
                <script type="application/ld+json">{"@context": "https://schema.org"}</script>
                <script type="importmap">{"imports": {}}</script>
                <!-- <script>comment()</script> -->
                <template><script>inert()</script></template>
                <noscript><script>disabled()</script></noscript>
                <script></script>
                <script>   </script>
                """;

        assertThat(IndexHtmlInlineScripts.hashSourcesOf(html)).isEmpty();
    }

    @Test
    void hashSourcesOf_hashesInlineScriptsThatTheBrowserRuns() {
        assertThat(IndexHtmlInlineScripts.hashSourcesOf("<script type=\"module\">alert(1)</script>")).hasSize(1);
        assertThat(IndexHtmlInlineScripts.hashSourcesOf("<SCRIPT TYPE='text/javascript'>alert(1)</SCRIPT>")).hasSize(1);
    }

    @Test
    void hashSourcesOf_usesBrowserLineEndingsAndHonorsQuotedAttributes() {
        assertThat(IndexHtmlInlineScripts.hashSourcesOf("<script data-test='a > b'>\r\n  alert(1)\r\n</script>"))
                .isEqualTo(IndexHtmlInlineScripts.hashSourcesOf("<script>\n  alert(1)\n</script>"));
    }

    @Test
    void hashSourcesOf_listsEveryDistinctScriptOnce() {
        String html = "<script>alert(1)</script><script>alert(2)</script><script>alert(1)</script>";

        assertThat(IndexHtmlInlineScripts.hashSourcesOf(html)).hasSize(2);
    }

    @Test
    void hashSourcesOf_resource_readsTheFile() {
        var resource = new ByteArrayResource(("<script>" + STYLESHEET_SWAP + "</script>").getBytes(StandardCharsets.UTF_8));

        assertThat(IndexHtmlInlineScripts.hashSourcesOf(resource)).containsExactly(STYLESHEET_SWAP_HASH);
    }

    @Test
    void hashSourcesOf_resource_isEmptyWithoutTheFile() {
        // there is no packaged client while the client is served by its development server or in tests
        assertThat(IndexHtmlInlineScripts.hashSourcesOf(new ClassPathResource("static/does-not-exist.html"))).isEmpty();
    }
}
