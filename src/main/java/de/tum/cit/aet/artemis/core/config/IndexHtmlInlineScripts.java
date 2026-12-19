package de.tum.cit.aet.artemis.core.config;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.io.Resource;

/**
 * The classic scripts that the client build leaves inline in {@code index.html}, as {@code 'sha256-…'} source expressions for the {@code script-src} directive.
 * <p>
 * The Content Security Policy allows no inline scripts, but the Angular build emits one itself: the script that switches the stylesheet from {@code media="print"} to its
 * real media once critical CSS is inlined. Without it the application stays unstyled. Its text belongs to the build, not to this repository, so the hash is taken from the
 * {@code index.html} that is packaged with the server and follows the client build instead of a constant that every upgrade of Angular could invalidate. A change to the file
 * after the build has the same effect as before: an attacker cannot add a script, because only the text that was present at startup matches.
 */
final class IndexHtmlInlineScripts {

    private static final Logger log = LoggerFactory.getLogger(IndexHtmlInlineScripts.class);

    private static final Pattern SCRIPT = Pattern.compile("<script(?<attributes>[^>]*)>(?<body>.*?)</script\\s*>", Pattern.DOTALL | Pattern.CASE_INSENSITIVE);

    /** A script with a {@code src} attribute is covered by {@code 'self'} and does not need a hash. */
    private static final Pattern SOURCE_ATTRIBUTE = Pattern.compile("\\ssrc\\s*=", Pattern.CASE_INSENSITIVE);

    private static final Pattern TYPE_ATTRIBUTE = Pattern.compile("\\stype\\s*=\\s*[\"']?(?<type>[^\"'\\s>]+)", Pattern.CASE_INSENSITIVE);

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
        List<String> sources = new ArrayList<>();
        Matcher matcher = SCRIPT.matcher(html);
        while (matcher.find()) {
            String attributes = matcher.group("attributes").toLowerCase(Locale.ROOT);
            String body = matcher.group("body");
            if (body.isBlank() || SOURCE_ATTRIBUTE.matcher(attributes).find() || !isExecutable(attributes)) {
                continue;
            }
            String source = "'sha256-" + Base64.getEncoder().encodeToString(sha256(body)) + "'";
            if (!sources.contains(source)) {
                sources.add(source);
            }
        }
        return sources;
    }

    private static boolean isExecutable(String attributes) {
        Matcher type = TYPE_ATTRIBUTE.matcher(attributes);
        return !type.find() || EXECUTABLE_TYPE.matcher(type.group("type")).matches();
    }

    private static byte[] sha256(String text) {
        try {
            return MessageDigest.getInstance("SHA-256").digest(text.getBytes(StandardCharsets.UTF_8));
        }
        catch (NoSuchAlgorithmException e) {
            // every Java platform has to provide SHA-256
            throw new IllegalStateException(e);
        }
    }
}
