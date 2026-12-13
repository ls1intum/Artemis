package de.tum.cit.aet.artemis.globalsearch.service.weaviateclient;

import java.time.OffsetDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * A filter on the objects of a collection, in the structure of the {@code where} argument of Weaviate: the REST API takes
 * it as JSON, and {@link GraphQl} writes the same structure as a GraphQL input value.
 */
public final class Filter {

    private final Map<String, Object> where;

    private Filter(Map<String, Object> where) {
        this.where = where;
    }

    /**
     * @return the filter as the {@code where} argument of a GraphQL query, where a list value uses the same key as a single value
     */
    Map<String, Object> toWhere() {
        return where;
    }

    /**
     * The REST API reads the same structure, but a list value has its own key: {@code valueIntArray} instead of {@code valueInt}.
     *
     * @return the filter as the {@code where} argument of a REST request
     */
    Map<String, Object> toRestWhere() {
        return toRest(where);
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> toRest(Map<String, Object> node) {
        Map<String, Object> rest = new LinkedHashMap<>();
        node.forEach((key, value) -> {
            if ("operands".equals(key)) {
                rest.put(key, ((List<Map<String, Object>>) value).stream().map(Filter::toRest).toList());
            }
            else if (key.startsWith("value") && value instanceof List<?>) {
                rest.put(key + "Array", value);
            }
            else {
                rest.put(key, value);
            }
        });
        return rest;
    }

    /**
     * @return the filter in a readable form, such as {@code (type Equal exercise And release_date LessThanEqual 2026-01-01T00:00Z)}
     */
    @Override
    public String toString() {
        return describe(where);
    }

    @SuppressWarnings("unchecked")
    private static String describe(Map<String, Object> node) {
        Object operator = node.get("operator");
        if (node.containsKey("operands")) {
            List<String> operands = ((List<Map<String, Object>>) node.get("operands")).stream().map(Filter::describe).toList();
            return "Not".equals(operator) ? "Not " + operands.getFirst() : "(" + String.join(" " + operator + " ", operands) + ")";
        }
        Object value = node.entrySet().stream().filter(entry -> entry.getKey().startsWith("value")).map(Map.Entry::getValue).findFirst().orElse(null);
        return ((List<?>) node.get("path")).getFirst() + " " + operator + " " + value;
    }

    public static Filter and(Filter... filters) {
        return combine("And", filters);
    }

    public static Filter or(Filter... filters) {
        return combine("Or", filters);
    }

    public static Filter not(Filter filter) {
        return operator("Not", List.of(filter.where));
    }

    /**
     * @return a filter that matches what this one does not
     */
    public Filter not() {
        return not(this);
    }

    private static Filter combine(String operator, Filter... filters) {
        if (filters.length == 0) {
            throw new IllegalArgumentException("A filter needs at least one operand");
        }
        if (filters.length == 1) {
            return filters[0];
        }
        return operator(operator, Arrays.stream(filters).map(Filter::toWhere).toList());
    }

    private static Filter operator(String operator, List<Map<String, Object>> operands) {
        Map<String, Object> where = new LinkedHashMap<>();
        where.put("operator", operator);
        where.put("operands", operands);
        return new Filter(where);
    }

    /**
     * @param name the name of a property of the collection
     * @return the start of a condition on that property
     */
    public static Condition property(String name) {
        return new Condition(GraphQl.name(name));
    }

    /**
     * @return the start of a condition on the id of the object
     */
    public static Condition uuid() {
        return new Condition("id");
    }

    /**
     * A condition on one property, completed by a comparison.
     */
    public static final class Condition {

        private final String path;

        private Condition(String path) {
            this.path = path;
        }

        public Filter eq(Object value) {
            return leaf("Equal", value);
        }

        public Filter gt(Object value) {
            return leaf("GreaterThan", value);
        }

        public Filter gte(Object value) {
            return leaf("GreaterThanEqual", value);
        }

        public Filter lte(Object value) {
            return leaf("LessThanEqual", value);
        }

        public Filter isNull() {
            return leaf("IsNull", true);
        }

        public Filter containsAny(Object... values) {
            return containsAny(Arrays.asList(values));
        }

        /**
         * @param values the values of which the property has to contain at least one, all of one type
         * @return the condition
         */
        public Filter containsAny(Collection<?> values) {
            if (values.isEmpty()) {
                throw new IllegalArgumentException("containsAny needs at least one value");
            }
            List<Object> converted = new ArrayList<>(values.size());
            String key = null;
            for (Object value : values) {
                Map.Entry<String, Object> typed = typed(value);
                if (key != null && !key.equals(typed.getKey())) {
                    throw new IllegalArgumentException("containsAny needs values of one type");
                }
                key = typed.getKey();
                converted.add(typed.getValue());
            }
            return leaf("ContainsAny", key, converted);
        }

        private Filter leaf(String operator, Object value) {
            Map.Entry<String, Object> typed = typed(value);
            return leaf(operator, typed.getKey(), typed.getValue());
        }

        private Filter leaf(String operator, String valueKey, Object value) {
            Map<String, Object> where = new LinkedHashMap<>();
            where.put("path", List.of(path));
            where.put("operator", operator);
            where.put(valueKey, value);
            return new Filter(where);
        }

        private static Map.Entry<String, Object> typed(Object value) {
            return switch (value) {
                case Boolean bool -> Map.entry("valueBoolean", bool);
                case Long number -> Map.entry("valueInt", number);
                case Integer number -> Map.entry("valueInt", number.longValue());
                case Short number -> Map.entry("valueInt", number.longValue());
                case Number number -> Map.entry("valueNumber", number.doubleValue());
                case OffsetDateTime date -> Map.entry("valueDate", DateTimeFormatter.ISO_OFFSET_DATE_TIME.format(date));
                case CharSequence text -> Map.entry("valueText", text.toString());
                case UUID uuid -> Map.entry("valueText", uuid.toString());
                default -> throw new IllegalArgumentException("Unsupported filter value type " + value.getClass().getName());
            };
        }
    }
}
