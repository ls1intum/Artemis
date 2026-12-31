package de.tum.cit.aet.artemis.programming.domain;

import jakarta.persistence.AttributeConverter;
import jakarta.persistence.Converter;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import tools.jackson.core.JacksonException;
import tools.jackson.databind.json.JsonMapper;

import de.tum.cit.aet.artemis.core.util.JsonObjectMapper;

/**
 * Stores a {@link BuildDownloadsWarning} as JSON text. It is a text column and not a json column on purpose: queries that select distinct participations compare every
 * column, and PostgreSQL cannot compare json values.
 */
@Converter
public class BuildDownloadsWarningConverter implements AttributeConverter<BuildDownloadsWarning, String> {

    private static final Logger log = LoggerFactory.getLogger(BuildDownloadsWarningConverter.class);

    private static final JsonMapper objectMapper = JsonObjectMapper.get();

    @Override
    public String convertToDatabaseColumn(BuildDownloadsWarning warning) {
        if (warning == null) {
            return null;
        }
        try {
            return objectMapper.writeValueAsString(warning);
        }
        catch (JacksonException e) {
            throw new IllegalArgumentException("Could not convert the build downloads warning to JSON", e);
        }
    }

    @Override
    public BuildDownloadsWarning convertToEntityAttribute(String json) {
        if (json == null || json.isEmpty()) {
            return null;
        }
        try {
            return objectMapper.readValue(json, BuildDownloadsWarning.class);
        }
        catch (JacksonException e) {
            // The warning is a hint next to the build result, while the read that fails loads a whole participation: an unreadable value must not make it unusable.
            log.warn("Ignoring an unreadable build downloads warning", e);
            return null;
        }
    }
}
