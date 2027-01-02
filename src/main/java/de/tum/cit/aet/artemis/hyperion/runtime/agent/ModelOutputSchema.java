package de.tum.cit.aet.artemis.hyperion.runtime.agent;

import java.util.regex.Pattern;

import org.springframework.ai.converter.BeanOutputConverter;

/** JSON schema shared by structured calls on the server and on the AI worker. */
public final class ModelOutputSchema {

    /**
     * The {@code format} the schema generator adds to numbers ({@code "type" : "integer", "format" : "int32"}). Grammar engines such as
     * xgrammar, behind vLLM, support only some formats, and these carry nothing the type does not, so they are removed from schemas sent to an
     * endpoint.
     */
    private static final Pattern NUMBER_FORMAT = Pattern.compile("\\s*,\\s*\"format\"\\s*:\\s*\"(?:int32|int64|float|double)\"");

    private ModelOutputSchema() {
    }

    /**
     * @param converter the converter for the expected response
     * @return the schema without numeric formats unsupported by some model providers
     */
    public static String forEndpoint(BeanOutputConverter<?> converter) {
        return NUMBER_FORMAT.matcher(converter.getJsonSchema()).replaceAll("");
    }
}
