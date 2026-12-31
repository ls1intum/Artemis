package de.tum.cit.aet.artemis.hyperion.service.worker.toolchain.structured;

import java.nio.charset.StandardCharsets;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Pattern;

import de.tum.cit.aet.artemis.hyperion.protocol.WorkspaceFile;
import de.tum.cit.aet.artemis.hyperion.protocol.WorkspaceSnapshot;
import de.tum.cit.aet.artemis.hyperion.runtime.security.HyperionSecretMaterialPolicy;

/** Complete candidate with the exact set of graded test names linked to the problem statement. */
record GradedDraft(WorkspaceSnapshot snapshot, Set<String> tests) {

    private static final Pattern TEST = Pattern.compile("test_[a-zA-Z0-9_]{1,120}");

    private static final HyperionSecretMaterialPolicy SECRETS = new HyperionSecretMaterialPolicy();

    static String statement(String introduction, List<Task> tasks, Set<String> declared) {
        var statement = new StringBuilder(prose(introduction));
        Set<String> titles = new HashSet<>();
        // LocalCI registers test names case-insensitively. Bindings must still preserve the exact reported spelling.
        Set<String> bound = new TreeSet<>(String.CASE_INSENSITIVE_ORDER);
        for (Task task : tasks) {
            if (task == null || task.title() == null || task.title().isBlank() || task.title().length() > 200 || task.title().contains("[") || task.title().contains("]")
                    || task.title().chars().anyMatch(Character::isISOControl) || !titles.add(task.title().strip()) || task.tests() == null || task.tests().isEmpty()) {
                throw new IllegalArgumentException("Give each task a unique short title without brackets and at least one test name.");
            }
            for (String name : task.tests()) {
                if (name == null || !TEST.matcher(name).matches() || !declared.contains(name) || !bound.add(name)) {
                    throw new IllegalArgumentException("Use unique test_ names even when ignoring case and bind each one exactly as declared.");
                }
            }
            statement.append("\n\n").append(titles.size()).append(". [task][").append(task.title().strip()).append("](").append(String.join(",", task.tests())).append(")\n")
                    .append(prose(task.instruction()));
        }
        if (bound.size() != declared.size()) {
            throw new IllegalArgumentException("Task bindings must match the test cases exactly. Declared names: " + declared);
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

    static WorkspaceFile source(String path, String content) {
        if (content == null || content.isBlank() || content.length() > 65_536 || content.indexOf('\0') >= 0) {
            throw new IllegalArgumentException("Supply non-empty UTF-8 text of at most 65536 characters for " + path);
        }
        byte[] bytes = content.getBytes(StandardCharsets.UTF_8);
        SECRETS.requireSafe(path, bytes);
        return new WorkspaceFile(path, bytes, false);
    }

    record Task(String title, String instruction, List<String> tests) {
    }
}
