package de.tum.cit.aet.artemis.lecture.service;

import java.util.Locale;
import java.util.Map;
import java.util.Optional;

/**
 * The kinds of files an interactive slide bundle may contain and how they are served.
 * <p>
 * The set is closed on purpose. A bundle is served with a content type that is chosen here from the extension, never guessed from the content, so a file cannot pass for another
 * kind than the one it was accepted as. Anything outside the set, such as a server side script or an executable, is refused when the bundle is uploaded.
 */
public final class InteractiveSlidesFileTypes {

    /**
     * How a kind of file is served.
     *
     * @param contentType  the value of the {@code Content-Type} header
     * @param rewritesBase whether the file can contain the base path placeholder, so that it has to be rewritten to the address of the slides before it is served
     */
    public record FileType(String contentType, boolean rewritesBase) {
    }

    private static final Map<String, FileType> TYPES = Map.ofEntries(
            // Documents and code
            Map.entry("html", new FileType("text/html;charset=UTF-8", true)), Map.entry("js", new FileType("text/javascript;charset=UTF-8", true)),
            Map.entry("mjs", new FileType("text/javascript;charset=UTF-8", true)), Map.entry("css", new FileType("text/css;charset=UTF-8", true)),
            Map.entry("json", new FileType("application/json", true)), Map.entry("map", new FileType("application/json", false)),
            Map.entry("webmanifest", new FileType("application/manifest+json", true)), Map.entry("txt", new FileType("text/plain;charset=UTF-8", false)),
            Map.entry("vtt", new FileType("text/vtt;charset=UTF-8", false)),
            // Images
            Map.entry("svg", new FileType("image/svg+xml", false)), Map.entry("png", new FileType("image/png", false)), Map.entry("jpg", new FileType("image/jpeg", false)),
            Map.entry("jpeg", new FileType("image/jpeg", false)), Map.entry("gif", new FileType("image/gif", false)), Map.entry("webp", new FileType("image/webp", false)),
            Map.entry("avif", new FileType("image/avif", false)), Map.entry("ico", new FileType("image/x-icon", false)),
            // Fonts
            Map.entry("woff", new FileType("font/woff", false)), Map.entry("woff2", new FileType("font/woff2", false)), Map.entry("ttf", new FileType("font/ttf", false)),
            Map.entry("otf", new FileType("font/otf", false)),
            // Audio and video
            Map.entry("mp4", new FileType("video/mp4", false)), Map.entry("webm", new FileType("video/webm", false)), Map.entry("mp3", new FileType("audio/mpeg", false)),
            Map.entry("m4a", new FileType("audio/mp4", false)), Map.entry("ogg", new FileType("audio/ogg", false)), Map.entry("wav", new FileType("audio/wav", false)));

    private InteractiveSlidesFileTypes() {
    }

    /**
     * Looks up how a file is served by the extension of its name.
     *
     * @param filename the name of the file, or its path
     * @return the kind of the file, or empty if the extension is not part of the set
     */
    public static Optional<FileType> of(String filename) {
        return Optional.ofNullable(TYPES.get(extensionOf(filename)));
    }

    /**
     * @param filename the name of the file, or its path
     * @return the extension in lower case without the dot, empty if the last segment has none
     */
    public static String extensionOf(String filename) {
        String name = filename.substring(filename.lastIndexOf('/') + 1);
        int dot = name.lastIndexOf('.');
        return dot < 0 ? "" : name.substring(dot + 1).toLowerCase(Locale.ROOT);
    }
}
