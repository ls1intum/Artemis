package de.tum.cit.aet.artemis.exam.service.summary;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import org.apache.commons.io.FileUtils;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.MessageSource;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import de.tum.cit.aet.artemis.core.exception.ServiceUnavailableException;
import de.tum.cit.aet.artemis.core.service.markdown.MathFormulaExtractor.Formula;
import de.tum.cit.aet.artemis.core.service.markdown.MathRenderingService;
import de.tum.cit.aet.artemis.core.service.markdown.MathRenderingService.Outcome;
import de.tum.cit.aet.artemis.exam.dto.summary.pdf.ExamSummaryDocumentDTO;
import de.tum.cit.aet.artemis.exam.dto.summary.pdf.ExamSummaryDocumentDTO.MetaDTO;
import de.tum.cit.aet.artemis.shared.base.AbstractSpringIntegrationIndependentTest;

/**
 * The render request is a contract with {@code services/exam-pdf}. The service tests render {@code testdata/request.json}; this test pins that Artemis still produces exactly
 * that request from {@link ExamSummarySampleDocument}. Whoever changes the wire format updates the file (run with {@code UPDATE_GOLDEN=1}) and then the template, in one change.
 */
class ExamSummaryRenderRequestContractTest extends AbstractSpringIntegrationIndependentTest {

    private static final Path GOLDEN = Path.of("services", "exam-pdf", "testdata", "request.json");

    @Autowired
    private ExamSummaryRenderRequestService requestService;

    @Autowired
    private ExamSummaryDocumentService documentService;

    @Autowired
    private JsonMapper jsonMapper;

    @Test
    void request_ofTheSampleDocument_equalsTheGoldenFileOfTheService() throws IOException {
        var document = ExamSummarySampleDocument.create();
        var request = requestService.build(document, documentService.contentHash(document), ExamSummarySampleDocument.pictures());

        byte[] json = requestService.toJson(request);

        // pretty printing keeps the golden file reviewable; the comparison is on the tree
        String pretty = jsonMapper.writerWithDefaultPrettyPrinter().writeValueAsString(jsonMapper.readTree(json)) + "\n";
        if ("1".equals(System.getenv("UPDATE_GOLDEN"))) {
            FileUtils.writeStringToFile(GOLDEN.toFile(), pretty, StandardCharsets.UTF_8);
        }
        JsonNode expected = jsonMapper.readTree(Files.readString(GOLDEN, StandardCharsets.UTF_8));
        assertThat(jsonMapper.readTree(json)).isEqualTo(expected);
    }

    @Test
    void request_timestampsAreLocalTimesOfTheDocumentZone() {
        var document = ExamSummarySampleDocument.create();
        var request = requestService.build(document, "hash", ExamSummaryPictures.NONE);

        JsonNode tree = jsonMapper.readTree(requestService.toJson(request));

        // 2026-12-19T13:05:00Z in Europe/Berlin (UTC+1 in winter)
        assertThat(tree.at("/document/meta/generatedAt").asString()).isEqualTo("2026-12-19T14:05:00");
        assertThat(tree.at("/document/exam/startDate").asString()).isEqualTo("2026-12-18T09:00:00");
        assertThat(tree.at("/createdAtEpochSeconds").asLong()).isEqualTo(document.meta().generatedAt().getEpochSecond());
    }

    @Test
    void request_labelsAreTheMessagesOfTheDocumentLanguage() {
        var german = requestService.build(withLanguage("de"), "hash", ExamSummaryPictures.NONE);
        var english = requestService.build(ExamSummarySampleDocument.create(), "hash", ExamSummaryPictures.NONE);

        assertThat(english.labels()).containsEntry("title", "Exam summary").containsKey("quiz.correct");
        assertThat(german.labels()).containsEntry("title", "Klausur\u00FCbersicht");
        assertThat(german.labels().keySet()).isEqualTo(english.labels().keySet());
        assertThat(german.labels().values()).noneMatch(value -> value.startsWith("exam.summaryPdf."));
    }

    @Autowired
    private MessageSource messages;

    @Test
    void pdf_rendersVisibleMathOnlyAndKeepsPicturesAndContentHash() {
        var math = mock(MathRenderingService.class);
        var writer = new ExamSummaryRenderRequestService(messages, jsonMapper, math, true);
        String svg = "<svg xmlns='http://www.w3.org/2000/svg'><path d='M1 0L2 3'/></svg>";
        var formulas = List.of(new Formula("O(n \\log n)", false), new Formula("\\sum_{i=1}^{n} x_i", true));
        when(math.render(formulas, false)).thenReturn(List.of(new Outcome(svg, 1, 2, 0.3, null), new Outcome(null, 0, 0, 0, "LIMIT")));
        var pictures = ExamSummarySampleDocument.pictures();
        var request = writer.build(ExamSummarySampleDocument.create(), "hash", pictures);
        assertThat(request.schemaVersion()).isEqualTo(3);
        assertThat(request.contentHash()).isEqualTo("hash");
        assertThat(request.images()).containsAllEntriesOf(pictures.images()).containsEntry("math-0", svg).doesNotContainKey("math-1");
        assertThat(request.math().get("math-0").depthEm()).isEqualTo(0.3);
        assertThat(pictures.images()).doesNotContainKey("math-0");
        when(math.render(formulas, false)).thenReturn(List.of(new Outcome(null, 0, 0, 0, "UNAVAILABLE")));
        assertThatThrownBy(() -> writer.build(ExamSummarySampleDocument.create(), "hash", pictures)).isInstanceOf(ServiceUnavailableException.class);
    }

    @Test
    void request_sizeBudgetOnlyRemovesOptionalDrawingsAndTheirMetrics() {
        var document = ExamSummarySampleDocument.create();
        var pictures = ExamSummarySampleDocument.pictures();
        var legacy = requestService.build(document, "hash", pictures);
        assertThat(requestService.toJson(legacy, 1)).isEqualTo(requestService.toJson(legacy));

        var math = mock(MathRenderingService.class);
        var writer = new ExamSummaryRenderRequestService(messages, jsonMapper, math, true);
        String small = "<svg/>";
        String large = "<svg><path d=\"M1 0L2 3\"/></svg>";
        when(math.render(List.of(new Formula("O(n \\log n)", false), new Formula("\\sum_{i=1}^{n} x_i", true)), false))
                .thenReturn(List.of(new Outcome(small, 1, 1, 0, null), new Outcome(large, 2, 2, 0, null)));
        var request = writer.build(document, "hash", pictures);
        int budget = writer.toJson(request).length - 1;

        var bytes = writer.toJson(request, budget);
        assertThat(bytes.length).isLessThanOrEqualTo(budget);
        var tree = jsonMapper.readTree(bytes);
        assertThat(tree.at("/images/math-0").asString()).isEqualTo(small);
        assertThat(tree.at("/math/math-0/widthEm").asDouble()).isEqualTo(1);
        assertThat(tree.at("/images/math-1").isMissingNode()).isTrue();
        assertThat(tree.at("/math/math-1").isMissingNode()).isTrue();
        assertThat(tree.get("markdown")).isEqualTo(jsonMapper.readTree(writer.toJson(request)).get("markdown"));
        assertThat(request.images()).containsEntry("math-1", large);

        var sourceOnly = jsonMapper.readTree(writer.toJson(request, 1));
        assertThat(sourceOnly.has("math")).isFalse();
        assertThat(sourceOnly.get("images")).isEqualTo(jsonMapper.readTree(requestService.toJson(legacy)).get("images"));
        assertThat(sourceOnly.get("markdown")).isEqualTo(tree.get("markdown"));
    }

    private static ExamSummaryDocumentDTO withLanguage(String language) {
        var document = ExamSummarySampleDocument.create();
        var meta = document.meta();
        var changed = new MetaDTO(meta.generatedAt(), meta.rendererVersion(), language, meta.timeZone(), meta.viewProfile());
        return new ExamSummaryDocumentDTO(changed, document.exam(), document.student(), document.notices(), document.result(), document.exercises());
    }
}
