package de.tum.cit.aet.artemis.globalsearch.service.weaviateclient;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.jspecify.annotations.Nullable;

/**
 * A property of a collection.
 *
 * @param propertyName    the name
 * @param dataType        the Weaviate data type, such as {@code text}, {@code int} or {@code text[]}
 * @param indexSearchable whether keyword search covers the property; null leaves the decision to Weaviate
 * @param indexFilterable whether filters can use the property; null leaves the decision to Weaviate
 * @param tokenization    how keyword search splits the text of the property; null leaves the decision to Weaviate
 */
public record Property(String propertyName, String dataType, @Nullable Boolean indexSearchable, @Nullable Boolean indexFilterable, @Nullable String tokenization) {

    /** Indexes every window of three characters, so that keyword search also finds parts of words. */
    public static final String TOKENIZATION_TRIGRAM = "trigram";

    public Property {
        GraphQl.name(propertyName);
    }

    public static Property of(String propertyName, String dataType) {
        return new Property(propertyName, dataType, null, null, null);
    }

    public Property withIndexSearchable(boolean searchable) {
        return new Property(propertyName, dataType, searchable, indexFilterable, tokenization);
    }

    public Property withIndexFilterable(boolean filterable) {
        return new Property(propertyName, dataType, indexSearchable, filterable, tokenization);
    }

    public Property withTokenization(String newTokenization) {
        return new Property(propertyName, dataType, indexSearchable, indexFilterable, newTokenization);
    }

    Map<String, Object> toJson() {
        Map<String, Object> json = new LinkedHashMap<>();
        json.put("name", propertyName);
        json.put("dataType", List.of(dataType));
        if (indexSearchable != null) {
            json.put("indexSearchable", indexSearchable);
        }
        if (indexFilterable != null) {
            json.put("indexFilterable", indexFilterable);
        }
        if (tokenization != null) {
            json.put("tokenization", tokenization);
        }
        return json;
    }
}
