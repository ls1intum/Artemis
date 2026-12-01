package de.tum.cit.aet.artemis.sandbox.util;

import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.regex.MatchResult;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * The test tasks of a Gradle build and which of them a call configures, see {@link AresAgentDetection}: the {@code test} task of the Java plugin and every
 * task the build registers as a {@code Test}, e.g. {@code structuralTests} and {@code behaviorTests}, which Artemis runs instead of {@code test} for an
 * exercise with sequential test runs. Each of them needs the Ares agent.
 *
 * @param names   the test tasks by name
 * @param unnamed whether the build registers a test task whose name Artemis cannot tell, e.g. {@code tasks.register(name, Test)}
 * @param types   the task types that run tests: {@code Test} and each class of the build file that extends one of them
 */
record GradleTestTasks(Set<String> names, boolean unnamed, Set<String> types) {

    /** Which test tasks a call configures. */
    enum Reach {
        /** Every test task, e.g. in {@code tasks.withType(Test).configureEach { ... }}. */
        EVERY_TEST_TASK,
        /** The test task {@link Scope#task()}, e.g. in {@code test { ... }} or {@code tasks.register('structuralTests', Test) { ... }}. */
        ONE_TEST_TASK,
        /** No test task, e.g. in {@code tasks.register('run', JavaExec) { ... }} or on the fork options of a compile task. */
        NO_TEST_TASK,
        /** Test tasks Artemis cannot tell, e.g. in a method or in {@code tasks.matching { ... }}: an addition counts for none of them, a removal for every one. */
        UNKNOWN
    }

    /**
     * The test tasks a call configures.
     *
     * @param task the name of the task if {@link Reach#ONE_TEST_TASK}
     */
    record Scope(Reach reach, String task) {

        private static final Scope EVERY = new Scope(Reach.EVERY_TEST_TASK, null);

        private static final Scope NONE = new Scope(Reach.NO_TEST_TASK, null);

        private static final Scope UNKNOWN = new Scope(Reach.UNKNOWN, null);

        boolean configures(String testTask) {
            return reach == Reach.EVERY_TEST_TASK || (reach == Reach.ONE_TEST_TASK && task.equals(testTask));
        }
    }

    /** The task of the Java plugin that runs the tests. */
    static final String TEST = "test";

    private static final String TEST_TYPE = "Test";

    /** The most test tasks and task types the detection follows; a build file with more is not a variant of the templates. */
    private static final int MAX_TASKS = 16;

    /**
     * The registration of a task with its type: {@code tasks.register('structuralTests', Test)} or {@code tasks.create(...)}, also with named arguments, with
     * the name and type as the groups {@code registered} and {@code registeredType}, or {@code task structuralTests(type: Test)} or
     * {@code task('structuralTests', type: Test)}, with the groups {@code declared} and {@code declaredType}.
     */
    private static final Pattern REGISTRATION = Pattern.compile("(?<![\\w$])tasks\\s*+\\.\\s*+(?:register|create)\\s*+\\(\\s*+(?:name\\s*+:\\s*+)?(?<registered>[^,()]*+),\\s*+"
            + "(?:type\\s*+:\\s*+)?(?<registeredType>[A-Za-z_$][\\w$.]*+)"
            + "|(?<![\\w$.])task\\s*+\\(?\\s*+(?:name\\s*+:\\s*+)?(?<declared>[^,()\\s]++)\\s*+[,(]\\s*+type\\s*+:\\s*+(?<declaredType>[A-Za-z_$][\\w$.]*+)");

    /** A class that extends another one, e.g. {@code class SlowTest extends Test}; groups 1 and 2 are the class and the one it extends. */
    private static final Pattern SUBCLASS = Pattern.compile("(?<![\\w$])class\\s++([A-Za-z_$][\\w$]*+)(?:\\s*+<[^<>{]*+>)?\\s++extends\\s++([A-Za-z_$][\\w$.]*+)");

    /** The name of a task as a literal, e.g. {@code 'structuralTests'}; a name with an interpolation cannot be told. */
    private static final Pattern NAME_LITERAL = Pattern.compile("(['\"])([A-Za-z_$][\\w$]*+)\\1");

    private static final Pattern IDENTIFIER = Pattern.compile("[A-Za-z_$][\\w$]*+");

    /** The tasks of a type, without whitespace, e.g. {@code tasks.withType(Test).configureEach}; group 1 is the type. */
    private static final Pattern WITH_TYPE = Pattern.compile("(?:project\\.)?tasks\\.withType\\(([A-Za-z_$][\\w$.]*+)\\)(?:\\.(?:configureEach|all))?");

    /**
     * A task by its name, without whitespace: {@code tasks.structuralTests}, {@code tasks.named('structuralTests')} or {@code tasks.getByName(...)}, also
     * with its type, followed by {@code configure} or {@code get()}; group 1 or 3 is the name.
     */
    private static final Pattern TASK_REFERENCE = Pattern.compile(
            "(?:project\\.)?tasks\\.(?:([A-Za-z_$][\\w$]*+)|(?:named|getByName)\\((['\"])([A-Za-z_$][\\w$]*+)\\2(?:,[A-Za-z_$][\\w$.]*+)?\\)(?:\\.configure|\\.get\\(\\))?)");

    /** The code before the brace of a method declaration, e.g. {@code def configureAgent()} or {@code void configure(Test task)}; group 1 is the method. */
    private static final Pattern METHOD_DECLARATION = Pattern.compile("(?<![\\w$.])[A-Za-z_$][\\w$<>\\[\\],?]*+\\s++([A-Za-z_$][\\w$]*+)\\s*+\\([^()]*+\\)\\s*+$");

    /** The code before the brace of a block that runs only when something calls it later: a class or a closure that a variable is assigned. */
    private static final Pattern DEFINITION_BLOCK = Pattern.compile("(?<![\\w$])(?:class|interface|enum)\\s[^{]*+$|(?<![=!<>])=\\s*+$");

    /**
     * The code before the brace of an action that a task runs when it executes, e.g. {@code doLast} or {@code test.doFirst}, or that a test task runs during
     * the tests, e.g. {@code afterTest}: what it configures may come too late for the JVM of the tests.
     */
    private static final Pattern TASK_ACTION = Pattern
            .compile("(?<![\\w$])(?:doFirst|doLast|beforeTest|afterTest|beforeSuite|afterSuite|onOutput|beforeTestExecution|afterTestExecution)\\s*+(?:\\([^()]*+\\))?$");

    /** Words that may stand before parentheses and a brace without declaring a method, e.g. {@code else if (...)}. */
    private static final Set<String> CONTROL_WORDS = Set.of("if", "for", "while", "switch", "catch", "synchronized");

    /** The parameter of a closure right after its brace, e.g. {@code task} of {@code { task -> ... }} or {@code { Test task -> ... }}; group 1 is its name. */
    private static final Pattern CLOSURE_PARAMETER = Pattern.compile("\\s*+(?:[A-Za-z_$][\\w$.<>\\[\\],?]*+\\s++)?([A-Za-z_$][\\w$]*+)\\s*+->");

    /** The receivers that stand for the object a block configures. */
    private static final Set<String> IMPLICIT_RECEIVERS = Set.of("", "it", "delegate");

    /**
     * The code before the brace of a block that runs a process right away instead of configuring a task, without whitespace, e.g. {@code exec} or
     * {@code providers.javaexec}: its arguments and program are not those of a test task.
     */
    private static final Pattern PROCESS_SPEC = Pattern.compile("(?:project\\.|providers\\.)?(?:exec|javaexec|javaExec)");

    /** The objects whose JVM arguments are those of a compiler or another tool, not of a test task, e.g. {@code options.forkOptions.jvmArgs}. */
    private static final Set<String> FORK_OPTIONS = Set.of("options", "forkOptions");

    /** A receiver that starts before {@link #MAX_RECEIVER_LENGTH}, which names no task Artemis can tell. */
    private static final String UNREADABLE_RECEIVER = "()";

    /** The longest receiver of a call the detection reads, e.g. {@code tasks.named('structuralTests').get()}. */
    private static final int MAX_RECEIVER_LENGTH = 300;

    private static final Pattern WHITESPACE = Pattern.compile("\\s++");

    /**
     * @param code    the build file without comments
     * @param strings for each character of the build file whether it belongs to a string
     * @return the test tasks of the build, or empty if it registers more than the detection follows
     */
    static Optional<GradleTestTasks> of(String code, boolean[] strings) {
        Set<String> types = new HashSet<>(Set.of(TEST_TYPE));
        List<MatchResult> subclasses = SUBCLASS.matcher(code).results().filter(subclass -> !strings[subclass.start()]).limit(MAX_TASKS + 1L).toList();
        if (subclasses.size() > MAX_TASKS) {
            return Optional.empty();
        }
        // A class may extend another subclass of Test, declared before or after it.
        boolean added = true;
        while (added) {
            added = false;
            for (MatchResult subclass : subclasses) {
                if (types.contains(simpleName(subclass.group(2)))) {
                    added |= types.add(subclass.group(1));
                }
            }
        }
        Set<String> names = new HashSet<>(Set.of(TEST));
        boolean unnamed = false;
        List<MatchResult> registrations = REGISTRATION.matcher(code).results().filter(registration -> !strings[registration.start()]).limit(MAX_TASKS + 1L).toList();
        if (registrations.size() > MAX_TASKS) {
            return Optional.empty();
        }
        for (MatchResult registration : registrations) {
            if (types.contains(simpleName(type(registration)))) {
                Optional<String> name = name(registration);
                name.ifPresent(names::add);
                unnamed |= name.isEmpty();
            }
        }
        return Optional.of(new GradleTestTasks(Set.copyOf(names), unnamed, Set.copyOf(types)));
    }

    private static String type(MatchResult registration) {
        return registration.group("registeredType") != null ? registration.group("registeredType") : registration.group("declaredType");
    }

    /** The name a registration gives its task: a literal, or after {@code task} also a plain word; empty if the build computes it. */
    private static Optional<String> name(MatchResult registration) {
        String declared = registration.group("declared");
        String name = (declared != null ? declared : registration.group("registered")).strip();
        Matcher literal = NAME_LITERAL.matcher(name);
        if (literal.matches()) {
            return Optional.of(literal.group(2));
        }
        return declared != null && IDENTIFIER.matcher(name).matches() ? Optional.of(name) : Optional.empty();
    }

    /** The name of a type without its package and {@code .class}, e.g. {@code Test} of {@code org.gradle.api.tasks.testing.Test.class}. */
    static String simpleName(String type) {
        String name = type.endsWith(".class") ? type.substring(0, type.length() - ".class".length()) : type;
        return name.substring(name.lastIndexOf('.') + 1);
    }

    /**
     * Which test tasks the call at the offset configures: those of the innermost block around it that names tasks, e.g. {@code test { ... }}, or those its
     * receiver names, e.g. {@code structuralTests.jvmArgs ...}. A call in a block that runs only when something calls it later, such as a method, a class,
     * a closure that a variable is assigned or an action of a task, e.g. {@code doLast { ... }}, configures test tasks Artemis cannot tell, and so does a
     * call that neither names.
     *
     * @param strings for each character of the build file whether it belongs to a string
     * @param braces  the blocks of the build file
     */
    Scope scopeOf(String code, boolean[] strings, AresAgentDetection.Braces braces, int offset) {
        List<Integer> around = braces.around(offset);
        List<String> openers = around.stream().map(brace -> AresAgentDetection.blockOpener(code, strings, brace)).toList();
        for (String opener : openers) {
            Matcher method = METHOD_DECLARATION.matcher(opener);
            if (DEFINITION_BLOCK.matcher(opener).find() || (method.find() && !CONTROL_WORDS.contains(method.group(1))) || TASK_ACTION.matcher(opener).find()) {
                return Scope.UNKNOWN;
            }
        }
        String receiver = receiverBefore(code, strings, offset);
        boolean implicit = IMPLICIT_RECEIVERS.contains(receiver);
        for (int level = 0; level < around.size(); level++) {
            int brace = around.get(level);
            String opener = openers.get(level);
            // A receiver that is the parameter of a closure stands for the object the block of the closure configures, e.g. task of "{ task -> ... }".
            if (!implicit && IDENTIFIER.matcher(receiver).matches()) {
                Matcher parameter = CLOSURE_PARAMETER.matcher(code).region(brace + 1, Math.min(code.length(), brace + 1 + MAX_RECEIVER_LENGTH));
                implicit = parameter.lookingAt() && parameter.group(1).equals(receiver);
            }
            if (implicit) {
                Optional<Scope> scope = blockScope(opener);
                if (scope.isPresent()) {
                    return scope.get();
                }
            }
        }
        return implicit ? Scope.UNKNOWN : receiverScope(receiver);
    }

    /** The test tasks a block configures, or empty if it does not name tasks, e.g. {@code dependencies { ... }} or {@code if (...) { ... }}. */
    private Optional<Scope> blockScope(String opener) {
        Matcher registration = REGISTRATION.matcher(opener);
        while (registration.find()) {
            String rest = WHITESPACE.matcher(opener.substring(registration.end())).replaceAll("");
            if (rest.startsWith(")") || rest.startsWith(",")) {
                if (!types.contains(simpleName(type(registration)))) {
                    return Optional.of(Scope.NONE);
                }
                return Optional.of(name(registration).map(name -> new Scope(Reach.ONE_TEST_TASK, name)).orElse(Scope.UNKNOWN));
            }
        }
        String compact = WHITESPACE.matcher(opener).replaceAll("");
        if (PROCESS_SPEC.matcher(compact).matches()) {
            return Optional.of(Scope.NONE);
        }
        Matcher withType = WITH_TYPE.matcher(compact);
        if (withType.matches()) {
            String type = simpleName(withType.group(1));
            return Optional.of(TEST_TYPE.equals(type) ? Scope.EVERY : types.contains(type) ? Scope.UNKNOWN : Scope.NONE);
        }
        if (TASK_REFERENCE.matcher(compact).matches()) {
            return Optional.of(receiverScope(compact));
        }
        // Another block of the tasks, e.g. tasks.matching { ... }.configureEach, configures tasks Artemis cannot tell.
        if (compact.startsWith("tasks.") || compact.startsWith("project.tasks.")) {
            return Optional.of(Scope.UNKNOWN);
        }
        return names.contains(compact) ? Optional.of(new Scope(Reach.ONE_TEST_TASK, compact)) : Optional.empty();
    }

    /** The test tasks the receiver of a call names, e.g. {@code test}, {@code tasks.named('structuralTests').get()} or {@code options.forkOptions}. */
    private Scope receiverScope(String receiver) {
        Matcher reference = TASK_REFERENCE.matcher(receiver);
        boolean task = reference.matches();
        String name = task ? (reference.group(1) != null ? reference.group(1) : reference.group(3)) : receiver;
        if (names.contains(name)) {
            return new Scope(Reach.ONE_TEST_TASK, name);
        }
        // Another task by its name, e.g. tasks.named('jar'), runs no tests, unless the build has a test task whose name Artemis cannot tell; but a word after
        // tasks may also be a method of the tasks, e.g. tasks.configureEach.
        if (task) {
            return unnamed || reference.group(1) != null ? Scope.UNKNOWN : Scope.NONE;
        }
        return FORK_OPTIONS.contains(receiver.substring(receiver.lastIndexOf('.') + 1)) ? Scope.NONE : Scope.UNKNOWN;
    }

    /**
     * The receiver of the call at the offset without whitespace, e.g. {@code tasks.named('structuralTests').get()} of
     * {@code tasks.named('structuralTests').get().jvmArgs}: the words and parentheses before the dot in front of it; empty if there is none.
     */
    private static String receiverBefore(String code, boolean[] strings, int offset) {
        int dot = skipWhitespaceBackwards(code, offset);
        if (dot <= 0 || code.charAt(dot - 1) != '.') {
            return "";
        }
        int limit = Math.max(0, offset - MAX_RECEIVER_LENGTH);
        int start = dot - 1;
        // A safe navigation or spread operator, e.g. "?." or "*.", belongs to the dot.
        if (start > limit && "?*".indexOf(code.charAt(start - 1)) >= 0) {
            start--;
        }
        int end = start;
        int index = skipWhitespaceBackwards(code, start);
        while (index > limit) {
            int before = index;
            if (code.charAt(index - 1) == ')') {
                index = openingParenthesis(code, strings, index - 1, limit);
                if (index < 0) {
                    return UNREADABLE_RECEIVER;
                }
            }
            while (index > limit && Character.isJavaIdentifierPart(code.charAt(index - 1))) {
                index--;
            }
            if (index == before) {
                break;
            }
            int previous = skipWhitespaceBackwards(code, index);
            if (previous <= limit || code.charAt(previous - 1) != '.') {
                break;
            }
            index = skipWhitespaceBackwards(code, previous - 1);
        }
        return WHITESPACE.matcher(code.substring(Math.max(index, limit), end)).replaceAll("");
    }

    /** The offset of the parenthesis that opens the one that closes at the offset, outside strings, or -1 if it opens before the limit. */
    private static int openingParenthesis(String code, boolean[] strings, int closing, int limit) {
        int open = 0;
        for (int index = closing; index >= limit; index--) {
            if (strings[index]) {
                continue;
            }
            open += code.charAt(index) == ')' ? 1 : code.charAt(index) == '(' ? -1 : 0;
            if (open == 0) {
                return index;
            }
        }
        return -1;
    }

    private static int skipWhitespaceBackwards(String code, int offset) {
        int index = offset;
        while (index > 0 && Character.isWhitespace(code.charAt(index - 1))) {
            index--;
        }
        return index;
    }
}
