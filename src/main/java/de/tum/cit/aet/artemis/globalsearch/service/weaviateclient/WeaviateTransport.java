package de.tum.cit.aet.artemis.globalsearch.service.weaviateclient;

import java.io.IOException;
import java.net.http.HttpClient;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.jspecify.annotations.Nullable;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClient;

import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Sends requests to the REST and the GraphQL endpoint of Weaviate and turns every failure into one of two exceptions: an
 * {@link IOException} if no response arrived, and a {@link WeaviateApiException} if Weaviate answered with an error.
 */
final class WeaviateTransport {

    private static final Duration CONNECT_TIMEOUT = Duration.ofSeconds(5);

    private static final Duration READ_TIMEOUT = Duration.ofSeconds(60);

    private final RestClient restClient;

    private final JsonMapper mapper = JsonMapper.builder().build();

    WeaviateTransport(String baseUrl, @Nullable String apiKey) {
        // HTTP/1.1: over a connection without TLS the JDK client would otherwise try to upgrade every first request to HTTP/2.
        HttpClient httpClient = HttpClient.newBuilder().version(HttpClient.Version.HTTP_1_1).connectTimeout(CONNECT_TIMEOUT).build();
        JdkClientHttpRequestFactory requestFactory = new JdkClientHttpRequestFactory(httpClient);
        requestFactory.setReadTimeout(READ_TIMEOUT);
        RestClient.Builder builder = RestClient.builder().baseUrl(baseUrl).requestFactory(requestFactory);
        if (apiKey != null && !apiKey.isBlank()) {
            builder.defaultHeader(HttpHeaders.AUTHORIZATION, "Bearer " + apiKey);
        }
        this.restClient = builder.build();
    }

    /**
     * The answer to a request: the status and the parsed body, which is null for an empty body.
     */
    record Response(int status, @Nullable JsonNode body) {

        boolean isSuccess() {
            return status >= 200 && status < 300;
        }
    }

    /**
     * Sends a request and returns whatever Weaviate answered, also an error status.
     *
     * @param method the HTTP method
     * @param path   the path below the base URL, with its query string
     * @param body   the JSON body, or null
     * @return the response
     * @throws IOException if no response arrived
     */
    Response exchange(HttpMethod method, String path, @Nullable Object body) throws IOException {
        try {
            RestClient.RequestBodySpec request = restClient.method(method).uri(path);
            if (body != null) {
                request.contentType(MediaType.APPLICATION_JSON).body(mapper.writeValueAsBytes(body));
            }
            return request.exchange((clientRequest, clientResponse) -> {
                byte[] bytes = clientResponse.getBody().readAllBytes();
                return new Response(clientResponse.getStatusCode().value(), parse(bytes));
            });
        }
        catch (ResourceAccessException exception) {
            throw new IOException("No response from Weaviate for " + method + " " + path + ": " + exception.getMessage(), exception);
        }
    }

    private @Nullable JsonNode parse(byte[] bytes) {
        if (bytes.length == 0) {
            return null;
        }
        try {
            return mapper.readTree(bytes);
        }
        catch (JacksonException exception) {
            // an error page of a proxy in front of Weaviate, for example
            return mapper.getNodeFactory().stringNode(new String(bytes, 0, Math.min(bytes.length, 500), StandardCharsets.UTF_8));
        }
    }

    /**
     * Sends a request that has to succeed.
     *
     * @return the body of the response, or null if it has none
     * @throws IOException          if no response arrived
     * @throws WeaviateApiException if the status is not 2xx
     */
    @Nullable
    JsonNode send(HttpMethod method, String path, @Nullable Object body) throws IOException {
        Response response = exchange(method, path, body);
        if (!response.isSuccess()) {
            throw new WeaviateApiException(response.status(), errorMessage(response.body()));
        }
        return response.body();
    }

    /**
     * Runs a GraphQL query.
     *
     * @param query     the query text
     * @param variables the values of the variables the query declares
     * @return the {@code data} of the response
     * @throws WeaviateApiException if the query failed or no response arrived
     */
    JsonNode graphQl(String query, Map<String, Object> variables) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("query", query);
        if (!variables.isEmpty()) {
            body.put("variables", variables);
        }
        JsonNode response;
        try {
            response = send(HttpMethod.POST, "/v1/graphql", body);
        }
        catch (IOException exception) {
            throw new WeaviateApiException(exception.getMessage(), exception);
        }
        if (response == null) {
            throw new WeaviateApiException(200, "Empty GraphQL response");
        }
        JsonNode errors = response.get("errors");
        if (errors != null && errors.isArray() && !errors.isEmpty()) {
            // GraphQL reports a failed query with status 200
            throw new WeaviateApiException(200, errorMessages(errors));
        }
        JsonNode data = response.get("data");
        if (data == null || data.isNull()) {
            throw new WeaviateApiException(200, "GraphQL response without data");
        }
        return data;
    }

    private static String errorMessage(@Nullable JsonNode body) {
        if (body == null) {
            return "no error message";
        }
        JsonNode errors = body.get("error");
        if (errors != null && errors.isArray() && !errors.isEmpty()) {
            return errorMessages(errors);
        }
        return body.isString() ? body.asString() : body.toString();
    }

    private static String errorMessages(JsonNode errors) {
        List<String> messages = new ArrayList<>();
        for (JsonNode error : errors) {
            JsonNode message = error.get("message");
            messages.add(message != null ? message.asString() : error.toString());
        }
        return String.join("; ", messages);
    }
}
