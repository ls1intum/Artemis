package de.tum.cit.aet.artemis.globalsearch.service.weaviateclient;

import java.io.Serial;

/**
 * Weaviate answered a request with an error: an HTTP status outside 2xx, or a GraphQL response that carries errors.
 */
public class WeaviateApiException extends RuntimeException {

    @Serial
    private static final long serialVersionUID = 1L;

    private final int httpStatusCode;

    public WeaviateApiException(int httpStatusCode, String message) {
        super("HTTP " + httpStatusCode + ": " + message);
        this.httpStatusCode = httpStatusCode;
    }

    public WeaviateApiException(String message, Throwable cause) {
        super(message, cause);
        this.httpStatusCode = 0;
    }

    /**
     * @return the HTTP status of the response, or 0 if the request did not get one
     */
    public int httpStatusCode() {
        return httpStatusCode;
    }
}
