package de.tum.cit.aet.artemis.exam.web;

import java.time.DateTimeException;
import java.time.ZoneId;

import org.springframework.context.annotation.Conditional;
import org.springframework.context.annotation.Lazy;
import org.springframework.http.CacheControl;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import de.tum.cit.aet.artemis.core.domain.Language;
import de.tum.cit.aet.artemis.core.exception.BadRequestAlertException;
import de.tum.cit.aet.artemis.core.security.RateLimitType;
import de.tum.cit.aet.artemis.core.security.annotations.EnforceAtLeastStudent;
import de.tum.cit.aet.artemis.core.security.annotations.LimitRequestsPerMinute;
import de.tum.cit.aet.artemis.core.service.featureusage.FeatureUsage;
import de.tum.cit.aet.artemis.core.service.featureusage.UserFeature;
import de.tum.cit.aet.artemis.exam.config.ExamEnabled;
import de.tum.cit.aet.artemis.exam.config.ExamPdfEnabled;
import de.tum.cit.aet.artemis.exam.service.summary.ExamSummaryPdfService;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;

/**
 * REST controller for the PDF export of the exam summary, which the exam PDF renderer service prints on the server.
 */
@Conditional({ ExamEnabled.class, ExamPdfEnabled.class })
@Lazy
@FeatureUsage(UserFeature.EXAM_RESULTS)
@RestController
@RequestMapping("api/exam/")
public class ExamSummaryPdfResource {

    private static final String ENTITY_NAME = "studentExam";

    private final ExamSummaryPdfService examSummaryPdfService;

    public ExamSummaryPdfResource(ExamSummaryPdfService examSummaryPdfService) {
        this.examSummaryPdfService = examSummaryPdfService;
    }

    /**
     * GET /courses/{courseId}/exams/{examId}/student-exams/{studentExamId}/summary/pdf : the summary of a student exam as a PDF.
     * <p>
     * The student of the exam gets it under the gates of the summary ({@code /summary}). An instructor of the course gets the instructor copy of any student exam of the
     * course. Without an exam PDF renderer the endpoint does not exist, and the client does not offer the export.
     *
     * @param courseId      the course to which the student exam belongs
     * @param examId        the exam to which the student exam belongs
     * @param studentExamId the student exam to print
     * @param timeZone      the IANA time zone of the reader, in which the timestamps are printed, for example {@code Europe/Berlin}; UTC if omitted
     * @param language      the language of the document, {@code en} or {@code de}; the language of the current user if omitted
     * @return the PDF as an attachment, with the content hash that is printed in the document as ETag
     */
    @GetMapping(value = "courses/{courseId}/exams/{examId}/student-exams/{studentExamId}/summary/pdf", produces = MediaType.APPLICATION_PDF_VALUE)
    @ApiResponse(responseCode = "200", description = "The PDF; its file name is in the Content-Disposition header.", content = @Content(mediaType = MediaType.APPLICATION_PDF_VALUE, schema = @Schema(type = "string", format = "binary")))
    @EnforceAtLeastStudent
    @LimitRequestsPerMinute(type = RateLimitType.EXAM_SUMMARY_PDF, perUser = true)
    public ResponseEntity<byte[]> getStudentExamSummaryPdf(@PathVariable long courseId, @PathVariable long examId, @PathVariable long studentExamId,
            @RequestParam(required = false, defaultValue = "UTC") String timeZone, @RequestParam(required = false) String language) {
        ZoneId zone;
        try {
            zone = ZoneId.of(timeZone);
        }
        catch (DateTimeException invalid) {
            throw new BadRequestAlertException("The time zone is not valid", ENTITY_NAME, "invalidTimeZone");
        }
        if (language != null && !Language.isValidShortName(language)) {
            throw new BadRequestAlertException("The language is not supported", ENTITY_NAME, "invalidLanguage");
        }
        var download = examSummaryPdfService.render(courseId, examId, studentExamId, zone, language == null ? null : Language.fromLanguageShortName(language));
        var disposition = ContentDisposition.attachment().filename(download.fileName()).build();
        return ResponseEntity.ok().header(HttpHeaders.CONTENT_DISPOSITION, disposition.toString()).cacheControl(CacheControl.noStore())
                // weak: the hash identifies the content of the document and not its bytes, which contain the time of the export
                .eTag("W/\"" + download.contentHash() + "\"").contentType(MediaType.APPLICATION_PDF).body(download.content());
    }
}
