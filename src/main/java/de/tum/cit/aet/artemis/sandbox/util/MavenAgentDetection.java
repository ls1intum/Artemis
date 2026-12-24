package de.tum.cit.aet.artemis.sandbox.util;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.BitSet;
import java.util.Comparator;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.regex.MatchResult;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * Detects whether a Maven build attaches the Ares agent to the JVM of its tests: whether Surefire passes a {@code -javaagent} option that names the Ares agent
 * to every test JVM it starts, see {@link AresAgentDetection}. The searches of the POM take linear time, since loading the policies runs them on the server.
 */
final class MavenAgentDetection {

    /** The attributes of an element, e.g. {@code combine.self="override"}, which do not change what it is. */
    private static final String MAVEN_ATTRIBUTES = "(?:\\s[^<>/]*+)?";

    /** The Ares agent as a Maven artifact: the {@code agent} classifier of the {@code ares} artifact. */
    private static final Pattern MAVEN_ARES_AGENT = Pattern
            .compile("<artifactId>\\s*ares\\s*</artifactId>\\s*(<version>[^<]*</version>\\s*)?(<type>[^<]*</type>\\s*)?<classifier>\\s*agent\\s*</classifier>");

    /** The {@code forkCount} of a Surefire configuration or its property; group 1 is its value, e.g. {@code 0}, {@code 1C} or {@code ${test.forks}}. */
    private static final Pattern MAVEN_FORK_COUNT = Pattern.compile("<forkCount" + MAVEN_ATTRIBUTES + ">([^<]*+)</forkCount\\s*+>");

    /** A single profile of a POM, from its start tag to its end tag; see {@link #elements} for searching it. */
    private static final Pattern MAVEN_PROFILE = Pattern.compile("<profile\\s*+>.*?</profile\\s*+>", Pattern.DOTALL);

    private static final Pattern MAVEN_PROFILE_END = Pattern.compile("</profile\\s*+>");

    /** The activation of a profile, e.g. through {@code activeByDefault} or a property, which can make the profile apply without being named in the build. */
    private static final Pattern MAVEN_ACTIVATION = Pattern.compile("<activation\\s*+>");

    /** A plugin of a POM, from its start tag to its end tag; see {@link #elements} for searching it. */
    private static final Pattern MAVEN_PLUGIN = Pattern.compile("<plugin\\s*+>.*?</plugin\\s*+>", Pattern.DOTALL);

    private static final Pattern MAVEN_PLUGIN_END = Pattern.compile("</plugin\\s*+>");

    /**
     * The build section of a POM or of a profile, from its start tag to its end tag; see {@link #elements} for searching it. Only the plugins in it take part
     * in the build, not e.g. those of {@code reporting}, which {@code mvn test} ignores.
     */
    private static final Pattern MAVEN_BUILD = Pattern.compile("<build\\s*+>.*?</build\\s*+>", Pattern.DOTALL);

    private static final Pattern MAVEN_BUILD_END = Pattern.compile("</build\\s*+>");

    /** The plugin management of a build section, whose configurations apply to the plugins the build uses; see {@link #elements} for searching it. */
    private static final Pattern MAVEN_PLUGIN_MANAGEMENT = Pattern.compile("<pluginManagement\\s*+>.*?</pluginManagement\\s*+>", Pattern.DOTALL);

    private static final Pattern MAVEN_PLUGIN_MANAGEMENT_END = Pattern.compile("</pluginManagement\\s*+>");

    /** The artifact of Surefire, which a plugin declares as its own {@code artifactId}, not e.g. as a dependency of another plugin. */
    private static final String MAVEN_SUREFIRE_ARTIFACT = "maven-surefire-plugin";

    private static final String ARTIFACT_ID = "artifactId";

    /** The group of Surefire, which Maven takes for a plugin that names no group. */
    private static final String MAVEN_PLUGINS_GROUP = "org.apache.maven.plugins";

    /**
     * The {@code combine.self} attribute of an element, which tells whether its content replaces the one it inherits, e.g. {@code combine.self="override"};
     * group 2 is its value as written, which Maven decodes, e.g. {@code overr&#105;de}.
     */
    private static final Pattern MAVEN_COMBINE_SELF = Pattern.compile("combine\\.self\\s*+=\\s*+(['\"])([^'\"<>]*+)\\1");

    /** The JVM setting of Surefire, e.g. {@code <jvm>/opt/wrapper.sh</jvm>}: another program in place of the JVM may start the tests without the agent. */
    private static final Pattern MAVEN_JVM = Pattern.compile("<jvm[\\s/>]");

    /** A start tag, an end tag or an empty element of a POM; group 1 is the slash of an end tag, group 2 the name. */
    private static final Pattern MAVEN_TAG = Pattern.compile("<(/?)([A-Za-z_][\\w.\\-]*+)[^<>]*+>");

    /** The settings of Surefire that make an execution skip the tests when they are {@code true}. */
    private static final Set<String> SKIP_SETTINGS = Set.of("skip", "skipTests", "skipExec");

    private static final String ARG_LINE = "argLine";

    private static final String FORK_COUNT = "forkCount";

    private static final String CONFIGURATION = "configuration";

    /** The setting of Surefire for the program that runs the tests, and the user property of it. */
    private static final String JVM = "jvm";

    /** The execution that Maven binds Surefire to by default; a POM that declares it changes its configuration instead of adding another one. */
    private static final String DEFAULT_TEST_EXECUTION = "default-test";

    /** The id Maven gives an execution that declares none. */
    private static final String DEFAULT_EXECUTION_ID = "default";

    /** The goal of Surefire that runs the tests. */
    private static final String SUREFIRE_TEST_GOAL = "test";

    /** The phases that {@code mvn clean test} runs, which Artemis uses to build a Java exercise with Maven; the goal {@code test} runs in {@code test} by default. */
    private static final Set<String> PHASES_UP_TO_TEST = Set.of("pre-clean", "clean", "post-clean", "validate", "initialize", "generate-sources", "process-sources",
            "generate-resources", "process-resources", "compile", "process-classes", "generate-test-sources", "process-test-sources", "generate-test-resources",
            "process-test-resources", "test-compile", "process-test-classes", "test");

    /** The element of the POM itself, whose properties are properties of the build. */
    private static final String PROJECT = "project";

    /** The element of a profile, whose properties are properties of the build while it applies. */
    private static final String PROFILE = "profile";

    /** The properties of a POM; group 1 is their content; see {@link #elements} for searching them. */
    private static final Pattern MAVEN_PROPERTIES = Pattern.compile("<properties\\s*+>(.*?)</properties\\s*+>", Pattern.DOTALL);

    private static final Pattern MAVEN_PROPERTIES_END = Pattern.compile("</properties\\s*+>");

    /** A property with a plain value, e.g. {@code <aresAgentArgument>-javaagent:ares-agent.jar</aresAgentArgument>}; group 1 is its name, group 2 its value. */
    private static final Pattern MAVEN_PROPERTY = Pattern.compile("<([A-Za-z_][\\w.\\-]*+)" + MAVEN_ATTRIBUTES + ">([^<]*+)</\\1\\s*+>");

    /** An empty element, e.g. the property {@code <aresAgentArgument/>}, which Maven reads as an empty value; group 1 is its name. */
    private static final Pattern MAVEN_EMPTY_ELEMENT = Pattern.compile("<([A-Za-z_][\\w.\\-]*+)" + MAVEN_ATTRIBUTES + "/>");

    /** A reference to a property, e.g. {@code ${aresAgentArgument}} or the late one of Surefire, {@code @{argLine}}; group 1 is the name. */
    private static final Pattern MAVEN_PROPERTY_REFERENCE = Pattern.compile("[$@]\\{([A-Za-z_][\\w.\\-]*+)}");

    /** The arguments Surefire passes to the test JVM, in its configuration or as its property; group 1 is their text. */
    private static final Pattern MAVEN_ARG_LINE = Pattern.compile("<argLine" + MAVEN_ATTRIBUTES + ">([^<]*+)</argLine\\s*+>");

    /** How often a property reference is replaced by its value at most, so that properties that refer to each other end. */
    private static final int MAVEN_PROPERTY_DEPTH = 8;

    /**
     * The longest text that replacing property references may produce. Properties that repeat each other, e.g. {@code p} as a hundred times {@code ${p}},
     * grow with every replacement, so a longer text counts as one Artemis cannot tell, before it is built.
     */
    private static final int MAVEN_EXPANDED_LENGTH = 64 * 1024;

    private MavenAgentDetection() {
        throw new UnsupportedOperationException("Utility class");
    }

    /**
     * @param code the POM without comments
     * @return whether it declares the Ares agent as a dependency and Surefire passes it to every test JVM, see {@link #surefireAttachesAres(String)}
     */
    static boolean attachesAresAgent(String code) {
        return MAVEN_ARES_AGENT.matcher(code).find() && surefireAttachesAres(code);
    }

    /**
     * Whether Surefire passes the Ares agent to every test JVM it starts. Each execution that runs tests needs a {@code -javaagent} option that names Ares in
     * its {@code argLine}, and must fork the test JVM, since Surefire ignores the {@code argLine} with a {@code forkCount} of 0, also as {@code 0C}. An
     * execution takes each setting from its own configuration, or else from the one of the plugin, unless its configuration replaces the one of the plugin
     * with {@code combine.self="override"}, or else from Surefire's property, e.g. {@code argLine} or {@code forkCount}. The properties a value refers to
     * are replaced by their values, e.g. {@code @{argLine}} or {@code ${test.forks}}; a {@code forkCount} whose value Artemis cannot tell counts as 0. Only
     * a setting directly in the configuration counts, not e.g. a system property of the same name in {@code systemPropertyVariables}, and the configuration
     * of another plugin, e.g. Failsafe, of Surefire outside the build section, e.g. in {@code reporting}, or elsewhere in the POM does not count. An execution skips the tests only
     * if it is bound to no phase or its own
     * configuration sets {@code skip}, {@code skipTests} or {@code skipExec}; if every execution skips them, the build runs no tests with the agent. A
     * {@code jvm} setting, which starts another program in place of the JVM, makes the agent one Artemis cannot tell. A profile that can apply on its own
     * and sets an {@code argLine}, a {@code forkCount} of 0, a property one of these refers to, a configuration of Surefire with {@code combine.self}, an
     * execution or a skip setting of Surefire may replace them, so then the agent does not count; a profile without an activation only applies if the build names it, which the
     * build of the Artemis
     * templates, {@code mvn clean test}, does not do.
     *
     * @param code the POM without comments
     */
    private static boolean surefireAttachesAres(String code) {
        boolean[] profiles = BuildFileSyntax.mavenProfiles(code, new boolean[code.length()]);
        boolean[] activated = activatedProfiles(code);
        MavenProperties properties = mavenProperties(code, profiles, activated);
        List<Declaration> plugins = surefirePlugins(code, profiles, activated, false);
        // Maven reports Surefire declared twice in the plugins or in the plugin management of the build as a duplicate, and which settings of such
        // declarations apply is not what Artemis reads, so the agent cannot be told. Refusing them first also keeps thousands of them from being merged.
        if (plugins.stream().filter(Declaration::managed).count() > 1 || plugins.stream().filter(declaration -> !declaration.managed()).count() > 1) {
            return false;
        }
        // A declaration whose group or artifact a property names may be another plugin, whose agent Surefire then does not receive, or Surefire itself, which
        // may replace the agent.
        if (plugins.stream().anyMatch(MavenAgentDetection::isNamedByProperty)) {
            return false;
        }
        if (profileMayReplaceAgent(code, profiles, activated, plugins, properties) || startsAnotherProgram(properties, plugins)) {
            return false;
        }
        List<SurefireSettings> runs = surefireRuns(code, properties, plugins);
        // A build whose executions all skip the tests runs none Artemis could tell the agent of. Executions that inherit the same settings, e.g. thousands
        // with the argLine of the plugin, are checked once.
        Checked checked = new Checked(new HashMap<>(), new HashMap<>());
        return !runs.isEmpty() && runs.stream().distinct().allMatch(run -> passesAgent(run, properties, checked));
    }

    /**
     * Whether a profile that applies on its own may replace what passes the agent: set an {@code argLine}, run the tests in the Maven JVM, or replace the
     * configuration of Surefire, e.g. with an execution whose configuration overrides the one of the plugin, or set the program that runs the tests.
     *
     * @param plugins the declarations of Surefire outside profiles
     */
    private static boolean profileMayReplaceAgent(String code, boolean[] profiles, boolean[] activated, List<Declaration> plugins, MavenProperties properties) {
        Stream<MatchResult> argLines = Stream.concat(MAVEN_ARG_LINE.matcher(code).results(),
                MAVEN_EMPTY_ELEMENT.matcher(code).results().filter(element -> ARG_LINE.equals(element.group(1))));
        if (argLines.anyMatch(argLine -> profiles[argLine.start()] && inActivatedProfile(activated, argLine))) {
            return true;
        }
        List<String> profilePlugins = surefirePlugins(code, profiles, activated, true).stream().filter(declaration -> !plugins.contains(declaration)).map(Declaration::text)
                .toList();
        // An execution or a skip setting of the profile may also change which executions run, e.g. enable one that the build skips and that runs the tests in
        // the Maven JVM, since Maven merges the executions of the same id.
        return profilePlugins.stream().flatMap(declaration -> settings(declaration, MAVEN_FORK_COUNT)).anyMatch(forkCount -> inProcess(forkCount, properties))
                || profilePlugins.stream().anyMatch(declaration -> replacesInherited(declaration) || MAVEN_JVM.matcher(declaration).find()
                        || !executions(List.of(declaration)).isEmpty() || !skipSettings(declaration).isEmpty());
    }

    /** Whether another program in place of the JVM, e.g. a script, may start the tests without the arguments of Surefire. */
    private static boolean startsAnotherProgram(MavenProperties properties, List<Declaration> plugins) {
        return properties.values().containsKey(JVM) || properties.replaceable().contains(JVM) || plugins.stream().map(Declaration::text).anyMatch(MavenAgentDetection::setsJvm);
    }

    /**
     * The settings of each Surefire execution that runs tests: each declared one that does not skip them, and the default one unless the POM declares it.
     *
     * @param plugins the declarations of Surefire outside profiles
     */
    private static List<SurefireSettings> surefireRuns(String code, MavenProperties properties, List<Declaration> plugins) {
        boolean forkCountProperty = properties.values().containsKey(FORK_COUNT) || properties.replaceable().contains(FORK_COUNT);
        SurefireSettings property = new SurefireSettings(
                argLines(code).filter(argLine -> properties.declared().get(argLine.start())).map(MavenAgentDetection::argLineValue).toList(),
                forkCountProperty ? List.of("${forkCount}") : List.of());
        // A declaration that the build uses replaces the configuration of the managed ones if it overrides it, e.g. with combine.self="override".
        boolean managedReplaced = plugins.stream().anyMatch(
                declaration -> !declaration.managed() && named(children(declaration.text()), CONFIGURATION).anyMatch(configuration -> replacesInherited(configuration.startTag())));
        SurefireSettings plugin = property.under(declaredSettings(plugins, managedReplaced));
        Set<String> pluginSkips = pluginSkips(plugins, managedReplaced);
        Optional<List<List<Element>>> executions = mergedExecutions(plugins);
        if (executions.isEmpty()) {
            // Maven refuses a POM that declares an execution twice in one section, and an id that refers to a property leaves open which execution it is,
            // so either way Artemis cannot tell the agent of the tests that run.
            return List.of();
        }
        List<SurefireSettings> runs = new ArrayList<>();
        boolean declaresDefaultExecution = false;
        for (List<Element> parts : executions.get()) {
            declaresDefaultExecution |= named(parts, "id").anyMatch(id -> DEFAULT_TEST_EXECUTION.equals(decodeXml(id.content()).strip()));
            // An execution that overrides the configuration, e.g. with combine.self="override", inherits none of the plugin, its skip settings included.
            boolean overrides = named(parts, CONFIGURATION).anyMatch(configuration -> overridesInherited(configuration.startTag()));
            if (runsTestGoal(parts) && !skipsTests(parts, overrides ? Set.of() : pluginSkips)) {
                runs.add((overrides ? property : plugin).under(configuredSettings(parts)));
            }
        }
        if (!declaresDefaultExecution && pluginSkips.isEmpty()) {
            runs.add(plugin);
        }
        return runs;
    }

    /**
     * Maven merges the managed declaration into the one the build uses setting by setting, so a setting of the applied declaration replaces the managed one
     * of the same name instead of adding to it, e.g. an argLine that attaches the agent a managed argLine that does not.
     *
     * @param managedReplaced whether a declaration the build uses overrides the configuration of the managed ones
     * @return the settings of the plugin that the declarations configure
     */
    private static SurefireSettings declaredSettings(List<Declaration> plugins, boolean managedReplaced) {
        SurefireSettings declared = new SurefireSettings(List.of(), List.of());
        for (Declaration declaration : plugins) {
            if (declaration.managed() && !managedReplaced) {
                declared = declared.under(configuredSettings(children(declaration.text())));
            }
        }
        for (Declaration declaration : plugins) {
            if (!declaration.managed()) {
                declared = declared.under(configuredSettings(children(declaration.text())));
            }
        }
        return declared;
    }

    /**
     * A skip setting of the plugin applies to each execution that does not set it itself, the default one included. A setting of the declaration the build
     * uses replaces the managed one of the same name, e.g. skipTests false a managed skipTests true.
     *
     * @param managedReplaced whether a declaration the build uses overrides the configuration of the managed ones
     * @return the names of the skip settings of the plugin that skip the tests
     */
    private static Set<String> pluginSkips(List<Declaration> plugins, boolean managedReplaced) {
        Map<String, Boolean> skipValues = new HashMap<>();
        plugins.stream().filter(declaration -> declaration.managed() && !managedReplaced).map(Declaration::text).map(MavenAgentDetection::skipSettings).forEach(skipValues::putAll);
        plugins.stream().filter(declaration -> !declaration.managed()).map(Declaration::text).map(MavenAgentDetection::skipSettings).forEach(skipValues::putAll);
        return skipValues.entrySet().stream().filter(entry -> Boolean.TRUE.equals(entry.getValue())).map(Map.Entry::getKey).collect(Collectors.toSet());
    }

    /**
     * Whether the {@code mvn clean test} of the build runs the tests in an execution: the default one, which Maven binds to the test phase itself, or one that
     * binds the goal {@code test} of Surefire to a phase up to {@code test}; an execution without that goal, e.g. without any goals, runs nothing, and one
     * bound to a later phase, e.g. {@code integration-test}, does not run in that build. A goal or phase that a property names may run.
     */
    private static boolean runsTestGoal(List<Element> execution) {
        boolean upToTest = named(execution, "phase").map(phase -> decodeXml(phase.content()).strip()).allMatch(phase -> phase.contains("${") || PHASES_UP_TO_TEST.contains(phase));
        // The default execution runs the goal test without naming it, unless it is bound to a later phase, e.g. integration-test.
        if (named(execution, "id").anyMatch(id -> DEFAULT_TEST_EXECUTION.equals(decodeXml(id.content()).strip()))) {
            return upToTest;
        }
        boolean testGoal = named(execution, "goals").flatMap(goals -> named(children(goals.text()), "goal")).map(goal -> decodeXml(goal.content()).strip())
                .anyMatch(goal -> SUREFIRE_TEST_GOAL.equals(goal) || goal.contains("${"));
        return testGoal && upToTest;
    }

    /**
     * The executions of the Surefire declarations as Maven runs them: executions with the same id, e.g. a managed {@code default-test} and one the build
     * declares, are one execution. Its own settings take the place of the managed ones, e.g. a {@code skipTests} false of the managed {@code skipTests} true,
     * while a setting that only the managed execution has, e.g. a {@code forkCount} of 0, stays. A configuration that overrides, e.g. with
     * {@code combine.self="override"}, keeps none of the managed one. Goals of both run.
     *
     * @param plugins the declarations of Surefire outside profiles
     * @return the executions; empty if a section declares an execution id twice, which Maven refuses, and which is checked before anything is merged, so
     *         that thousands of such executions cost no more than reading them, or if an id refers to a property, which leaves open which execution it is
     */
    private static Optional<List<List<Element>>> mergedExecutions(List<Declaration> plugins) {
        Map<String, List<Element>> managed = new LinkedHashMap<>();
        Map<String, List<Element>> applied = new LinkedHashMap<>();
        for (Declaration declaration : plugins) {
            if (!addExecutions(declaration, declaration.managed() ? managed : applied)) {
                return Optional.empty();
            }
        }
        List<List<Element>> merged = new ArrayList<>();
        managed.forEach((id, execution) -> merged.add(applied.containsKey(id) ? mergeExecution(execution, applied.get(id)) : execution));
        applied.forEach((id, execution) -> {
            if (!managed.containsKey(id)) {
                merged.add(execution);
            }
        });
        return Optional.of(merged);
    }

    /**
     * Adds the executions of a declaration by their ids.
     *
     * @param section the executions of the section of the declaration read so far, by id
     * @return whether each id is known and new in the section: Maven expands a property in an id, e.g. {@code ${run.id}}, which may name
     *         {@code default-test} or another execution, so it is not known which one runs, and it refuses an id declared twice
     */
    private static boolean addExecutions(Declaration declaration, Map<String, List<Element>> section) {
        for (List<Element> execution : executions(List.of(declaration.text()))) {
            String id = named(execution, "id").map(element -> decodeXml(element.content()).strip()).findFirst().orElse(DEFAULT_EXECUTION_ID);
            if (id.contains("${") || section.putIfAbsent(id, execution) != null) {
                return false;
            }
        }
        return true;
    }

    /** @return the execution that the inherited one and the own one make up, see {@link #mergedExecutions} */
    private static List<Element> mergeExecution(List<Element> inherited, List<Element> own) {
        List<Element> merged = new ArrayList<>(own.stream().filter(element -> !CONFIGURATION.equals(element.name())).toList());
        // A phase or id of the own execution replaces the inherited one; goals of both run. The names are collected once, so a long execution costs no
        // more than reading it.
        Set<String> ownNames = own.stream().map(Element::name).collect(Collectors.toSet());
        inherited.stream().filter(element -> "goals".equals(element.name()) || !ownNames.contains(element.name())).filter(element -> !CONFIGURATION.equals(element.name()))
                .forEach(merged::add);
        Optional<Element> ownConfiguration = named(own, CONFIGURATION).findFirst();
        Optional<Element> inheritedConfiguration = named(inherited, CONFIGURATION).findFirst();
        if (ownConfiguration.isPresent() && (inheritedConfiguration.isEmpty() || overridesInherited(ownConfiguration.get().startTag()))) {
            merged.add(ownConfiguration.get());
        }
        else if (ownConfiguration.isEmpty()) {
            inheritedConfiguration.ifPresent(merged::add);
        }
        else {
            // Each setting of the own configuration replaces the inherited one of the same name; an empty skip setting, e.g. <skipTests/>, sets nothing.
            Map<String, Element> settings = new LinkedHashMap<>();
            children(inheritedConfiguration.get().text()).forEach(setting -> settings.put(setting.name(), setting));
            children(ownConfiguration.get().text()).stream().filter(setting -> !(SKIP_SETTINGS.contains(setting.name()) && decodeXml(setting.content()).isBlank()))
                    .forEach(setting -> settings.put(setting.name(), setting));
            String content = settings.values().stream().map(Element::text).collect(Collectors.joining());
            // An inherited configuration that overrides keeps doing so, e.g. with combine.self="override", so the merged one inherits nothing of the plugin
            // either; the own start tag, which does not override, keeps its other attributes otherwise.
            Element inheritedStart = inheritedConfiguration.get();
            String tag = overridesInherited(inheritedStart.startTag()) ? inheritedStart.startTag() : ownConfiguration.get().startTag();
            // An empty configuration, e.g. <configuration combine.self="override"/>, gets the start tag of one with content.
            String startTag = tag.endsWith("/>") ? tag.substring(0, tag.length() - 2).stripTrailing() + ">" : tag;
            merged.add(new Element(CONFIGURATION, startTag, content, startTag + content + "</" + CONFIGURATION + ">"));
        }
        return merged;
    }

    /** Whether an element in the text has a {@code combine.self} other than {@code merge}, the default, so its content replaces the one it inherits. */
    private static boolean replacesInherited(String text) {
        return MAVEN_COMBINE_SELF.matcher(text).results().anyMatch(combination -> !"merge".equals(decodeXml(combination.group(2)).strip()));
    }

    /** Whether the start tag has {@code combine.self="override"}, after Maven decoded its value once, e.g. also {@code overr&#105;de}. */
    private static boolean overridesInherited(String startTag) {
        return MAVEN_COMBINE_SELF.matcher(startTag).results().anyMatch(combination -> "override".equals(decodeXml(combination.group(2)).strip()));
    }

    /** The elements of each execution of the Surefire declarations. */
    private static List<List<Element>> executions(List<String> plugins) {
        return plugins.stream().flatMap(declaration -> named(children(declaration), "executions")).flatMap(section -> named(children(section.text()), "execution"))
                .map(execution -> children(execution.text())).toList();
    }

    /**
     * Whether a Surefire run forks the test JVM and passes it the Ares agent in each of its {@code argLine} values.
     *
     * @param checked the values checked for other runs of the POM, so a value that runs share is checked once
     */
    private static boolean passesAgent(SurefireSettings run, MavenProperties properties, Checked checked) {
        return run.forkCounts().stream().distinct().noneMatch(forkCount -> checked.inProcess().computeIfAbsent(forkCount, value -> inProcess(value, properties)))
                && !run.argLines().isEmpty()
                && run.argLines().stream().distinct().allMatch(argLine -> checked.passesAgent().computeIfAbsent(argLine, value -> passesAresAgent(value, properties)));
    }

    /**
     * What was checked for the runs of a POM so far, so that a value many runs share, e.g. a {@code forkCount} that refers to a long property, is expanded once.
     *
     * @param inProcess   whether each {@code forkCount} may be 0, see {@link #inProcess}
     * @param passesAgent whether each {@code argLine} passes the Ares agent, see {@link #passesAresAgent}
     */
    private record Checked(Map<String, Boolean> inProcess, Map<String, Boolean> passesAgent) {
    }

    /**
     * A declaration of Surefire in a build section.
     *
     * @param text    the declaration from its start tag to its end tag
     * @param managed whether it is in the plugin management, whose configuration a declaration the build uses may override
     */
    private record Declaration(String text, boolean managed) {
    }

    /**
     * The settings a Surefire execution runs with.
     *
     * @param argLines   the {@code argLine} values; more than one if a property and a configuration both apply, which all have to attach the agent then
     * @param forkCounts the {@code forkCount} values, none for the default of 1
     */
    private record SurefireSettings(List<String> argLines, List<String> forkCounts) {

        /** @return these settings, with each one the given settings set taking its place */
        SurefireSettings under(SurefireSettings own) {
            return new SurefireSettings(own.argLines().isEmpty() ? argLines : own.argLines(), own.forkCounts().isEmpty() ? forkCounts : own.forkCounts());
        }

    }

    /**
     * An element of a POM directly within another one.
     *
     * @param name     the name of the element, e.g. {@code configuration}
     * @param startTag its start tag, e.g. {@code <configuration combine.self="override">}, or the whole element if it is empty, e.g. {@code <argLine/>}
     * @param content  the text between its start and end tag, empty for an empty element
     * @param text     the whole element
     */
    private record Element(String name, String startTag, String content, String text) {
    }

    /**
     * The elements directly within the element the text starts with, e.g. the {@code configuration} of a {@code plugin}, but not the elements within them,
     * e.g. not a {@code skipTests} system property within {@code systemPropertyVariables}. Only these are settings of Surefire.
     */
    private static List<Element> children(String element) {
        List<Element> children = new ArrayList<>();
        Matcher tag = MAVEN_TAG.matcher(element);
        // The depth of the elements before the current tag: 1 within the element, 2 within one of its children.
        int depth = 0;
        MatchResult childStart = null;
        boolean ended = false;
        while (!ended && tag.find()) {
            int change = depthChange(tag);
            if (depth == 1 && change == 0) {
                children.add(new Element(tag.group(2), tag.group(), "", tag.group()));
            }
            else if (depth == 1 && change > 0) {
                childStart = tag.toMatchResult();
            }
            else if (depth == 2 && change < 0 && childStart != null) {
                children.add(
                        new Element(childStart.group(2), childStart.group(), element.substring(childStart.end(), tag.start()), element.substring(childStart.start(), tag.end())));
                childStart = null;
            }
            depth += change;
            ended = change < 0 && depth <= 0;
        }
        return children;
    }

    /** How a tag changes the depth of the elements: 1 for a start tag, -1 for an end tag and 0 for an empty element. */
    private static int depthChange(MatchResult tag) {
        if (!tag.group(1).isEmpty()) {
            return -1;
        }
        return tag.group().endsWith("/>") ? 0 : 1;
    }

    private static Stream<Element> named(List<Element> elements, String name) {
        return elements.stream().filter(element -> element.name().equals(name));
    }

    /** The {@code argLine} and {@code forkCount} of the configuration among the elements of a plugin or an execution. */
    private static SurefireSettings configuredSettings(List<Element> parts) {
        List<Element> settings = named(parts, CONFIGURATION).flatMap(configuration -> children(configuration.text()).stream()).toList();
        return new SurefireSettings(named(settings, ARG_LINE).map(Element::content).map(MavenAgentDetection::decodeXml).toList(),
                named(settings, FORK_COUNT).map(Element::content).map(MavenAgentDetection::decodeXml).toList());
    }

    /** Whether the configuration of a Surefire declaration, or of one of its executions, sets the JVM that runs the tests. */
    private static boolean setsJvm(String declaration) {
        return Stream.concat(Stream.of(children(declaration)), executions(List.of(declaration)).stream()).flatMap(elements -> named(elements, CONFIGURATION))
                .anyMatch(configuration -> named(children(configuration.text()), JVM).findAny().isPresent());
    }

    /**
     * Whether an execution runs no tests: it is bound to no phase, or its configuration skips them, or it inherits a skip setting of the plugin that it does
     * not set to {@code false} itself.
     *
     * @param pluginSkips the skip settings the configuration of the plugin sets to {@code true}
     */
    private static boolean skipsTests(List<Element> parts, Set<String> pluginSkips) {
        if (named(parts, "phase").anyMatch(phase -> "none".equals(decodeXml(phase.content()).strip()))) {
            return true;
        }
        Map<String, String> own = new HashMap<>();
        // An empty setting, e.g. <skipTests/>, sets nothing, so the execution inherits the setting of the plugin.
        named(parts, CONFIGURATION).flatMap(configuration -> children(configuration.text()).stream()).filter(setting -> SKIP_SETTINGS.contains(setting.name()))
                .filter(setting -> !decodeXml(setting.content()).isBlank()).forEach(setting -> own.put(setting.name(), decodeXml(setting.content()).strip()));
        return SKIP_SETTINGS.stream().anyMatch(name -> "true".equals(own.getOrDefault(name, pluginSkips.contains(name) ? "true" : "false")));
    }

    /** @return whether each skip setting that the configuration of a Surefire declaration sets is {@code true}, by its name; its executions inherit them */
    private static Map<String, Boolean> skipSettings(String declaration) {
        Map<String, Boolean> skips = new HashMap<>();
        // An empty setting, e.g. <skipTests/>, sets nothing, so the value of the managed declaration stays.
        named(children(declaration), CONFIGURATION).flatMap(configuration -> children(configuration.text()).stream()).filter(setting -> SKIP_SETTINGS.contains(setting.name()))
                .filter(setting -> !decodeXml(setting.content()).isBlank()).forEach(setting -> skips.put(setting.name(), "true".equals(decodeXml(setting.content()).strip())));
        return skips;
    }

    /**
     * The {@code argLine} elements of a configuration, also empty ones written as a self-closing element, e.g. {@code <argLine combine.self="override"/>},
     * which clear an inherited value instead of keeping it; group 1 is the value of an element with content.
     */
    private static Stream<MatchResult> argLines(String configuration) {
        return Stream
                .concat(MAVEN_ARG_LINE.matcher(configuration).results(), MAVEN_EMPTY_ELEMENT.matcher(configuration).results().filter(element -> ARG_LINE.equals(element.group(1))))
                .sorted(Comparator.comparingInt(MatchResult::start));
    }

    /** @return the value of an {@code argLine} element, empty for a self-closing one */
    private static String argLineValue(MatchResult argLine) {
        return argLine.group().endsWith("/>") ? "" : decodeXml(argLine.group(1));
    }

    private static Stream<String> settings(String configuration, Pattern setting) {
        return setting.matcher(configuration).results().map(match -> decodeXml(match.group(1)));
    }

    /**
     * Whether Surefire forks the test JVM for the forkCount, so that it gets the {@code argLine}: like Surefire, a value ending in {@code C} is a multiple of
     * the number of cores, read as a floating-point number, e.g. {@code 1.5C} or {@code 1 C}, and any other value an integer, e.g. {@code 2}. A count of zero, a
     * negative one, one that is no number or a multiple below 1, which yields zero forks on a machine with one core, runs the tests in the Maven JVM or cannot
     * be told.
     */
    private static boolean forks(String forkCount) {
        String value = forkCount.strip();
        try {
            if (value.endsWith("C")) {
                double multiple = Double.parseDouble(value.substring(0, value.length() - 1));
                return Double.isFinite(multiple) && multiple >= 1;
            }
            return Integer.parseInt(value) > 0;
        }
        catch (NumberFormatException _) {
            return false;
        }
    }

    /** @return the text as Maven reads it, with its character references and predefined entities decoded once, e.g. {@code 0} for {@code &#48;} */
    private static String decodeXml(String text) {
        return BuildFileSyntax.decodeXmlReferences(text);
    }

    /**
     * The elements a pattern matches from their start tag to their end tag, searched only up to the last end tag. A start tag after it has no end tag, and a
     * lazy search would scan the rest of the text again for each of them; before it, each search stops at the next end tag, so the search takes linear
     * time.
     */
    private static Stream<MatchResult> elements(Pattern element, Pattern endTag, String text) {
        Matcher end = endTag.matcher(text);
        int last = 0;
        while (end.find()) {
            last = end.end();
        }
        return element.matcher(text).region(0, last).results();
    }

    /** For each character of the POM whether it lies in a profile that can apply on its own through an activation, e.g. {@code activeByDefault}. */
    private static boolean[] activatedProfiles(String code) {
        boolean[] activated = new boolean[code.length()];
        elements(MAVEN_PROFILE, MAVEN_PROFILE_END, code).filter(profile -> MAVEN_ACTIVATION.matcher(profile.group()).find())
                .forEach(profile -> Arrays.fill(activated, profile.start(), profile.end(), true));
        return activated;
    }

    /** Whether the match lies in a profile that can apply on its own, see {@link #activatedProfiles}. */
    private static boolean inActivatedProfile(boolean[] activated, MatchResult match) {
        return match.end() > match.start() && activated[match.start()] && activated[match.end() - 1];
    }

    /** Whether a {@code forkCount} may be 0: its value, with the properties it refers to replaced, is 0, or Artemis cannot tell it. */
    private static boolean inProcess(String forkCount, MavenProperties properties) {
        if (referencedProperties(forkCount, properties.values()).stream().anyMatch(properties.replaceable()::contains)) {
            return true;
        }
        // A value Artemis cannot tell may be 0, e.g. one with a reference to an entity Artemis does not know.
        return withPropertyValues(forkCount, properties.values()).map(value -> MAVEN_PROPERTY_REFERENCE.matcher(value).find() || value.indexOf('&') >= 0 || !forks(value))
                .orElse(true);
    }

    private static boolean passesAresAgent(String argLine, MavenProperties properties) {
        boolean replaceable = referencedProperties(argLine, properties.values()).stream().anyMatch(properties.replaceable()::contains);
        return !replaceable && withPropertyValues(argLine, properties.values()).stream().flatMap(MavenAgentDetection::argLineAgents).anyMatch(AresAgentDetection::namesAres);
    }

    /**
     * Whether a plugin with the artifact id of Surefire is Surefire itself: Maven tells plugins apart by group and artifact id, and takes the group of the Maven
     * plugins for one that names none. A group that a property names, e.g. {@code ${surefire.group}}, may be either, so it counts as Surefire for what may
     * remove the agent, but the agent of such a declaration is not credited, see {@link #isNamedByProperty}.
     */
    private static boolean isSurefireGroup(List<Element> plugin) {
        return named(plugin, "groupId").map(group -> decodeXml(group.content()).strip()).allMatch(group -> MAVEN_PLUGINS_GROUP.equals(group) || group.contains("${"));
    }

    /**
     * Whether a plugin has the artifact id of Surefire. One that a property names, e.g. {@code ${surefire.artifact}}, may be Surefire, so it counts as Surefire
     * for what may remove the agent, like a group in {@link #isSurefireGroup}, but no agent is credited next to it, see {@link #isNamedByProperty}.
     */
    private static boolean isSurefireArtifact(List<Element> plugin) {
        return named(plugin, ARTIFACT_ID).map(artifact -> decodeXml(artifact.content()).strip())
                .anyMatch(artifact -> MAVEN_SUREFIRE_ARTIFACT.equals(artifact) || artifact.contains("${"));
    }

    /** Whether a declaration of Surefire names its group or its artifact by a property, which leaves open whether it is Surefire. */
    private static boolean isNamedByProperty(Declaration declaration) {
        List<Element> plugin = children(declaration.text());
        return Stream.concat(named(plugin, "groupId"), named(plugin, ARTIFACT_ID)).anyMatch(name -> decodeXml(name.content()).contains("${"));
    }

    /**
     * @param withActiveProfiles whether to include the declarations in profiles that can apply on their own, see {@link #activatedProfiles}
     * @return the declarations of Surefire in the build section of the POM or a profile
     */
    private static List<Declaration> surefirePlugins(String code, boolean[] profiles, boolean[] activated, boolean withActiveProfiles) {
        BitSet builds = new BitSet(code.length());
        elements(MAVEN_BUILD, MAVEN_BUILD_END, code).forEach(build -> builds.set(build.start(), build.end()));
        BitSet managed = new BitSet(code.length());
        elements(MAVEN_PLUGIN_MANAGEMENT, MAVEN_PLUGIN_MANAGEMENT_END, code).forEach(management -> managed.set(management.start(), management.end()));
        return elements(MAVEN_PLUGIN, MAVEN_PLUGIN_END, code).filter(plugin -> builds.get(plugin.start())).filter(plugin -> isSurefireArtifact(children(plugin.group())))
                .filter(plugin -> isSurefireGroup(children(plugin.group())))
                .filter(plugin -> !profiles[plugin.start()] || (withActiveProfiles && inActivatedProfile(activated, plugin)))
                .map(plugin -> new Declaration(plugin.group(), managed.get(plugin.start()))).toList();
    }

    /**
     * The properties of a POM.
     *
     * @param values      the values of the properties of the POM itself
     * @param replaceable the names of the properties that a profile that can apply on its own sets, which may then replace their values
     * @param declared    the offsets of the characters of the POM that lie in the properties of the POM itself
     */
    private record MavenProperties(Map<String, String> values, Set<String> replaceable, BitSet declared) {
    }

    private static MavenProperties mavenProperties(String code, boolean[] profiles, boolean[] activated) {
        BitSet declared = new BitSet(code.length());
        Map<String, String> values = new HashMap<>();
        Set<String> replaceable = new HashSet<>();
        List<MatchResult> sections = elements(MAVEN_PROPERTIES, MAVEN_PROPERTIES_END, code).toList();
        List<String> parents = enclosingElements(code, sections);
        for (int index = 0; index < sections.size(); index++) {
            MatchResult section = sections.get(index);
            // Only the properties of the project or of a profile are properties of the build; a properties element elsewhere, e.g. a parameter in the
            // configuration of a plugin, sets none.
            String parent = parents.get(index);
            if (!parent.equals(PROJECT) && !parent.equals(PROFILE)) {
                continue;
            }
            if (!profiles[section.start()]) {
                declared.set(section.start(), section.end());
                MAVEN_PROPERTY.matcher(section.group(1)).results().forEach(property -> values.put(property.group(1), decodeXml(property.group(2))));
                MAVEN_EMPTY_ELEMENT.matcher(section.group(1)).results().forEach(property -> values.put(property.group(1), ""));
            }
            else if (inActivatedProfile(activated, section)) {
                Stream.concat(MAVEN_PROPERTY.matcher(section.group(1)).results(), MAVEN_EMPTY_ELEMENT.matcher(section.group(1)).results())
                        .forEach(property -> replaceable.add(property.group(1)));
            }
        }
        return new MavenProperties(values, replaceable, declared);
    }

    /**
     * Reads the tags of the POM once, however many elements there are.
     *
     * @param elements elements of the POM in the order they start in
     * @return for each element, the name of the element it lies directly in, e.g. {@code project} for the properties of the POM; empty outside every element
     */
    private static List<String> enclosingElements(String code, List<MatchResult> elements) {
        List<String> parents = new ArrayList<>(elements.size());
        Deque<String> open = new ArrayDeque<>();
        Matcher tag = MAVEN_TAG.matcher(code);
        boolean found = tag.find();
        for (MatchResult element : elements) {
            while (found && tag.start() < element.start()) {
                int change = depthChange(tag);
                if (change > 0) {
                    open.push(tag.group(2));
                }
                else if (change < 0 && !open.isEmpty()) {
                    open.pop();
                }
                found = tag.find();
            }
            parents.add(open.isEmpty() ? "" : open.peek());
        }
        return parents;
    }

    /** The names of the properties the text refers to, also through the values of the properties it refers to. */
    private static Set<String> referencedProperties(String text, Map<String, String> values) {
        Set<String> names = new HashSet<>();
        List<String> texts = List.of(text);
        for (int round = 0; round < MAVEN_PROPERTY_DEPTH && !texts.isEmpty(); round++) {
            texts = texts.stream().flatMap(part -> MAVEN_PROPERTY_REFERENCE.matcher(part).results()).map(reference -> reference.group(1)).filter(names::add).map(values::get)
                    .filter(Objects::nonNull).toList();
        }
        return names;
    }

    /**
     * @return the text with the references to the properties of the POM replaced by their values, also those in the values; empty if Artemis cannot tell
     *         it: properties that still refer to each other after {@link #MAVEN_PROPERTY_DEPTH} replacements, or a text longer than
     *         {@link #MAVEN_EXPANDED_LENGTH}, which is refused before it is built
     */
    private static Optional<String> withPropertyValues(String text, Map<String, String> values) {
        String replaced = text;
        for (int round = 0; round < MAVEN_PROPERTY_DEPTH; round++) {
            Matcher reference = MAVEN_PROPERTY_REFERENCE.matcher(replaced);
            StringBuilder next = new StringBuilder();
            int copied = 0;
            while (reference.find()) {
                String value = values.get(reference.group(1));
                if (value == null) {
                    continue;
                }
                if ((long) next.length() + reference.start() - copied + value.length() > MAVEN_EXPANDED_LENGTH) {
                    return Optional.empty();
                }
                next.append(replaced, copied, reference.start()).append(value);
                copied = reference.end();
            }
            if (copied == 0) {
                return Optional.of(replaced);
            }
            if ((long) next.length() + replaced.length() - copied > MAVEN_EXPANDED_LENGTH) {
                return Optional.empty();
            }
            replaced = next.append(replaced, copied, replaced.length()).toString();
        }
        String expanded = replaced;
        return MAVEN_PROPERTY_REFERENCE.matcher(expanded).results().anyMatch(reference -> values.containsKey(reference.group(1))) ? Optional.empty() : Optional.of(expanded);
    }

    /**
     * The agents of the {@code -javaagent} options among the arguments of an {@code argLine}, split like Surefire does, see
     * {@link BuildFileSyntax#argLineArguments}: {@code "-javaagent:ares-agent.jar"} is an option, but {@code "-Dexample=some -javaagent:ares-agent.jar"} is a
     * single system property.
     */
    private static Stream<String> argLineAgents(String argLine) {
        return BuildFileSyntax.argLineArguments(argLine).stream().filter(option -> option.startsWith(AresAgentDetection.JAVA_AGENT_OPTION))
                .map(option -> option.substring(AresAgentDetection.JAVA_AGENT_OPTION.length()));
    }
}
