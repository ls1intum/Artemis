package de.tum.cit.aet.artemis.hyperion.service.worker.toolchain.python;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Pattern;

import de.tum.cit.aet.artemis.hyperion.protocol.WorkspaceFile;
import de.tum.cit.aet.artemis.hyperion.protocol.WorkspaceSnapshot;
import de.tum.cit.aet.artemis.hyperion.runtime.security.HyperionSecretMaterialPolicy;
import de.tum.cit.aet.artemis.hyperion.runtime.workspace.BinaryContent;

/** A draft owns only root assignment modules, one behavioral test suite and the student statement. Paths and task syntax are worker-owned. */
record PythonDraft(WorkspaceSnapshot snapshot, Set<String> tests) {

    private static final Pattern MODULE = Pattern.compile("[a-z][a-z0-9_]{0,62}");

    private static final Pattern TEST = Pattern.compile("test_[a-zA-Z0-9_]{1,120}");

    private static final Pattern TEST_DEFINITION = Pattern.compile("(?m)^def[ \\t]+(test_[a-zA-Z0-9_]+)[ \\t]*\\(");

    private static final Pattern SOURCE = Pattern.compile("(?:template|solution)/[a-z][a-z0-9_]*\\.py|tests/(?:structural|behavior)/[a-z][a-z0-9_]*\\.py");

    private static final Set<String> MARKERS = Set.of("tests/behavior/__init__.py", "tests/structural/__init__.py");

    private static final Set<String> METADATA = Set.of("template/.gitignore", "template/.gitattributes", "solution/.gitignore", "solution/.gitattributes", "tests/readme.md");

    private static final HyperionSecretMaterialPolicy SECRETS = new HyperionSecretMaterialPolicy();

    /** Reject a custom harness before authoring. Remove the sorting example, including its helpers, without losing the template's Git metadata. */
    static List<WorkspaceFile> scaffolding(WorkspaceSnapshot seed) {
        List<WorkspaceFile> retained = new ArrayList<>();
        for (var file : seed.files()) {
            String path = file.path();
            if (BinaryContent.isBinary(file.content())) {
                throw new IllegalArgumentException("A Python draft cannot contain binary files");
            }
            if (METADATA.contains(path)) {
                retained.add(file);
            }
            else if (MARKERS.contains(path) || path.equals("tests/__init__.py")) {
                if (file.size() != 0) {
                    throw new IllegalArgumentException("Python package markers must be empty");
                }
            }
            else if (!path.equals("problem-statement.md") && !SOURCE.matcher(path).matches()) {
                throw new IllegalArgumentException("The Python generation worker requires the default Artemis repository layout");
            }
        }
        // pytest adds the parent of the outermost package to sys.path. A tests-root marker would put assignment outside that search path.
        MARKERS.forEach(path -> retained.add(new WorkspaceFile(path, new byte[0], false)));
        return List.copyOf(retained);
    }

    static PythonDraft create(List<WorkspaceFile> scaffolding, String introduction, List<Task> tasks, List<Module> modules, String tests) {
        if (modules == null || modules.isEmpty() || modules.size() > 32 || tasks == null || tasks.isEmpty() || tasks.size() > 64) {
            throw new IllegalArgumentException("Supply 1–32 Python modules and 1–64 tasks.");
        }
        var files = new ArrayList<>(scaffolding);
        var moduleNames = new HashSet<String>();
        for (Module module : modules) {
            if (module == null || module.name() == null || !MODULE.matcher(module.name()).matches() || module.name().equals("conftest") || !moduleNames.add(module.name())) {
                throw new IllegalArgumentException("Use unique lower-case Python module identifiers without extensions or directories.");
            }
            files.add(source("solution/" + module.name() + ".py", module.solution()));
            files.add(source("template/" + module.name() + ".py", module.starter()));
        }
        files.add(source("tests/behavior/test_exercise.py", tests));
        Set<String> declared = new LinkedHashSet<>();
        var definitions = TEST_DEFINITION.matcher(tests);
        while (definitions.find()) {
            if (!declared.add(definitions.group(1))) {
                throw new IllegalArgumentException("Use unique pytest function names.");
            }
        }
        if (declared.isEmpty() || !tests.contains("assignment") || !tests.contains("assert ")) {
            throw new IllegalArgumentException("Write top-level test_ functions that import from assignment and assert observable behavior.");
        }
        files.add(source("problem-statement.md", statement(introduction, tasks, declared)));
        return new PythonDraft(new WorkspaceSnapshot(files), Set.copyOf(declared));
    }

    private static String statement(String introduction, List<Task> tasks, Set<String> declared) {
        var statement = new StringBuilder(prose(introduction));
        Set<String> titles = new HashSet<>();
        Set<String> bound = new LinkedHashSet<>();
        for (Task task : tasks) {
            if (task == null || task.title() == null || task.title().isBlank() || task.title().length() > 200 || task.title().contains("[") || task.title().contains("]")
                    || task.title().chars().anyMatch(Character::isISOControl) || !titles.add(task.title().strip()) || task.tests() == null || task.tests().isEmpty()) {
                throw new IllegalArgumentException("Give each task a unique short title without brackets and at least one test name.");
            }
            for (String name : task.tests()) {
                if (name == null || !TEST.matcher(name).matches() || !bound.add(name)) {
                    throw new IllegalArgumentException("Bind each plain test_ function name exactly once.");
                }
            }
            statement.append("\n\n").append(titles.size()).append(". [task][").append(task.title().strip()).append("](").append(String.join(",", task.tests())).append(")\n")
                    .append(prose(task.instruction()));
        }
        if (!bound.equals(declared)) {
            throw new IllegalArgumentException("Task bindings must match the test functions exactly. Declared names: " + declared);
        }
        return statement.append('\n').toString();
    }

    private static String prose(String value) {
        if (value == null || value.isBlank() || value.contains("[task") || value.contains("<testid>") || value.contains("testsColor(") || value.contains("@startuml")
                || value.lines().filter(line -> line.stripLeading().startsWith("```")).count() % 2 != 0) {
            throw new IllegalArgumentException("Use student-facing Markdown with balanced code fences. Task bindings are added automatically.");
        }
        return value.strip();
    }

    private static WorkspaceFile source(String path, String content) {
        if (content == null || content.isBlank() || content.length() > 65_536 || content.indexOf('\0') >= 0) {
            throw new IllegalArgumentException("Supply non-empty UTF-8 text of at most 65536 characters for " + path);
        }
        byte[] bytes = content.getBytes(StandardCharsets.UTF_8);
        SECRETS.requireSafe(path, bytes);
        return new WorkspaceFile(path, bytes, false);
    }

    record Module(String name, String solution, String starter) {
    }

    record Task(String title, String instruction, List<String> tests) {
    }
}
