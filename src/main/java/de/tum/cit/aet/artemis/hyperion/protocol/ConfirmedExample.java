package de.tum.cit.aet.artemis.hyperion.protocol;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.regex.Pattern;

import org.jspecify.annotations.Nullable;

/**
 * An instructor's executable example, kept in the original brief so that the author, reviewer and verifier all see the same contract.
 * Only restricted scalar calls are translated to assertion sources. C uses the harness's JSON stdin and stdout fields directly.
 */
public record ConfirmedExample(String input, String expected) {

    private static final String PREFIX = "@example ";

    private static final String INTEGER = "-?(?:0|[1-9][0-9]{0,8})";

    private static final String FUNCTION = "[a-zA-Z][a-zA-Z0-9_]{0,62}";

    private static final String ARGUMENTS = "\\( *" + INTEGER + "(?: *, *" + INTEGER + "){0,7} *\\)";

    private static final Pattern JAVA = Pattern.compile(FUNCTION + "\\." + FUNCTION + ARGUMENTS);

    private static final Pattern PYTHON = Pattern.compile("[a-z][a-z0-9_]{0,62}\\." + FUNCTION + ARGUMENTS);

    private static final Pattern OCAML = Pattern.compile("[a-z][a-zA-Z0-9_]{0,62}(?: +(?:[0-9]{1,9}|\\(" + INTEGER + "\\))){1,8}");

    private static final Pattern SCALAR = Pattern.compile(INTEGER + "(?:\\.[0-9]{1,9})?|true|false");

    /** Parse only explicit, whole-line directives from the unmodified instructor brief, never from generated artifacts or feedback. */
    public static List<ConfirmedExample> parse(@Nullable String sourceBrief, GenerationBuildTool tool) {
        if (sourceBrief == null || !sourceBrief.contains("@example")) {
            return List.of();
        }
        List<ConfirmedExample> examples = new ArrayList<>();
        var inputs = new HashSet<String>();
        for (String line : sourceBrief.lines().map(String::strip).filter(text -> text.equals("@example") || text.startsWith(PREFIX)).toList()) {
            int separator = line.indexOf("=>");
            if (separator <= PREFIX.length() || separator != line.lastIndexOf("=>") || examples.size() >= 5) {
                throw new IllegalArgumentException("Expected up to five @example input => result lines.");
            }
            String input = line.substring(PREFIX.length(), separator).strip();
            String expected = line.substring(separator + 2).strip();
            if (input.isEmpty() || expected.isEmpty() || input.length() > 160 || expected.length() > 160 || !valid(input, expected, tool) || !inputs.add(inputKey(input, tool))) {
                throw new IllegalArgumentException("Expected a distinct input and a valid expected value for each example.");
            }
            examples.add(new ConfirmedExample(input, expected));
        }
        return List.copyOf(examples);
    }

    // Keep argument boundaries in OCaml and all internal whitespace in C console input.
    private static String inputKey(String input, GenerationBuildTool tool) {
        return switch (tool) {
            case GRADLE, MAVEN, PYTEST -> input.replace(" ", "");
            case DUNE -> input.replace("(", "").replace(")", "").replaceAll(" +", " ");
            case GCC -> input;
        };
    }

    private static boolean valid(String input, String expected, GenerationBuildTool tool) {
        return switch (tool) {
            case GRADLE, MAVEN -> JAVA.matcher(input).matches() && SCALAR.matcher(expected).matches();
            case PYTEST -> PYTHON.matcher(input).matches() && SCALAR.matcher(expected).matches();
            case DUNE -> OCAML.matcher(input).matches() && SCALAR.matcher(expected).matches() && !expected.contains(".");
            case GCC -> true;
        };
    }
}
