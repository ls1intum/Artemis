package de.tum.cit.aet.artemis.sandbox.util;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.TreeMap;
import java.util.regex.Pattern;

import org.jspecify.annotations.Nullable;
import org.yaml.snakeyaml.error.YAMLException;

/**
 * Keeps the comments of a policy file when the policy editor writes the file again ({@link PolicyDocuments#render}).
 * <p>
 * The comments at the top of the file stay at the top, and those at its end stay at its end. Every other block of comment lines stays above the line it was
 * written above, as long as the written file still contains that line: a key, found by the keys it is nested in, or a list entry with the same values. A
 * comment above an entry that the change removes or edits describes the old entry, so it is dropped with it. A comment behind a value on the same line is
 * not kept, because the values are written anew.
 */
final class PolicyFileComments {

    /** The quotes YAML puts around a string, which do not change the value the comment describes. */
    private static final Pattern QUOTES = Pattern.compile("[\"']");

    private static final Pattern WHITESPACE = Pattern.compile("\\s+");

    /** A key or list entry that encloses the lines below it, by the indentation of its line; entry tells a list entry from a key. */
    private record Level(int indent, String label, boolean entry) {
    }

    private PolicyFileComments() {
        throw new UnsupportedOperationException("Utility class");
    }

    /**
     * @param previous the current content of the file; null for a new file
     * @param written  the content the editor writes, without comments
     * @return the written content with the comments of the current content
     */
    static String keep(@Nullable String previous, String written) {
        if (previous == null) {
            return written;
        }
        List<String> previousLines = previous.lines().toList();
        StringBuilder result = new StringBuilder();
        int firstContent = 0;
        while (firstContent < previousLines.size() && isCommentOrBlank(previousLines.get(firstContent))) {
            result.append(previousLines.get(firstContent).stripTrailing()).append('\n');
            firstContent++;
        }
        List<String> previousContent = previousLines.subList(firstContent, previousLines.size());
        Map<List<String>, List<String>> commentsAbove = new HashMap<>();
        List<String> pending = new ArrayList<>();
        List<List<String>> previousPaths = paths(previousContent);
        for (int index = 0; index < previousContent.size(); index++) {
            String trimmed = previousContent.get(index).strip();
            if (trimmed.startsWith("#")) {
                pending.add(trimmed);
            }
            else if (!trimmed.isEmpty() && !pending.isEmpty()) {
                commentsAbove.computeIfAbsent(previousPaths.get(index), _ -> new ArrayList<>()).addAll(pending);
                pending.clear();
            }
        }
        List<String> writtenLines = written.lines().toList();
        List<List<String>> writtenPaths = paths(writtenLines);
        for (int index = 0; index < writtenLines.size(); index++) {
            String line = writtenLines.get(index);
            String indent = line.substring(0, indentOf(line));
            List<String> comments = commentsAbove.remove(writtenPaths.get(index));
            if (comments != null) {
                comments.forEach(comment -> result.append(indent).append(comment).append('\n'));
            }
            // A field that the writer puts on the line of its list entry, e.g. readAllFiles of "- readAllFiles: true", keeps the comment it had on a line of
            // its own below the entry.
            fieldOnEntryLine(writtenPaths.get(index), line).map(commentsAbove::remove)
                    .ifPresent(fieldComments -> fieldComments.forEach(comment -> result.append(indent).append(comment).append('\n')));
            result.append(line).append('\n');
        }
        pending.forEach(comment -> result.append(comment).append('\n'));
        return result.toString();
    }

    /**
     * @return for each line, the labels of the keys and list entries that enclose it, ending with its own; empty for a blank line or a comment
     */
    private static List<List<String>> paths(List<String> lines) {
        List<List<String>> paths = new ArrayList<>();
        Deque<Level> enclosing = new ArrayDeque<>();
        for (int index = 0; index < lines.size(); index++) {
            String line = lines.get(index);
            if (isCommentOrBlank(line)) {
                paths.add(List.of());
                continue;
            }
            int indent = indentOf(line);
            String content = line.strip();
            boolean entry = content.startsWith("-");
            // A list may start at the indentation of its key, e.g. "key:" followed by "- value" below it; its entries stay below that key.
            while (!enclosing.isEmpty() && (enclosing.peekLast().indent() > indent || (enclosing.peekLast().indent() == indent && (enclosing.peekLast().entry() || !entry)))) {
                enclosing.removeLast();
            }
            String label = entry ? entryLabel(lines, index, indent) : key(content);
            enclosing.addLast(new Level(indent, label, entry));
            paths.add(enclosing.stream().map(Level::label).toList());
        }
        return paths;
    }

    /**
     * @return the values of the list entry that starts at the line: its lines and the more indented lines below it, parsed, so that the same values written
     *         with other quotes get the same label and different values, e.g. {@code "data/a b"} and {@code "data/a  b"}, get different ones; an entry that
     *         cannot be parsed alone is labeled by its text without quotes and comment lines
     */
    private static String entryLabel(List<String> lines, int start, int indent) {
        StringBuilder entry = new StringBuilder(lines.get(start).strip());
        StringBuilder yaml = new StringBuilder(lines.get(start).substring(indent)).append('\n');
        // The entry ends at the first line that is no comment and not more indented than its start.
        for (int index = start + 1; index < lines.size() && (isCommentOrBlank(lines.get(index)) || indentOf(lines.get(index)) > indent); index++) {
            String line = lines.get(index);
            if (!isCommentOrBlank(line)) {
                entry.append(' ').append(line.strip());
                yaml.append(line.substring(indent)).append('\n');
            }
        }
        try {
            Object parsed = SecurityPolicyYaml.newYaml().load(yaml.toString());
            if (parsed instanceof List<?> list && list.size() == 1) {
                return canonical(list.getFirst());
            }
        }
        catch (YAMLException _) {
            // Labeled by its text below.
        }
        return WHITESPACE.matcher(QUOTES.matcher(entry).replaceAll("")).replaceAll(" ");
    }

    /**
     * @return a parsed value as text that does not depend on the order of the keys of its mappings, e.g. of the fields of a permission, so that the same
     *         entry gets the same label however its fields are ordered
     */
    private static String canonical(@Nullable Object value) {
        if (value instanceof Map<?, ?> map) {
            Map<String, String> sorted = new TreeMap<>();
            map.forEach((key, field) -> sorted.put(quoted(String.valueOf(key)), canonical(field)));
            return sorted.toString();
        }
        if (value instanceof List<?> list) {
            // Each element is quoted, so the list ["a, b"] keeps another label than ["a", "b"].
            return list.stream().map(PolicyFileComments::canonical).toList().toString();
        }
        // A string is quoted and a number or a boolean is not, so "1" and 1 keep different labels as well.
        return value instanceof String text ? quoted(text) : String.valueOf(value);
    }

    private static String quoted(String text) {
        return '"' + text.replace("\\", "\\\\").replace("\"", "\\\"") + '"';
    }

    /**
     * @param path the path of a line, see {@link #paths}
     * @return for a list entry whose line starts a mapping, e.g. {@code - readAllFiles: true}, the path of that first field as a line of its own below the
     *         entry would have; empty for another line
     */
    private static Optional<List<String>> fieldOnEntryLine(List<String> path, String line) {
        String content = line.strip();
        if (path.isEmpty() || !content.startsWith("-")) {
            return Optional.empty();
        }
        String field = content.substring(1).strip();
        if (field.isEmpty() || field.startsWith("\"") || field.startsWith("'") || field.indexOf(':') < 0) {
            return Optional.empty();
        }
        List<String> fieldPath = new ArrayList<>(path);
        fieldPath.add(key(field));
        return Optional.of(fieldPath);
    }

    /**
     * @return the key of a line of a mapping, e.g. {@code regardingThreadCreations} for {@code regardingThreadCreations: [ ]}; the whole line if it has no key
     */
    private static String key(String content) {
        int colon = content.indexOf(':');
        String key = colon < 0 ? content : content.substring(0, colon).strip();
        // A quoted key, e.g. "regardingThreadCreations", is the same key as the bare one the writer writes.
        if (colon >= 0 && (key.startsWith("\"") || key.startsWith("'"))) {
            try {
                if (SecurityPolicyYaml.newYaml().load(key) instanceof String parsed) {
                    return parsed;
                }
            }
            catch (YAMLException _) {
                // Labeled as written.
            }
        }
        return key;
    }

    private static boolean isCommentOrBlank(String line) {
        String trimmed = line.strip();
        return trimmed.isEmpty() || trimmed.startsWith("#");
    }

    private static int indentOf(String line) {
        int indent = 0;
        while (indent < line.length() && Character.isWhitespace(line.charAt(indent))) {
            indent++;
        }
        return indent;
    }
}
