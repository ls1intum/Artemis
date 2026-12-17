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

    private static final String ARES_1_ARTIFACT = "artemis-java-test-sandbox";

    /**
     * What delimits a Gradle string that may name a dependency: a quote, or the slash of a slashy {@code /.../} or dollar slashy {@code $/.../$} string,
     * which Gradle accepts for a coordinate as well, e.g. {@code testImplementation(/de.tum.in.ase:artemis-java-test-sandbox:1.13.0/)}.
     */
    private static final String GRADLE_STRING_DELIMITER = "['\"/]";

    /** The same delimiter whole, so that a tripled quote or a {@code $/} is not read as its last character alone. */
    private static final String GRADLE_STRING_OPENING = "(?:'''|\"\"\"|\\$/|" + GRADLE_STRING_DELIMITER + ")";

    /** The Ares 1 artifact up to the end of the string that names it, with an optional version, e.g. {@code artemis-java-test-sandbox:1.13.0'}. */
    private static final String ARES_1_ARTIFACT_TO_STRING_END = ARES_1_ARTIFACT + "\\s*+(?::[^'\"/\\s]*+)?" + GRADLE_STRING_DELIMITER;

    /**
     * The Ares 1 library in the coordinate of a Gradle dependency, e.g. {@code 'de.tum.in.ase:artemis-java-test-sandbox:1.13.0'}. The bare name in another
     * string, e.g. in {@code println 'artemis-java-test-sandbox'}, is none, and neither is a path, whose group would contain a slash.
     */
    private static final Pattern GRADLE_ARES_1_COORDINATE = Pattern.compile(GRADLE_STRING_DELIMITER + "[^'\"/\\s:]++\\s*+:\\s*+" + ARES_1_ARTIFACT_TO_STRING_END);

    /**
     * The Ares 1 library in the {@code name} entry of a Gradle dependency, also with a quoted key, e.g. {@code name: 'artemis-java-test-sandbox'}. Its first
     * group is the delimiter that opens the string naming the library, whole, so that a tripled quote and a {@code $/} are read as well.
     */
    private static final Pattern GRADLE_ARES_1_NAME_ENTRY = Pattern
            .compile("(?<![\\w$'\"])(?:name|'name'|\"name\")\\s*+:\\s*+(" + GRADLE_STRING_OPENING + ")\\s*+" + ARES_1_ARTIFACT_TO_STRING_END);

    /**
     * The start of a block that declares dependencies, e.g. {@code dependencies {} also in {@code subprojects}, or {@code dependencies({}, or of a call
     * {@code dependencies.add(...)}.
     */
    private static final Pattern GRADLE_DEPENDENCY_DECLARATIONS = Pattern.compile("(?<![\\w$])dependencies\\s*+(?:\\{|\\(\\s*+\\{|\\.\\s*+add\\s*+\\()");

    /** The separator after the name a value is assigned to, as the last group, which tells the assignment from the map entry, see {@link #GRADLE_VALUE_NAME}. */
    private static final String GRADLE_VALUE_SEPARATOR = "\\s*+([=:])\\s*+$";

    /**
     * The name of a variable, property or map entry that a value right after it is assigned to, as it is written, e.g. {@code ares1} of {@code def ares1 =}
     * or {@code [ares1:}, or {@code deps.legacy} of {@code deps.legacy =}, with the separator as its second group.
     */
    private static final Pattern GRADLE_VALUE_NAME = Pattern.compile("(?<![\\w$.])([A-Za-z_]\\w*+(?:\\s*+\\.\\s*+[A-Za-z_]\\w*+)*+)" + GRADLE_VALUE_SEPARATOR);

    /** The quoted key of a map entry that a value right after it is assigned to, e.g. {@code 'ares1'} of {@code ['ares1':}, with the separator as its second group. */
    private static final Pattern GRADLE_VALUE_KEY = Pattern.compile("['\"]([^'\"\r\n]*+)['\"]" + GRADLE_VALUE_SEPARATOR);

    /** A quoted map key that a dotted name can hold, e.g. {@code 'ares1'}; any other key, e.g. {@code 'legacy.core'}, is read through its map alone. */
    private static final Pattern GRADLE_KEY_AS_A_NAME = Pattern.compile("[A-Za-z_]\\w*+");

    /** How many maps a dependency notation is read through at most, so that reading its names costs no more than a fixed number of steps. */
    private static final int MAX_MAP_NESTING = 8;

    /**
     * The start of a reference to a name, e.g. {@code deps} of {@code deps.current.core}, or {@code libs} of the interpolation {@code "$libs.ares1"}, whose
     * dollar signs belong to the interpolation and not to the name. A name right after a dot starts no reference of its own, because it is read from the
     * one before the dot. Its first group is the name itself; the names read from it follow, see {@link #GRADLE_NEXT_READ_NAME}.
     */
    private static final Pattern GRADLE_NAME_REFERENCE = Pattern.compile("(?<![\\w.])\\$*+([A-Za-z_]\\w*+)");

    /**
     * One name a reference reads from the name before it: after a dot, as its first group, or as the quoted key of a subscript, as its second, because
     * {@code deps['current']} reads the same entry as {@code deps.current}.
     */
    private static final String GRADLE_READ_NAME_SYNTAX = "\\.\\s*+([A-Za-z_]\\w*+)|\\[\\s*+['\"]([^'\"\\r\\n]*+)['\"]\\s*+\\]";

    /** One name a reference reads, see {@link #GRADLE_READ_NAME_SYNTAX}, starting at its dot or bracket. */
    private static final Pattern GRADLE_READ_NAME = Pattern.compile(GRADLE_READ_NAME_SYNTAX);

    /** The next name a reference reads, see {@link #GRADLE_READ_NAME_SYNTAX}, after the whitespace that may precede it. */
    private static final Pattern GRADLE_NEXT_READ_NAME = Pattern.compile("\\s*+(?:" + GRADLE_READ_NAME_SYNTAX + ")");

    /** A single name of a reference, so that the names read from one are told apart from the dots and whitespace between them. */
    private static final Pattern GRADLE_NAME = Pattern.compile("[A-Za-z_]\\w*+");

    /** Whitespace, to tell a contiguous {@code $name.name} of a string from the text after a name. */
    private static final Pattern WHITESPACE = Pattern.compile("\\s");

    /**
     * The delimiter that closes a string of a Gradle build, by the delimiter that opens it; the dollar slashy string is the only one whose delimiters
     * differ. A notation must reach the closing one, so the slash of {@code $/de.tum.in.ase:artemis-java-test-sandbox:1.13.0/helper.jar/$} ends no
     * coordinate.
     */
    private static final Map<String, String> STRING_DELIMITERS = Map.of("'", "'", GradleStringSyntax.TRIPLE_SINGLE_QUOTE, GradleStringSyntax.TRIPLE_SINGLE_QUOTE, "\"", "\"",
            GradleStringSyntax.TRIPLE_DOUBLE_QUOTE, GradleStringSyntax.TRIPLE_DOUBLE_QUOTE, "/", "/", "$/", "/$");

    /** The names a value may be read through that name no value of their own, e.g. the {@code project.ext} of {@code project.ext.ares1}. */
    private static final Set<String> GRADLE_PROPERTY_ALIASES = Set.of("project", "rootProject", "ext");

    /** How many leading project property aliases of a reference are dropped at most, which is more than a build writes in practice. */
    private static final int MAX_PROPERTY_ALIASES = 3;

    /** How far before a value Artemis looks for the name it is assigned to, or for the map or arguments a {@code name} entry is in. */
    private static final int MAX_VALUE_DISTANCE = 1_000;

    /** The start tag of the artifact of a Maven dependency, whose text {@link #mavenElements} reads. */
    private static final Pattern MAVEN_ARTIFACT_ID_START = Pattern.compile("<artifactId\\s*+>");

    /** The end tag of the artifact of a Maven dependency; XML allows whitespace before its {@code >}. */
    private static final Pattern MAVEN_ARTIFACT_ID_END = Pattern.compile("</artifactId\\s*+>");

    /** A CDATA section or a comment in the text of a Maven element. */
    private static final Pattern MAVEN_CDATA_OR_COMMENT = Pattern.compile("<!\\[CDATA\\[(.*?)]]>|<!--.*?-->", Pattern.DOTALL);

    /** The {@code exclusions} of a Maven dependency, whose artifacts are not dependencies of their own but libraries kept out of one. */
    private static final Pattern MAVEN_EXCLUSIONS = Pattern.compile("<exclusions\\s*+>.*?</exclusions\\s*+>", Pattern.DOTALL);

    /** The start of a tag of a POM up to the end of its name, with a slash as its group for a closing tag; see {@link #mavenTagEnd} for the rest. */
    private static final Pattern MAVEN_TAG_START = Pattern.compile("<(/?)[A-Za-z_][\\w.:-]*+");

    private static final String MAVEN_COMMENT_START = "<!--";

    private static final String MAVEN_COMMENT_END = "-->";

    private static final String MAVEN_CDATA_START = "<![CDATA[";

    private static final String MAVEN_CDATA_END = "]]>";

    /** The element whose children are the properties of a POM. */
    private static final String MAVEN_PROPERTIES = "properties";

    /** The element whose children are the dependencies of a POM. */
    private static final String MAVEN_DEPENDENCIES = "dependencies";

    /**
     * The elements whose {@code properties} and {@code dependencies} are the ones of the build. A {@code properties} of a plugin configuration is the
     * plugin's own, and the {@code dependencies} of a {@code dependencyManagement} only pin the version of a dependency that is declared elsewhere.
     */
    private static final Set<String> MAVEN_BUILD_ELEMENTS = Set.of("project", "profile");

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
     * The start tag of any definition of the Ares version in a POM, whatever its value, e.g. also {@code <ares.version>${next.ares.version}</ares.version>},
     * whose text {@link #mavenElements} reads; XML allows whitespace before the {@code >} of both tags.
     */
    private static final Pattern MAVEN_ARES_VERSION_START = Pattern.compile("<ares\\.version\\s*+>");

    /** The end tag of a definition of the Ares version in a POM. */
    private static final Pattern MAVEN_ARES_VERSION_END = Pattern.compile("</ares\\.version\\s*+>");

    /** The start tag of the profiles of a POM; XML allows whitespace before its {@code >}. */
    private static final Pattern MAVEN_PROFILES_START = Pattern.compile("<profiles\\s*+>");

    private static final Pattern MAVEN_PROFILES_END = Pattern.compile("</profiles\\s*+>");

    /** A character written as a reference in the XML of a POM, e.g. {@code &quot;}, {@code &#32;} or {@code &#00032;}, which Maven reads as the character itself. */
    private static final Pattern XML_REFERENCE = Pattern.compile("&(?:#0*+(\\d{1,7})|#[xX]0*+([0-9A-Fa-f]{1,6})|(quot|apos|lt|gt|amp));");

    /**
     * Which build files of a tests repository declare a dependency on the Ares 1 library.
     *
     * @param gradleBuild whether its Gradle build declares one
     * @param mavenPom    whether its POM declares one
     */
    record Ares1Dependencies(boolean gradleBuild, boolean mavenPom) {

        boolean any() {
            return gradleBuild || mavenPom;
        }
    }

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
     * The name a value is assigned to, see {@link #valueNameBefore}.
     *
     * @param start      the offset where the name starts
     * @param names      the names of its path, e.g. {@code deps} and {@code legacy} of {@code deps.legacy}, or none if no dotted name can hold it
     * @param assignment whether it is the name of an assignment rather than the key of a map entry
     */
    private record ValueName(int start, List<String> names, boolean assignment) {
    }

    private BuildFileSyntax() {
        throw new UnsupportedOperationException("Utility class");
    }

    /**
     * @param buildFiles the build files at the root of a repository
     * @return whether a build file declares a dependency on the Ares 1 library {@code artemis-java-test-sandbox}; a mention in a comment, e.g. one that
     *         records the migration to Ares 2, does not count
     */
    static Ares1Dependencies ares1Dependencies(BuildFiles buildFiles) {
        String gradleBuild = buildFiles.gradleBuild();
        String mavenPom = buildFiles.mavenPom();
        return new Ares1Dependencies(gradleBuild != null && gradleDeclaresAres1Dependency(gradleBuild), mavenPom != null && mavenDeclaresAres1Dependency(mavenPom));
    }

    /**
     * The arguments Surefire passes to the test JVM for an {@code argLine}: it splits the text at whitespace outside double or single quotes and removes the
     * quotes, so {@code "-Dexample=some value"} is one argument. The text is the value Maven read, with its references already decoded once, see
     * {@link #decodeXmlReferences}; a reference that remains, e.g. {@code &#32;} written as {@code &amp;#32;}, is text and no space.
     *
     * @param argLine the value of the {@code argLine}, as Maven read it
     * @return its arguments, in order
     */
    static List<String> argLineArguments(String argLine) {
        List<String> arguments = new ArrayList<>();
        StringBuilder argument = new StringBuilder();
        char quote = 0;
        boolean started = false;
        for (char character : argLine.toCharArray()) {
            if (quote != 0) {
                quote = appendQuoted(argument, character, quote);
            }
            else if (character == '"' || character == '\'') {
                quote = character;
                started = true;
            }
            else if (isSurefireSpace(character)) {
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
        // Surefire refuses an argLine with a quote it does not close, so it passes no argument at all.
        if (quote != 0) {
            return List.of();
        }
        if (started) {
            arguments.add(argument.toString());
        }
        return arguments;
    }

    /**
     * Like Surefire, which turns ASCII whitespace into spaces and then splits at spaces only: another space character, e.g. U+2003, stays in the argument.
     */
    private static boolean isSurefireSpace(char character) {
        return character == ' ' || character == '\t' || character == '\n' || character == '\r' || character == '\f' || character == '\u000B';
    }

    /**
     * Reads a character of a quoted part of an argument.
     *
     * @return the quote that is still open: none once the character closes it, otherwise the same
     */
    private static char appendQuoted(StringBuilder argument, char character, char quote) {
        if (character == quote) {
            return 0;
        }
        argument.append(character);
        return quote;
    }

    /**
     * @param xmlText text of a POM as written in its XML
     * @return the text as Maven reads it, with each character reference and predefined entity replaced by its character; a reference to no valid character
     *         stays as written
     */
    static String decodeXmlReferences(String xmlText) {
        return XML_REFERENCE.matcher(xmlText).replaceAll(reference -> {
            String character;
            if (reference.group(3) != null) {
                character = switch (reference.group(3)) {
                    case "quot" -> "\"";
                    case "apos" -> "'";
                    case "lt" -> "<";
                    case "gt" -> ">";
                    default -> "&";
                };
            }
            else {
                int codePoint = reference.group(1) != null ? Integer.parseInt(reference.group(1)) : Integer.parseInt(reference.group(2), 16);
                character = Character.isValidCodePoint(codePoint) ? Character.toString(codePoint) : reference.group();
            }
            return Matcher.quoteReplacement(character);
        });
    }

    /**
     * @return whether a POM declares a dependency on the Ares 1 library: within the {@code dependencies} of the project or of a profile, and not in an
     *         {@code exclusions} element, which keeps the library out of another dependency, and not in a {@code dependencyManagement}, which only pins the
     *         version of a dependency that is declared elsewhere
     */
    private static boolean mavenDeclaresAres1Dependency(String mavenPom) {
        boolean[] masked = mavenCommentsAndCdata(mavenPom);
        String code = withoutMarked(mavenPom, masked);
        boolean[] declared = mavenElementContent(mavenPom, masked, MAVEN_DEPENDENCIES, MAVEN_BUILD_ELEMENTS);
        boolean[] excluded = new boolean[mavenPom.length()];
        MAVEN_EXCLUSIONS.matcher(code).results().forEach(exclusions -> Arrays.fill(excluded, exclusions.start(), exclusions.end(), true));
        // The artifact is read from the POM as written, so that a CDATA section in it, e.g. <artifactId><![CDATA[artemis-java-test-sandbox]]></artifactId>, is
        // read as its text; only an element that starts outside a comment or a CDATA section counts.
        return mavenElements(mavenPom, MAVEN_ARTIFACT_ID_START, MAVEN_ARTIFACT_ID_END).stream().anyMatch(
                artifact -> !masked[artifact.start()] && declared[artifact.start()] && !excluded[artifact.start()] && ARES_1_ARTIFACT.equals(mavenText(artifact.text()).strip()));
    }

    /**
     * An element of a POM.
     *
     * @param start the offset of its start tag
     * @param text  its text as written, with its CDATA sections and comments, see {@link #mavenText}
     */
    private record MavenElement(int start, String text) {
    }

    /**
     * The elements of a POM with the tags, whose text holds characters, CDATA sections and comments, but no other element. Each start tag is read once, and a
     * CDATA section or a comment that is not closed is searched for its end once, so a POM of many such tags is read in linear time.
     */
    private static List<MavenElement> mavenElements(String pom, Pattern startTag, Pattern endTag) {
        List<MavenElement> elements = new ArrayList<>();
        Matcher start = startTag.matcher(pom);
        Matcher end = endTag.matcher(pom);
        // Where the search for the end of a CDATA section and of a comment found none; it finds none from any later offset either.
        int[] unclosed = { Integer.MAX_VALUE, Integer.MAX_VALUE };
        int from = 0;
        while (start.find(from)) {
            int textEnd = mavenTextEnd(pom, start.end(), unclosed);
            if (textEnd >= 0 && end.region(textEnd, pom.length()).lookingAt()) {
                elements.add(new MavenElement(start.start(), pom.substring(start.end(), textEnd)));
                from = end.end();
            }
            else {
                from = start.end();
            }
        }
        return elements;
    }

    /**
     * @param unclosed where the search for the end of a CDATA section, first, and of a comment, second, found none; updated here
     * @return the offset of the first {@code <} after the offset that opens neither a CDATA section nor a comment; -1 if there is none or a section or a
     *         comment before it is not closed
     */
    private static int mavenTextEnd(String pom, int from, int[] unclosed) {
        int index = from;
        while (true) {
            int open = pom.indexOf('<', index);
            if (open < 0) {
                return -1;
            }
            boolean cdata = pom.startsWith(MAVEN_CDATA_START, open);
            if (!cdata && !pom.startsWith(MAVEN_COMMENT_START, open)) {
                return open;
            }
            int kind = cdata ? 0 : 1;
            int contentStart = open + (cdata ? MAVEN_CDATA_START.length() : MAVEN_COMMENT_START.length());
            int close = contentStart >= unclosed[kind] ? -1 : pom.indexOf(cdata ? "]]>" : MAVEN_COMMENT_END, contentStart);
            if (close < 0) {
                unclosed[kind] = Math.min(unclosed[kind], contentStart);
                return -1;
            }
            index = close + 3;
        }
    }

    /** @return the text of a Maven element as Maven reads it: with the content of its CDATA sections and without its comments */
    static String mavenText(String written) {
        return MAVEN_CDATA_OR_COMMENT.matcher(written).replaceAll(section -> Matcher.quoteReplacement(section.group(1) == null ? "" : section.group(1)));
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
        boolean[] comments = GradleStringSyntax.comments(gradleBuild);
        String withoutComments = withoutMarked(gradleBuild, comments);
        // Each notation is judged on its own, so finding the two forms separately only finds each of them.
        List<MatchResult> coordinates = GRADLE_ARES_1_COORDINATE.matcher(withoutComments).results().toList();
        List<MatchResult> nameEntries = GRADLE_ARES_1_NAME_ENTRY.matcher(withoutComments).results().toList();
        if (coordinates.isEmpty() && nameEntries.isEmpty()) {
            return false;
        }
        GradleStringSyntax.StringMarks strings = new GradleStringSyntax.StringMarks(gradleBuild.length());
        boolean[] noCode = GradleStringSyntax.nonCode(gradleBuild, true, strings);
        boolean[] interpolated = strings.interpolated;
        // The coordinate starts at the delimiter of its string, the name entry at the name, whose own group holds the delimiter.
        List<Notation> notations = Stream
                .concat(coordinates.stream().map(coordinate -> new Notation(coordinate.start(), stringStart(withoutComments, strings, coordinate.start(), coordinate.end()), true)),
                        nameEntries.stream().map(nameEntry -> new Notation(nameEntry.start(), stringStart(withoutComments, strings, nameEntry.end(1) - 1, nameEntry.end()), false)))
                .filter(notation -> notation.delimiter() >= 0).toList();
        int[] enclosing = enclosingBrackets(withoutComments, noCode);
        List<int[]> declarations = dependencyDeclarations(withoutMarked(gradleBuild, noCode));
        // Read once, so that many notations do not read the declarations again each.
        boolean[] declared = new boolean[gradleBuild.length()];
        Set<String> usedNames = new HashSet<>();
        for (int[] declaration : declarations) {
            Arrays.fill(declared, declaration[0], declaration[1], true);
            Matcher reference = GRADLE_NAME_REFERENCE.matcher(withoutComments).region(declaration[0], declaration[1]);
            while (reference.find()) {
                // A name in the code or interpolated in a string refers to a variable, e.g. ares1 in "${ares1}", but not the text of a string, e.g. 'org.example:hint'.
                // The text reads no names, so the scan goes on after its own word, and an interpolation after it, e.g. the $legacy of "prefix['$legacy']", is a
                // reference of its own.
                int end = reference.end(1);
                if (!noCode[reference.start(1)] || interpolated[reference.start(1)]) {
                    // The scan goes on where the names the reference reads end, so that an interpolation in a part it does not read, e.g. the $legacy in the
                    // text subscript of "$deps.current['$legacy']", is a reference of its own.
                    end = addUsedNames(withoutComments, noCode, interpolated, usedNames, reference, endOfReadNames(withoutComments, reference.end(1), declaration[1]));
                }
                reference.region(end, declaration[1]);
            }
        }
        return notations.stream().anyMatch(notation -> declared[notation.start()] || !Collections.disjoint(valueNames(withoutComments, noCode, enclosing, notation), usedNames));
    }

    /**
     * Adds the names a declaration of dependencies uses through a reference: the whole path, e.g. {@code deps.current.core} of
     * {@code testImplementation deps.current.core}, which names no entry of {@code deps.legacy} and not the whole {@code deps}, see {@link #valueNames} and
     * {@link #addPath}.
     *
     * @param interpolated for each character whether it is code in an interpolation of a string, e.g. {@code libs} in {@code "$libs.ares1"}
     * @param end          the offset after the names read from the reference, see {@link #endOfReadNames}
     * @return the offset after the names the reference reads, which is before {@code end} if a part of it is no name it reads, e.g. a subscript in text
     */
    private static int addUsedNames(String code, boolean[] noCode, boolean[] interpolated, Set<String> usedNames, MatchResult reference, int end) {
        List<String> names = new ArrayList<>();
        names.add(reference.group(1));
        int read = reference.end(1);
        Matcher parts = GRADLE_READ_NAME.matcher(code).region(read, end);
        while (parts.find()) {
            boolean subscript = parts.group(2) != null;
            String part = parts.group(subscript ? 2 : 1);
            // Text of a string, and not interpolated code, which a ${...} holds.
            boolean text = noCode[parts.start()] && !interpolated[parts.start()];
            // A $name.name of a string reads a name only where the names are contiguous: the " . note" of "$legacy . note" is text, while the code of a
            // ${...} may space its dots like any other code. The name that is read tells the two apart, because only code in a ${...} is interpolated;
            // the whitespace itself may surround a comment, which is marked as neither.
            boolean spaced = WHITESPACE.matcher(code).region(read, parts.end()).find();
            // A subscript reads an entry only in code, within a ${...} as well; after a shorthand $name.name the ['...'] of a string is text. A key no dotted
            // name can hold, e.g. deps['legacy.core'], is reached through the names read so far alone, as in valueNames.
            if ((text && (spaced || subscript)) || !GRADLE_KEY_AS_A_NAME.matcher(part).matches()) {
                break;
            }
            names.add(part);
            read = parts.end();
        }
        addPath(usedNames, names);
        return read;
    }

    /**
     * Reads the names a reference reads from its name in one pass, part by part, so that a long reference costs no more than its length.
     *
     * @param from  the offset after the name of the reference
     * @param limit the offset the names must end before, e.g. the end of a declaration of dependencies
     * @return the offset after the names read from it, e.g. after the {@code .current.core} of {@code deps.current.core}, or {@code from} if it reads none
     */
    private static int endOfReadNames(String code, int from, int limit) {
        Matcher next = GRADLE_NEXT_READ_NAME.matcher(code);
        int end = from;
        while (next.region(end, limit).lookingAt()) {
            end = next.end();
        }
        return end;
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
    private static int stringStart(String code, GradleStringSyntax.StringMarks strings, int delimiter, int end) {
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
            ValueName assigned = valueNameBefore(code, noCode, value);
            if (assigned == null) {
                break;
            }
            names.addFirst(assigned.names());
            // An assignment names the value itself, so no name is read after it, as for a value in no map; a map entry is named by the map it is in, whose
            // own name is read next.
            value = assigned.assignment() ? -1 : enclosing[assigned.start()];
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
     * @return the name of {@link #GRADLE_VALUE_NAME} or the key of {@link #GRADLE_VALUE_KEY} that names the value, or null if nothing names it there
     */
    private static ValueName valueNameBefore(String code, boolean[] noCode, int value) {
        // Parentheses around a value keep it, e.g. def ares1 = ('...'), also with a comment between them, which the code holds as whitespace; a parenthesis
        // in the text of a string is none.
        int name = value;
        while (name > Math.max(0, value - MAX_VALUE_DISTANCE) && (Character.isWhitespace(code.charAt(name - 1)) || (code.charAt(name - 1) == '(' && !noCode[name - 1]))) {
            name--;
        }
        int from = Math.max(0, name - MAX_VALUE_DISTANCE);
        // At most one of the two names a value: the character before the separator is either part of a name or a quote.
        Matcher written = GRADLE_VALUE_NAME.matcher(code).useTransparentBounds(true).region(from, name);
        if (written.find()) {
            // A written path is split into its names.
            return new ValueName(written.start(), GRADLE_NAME.matcher(written.group(1)).results().map(MatchResult::group).toList(), "=".equals(written.group(2)));
        }
        Matcher quoted = GRADLE_VALUE_KEY.matcher(code).useTransparentBounds(true).region(from, name);
        if (quoted.find()) {
            // A quoted key stays one name, and a key no dotted name can hold leaves the path to its map alone.
            List<String> names = GRADLE_KEY_AS_A_NAME.matcher(quoted.group(1)).matches() ? List.of(quoted.group(1)) : List.of();
            return new ValueName(quoted.start(), names, "=".equals(quoted.group(2)));
        }
        return null;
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
     * Read in one pass, so that a POM with many properties is still read in linear time.
     *
     * @param element the element whose whole content is marked, e.g. the {@code dependencies} of a POM
     * @param parents the elements one of which must hold it, so that a {@code properties} of a plugin configuration, whose elements are the plugin's own,
     *                    defines no property of the build and a {@code dependencies} of a {@code dependencyManagement} declares no dependency
     * @return for each character whether it is within such an element
     */
    private static boolean[] mavenElementContent(String content, boolean[] masked, String element, Set<String> parents) {
        String code = withoutMarked(content, masked);
        boolean[] within = new boolean[content.length() + 1];
        // The name of each open element and whether it is one that the characters within it belong to, so that no tag reads the elements above it again.
        Deque<String> elements = new ArrayDeque<>();
        Deque<Boolean> opens = new ArrayDeque<>();
        int open = 0;
        Matcher tags = MAVEN_TAG_START.matcher(code);
        int from = 0;
        int search = 0;
        while (tags.find(search)) {
            int end = mavenTagEnd(code, tags.end());
            if (end < 0) {
                // No tag starts here, e.g. at a < in a quoted value that is not closed; one may start right after it.
                search = tags.start() + 1;
                continue;
            }
            search = end;
            // The state before the tag also covers the tag's own first character, so that an element right after its parent is within it.
            Arrays.fill(within, from, tags.start() + 1, open > 0);
            from = end;
            if (!tags.group(1).isEmpty()) {
                elements.pollFirst();
                open -= Boolean.TRUE.equals(opens.pollFirst()) ? 1 : 0;
            }
            else if (code.charAt(end - 2) != '/') {
                String name = code.substring(tags.start() + 1, tags.end());
                String parent = elements.peekFirst();
                boolean opener = element.equals(name) && parent != null && parents.contains(parent);
                elements.addFirst(name);
                opens.addFirst(opener);
                open += opener ? 1 : 0;
            }
        }
        Arrays.fill(within, from, within.length, open > 0);
        return within;
    }

    /**
     * Reads the rest of a tag of a POM after its name: whitespace with its attributes, if any, and its end, {@code >} or {@code />}. A quoted attribute value
     * is read as a whole, so a {@code >} in it, e.g. in {@code <echo message=">"/>}, does not end the tag.
     *
     * @param nameEnd the offset after the name of the tag
     * @return the offset after the end of the tag; -1 if none follows, e.g. after a quoted value that is not closed
     */
    private static int mavenTagEnd(String code, int nameEnd) {
        int index = nameEnd;
        if (index < code.length() && isRegexWhitespace(code.charAt(index))) {
            index = afterMavenAttributes(code, index + 1);
        }
        if (code.startsWith("/>", index)) {
            return index + 2;
        }
        return code.startsWith(">", index) ? index + 1 : -1;
    }

    /** @return the offset of the first {@code >} or {@code />} after the attributes of a tag that start at the offset, outside their quoted values */
    private static int afterMavenAttributes(String code, int from) {
        int index = from;
        while (index < code.length() && code.charAt(index) != '>' && !code.startsWith("/>", index)) {
            char character = code.charAt(index);
            if (character == '"' || character == '\'') {
                int close = code.indexOf(character, index + 1);
                if (close < 0) {
                    return index;
                }
                index = close;
            }
            index++;
        }
        return index;
    }

    /** @return whether the character is whitespace as {@code \\s} of a regular expression reads it */
    private static boolean isRegexWhitespace(char character) {
        return character == ' ' || character == '\t' || character == '\n' || character == '\u000B' || character == '\f' || character == '\r';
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
        String code = gradle ? withoutMarked(content, GradleStringSyntax.comments(content)) : content;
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
        return assignments(withoutMarked(gradleBuild, GradleStringSyntax.comments(gradleBuild)), true, readByTheBuild(gradleBuild, true)).findAny().isPresent();
    }

    /**
     * @param code the build file, for Gradle with its comments blanked
     * @return the offsets of the assignments of the Ares version that the build reads, whatever their value
     */
    private static IntStream assignments(String code, boolean gradle, IntPredicate counts) {
        IntStream starts = gradle ? GRADLE_ARES_VERSION_ASSIGNMENT.matcher(code).results().mapToInt(MatchResult::start)
                : mavenElements(code, MAVEN_ARES_VERSION_START, MAVEN_ARES_VERSION_END).stream().mapToInt(MavenElement::start);
        return starts.filter(counts);
    }

    /**
     * @return whether the build reads an assignment of the Ares version at an offset: not in a comment or a Gradle string, not in a Maven profile and not
     *         as a local variable of a Gradle method or closure
     */
    private static IntPredicate readByTheBuild(String content, boolean gradle) {
        boolean[] noCode = gradle ? GradleStringSyntax.commentsAndStrings(content) : mavenCommentsAndCdata(content);
        if (!gradle) {
            boolean[] profiles = mavenProfiles(content, noCode);
            boolean[] properties = mavenElementContent(content, noCode, MAVEN_PROPERTIES, MAVEN_BUILD_ELEMENTS);
            return start -> !noCode[start] && !profiles[start] && properties[start];
        }
        // Read once for all assignments, so a build file with many of them is still read in linear time.
        int[] depths = braceDepths(content, noCode);
        String code = withoutMarked(content, noCode);
        return start -> !noCode[start] && !declaresLocalGradleVariable(content, noCode, depths, start) && !assignsThroughAnotherObject(code, start);
    }

    /**
     * @return whether a profile of the POM pins the Ares version; while such a profile is active, e.g. through {@code activeByDefault}, Maven uses its pin
     *         instead of the one of the POM itself
     */
    static boolean pinsInMavenProfile(String pom) {
        boolean[] comments = mavenCommentsAndCdata(pom);
        boolean[] profiles = mavenProfiles(pom, comments);
        // Whatever its value, also a reference to another property, the definition of the profile replaces the one of the POM itself.
        return mavenElements(pom, MAVEN_ARES_VERSION_START, MAVEN_ARES_VERSION_END).stream().anyMatch(definition -> !comments[definition.start()] && profiles[definition.start()]);
    }

    /**
     * @param code the build file with its comments and strings blanked, so that a comment between the names of a receiver does not hide it
     * @return whether the Gradle code at the offset assigns the Ares version to a field of an object that is no project property, e.g.
     *         {@code versions.aresVersion = '2.3.0'} of a map of its own, which the build does not read; the project property aliases of {@link #addPath},
     *         e.g. the {@code project.ext} of {@code project.ext.aresVersion}, are the project itself
     */
    private static boolean assignsThroughAnotherObject(String code, int offset) {
        // The names are read backwards from the offset, so a build file full of assignments is read in linear time; searching each region for a chain that
        // ends at its offset would try every start in it.
        List<String> names = new ArrayList<>();
        List<String> receiver = List.of();
        for (int nameStart = nameBefore(code, offset, offset); nameStart >= 0; nameStart = nameBefore(code, nameStart, offset)) {
            int nameEnd = nameStart;
            while (nameEnd < code.length() && isWordCharacter(code.charAt(nameEnd))) {
                nameEnd++;
            }
            names.add(code.substring(nameStart, nameEnd));
            // A chain that follows a dot is part of a longer expression, e.g. the b. of f().b.aresVersion, so it names no receiver of its own.
            if (nameStart == 0 || code.charAt(nameStart - 1) != '.') {
                receiver = List.copyOf(names);
            }
        }
        return !receiver.isEmpty() && !GRADLE_PROPERTY_ALIASES.containsAll(receiver);
    }

    /**
     * @param position where the name of a receiver or the assignment starts
     * @param offset   the offset of the assignment, beyond {@link #MAX_VALUE_DISTANCE} before which no name is read
     * @return the start of the name before the dot that precedes the position, e.g. of {@code ext} for {@code aresVersion} in {@code ext.aresVersion}; -1 if no
     *         dot precedes it, or no name precedes the dot
     */
    private static int nameBefore(String code, int position, int offset) {
        int dot = startOfWhitespace(code, position);
        if (dot == 0 || code.charAt(dot - 1) != '.') {
            return -1;
        }
        int nameEnd = startOfWhitespace(code, dot - 1);
        int nameStart = nameEnd;
        while (nameStart > 0 && isWordCharacter(code.charAt(nameStart - 1))) {
            nameStart--;
        }
        boolean noName = nameStart == nameEnd || Character.isDigit(code.charAt(nameStart)) || nameStart < offset - MAX_VALUE_DISTANCE;
        return noName ? -1 : nameStart;
    }

    /**
     * @return the offset at which the whitespace that ends at {@code end} starts
     */
    private static int startOfWhitespace(String code, int end) {
        int start = end;
        while (start > 0 && isWhitespace(code.charAt(start - 1))) {
            start--;
        }
        return start;
    }

    /** Whether the character is one of {@code \s}: a space, tab, line feed, vertical tab, form feed or carriage return. */
    private static boolean isWhitespace(char character) {
        return character == ' ' || character == '\t' || character == '\n' || character == 0x0B || character == '\f' || character == '\r';
    }

    /** Whether the character is one of {@code \w}: an ASCII letter or digit or the underscore. */
    private static boolean isWordCharacter(char character) {
        return (character >= 'a' && character <= 'z') || (character >= 'A' && character <= 'Z') || (character >= '0' && character <= '9') || character == '_';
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
     * @return for each character of a Maven POM whether it belongs to an XML comment
     */
    static boolean[] mavenCommentsAndCdata(String content) {
        boolean[] masked = new boolean[content.length()];
        // The next opening of each kind, searched again only once it lies behind, so that the content is read once however many sections it holds.
        int comment = content.indexOf(MAVEN_COMMENT_START);
        int cdata = content.indexOf(MAVEN_CDATA_START);
        int index = 0;
        while (comment >= 0 || cdata >= 0) {
            // Whichever starts first: the delimiter of the other kind within a section is part of its text, e.g. the <![CDATA[ of a comment.
            boolean isComment = cdata < 0 || (comment >= 0 && comment < cdata);
            String opening = isComment ? MAVEN_COMMENT_START : MAVEN_CDATA_START;
            String closing = isComment ? MAVEN_COMMENT_END : MAVEN_CDATA_END;
            int start = isComment ? comment : cdata;
            int close = content.indexOf(closing, start + opening.length());
            index = close < 0 ? content.length() : close + closing.length();
            Arrays.fill(masked, start, index, true);
            comment = nextOpening(content, MAVEN_COMMENT_START, comment, index);
            cdata = nextOpening(content, MAVEN_CDATA_START, cdata, index);
        }
        return masked;
    }

    /**
     * The POM as Maven reads its elements: without comments, which Maven drops without a trace, e.g. within {@code -javaagent:<!-- -->ares-agent.jar}, and with the text of each
     * CDATA section in place of the section, written
     * as XML text, e.g. {@code <![CDATA[-Da=<b>]]>} as {@code -Da=&lt;b&gt;}, so that a value in CDATA reads like the same value without it and the
     * markup in it is no element.
     *
     * @param content the content of a Maven POM
     * @return the content to read the elements and their values from
     */
    static String mavenWithoutCommentsAndCdata(String content) {
        StringBuilder result = new StringBuilder(content.length());
        int comment = content.indexOf(MAVEN_COMMENT_START);
        int cdata = content.indexOf(MAVEN_CDATA_START);
        int index = 0;
        while (comment >= 0 || cdata >= 0) {
            boolean isComment = cdata < 0 || (comment >= 0 && comment < cdata);
            result.append(content, index, isComment ? comment : cdata);
            index = isComment ? skipComment(content, comment) : appendCdata(content, cdata, result);
            comment = nextOpening(content, MAVEN_COMMENT_START, comment, index);
            cdata = nextOpening(content, MAVEN_CDATA_START, cdata, index);
        }
        return result.append(content, index, content.length()).toString();
    }

    /** @return the offset after the comment that starts at the offset, which Maven drops; the end of the content if it is not closed */
    private static int skipComment(String content, int start) {
        int close = content.indexOf(MAVEN_COMMENT_END, start + MAVEN_COMMENT_START.length());
        return close < 0 ? content.length() : close + MAVEN_COMMENT_END.length();
    }

    /**
     * Appends the text of the CDATA section that starts at the offset as XML text.
     *
     * @return the offset after the section; the end of the content if it is not closed
     */
    private static int appendCdata(String content, int start, StringBuilder result) {
        int close = content.indexOf(MAVEN_CDATA_END, start + MAVEN_CDATA_START.length());
        String text = content.substring(start + MAVEN_CDATA_START.length(), close < 0 ? content.length() : close);
        result.append(text.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;"));
        return close < 0 ? content.length() : close + MAVEN_CDATA_END.length();
    }

    /**
     * @param opening the delimiter that opens a section, e.g. {@code <!--}
     * @param current the offset of the next opening found so far, or -1 if there is none
     * @param from    the offset after the last section read
     * @return the offset of the next opening at or after {@code from}, searched again only if the one found so far lies behind it, or -1 if there is none
     */
    private static int nextOpening(String content, String opening, int current, int from) {
        return current >= 0 && current < from ? content.indexOf(opening, from) : current;
    }

}
