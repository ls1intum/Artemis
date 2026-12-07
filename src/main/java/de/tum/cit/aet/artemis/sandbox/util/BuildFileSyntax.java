package de.tum.cit.aet.artemis.sandbox.util;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.function.IntPredicate;
import java.util.regex.MatchResult;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.IntStream;

import de.tum.cit.aet.artemis.sandbox.domain.BuildFiles;
import de.tum.cit.aet.artemis.sandbox.domain.BuildTool;

/**
 * Reads the syntax of the build files of a tests repository as far as the Security Framework needs it: which parts are comments, strings or Maven
 * profiles, so that a pinned Ares version or a library in a comment is not mistaken for code, see {@link TestRepositoryFiles}.
 */
final class BuildFileSyntax {

    /**
     * The Groovy keywords after which an expression, and therefore a slashy string, may follow; any other word is an operand, such as a variable,
     * {@code this} or {@code null}.
     */
    private static final Set<String> GROOVY_KEYWORDS_BEFORE_EXPRESSIONS = Set.of("return", "throw", "assert", "case", "in", "yield", "else", "do");

    private static final String ARES_1_ARTIFACT = "artemis-java-test-sandbox";

    /**
     * The Ares 1 library in the notation of a Gradle dependency: the artifact of a coordinate, e.g. {@code 'de.tum.in.ase:artemis-java-test-sandbox:1.13.0'},
     * whose opening quote is the group {@code coordinate}, or a {@code name} entry, also with a quoted key, e.g. {@code name: 'artemis-java-test-sandbox'} or
     * {@code 'name': 'artemis-java-test-sandbox'}. The bare name in another string, e.g. in {@code println 'artemis-java-test-sandbox'}, is none.
     */
    private static final Pattern GRADLE_ARES_1_NOTATION = Pattern.compile(
            "(?:(?<coordinate>['\"])[^'\"\\s:]++\\s*+:\\s*+|(?<![\\w$'\"])(?:name|'name'|\"name\")\\s*+:\\s*+['\"]\\s*+)" + ARES_1_ARTIFACT + "\\s*+(?::[^'\"\\s]*+)?['\"]");

    /**
     * The start of a block that declares dependencies, e.g. {@code dependencies {} also in {@code subprojects}, or {@code dependencies({}, or of a call
     * {@code dependencies.add(...)}.
     */
    private static final Pattern GRADLE_DEPENDENCY_DECLARATIONS = Pattern.compile("(?<![\\w$])dependencies\\s*+(?:\\{|\\(\\s*+\\{|\\.\\s*+add\\s*+\\()");

    /** The name of a variable, property or map entry that a value right after it is assigned to, e.g. {@code ares1} of {@code def ares1 =} or {@code [ares1:}. */
    private static final Pattern GRADLE_VALUE_NAME = Pattern.compile("(?:(?<![\\w$])([A-Za-z_][\\w$]*+)|['\"]([A-Za-z_][\\w$]*+)['\"])\\s*+[=:]\\s*+$");

    /** A Gradle identifier. */
    private static final Pattern GRADLE_IDENTIFIER = Pattern.compile("[A-Za-z_]\\w*+");

    /** The delimiters that open a Gradle string which interpolates: double quotes, also tripled, and slashy strings; single quotes do not. */
    private static final String INTERPOLATING_DELIMITERS = "\"/$";

    /** How far before a value Artemis looks for the name it is assigned to, or for the map or arguments a {@code name} entry is in. */
    private static final int MAX_VALUE_DISTANCE = 1_000;

    /** The Ares 1 library as the artifact of a Maven dependency. */
    private static final Pattern MAVEN_ARES_1_DEPENDENCY = Pattern.compile("<artifactId>\\s*+" + ARES_1_ARTIFACT + "\\s*+</artifactId>");

    /** The keywords and types right before a Gradle variable that declare it, e.g. {@code def} in {@code def aresVersion = '2.3.0'}. */
    private static final Set<String> GRADLE_DECLARATION_WORDS = Set.of("def", "var", "final", "String", "Object");

    /** A Gradle comment: a closed block comment, e.g. {@code /* Ares 2 *}{@code /}, also one that spans several lines, or a line comment. */
    private static final String GRADLE_COMMENT = "/\\*(?:[^*]|\\*(?!/))*+\\*/|//[^\\r\\n]*+";

    /**
     * The Ares version as a complete string literal on the right of {@code aresVersion =}, e.g. {@code aresVersion = '2.2.1'}, matched on the build file
     * whose comments are blanked, so a comment before or after the {@code =} or after the literal separates tokens like whitespace. An expression such as
     * {@code '2.2' + '.1'} or an interpolation such as {@code "${base}.1"} pins no version Artemis could read or replace, so it is no pin, and neither is
     * {@code '2.2.' /* note *}{@code / + '1'}.
     */
    private static final Pattern GRADLE_ARES_VERSION_IN_CODE = Pattern
            .compile("(?<!\\p{javaJavaIdentifierPart})aresVersion\\s*+=\\s*+['\"][^'\"$]++['\"](?=[ \\t]*+(?:[;}\\r\\n]|$))");

    /**
     * A match of {@link #GRADLE_ARES_VERSION_IN_CODE} as written, with its comments, so that replacing the version keeps them: the assignment up to the
     * opening quote, the version and the closing quote.
     */
    private static final Pattern GRADLE_ARES_VERSION = Pattern.compile("(aresVersion(?:\\s|" + GRADLE_COMMENT + ")*+=(?:\\s|" + GRADLE_COMMENT + ")*+['\"])([^'\"$]++)(['\"])");

    /** The Ares version as the text of {@code <ares.version>}; a reference to another property, e.g. {@code ${base.version}}, is no pin. */
    private static final Pattern MAVEN_ARES_VERSION = Pattern.compile("(<ares\\.version\\s*+>)([^<$]+)(</ares\\.version\\s*+>)");

    /**
     * Any assignment of the Ares version in Gradle, whatever its value, e.g. also {@code aresVersion = "${base}.1"}, matched on the build file whose comments
     * are blanked; {@code ==} compares and is none.
     */
    private static final Pattern GRADLE_ARES_VERSION_ASSIGNMENT = Pattern.compile("(?<!\\p{javaJavaIdentifierPart})aresVersion\\s*+=(?!=)");

    /**
     * Any definition of the Ares version in a POM, whatever its value, e.g. also {@code <ares.version>${next.ares.version}</ares.version>}; XML allows
     * whitespace before the {@code >} of both tags.
     */
    private static final Pattern MAVEN_ARES_VERSION_DEFINITION = Pattern.compile("<ares\\.version\\s*+>[^<]*+</ares\\.version\\s*+>");

    /** The start tag of the profiles of a POM; XML allows whitespace before its {@code >}. */
    private static final Pattern MAVEN_PROFILES_START = Pattern.compile("<profiles\\s*+>");

    private static final Pattern MAVEN_PROFILES_END = Pattern.compile("</profiles\\s*+>");

    /** A double quote written as an entity in the XML of a POM, which Maven reads as the quote itself. */
    private static final Pattern XML_QUOTE = Pattern.compile("&quot;|&#34;|&#x22;");

    private BuildFileSyntax() {
        throw new UnsupportedOperationException("Utility class");
    }

    /**
     * @param buildFiles the build files at the root of a repository
     * @return whether a build file declares a dependency on the Ares 1 library {@code artemis-java-test-sandbox}; a mention in a comment, e.g. one that
     *         records the migration to Ares 2, does not count
     */
    static boolean declaresAres1Dependency(BuildFiles buildFiles) {
        String gradleBuild = buildFiles.gradleBuild();
        String mavenPom = buildFiles.mavenPom();
        return (gradleBuild != null && gradleDeclaresAres1Dependency(gradleBuild))
                || (mavenPom != null && MAVEN_ARES_1_DEPENDENCY.matcher(withoutMarked(mavenPom, mavenComments(mavenPom))).find());
    }

    /**
     * The arguments Surefire passes to the test JVM for an {@code argLine}: it splits the text at whitespace outside double or single quotes and removes the
     * quotes, so {@code "-Dexample=some value"} is one argument. Quotes written as entities, e.g. {@code &quot;}, count as quotes.
     *
     * @param argLine the text of the {@code argLine}
     * @return its arguments, in order
     */
    static List<String> argLineArguments(String argLine) {
        String text = XML_QUOTE.matcher(argLine).replaceAll("\"").replace("&apos;", "'");
        List<String> arguments = new ArrayList<>();
        StringBuilder argument = new StringBuilder();
        char quote = 0;
        boolean started = false;
        for (int index = 0; index < text.length(); index++) {
            char character = text.charAt(index);
            if (quote != 0) {
                if (character == quote) {
                    quote = 0;
                }
                else {
                    argument.append(character);
                }
            }
            else if (character == '"' || character == '\'') {
                quote = character;
                started = true;
            }
            else if (Character.isWhitespace(character)) {
                if (started) {
                    arguments.add(argument.toString());
                    argument.setLength(0);
                    started = false;
                }
            }
            else {
                argument.append(character);
                started = true;
            }
        }
        if (started) {
            arguments.add(argument.toString());
        }
        return arguments;
    }

    /**
     * Whether the Gradle build declares a dependency on Ares 1: its notation, see {@link #GRADLE_ARES_1_NOTATION}, lies in a declaration of dependencies,
     * see {@link #GRADLE_DEPENDENCY_DECLARATIONS}, or is the value of a name such a declaration uses, e.g. {@code def ares1 = '...'} with
     * {@code testImplementation ares1}. A notation elsewhere, e.g. in {@code println 'de.tum.in.ase:artemis-java-test-sandbox:1.13.0'} of a task, declares
     * none.
     */
    private static boolean gradleDeclaresAres1Dependency(String gradleBuild) {
        boolean[] comments = gradleComments(gradleBuild);
        String withoutComments = withoutMarked(gradleBuild, comments);
        List<MatchResult> notations = GRADLE_ARES_1_NOTATION.matcher(withoutComments).results().toList();
        if (notations.isEmpty()) {
            return false;
        }
        boolean[] noCode = gradleCommentsAndStrings(gradleBuild);
        List<int[]> declarations = dependencyDeclarations(withoutMarked(gradleBuild, noCode));
        // Read once, so that many notations do not read the declarations again each.
        boolean[] declared = new boolean[gradleBuild.length()];
        boolean[] interpolated = interpolations(gradleBuild, comments, noCode);
        Set<String> usedNames = new HashSet<>();
        for (int[] declaration : declarations) {
            Arrays.fill(declared, declaration[0], declaration[1], true);
            // A name in the code or interpolated in a string refers to a variable, e.g. ares1 in "${ares1}", but not the text of a string, e.g. 'org.example:hint'.
            GRADLE_IDENTIFIER.matcher(withoutComments).region(declaration[0], declaration[1]).results().filter(name -> !noCode[name.start()] || interpolated[name.start()])
                    .forEach(name -> usedNames.add(name.group()));
        }
        return notations.stream().anyMatch(notation -> declared[notation.start()] || valueName(withoutComments, noCode, notation).filter(usedNames::contains).isPresent());
    }

    /**
     * @param code the build file with its comments and strings blanked
     * @return the start and end of each declaration of dependencies, from its name to its closing bracket; a declaration within another one is part of it
     */
    private static List<int[]> dependencyDeclarations(String code) {
        List<int[]> declarations = new ArrayList<>();
        Matcher start = GRADLE_DEPENDENCY_DECLARATIONS.matcher(code);
        int from = 0;
        while (from < code.length() && start.find(from)) {
            int end = closingBracket(code, start.end() - 1);
            declarations.add(new int[] { start.start(), end });
            from = end;
        }
        return declarations;
    }

    /** @return the offset after the bracket that closes the one at the offset, or the end of the code if it is not closed */
    private static int closingBracket(String code, int opening) {
        int depth = 0;
        for (int index = opening; index < code.length(); index++) {
            char character = code.charAt(index);
            if ("{([".indexOf(character) >= 0) {
                depth++;
            }
            else if ("})]".indexOf(character) >= 0 && --depth == 0) {
                return index + 1;
            }
        }
        return code.length();
    }

    /**
     * Reads the interpolations of all strings in one pass: an escaped dollar sign or an interpolation that is not closed is read only once.
     *
     * @param comments for each character of the build file whether it belongs to a comment
     * @param noCode   for each character of the build file whether it belongs to a comment or a string
     * @return for each character of the build file whether it lies in an interpolation of a string that interpolates, e.g. {@code ares1} in
     *         {@code "${ares1}"} or {@code "${ares1 + ''}"}, but not in {@code '${ares1}'}, after an escaped dollar sign or in a string within the
     *         interpolation
     */
    private static boolean[] interpolations(String content, boolean[] comments, boolean[] noCode) {
        boolean[] interpolated = new boolean[content.length()];
        int index = 0;
        while (index < content.length()) {
            if (!noCode[index] || comments[index]) {
                index++;
                continue;
            }
            // A string, without the comments next to it; its first character is the delimiter that opens it.
            int end = index;
            while (end < content.length() && noCode[end] && !comments[end]) {
                end++;
            }
            if (INTERPOLATING_DELIMITERS.indexOf(content.charAt(index)) >= 0) {
                markInterpolations(content, interpolated, index + 1, end);
            }
            index = end;
        }
        return interpolated;
    }

    /** Marks the interpolations of a string that interpolates, between the offsets. */
    private static void markInterpolations(String content, boolean[] interpolated, int from, int to) {
        boolean escaped = false;
        int index = from;
        while (index < to) {
            char character = content.charAt(index);
            if (character == '$' && !escaped) {
                index = markInterpolation(content, interpolated, index + 1, to);
                continue;
            }
            escaped = character == '\\' && !escaped;
            index++;
        }
    }

    /**
     * Marks the interpolation after a dollar sign: {@code ${...}} up to its closing brace, without the strings within it, or a name such as
     * {@code $libs.ares}. An interpolation that is not closed, which Groovy rejects, marks nothing.
     *
     * @return the offset after the interpolation, or the end of the string if it is not closed
     */
    private static int markInterpolation(String content, boolean[] interpolated, int offset, int to) {
        int index = offset;
        if (index < to && content.charAt(index) == '{') {
            int closing = closingBraceOfInterpolation(content, offset + 1, to);
            if (closing < 0) {
                return to;
            }
            char quote = 0;
            for (index = offset + 1; index < closing; index++) {
                char character = content.charAt(index);
                if (quote == 0 && (character == '\'' || character == '"')) {
                    quote = character;
                }
                else if (character == quote) {
                    quote = 0;
                }
                else {
                    interpolated[index] = quote == 0;
                }
            }
            return closing + 1;
        }
        while (index < to && (Character.isLetterOrDigit(content.charAt(index)) || content.charAt(index) == '_' || content.charAt(index) == '.')) {
            interpolated[index++] = true;
        }
        return index;
    }

    /** @return the offset of the brace that closes an interpolation whose expression starts at {@code from}, outside the strings within it; -1 if none does */
    private static int closingBraceOfInterpolation(String content, int from, int to) {
        char quote = 0;
        for (int index = from; index < to; index++) {
            char character = content.charAt(index);
            if (quote == 0 && (character == '\'' || character == '"')) {
                quote = character;
            }
            else if (character == quote) {
                quote = 0;
            }
            else if (quote == 0 && character == '}') {
                return index;
            }
        }
        return -1;
    }

    /**
     * @param notation a match of {@link #GRADLE_ARES_1_NOTATION}
     * @return the name the notation is the value of: for a coordinate the name right before it, e.g. {@code ares1} of {@code def ares1 = '...'}, and for a
     *         {@code name} entry the name of the map or arguments it is in, e.g. {@code ares1} of {@code def ares1 = [name: '...']}; empty if there is none
     */
    private static Optional<String> valueName(String withoutComments, boolean[] noCode, MatchResult notation) {
        int bracket = notation.group("coordinate") != null ? notation.start() : openingBracketBefore(withoutComments, noCode, notation.start());
        if (bracket < 0) {
            return Optional.empty();
        }
        // Parentheses around a value keep it, e.g. def ares1 = ('...').
        int value = bracket;
        while (value > Math.max(0, bracket - MAX_VALUE_DISTANCE) && !noCode[value - 1]
                && (withoutComments.charAt(value - 1) == '(' || Character.isWhitespace(withoutComments.charAt(value - 1)))) {
            value--;
        }
        Matcher name = GRADLE_VALUE_NAME.matcher(withoutComments).useTransparentBounds(true).region(Math.max(0, value - MAX_VALUE_DISTANCE), value);
        return name.find() ? Optional.of(name.group(1) != null ? name.group(1) : name.group(2)) : Optional.empty();
    }

    /** @return the offset of the bracket of the map or arguments that the code at the offset is in, or -1 if there is none close before it */
    private static int openingBracketBefore(String code, boolean[] noCode, int offset) {
        int depth = 0;
        for (int index = offset - 1; index >= Math.max(0, offset - MAX_VALUE_DISTANCE); index--) {
            char character = code.charAt(index);
            if (noCode[index]) {
                continue;
            }
            if (")]}".indexOf(character) >= 0) {
                depth++;
            }
            else if ("([{".indexOf(character) >= 0 && depth-- == 0) {
                return character == '{' ? -1 : index;
            }
        }
        return -1;
    }

    /**
     * @param comments for each character of the POM whether it belongs to a comment
     * @return for each character of a Maven POM whether it lies in its {@code <profiles>} section, whose properties apply only while their profile is active
     */
    static boolean[] mavenProfiles(String content, boolean[] comments) {
        // Both tags are searched outside comments, e.g. not in <!-- Example: <profiles> -->; the masked text keeps the offsets of the content.
        String code = withoutMarked(content, comments);
        boolean[] profiles = new boolean[content.length()];
        Matcher start = MAVEN_PROFILES_START.matcher(code);
        Matcher end = MAVEN_PROFILES_END.matcher(code);
        int from = 0;
        while (start.find(from)) {
            from = end.find(start.end()) ? end.end() : content.length();
            Arrays.fill(profiles, start.start(), from, true);
        }
        return profiles;
    }

    /**
     * The places that pin the Ares version in a build file. A pin inside a comment, e.g. {@code // aresVersion = '2.3.0'}, or inside a Gradle string, e.g.
     * {@code "aresVersion = '2.3.0'"}, has no effect on the build, so it is neither read nor replaced. Neither is a pin in a Maven profile, which applies
     * only while its profile is active, so the pin of the POM itself is the one the build uses, nor a local variable of a Gradle method or closure, e.g.
     * {@code def aresVersion = '2.3.0'} in a helper method. If another assignment that counts has no readable value, e.g. {@code aresVersion = "${base}.1"}
     * or {@code <ares.version>${next}</ares.version>}, or if the pins name different versions, the version the build uses is unknown, so there are no pins.
     *
     * @param content   the content of the build file
     * @param buildTool the build tool the file belongs to
     * @return the pins outside comments and strings, in the order of the file
     */
    static List<MatchResult> aresVersionPins(String content, BuildTool buildTool) {
        boolean gradle = buildTool == BuildTool.GRADLE;
        String code = gradle ? withoutMarked(content, gradleComments(content)) : content;
        // The literal is matched only where the build reads an assignment, so a pin-shaped line in a comment is not followed to the end of the comment.
        Matcher literal = (gradle ? GRADLE_ARES_VERSION_IN_CODE : MAVEN_ARES_VERSION).matcher(code).useTransparentBounds(true);
        Matcher asWritten = GRADLE_ARES_VERSION.matcher(content);
        List<MatchResult> pins = new ArrayList<>();
        for (int start : assignments(code, gradle, readByTheBuild(content, gradle)).toArray()) {
            if (!literal.region(start, code.length()).lookingAt()) {
                return List.of();
            }
            if (!gradle) {
                pins.add(literal.toMatchResult());
            }
            // The pin as written ends where the one in the code does, so its comments are read only once.
            else if (asWritten.region(start, literal.end()).matches()) {
                pins.add(asWritten.toMatchResult());
            }
            else {
                return List.of();
            }
        }
        // Pins of different versions leave open which one the dependency reads, e.g. after a later assignment of project.ext.aresVersion.
        boolean oneVersion = pins.stream().map(pin -> pin.group(2).trim()).distinct().count() <= 1;
        return oneVersion ? List.copyOf(pins) : List.of();
    }

    /**
     * @return whether a Gradle build file assigns the Ares version where the build reads it, whether Artemis can read the value or not, e.g. also
     *         {@code aresVersion = "${base}.1"} or two pins of different versions
     */
    static boolean assignsGradleAresVersion(String gradleBuild) {
        return assignments(withoutMarked(gradleBuild, gradleComments(gradleBuild)), true, readByTheBuild(gradleBuild, true)).findAny().isPresent();
    }

    /**
     * @param code the build file, for Gradle with its comments blanked
     * @return the offsets of the assignments of the Ares version that the build reads, whatever their value
     */
    private static IntStream assignments(String code, boolean gradle, IntPredicate counts) {
        return (gradle ? GRADLE_ARES_VERSION_ASSIGNMENT : MAVEN_ARES_VERSION_DEFINITION).matcher(code).results().mapToInt(MatchResult::start).filter(counts);
    }

    /**
     * @return whether the build reads an assignment of the Ares version at an offset: not in a comment or a Gradle string, not in a Maven profile and not
     *         as a local variable of a Gradle method or closure
     */
    private static IntPredicate readByTheBuild(String content, boolean gradle) {
        boolean[] noCode = gradle ? gradleCommentsAndStrings(content) : mavenComments(content);
        if (!gradle) {
            boolean[] profiles = mavenProfiles(content, noCode);
            return start -> !noCode[start] && !profiles[start];
        }
        // Read once for all assignments, so a build file with many of them is still read in linear time.
        int[] depths = braceDepths(content, noCode);
        return start -> !noCode[start] && !declaresLocalGradleVariable(content, noCode, depths, start);
    }

    /**
     * @return whether a profile of the POM pins the Ares version; while such a profile is active, e.g. through {@code activeByDefault}, Maven uses its pin
     *         instead of the one of the POM itself
     */
    static boolean pinsInMavenProfile(String pom) {
        boolean[] comments = mavenComments(pom);
        boolean[] profiles = mavenProfiles(pom, comments);
        // Whatever its value, also a reference to another property, the definition of the profile replaces the one of the POM itself.
        return MAVEN_ARES_VERSION_DEFINITION.matcher(pom).results().anyMatch(definition -> !comments[definition.start()] && profiles[definition.start()]);
    }

    /**
     * @param noCode for each character of the build file whether it belongs to a comment or a string
     * @param depths the depth of the braces of the code before each offset, see {@link #braceDepths}
     * @return whether the Gradle code at the offset declares a local variable of a method or closure, e.g. {@code def aresVersion = '2.3.0'} in a helper
     *         method, which sets no project property; a declaration at the top level of the script declares a script variable the build may use
     */
    private static boolean declaresLocalGradleVariable(String content, boolean[] noCode, int[] depths, int offset) {
        if (depths[offset] <= 0) {
            return false;
        }
        // The word of code right before the variable, separated from it by whitespace or comments, e.g. def.
        int end = offset;
        while (end > 0 && (noCode[end - 1] || Character.isWhitespace(content.charAt(end - 1)))) {
            end--;
        }
        int start = end;
        while (start > 0 && !noCode[start - 1] && Character.isJavaIdentifierPart(content.charAt(start - 1))) {
            start--;
        }
        return end < offset && GRADLE_DECLARATION_WORDS.contains(content.substring(start, end));
    }

    /**
     * @param noCode for each character of the build file whether it belongs to a comment or a string
     * @return for each offset, the number of braces of the code before it that are still open, e.g. 1 within {@code ext { ... }}
     */
    private static int[] braceDepths(String content, boolean[] noCode) {
        int[] depths = new int[content.length() + 1];
        for (int index = 0; index < content.length(); index++) {
            int change = 0;
            if (!noCode[index] && content.charAt(index) == '{') {
                change = 1;
            }
            else if (!noCode[index] && content.charAt(index) == '}') {
                change = -1;
            }
            depths[index + 1] = depths[index] + change;
        }
        return depths;
    }

    /**
     * @param marked for each character of the content whether to remove it
     * @return the content with the marked characters replaced by spaces, so offsets stay the same
     */
    static String withoutMarked(String content, boolean[] marked) {
        char[] characters = content.toCharArray();
        for (int index = 0; index < characters.length; index++) {
            if (marked[index]) {
                characters[index] = ' ';
            }
        }
        return new String(characters);
    }

    /**
     * @return for each character of a Gradle build file whether it belongs to a {@code //} or {@code /* *}{@code /} comment, to a quoted string or to a
     *         slashy string ({@code /.../} or {@code $/.../$}); a URL such as {@code 'https://example.org'} therefore starts no comment
     */
    static boolean[] gradleCommentsAndStrings(String content) {
        return gradleNonCode(content, true);
    }

    /**
     * @return for each character of a Gradle build file whether it belongs to a {@code //} or {@code /* *}{@code /} comment; strings are code here
     */
    static boolean[] gradleComments(String content) {
        return gradleNonCode(content, false);
    }

    private static boolean[] gradleNonCode(String content, boolean strings) {
        boolean[] comment = new boolean[content.length()];
        int index = 0;
        // The last token of code before the current one, without whitespace and comments: a word, ++, -- or a single character; a string counts as an operand.
        String previous = ";";
        // Once a slashy string of a kind is not closed, no later one of that kind is either, see endOfSlashyString, so the rest is not searched again.
        boolean[] unclosedSlashy = new boolean[2];
        while (index < content.length()) {
            int end = endOfComment(content, index);
            boolean marked = true;
            if (end < 0) {
                end = endOfStringLiteral(content, index, previous, unclosedSlashy);
                if (end >= 0) {
                    previous = "\"";
                    marked = strings;
                }
            }
            if (end >= 0) {
                Arrays.fill(comment, index, end, marked);
            }
            else {
                end = endOfCodeToken(content, index);
                previous = tokenAfter(previous, content.substring(index, end));
            }
            index = end;
        }
        return comment;
    }

    /**
     * @return the offset after a {@code //} or {@code /* *}{@code /} comment that starts at {@code index}, or -1 if none starts there
     */
    private static int endOfComment(String content, int index) {
        if (content.startsWith("//", index)) {
            return endOfLine(content, index);
        }
        if (content.startsWith("/*", index)) {
            int close = content.indexOf("*/", index + 2);
            return close < 0 ? content.length() : close + 2;
        }
        return -1;
    }

    /**
     * @param previous       the last token of code before {@code index}, which decides whether a {@code /} opens a slashy string
     * @param unclosedSlashy whether a slashy string ({@code /.../}) or a dollar slashy string ({@code $/.../$}) before {@code index} was not closed; set here
     * @return the offset after a quoted or slashy string that starts at {@code index}, or -1 if none starts there
     */
    private static int endOfStringLiteral(String content, int index, String previous, boolean[] unclosedSlashy) {
        char character = content.charAt(index);
        if (character == '\'' || character == '"') {
            String quote = String.valueOf(character);
            String delimiter = content.startsWith(quote.repeat(3), index) ? quote.repeat(3) : quote;
            return endOfString(content, index + delimiter.length(), delimiter);
        }
        if ((character == '/' || content.startsWith("$/", index)) && slashyStringMayStartAfter(previous)) {
            int kind = character == '$' ? 1 : 0;
            int end = unclosedSlashy[kind] ? -1 : endOfSlashyString(content, index);
            unclosedSlashy[kind] = end < 0;
            return end;
        }
        return -1;
    }

    /**
     * @return the offset after the word that starts at {@code index}, or after its single character if no word starts there
     */
    private static int endOfCodeToken(String content, int index) {
        int end = index + 1;
        if (Character.isJavaIdentifierStart(content.charAt(index))) {
            while (end < content.length() && Character.isJavaIdentifierPart(content.charAt(end))) {
                end++;
            }
        }
        return end;
    }

    /**
     * @param previous the last token of code so far
     * @param token    the next token of code: a word or a single character
     * @return the last token of code after it; whitespace keeps the previous one, and a second {@code +} or {@code -} joins the first
     */
    private static String tokenAfter(String previous, String token) {
        char first = token.charAt(0);
        if (Character.isJavaIdentifierStart(first)) {
            return token;
        }
        if ((first == '+' || first == '-') && previous.equals(token)) {
            return token.repeat(2);
        }
        return Character.isWhitespace(first) ? previous : token;
    }

    /**
     * A {@code /} after an operand divides, as in {@code a / b}, {@code (a) / b} or {@code a++ / b}; elsewhere, as after {@code =}, {@code (}, {@code ,} or
     * a keyword such as {@code return}, it opens a slashy string.
     */
    private static boolean slashyStringMayStartAfter(String previous) {
        if (Character.isJavaIdentifierStart(previous.charAt(0))) {
            return GROOVY_KEYWORDS_BEFORE_EXPRESSIONS.contains(previous);
        }
        char last = previous.charAt(previous.length() - 1);
        return previous.length() == 1 && !Character.isJavaIdentifierPart(last) && last != ')' && last != ']' && last != '}' && last != '"';
    }

    /**
     * Finds the end of a slashy string. If one is not closed, no later one of the same kind is either: the search for its end passed every later opening
     * delimiter as an escaped character, e.g. {@code \/} or {@code $/}, and a search from there reads the rest of the file the same way.
     *
     * @param from the offset of the opening {@code /} or {@code $/}
     * @return the offset after the closing delimiter, or {@code -1} if the string is not closed, in which case the {@code /} is read as code
     */
    private static int endOfSlashyString(String content, int from) {
        boolean dollar = content.charAt(from) == '$';
        int index = from + (dollar ? 2 : 1);
        while (index < content.length()) {
            if (dollar && (content.startsWith("$$", index) || content.startsWith("$/", index))) {
                index += 2;
            }
            else if (dollar && content.startsWith("/$", index)) {
                return index + 2;
            }
            else if (!dollar && content.startsWith("\\/", index)) {
                index += 2;
            }
            else if (!dollar && content.charAt(index) == '/') {
                return index + 1;
            }
            else {
                index++;
            }
        }
        return -1;
    }

    /**
     * @param from      the offset after the opening delimiter
     * @param delimiter the quote that closes the string
     * @return the offset after the closing delimiter; a string with a single quote also ends at the end of its line
     */
    private static int endOfString(String content, int from, String delimiter) {
        int index = from;
        while (index < content.length()) {
            if (content.charAt(index) == '\\') {
                index += 2;
            }
            else if (content.startsWith(delimiter, index)) {
                return index + delimiter.length();
            }
            else if (delimiter.length() == 1 && content.charAt(index) == '\n') {
                return index + 1;
            }
            else {
                index++;
            }
        }
        return content.length();
    }

    private static int endOfLine(String content, int from) {
        int lineEnd = content.indexOf('\n', from);
        return lineEnd < 0 ? content.length() : lineEnd;
    }

    /**
     * @return for each character of a Maven POM whether it belongs to an XML comment
     */
    static boolean[] mavenComments(String content) {
        boolean[] comment = new boolean[content.length()];
        int start = content.indexOf("<!--");
        while (start >= 0) {
            int close = content.indexOf("-->", start + 4);
            int end = close < 0 ? content.length() : close + 3;
            Arrays.fill(comment, start, end, true);
            start = content.indexOf("<!--", end);
        }
        return comment;
    }
}
