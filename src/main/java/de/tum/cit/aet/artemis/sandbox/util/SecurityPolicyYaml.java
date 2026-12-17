package de.tum.cit.aet.artemis.sandbox.util;

import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Function;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.jspecify.annotations.Nullable;
import org.yaml.snakeyaml.LoaderOptions;
import org.yaml.snakeyaml.Yaml;
import org.yaml.snakeyaml.constructor.SafeConstructor;
import org.yaml.snakeyaml.error.YAMLException;

/**
 * Reads the list of test classes of an Ares policy file and adds test classes to it.
 * <p>
 * Policy files are written by instructors, so they are read defensively: with SnakeYAML's {@link SafeConstructor}, which only builds plain maps, lists and
 * scalars, a size limit, a small alias limit and without duplicate keys. Adding test classes rewrites only the value of
 * {@code theFollowingClassesAreTestClasses}; every other line, including comments and permissions, stays as written. If that value cannot be located
 * unambiguously, the file is left alone.
 */
public final class SecurityPolicyYaml {

    /** The largest policy file that is read. Policies are short; anything larger is rejected before it is parsed. */
    public static final int MAX_POLICY_SIZE = 256 * 1024;

    private static final String SUPERVISED_CODE_KEY = "regardingTheSupervisedCode";

    private static final String TEST_CLASSES_KEY = "theFollowingClassesAreTestClasses";

    /** The section header, optionally followed by a comment, which in YAML needs whitespace before its {@code #}. */
    private static final Pattern SUPERVISED_CODE_LINE = Pattern.compile("^" + SUPERVISED_CODE_KEY + ":(?:[ \\t]++#[^\\r\\n]*|[ \\t]*+)\\r?$", Pattern.MULTILINE);

    private static final Pattern TEST_CLASSES_LINE = Pattern.compile("^([ \\t]+)" + TEST_CLASSES_KEY + ":(.*)$", Pattern.MULTILINE);

    private static final Pattern BLOCK_ITEM = Pattern.compile("^([ \\t]*)-[ \\t]+\\S.*$");

    /** A line without content: blank or only a comment. Such lines may appear between the items of a block list. */
    private static final Pattern BLANK_OR_COMMENT_LINE = Pattern.compile("^[ \\t]*(#.*)?$");

    private static final Pattern EMPTY_FLOW_LIST = Pattern.compile("^\\s*\\[\\s*]\\s*$");

    /**
     * The result of reading a policy file.
     *
     * @param valid       whether the file is a YAML mapping that SnakeYAML reads within the limits
     * @param testClasses the entries of {@code theFollowingClassesAreTestClasses}; empty if the list cannot be located or contains anything but strings
     */
    record ReadPolicy(boolean valid, Optional<List<String>> testClasses) {
    }

    private SecurityPolicyYaml() {
        throw new UnsupportedOperationException("Utility class");
    }

    /**
     * @param yaml the content of a policy file
     * @return what could be read from it
     */
    static ReadPolicy read(String yaml) {
        Object document;
        try {
            document = newYaml().load(yaml);
        }
        catch (YAMLException | ClassCastException _) {
            return new ReadPolicy(false, Optional.empty());
        }
        if (!(document instanceof Map<?, ?> root)) {
            return new ReadPolicy(false, Optional.empty());
        }
        return new ReadPolicy(true, testClasses(root));
    }

    /**
     * @param yaml the content of a file
     * @return whether it has the shape of an Ares policy, i.e. a YAML mapping with a {@code regardingTheSupervisedCode} mapping, whatever the Ares version;
     *         another YAML file, e.g. a configuration, has none
     */
    static boolean isPolicyShaped(String yaml) {
        try {
            return newYaml().load(yaml) instanceof Map<?, ?> root && root.get(SUPERVISED_CODE_KEY) instanceof Map<?, ?>;
        }
        catch (YAMLException | ClassCastException _) {
            return false;
        }
    }

    static Optional<List<String>> testClasses(Map<?, ?> root) {
        if (!(root.get(SUPERVISED_CODE_KEY) instanceof Map<?, ?> supervisedCode) || !(supervisedCode.get(TEST_CLASSES_KEY) instanceof List<?> entries)) {
            return Optional.empty();
        }
        List<String> testClasses = new ArrayList<>();
        for (Object entry : entries) {
            if (!(entry instanceof String testClass)) {
                return Optional.empty();
            }
            testClasses.add(testClass);
        }
        return Optional.of(testClasses);
    }

    /**
     * Adds test classes to the end of {@code theFollowingClassesAreTestClasses}, in the given order, and keeps the rest of the file byte for byte. The file is
     * read with the rules the state is evaluated with, so a scalar such as {@code yes} is a class name for Ares {@value SecurityPolicySchema#VERIFIED_ARES_VERSION}
     * both when the state reports a missing class and when it is added.
     *
     * @param yaml                the content of a valid policy file
     * @param classesToAdd        the fully qualified names to add; names that are already listed are skipped
     * @param verifiedAresVersion whether the pinned Ares version is the one whose parser {@link SecurityPolicySchema} reproduces
     * @return the rewritten content, or empty if the list cannot be located unambiguously or the result would not read back as the same policy with the
     *         added classes; the content unchanged if there is nothing to add
     */
    static Optional<String> addTestClasses(String yaml, List<String> classesToAdd, boolean verifiedAresVersion) {
        Function<String, ReadPolicy> reader = verifiedAresVersion ? SecurityPolicySchema::read : SecurityPolicyYaml::read;
        Function<String, Optional<Object>> treeReader = verifiedAresVersion ? SecurityPolicySchema::readTree : SecurityPolicyYaml::readTree;
        ReadPolicy before = reader.apply(yaml);
        if (!before.valid() || before.testClasses().isEmpty()) {
            return Optional.empty();
        }
        List<String> missing = classesToAdd.stream().filter(testClass -> !before.testClasses().get().contains(testClass)).distinct().toList();
        if (missing.isEmpty()) {
            return Optional.of(yaml);
        }
        Optional<String> rewritten = rewrite(yaml, missing);
        if (rewritten.isEmpty()) {
            return Optional.empty();
        }
        List<String> expected = new ArrayList<>(before.testClasses().get());
        expected.addAll(missing);
        return readsBackAs(yaml, rewritten.get(), expected, reader, treeReader) ? rewritten : Optional.empty();
    }

    private static Optional<String> rewrite(String yaml, List<String> missing) {
        Matcher supervisedCode = SUPERVISED_CODE_LINE.matcher(yaml);
        if (!supervisedCode.find()) {
            return Optional.empty();
        }
        int supervisedCodeStart = supervisedCode.start();
        if (supervisedCode.find()) {
            return Optional.empty();
        }
        Matcher key = TEST_CLASSES_LINE.matcher(yaml);
        if (!key.find()) {
            return Optional.empty();
        }
        int keyStart = key.start();
        String indent = key.group(1);
        String value = key.group(2);
        int keyEnd = key.end();
        if (key.find() || keyStart < supervisedCodeStart) {
            return Optional.empty();
        }
        // A comment behind the key or the inline list stays where it is.
        int commentStart = trailingCommentStart(value);
        String trailingComment = commentStart < 0 ? "" : value.substring(commentStart);
        String listValue = value.substring(0, value.length() - trailingComment.length());
        String newline = yaml.contains("\r\n") ? "\r\n" : "\n";
        if (!listValue.isBlank()) {
            return rewriteFlowList(indent, listValue, trailingComment, missing, newline).map(replacement -> yaml.substring(0, keyStart) + replacement + yaml.substring(keyEnd));
        }
        return appendToBlockList(yaml, keyEnd, indent, missing, newline);
    }

    /**
     * Finds the start of a comment at the end of a line, which in YAML starts with a {@code #} after spaces or tabs and runs to the end of the line. Quotes are
     * not taken into account, so a {@code #} after whitespace inside a quoted entry also counts, which leaves such a list unchanged.
     *
     * @param value the text after the colon of a key
     * @return the offset of the whitespace before the {@code #}, or -1 if there is no such comment
     */
    private static int trailingCommentStart(String value) {
        int index = 0;
        while (index < value.length()) {
            if (isSpaceOrTab(value.charAt(index))) {
                int runStart = index;
                while (index < value.length() && isSpaceOrTab(value.charAt(index))) {
                    index++;
                }
                if (index < value.length() && value.charAt(index) == '#') {
                    return runStart;
                }
            }
            else {
                index++;
            }
        }
        return -1;
    }

    private static boolean isSpaceOrTab(char character) {
        return character == ' ' || character == '\t';
    }

    /**
     * An inline list such as {@code [ ]} or {@code ["a", "b"]}: an empty one becomes a block list, a filled one gets the classes before its closing bracket.
     *
     * @return the replacement of the line of the key, without its line break; empty if the value is no inline list that can be extended
     */
    private static Optional<String> rewriteFlowList(String indent, String value, String trailingComment, List<String> missing, String newline) {
        String trimmed = value.strip();
        if (!trimmed.startsWith("[") || !trimmed.endsWith("]") || trimmed.indexOf(']') != trimmed.length() - 1) {
            return Optional.empty();
        }
        StringBuilder replacement = new StringBuilder(indent).append(TEST_CLASSES_KEY).append(':');
        if (EMPTY_FLOW_LIST.matcher(trimmed).matches()) {
            replacement.append(trailingComment);
            missing.forEach(testClass -> replacement.append(newline).append(indent).append("  - ").append(quote(testClass)));
        }
        else {
            String entries = trimmed.substring(0, trimmed.length() - 1).stripTrailing();
            StringBuilder list = new StringBuilder(entries);
            // YAML allows a comma after the last entry, e.g. ["a",]; that comma then separates the first added class.
            String separator = entries.endsWith(",") ? " " : ", ";
            for (String testClass : missing) {
                list.append(separator).append(quote(testClass));
                separator = ", ";
            }
            replacement.append(' ').append(list).append(']').append(trailingComment);
        }
        return Optional.of(replacement.toString());
    }

    /**
     * A block list on the following lines: the classes are appended after its last item, with the indentation of its items.
     */
    private static Optional<String> appendToBlockList(String yaml, int keyEnd, String keyIndent, List<String> missing, String newline) {
        int lineStart = yaml.indexOf('\n', keyEnd);
        if (lineStart < 0) {
            return Optional.empty();
        }
        Optional<LastBlockItem> lastItem = lastBlockItem(yaml, lineStart + 1, keyIndent);
        if (lastItem.isEmpty()) {
            return Optional.empty();
        }
        int insertAt = lastItem.get().end();
        StringBuilder addition = new StringBuilder();
        String prefix = lastItem.get().indent();
        missing.forEach(testClass -> addition.append(newline).append(prefix).append("- ").append(quote(testClass)));
        String before = yaml.substring(0, insertAt);
        if (before.endsWith("\r")) {
            before = before.substring(0, before.length() - 1);
            return Optional.of(before + addition + "\r" + yaml.substring(insertAt));
        }
        return Optional.of(before + addition + yaml.substring(insertAt));
    }

    /**
     * @param end    the offset after the last item of a block list, before its line break
     * @param indent the indentation of the items
     */
    private record LastBlockItem(int end, String indent) {
    }

    /**
     * Finds the last item of the block list that starts at a line. Blank and comment lines may separate the items; the list ends at the first other line
     * that is no item with the indentation of the first one.
     *
     * @param lineStart the offset of the line after the key of the list
     * @param keyIndent the indentation of the key
     * @return the last item; empty if the line does not start a block list
     */
    private static Optional<LastBlockItem> lastBlockItem(String yaml, int lineStart, String keyIndent) {
        int insertAt = -1;
        String itemIndent = null;
        int nextLine = lineStart;
        boolean inList = true;
        while (inList && nextLine < yaml.length()) {
            int lineEnd = yaml.indexOf('\n', nextLine);
            int end = lineEnd < 0 ? yaml.length() : lineEnd;
            String line = yaml.substring(nextLine, end).replace("\r", "");
            if (!BLANK_OR_COMMENT_LINE.matcher(line).matches()) {
                Matcher item = BLOCK_ITEM.matcher(line);
                inList = isItemOfList(item, keyIndent, itemIndent);
                if (inList) {
                    itemIndent = item.group(1);
                    insertAt = end;
                }
            }
            // After the last line this is past the end of the content, which ends the loop.
            nextLine = end + 1;
        }
        return insertAt < 0 ? Optional.empty() : Optional.of(new LastBlockItem(insertAt, itemIndent));
    }

    /**
     * @param item       the matcher of {@link #BLOCK_ITEM} for a line that is neither blank nor a comment
     * @param keyIndent  the indentation of the key of the list
     * @param itemIndent the indentation of the items found so far; null before the first item
     * @return whether the line is an item of the list, which leaves the matcher at that match
     */
    private static boolean isItemOfList(Matcher item, String keyIndent, @Nullable String itemIndent) {
        return item.matches() && item.group(1).length() >= keyIndent.length() && (itemIndent == null || item.group(1).equals(itemIndent));
    }

    private static String quote(String testClass) {
        return "\"" + testClass + "\"";
    }

    /**
     * @param reader     reads a policy file with the rules of its Ares version
     * @param treeReader reads the document of a policy file with the same rules
     * @return whether the rewritten content reads as the original policy with only the list of test classes replaced by the expected one; false for a
     *         document with a value that contains itself, e.g. {@code notes: &loop [*loop]}, which cannot be compared without recursing endlessly
     */
    private static boolean readsBackAs(String original, String rewritten, List<String> expectedTestClasses, Function<String, ReadPolicy> reader,
            Function<String, Optional<Object>> treeReader) {
        Optional<Map<String, Object>> before = treeReader.apply(original).filter(document -> !containsItself(document, new IdentityHashMap<>()))
                .flatMap(document -> copyWithTestClasses(document, expectedTestClasses));
        Optional<Map<String, Object>> after = treeReader.apply(rewritten).filter(document -> !containsItself(document, new IdentityHashMap<>()))
                .flatMap(document -> copyWithTestClasses(document, expectedTestClasses));
        return before.isPresent() && before.equals(after) && reader.apply(rewritten).testClasses().filter(expectedTestClasses::equals).isPresent();
    }

    /**
     * Whether a value of a document contains itself, which an alias inside its own anchor creates, e.g. {@code &loop [*loop]}. A value that occurs several
     * times without containing itself, e.g. {@code [*shared, *shared]}, does not count.
     *
     * @param open the collections whose content is being read, by identity
     */
    private static boolean containsItself(@Nullable Object value, Map<Object, Boolean> open) {
        Iterable<?> children = switch (value) {
            case Map<?, ?> map -> {
                List<Object> entries = new ArrayList<>(map.keySet());
                entries.addAll(map.values());
                yield entries;
            }
            case Iterable<?> collection -> collection;
            case null, default -> null;
        };
        if (children == null) {
            return false;
        }
        if (open.put(value, Boolean.TRUE) != null) {
            return true;
        }
        for (Object child : children) {
            if (containsItself(child, open)) {
                return true;
            }
        }
        open.remove(value);
        return false;
    }

    /**
     * @return the only document of a policy file as SnakeYAML reads it; empty if it is no YAML document
     */
    private static Optional<Object> readTree(String yaml) {
        try {
            return Optional.ofNullable(newYaml().load(yaml));
        }
        catch (YAMLException _) {
            return Optional.empty();
        }
    }

    /**
     * @return a copy of the document whose list of test classes is replaced, so two documents can be compared apart from that list; empty if it is no
     *         policy mapping
     */
    @SuppressWarnings("unchecked")
    private static Optional<Map<String, Object>> copyWithTestClasses(Object document, List<String> testClasses) {
        if (!(document instanceof Map<?, ?> root) || !(root.get(SUPERVISED_CODE_KEY) instanceof Map<?, ?> supervisedCode)) {
            return Optional.empty();
        }
        Map<String, Object> rootCopy = new LinkedHashMap<>((Map<String, Object>) root);
        Map<String, Object> supervisedCodeCopy = new LinkedHashMap<>((Map<String, Object>) supervisedCode);
        supervisedCodeCopy.put(TEST_CLASSES_KEY, testClasses);
        rootCopy.put(SUPERVISED_CODE_KEY, supervisedCodeCopy);
        return Optional.of(rootCopy);
    }

    static Yaml newYaml() {
        LoaderOptions options = new LoaderOptions();
        options.setCodePointLimit(MAX_POLICY_SIZE);
        options.setMaxAliasesForCollections(10);
        options.setAllowDuplicateKeys(false);
        options.setAllowRecursiveKeys(false);
        options.setNestingDepthLimit(20);
        // A malformed scalar, e.g. !!int 0xZZ or a broken !!binary, then fails as a YAMLException like any other unreadable file.
        options.setWrappedToRootException(true);
        return new Yaml(new SafeConstructor(options));
    }
}
