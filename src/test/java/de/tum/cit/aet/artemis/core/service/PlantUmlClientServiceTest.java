package de.tum.cit.aet.artemis.core.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.jsonPath;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withServerError;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withStatus;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

class PlantUmlClientServiceTest {

    private static final String SOURCE = "@startuml\nAlice -> Bob\n@enduml";

    private static final MediaType SVG = MediaType.parseMediaType("image/svg+xml");

    private PlantUmlClientService client;

    private MockRestServiceServer renderer;

    @BeforeEach
    void setUp() {
        var builder = RestClient.builder().baseUrl("http://renderer");
        renderer = MockRestServiceServer.bindTo(builder).build();
        client = new PlantUmlClientService(builder.build());
    }

    @ParameterizedTest
    @ValueSource(booleans = { true, false })
    void readsValidationVerdict(boolean valid) {
        renderer.expect(requestTo("http://renderer/validate")).andExpect(method(HttpMethod.POST)).andExpect(jsonPath("$.source").value(SOURCE))
                .andRespond(withSuccess("{\"valid\":" + valid + ",\"line\":2}", MediaType.APPLICATION_JSON));

        assertThat(client.isValid(SOURCE)).isEqualTo(valid);
        renderer.verify();
    }

    @Test
    void rejectsEmptyOrOversizedSourceBeforeValidation() {
        assertThat(client.isValid("   ")).isFalse();
        assertThat(client.isValid("a".repeat(10_001))).isFalse();
        renderer.verify();
    }

    @ParameterizedTest
    @ValueSource(strings = { "{}", "not JSON", "" })
    void malformedValidationResponseIsAnInfrastructureFailure(String response) {
        renderer.expect(requestTo("http://renderer/validate")).andRespond(withSuccess(response, MediaType.APPLICATION_JSON));
        assertThatThrownBy(() -> client.isValid(SOURCE)).isInstanceOf(RestClientException.class);
    }

    @Test
    void validationServiceFailurePropagates() {
        renderer.expect(requestTo("http://renderer/validate")).andRespond(withServerError());
        assertThatThrownBy(() -> client.isValid(SOURCE)).isInstanceOf(RestClientException.class);
    }

    @Test
    void forwardsSyntaxErrorImages() {
        String svg = "<svg><text>Syntax Error</text></svg>";
        renderer.expect(requestTo("http://renderer/render/svg")).andRespond(withStatus(HttpStatus.UNPROCESSABLE_CONTENT).contentType(SVG).body(svg));
        assertThat(client.renderSvg(SOURCE, false)).isEqualTo(svg);
    }

    @Test
    void rejectsNonImageErrorResponses() {
        renderer.expect(requestTo("http://renderer/render/svg")).andRespond(withStatus(HttpStatus.UNPROCESSABLE_CONTENT).contentType(MediaType.TEXT_PLAIN).body("Invalid diagram"));
        assertThatThrownBy(() -> client.renderSvg(SOURCE, true)).isInstanceOf(RestClientException.class);
    }

    @Test
    void rejectsOversizedImageResponse() {
        renderer.expect(requestTo("http://renderer/render/png")).andRespond(withSuccess(new byte[4 * 1024 * 1024 + 1], MediaType.IMAGE_PNG));
        assertThatThrownBy(() -> client.renderPng(SOURCE, false)).isInstanceOf(RestClientException.class);
    }
}
