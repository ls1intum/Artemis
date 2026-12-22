package de.tum.cit.aet.artemis.exam.service.summary;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;

import org.jspecify.annotations.Nullable;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

import tools.jackson.core.JacksonException;

import de.tum.cit.aet.artemis.core.util.JsonObjectMapper;

/**
 * A short text representation of an Apollon model, which tells what the diagram contains for a reader who cannot see it (and is the content of the document when the
 * Apollon converter is not available).
 * <p>
 * Apollon has stored its models in two shapes: the versions 2 and 3 with {@code elements} and {@code relationships} (elements and relationships are lists or maps, and the
 * members of a class are elements whose {@code owner} is the class), and version 4 with {@code nodes} and {@code edges} (members are in the {@code data} of the node).
 * The reader is deliberately tolerant: it takes names and types where it finds them, ignores the rest and never fails, because an outline is an aid and a model that
 * cannot be read must not stop the export of an exam.
 * <p>
 * The entries are read as maps and lists on purpose: the shapes of the versions differ in whether a container is a list or a map and whether a member is a string or an
 * object, which no single record can say. The top level is a record.
 */
final class ExamSummaryModelOutline {

    /** The most lines of an outline. Students can draw large models, and the outline is not the place for all of them. */
    static final int MAX_LINES = 150;

    private static final int MAX_LINE_LENGTH = 240;

    private static final int MAX_MEMBERS_PER_ELEMENT = 20;

    /**
     * The outline of a model.
     *
     * @param lines     one line per element and relationship, elements first
     * @param truncated whether the model has more elements and relationships than {@link #MAX_LINES}
     * @param names     what a reader calls the elements and relationships, by the id with which feedback refers to them
     */
    record Outline(List<String> lines, boolean truncated, Map<String, String> names) {

        static final Outline EMPTY = new Outline(List.of(), false, Map.of());
    }

    /** The containers of a stored model of any version; every other field is ignored. */
    @JsonIgnoreProperties(ignoreUnknown = true)
    private record StoredModel(@Nullable Object nodes, @Nullable Object edges, @Nullable Object elements, @Nullable Object relationships) {
    }

    private ExamSummaryModelOutline() {
    }

    /**
     * Reads the outline of a stored model.
     *
     * @param model the model as stored in the submission, may be null or not JSON
     * @return the outline, empty for a model that has no readable content
     */
    static Outline of(@Nullable String model) {
        if (model == null || model.isBlank()) {
            return Outline.EMPTY;
        }
        StoredModel stored;
        try {
            stored = JsonObjectMapper.get().readValue(model, StoredModel.class);
        }
        catch (JacksonException notAModel) {
            return Outline.EMPTY;
        }
        if (stored == null) {
            return Outline.EMPTY;
        }
        var lines = new ArrayList<String>();
        Map<String, String> namesById = new HashMap<>();
        if (stored.nodes() != null || stored.edges() != null) {
            readNodesAndEdges(stored, lines, namesById);
        }
        else {
            readElementsAndRelationships(stored, lines, namesById);
        }
        boolean truncated = lines.size() > MAX_LINES;
        return new Outline(List.copyOf(truncated ? lines.subList(0, MAX_LINES) : lines), truncated, namesById);
    }

    private static void readNodesAndEdges(StoredModel stored, List<String> lines, Map<String, String> namesById) {
        var nodes = entries(stored.nodes());
        for (var node : nodes) {
            var data = map(node.get("data"));
            namesById.put(text(node, "id"), displayName(text(data, "name"), text(node, "type")));
            for (var member : Stream.of("attributes", "methods").flatMap(list -> entries(data.get(list)).stream()).toList()) {
                namesById.put(text(member, "id"), displayName(text(member, "name"), ""));
            }
        }
        for (var node : nodes) {
            var data = map(node.get("data"));
            var members = new ArrayList<String>();
            addMemberNames(members, data.get("attributes"));
            addMemberNames(members, data.get("methods"));
            lines.add(label(text(node, "type"), text(data, "name")) + members(members));
        }
        for (var edge : entries(stored.edges())) {
            String line = relationship(namesById.get(text(edge, "source")), namesById.get(text(edge, "target")), text(edge, "type"), text(map(edge.get("data")), "label"));
            namesById.put(text(edge, "id"), line);
            lines.add(line);
        }
    }

    private static void readElementsAndRelationships(StoredModel stored, List<String> lines, Map<String, String> namesById) {
        var elements = entries(stored.elements());
        Map<String, List<String>> membersByOwner = new HashMap<>();
        for (var element : elements) {
            namesById.put(text(element, "id"), displayName(text(element, "name"), text(element, "type")));
        }
        for (var element : elements) {
            String owner = text(element, "owner");
            if (isMember(element, namesById)) {
                membersByOwner.computeIfAbsent(owner, key -> new ArrayList<>()).add(text(element, "name"));
            }
        }
        for (var element : elements) {
            if (!isMember(element, namesById)) {
                lines.add(label(text(element, "type"), text(element, "name")) + members(membersByOwner.getOrDefault(text(element, "id"), List.of())));
            }
        }
        for (var relationship : entries(stored.relationships())) {
            String line = relationship(namesById.get(text(map(relationship.get("source")), "element")), namesById.get(text(map(relationship.get("target")), "element")),
                    text(relationship, "type"), text(relationship, "name"));
            namesById.put(text(relationship, "id"), line);
            lines.add(line);
        }
    }

    /** The attributes and methods of a class are listed with their class, every other element has a line of its own. */
    private static boolean isMember(Map<String, Object> element, Map<String, String> namesById) {
        String type = text(element, "type");
        return !text(element, "owner").isEmpty() && namesById.containsKey(text(element, "owner"))
                && (type.endsWith("Attribute") || type.endsWith("Method") || type.endsWith("Member"));
    }

    /** The entries of a list or of the values of a map, as maps. Everything that is not an object is left out. */
    private static List<Map<String, Object>> entries(@Nullable Object container) {
        Collection<?> values = container instanceof Map<?, ?> byId ? byId.values() : container instanceof Collection<?> list ? list : List.of();
        var entries = new ArrayList<Map<String, Object>>();
        for (Object value : values) {
            if (value instanceof Map<?, ?>) {
                entries.add(map(value));
            }
        }
        return entries;
    }

    private static Map<String, Object> map(@Nullable Object value) {
        var result = new HashMap<String, Object>();
        if (value instanceof Map<?, ?> source) {
            source.forEach((key, entry) -> result.put(String.valueOf(key), entry));
        }
        return result;
    }

    private static void addMemberNames(List<String> members, @Nullable Object list) {
        if (!(list instanceof Collection<?> values)) {
            return;
        }
        for (Object member : values) {
            String name = member instanceof Map<?, ?> ? text(map(member), "name") : scalar(member);
            if (!name.isBlank()) {
                members.add(name);
            }
        }
    }

    private static String members(List<String> members) {
        var named = members.stream().filter(name -> !name.isBlank()).toList();
        if (named.isEmpty()) {
            return "";
        }
        var shown = named.size() > MAX_MEMBERS_PER_ELEMENT ? named.subList(0, MAX_MEMBERS_PER_ELEMENT) : named;
        return " [" + String.join("; ", shown) + (named.size() > shown.size() ? "; …" : "") + "]";
    }

    private static String label(String type, String name) {
        String typeLabel = type.isEmpty() ? "Element" : type;
        return cut(name.isBlank() ? typeLabel : typeLabel + " " + name);
    }

    private static String displayName(String name, String type) {
        return name.isBlank() ? (type.isEmpty() ? "?" : type) : name;
    }

    private static String relationship(@Nullable String source, @Nullable String target, String type, String name) {
        String line = (source == null ? "?" : source) + " -> " + (target == null ? "?" : target);
        String detail = type.isEmpty() ? name : (name.isBlank() ? type : type + ", " + name);
        return cut(detail.isBlank() ? line : line + " (" + detail + ")");
    }

    private static String text(Map<String, Object> entry, String field) {
        return scalar(entry.get(field));
    }

    /** A string, number or boolean as text; null, objects and lists as nothing. */
    private static String scalar(@Nullable Object value) {
        return value instanceof String || value instanceof Number || value instanceof Boolean ? value.toString().strip() : "";
    }

    private static String cut(String line) {
        return line.length() > MAX_LINE_LENGTH ? line.substring(0, MAX_LINE_LENGTH - 1) + "…" : line;
    }
}
