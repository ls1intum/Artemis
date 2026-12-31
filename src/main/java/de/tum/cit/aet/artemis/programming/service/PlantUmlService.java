package de.tum.cit.aet.artemis.programming.service;

import static de.tum.cit.aet.artemis.core.config.Constants.PROFILE_CORE;

import java.util.regex.Pattern;

import org.springframework.cache.annotation.Cacheable;
import org.springframework.context.annotation.Lazy;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Service;

import de.tum.cit.aet.artemis.core.exception.BadRequestAlertException;
import de.tum.cit.aet.artemis.core.service.PlantUmlClientService;
import de.tum.cit.aet.artemis.core.util.InFlightRequests;

@Profile(PROFILE_CORE)
@Lazy
@Service
public class PlantUmlService {

    /** A preprocessor directive other than the selection of a theme or a pragma. Diagrams are plain descriptions; variables, includes, loops and procedures are not supported. */
    private static final Pattern UNSUPPORTED_DIRECTIVE = Pattern.compile("(?i)^[\\s\\p{Z}\\uFEFF]*!(?!(?:theme|pragma)\\b)");

    /**
     * The same directive after the end of a block comment on the same line. The renderer continues a line after the end of a comment it recognizes, and which
     * comment openings it recognizes depends on their position in the line, so every comment end is treated as a possible start of a directive.
     */
    private static final Pattern UNSUPPORTED_DIRECTIVE_AFTER_COMMENT_END = Pattern.compile("(?i)'/[\\s\\p{Z}\\uFEFF]*!(?!(?:theme|pragma)\\b)");

    private final PlantUmlClientService client;

    private final InFlightRequests<SvgRequest, String> svgRequests = new InFlightRequests<>();

    private record SvgRequest(String source, boolean dark) {
    }

    public PlantUmlService(PlantUmlClientService client) {
        this.client = client;
    }

    /**
     * Generates a PNG diagram, cached per node by source and theme (see BlobCacheConfiguration).
     *
     * @param plantUml     PlantUML source
     * @param useDarkTheme whether the dark theme should be used
     * @return the generated PNG
     */
    @Cacheable(value = "plantUmlPng", unless = "#result == null || #result.length == 0")
    public byte[] generatePng(String plantUml, boolean useDarkTheme) {
        validateDirectives(plantUml);
        return client.renderPng(plantUml, useDarkTheme);
    }

    /**
     * Generates an SVG diagram, cached per node by source and theme. Readers who open the same new diagram together share one request to the renderer.
     *
     * @param plantUml     PlantUML source
     * @param useDarkTheme whether the dark theme should be used
     * @return the generated SVG
     */
    @Cacheable(value = "plantUmlSvg", unless = "#result == null || #result.isEmpty() || #result.contains('Syntax Error') || #result.contains('Cannot load')")
    public String generateSvg(String plantUml, boolean useDarkTheme) {
        validateDirectives(plantUml);
        return svgRequests.join(new SvgRequest(plantUml, useDarkTheme), () -> client.renderSvg(plantUml, useDarkTheme));
    }

    /**
     * Refuses the preprocessor directives other than {@code !theme} and {@code !pragma}. The renderer client checks that the source is present and not too long.
     */
    private static void validateDirectives(String plantUml) {
        if (plantUml == null) {
            return;
        }
        // Checked with and without block comments: a comment may precede a directive on its line, and what looks like a comment may not be one for the renderer.
        if (containsUnsupportedDirective(plantUml) || containsUnsupportedDirective(removeBlockComments(plantUml))) {
            throw new BadRequestAlertException("Only the directives !theme and !pragma are supported in a diagram", "plantUml", "unsupportedDirective");
        }
    }

    /**
     * Removes the block comments, which may precede a directive on the same line and may span lines. An unclosed comment is kept.
     */
    private static String removeBlockComments(String source) {
        StringBuilder result = new StringBuilder(source.length());
        int position = 0;
        while (true) {
            int start = source.indexOf("/'", position);
            int end = start < 0 ? -1 : source.indexOf("'/", start + 2);
            if (end < 0) {
                return result.append(source, position, source.length()).toString();
            }
            result.append(source, position, start);
            position = end + 2;
        }
    }

    private static boolean containsUnsupportedDirective(String source) {
        return source.lines().anyMatch(line -> UNSUPPORTED_DIRECTIVE.matcher(line).find() || UNSUPPORTED_DIRECTIVE_AFTER_COMMENT_END.matcher(line).find());
    }
}
