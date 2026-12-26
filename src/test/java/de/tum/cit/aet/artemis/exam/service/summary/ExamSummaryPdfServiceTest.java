package de.tum.cit.aet.artemis.exam.service.summary;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;

import org.junit.jupiter.api.Test;

import de.tum.cit.aet.artemis.exam.service.summary.ExamSummaryPdfRendererService.RenderedPdf;
import de.tum.cit.aet.artemis.exam.service.summary.ExamSummaryPdfService.Download;
import de.tum.cit.aet.artemis.exam.service.summary.ExamSummaryPdfService.PreparedDocument;

class ExamSummaryPdfServiceTest {

    @Test
    void renderedPdfComparesBytesAndReplacedGlyphs() {
        var pdf = new RenderedPdf(new byte[] { 1, 2 }, 3);
        var copy = new RenderedPdf(pdf.content().clone(), 3);

        assertThat(pdf).isEqualTo(copy).hasSameHashCodeAs(copy).hasToString("RenderedPdf[content=2 bytes, replacedGlyphs=3]");
        assertThat(pdf).isNotEqualTo(new RenderedPdf(new byte[] { 1, 3 }, 3)).isNotEqualTo(new RenderedPdf(pdf.content(), 0));
    }

    @Test
    void downloadComparesBytesAndMetadataWithoutPrintingStudentData() {
        var download = new Download(new byte[] { 1, 2 }, "student.pdf", "hash", Instant.EPOCH);
        var copy = new Download(download.content().clone(), "student.pdf", "hash", Instant.EPOCH);

        assertThat(download).isEqualTo(copy).hasSameHashCodeAs(copy).hasToString("Download[content=2 bytes]");
        assertThat(download).isNotEqualTo(new Download(new byte[] { 2, 1 }, "student.pdf", "hash", Instant.EPOCH))
                .isNotEqualTo(new Download(download.content(), "other.pdf", "hash", Instant.EPOCH))
                .isNotEqualTo(new Download(download.content(), "student.pdf", "other", Instant.EPOCH))
                .isNotEqualTo(new Download(download.content(), "student.pdf", "hash", Instant.MAX));
    }

    @Test
    void preparedDocumentComparesRequestAndMetadataWithoutPrintingStudentData() {
        var document = new PreparedDocument(new byte[] { 1, 2 }, "student.pdf", "hash", Instant.EPOCH);
        var copy = new PreparedDocument(document.request().clone(), "student.pdf", "hash", Instant.EPOCH);

        assertThat(document).isEqualTo(copy).hasSameHashCodeAs(copy).hasToString("PreparedDocument[request=2 bytes]");
        assertThat(document).isNotEqualTo(new PreparedDocument(new byte[] { 2, 1 }, "student.pdf", "hash", Instant.EPOCH))
                .isNotEqualTo(new PreparedDocument(document.request(), "other.pdf", "hash", Instant.EPOCH))
                .isNotEqualTo(new PreparedDocument(document.request(), "student.pdf", "other", Instant.EPOCH))
                .isNotEqualTo(new PreparedDocument(document.request(), "student.pdf", "hash", Instant.MAX));
    }

    @Test
    void fileNameStripsOnlyEdgeHyphensAfterTruncation() {
        assertThat(ExamSummaryPdfService.fileName("--Final--Exam--", "student")).isEqualTo("exam-summary-final-exam-student.pdf");
        assertThat(ExamSummaryPdfService.fileName("---", "student")).isEqualTo("exam-summary-student.pdf");
        String title = "a".repeat(59);
        assertThat(ExamSummaryPdfService.fileName(title + " more", "student")).isEqualTo("exam-summary-" + title + "-student.pdf");
    }
}
