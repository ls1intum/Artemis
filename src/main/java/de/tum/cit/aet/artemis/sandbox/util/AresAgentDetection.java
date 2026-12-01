package de.tum.cit.aet.artemis.sandbox.util;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;
import java.util.regex.MatchResult;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import de.tum.cit.aet.artemis.sandbox.domain.BuildFiles;
import de.tum.cit.aet.artemis.sandbox.domain.BuildTool;

/**
 * Detects whether the build of a tests repository attaches the Ares agent to the JVM of its tests, which Ares needs to enforce a policy whose language
 * configuration uses {@code INSTRUMENTATION}, e.g. to scan the libraries students use. {@link BuildFileSyntax} tells which parts of a build file are comments,
 * strings or Maven profiles, so that an agent in a comment is not mistaken for one the build attaches.
 */
public final class AresAgentDetection {

    /** The name of a configuration that {@code add} of the dependency handler takes, e.g. {@code add('aresAgent', ...)}, as group 2. */
    private static final String ADDED_TO_CONFIGURATION = "(?<![\\w$])add\\s*+\\(\\s*+['\"]([A-Za-z_$][\\w$]*+)['\"]\\s*+,";

    /**
     * The Ares agent as a Gradle dependency of a configuration, e.g. {@code aresAgent "de.tum.cit.ase:ares:${aresVersion}:agent"} or
     * {@code dependencies.add('aresAgent', "de.tum.cit.ase:ares:${aresVersion}:agent")}; the configuration is group 1 or 2, see {@link #configurationOf}.
     */
    private static final Pattern GRADLE_ARES_AGENT = Pattern
            .compile("(?:(?<![\\w$])([A-Za-z_$][\\w$]*+)\\s*+\\(?|" + ADDED_TO_CONFIGURATION + ")\\s*+['\"]de\\.tum\\.cit\\.ase:ares:[^'\"\\s]+:agent['\"]");

    /** The variable, property or object an interpolation in a Gradle string starts with, e.g. {@code agentJar} in {@code ${agentJar.singleFile}}. */
    private static final Pattern INTERPOLATED_NAME = Pattern.compile("\\$\\{?\\s*+([A-Za-z_]\\w*+)");

    /** How a statement gives a variable or property its value right after its name: an assignment or a call such as {@code .from(...)}. */
    private static final Pattern TAKES_VALUE = Pattern.compile("\\s*+(?:\\+?=(?!=)|\\.\\s*+(?:from|setFrom|set|convention)\\s*+\\()");

    private static final Pattern IDENTIFIER = Pattern.compile("[A-Za-z_]\\w*+");

    /** A reference to a Gradle configuration, e.g. {@code configurations.aresAgent}. */
    private static final Pattern CONFIGURATION_REFERENCE = Pattern.compile("configurations\\s*+\\.\\s*+([A-Za-z_$][\\w$]*+)");

    /** A dependency written after the name of its configuration, e.g. {@code aresAgent "..."} or {@code agent("...")}; group 1 is the configuration. */
    private static final String NAMED_DEPENDENCY = "(?!add\\s*+\\()([A-Za-z_$][\\w$]*+)[ \\t]*+(?:\\(\\s*+)?(?:['\"]|\\w++[ \\t]*+[(:])";

    /** A dependency that {@code add} of the dependency handler declares, e.g. {@code dependencies.add('aresAgent', "...")}; group 2 is the configuration. */
    private static final String ADDED_DEPENDENCY = "(?:dependencies\\s*+\\.\\s*+)?" + ADDED_TO_CONFIGURATION;

    /**
     * A dependency declaration at the start of a line, after a semicolon or after the brace that opens a block, e.g. {@code aresAgent "de.tum.cit.ase:ares:1.0:agent"}
     * or {@code dependencies { agent("de.tum.cit.ase:ares:1.0:agent") }} or {@code add('agent', "de.tum.cit.ase:ares:1.0:agent")}, with the name of its
     * configuration as group 1 or 2, see {@link #configurationOf}; the arguments in parentheses may start on the next line.
     */
    private static final Pattern DEPENDENCY_DECLARATION = Pattern.compile("(?m)(?:^|[;{])[ \\t]*+(?:" + NAMED_DEPENDENCY + "|" + ADDED_DEPENDENCY + ")");

    /** An assignment of an empty file collection. */
    private static final Pattern EMPTY_COLLECTION = Pattern.compile("\\s*+=\\s*+(?:files|objects\\s*+\\.\\s*+fileCollection)\\s*+\\(\\s*+\\)\\s*+");

    /** An interpolation in a Gradle or Maven string, e.g. {@code ${agentJar.singleFile}} or {@code $agentJar}, also one that is not closed. */
    private static final Pattern INTERPOLATION = Pattern.compile("\\$\\{[^}'\"\\n]*+}?|\\$[A-Za-z_]\\w*+");

    /** The last characters of a line after which a Gradle statement continues on the next line. */
    private static final String CONTINUING_ENDS = "=(,.+:";

    /** Ares at the start of a word of a file name, e.g. in {@code ares-agent.jar}, but not in {@code shares.jar}. */
    private static final Pattern ARES_IN_FILE_NAME = Pattern.compile("(?<![a-z])ares");

    /** A conversion of a Gradle string to a plain string, which keeps its value, like the templates use for the arguments of their provider. */
    private static final String TO_STRING = ".toString()";

    /** The option that loads an agent; its value names the agent JAR. */
    static final String JAVA_AGENT_OPTION = "-javaagent:";

    /**
     * The {@code -javaagent} option after a quote; group 1 is the agent. Gradle passes each string as one argument, so only an option at the start of one
     * loads an agent, see {@link #opensStringLiteral}: not one after whitespace or a quote within it, e.g. not in
     * {@code '-Dexample=some -javaagent:ares-agent.jar'} or {@code '-Dexample="-javaagent:ares-agent.jar"'}, which are single system properties.
     */
    private static final Pattern GRADLE_JAVA_AGENT = Pattern.compile("(?<=['\"])-javaagent:((?:\\$\\{[^}'\"\\n]*+}?|[^'\"\\s,)<$]|\\$(?!\\{))*+)");

    /**
     * The most calls of {@code jvmArgs} or uses of {@code jvmArgumentProviders} that the detection follows. A build file with more is not one of the
     * templates or a variant of them, and following each of them could take long on the server, so its agent counts as one Artemis cannot tell.
     */
    private static final int MAX_GRADLE_CALLS = 64;

    /** The most configurations that declare the Ares agent, agents passed to the tests and declared argument providers the detection follows; see {@link #MAX_GRADLE_CALLS}. */
    private static final int MAX_GRADLE_DECLARATIONS = 16;

    /** The most occurrences of a variable or assignments the detection reads the statements of; see {@link #MAX_GRADLE_CALLS}. */
    private static final int MAX_GRADLE_STATEMENTS = 4096;

    /** The most brackets around an argument the detection follows, e.g. three in {@code jvmArgs((['-javaagent:ares-agent.jar']))}. */
    private static final int MAX_ARGUMENT_NESTING = 4;

    /** The longest statement the detection reads; a longer one is cut there, which can only make it miss an agent. */
    private static final int MAX_STATEMENT_LENGTH = 4000;

    /**
     * A call that passes arguments to a JVM that Gradle starts, e.g. {@code jvmArgs "-javaagent:..."} or {@code jvmArgs += [...]}, or a use of these arguments,
     * e.g. {@code getJvmArgs().clear()}.
     */
    private static final Pattern GRADLE_JVM_ARGS = Pattern.compile("(?<![\\w$])(?:jvmArgs|[gs]etJvmArgs|allJvmArgs|[gs]etAllJvmArgs)(?![\\w$])");

    /**
     * An assignment right after {@code jvmArgs} or {@code allJvmArgs} that may remove the arguments set so far: a plain one, which replaces them, or a
     * compound one other than {@code +=}, e.g. {@code -=}, which may remove some of them.
     */
    private static final Pattern GRADLE_REPLACING_ASSIGNMENT = Pattern.compile("\\s*+(?:-|\\*\\*?|/|%|&|\\||\\^|<<|>>>?|\\?:?)?=(?![=~])");

    /** A method call on the arguments right after {@code jvmArgs} or {@code getJvmArgs()}, e.g. {@code .clear()}, which may change the arguments set so far. */
    private static final Pattern GRADLE_MEMBER_ACCESS = Pattern.compile("\\s*+(?:\\(\\s*+\\))?\\s*+[?*]?\\.");

    /** The declaration of a variable right before its name, e.g. {@code def} of {@code def jvmArgs = [...]}: the name is no call then. */
    private static final Pattern GRADLE_DECLARATION = Pattern.compile("(?<![\\w$.])(?:def|var|final|[A-Z][\\w$]*+(?:<[^<>\\n]*+>)?(?:\\[\\s*+])*+)\\s++$");

    /**
     * A class whose instances provide JVM arguments, like {@code AresJvmArguments} of the templates; group 1 is its name. It is searched only around the
     * mentions of {@link #GRADLE_PROVIDER_INTERFACE}, within the bounds of its header, so that a build file with many classes is not scanned again for each.
     */
    private static final Pattern GRADLE_ARGUMENT_PROVIDER = Pattern
            .compile("(?<![\\w$])class\\s++([A-Za-z_$][\\w$]*+)[^{]{0,2000}?(?<![\\w$])CommandLineArgumentProvider(?![\\w$])[^{]{0,2000}+\\{");

    /** The interface of the argument providers. */
    private static final Pattern GRADLE_PROVIDER_INTERFACE = Pattern.compile("(?<![\\w$])CommandLineArgumentProvider(?![\\w$])");

    /** The longest header of an argument provider class around the mention of its interface. */
    private static final int MAX_PROVIDER_HEADER = 2000;

    /**
     * The method of an argument provider that returns its arguments, e.g. {@code Iterable<String> asArguments() { ... }} of the templates; its body starts after the
     * match.
     */
    private static final Pattern GRADLE_AS_ARGUMENTS = Pattern.compile("(?<![\\w$.])asArguments\\s*+\\(\\s*+\\)\\s*+\\{");

    /** The start of the statement that returns the value of a method, with or without {@code return}. */
    private static final Pattern GRADLE_RETURN = Pattern.compile("\\s*+(?:return(?![\\w$])\\s*+)?");

    /**
     * The registration of an argument provider with a task, e.g. {@code jvmArgumentProviders.add(aresJvmArguments)}: group {@code single} is {@code add} or
     * {@code <<}, which take one provider, group {@code several} is {@code addAll}, which takes a list of them, and {@code +=} takes either.
     */
    private static final Pattern GRADLE_PROVIDER_REGISTRATION = Pattern
            .compile("(?<![\\w$])jvmArgumentProviders\\s*+(?:\\.\\s*+(?:(?<single>add)|(?<several>addAll))\\s*+(?<call>\\()|(?<shifted><<)|\\+=)");

    /**
     * A new instance of a class, e.g. {@code objects.newInstance(AresJvmArguments)} of the templates or {@code new AresJvmArguments()}; group 1 or 2 is the
     * class.
     */
    private static final Pattern GRADLE_INSTANCE = Pattern.compile(
            "new\\s++([A-Za-z_$][\\w$.]*+)\\s*+\\([^()]*+\\)" + "|(?:project\\s*+\\.\\s*+)?objects\\s*+\\.\\s*+newInstance\\s*+\\(\\s*+([A-Za-z_$][\\w$.]*+)\\s*+(?:,[^()]*+)?\\)");

    /**
     * Any use of the argument providers of a task, e.g. {@code jvmArgumentProviders.clear()} or {@code getJvmArgumentProviders().removeIf { ... }}. One that
     * is no registration may remove the providers registered so far.
     */
    /** The program a task starts in place of the JVM, e.g. {@code executable = 'wrapper.sh'}, which may not pass the arguments on to a JVM. */
    private static final Pattern GRADLE_EXECUTABLE = Pattern.compile("(?<![\\w$])(?:executable|setExecutable)(?![\\w$])");

    private static final Pattern GRADLE_PROVIDERS = Pattern.compile("(?<![\\w$])(?:jvmArgumentProviders|[gs]etJvmArgumentProviders)(?![\\w$])");

    /**
     * The code before the brace of a block that runs only under a condition or for each element of something, e.g. {@code if (...)}, {@code else},
     * {@code for (...)} or {@code .each}: a call in it may never run.
     */
    private static final Pattern GRADLE_CONDITIONAL_BLOCK = Pattern.compile("(?:^(?:if|else|for|while|switch|catch|do)(?![\\w$]))"
            + "|(?:\\.\\s*+(?:each|eachWithIndex|forEach|times|upto|downto|step|collect|collectMany|findAll|find|any|every|grep|inject|onlyIf)\\s*+(?:\\([^()]*+\\))?$)");

    /** The header of a statement that runs only under a condition, e.g. {@code if (...)} before a call without braces, or a ternary or short-circuit operator. */
    private static final Pattern GRADLE_CONDITION = Pattern.compile("(?<![\\w$])(?:if|else|for|while)(?![\\w$])|\\?|&&|\\|\\|");

    /** An assignment to a variable or property, e.g. {@code def aresJvmArguments = objects.newInstance(AresJvmArguments)}; group 1 is its name. */
    private static final Pattern GRADLE_ASSIGNMENT = Pattern.compile("(?<![\\w$])([A-Za-z_$][\\w$]*+)\\s*+=(?![=~])");

    private AresAgentDetection() {
        throw new UnsupportedOperationException("Utility class");
    }

    /**
     * Whether the build attaches the Ares agent with {@code -javaagent}. Only then does Ares enforce a policy whose language configuration uses
     * {@code INSTRUMENTATION}; the build files of the Artemis templates attach it. A {@code -javaagent} option counts if it names the Ares agent, e.g.
     * {@code ares-agent.jar}, or, in Gradle, takes its file from the configuration that declares the Ares agent, like the templates do with
     * {@code configurations.aresAgent}. Another agent, such as JaCoCo, and text in comments do not count. Only the build file of the build tool that pins
     * the Ares version counts, see {@link TestRepositoryFiles#detectBuildTool(String, String)}, since another build file the repository keeps,
     * e.g. a {@code pom.xml} next to the {@code build.gradle}, does not run; without a pin, the Gradle build counts if there is one. Only an option that
     * reaches the JVM of every test task counts, see {@link MavenAgentDetection#attachesAresAgent(String)} and {@link #passedJavaAgents(String)}.
     *
     * @param buildFiles the build files at the root of a repository
     * @return whether the build file of the repository's build tool attaches the Ares agent
     */
    public static boolean attachesAresAgent(BuildFiles buildFiles) {
        Optional<BuildTool> buildTool = TestRepositoryFiles.detectBuildTool(buildFiles.gradleBuild(), buildFiles.mavenPom());
        boolean maven = buildTool.map(BuildTool.MAVEN::equals).orElse(buildFiles.gradleBuild() == null);
        if (maven) {
            return Stream.ofNullable(buildFiles.mavenPom()).map(content -> BuildFileSyntax.withoutMarked(content, BuildFileSyntax.mavenComments(content)))
                    .anyMatch(MavenAgentDetection::attachesAresAgent);
        }
        return gradleAttachesAresAgent(BuildFileSyntax.withoutMarked(buildFiles.gradleBuild(), BuildFileSyntax.gradleComments(buildFiles.gradleBuild())));
    }

    /**
     * The {@code -javaagent} options the Gradle build passes to the JVM of each of its test tasks, see {@link GradleTestTasks}: in the arguments of
     * {@code jvmArgs}, e.g. {@code test { jvmArgs "-javaagent:..." }}, or in a {@code CommandLineArgumentProvider} whose instance {@code jvmArgumentProviders}
     * receives, like the templates register {@code AresJvmArguments}. Only a call that configures the test task counts, see {@link GradleTestTasks#scopeOf},
     * so an option in a variable, in a method that may never run or in a provider that no test task receives does not count. The calls count in their order:
     * {@code setJvmArgs} or {@code jvmArgs = [...]} replaces the arguments set so far, and {@code setAllJvmArgs} or {@code allJvmArgs = [...]} replaces the
     * arguments of the providers as well. Gradle may run the configuration of one task before or after that of every test task, e.g. the block of
     * {@code tasks.register('structuralTests', Test) { ... }} after {@code tasks.withType(Test).configureEach { ... }}, so each of these orders counts. An
     * {@code executable} that may start another program in place of the JVM of a test task makes the agents ones Artemis cannot tell.
     *
     * @param code the build file without comments
     * @return for each test task and order, the agents passed to its JVM; none if a call may remove the agent from test tasks Artemis cannot tell, or the build
     *         file has more calls or tasks than the detection follows
     */
    private static List<List<String>> passedJavaAgents(String code) {
        boolean[] strings = BuildFileSyntax.gradleCommentsAndStrings(code);
        List<MatchResult> calls = Stream.of(GRADLE_JVM_ARGS, GRADLE_PROVIDERS, GRADLE_EXECUTABLE).flatMap(pattern -> pattern.matcher(code).results())
                .filter(call -> !strings[call.start()]).sorted(Comparator.comparingInt(MatchResult::start)).toList();
        List<MatchResult> interfaces = GRADLE_PROVIDER_INTERFACE.matcher(code).results().filter(mention -> !strings[mention.start()]).limit(MAX_GRADLE_DECLARATIONS + 1L).toList();
        Optional<GradleTestTasks> testTasks = GradleTestTasks.of(code, strings);
        if (calls.size() > MAX_GRADLE_CALLS || interfaces.size() > MAX_GRADLE_DECLARATIONS || testTasks.isEmpty()) {
            return List.of();
        }
        List<MatchResult> providers = argumentProviders(code, strings, interfaces);
        Braces braces = Braces.of(code, strings);
        Map<String, Set<String>> holders = null;
        List<Effect> effects = new ArrayList<>();
        for (MatchResult call : calls) {
            int lineStart = code.lastIndexOf('\n', call.start() - 1) + 1;
            if (GRADLE_DECLARATION.matcher(code).region(Math.max(lineStart, call.start() - MAX_STATEMENT_LENGTH), call.start()).find()) {
                continue;
            }
            GradleTestTasks.Scope scope = testTasks.get().scopeOf(code, strings, braces, call.start());
            if (scope.reach() == GradleTestTasks.Reach.NO_TEST_TASK) {
                continue;
            }
            int argumentsEnd = endOfArguments(code, call.end());
            // A call that may not run proves nothing, but one that may remove the agent counts as removing it.
            boolean certain = !runsConditionally(code, strings, braces, call.start()) && !hasCondition(code, strings, call.end(), argumentsEnd);
            String name = call.group().toLowerCase(Locale.ROOT);
            // Another program in place of the JVM of a test task may start the tests without the agent, whatever the arguments are.
            if (name.contains("executable")) {
                return List.of();
            }
            Effect effect;
            if (name.contains("argumentproviders")) {
                Matcher registration = GRADLE_PROVIDER_REGISTRATION.matcher(code).region(call.start(), code.length());
                if (!registration.lookingAt()) {
                    effect = new Effect(scope, false, true, List.of(), List.of());
                }
                else if (certain && !providers.isEmpty() && scope.reach() != GradleTestTasks.Reach.UNKNOWN) {
                    if (holders == null) {
                        holders = providerHolders(code, providers);
                    }
                    List<String> provided = registeredProviders(code, strings, registration, providers, holders).stream()
                            .flatMap(provider -> providedAgents(code, strings, braces, provider).stream()).toList();
                    effect = new Effect(scope, false, false, List.of(), provided);
                }
                else {
                    continue;
                }
            }
            else {
                boolean accessed = GRADLE_MEMBER_ACCESS.matcher(code).region(call.end(), code.length()).lookingAt();
                boolean replaces = name.startsWith("set") || accessed || GRADLE_REPLACING_ASSIGNMENT.matcher(code).region(call.end(), code.length()).lookingAt();
                List<String> arguments = certain && !accessed ? javaAgentsIn(code, strings, call.end(), argumentsEnd, true) : List.of();
                effect = new Effect(scope, replaces, replaces && name.contains("all"), arguments, List.of());
            }
            if (scope.reach() == GradleTestTasks.Reach.UNKNOWN) {
                // An addition to tasks Artemis cannot tell proves nothing, but a removal may remove the agent from any test task.
                if (effect.removes()) {
                    return List.of();
                }
                continue;
            }
            effects.add(effect);
        }
        List<Effect> everyTask = effects.stream().filter(effect -> effect.scope().reach() == GradleTestTasks.Reach.EVERY_TEST_TASK).toList();
        List<List<String>> passed = new ArrayList<>();
        for (String task : testTasks.get().names()) {
            List<Effect> ownTask = effects.stream().filter(effect -> effect.scope().reach() == GradleTestTasks.Reach.ONE_TEST_TASK && task.equals(effect.scope().task())).toList();
            passed.add(agentsAfter(effects.stream().filter(effect -> effect.scope().configures(task)).toList()));
            passed.add(agentsAfter(Stream.concat(everyTask.stream(), ownTask.stream()).toList()));
            passed.add(agentsAfter(Stream.concat(ownTask.stream(), everyTask.stream()).toList()));
        }
        // A test task whose name Artemis cannot tell receives only what every test task receives.
        if (testTasks.get().unnamed()) {
            passed.add(agentsAfter(everyTask));
        }
        return passed;
    }

    /**
     * What a call does to the arguments of the test tasks it configures.
     *
     * @param replacesArguments whether it replaces the arguments set so far, e.g. {@code setJvmArgs([])}
     * @param replacesProvided  whether it replaces the arguments of the providers registered so far, e.g. {@code jvmArgumentProviders.clear()}
     * @param arguments         the agents it adds to the arguments
     * @param provided          the agents of the providers it registers
     */
    private record Effect(GradleTestTasks.Scope scope, boolean replacesArguments, boolean replacesProvided, List<String> arguments, List<String> provided) {

        boolean removes() {
            return replacesArguments || replacesProvided;
        }
    }

    /** The agents a test task receives from the calls, in their order. */
    private static List<String> agentsAfter(List<Effect> effects) {
        List<String> arguments = new ArrayList<>();
        List<String> provided = new ArrayList<>();
        for (Effect effect : effects) {
            if (effect.replacesArguments()) {
                arguments.clear();
            }
            if (effect.replacesProvided()) {
                provided.clear();
            }
            arguments.addAll(effect.arguments());
            provided.addAll(effect.provided());
        }
        return Stream.concat(arguments.stream(), provided.stream()).toList();
    }

    /** The argument provider classes whose header mentions their interface at one of the offsets, each once. */
    private static List<MatchResult> argumentProviders(String code, boolean[] strings, List<MatchResult> interfaces) {
        Map<Integer, MatchResult> providers = new TreeMap<>();
        for (MatchResult mention : interfaces) {
            Matcher provider = GRADLE_ARGUMENT_PROVIDER.matcher(code).useTransparentBounds(true).region(Math.max(0, mention.start() - MAX_PROVIDER_HEADER),
                    Math.min(code.length(), mention.end() + MAX_PROVIDER_HEADER + 1));
            while (provider.find()) {
                if (!strings[provider.start()] && provider.start() < mention.start() && mention.end() <= provider.end()) {
                    providers.putIfAbsent(provider.start(), provider.toMatchResult());
                    break;
                }
            }
        }
        return List.copyOf(providers.values());
    }

    /**
     * The blocks of a build file, computed once in linear time, so that the blocks around each call need not be searched from the start of the file again.
     */
    static final class Braces {

        /** For each offset, the brace of the innermost block that is open there, or -1. */
        private final int[] innermost;

        /** For each brace that opens a block, the brace of the block around it, or -1. */
        private final int[] parent;

        private Braces(int[] innermost, int[] parent) {
            this.innermost = innermost;
            this.parent = parent;
        }

        static Braces of(String code, boolean[] strings) {
            int[] innermost = new int[code.length() + 1];
            int[] parent = new int[code.length()];
            Deque<Integer> open = new ArrayDeque<>();
            for (int index = 0; index < code.length(); index++) {
                innermost[index] = open.isEmpty() ? -1 : open.peek();
                if (!strings[index] && code.charAt(index) == '{') {
                    parent[index] = innermost[index];
                    open.push(index);
                }
                else if (!strings[index] && code.charAt(index) == '}' && !open.isEmpty()) {
                    open.pop();
                }
            }
            innermost[code.length()] = open.isEmpty() ? -1 : open.peek();
            return new Braces(innermost, parent);
        }

        /** The offset of the brace of the innermost block that is open at the offset, or -1. */
        int innermostAt(int offset) {
            return innermost[offset];
        }

        /** The offsets of the braces of the blocks around the offset, innermost first. */
        List<Integer> around(int offset) {
            List<Integer> braces = new ArrayList<>();
            for (int brace = innermost[offset]; brace >= 0; brace = parent[brace]) {
                braces.add(brace);
            }
            return braces;
        }
    }

    /**
     * Whether the call at the offset runs only under a condition: in a block that runs only under a condition or for each element of something, e.g.
     * {@code if (...) { ... }} or {@code .each { ... }}, see {@link #GRADLE_CONDITIONAL_BLOCK}, or in a statement with a condition without braces, e.g.
     * {@code if (ares) jvmArgs '...'}, also with the condition on the line before, or as an operand of a ternary or short-circuit operator.
     *
     * @param strings for each character of the build file whether it belongs to a string
     */
    private static boolean runsConditionally(String code, boolean[] strings, Braces braces, int offset) {
        if (braces.around(offset).stream().anyMatch(brace -> GRADLE_CONDITIONAL_BLOCK.matcher(blockOpener(code, strings, brace)).find())) {
            return true;
        }
        int lineStart = code.lastIndexOf('\n', offset - 1) + 1;
        int start = lineStart;
        // A condition on the line before, e.g. "if (ares)" or "else", applies to the first statement on the next line.
        int previousEnd = lineStart - 1;
        while (previousEnd > 0 && Character.isWhitespace(code.charAt(previousEnd - 1))) {
            previousEnd--;
        }
        if (previousEnd > 0) {
            int previousStart = code.lastIndexOf('\n', previousEnd - 1) + 1;
            String previous = code.substring(previousStart, previousEnd).strip();
            if (previous.endsWith(")") || previous.endsWith("else")) {
                start = previousStart;
            }
        }
        StringBuilder statement = new StringBuilder();
        for (int index = start; index < offset; index++) {
            char character = code.charAt(index);
            if (strings[index]) {
                continue;
            }
            if (character == ';' || character == '{' || character == '}') {
                statement.setLength(0);
            }
            else {
                statement.append(character);
            }
        }
        return GRADLE_CONDITION.matcher(statement).find();
    }

    /** Whether the code between the offsets uses a ternary or short-circuit operator outside strings, so that a value in it may not be passed. */
    private static boolean hasCondition(String code, boolean[] strings, int from, int to) {
        for (int index = from; index < to; index++) {
            char character = code.charAt(index);
            if (strings[index]) {
                continue;
            }
            boolean doubled = index + 1 < to && code.charAt(index + 1) == character && !strings[index + 1];
            if (character == '?' || ((character == '&' || character == '|') && doubled)) {
                return true;
            }
        }
        return false;
    }

    /**
     * The agents an argument provider passes: those in the value that its {@code asArguments()} returns as its only statement, e.g. the list of arguments of
     * the templates. Another method of the class passes nothing, and a provider whose {@code asArguments()} computes the value in several statements, or
     * that inherits the method, passes none that Artemis can tell.
     *
     * @param strings for each character of the build file whether it belongs to a string
     */
    private static List<String> providedAgents(String code, boolean[] strings, Braces braces, MatchResult provider) {
        Matcher method = GRADLE_AS_ARGUMENTS.matcher(code).region(provider.end(), endOfBlock(code, provider.end()));
        while (method.find()) {
            // Only the method of the provider itself, not one of a class or closure in it.
            if (strings[method.start()] || braces.innermostAt(method.start()) != provider.end() - 1) {
                continue;
            }
            int bodyEnd = endOfBlock(code, method.end());
            Matcher returned = GRADLE_RETURN.matcher(code).region(method.end(), bodyEnd);
            int valueStart = returned.lookingAt() ? returned.end() : method.end();
            int valueEnd = Math.min(endOfArguments(code, valueStart), bodyEnd);
            return code.substring(valueEnd, bodyEnd).isBlank() && !hasCondition(code, strings, valueStart, valueEnd) ? javaAgentsIn(code, strings, valueStart, valueEnd, false)
                    : List.of();
        }
        return List.of();
    }

    /**
     * The agents of the options that start a string between the offsets which is a whole argument, see {@link #GRADLE_JAVA_AGENT} and
     * {@link #isWholeArgument}.
     *
     * @param from      the offset where the arguments start, e.g. right after {@code jvmArgs}
     * @param afterCall whether the arguments follow the name of a call, so that parentheses right at their start are those of the call
     */
    private static List<String> javaAgentsIn(String code, boolean[] strings, int from, int to, boolean afterCall) {
        // More agents than the detection follows make the build file one whose agent cannot be told, see gradleAttachesAresAgent.
        return GRADLE_JAVA_AGENT.matcher(code).region(from, to).results().limit(MAX_GRADLE_DECLARATIONS + 1L)
                .filter(agent -> strings[agent.start()] && isWholeArgument(code, strings, agent.start() - 1, new ArgumentList(from, to, afterCall))).map(agent -> agent.group(1))
                .toList();
    }

    /**
     * The arguments of a call or the value of a method between two offsets.
     *
     * @param afterCall whether the arguments follow the name of a call, so that parentheses right at their start are those of the call
     */
    private record ArgumentList(int from, int to, boolean afterCall) {
    }

    /**
     * Whether the string literal whose opening quote is at the offset is a whole argument, so that it starts the argument Gradle passes: it opens a literal,
     * also as the last of the three quotes of a triple-quoted one, rather than standing within one, e.g. not the inner quote of
     * {@code '-Dexample="-javaagent:ares-agent.jar"'}; the code before it separates arguments (the name of the call, {@code (}, {@code [} or {@code ,}); and
     * the code after it ends one, see {@link #endsArgument}, also after {@code .toString()}. A literal that is concatenated with another one, e.g.
     * {@code '-Dexample=' + '-javaagent:ares-agent.jar'}, or transformed is no argument Artemis can tell.
     */
    private static boolean isWholeArgument(String code, boolean[] strings, int quote, ArgumentList arguments) {
        int opening = quote;
        while (opening > 0 && quote - opening < 2 && code.charAt(opening - 1) == code.charAt(quote)) {
            opening--;
        }
        if (opening > 0 && strings[opening - 1]) {
            return false;
        }
        int before = opening - 1;
        while (before >= arguments.from() && Character.isWhitespace(code.charAt(before))) {
            before--;
        }
        if (before >= arguments.from() && "([,".indexOf(code.charAt(before)) < 0 || !inArgumentList(code, strings, opening, arguments)) {
            return false;
        }
        int after = quote + 1;
        while (after < code.length() && strings[after]) {
            after++;
        }
        if (code.startsWith(TO_STRING, after)) {
            after += TO_STRING.length();
        }
        return endsArgument(code, after, arguments.to());
    }

    /** Whether the code at the offset ends an argument: after whitespace, {@code ,}, {@code )}, {@code ]}, {@code ;}, a brace or the end of the arguments. */
    private static boolean endsArgument(String code, int offset, int to) {
        int after = offset;
        while (after < to && Character.isWhitespace(code.charAt(after))) {
            after++;
        }
        return after >= to || ",)];{}".indexOf(code.charAt(after)) >= 0;
    }

    /**
     * Whether the offset lies directly in the argument list: each bracket around it opens right where the arguments, or the bracket around it, start, and is
     * no brace, e.g. {@code jvmArgs(...)}, {@code jvmArgs([...])} or {@code jvmArgs += [...]}. A bracket after other code groups an expression, e.g.
     * {@code '-Dexample=' + ('-javaagent:ares-agent.jar')}, whose value Artemis cannot tell, and so does one whose value code after it transforms, e.g.
     * {@code ['-javaagent:ares-agent.jar'].collect { ... }}; only the parentheses of the call pass their arguments whatever follows them. A list passes its
     * elements only as the whole value: a list in a list, or next to other arguments, e.g. {@code jvmArgs(['-javaagent:ares-agent.jar'], '-Xmx1g')}, passes
     * its text, and {@code jvmArgs ['-javaagent:ares-agent.jar']} reads an element of the arguments.
     */
    private static boolean inArgumentList(String code, boolean[] strings, int offset, ArgumentList arguments) {
        Deque<Integer> open = new ArrayDeque<>();
        for (int index = arguments.from(); index < offset; index++) {
            char character = code.charAt(index);
            if (strings[index]) {
                continue;
            }
            if ("([{".indexOf(character) >= 0) {
                open.push(index);
            }
            else if (")]}".indexOf(character) >= 0 && !open.isEmpty()) {
                open.pop();
            }
        }
        if (open.size() > MAX_ARGUMENT_NESTING) {
            return false;
        }
        int start = arguments.from();
        boolean inCall = false;
        boolean inList = false;
        for (Iterator<Integer> outward = open.descendingIterator(); outward.hasNext();) {
            int bracket = outward.next();
            char kind = code.charAt(bracket);
            String before = code.substring(start, bracket).strip();
            boolean first = start == arguments.from();
            boolean assignment = first && ("=".equals(before) || "+=".equals(before));
            if (kind == '{' || !(before.isEmpty() || assignment) || (kind == '[' && (inList || (first && arguments.afterCall() && !assignment)))) {
                return false;
            }
            boolean callParentheses = first && arguments.afterCall() && !assignment && kind == '(';
            if (!callParentheses) {
                int closing = closingBracket(code, strings, bracket, arguments.to());
                boolean ends = closing >= 0 && (kind == '[' && inCall ? closesCall(code, closing + 1, arguments.to()) : endsArgument(code, closing + 1, arguments.to()));
                if (!ends) {
                    return false;
                }
            }
            inCall = callParentheses;
            inList |= kind == '[';
            start = bracket + 1;
        }
        return true;
    }

    /** Whether the parenthesis of the call follows the offset, after whitespace, so that the value before it is the only argument. */
    private static boolean closesCall(String code, int offset, int to) {
        int after = offset;
        while (after < to && Character.isWhitespace(code.charAt(after))) {
            after++;
        }
        return after < to && code.charAt(after) == ')';
    }

    /** The offset of the bracket that closes the one at the offset, outside strings, or -1 if it is not closed before {@code to}. */
    private static int closingBracket(String code, boolean[] strings, int bracket, int to) {
        int open = 0;
        for (int index = bracket; index < to; index++) {
            if (!strings[index]) {
                open += bracketChange(code.charAt(index));
                if (open == 0) {
                    return index;
                }
            }
        }
        return -1;
    }

    /**
     * @return the code of the statement before the brace that opens a block, e.g. {@code tasks.withType(Test).configureEach} or {@code def configureAgent()}:
     *         from the end of the previous statement, on the last line that is not blank and does not continue the line before with a method call such as
     *         {@code .configureEach}
     */
    static String blockOpener(String code, boolean[] strings, int brace) {
        int start = brace;
        while (start > 0 && brace - start < MAX_STATEMENT_LENGTH && (strings[start - 1] || ";{}".indexOf(code.charAt(start - 1)) < 0)) {
            start--;
        }
        String[] lines = code.substring(start, brace).split("\n", -1);
        int first = lines.length - 1;
        // A brace on a line of its own opens the block of the statement on the lines before it, e.g. of "if (false)".
        while (first > 0 && lines[first].isBlank()) {
            first--;
        }
        while (first > 0 && lines[first].strip().startsWith(".")) {
            first--;
        }
        // A header whose parentheses span several lines, e.g. "if (" ... ") {", starts on the line that opens them; parentheses in strings do not count.
        while (first > 0 && parenthesesClosedBefore(code, strings, start + lineOffset(lines, first), brace) > 0) {
            first--;
        }
        return String.join("\n", Arrays.copyOfRange(lines, first, lines.length)).strip();
    }

    /** The offset of a line within the text the lines were split from at line breaks. */
    private static int lineOffset(String[] lines, int line) {
        int offset = 0;
        for (int index = 0; index < line; index++) {
            offset += lines[index].length() + 1;
        }
        return offset;
    }

    /**
     * How many parentheses the code between the offsets closes that it does not open, outside strings, e.g. 1 for ") {" of a header whose condition starts
     * on an earlier line.
     */
    private static int parenthesesClosedBefore(String code, boolean[] strings, int from, int to) {
        int open = 0;
        int unopened = 0;
        for (int index = from; index < to; index++) {
            if (strings[index]) {
                continue;
            }
            if (code.charAt(index) == '(') {
                open++;
            }
            else if (code.charAt(index) == ')') {
                if (open > 0) {
                    open--;
                }
                else {
                    unopened++;
                }
            }
        }
        return unopened;
    }

    /**
     * The provider classes whose instance the registration passes to {@code jvmArgumentProviders}: a new instance or a variable that holds one, see
     * {@link #providerHolders}, e.g. {@code jvmArgumentProviders.add(aresJvmArguments)} with {@code def aresJvmArguments = objects.newInstance(AresJvmArguments)},
     * or the elements of a list of them, e.g. {@code jvmArgumentProviders.addAll([aresJvmArguments])}. A value that code transforms, e.g.
     * {@code [aresJvmArguments].findAll { false }}, passes no provider Artemis can tell.
     *
     * @param registration a match of {@link #GRADLE_PROVIDER_REGISTRATION}
     */
    private static List<MatchResult> registeredProviders(String code, boolean[] strings, MatchResult registration, List<MatchResult> providers, Map<String, Set<String>> holders) {
        int valueStart = registration.end();
        int valueEnd = registration.group("call") != null ? closingBracket(code, strings, registration.start("call"), code.length()) : endOfArguments(code, registration.start());
        if (valueEnd < 0) {
            return List.of();
        }
        String value = code.substring(valueStart, valueEnd).strip();
        List<String> elements;
        if (value.startsWith("[")) {
            int list = code.indexOf('[', valueStart);
            // Add and << take the list as one element, which is no provider.
            if (registration.group("single") != null || registration.group("shifted") != null || closingBracket(code, strings, list, valueEnd) != list + value.length() - 1) {
                return List.of();
            }
            elements = listElements(code, strings, list + 1, list + value.length() - 1);
        }
        else {
            elements = registration.group("several") != null ? List.of() : List.of(value);
        }
        Set<String> provided = elements.stream().map(element -> providerOf(element, providers, holders)).flatMap(Optional::stream).collect(Collectors.toSet());
        return providers.stream().filter(provider -> provided.contains(provider.group(1))).toList();
    }

    /** The elements of a list between the offsets, split at its commas outside strings and brackets. */
    private static List<String> listElements(String code, boolean[] strings, int from, int to) {
        List<String> elements = new ArrayList<>();
        int depth = 0;
        int start = from;
        for (int index = from; index < to; index++) {
            if (strings[index]) {
                continue;
            }
            depth += bracketChange(code.charAt(index));
            if (depth == 0 && code.charAt(index) == ',') {
                elements.add(code.substring(start, index).strip());
                start = index + 1;
            }
        }
        elements.add(code.substring(start, to).strip());
        return elements;
    }

    /** The provider class an expression gives an instance of: a new instance of it, or a variable that holds one; empty if Artemis cannot tell. */
    private static Optional<String> providerOf(String expression, List<MatchResult> providers, Map<String, Set<String>> holders) {
        Matcher instance = GRADLE_INSTANCE.matcher(expression);
        if (instance.matches()) {
            String type = GradleTestTasks.simpleName(instance.group(1) != null ? instance.group(1) : instance.group(2));
            return providers.stream().map(provider -> provider.group(1)).filter(type::equals).findFirst();
        }
        return holders.entrySet().stream().filter(holder -> holder.getValue().contains(expression)).map(Map.Entry::getKey).findFirst();
    }

    /**
     * @return for each provider class, by its name, the variables or properties that hold an instance of it: those that every assignment gives a new
     *         instance of the class, e.g. {@code aresJvmArguments} of {@code def aresJvmArguments = objects.newInstance(AresJvmArguments)}; a variable that
     *         another assignment gives a different value, e.g. {@code aresJvmArguments = { -> [] } as CommandLineArgumentProvider}, may hold another
     *         provider, so it does not count. None count if the build file has too many assignments to read, see {@link #MAX_GRADLE_STATEMENTS}.
     */
    private static Map<String, Set<String>> providerHolders(String code, List<MatchResult> providers) {
        Map<String, Set<String>> holders = new HashMap<>();
        providers.forEach(provider -> holders.computeIfAbsent(provider.group(1), name -> new HashSet<>()));
        List<MatchResult> assignments = GRADLE_ASSIGNMENT.matcher(code).results().limit(MAX_GRADLE_STATEMENTS + 1L).toList();
        if (assignments.size() > MAX_GRADLE_STATEMENTS) {
            return holders;
        }
        // The provider class that every assignment to a name gives a new instance of, by the name; empty if the assignments differ.
        Map<String, Optional<String>> instantiatedByEveryAssignment = new HashMap<>();
        for (MatchResult assignment : assignments) {
            Optional<String> instantiated = providerOf(statementAfter(code, assignment.end()).strip(), providers, Map.of());
            instantiatedByEveryAssignment.merge(assignment.group(1), instantiated, (previous, current) -> previous.equals(current) ? previous : Optional.empty());
        }
        instantiatedByEveryAssignment.forEach((name, provider) -> provider.ifPresent(type -> holders.get(type).add(name)));
        return holders;
    }

    /** The end of the statement that starts at the offset, extended to the line on which every bracket that it opens is closed again. */
    private static int endOfArguments(String code, int offset) {
        int end = offset + statementAfter(code, offset).length();
        int open = openBrackets(code, offset, end);
        while (open > 0 && end < code.length()) {
            int next = code.indexOf('\n', end + 1);
            next = next < 0 ? code.length() : next;
            open += openBrackets(code, end, next);
            end = next;
        }
        return end;
    }

    /** The offset of the brace that closes the block whose content starts at the offset. */
    private static int endOfBlock(String code, int offset) {
        int open = 1;
        for (int index = offset; index < code.length(); index++) {
            open += bracketChange(code.charAt(index));
            if (open == 0) {
                return index;
            }
        }
        return code.length();
    }

    private static int openBrackets(String code, int from, int to) {
        return code.substring(from, to).chars().map(character -> bracketChange((char) character)).sum();
    }

    private static int bracketChange(char character) {
        return switch (character) {
            case '(', '[', '{' -> 1;
            case ')', ']', '}' -> -1;
            default -> 0;
        };
    }

    /**
     * @param declaration a match of {@link #GRADLE_ARES_AGENT} or {@link #DEPENDENCY_DECLARATION}
     * @return the configuration it declares a dependency of, written before the dependency or as the first argument of {@code add}
     */
    private static String configurationOf(MatchResult declaration) {
        return declaration.group(declaration.group(1) != null ? 1 : 2);
    }

    /**
     * Checks every configuration that declares the Ares agent, e.g. both {@code smokeAgent} and {@code testAgent}, since the test JVM may take its agent from
     * any of them, and every test task, e.g. both {@code structuralTests} and {@code behaviorTests} of an exercise with sequential test runs.
     */
    private static boolean gradleAttachesAresAgent(String code) {
        List<String> configurations = GRADLE_ARES_AGENT.matcher(code).results().map(AresAgentDetection::configurationOf).distinct().limit(MAX_GRADLE_DECLARATIONS + 1L).toList();
        if (configurations.isEmpty() || configurations.size() > MAX_GRADLE_DECLARATIONS) {
            return false;
        }
        List<List<String>> passed = passedJavaAgents(code);
        if (passed.isEmpty() || passed.stream().anyMatch(agents -> agents.size() > MAX_GRADLE_DECLARATIONS)) {
            return false;
        }
        // A configuration with more dependencies than the Ares agent leaves open which file an agent takes from it, e.g. JaCoCo, so the agent then has to
        // name Ares itself.
        Map<String, Long> dependencies = DEPENDENCY_DECLARATION.matcher(code).results().collect(Collectors.groupingBy(AresAgentDetection::configurationOf, Collectors.counting()));
        List<String> aresOnly = configurations.stream().filter(configuration -> dependencies.getOrDefault(configuration, 0L) == 1).toList();
        // Each agent is checked once, though several test tasks receive it.
        Map<String, Boolean> aresAgents = new HashMap<>();
        return passed.stream().allMatch(agents -> agents.stream().anyMatch(agent -> aresAgents.computeIfAbsent(agent,
                candidate -> namesAres(candidate) || aresOnly.stream().anyMatch(configuration -> takesFileFrom(code, candidate, configuration)))));
    }

    /**
     * Whether an interpolated agent takes its file from the configuration: directly, as in {@code "-javaagent:${configurations.aresAgent.singleFile}"}, or
     * through the variable or property it starts with, as the templates do with {@code "-javaagent:${agentJar.singleFile.absolutePath}"} and
     * {@code aresJvmArguments.agentJar.from(configurations.aresAgent)}.
     */
    private static boolean takesFileFrom(String code, String agent, String configuration) {
        Matcher interpolation = INTERPOLATED_NAME.matcher(agent);
        if (!interpolation.find()) {
            return false;
        }
        if (referencesConfiguration(agent, configuration)) {
            return true;
        }
        // Every statement that gives the variable a value has to take it from the configuration, so a later reassignment to another file does not count.
        String name = interpolation.group(1);
        Matcher identifier = IDENTIFIER.matcher(code);
        boolean takesValue = false;
        int occurrences = 0;
        while (identifier.find()) {
            if (!identifier.group().equals(name)) {
                continue;
            }
            // Too many occurrences to read each statement; the value cannot be told then.
            if (++occurrences > MAX_GRADLE_STATEMENTS) {
                return false;
            }
            String statement = statementAfter(code, identifier.end());
            // An empty file collection, e.g. "def agentJar = files()", only gets its content from the next statements.
            if (TAKES_VALUE.matcher(statement).lookingAt() && !EMPTY_COLLECTION.matcher(statement).matches()) {
                if (!referencesConfiguration(statement, configuration)) {
                    return false;
                }
                takesValue = true;
            }
        }
        return takesValue;
    }

    private static boolean referencesConfiguration(String text, String configuration) {
        return CONFIGURATION_REFERENCE.matcher(text).results().anyMatch(reference -> reference.group(1).equals(configuration));
    }

    /**
     * @return the rest of the statement after the offset, up to a semicolon: the rest of its line and every following line while the statement continues,
     *         because a line ends with an operator such as {@code =} or the next one starts with a method call, as in {@code def agentJar =} followed by
     *         {@code configurations.aresAgent} on the next line
     */
    private static String statementAfter(String code, int offset) {
        String statement = continuedLinesAfter(code, offset);
        return statement.substring(0, endOfStatement(statement));
    }

    /** The offset of the first semicolon outside a quoted string, e.g. not the one of {@code jvmArgs '-Dseparator=;', ...}; the length if there is none. */
    private static int endOfStatement(String statement) {
        char quote = 0;
        boolean escaped = false;
        for (int index = 0; index < statement.length(); index++) {
            char character = statement.charAt(index);
            if (escaped) {
                escaped = false;
            }
            else if (quote != 0) {
                if (character == '\\') {
                    escaped = true;
                }
                else if (character == quote) {
                    quote = 0;
                }
            }
            else if (character == '\'' || character == '"') {
                quote = character;
            }
            else if (character == ';') {
                return index;
            }
        }
        return statement.length();
    }

    /** The lines of the statement after the offset, up to {@link #MAX_STATEMENT_LENGTH} characters. */
    private static String continuedLinesAfter(String code, int offset) {
        int limit = Math.min(code.length(), offset + MAX_STATEMENT_LENGTH);
        int end = code.indexOf('\n', offset);
        while (end >= 0 && end < limit) {
            int last = end - 1;
            while (last >= offset && Character.isWhitespace(code.charAt(last))) {
                last--;
            }
            int next = end + 1;
            while (next < code.length() && Character.isWhitespace(code.charAt(next))) {
                next++;
            }
            boolean continues = (last >= offset && CONTINUING_ENDS.indexOf(code.charAt(last)) >= 0) || (next < code.length() && code.charAt(next) == '.');
            if (!continues) {
                return code.substring(offset, end);
            }
            end = code.indexOf('\n', next);
        }
        return code.substring(offset, limit);
    }

    /**
     * Whether the file name of the agent JAR names Ares, e.g. {@code ares-agent.jar} or {@code ares-2.2.1-agent.jar}. Only the literal part of the file name
     * counts: neither its directories, e.g. {@code /shares/jacocoagent.jar}, nor the options after {@code =}, e.g. {@code jacocoagent.jar=destfile=ares.exec},
     * nor an interpolation, because a variable is named freely, e.g. {@code ${aresAgentJar}} may hold JaCoCo; an interpolated agent counts only through
     * {@link #takesFileFrom(String, String, String)}.
     */
    static boolean namesAres(String agent) {
        String path = INTERPOLATION.matcher(agent).replaceAll("");
        int options = path.indexOf('=');
        String jar = options < 0 ? path : path.substring(0, options);
        String fileName = jar.substring(Math.max(jar.lastIndexOf('/'), jar.lastIndexOf('\\')) + 1);
        return ARES_IN_FILE_NAME.matcher(fileName.toLowerCase(Locale.ROOT)).find();
    }
}
