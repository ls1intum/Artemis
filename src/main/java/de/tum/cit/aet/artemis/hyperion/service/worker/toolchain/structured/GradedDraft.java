package de.tum.cit.aet.artemis.hyperion.service.worker.toolchain.structured;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;

import org.commonmark.node.FencedCodeBlock;
import org.commonmark.parser.Parser;
import org.springframework.core.io.ClassPathResource;

import de.tum.cit.aet.artemis.hyperion.protocol.GradingContext;
import de.tum.cit.aet.artemis.hyperion.protocol.WorkspaceFile;
import de.tum.cit.aet.artemis.hyperion.protocol.WorkspaceSnapshot;
import de.tum.cit.aet.artemis.hyperion.runtime.security.HyperionSecretMaterialPolicy;

/** Grading witnesses are the submitted stdin values, OCaml expressions or Python test bodies. They stay local to the worker. */
record GradedDraft(WorkspaceSnapshot snapshot, Set<String> tests, Set<String> gradingWitnesses) {

    private static final Parser MARKDOWN = Parser.builder().build();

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
                if (!GradingContext.isStructuredTestName(name) || !declared.contains(name) || !bound.add(name)) {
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
                || endsInOpenFence(value.strip())) {
            throw new IllegalArgumentException("Use student-facing Markdown with balanced code fences. Task bindings are added automatically.");
        }
        return value.strip();
    }

    // An unclosed example would turn the next task binding into literal code in the problem statement.
    private static boolean endsInOpenFence(String markdown) {
        var last = MARKDOWN.parse(markdown);
        while (last.getLastChild() != null) {
            last = last.getLastChild();
        }
        return last instanceof FencedCodeBlock fence && fence.getClosingFenceLength() == null;
    }

    static String resource(String name) {
        try {
            return new ClassPathResource(name).getContentAsString(StandardCharsets.UTF_8);
        }
        catch (IOException failure) {
            throw new UncheckedIOException(failure);
        }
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
