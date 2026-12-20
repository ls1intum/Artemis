package de.tum.cit.aet.artemis.core.config;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.List;
import java.util.regex.Pattern;

import org.apache.commons.codec.digest.DigestUtils;
import org.jsoup.Jsoup;
import org.jsoup.nodes.Element;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.io.Resource;

/**
 * Computes {@code 'sha256-…'} sources for the inline scripts in the packaged {@code index.html}.
 * <p>
 * The client runs the poster preload, theme selection and startup error handler without waiting for a network request. Angular also emits a script that switches the
 * stylesheet from {@code media="print"} to its real media after inlining critical CSS. Reading the packaged document at startup accounts for changes made during the build.
 */
final class IndexHtmlInlineScripts {

    private static final Logger log = LoggerFactory.getLogger(IndexHtmlInlineScripts.class);

    /** The {@code type} of a script that runs: a module or a JavaScript MIME type. Anything else, such as JSON-LD, is data that the browser never executes. */
    private static final Pattern EXECUTABLE_TYPE = Pattern.compile("module|(application|text)/(x-)?(java|ecma)script", Pattern.CASE_INSENSITIVE);

    private IndexHtmlInlineScripts() {
    }

    /**
     * Reads the hashes of the inline scripts of the packaged client.
     *
     * @param indexHtml the packaged {@code index.html}, which does not exist while the client is served by its own development server
     * @return the source expressions, or an empty list if there is no file or it cannot be read
     */
    static List<String> hashSourcesOf(Resource indexHtml) {
        if (!indexHtml.exists()) {
            return List.of();
        }
        try (InputStream stream = indexHtml.getInputStream()) {
            List<String> sources = hashSourcesOf(new String(stream.readAllBytes(), StandardCharsets.UTF_8));
            log.debug("Allowing {} inline script(s) of the client by hash in the Content Security Policy", sources.size());
            return sources;
        }
        catch (IOException e) {
            log.warn("The index.html of the client cannot be read, so its inline scripts will not be allowed by the Content Security Policy: {}", e.getMessage());
            return List.of();
        }
    }

    /**
     * Hashes the inline scripts of a document.
     *
     * @param html the document
     * @return one {@code 'sha256-…'} source expression per distinct inline script that the browser executes
     */
    static List<String> hashSourcesOf(String html) {
        // Match the HTML parser used by the WAR check. Ignore inert markup and normalize line endings as browsers do.
        return Jsoup.parse(html).select("script:not([src])").stream().filter(script -> script.closest("template, noscript") == null)
                .filter(script -> isExecutable(script.attr("type").strip())).map(Element::data).filter(body -> !body.isBlank())
                .map(body -> body.replace("\r\n", "\n").replace('\r', '\n')).distinct().map(body -> "'sha256-" + Base64.getEncoder().encodeToString(DigestUtils.sha256(body)) + "'")
                .toList();
    }

    private static boolean isExecutable(String type) {
        return type.isEmpty() || EXECUTABLE_TYPE.matcher(type).matches();
    }
}
