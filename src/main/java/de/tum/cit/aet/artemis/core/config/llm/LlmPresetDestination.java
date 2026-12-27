package de.tum.cit.aet.artemis.core.config.llm;

import java.net.URI;
import java.util.Locale;

import org.jspecify.annotations.Nullable;

/** Destination information a module can validate without reading the catalog's endpoint URLs or credentials. */
public enum LlmPresetDestination {

    /** Direct HTTPS connection to an Azure OpenAI or Microsoft Foundry resource. */
    AZURE_HTTPS,
    /** A recognized cloud service that does not meet the direct Azure HTTPS requirement. */
    OTHER_CLOUD,
    /** Hosting depends on the operator's deployment, including where a gateway forwards requests. */
    UNCLASSIFIED,
    /** The URL is malformed or contains credentials. */
    INVALID;

    /**
     * Classifies the configured destination of a preset. Never include a malformed URL in the startup log because it might contain credentials.
     *
     * @param catalog the shared LLM catalog
     * @param name    the assigned preset
     * @return the destination, or null for a missing assignment or endpoint that the catalog validator reports separately
     */
    public static @Nullable LlmPresetDestination of(LlmProperties catalog, String name) {
        var preset = catalog.preset(name);
        var endpoint = preset == null ? null : catalog.endpointOf(preset);
        if (endpoint == null) {
            return null;
        }
        URI uri;
        try {
            uri = URI.create(endpoint.baseUrl() == null ? "" : endpoint.baseUrl());
        }
        catch (IllegalArgumentException ignored) {
            return INVALID;
        }
        if (uri.getHost() == null || uri.getRawUserInfo() != null) {
            return INVALID;
        }
        String host = uri.getHost().toLowerCase(Locale.ROOT);
        if (host.endsWith(".")) {
            host = host.substring(0, host.length() - 1);
        }
        if (host.endsWith(".openai.azure.com") || host.endsWith(".services.ai.azure.com") || host.endsWith(".cognitiveservices.azure.com")) {
            return "https".equalsIgnoreCase(uri.getScheme()) ? AZURE_HTTPS : OTHER_CLOUD;
        }
        if (host.equals("api.openai.com") || endpoint.type() == LlmProperties.EndpointType.MICROSOFT_FOUNDRY) {
            return OTHER_CLOUD;
        }
        return UNCLASSIFIED;
    }
}
