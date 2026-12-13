package de.tum.cit.aet.artemis.globalsearch.service.weaviateclient;

import java.util.Collection;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Pattern;

import tools.jackson.core.io.JsonStringEncoder;

/**
 * Writes GraphQL text. Weaviate takes names (collections, properties) and input values (filters, vectors) as part of the
 * query text, so both are written here and nowhere else: a name must match {@link #NAME}, and a text value is written as
 * an escaped string. The search text of a user is not written into the query at all; it is sent as a GraphQL variable.
 */
final class GraphQl {

    private static final Pattern NAME = Pattern.compile("[_A-Za-z][_0-9A-Za-z]*");

    /** A property name that a keyword search may weight, as in {@code title^3}. */
    private static final Pattern BOOSTED_NAME = Pattern.compile("[_A-Za-z][_0-9A-Za-z]*(\\^[0-9]+)?");

    private GraphQl() {
    }

    /**
     * @param name a collection or property name
     * @return the name, if it can be written into a query
     */
    static String name(String name) {
        if (name == null || !NAME.matcher(name).matches()) {
            throw new IllegalArgumentException("Not a valid Weaviate name: " + name);
        }
        return name;
    }

    /**
     * @param property a property name with an optional weight, such as {@code title^3}
     * @return the property, if it can be written into a query
     */
    static String boostedName(String property) {
        if (property == null || !BOOSTED_NAME.matcher(property).matches()) {
            throw new IllegalArgumentException("Not a valid Weaviate search property: " + property);
        }
        return property;
    }

    /**
     * Weaviate stores a collection name with an upper case first letter and its GraphQL field has exactly that name.
     *
     * @param collectionName the collection name as it was configured
     * @return the name of the GraphQL field of the collection
     */
    static String collection(String collectionName) {
        String name = name(collectionName);
        return name.substring(0, 1).toUpperCase(Locale.ROOT) + name.substring(1);
    }

    static String string(String value) {
        StringBuilder text = new StringBuilder(value.length() + 2).append('"');
        JsonStringEncoder.getInstance().quoteAsString(value, text);
        return text.append('"').toString();
    }

    /**
     * Writes a JSON-like structure as a GraphQL input value: the keys of an object are not quoted, and the value of the key
     * {@code operator} is an enum value.
     */
    static void value(StringBuilder text, Object value) {
        switch (value) {
            case Map<?, ?> map -> {
                text.append('{');
                boolean first = true;
                for (Map.Entry<?, ?> entry : map.entrySet()) {
                    if (!first) {
                        text.append(',');
                    }
                    first = false;
                    String key = name(String.valueOf(entry.getKey()));
                    text.append(key).append(':');
                    if ("operator".equals(key)) {
                        text.append(name(String.valueOf(entry.getValue())));
                    }
                    else {
                        value(text, entry.getValue());
                    }
                }
                text.append('}');
            }
            case Collection<?> list -> {
                text.append('[');
                boolean first = true;
                for (Object element : list) {
                    if (!first) {
                        text.append(',');
                    }
                    first = false;
                    value(text, element);
                }
                text.append(']');
            }
            case float[] vector -> {
                text.append('[');
                for (int i = 0; i < vector.length; i++) {
                    if (i > 0) {
                        text.append(',');
                    }
                    text.append(vector[i]);
                }
                text.append(']');
            }
            case Boolean bool -> text.append(bool);
            case Long number -> text.append(number);
            case Integer number -> text.append(number);
            case Number number -> text.append(number.doubleValue());
            case CharSequence chars -> text.append(string(chars.toString()));
            default -> throw new IllegalArgumentException("Unsupported GraphQL value type " + value.getClass().getName());
        }
    }
}
