package de.tum.cit.aet.artemis.sandbox.util;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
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

    /** How a statement gives a variable or property its value right after its name: an assignment or a call such as {@code .from(...)}. */
    private static final Pattern TAKES_VALUE = Pattern.compile("\\s*+(?:\\+?=(?!=)|\\.\\s*+(?:from|setFrom|set|convention)\\s*+\\()");

    private static final Pattern IDENTIFIER = Pattern.compile("[A-Za-z_]\\w*+");

    /** A compound assignment other than {@code +=} right after a name, e.g. {@code -=} or {@code ?=}, which may remove or replace what the name holds. */
    private static final Pattern REMOVES_VALUE = Pattern.compile("\\s*+(?:[-*/%&|^?]|\\*\\*|<<|>>>?)=(?!=)");

    /** Anything after a name that may change its value, see {@link #TAKES_VALUE} and {@link #REMOVES_VALUE}. */
    private static final Pattern CHANGES_VALUE = Pattern.compile("(?:" + TAKES_VALUE.pattern() + ")|(?:" + REMOVES_VALUE.pattern() + ")");

    /** The accesses that take the file of a file collection, e.g. {@code .singleFile.absolutePath}, and nothing else. */
    private static final String FILE_ACCESSES = "(?:\\s*+\\.\\s*+(?:singleFile|asPath|absolutePath|path|asFile|get(?:SingleFile|AsPath|AbsolutePath|Path|AsFile)?\\s*+\\(\\s*+\\)))*+";

    /** Exactly a file of a Gradle configuration, e.g. {@code configurations.aresAgent.singleFile}; group 1 is the configuration. */
    private static final Pattern CONFIGURATION_FILE = Pattern.compile("configurations\\s*+\\.\\s*+([A-Za-z_$][\\w$]*+)" + FILE_ACCESSES);

    /** Exactly a file of a variable or property, e.g. {@code agentJar.singleFile.absolutePath}; group 1 is the variable. */
    private static final Pattern VARIABLE_FILE = Pattern.compile("([A-Za-z_]\\w*+)" + FILE_ACCESSES);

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

    /** Ares at the start of a word of a file name, e.g. in {@code ares-agent.jar}, but not in {@code shares.jar}. */
    private static final Pattern ARES_IN_FILE_NAME = Pattern.compile("(?<![a-z])ares");

    /** The option that loads an agent; its value names the agent JAR. */
    static final String JAVA_AGENT_OPTION = "-javaagent:";

    /**
     * The most calls of {@code jvmArgs} or uses of {@code jvmArgumentProviders} that the detection follows. A build file with more is not one of the
     * templates or a variant of them, and following each of them could take long on the server, so its agent counts as one Artemis cannot tell.
     */
    private static final int MAX_GRADLE_CALLS = 64;

    /** The most configurations that declare the Ares agent, agents passed to the tests and declared argument providers the detection follows; see {@link #MAX_GRADLE_CALLS}. */
    static final int MAX_GRADLE_DECLARATIONS = 16;

    /** The most occurrences of a variable or assignments the detection reads the statements of; see {@link #MAX_GRADLE_CALLS}. */
    private static final int MAX_GRADLE_STATEMENTS = 4096;

    /** The longest statement the detection reads; a longer one is cut there, which can only make it miss an agent. */
    static final int MAX_STATEMENT_LENGTH = 4000;

    /**
     * A call that passes arguments to a JVM that Gradle starts, e.g. {@code jvmArgs "-javaagent:..."} or {@code jvmArgs += [...]}, or a use of these arguments,
     * e.g. {@code getJvmArgs().clear()}.
     */
    private static final Pattern GRADLE_JVM_ARGS = Pattern.compile("(?<![\\w$])(?:jvmArgs|[gs]etJvmArgs|allJvmArgs|[gs]etAllJvmArgs)(?![\\w$])");

    /**
     * An assignment right after {@code jvmArgs} or {@code allJvmArgs} that may remove the arguments set so far: a plain one, which replaces them, or a
     * compound one other than {@code +=}, e.g. {@code -=}, which may remove some of them.
     */
    private static final Pattern GRADLE_REPLACING_ASSIGNMENT = Pattern.compile("\\s*+[-*/%&|^<>?:]{0,3}=(?![=~])");

    /** A method call on the arguments right after {@code jvmArgs} or {@code getJvmArgs()}, e.g. {@code .clear()}, which may change the arguments set so far. */
    private static final Pattern GRADLE_MEMBER_ACCESS = Pattern.compile("\\s*+(?:\\(\\s*+\\))?\\s*+[?*]?\\.");

    /** The keyword that declares a variable right before its name, e.g. {@code def} of {@code def jvmArgs = [...]}: the name is no call then. */
    private static final Pattern GRADLE_KEYWORD_DECLARATION = Pattern.compile("(?<![\\w$.])(?:def|var|final)\\s++$");

    /** The type that declares a variable right before its name, e.g. {@code List<String>} of {@code List<String> jvmArgs = [...]}. */
    private static final Pattern GRADLE_TYPED_DECLARATION = Pattern.compile("(?<![\\w$.])[A-Z][\\w$]*+(?:<[^<>\\n]*+>)?(?:\\[\\s*+])*+\\s++$");

    private static final Pattern WHITESPACE = Pattern.compile("\\s++");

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
     * The registration of an argument provider with a task, e.g. {@code jvmArgumentProviders.add(aresJvmArguments)}: group 1 is the method, {@code add}, which
     * takes one provider, or {@code addAll}, which takes a list of them, and group 2 the parenthesis of its call; group 3 is {@code <<}, which takes one
     * provider, and {@code +=} takes either.
     */
    private static final Pattern GRADLE_PROVIDER_REGISTRATION = Pattern.compile("(?<![\\w$])jvmArgumentProviders\\s*+(?:\\.\\s*+(add|addAll)\\s*+(\\()|(<<)|\\+=)");

    /** A new instance of a class created with its constructor, e.g. {@code new AresJvmArguments()}; group 1 is the class. */
    private static final Pattern GRADLE_NEW_INSTANCE = Pattern.compile("new\\s++([A-Za-z_$][\\w$.]*+)\\s*+\\([^()]*+\\)");

    /** A new instance of a class created by Gradle, without whitespace, e.g. {@code objects.newInstance(AresJvmArguments)} of the templates; group 1 is the class. */
    private static final Pattern GRADLE_OBJECTS_INSTANCE = Pattern.compile("(?:project\\.)?objects\\.newInstance\\(([A-Za-z_$][\\w$.]*+)(?:,[^()]*+)?\\)");

    /** The program a task starts in place of the JVM, e.g. {@code executable = 'wrapper.sh'}, which may not pass the arguments on to a JVM. */
    private static final Pattern GRADLE_EXECUTABLE = Pattern.compile("(?<![\\w$])(?:executable|setExecutable)(?![\\w$])");

    /**
     * Any use of the argument providers of a task, e.g. {@code jvmArgumentProviders.clear()} or {@code getJvmArgumentProviders().removeIf { ... }}. One that
     * is no registration may remove the providers registered so far.
     */
    private static final Pattern GRADLE_PROVIDERS = Pattern.compile("(?<![\\w$])(?:jvmArgumentProviders|[gs]etJvmArgumentProviders)(?![\\w$])");

    /** The first word of the code before the brace of a block, e.g. {@code if} of {@code if (...)}. */
    private static final Pattern GRADLE_FIRST_WORD = Pattern.compile("^[A-Za-z_$][\\w$]*+");

    /** The words that start a block that runs only under a condition, e.g. {@code if (...)}. */
    private static final Set<String> CONDITIONAL_WORDS = Set.of("if", "else", "for", "while", "switch", "catch", "do");

    /** The method called last before the brace of a block, e.g. {@code each} of {@code .each}; group 1 is the method. */
    private static final Pattern GRADLE_LAST_CALL = Pattern.compile("\\.\\s*+([A-Za-z_$][\\w$]*+)\\s*+(?:\\([^()]*+\\))?$");

    /** The methods that run a block for each element of something, or only under a condition, e.g. {@code each} or {@code onlyIf}. */
    private static final Set<String> ITERATING_METHODS = Set.of("each", "eachWithIndex", "forEach", "times", "upto", "downto", "step", "collect", "collectMany", "findAll", "find",
            "any", "every", "grep", "inject", "onlyIf");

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
     * e.g. a {@code pom.xml} next to the {@code build.gradle}, does not run; without a pin, the Gradle build counts if there is one. If both pin it, the
     * project type of the exercise decides which one runs, so both have to attach the agent. Only an option that
     * reaches the JVM of every test task counts, see {@link MavenAgentDetection#attachesAresAgent(String)} and {@link #passedJavaAgents(String)}.
     *
     * @param buildFiles the build files at the root of a repository
     * @return whether the build file of the repository's build tool attaches the Ares agent
     */
    public static boolean attachesAresAgent(BuildFiles buildFiles) {
        String gradleBuild = buildFiles.gradleBuild();
        String mavenPom = buildFiles.mavenPom();
        boolean gradlePins = gradleBuild != null && BuildFileSyntax.assignsGradleAresVersion(gradleBuild);
        boolean mavenPins = mavenPom != null && !BuildFileSyntax.aresVersionPins(mavenPom, BuildTool.MAVEN).isEmpty();
        if (gradlePins && mavenPins) {
            // Both build files pin Ares, so the project type of the exercise decides which one runs; whichever it is has to attach the agent.
            return mavenAttachesAresAgent(mavenPom) && gradleFileAttachesAresAgent(gradleBuild);
        }
        Optional<BuildTool> buildTool = TestRepositoryFiles.detectBuildTool(gradleBuild, mavenPom);
        boolean maven = buildTool.map(BuildTool.MAVEN::equals).orElse(gradleBuild == null);
        if (maven) {
            return mavenPom != null && mavenAttachesAresAgent(mavenPom);
        }
        return gradleBuild != null && gradleFileAttachesAresAgent(gradleBuild);
    }

    private static boolean mavenAttachesAresAgent(String mavenPom) {
        return MavenAgentDetection.attachesAresAgent(BuildFileSyntax.mavenWithoutCommentsAndCdata(mavenPom));
    }

    private static boolean gradleFileAttachesAresAgent(String gradleBuild) {
        return gradleAttachesAresAgent(BuildFileSyntax.withoutMarked(gradleBuild, GradleStringSyntax.comments(gradleBuild)));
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
        boolean[] strings = GradleStringSyntax.commentsAndStrings(code);
        List<MatchResult> calls = Stream.of(GRADLE_JVM_ARGS, GRADLE_PROVIDERS, GRADLE_EXECUTABLE).flatMap(pattern -> pattern.matcher(code).results())
                .filter(call -> !strings[call.start()]).sorted(Comparator.comparingInt(MatchResult::start)).toList();
        List<MatchResult> interfaces = GRADLE_PROVIDER_INTERFACE.matcher(code).results().filter(mention -> !strings[mention.start()]).limit(MAX_GRADLE_DECLARATIONS + 1L).toList();
        Optional<GradleTestTasks> testTasks = GradleTestTasks.of(code, strings);
        if (calls.size() > MAX_GRADLE_CALLS || interfaces.size() > MAX_GRADLE_DECLARATIONS || testTasks.isEmpty()) {
            return List.of();
        }
        GradleBuild build = new GradleBuild(code, strings, GradleBraces.of(code, strings), argumentProviders(code, strings, interfaces));
        List<Effect> effects = new ArrayList<>();
        for (MatchResult call : calls) {
            Optional<Effect> effect = effectOf(build, testTasks.get(), call);
            // An addition to tasks Artemis cannot tell proves nothing, but a removal may remove the agent from any test task.
            if (effect.isPresent() && effect.get().scope().reach() == GradleTestTasks.Reach.UNKNOWN && effect.get().removes()) {
                return List.of();
            }
            effect.filter(found -> found.scope().reach() != GradleTestTasks.Reach.UNKNOWN).ifPresent(effects::add);
        }
        return agentsOfEachTestTask(effects, testTasks.get());
    }

    /** A Gradle build file, read once for all its calls. */
    private static final class GradleBuild {

        private final String code;

        /** For each character of the build file whether it belongs to a string. */
        private final boolean[] strings;

        private final GradleBraces braces;

        /** The argument provider classes of the build file. */
        private final List<MatchResult> providers;

        /** The variables that hold an instance of each provider class, see {@link AresAgentDetection#providerHolders}; read once a call registers a provider. */
        private Map<String, Set<String>> holders;

        private GradleBuild(String code, boolean[] strings, GradleBraces braces, List<MatchResult> providers) {
            this.code = code;
            this.strings = strings;
            this.braces = braces;
            this.providers = providers;
        }

        String code() {
            return code;
        }

        boolean[] strings() {
            return strings;
        }

        GradleBraces braces() {
            return braces;
        }

        List<MatchResult> providers() {
            return providers;
        }

        Map<String, Set<String>> providerHolders() {
            if (holders == null) {
                holders = AresAgentDetection.providerHolders(code, providers);
            }
            return holders;
        }
    }

    /**
     * What a call does to the arguments of the test tasks it configures; empty if it changes none Artemis follows, e.g. a call on a task that runs no tests or
     * a registration that may not run. Another program in place of the JVM of a test task, an {@code executable}, may start the tests without the agent,
     * whatever the arguments are, so it removes the agent from every test task.
     */
    private static Optional<Effect> effectOf(GradleBuild build, GradleTestTasks testTasks, MatchResult call) {
        String code = build.code();
        if (declaresVariable(code, call.start())) {
            return Optional.empty();
        }
        GradleTestTasks.Scope scope = testTasks.scopeOf(code, build.strings(), build.braces(), call.start());
        String name = call.group().toLowerCase(Locale.ROOT);
        if (scope.reach() == GradleTestTasks.Reach.NO_TEST_TASK) {
            return Optional.empty();
        }
        if (name.contains("executable")) {
            return Optional.of(new Effect(GradleTestTasks.Scope.UNKNOWN, true, true, List.of(), List.of()));
        }
        int argumentsEnd = endOfArguments(code, build.strings(), call.end());
        // A call that may not run, or whose arguments are not read to their end, proves nothing, but one that may remove the agent counts as removing it.
        boolean certain = argumentsEnd >= 0 && !runsConditionally(code, build.strings(), build.braces(), call.start())
                && !hasCondition(code, build.strings(), call.end(), argumentsEnd);
        if (name.contains("argumentproviders")) {
            return providerEffect(build, call, scope, certain);
        }
        boolean accessed = GRADLE_MEMBER_ACCESS.matcher(code).region(call.end(), code.length()).lookingAt();
        boolean replaces = name.startsWith("set") || accessed || GRADLE_REPLACING_ASSIGNMENT.matcher(code).region(call.end(), code.length()).lookingAt();
        List<String> arguments = certain && !accessed ? GradleArgumentList.javaAgentsIn(code, build.strings(), call.end(), argumentsEnd, true) : List.of();
        return Optional.of(new Effect(scope, replaces, replaces && name.contains("all"), arguments, List.of()));
    }

    /** Whether the name at the offset declares a variable rather than calling something, e.g. {@code jvmArgs} of {@code def jvmArgs = [...]}. */
    private static boolean declaresVariable(String code, int offset) {
        int lineStart = code.lastIndexOf('\n', offset - 1) + 1;
        int from = Math.max(lineStart, offset - MAX_STATEMENT_LENGTH);
        return GRADLE_KEYWORD_DECLARATION.matcher(code).region(from, offset).find() || GRADLE_TYPED_DECLARATION.matcher(code).region(from, offset).find();
    }

    /**
     * What a use of the argument providers does: a registration that certainly runs adds the agents of the providers it registers, see
     * {@link #registeredProviders}, and any other use may remove the providers registered so far.
     */
    private static Optional<Effect> providerEffect(GradleBuild build, MatchResult call, GradleTestTasks.Scope scope, boolean certain) {
        String code = build.code();
        Matcher registration = GRADLE_PROVIDER_REGISTRATION.matcher(code).region(call.start(), code.length());
        if (!registration.lookingAt()) {
            return Optional.of(new Effect(scope, false, true, List.of(), List.of()));
        }
        if (!certain || build.providers().isEmpty() || scope.reach() == GradleTestTasks.Reach.UNKNOWN) {
            return Optional.empty();
        }
        String method = registration.group(1);
        int valueEnd = method != null ? GradleArgumentList.closingBracket(code, build.strings(), registration.start(2), code.length())
                : endOfArguments(code, build.strings(), registration.start());
        if (valueEnd < 0) {
            return Optional.empty();
        }
        boolean single = "add".equals(method) || registration.group(3) != null;
        RegisteredValue registered = new RegisteredValue(registration.end(), valueEnd, single, "addAll".equals(method));
        List<String> provided = registeredProviders(code, build.strings(), registered, build.providers(), build.providerHolders()).stream()
                .flatMap(instance -> providedAgents(code, build.strings(), build.braces(), instance.provider()).stream()
                        .filter(agent -> configuresItsFile(code, build.strings(), build.braces(), agent, instance)))
                .toList();
        return Optional.of(new Effect(scope, false, false, List.of(), provided));
    }

    /**
     * An instance of an argument provider that a registration passes.
     *
     * @param provider the class of the instance, a match of {@link #argumentProviders}
     * @param holder   the variable or property that holds the instance, e.g. {@code aresJvmArguments}; empty for a new instance, e.g.
     *                     {@code objects.newInstance(AresJvmArguments)}
     */
    private record ProviderInstance(MatchResult provider, Optional<String> holder) {
    }

    /**
     * Whether the instance receives the file that an agent of its class takes through one of its properties, e.g. {@code agentJar} of
     * {@code "-javaagent:${agentJar.singleFile.absolutePath}"}: the class itself or the holder of the instance has to give the property a value, as the
     * templates do with {@code aresJvmArguments.agentJar.from(configurations.aresAgent)}. A new instance, or one whose property only another instance
     * configures, passes an empty file, so its agent does not count. An agent that does not take its file through a property, e.g. one that names the
     * configuration itself, is the same for every instance. Which file the property takes is checked later, see {@link #takesFileFrom}.
     */
    private static boolean configuresItsFile(String code, boolean[] strings, GradleBraces braces, String agent, ProviderInstance instance) {
        Matcher interpolation = INTERPOLATION.matcher(agent);
        if (!interpolation.find()) {
            return true;
        }
        Matcher variable = VARIABLE_FILE.matcher(interpolatedExpression(interpolation.group()));
        if (!variable.matches()) {
            return true;
        }
        String property = variable.group(1);
        int classStart = instance.provider().end();
        int classEnd = GradleBraces.endOfBlock(code, strings, classStart);
        Matcher identifier = IDENTIFIER.matcher(code);
        int occurrences = 0;
        while (identifier.find()) {
            if (strings[identifier.start()] || !identifier.group().equals(property)) {
                continue;
            }
            if (++occurrences > MAX_GRADLE_STATEMENTS) {
                return false;
            }
            Matcher assignment = TAKES_VALUE.matcher(GradleStatements.after(code, identifier.end()));
            if (!assignment.lookingAt() || EMPTY_COLLECTION.matcher(GradleStatements.after(code, identifier.end())).matches()) {
                continue;
            }
            // Only a setup that certainly runs counts: in the body of the class itself, e.g. a field initializer, or on the top level of the build file for
            // the holder; one under a condition, e.g. in if (false) { ... }, or in a method or closure, which may never run, leaves the file empty.
            int block = braces.innermostAt(identifier.start());
            if (runsConditionally(code, strings, braces, identifier.start())) {
                continue;
            }
            boolean inClass = identifier.start() >= classStart && identifier.start() < classEnd && block == classStart - 1;
            if (inClass || (block < 0 && instance.holder().filter(holder -> qualifiedBy(code, identifier.start(), holder)).isPresent())) {
                return true;
            }
        }
        return false;
    }

    /** Whether the name at the offset is a property of the holder, e.g. {@code agentJar} in {@code aresJvmArguments.agentJar}. */
    private static boolean qualifiedBy(String code, int offset, String holder) {
        int index = offset;
        while (index > 0 && Character.isWhitespace(code.charAt(index - 1))) {
            index--;
        }
        if (index == 0 || code.charAt(index - 1) != '.') {
            return false;
        }
        index--;
        while (index > 0 && Character.isWhitespace(code.charAt(index - 1))) {
            index--;
        }
        int start = index - holder.length();
        return start >= 0 && code.startsWith(holder, start) && (start == 0 || !isIdentifierPart(code.charAt(start - 1)));
    }

    private static boolean isIdentifierPart(char character) {
        return Character.isLetterOrDigit(character) || character == '_' || character == '$' || character == '.';
    }

    /**
     * The value a registration of argument providers passes.
     *
     * @param start   the offset where the value starts
     * @param end     the offset where the value ends, or -1 if its parentheses are not closed
     * @param single  whether the registration takes a single provider, like {@code add} or {@code <<}
     * @param several whether the registration takes a list of providers, like {@code addAll}; {@code +=} takes either
     */
    private record RegisteredValue(int start, int end, boolean single, boolean several) {
    }

    /**
     * The agents each test task receives, in each order Gradle may configure it in: the calls in the order of the build file, those for every test task
     * before those for the task, and the other way round.
     */
    private static List<List<String>> agentsOfEachTestTask(List<Effect> effects, GradleTestTasks testTasks) {
        List<Effect> everyTask = effects.stream().filter(effect -> effect.scope().reach() == GradleTestTasks.Reach.EVERY_TEST_TASK).toList();
        List<List<String>> passed = new ArrayList<>();
        for (String task : testTasks.names()) {
            List<Effect> ownTask = effects.stream().filter(effect -> effect.scope().reach() == GradleTestTasks.Reach.ONE_TEST_TASK && task.equals(effect.scope().task())).toList();
            passed.add(agentsAfter(effects.stream().filter(effect -> effect.scope().configures(task)).toList()));
            passed.add(agentsAfter(Stream.concat(everyTask.stream(), ownTask.stream()).toList()));
            passed.add(agentsAfter(Stream.concat(ownTask.stream(), everyTask.stream()).toList()));
        }
        // A test task whose name Artemis cannot tell receives only what every test task receives.
        if (testTasks.unnamed()) {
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
     * Whether the call at the offset runs only under a condition: in a block that runs only under a condition or for each element of something, e.g.
     * {@code if (...) { ... }} or {@code .each { ... }}, see {@link #isConditionalBlock}, or in a statement with a condition without braces, e.g.
     * {@code if (ares) jvmArgs '...'}, also with the condition on the line before, or as an operand of a ternary or short-circuit operator.
     *
     * @param strings for each character of the build file whether it belongs to a string
     */
    private static boolean runsConditionally(String code, boolean[] strings, GradleBraces braces, int offset) {
        return runsConditionally(code, strings, braces, offset, new HashMap<>());
    }

    /**
     * Like {@link #runsConditionally(String, boolean[], GradleBraces, int)}, for many calls on the same lines.
     *
     * @param conditionStarts for each start of a line read so far, where its statement starts together with a condition on the lines before, see
     *                            {@link #conditionStart}
     */
    private static boolean runsConditionally(String code, boolean[] strings, GradleBraces braces, int offset, Map<Integer, Integer> conditionStarts) {
        if (braces.around(offset).stream().anyMatch(brace -> isConditionalBlock(GradleBraces.blockOpener(code, strings, brace)))) {
            return true;
        }
        int lineStart = code.lastIndexOf('\n', offset - 1) + 1;
        return hasConditionInStatement(code, strings, conditionStarts.computeIfAbsent(lineStart, start -> conditionStart(code, strings, start)), offset);
    }

    /**
     * Whether the statement before the offset, read from the start, has a condition: the code outside strings after the last semicolon or brace up to the
     * offset, e.g. {@code useAres ? } or {@code if (ares) }. Only that part is read, backwards from the offset, so many statements on one line are each read
     * once. A statement longer than {@link #MAX_STATEMENT_LENGTH} counts as one with a condition, which can only make the detection miss an agent.
     */
    private static boolean hasConditionInStatement(String code, boolean[] strings, int start, int offset) {
        int from = offset;
        while (from > start && (strings[from - 1] || ";{}".indexOf(code.charAt(from - 1)) < 0)) {
            if (offset - from >= MAX_STATEMENT_LENGTH) {
                return true;
            }
            from--;
        }
        StringBuilder statement = new StringBuilder();
        for (int index = from; index < offset; index++) {
            if (!strings[index]) {
                statement.append(code.charAt(index));
            }
        }
        return GRADLE_CONDITION.matcher(statement).find();
    }

    /**
     * Where the statement on the line that starts at the offset begins, together with a condition without braces on the lines before it, which applies to
     * the first statement after it: an else, or a header whose parentheses close at the end of the line before, also one that opens them on an earlier line.
     */
    private static int conditionStart(String code, boolean[] strings, int lineStart) {
        int previousEnd = lineStart - 1;
        while (previousEnd > 0 && Character.isWhitespace(code.charAt(previousEnd - 1))) {
            previousEnd--;
        }
        if (previousEnd <= 0) {
            return lineStart;
        }
        int previousStart = code.lastIndexOf('\n', previousEnd - 1) + 1;
        String previous = code.substring(previousStart, previousEnd).strip();
        if (previous.endsWith("else")) {
            return previousStart;
        }
        if (!previous.endsWith(")")) {
            return lineStart;
        }
        int opening = GradleTestTasks.openingParenthesis(code, strings, previousEnd - 1, Math.max(0, lineStart - MAX_STATEMENT_LENGTH));
        return opening < 0 ? previousStart : code.lastIndexOf('\n', opening) + 1;
    }

    /**
     * Whether the code before the brace of a block starts a block that runs only under a condition or for each element of something, e.g. {@code if (...)},
     * {@code else}, {@code for (...)} or {@code .each}: a call in it may never run.
     */
    private static boolean isConditionalBlock(String opener) {
        Matcher firstWord = GRADLE_FIRST_WORD.matcher(opener);
        Matcher lastCall = GRADLE_LAST_CALL.matcher(opener);
        return (firstWord.find() && CONDITIONAL_WORDS.contains(firstWord.group())) || (lastCall.find() && ITERATING_METHODS.contains(lastCall.group(1)));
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
    private static List<String> providedAgents(String code, boolean[] strings, GradleBraces braces, MatchResult provider) {
        Matcher method = GRADLE_AS_ARGUMENTS.matcher(code).region(provider.end(), GradleBraces.endOfBlock(code, strings, provider.end()));
        while (method.find()) {
            // Only the method of the provider itself, not one of a class or closure in it.
            if (strings[method.start()] || braces.innermostAt(method.start()) != provider.end() - 1) {
                continue;
            }
            int bodyEnd = GradleBraces.endOfBlock(code, strings, method.end());
            Matcher returned = GRADLE_RETURN.matcher(code).region(method.end(), bodyEnd);
            int valueStart = returned.lookingAt() ? returned.end() : method.end();
            int argumentsEnd = endOfArguments(code, strings, valueStart);
            int valueEnd = Math.min(argumentsEnd, bodyEnd);
            return argumentsEnd >= 0 && code.substring(valueEnd, bodyEnd).isBlank() && !hasCondition(code, strings, valueStart, valueEnd)
                    ? GradleArgumentList.javaAgentsIn(code, strings, valueStart, valueEnd, false)
                    : List.of();
        }
        return List.of();
    }

    /**
     * The provider instances that the registration passes to {@code jvmArgumentProviders}: a new instance or a variable that holds one, see
     * {@link #providerHolders}, e.g. {@code jvmArgumentProviders.add(aresJvmArguments)} with {@code def aresJvmArguments = objects.newInstance(AresJvmArguments)},
     * or the elements of a list of them, e.g. {@code jvmArgumentProviders.addAll([aresJvmArguments])}. A value that code transforms, e.g.
     * {@code [aresJvmArguments].findAll { false }}, passes no provider Artemis can tell.
     *
     * @param registered the value the registration passes
     */
    private static List<ProviderInstance> registeredProviders(String code, boolean[] strings, RegisteredValue registered, List<MatchResult> providers,
            Map<String, Set<String>> holders) {
        if (registered.end() < 0) {
            return List.of();
        }
        String value = code.substring(registered.start(), registered.end()).strip();
        List<String> elements;
        if (value.startsWith("[")) {
            int list = code.indexOf('[', registered.start());
            // Add and << take the list as one element, which is no provider.
            if (registered.single() || GradleArgumentList.closingBracket(code, strings, list, registered.end()) != list + value.length() - 1) {
                return List.of();
            }
            elements = listElements(code, strings, list + 1, list + value.length() - 1);
        }
        else {
            elements = registered.several() ? List.of() : List.of(value);
        }
        List<ProviderInstance> instances = new ArrayList<>();
        for (String element : elements) {
            Optional<String> type = providerOf(element, providers, holders);
            Optional<String> holder = instantiatedClass(element).isPresent() ? Optional.empty() : Optional.of(element);
            type.flatMap(name -> providers.stream().filter(provider -> provider.group(1).equals(name)).findFirst())
                    .ifPresent(provider -> instances.add(new ProviderInstance(provider, holder)));
        }
        return instances;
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
            depth += GradleBraces.bracketChange(code.charAt(index));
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
        Optional<String> instantiated = instantiatedClass(expression);
        if (instantiated.isPresent()) {
            return providers.stream().map(provider -> provider.group(1)).filter(instantiated.get()::equals).findFirst();
        }
        return holders.entrySet().stream().filter(holder -> holder.getValue().contains(expression)).map(Map.Entry::getKey).findFirst();
    }

    /** The class an expression creates a new instance of, e.g. {@code AresJvmArguments} of {@code objects.newInstance(AresJvmArguments)}; empty if none. */
    private static Optional<String> instantiatedClass(String expression) {
        Matcher created = GRADLE_NEW_INSTANCE.matcher(expression);
        if (created.matches()) {
            return Optional.of(GradleTestTasks.simpleName(created.group(1)));
        }
        Matcher createdByGradle = GRADLE_OBJECTS_INSTANCE.matcher(WHITESPACE.matcher(expression).replaceAll(""));
        return createdByGradle.matches() ? Optional.of(GradleTestTasks.simpleName(createdByGradle.group(1))) : Optional.empty();
    }

    /**
     * @return for each provider class, by its name, the variables or properties that hold an instance of it: those that a single assignment gives a new
     *         instance of the class, e.g. {@code aresJvmArguments} of {@code def aresJvmArguments = objects.newInstance(AresJvmArguments)}; a variable that
     *         another assignment gives a value, even a new instance of the same class, may hold another instance than the one whose file the build file sets
     *         up, so it does not count. None count if the build file has too many assignments to read, see {@link #MAX_GRADLE_STATEMENTS}.
     */
    private static Map<String, Set<String>> providerHolders(String code, List<MatchResult> providers) {
        Map<String, Set<String>> holders = new HashMap<>();
        providers.forEach(provider -> holders.computeIfAbsent(provider.group(1), name -> new HashSet<>()));
        List<MatchResult> assignments = GRADLE_ASSIGNMENT.matcher(code).results().limit(MAX_GRADLE_STATEMENTS + 1L).toList();
        if (assignments.size() > MAX_GRADLE_STATEMENTS) {
            return holders;
        }
        // The provider class that the only assignment to a name gives a new instance of, by the name; empty if the name is assigned more than once.
        Map<String, Optional<String>> instantiatedByTheOnlyAssignment = new HashMap<>();
        for (MatchResult assignment : assignments) {
            Optional<String> instantiated = providerOf(GradleStatements.after(code, assignment.end()).strip(), providers, Map.of());
            instantiatedByTheOnlyAssignment.merge(assignment.group(1), instantiated, (previous, current) -> Optional.empty());
        }
        instantiatedByTheOnlyAssignment.forEach((name, provider) -> provider.ifPresent(type -> holders.get(type).add(name)));
        return holders;
    }

    /**
     * The end of the statement that starts at the offset, extended to the line on which every bracket that it opens is closed again.
     *
     * @param strings for each character of the build file whether it belongs to a string, whose brackets are text
     * @return the end; -1 if the statement runs on beyond {@link #MAX_STATEMENT_LENGTH} characters, which Artemis does not read, so what it does with its
     *         arguments, e.g. a {@code .replace('ares', 'jacoco')} after many spaces, is unknown
     */
    private static int endOfArguments(String code, boolean[] strings, int offset) {
        String statement = GradleStatements.after(code, offset);
        if (statement.length() >= MAX_STATEMENT_LENGTH && offset + statement.length() < code.length()) {
            return -1;
        }
        int end = offset + statement.length();
        int open = GradleBraces.openBrackets(code, strings, offset, end);
        while (open > 0 && end < code.length()) {
            int next = code.indexOf('\n', end + 1);
            next = next < 0 ? code.length() : next;
            open += GradleBraces.openBrackets(code, strings, end, next);
            end = next;
        }
        return end;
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
        boolean[] strings = GradleStringSyntax.commentsAndStrings(code);
        GradleBraces braces = GradleBraces.of(code, strings);
        // A configuration counts once, so its further declarations need no check, and each line is read for a condition before it once.
        Set<String> configurations = new LinkedHashSet<>();
        Map<Integer, Integer> conditionStarts = new HashMap<>();
        Matcher declaration = GRADLE_ARES_AGENT.matcher(code);
        while (declaration.find() && configurations.size() <= MAX_GRADLE_DECLARATIONS) {
            String configuration = configurationOf(declaration);
            if (!configurations.contains(configuration) && declaredCertainly(code, strings, braces, conditionStarts, declaration.start())) {
                configurations.add(configuration);
            }
        }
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
        // Each agent is checked once, though several test tasks receive it, and the statements of each variable are read once for all configurations.
        Map<String, Boolean> aresAgents = new HashMap<>();
        Map<String, Optional<AliasValues>> aliases = new HashMap<>();
        return passed.stream().allMatch(agents -> agents.stream().anyMatch(agent -> aresAgents.computeIfAbsent(agent,
                candidate -> namesAres(candidate) || aresOnly.stream().anyMatch(configuration -> takesFileFrom(code, strings, braces, aliases, candidate, configuration)))));
    }

    /**
     * Whether the dependency declared at the offset is certainly in its configuration: code rather than text in a string, e.g. in a triple-quoted one, on
     * the top level of the build file or directly in its top-level {@code dependencies} block, and under no condition, e.g. not in {@code if (false) { ... }}.
     * A declaration in a closure or method, which may never run, leaves the configuration empty, so the agent then has no file. A declaration after more
     * than {@link #MAX_STATEMENT_LENGTH} characters of its statement, which Artemis does not read, does not count either.
     *
     * @param strings         for each character of the build file whether it belongs to a string
     * @param conditionStarts for each start of a line read so far, where its statement starts together with a condition on the lines before, see
     *                            {@link #conditionStart}
     */
    private static boolean declaredCertainly(String code, boolean[] strings, GradleBraces braces, Map<Integer, Integer> conditionStarts, int offset) {
        if (strings[offset]) {
            return false;
        }
        // Only the top level and the top-level dependencies block, neither of which runs under a condition.
        int block = braces.innermostAt(offset);
        if (block >= 0 && (braces.innermostAt(block) >= 0 || !"dependencies".equals(GradleBraces.blockOpener(code, strings, block).strip()))) {
            return false;
        }
        // The statement starts after the last semicolon or brace on the line, or with the line together with a condition on the lines before it.
        int start = offset;
        while (start > 0 && (strings[start - 1] || "\n;{}".indexOf(code.charAt(start - 1)) < 0)) {
            if (offset - start >= MAX_STATEMENT_LENGTH) {
                return false;
            }
            start--;
        }
        if (start == 0 || code.charAt(start - 1) == '\n') {
            start = conditionStarts.computeIfAbsent(start, lineStart -> conditionStart(code, strings, lineStart));
        }
        return offset - start <= MAX_STATEMENT_LENGTH && !hasConditionInStatement(code, strings, start, offset);
    }

    /**
     * Whether an interpolated agent takes its file from the configuration: directly, as in {@code "-javaagent:${configurations.aresAgent.singleFile}"}, or
     * through the variable or property it interpolates, as the templates do with {@code "-javaagent:${agentJar.singleFile.absolutePath}"} and
     * {@code aresJvmArguments.agentJar.from(configurations.aresAgent)}. The interpolation and every value the variable takes have to be exactly such a
     * file; a value that merely mentions the configuration, e.g. in a condition such as {@code useAres ? configurations.aresAgent : files('jacoco.jar')},
     * leaves open which file the agent takes.
     */
    private static boolean takesFileFrom(String code, boolean[] strings, GradleBraces braces, Map<String, Optional<AliasValues>> aliases, String agent, String configuration) {
        Matcher interpolation = INTERPOLATION.matcher(agent);
        if (!interpolation.find()) {
            return false;
        }
        // The interpolation has to be the whole path of the JAR, up to the options after =, e.g. not ${configurations.aresAgent.singleFile}.bak, which
        // names another file.
        int options = agent.indexOf('=', interpolation.end());
        if (interpolation.start() != 0 || interpolation.end() != (options < 0 ? agent.length() : options)) {
            return false;
        }
        String expression = interpolatedExpression(interpolation.group());
        if (isFileOf(expression, configuration)) {
            return true;
        }
        Matcher variable = VARIABLE_FILE.matcher(expression);
        if (!variable.matches()) {
            return false;
        }
        // Every statement that gives the variable a value has to take it from the configuration, so a later reassignment to another file does not count.
        Optional<AliasValues> values = aliases.computeIfAbsent(variable.group(1), name -> aliasValues(code, strings, braces, name));
        return values.filter(found -> found.certain() && found.values().stream().allMatch(value -> isFileOf(value, configuration))).isPresent();
    }

    /**
     * The values a variable takes, which do not depend on the configuration, so they are read once for every configuration an agent may take its file from.
     *
     * @param values  every value a statement gives the variable, also one in a string, since an interpolation in it runs code that may give another value
     * @param certain whether a value is certainly given after the variable was last emptied, see {@link #aliasValues}
     */
    private record AliasValues(Set<String> values, boolean certain) {
    }

    /**
     * Reads the statements that give the variable a value. Only an occurrence followed by an assignment or a compound assignment can, so the statement of
     * any other occurrence, e.g. of its name in a string, is not read.
     *
     * @return the values; empty if they cannot be told: the variable occurs more than {@link #MAX_GRADLE_STATEMENTS} times, a compound assignment other
     *         than {@code +=} may remove a value, or it may or may not be emptied under a condition or in a closure
     */
    private static Optional<AliasValues> aliasValues(String code, boolean[] strings, GradleBraces braces, String name) {
        Matcher identifier = IDENTIFIER.matcher(code);
        Matcher changes = CHANGES_VALUE.matcher(code);
        Set<String> values = new HashSet<>();
        boolean certain = false;
        int occurrences = 0;
        Map<Integer, Integer> conditionStarts = new HashMap<>();
        while (identifier.find()) {
            if (!identifier.group().equals(name)) {
                continue;
            }
            // Too many occurrences to read each statement; the value cannot be told then.
            if (++occurrences > MAX_GRADLE_STATEMENTS) {
                return Optional.empty();
            }
            // The statement is cut where the detection stops reading it, so the change has to start within that part, too.
            if (!changes.region(identifier.end(), Math.min(code.length(), identifier.end() + MAX_STATEMENT_LENGTH)).lookingAt()) {
                continue;
            }
            String statement = GradleStatements.after(code, identifier.end());
            // A compound assignment other than +=, e.g. agentJar -= configurations.aresAgent, may remove the file again.
            if (REMOVES_VALUE.matcher(statement).lookingAt()) {
                return Optional.empty();
            }
            Matcher assignment = TAKES_VALUE.matcher(statement);
            if (!strings[identifier.start()] && EMPTY_COLLECTION.matcher(statement).matches()) {
                // An empty file collection, e.g. "def agentJar = files()", only gets its content from the next statements, and one assigned after the setup
                // empties the alias again. Under a condition or in a closure, it may or may not empty it, which leaves the file open.
                if (braces.innermostAt(identifier.start()) >= 0 || runsConditionally(code, strings, braces, identifier.start(), conditionStarts)) {
                    return Optional.empty();
                }
                certain = false;
                continue;
            }
            if (assignment.lookingAt() && !EMPTY_COLLECTION.matcher(statement).matches()) {
                values.add(assignedValue(statement, assignment));
                // Only a value given on the top level of the build file certainly sets the file: one under a condition, e.g. in if (false) { ... }, or in a
                // closure or method, which may never be called, may leave it empty, and text in a string, e.g. in '''...''', sets nothing. A string still
                // counts above, since an interpolation in it runs code that may give another value.
                // Once a value is certain, the conditions of further ones need no reading until the variable is emptied again.
                certain = certain || (!strings[identifier.start()] && braces.innermostAt(identifier.start()) < 0
                        && !runsConditionally(code, strings, braces, identifier.start(), conditionStarts));
            }
        }
        return Optional.of(new AliasValues(values, certain));
    }

    /** @return the expression of an interpolation, e.g. {@code agentJar.singleFile} for {@code ${agentJar.singleFile}} or {@code agentJar} for {@code $agentJar} */
    private static String interpolatedExpression(String interpolation) {
        String expression = interpolation.startsWith("${") ? interpolation.substring(2) : interpolation.substring(1);
        return (expression.endsWith("}") ? expression.substring(0, expression.length() - 1) : expression).strip();
    }

    /** @return the value a statement gives, after its assignment or within the parentheses of its call such as {@code .from(...)}; empty if it has none */
    private static String assignedValue(String statement, Matcher assignment) {
        String value = statement.substring(assignment.end()).strip();
        if (!assignment.group().endsWith("(")) {
            return value;
        }
        return value.endsWith(")") ? value.substring(0, value.length() - 1).strip() : "";
    }

    private static boolean isFileOf(String expression, String configuration) {
        Matcher file = CONFIGURATION_FILE.matcher(expression);
        return file.matches() && file.group(1).equals(configuration);
    }

    /**
     * Whether the file name of the agent JAR names Ares, e.g. {@code ares-agent.jar} or {@code ares-2.2.1-agent.jar}. Only the literal part of the file name
     * counts: neither its directories, e.g. {@code /shares/jacocoagent.jar}, nor the options after {@code =}, e.g. {@code jacocoagent.jar=destfile=ares.exec},
     * nor an interpolation, because a variable is named freely, e.g. {@code ${aresAgentJar}} may hold JaCoCo; an interpolated agent counts only through
     * {@link #takesFileFrom}.
     */
    static boolean namesAres(String agent) {
        String path = INTERPOLATION.matcher(agent).replaceAll("");
        int options = path.indexOf('=');
        String jar = options < 0 ? path : path.substring(0, options);
        String fileName = jar.substring(Math.max(jar.lastIndexOf('/'), jar.lastIndexOf('\\')) + 1);
        return ARES_IN_FILE_NAME.matcher(fileName.toLowerCase(Locale.ROOT)).find();
    }
}
