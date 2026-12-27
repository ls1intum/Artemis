package de.tum.cit.aet.artemis.modeling.apollon;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.jsonPath;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withServerError;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

import java.io.IOException;
import java.net.SocketTimeoutException;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClient;

import de.tum.cit.aet.artemis.modeling.service.apollon.ApollonConversionService;

/**
 * The conversion of a model to SVG for the PDF of the exam summary.
 */
class ApollonSvgConversionTest {

    private static final String MODEL = "{\"type\":\"ClassDiagram\"}";

    private static final MediaType SVG = MediaType.valueOf("image/svg+xml");

    private MockRestServiceServer server;

    private ApollonConversionService service;

    @BeforeEach
    void setUp() {
        var builder = RestClient.builder();
        server = MockRestServiceServer.bindTo(builder).build();
        service = new ApollonConversionService(builder.build());
        ReflectionTestUtils.setField(service, "apollonConversionUrl", "http://apollon");
    }

    @Test
    void convertModelToSvg_sendsTheModelAndReturnsTheDrawing() throws IOException {
        server.expect(requestTo("http://apollon/api/converter/svg?embedFonts=false")).andExpect(method(HttpMethod.POST)).andExpect(jsonPath("$.model").value(MODEL))
                .andRespond(withSuccess("<svg/>", SVG));

        assertThat(service.convertModelToSvg(MODEL)).isEqualTo("<svg/>");
        server.verify();
    }

    @Test
    void convertModelToSvg_anEmptyOrHugeAnswer_isAnError() {
        server.expect(requestTo("http://apollon/api/converter/svg?embedFonts=false")).andRespond(withSuccess(" ", SVG));
        server.expect(requestTo("http://apollon/api/converter/svg?embedFonts=false")).andRespond(withSuccess("x".repeat(20_000_000), SVG));

        assertThatThrownBy(() -> service.convertModelToSvg(MODEL)).isInstanceOf(IOException.class).hasMessageContaining("empty");
        assertThatThrownBy(() -> service.convertModelToSvg(MODEL)).isInstanceOf(IOException.class).hasMessageContaining("too large");
    }

    @Test
    void convertModelToSvg_aFailureOrTimeout_isAnErrorThatNamesTheCause() {
        server.expect(requestTo("http://apollon/api/converter/svg?embedFonts=false")).andRespond(withServerError());
        server.expect(requestTo("http://apollon/api/converter/svg?embedFonts=false")).andRespond(request -> {
            throw new SocketTimeoutException("Read timed out");
        });

        assertThatThrownBy(() -> service.convertModelToSvg(MODEL)).isInstanceOf(IOException.class);
        // the exam summary stops asking the converter after this cause
        assertThatThrownBy(() -> service.convertModelToSvg(MODEL)).isInstanceOf(IOException.class).hasCauseInstanceOf(ResourceAccessException.class);
    }
}
