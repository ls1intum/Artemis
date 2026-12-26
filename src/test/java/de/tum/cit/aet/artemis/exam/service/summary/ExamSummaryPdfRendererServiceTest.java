package de.tum.cit.aet.artemis.exam.service.summary;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.content;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.header;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withStatus;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.stream.Stream;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

import de.tum.cit.aet.artemis.core.exception.InternalServerErrorException;
import de.tum.cit.aet.artemis.core.exception.ServiceUnavailableException;

class ExamSummaryPdfRendererServiceTest {

    private static final byte[] REQUEST = "{\"schemaVersion\":2}".getBytes(StandardCharsets.UTF_8);

    private static final byte[] PDF = ExamSummarySampleDocument.pdf();

    private MockRestServiceServer server;

    private ExamSummaryPdfRendererService service;

    @BeforeEach
    void setUp() {
        var builder = RestClient.builder();
        server = MockRestServiceServer.bindTo(builder).build();
        service = new ExamSummaryPdfRendererService(builder.build(), "http://exam-pdf:8080");
    }

    @Test
    void render_sendsTheRequestAsJsonAndReturnsThePdfAndTheReplacedCharacters() {
        server.expect(requestTo("http://exam-pdf:8080/render")).andExpect(method(HttpMethod.POST)).andExpect(header("Content-Type", MediaType.APPLICATION_JSON_VALUE))
                .andExpect(content().bytes(REQUEST)).andRespond(withSuccess(PDF, MediaType.APPLICATION_PDF).header("X-Replaced-Glyphs", "3"));

        var rendered = service.render(REQUEST);

        assertThat(rendered.content()).isEqualTo(PDF);
        assertThat(rendered.replacedGlyphs()).isEqualTo(3);
        server.verify();
    }

    @Test
    void render_withoutOrWithAMalformedHeader_reportsNoReplacedCharacters() {
        server.expect(requestTo("http://exam-pdf:8080/render")).andRespond(withSuccess(PDF, MediaType.APPLICATION_PDF).header("X-Replaced-Glyphs", "many"));

        assertThat(service.render(REQUEST).replacedGlyphs()).isZero();
    }

    @Test
    void render_ofAnEmptyAnswer_isAnInternalError() {
        server.expect(requestTo("http://exam-pdf:8080/render")).andRespond(withSuccess(new byte[0], MediaType.APPLICATION_PDF));

        assertThatThrownBy(() -> service.render(REQUEST)).isInstanceOf(InternalServerErrorException.class);
    }

    @Test
    void render_rejectsIncorrectContentTypeEvenForAValidPdf() {
        server.expect(requestTo("http://exam-pdf:8080/render")).andRespond(withSuccess(PDF, MediaType.TEXT_HTML));

        assertThatThrownBy(() -> service.render(REQUEST)).isInstanceOf(InternalServerErrorException.class);
    }

    private static Stream<byte[]> invalidDocuments() {
        return Stream.of("<html>private</html>".getBytes(StandardCharsets.UTF_8), "%PDF-1.7\nprivate\n%%EOF".getBytes(StandardCharsets.UTF_8), Arrays.copyOf(PDF, PDF.length - 10));
    }

    @ParameterizedTest
    @MethodSource("invalidDocuments")
    void render_rejectsHtmlMalformedAndTruncatedPdfsWithoutRevealingTheirContents(byte[] invalid) {
        server.expect(requestTo("http://exam-pdf:8080/render")).andRespond(withSuccess(invalid, MediaType.APPLICATION_PDF));

        assertThatThrownBy(() -> service.render(REQUEST)).isInstanceOf(InternalServerErrorException.class).hasMessageNotContaining("private");
    }

    @Test
    void render_whenTheRendererIsBusyOrTimesOut_asksToTryAgain() {
        server.expect(requestTo("http://exam-pdf:8080/render")).andRespond(withStatus(HttpStatus.SERVICE_UNAVAILABLE).header("Retry-After", "2"));
        server.expect(requestTo("http://exam-pdf:8080/render")).andRespond(withStatus(HttpStatus.GATEWAY_TIMEOUT));

        assertThatThrownBy(() -> service.render(REQUEST)).isInstanceOf(ServiceUnavailableException.class);
        assertThatThrownBy(() -> service.render(REQUEST)).isInstanceOf(ServiceUnavailableException.class);
    }

    @Test
    void render_whenTheRendererRejectsTheRequest_isAnInternalErrorWithoutTheBody() {
        server.expect(requestTo("http://exam-pdf:8080/render")).andRespond(withStatus(HttpStatus.UNPROCESSABLE_CONTENT).body("secret student text"));

        assertThatThrownBy(() -> service.render(REQUEST)).isInstanceOf(InternalServerErrorException.class).hasMessageNotContaining("secret student text");
    }

    @Test
    void render_whenTheRendererCannotBeReached_asksToTryAgain() {
        server.expect(requestTo("http://exam-pdf:8080/render")).andRespond(request -> {
            throw new IOException("Connection refused");
        });

        assertThatThrownBy(() -> service.render(REQUEST)).isInstanceOf(ServiceUnavailableException.class);
    }
}
