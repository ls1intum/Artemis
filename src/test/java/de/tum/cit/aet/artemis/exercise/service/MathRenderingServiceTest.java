package de.tum.cit.aet.artemis.exercise.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.content;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withServiceUnavailable;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

import java.util.List;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.cache.concurrent.ConcurrentMapCacheManager;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

import de.tum.cit.aet.artemis.core.util.JsonObjectMapper;
import de.tum.cit.aet.artemis.exercise.service.MathFormulaExtractor.Formula;

class MathRenderingServiceTest {

    private static final Formula X = new Formula("x", false);

    private MockRestServiceServer server;

    private MathRenderingService service;

    @BeforeEach
    void setUp() {
        var builder = RestClient.builder();
        server = MockRestServiceServer.bindTo(builder).build();
        service = new MathRenderingService(builder.build(), JsonObjectMapper.get(), "http://math:8080", new ConcurrentMapCacheManager("mathFormulas"));
    }

    @Test
    void acceptsFullPrecisionAlphaButRejectsOpacityAboveOne() {
        String svg = "<svg xmlns='http://www.w3.org/2000/svg'><path fill='rgba(0,0,0,0.003921569)' d='M1 0L2 3'/></svg>";
        assertThat(MathSvgValidator.valid(svg)).isTrue();
        assertThat(MathSvgValidator.valid(svg.replace("0.003921569", "1.01"))).isFalse();
    }

    @Test
    void render_deduplicatesAndRestoresOriginalOrder() {
        server.expect(requestTo("http://math:8080/v1/render")).andExpect(content().json("""
                {"theme":"dark","items":[{"id":0,"source":"x","display":false},{"id":1,"source":"x","display":true}]}
                """, org.springframework.test.json.JsonCompareMode.STRICT)).andRespond(withSuccess("""
                {"rendererVersion":"ratex-0.1.16+fonts.1+svg.1","items":[{"id":1,"error":"UNSUPPORTED_COMMAND"},
                {"id":0,"svg":"<svg xmlns='http://www.w3.org/2000/svg'><path d='M1 0L2 3'/></svg>","widthEm":1,"heightEm":1,"depthEm":0.2}]}
                """, MediaType.APPLICATION_JSON));
        var results = service.render(List.of(X, new Formula("x", true), X), true);
        assertThat(results.getFirst().svg()).contains("<path");
        assertThat(results.get(1).error()).isEqualTo("UNSUPPORTED_COMMAND");
        assertThat(results.getLast()).isEqualTo(results.getFirst());
        server.verify();
    }

    @Test
    void render_reusesTheImagesPerThemeAndRetriesAfterAFailure() {
        String success = """
                {"rendererVersion":"ratex-0.1.16+fonts.1+svg.1","items":[{"id":0,"svg":"<svg xmlns='http://www.w3.org/2000/svg'><path d='M1 0L2 3'/></svg>","widthEm":1,"heightEm":1,"depthEm":0.2}]}
                """;
        server.expect(requestTo("http://math:8080/v1/render")).andRespond(withServiceUnavailable());
        server.expect(requestTo("http://math:8080/v1/render")).andRespond(withSuccess(success, MediaType.APPLICATION_JSON));
        server.expect(requestTo("http://math:8080/v1/render")).andRespond(withSuccess(success, MediaType.APPLICATION_JSON));

        assertThat(service.render(List.of(X), false).getFirst().error()).isEqualTo("UNAVAILABLE");
        var light = service.render(List.of(X), false);
        assertThat(light.getFirst().svg()).contains("<path");
        assertThat(service.render(List.of(X), false)).isEqualTo(light);
        assertThat(service.render(List.of(X), true).getFirst().svg()).contains("<path");
        server.verify();
    }

    @Test
    void render_skipsEmptyAndOversizedInput() {
        assertThat(service.render(List.of(), true)).isEmpty();
        assertThat(service.render(List.of(new Formula("ä".repeat(4097), false)), false).getFirst().error()).isEqualTo("LIMIT");
        server.verify();
    }

    @ParameterizedTest
    @ValueSource(strings = { "[]", "[{\"id\":2,\"error\":\"LIMIT\"}]", "[{\"id\":0,\"error\":\"LIMIT\"},{\"id\":0,\"error\":\"LIMIT\"}]",
            "[{\"id\":0,\"svg\":\"<svg/>\",\"widthEm\":0,\"heightEm\":1,\"depthEm\":0}]", "[{\"id\":0,\"svg\":\"<script/>\",\"widthEm\":1,\"heightEm\":1,\"depthEm\":0}]" })
    void render_rejectsBrokenResponses(String items) {
        server.expect(requestTo("http://math:8080/v1/render"))
                .andRespond(withSuccess("{\"rendererVersion\":\"ratex-0.1.16+fonts.1+svg.1\",\"items\":" + items + "}", MediaType.APPLICATION_JSON));
        assertThat(service.render(List.of(X), false).getFirst().error()).isEqualTo("UNAVAILABLE");
    }

    @ParameterizedTest
    @ValueSource(strings = { "<script/>", "<path onclick='alert(1)'/>", "<path style='color:red'/>", "<use href='a'/>", "<path fill='url(http://example.org)'/>", "<path d='NaN'/>",
            "<image/>", "<!DOCTYPE svg>", "<path d='M0 0'/> </svg><svg>" })
    void rejectsActiveOrInvalidGeometry(String body) {
        assertThat(MathSvgValidator.valid("<svg xmlns='http://www.w3.org/2000/svg'>" + body + "</svg>")).isFalse();
    }

    @Test
    void render_oversizedResponseIsTransient() {
        server.expect(requestTo("http://math:8080/v1/render")).andRespond(withSuccess("x".repeat(4 * 1024 * 1024 + 1), MediaType.APPLICATION_JSON));
        assertThat(service.render(List.of(X), false).getFirst().error()).isEqualTo("UNAVAILABLE");
        server.verify();
    }

    @Test
    void render_marksUnattemptedBatchesAsTemporarilyUnavailable() {
        var elapsed = new AtomicLong();
        var formulas = java.util.stream.IntStream.range(0, 65).mapToObj(index -> new Formula("x" + index, true)).toList();
        var errors = java.util.stream.IntStream.range(0, 64).mapToObj(id -> "{\"id\":" + id + ",\"error\":\"INVALID_FORMULA\"}").toList();
        server.expect(requestTo("http://math:8080/v1/render")).andRespond(request -> {
            elapsed.set(TimeUnit.SECONDS.toNanos(2));
            return withSuccess("{\"rendererVersion\":\"" + MathRenderingService.VERSION + "\",\"items\":" + errors + "}", MediaType.APPLICATION_JSON).createResponse(request);
        });

        var results = service.render(formulas, false, elapsed::get);

        assertThat(results.subList(0, 64)).allSatisfy(item -> assertThat(item.error()).isEqualTo("INVALID_FORMULA"));
        assertThat(results.getLast().error()).isEqualTo("UNAVAILABLE");
        server.verify();
    }

    @Test
    void render_doesNotRetryAnUnavailableBatch() {
        server.expect(requestTo("http://math:8080/v1/render")).andRespond(request -> {
            throw new java.net.SocketTimeoutException("timed out");
        });
        var occurrences = java.util.stream.IntStream.range(0, 130).mapToObj(index -> new Formula("x" + index, true)).toList();
        assertThat(service.render(occurrences, false)).hasSize(130).allSatisfy(item -> assertThat(item.error()).isEqualTo("UNAVAILABLE"));
        server.verify();
    }
}
