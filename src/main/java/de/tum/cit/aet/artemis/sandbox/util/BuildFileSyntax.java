package de.tum.cit.aet.artemis.sandbox.util;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Deque;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.IntPredicate;
import java.util.regex.MatchResult;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.IntStream;
import java.util.stream.Stream;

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
     * What delimits a Gradle string that may name a dependency: a quote, or the slash of a slashy {@code /.../} or dollar slashy {@code $/.../$} string,
     * which Gradle accepts for a coordinate as well, e.g. {@code testImplementation(/de.tum.in.ase:artemis-java-test-sandbox:1.13.0/)}.
     */
    private static final String GRADLE_STRING_DELIMITER = "['\"/]";

    /** The Ares 1 artifact up to the end of the string that names it, with an optional version, e.g. {@code artemis-java-test-sandbox:1.13.0'}. */
    private static final String ARES_1_ARTIFACT_TO_STRING_END = ARES_1_ARTIFACT + "\\s*+(?::[^'\"/\\s]*+)?" + GRADLE_STRING_DELIMITER;

    /**
     * The Ares 1 library in the coordinate of a Gradle dependency, e.g. {@code 'de.tum.in.ase:artemis-java-test-sandbox:1.13.0'}. The bare name in another
     * string, e.g. in {@code println 'artemis-java-test-sandbox'}, is none, and neither is a path, whose group would contain a slash.
     */
    private static final Pattern GRADLE_ARES_1_COORDINATE = Pattern.compile(GRADLE_STRING_DELIMITER + "[^'\"/\\s:]++\\s*+:\\s*+" + ARES_1_ARTIFACT_TO_STRING_END);

    /**
     * The Ares 1 library in the {@code name} entry of a Gradle dependency, also with a quoted key, e.g. {@code name: 'artemis-java-test-sandbox'}. Its first
     * group is the delimiter that opens the string naming the library.
     */
    private static final Pattern GRADLE_ARES_1_NAME_ENTRY = Pattern
            .compile("(?<![\\w$'\"])(?:name|'name'|\"name\")\\s*+:\\s*+(" + GRADLE_STRING_DELIMITER + ")\\s*+" + ARES_1_ARTIFACT_TO_STRING_END);

    private static final String TRIPLE_DOUBLE_QUOTE = "\"\"\"";

    private static final String TRIPLE_SINGLE_QUOTE = "'''";

    /**
     * The start of a block that declares dependencies, e.g. {@code dependencies {} also in {@code subprojects}, or {@code dependencies({}, or of a call
     * {@code dependencies.add(...)}.
     */
    private static final Pattern GRADLE_DEPENDENCY_DECLARATIONS = Pattern.compile("(?<![\\w$])dependencies\\s*+(?:\\{|\\(\\s*+\\{|\\.\\s*+add\\s*+\\()");

    /**
     * The name of a variable, property or map entry that a value right after it is assigned to, e.g. {@code ares1} of {@code def ares1 =} or
     * {@code [ares1:}, with the separator as its third group, which tells the assignment from the map entry.
     */
    private static final Pattern GRADLE_VALUE_NAME = Pattern.compile("(?:(?<![\\w$.])([A-Za-z_]\\w*+(?:\\s*+\\.\\s*+[A-Za-z_]\\w*+)*+)|['\"]([^'\"\r\n]*+)['\"])\\s*+([=:])\\s*+$");

    /** A quoted map key that a dotted name can hold, e.g. {@code 'ares1'}; any other key, e.g. {@code 'legacy.core'}, is read through its map alone. */
    private static final Pattern GRADLE_KEY_AS_A_NAME = Pattern.compile("[A-Za-z_]\\w*+");

    /** How many maps a dependency notation is read through at most, so that reading its names costs no more than a fixed number of steps. */
    private static final int MAX_MAP_NESTING = 8;

    /**
     * A reference to a name, with the names that are read from it, e.g. {@code deps.current.core}, or {@code libs.ares1} of the interpolation
     * {@code "$libs.ares1"}, whose dollar signs belong to the interpolation and not to the name. A name right after a dot starts no reference of its own,
     * because it is read from the one before the dot. Its first group is the name itself, its second the names read from it, each with its dot.
     */
    private static final Pattern GRADLE_NAME_REFERENCE = Pattern.compile("(?<![\\w.])\\$*+([A-Za-z_]\\w*+)((?:\\s*+\\.\\s*+[A-Za-z_]\\w*+)*+)");

    /** A single name of a reference, so that the names read from one are told apart from the dots and whitespace between them. */
    private static final Pattern GRADLE_NAME = Pattern.compile("[A-Za-z_]\\w*+");

    /**
     * The delimiter that closes a string of a Gradle build, by the delimiter that opens it; the dollar slashy string is the only one whose delimiters
     * differ. A notation must reach the closing one, so the slash of {@code $/de.tum.in.ase:artemis-java-test-sandbox:1.13.0/helper.jar/$} ends no
     * coordinate.
     */
    private static final Map<String, String> STRING_DELIMITERS = Map.of("'", "'", TRIPLE_SINGLE_QUOTE, TRIPLE_SINGLE_QUOTE, "\"", "\"", TRIPLE_DOUBLE_QUOTE, TRIPLE_DOUBLE_QUOTE,
            "/", "/", "$/", "/$");

    /** The names a value may be read through that name no value of their own, e.g. the {@code project.ext} of {@code project.ext.ares1}. */
    private static final Set<String> GRADLE_PROPERTY_ALIASES = Set.of("project", "rootProject", "ext");

    /** How many leading project property aliases of a reference are dropped at most, which is more than a build writes in practice. */
    private static final int MAX_PROPERTY_ALIASES = 3;

    /** A string in double quotes, which interpolates and ends at the end of its line. */
    private static final int DOUBLE_QUOTED = 0;

    /** A string in tripled double quotes, which interpolates and may span lines. */
    private static final int TRIPLE_DOUBLE_QUOTED = 1;

    /** A slashy string {@code /.../}, which interpolates and whose only escape is {@code \/}. */
    private static final int SLASHY = 2;

    /** A dollar slashy string {@code $/.../$}, which interpolates and escapes with dollar signs only. */
    private static final int DOLLAR_SLASHY = 3;

    /** The code of an interpolation {@code ${...}} within a string. */
    private static final int INTERPOLATION = 4;

    /** The delimiter that opens a string that interpolates, by its kind. */
    private static final List<String> OPENING_DELIMITERS = List.of("\"", TRIPLE_DOUBLE_QUOTE, "/", "$/");

    /** The delimiter that closes a string that interpolates, by its kind. */
    private static final List<String> CLOSING_DELIMITERS = List.of("\"", TRIPLE_DOUBLE_QUOTE, "/", "/$");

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

    /**
     * A notation of the Ares 1 library in a Gradle build.
     *
     * @param start      the offset of its match
     * @param delimiter  the offset where the string that names the library starts, including a leading {@code $}, e.g. of {@code $/...:1.13.0/$}
     * @param coordinate whether it is a coordinate rather than a {@code name} entry
     */
    private record Notation(int start, int delimiter, boolean coordinate) {
    }

    /**
     * Where the strings of a Gradle build file are. The marks are filled in while the file is read, so this is no record: two files with equal marks are not
     * the same reading of a file, and a record would compare and print the arrays by their identity anyway.
     */
    private static final class StringMarks {

        /** For each character whether it is code in an interpolation of a string, e.g. {@code libs} in {@code "$libs.ares1"}. */
        private final boolean[] interpolated;

        /** For each character whether a string literal starts there, at its opening delimiter, e.g. at the {@code $} of {@code $/.../$}. */
        private final boolean[] starts;

        private StringMarks(int length) {
            interpolated = new boolean[length];
            starts = new boolean[length];
        }
    }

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
     * Whether the Gradle build declares a dependency on Ares 1: its notation, see {@link #GRADLE_ARES_1_COORDINATE} and {@link #GRADLE_ARES_1_NAME_ENTRY},
     * lies in a declaration of dependencies, see {@link #GRADLE_DEPENDENCY_DECLARATIONS}, or is the value of a name such a declaration uses, e.g.
     * {@code def ares1 = '...'} with {@code testImplementation ares1}. A notation elsewhere, e.g. in
     * {@code println 'de.tum.in.ase:artemis-java-test-sandbox:1.13.0'} of a task, declares none. A notation that does not fill a string of its own, e.g. the
     * {@code /de.tum.in.ase:artemis-java-test-sandbox:1.13.0/} of {@code 'see /de.tum.in.ase:artemis-java-test-sandbox:1.13.0/ for history'} or of a path,
     * is no notation at all.
     */
    private static boolean gradleDeclaresAres1Dependency(String gradleBuild) {
        boolean[] comments = gradleComments(gradleBuild);
        String withoutComments = withoutMarked(gradleBuild, comments);
        // Each notation is judged on its own, so finding the two forms separately only finds each of them.
        List<MatchResult> coordinates = GRADLE_ARES_1_COORDINATE.matcher(withoutComments).results().toList();
        List<MatchResult> nameEntries = GRADLE_ARES_1_NAME_ENTRY.matcher(withoutComments).results().toList();
        if (coordinates.isEmpty() && nameEntries.isEmpty()) {
            return false;
        }
        StringMarks strings = new StringMarks(gradleBuild.length());
        boolean[] noCode = gradleNonCode(gradleBuild, true, strings);
        boolean[] interpolated = strings.interpolated;
        // The coordinate starts at the delimiter of its string, the name entry at the name, whose own group holds the delimiter.
        List<Notation> notations = Stream
                .concat(coordinates.stream().map(coordinate -> new Notation(coordinate.start(), stringStart(withoutComments, strings, coordinate.start(), coordinate.end()), true)),
                        nameEntries.stream().map(nameEntry -> new Notation(nameEntry.start(), stringStart(withoutComments, strings, nameEntry.start(1), nameEntry.end()), false)))
                .filter(notation -> notation.delimiter() >= 0).toList();
        int[] enclosing = enclosingBrackets(withoutComments, noCode);
        List<int[]> declarations = dependencyDeclarations(withoutMarked(gradleBuild, noCode));
        // Read once, so that many notations do not read the declarations again each.
        boolean[] declared = new boolean[gradleBuild.length()];
        Set<String> usedNames = new HashSet<>();
        for (int[] declaration : declarations) {
            Arrays.fill(declared, declaration[0], declaration[1], true);
            // A name in the code or interpolated in a string refers to a variable, e.g. ares1 in "${ares1}", but not the text of a string, e.g. 'org.example:hint'.
            GRADLE_NAME_REFERENCE.matcher(withoutComments).region(declaration[0], declaration[1]).results()
                    .filter(reference -> !noCode[reference.start(1)] || interpolated[reference.start(1)])
                    .forEach(reference -> addUsedNames(withoutComments, noCode, interpolated, usedNames, reference));
        }
        return notations.stream().anyMatch(notation -> declared[notation.start()] || !Collections.disjoint(valueNames(withoutComments, noCode, enclosing, notation), usedNames));
    }

    /**
     * Adds the names a declaration of dependencies uses through a reference: the whole path, e.g. {@code deps.current.core} of
     * {@code testImplementation deps.current.core}, which names no entry of {@code deps.legacy} and not the whole {@code deps}, see {@link #valueNames} and
     * {@link #addPath}.
     *
     * @param interpolated for each character whether it is code in an interpolation of a string, e.g. {@code libs} in {@code "$libs.ares1"}
     */
    private static void addUsedNames(String code, boolean[] noCode, boolean[] interpolated, Set<String> usedNames, MatchResult reference) {
        List<String> names = new ArrayList<>();
        names.add(reference.group(1));
        int read = reference.end(1);
        Matcher parts = GRADLE_NAME.matcher(code).region(reference.start(2), reference.end());
        while (parts.find()) {
            // A $name.name of a string reads a name only where the names are contiguous: the " . note" of "$legacy . note" is text, while the code of a
            // ${...} may space its dots like any other code. The name that follows the gap tells the two apart, because only code in a ${...} is
            // interpolated; the gap itself may be a comment, which is marked as neither.
            if (parts.start() > read + 1 && noCode[parts.start()] && !interpolated[parts.start()]) {
                break;
            }
            names.add(parts.group());
            read = parts.end();
        }
        addPath(usedNames, names);
    }

    /**
     * Adds the names a dotted path may be used by: the path itself, and the path without its leading project property aliases, e.g. {@code ares1} as well as
     * {@code project.ext.ares1}, because those aliases name no value of their own. At most {@link #MAX_PROPERTY_ALIASES} of them are dropped, so that a path
     * costs a fixed number of steps whatever its length.
     */
    private static void addPath(Set<String> names, List<String> path) {
        names.add(String.join(".", path));
        for (int alias = 0; alias < Math.min(MAX_PROPERTY_ALIASES, path.size() - 1) && GRADLE_PROPERTY_ALIASES.contains(path.get(alias)); alias++) {
            names.add(String.join(".", path.subList(alias + 1, path.size())));
        }
    }

    /**
     * @param delimiter the offset of the last character of the delimiter that a notation starts its string with
     * @param end       the offset after the notation, whose last character is the first of the delimiter that closes the string
     * @return the offset where that string starts, e.g. the first quote of a {@code '''} or the {@code $} of a {@code $/.../$}, or -1 if the notation does
     *         not fill a string of the build, e.g. because its delimiter is text within another string, or because the string goes on after it
     */
    private static int stringStart(String code, StringMarks strings, int delimiter, int end) {
        for (int start = delimiter; start >= Math.max(0, delimiter - 2); start--) {
            String closing = STRING_DELIMITERS.get(code.substring(start, delimiter + 1));
            if (closing != null && strings.starts[start] && code.startsWith(closing, end - 1)) {
                return start;
            }
        }
        return -1;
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
     * The names a declaration of dependencies may use the notation by: the name it is assigned to, e.g. {@code ares1} of {@code def ares1 = '...'}, and for
     * the entry of a map the name of the map with its key and the name of the map alone, e.g. {@code legacy.core} and {@code legacy} of
     * {@code def legacy = [core: '...']}. The key alone is none of them: another map may hold another dependency under it, as {@code deps.core} does. A name
     * is qualified as it is written, so {@code deps.legacy = '...'} is named {@code deps.legacy}, and the project property aliases of {@link #addPath} are
     * dropped from it. Only {@link #MAX_MAP_NESTING} maps are read through, which is more than a build nests in practice.
     *
     * @return the names, or none if the notation is not assigned to any
     */
    private static Set<String> valueNames(String code, boolean[] noCode, int[] enclosing, Notation notation) {
        int value = notation.coordinate() ? notation.delimiter() : enclosing[notation.start()];
        Deque<List<String>> names = new ArrayDeque<>();
        for (int level = 0; level < MAX_MAP_NESTING && value >= 0; level++) {
            Matcher assigned = valueNameBefore(code, noCode, value);
            if (assigned == null) {
                break;
            }
            // A written path is split into its names, a quoted key stays one name, and a key no dotted name can hold leaves the path to its map alone.
            names.addFirst(assigned.group(1) != null ? GRADLE_NAME.matcher(assigned.group(1)).results().map(MatchResult::group).toList()
                    : GRADLE_KEY_AS_A_NAME.matcher(assigned.group(2)).matches() ? List.of(assigned.group(2)) : List.of());
            if ("=".equals(assigned.group(3))) {
                // An assignment names the value itself, while a map entry is named by the map it is in, whose own name is read next.
                break;
            }
            value = enclosing[assigned.start()];
        }
        // Every name from the outermost on, e.g. legacy and legacy.core, because a declaration may use the whole map or the entry.
        Set<String> valueNames = new HashSet<>();
        List<String> path = new ArrayList<>();
        for (List<String> part : names) {
            if (part.isEmpty()) {
                // The names of the maps around it are all that reach the value.
                break;
            }
            path.addAll(part);
            addPath(valueNames, path);
        }
        return valueNames;
    }

    /**
     * @param value the offset of a value, of the bracket of the map it is in, or of the key of the entry it is in
     * @return the match of {@link #GRADLE_VALUE_NAME} that names the value, or null if nothing names it there
     */
    private static Matcher valueNameBefore(String code, boolean[] noCode, int value) {
        // Parentheses around a value keep it, e.g. def ares1 = ('...').
        int name = value;
        while (name > Math.max(0, value - MAX_VALUE_DISTANCE) && !noCode[name - 1] && (code.charAt(name - 1) == '(' || Character.isWhitespace(code.charAt(name - 1)))) {
            name--;
        }
        Matcher named = GRADLE_VALUE_NAME.matcher(code).useTransparentBounds(true).region(Math.max(0, name - MAX_VALUE_DISTANCE), name);
        return named.find() ? named : null;
    }

    /**
     * Read in one pass, so that the entries of a map are reached however long the ones before them are.
     *
     * @return for each character the offset of the bracket of the map or arguments it is in, or -1 if it is in none; a brace opens a block or a closure and
     *         no map, so a value within one is assigned to no entry
     */
    private static int[] enclosingBrackets(String code, boolean[] noCode) {
        int[] enclosing = new int[code.length() + 1];
        Deque<Integer> open = new ArrayDeque<>();
        for (int index = 0; index <= code.length(); index++) {
            int bracket = open.isEmpty() ? -1 : open.peek();
            enclosing[index] = bracket >= 0 && code.charAt(bracket) != '{' ? bracket : -1;
            if (index == code.length() || noCode[index]) {
                continue;
            }
            char character = code.charAt(index);
            if ("([{".indexOf(character) >= 0) {
                open.push(index);
            }
            else if (")]}".indexOf(character) >= 0 && !open.isEmpty()) {
                open.pop();
            }
        }
        return enclosing;
    }

    /**
     * @param comments for each character of the POM whether it belongs to a comment
     * @return for each character of a Maven POM whether it lies in its {@code <profiles>} section, whose properties apply only while their profile is active
     */
    private static boolean[] mavenProfiles(String content, boolean[] comments) {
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
        return gradleNonCode(content, true, null);
    }

    /**
     * @return for each character of a Gradle build file whether it belongs to a {@code //} or {@code /* *}{@code /} comment; strings are code here, but
     *         not the comments in their interpolations, e.g. in {@code "${ /* note *}{@code / ares1 }"}
     */
    static boolean[] gradleComments(String content) {
        return gradleNonCode(content, false, null);
    }

    /**
     * @param strings whether the strings are marked as well as the comments
     * @param marks   if not null, filled in for the strings of the build file, see {@link StringMarks}
     * @return for each character of a Gradle build file whether it belongs to a comment or, with {@code strings}, to a string
     */
    private static boolean[] gradleNonCode(String content, boolean strings, StringMarks marks) {
        boolean[] comment = new boolean[content.length()];
        int index = 0;
        // The last token of code before the current one, without whitespace and comments: a word, ++, -- or a single character; a string counts as an operand.
        String previous = ";";
        // Once a slashy string of a kind is not closed, later ones of that kind are read as code, see endOfInterpolatingString.
        boolean[] unclosedSlashy = new boolean[2];
        while (index < content.length()) {
            int end = endOfComment(content, index);
            boolean marked = true;
            if (end < 0) {
                // Where strings are code, the comments in their interpolations are marked as they are read.
                end = endOfStringLiteral(content, index, previous, unclosedSlashy, marks, strings ? null : comment);
                if (end >= 0) {
                    previous = "\"";
                    marked = strings;
                    mark(marks, index);
                }
            }
            if (end < 0) {
                end = endOfCodeToken(content, index);
                previous = tokenAfter(previous, content.substring(index, end));
            }
            else if (marked) {
                Arrays.fill(comment, index, end, true);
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
     * @param marks          if not null, filled in for this string and the ones in its interpolations, see {@link StringMarks}
     * @param comments       if not null, marked for each character of a comment in an interpolation of the string
     * @return the offset after a quoted or slashy string that starts at {@code index}, or -1 if none starts there
     */
    private static int endOfStringLiteral(String content, int index, String previous, boolean[] unclosedSlashy, StringMarks marks, boolean[] comments) {
        if (content.charAt(index) == '\'') {
            String delimiter = content.startsWith("'''", index) ? "'''" : "'";
            return endOfString(content, index + delimiter.length(), delimiter);
        }
        int kind = interpolatingStringAt(content, index, previous);
        if (kind == DOUBLE_QUOTED || kind == TRIPLE_DOUBLE_QUOTED) {
            return endOfInterpolatingString(content, index, kind, marks, comments);
        }
        if (kind >= 0) {
            int slashy = kind - SLASHY;
            int end = unclosedSlashy[slashy] ? -1 : endOfInterpolatingString(content, index, kind, marks, comments);
            unclosedSlashy[slashy] = end < 0;
            return end;
        }
        return -1;
    }

    /**
     * @param previous the last token of code before {@code index}, which decides whether a {@code /} opens a slashy string
     * @return the kind of the string that interpolates and starts at {@code index}, e.g. {@link #DOUBLE_QUOTED}, or -1 if none starts there
     */
    private static int interpolatingStringAt(String content, int index, String previous) {
        if (content.startsWith(TRIPLE_DOUBLE_QUOTE, index)) {
            return TRIPLE_DOUBLE_QUOTED;
        }
        if (content.charAt(index) == '"') {
            return DOUBLE_QUOTED;
        }
        // A $/ opens a dollar slashy string wherever it stands, because no operator ends in a dollar sign, and a dollar sign after a name belongs to it.
        if (content.startsWith("$/", index)) {
            return DOLLAR_SLASHY;
        }
        return content.charAt(index) == '/' && slashyStringMayStartAfter(previous) ? SLASHY : -1;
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
     * Finds the end of a string that interpolates and reads its interpolations as code, so that a string, a comment or a brace within an interpolation
     * does not end it, e.g. in {@code "${"note" ? ares1 : ''}"} or {@code "${({ -> '' })() + ares1}"}. Strings within interpolations are kept on a stack
     * instead of being read recursively, so deep nesting neither overflows nor reads a character twice. Each kind escapes as Groovy does, see
     * {@link #endOfEscape} and {@link #endOfDollarSlashyEscape}. A slashy string that is not closed, which Groovy rejects,
     * leaves later ones of its kind to be read as code, see {@link #gradleNonCode}, so the rest of the file is read at most once for each kind.
     *
     * @param from     the offset of the opening delimiter
     * @param kind     the kind of the string, e.g. {@link #DOUBLE_QUOTED}
     * @param marks    if not null, marked for each character of code in an interpolation, e.g. {@code ares1} in {@code "${ares1}"} or
     *                     {@code "$ares1"}, but not in a string or comment within it; an interpolation that is not closed marks nothing
     * @param comments if not null, marked for each character of a comment in an interpolation; an interpolation that is not closed marks nothing
     * @return the offset after the closing delimiter; the end of the content for a quoted string that is not closed, and -1 for a slashy string that is
     *         not closed, whose {@code /} is then read as code
     */
    private static int endOfInterpolatingString(String content, int from, int kind, StringMarks marks, boolean[] comments) {
        Deque<Frame> frames = new ArrayDeque<>();
        frames.push(new Frame(kind));
        int index = from + OPENING_DELIMITERS.get(kind).length();
        // The offset of the outermost interpolation that is open, whose marks are cleared if the string is not closed.
        int openInterpolation = -1;
        while (index < content.length()) {
            int next = frames.element().kind == INTERPOLATION ? stepInInterpolation(content, index, frames, marks, comments) : stepInString(content, index, frames, marks);
            if (frames.isEmpty()) {
                return next;
            }
            if (frames.size() == 1) {
                openInterpolation = -1;
            }
            else if (openInterpolation < 0) {
                openInterpolation = index;
            }
            index = next;
        }
        if (kind == SLASHY || kind == DOLLAR_SLASHY) {
            // The string is read as code instead, which finds its comments again.
            clear(marks, from, content.length());
            fill(comments, from, content.length(), false);
            return -1;
        }
        if (openInterpolation >= 0) {
            clear(marks, openInterpolation, content.length());
            fill(comments, openInterpolation, content.length(), false);
        }
        return content.length();
    }

    /**
     * Reads the text of the string on top of the frames at {@code index}: an escape, its end, which pops it, the start of an interpolation, which pushes
     * one, or an interpolated name such as {@code $libs.ares}, which is marked.
     *
     * @return the offset after what was read
     */
    private static int stepInString(String content, int index, Deque<Frame> frames, StringMarks marks) {
        Frame string = frames.element();
        int escape = endOfEscape(content, index, string);
        if (escape >= 0) {
            return escape;
        }
        String closing = CLOSING_DELIMITERS.get(string.kind);
        if (content.startsWith(closing, index)) {
            frames.pop();
            return index + closing.length();
        }
        if (string.kind == DOUBLE_QUOTED && content.charAt(index) == '\n') {
            frames.pop();
            return index + 1;
        }
        if (content.startsWith("${", index)) {
            string.interpolating = true;
            frames.push(new Frame(INTERPOLATION));
            return index + 2;
        }
        int end = index + 1;
        if (content.charAt(index) == '$' && end < content.length() && content.charAt(end) != '$' && Character.isJavaIdentifierStart(content.charAt(end))) {
            while (end < content.length() && (Character.isLetterOrDigit(content.charAt(end)) || content.charAt(end) == '_' || content.charAt(end) == '.')) {
                end++;
            }
            fill(marks == null ? null : marks.interpolated, index + 1, end, true);
            string.interpolating = true;
        }
        return end;
    }

    /**
     * @param string the string the escape would be in
     * @return the offset after the escape that starts at {@code index}, or -1 if none does: in quotes a backslash escapes the next character, and in a
     *         slashy string only {@code \/} is an escape
     */
    private static int endOfEscape(String content, int index, Frame string) {
        if (string.kind == SLASHY) {
            return content.startsWith("\\/", index) ? index + 2 : -1;
        }
        if (string.kind == DOLLAR_SLASHY) {
            return endOfDollarSlashyEscape(content, index, string.interpolating);
        }
        return content.charAt(index) == '\\' ? index + 2 : -1;
    }

    /**
     * In a dollar slashy string {@code $/$}, {@code $/} and a run of dollar signs are escapes. Groovy reads such a run as text as long as the string has
     * not interpolated, e.g. in {@code $/$$${ares1}/$}. Once it has, Groovy pairs the dollar signs of a run from the left, so the last one of an odd run
     * starts an interpolation, e.g. in {@code $/${''}$$${ares1}/$}.
     *
     * @param interpolating whether the string has interpolated before {@code index}
     * @return the offset after the escape that starts at {@code index}, or -1 if none does
     */
    private static int endOfDollarSlashyEscape(String content, int index, boolean interpolating) {
        if (content.startsWith("$/", index)) {
            return index + (content.startsWith("$/$", index) ? 3 : 2);
        }
        if (!content.startsWith("$$", index)) {
            return -1;
        }
        int end = index;
        while (end < content.length() && content.charAt(end) == '$') {
            end++;
        }
        boolean lastStartsInterpolation = interpolating && (end - index) % 2 == 1 && end < content.length()
                && (content.charAt(end) == '{' || Character.isJavaIdentifierStart(content.charAt(end)));
        return lastStartsInterpolation ? end - 1 : end;
    }

    /**
     * Reads the code of the interpolation on top of the frames at {@code index}: a comment, which is marked in {@code comments}, a single-quoted string,
     * which is skipped, a string that interpolates, which pushes its frame, the brace that closes the interpolation, which pops it, or a token of code,
     * which is marked in {@code interpolated}.
     *
     * @return the offset after what was read
     */
    private static int stepInInterpolation(String content, int index, Deque<Frame> frames, StringMarks marks, boolean[] comments) {
        Frame interpolation = frames.element();
        int end = endOfComment(content, index);
        if (end >= 0) {
            fill(comments, index, end, true);
            return end;
        }
        char character = content.charAt(index);
        if (character == '\'') {
            String delimiter = content.startsWith("'''", index) ? "'''" : "'";
            interpolation.previous = "\"";
            mark(marks, index);
            return endOfString(content, index + delimiter.length(), delimiter);
        }
        int kind = interpolatingStringAt(content, index, interpolation.previous);
        if (kind >= 0) {
            interpolation.previous = "\"";
            mark(marks, index);
            frames.push(new Frame(kind));
            return index + OPENING_DELIMITERS.get(kind).length();
        }
        if (character == '}' && interpolation.depth == 0) {
            frames.pop();
            return index + 1;
        }
        if (character == '{') {
            interpolation.depth++;
        }
        else if (character == '}') {
            interpolation.depth--;
        }
        end = endOfCodeToken(content, index);
        fill(marks == null ? null : marks.interpolated, index, end, true);
        interpolation.previous = tokenAfter(interpolation.previous, content.substring(index, end));
        return end;
    }

    /** Sets the marks between the offsets to the value, unless there are no marks to set. */
    private static void fill(boolean[] marks, int from, int to, boolean value) {
        if (marks != null) {
            Arrays.fill(marks, from, to, value);
        }
    }

    /** Records that a string starts at the offset, unless there are no marks to set. */
    private static void mark(StringMarks marks, int start) {
        if (marks != null) {
            marks.starts[start] = true;
        }
    }

    /** Takes back the marks between the offsets, e.g. of a slashy string that turns out not to be closed, unless there are no marks to take back. */
    private static void clear(StringMarks marks, int from, int to) {
        if (marks != null) {
            Arrays.fill(marks.interpolated, from, to, false);
            Arrays.fill(marks.starts, from, to, false);
        }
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

    /**
     * @return the offset of the line terminator after {@code from}, which for Groovy is also a lone carriage return, or the length of the content
     */
    private static int endOfLine(String content, int from) {
        int index = from;
        while (index < content.length() && content.charAt(index) != '\n' && content.charAt(index) != '\r') {
            index++;
        }
        return index;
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

    /** A string that interpolates, or an interpolation within one, that {@link #endOfInterpolatingString} reads. */
    private static final class Frame {

        private final int kind;

        /** For an interpolation, the number of braces of its code that are open. */
        private int depth;

        /** For an interpolation, the last token of its code, which decides whether a {@code /} opens a slashy string; an expression follows its start. */
        private String previous = "{";

        /** For a string, whether it has interpolated, which changes how a dollar slashy string reads a run of dollar signs. */
        private boolean interpolating;

        private Frame(int kind) {
            this.kind = kind;
        }
    }
}
