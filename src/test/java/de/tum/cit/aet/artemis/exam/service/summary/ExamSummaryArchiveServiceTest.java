package de.tum.cit.aet.artemis.exam.service.summary;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import de.tum.cit.aet.artemis.account.domain.User;
import de.tum.cit.aet.artemis.core.domain.Language;
import de.tum.cit.aet.artemis.core.exception.InternalServerErrorException;
import de.tum.cit.aet.artemis.core.exception.ServiceUnavailableException;
import de.tum.cit.aet.artemis.course.domain.Course;
import de.tum.cit.aet.artemis.exam.domain.Exam;
import de.tum.cit.aet.artemis.exam.domain.ExamSummaryViewProfile;
import de.tum.cit.aet.artemis.exam.domain.StudentExam;
import de.tum.cit.aet.artemis.exam.service.summary.ExamSummaryPdfService.Download;
import de.tum.cit.aet.artemis.exam.service.summary.ExamSummaryPdfService.PreparedDocument;
import de.tum.cit.aet.artemis.exam.test_repository.StudentExamTestRepository;

/**
 * An archive is made once and kept for years: a document that is missing has to be reported, and one that fails must not take the others with it.
 */
class ExamSummaryArchiveServiceTest {

    private static final ZoneId ZONE = ZoneId.of("Europe/Berlin");

    @TempDir
    Path directory;

    private final StudentExamTestRepository repository = mock(StudentExamTestRepository.class);

    private final ExamSummaryPdfService pdfService = mock(ExamSummaryPdfService.class);

    private final List<String> errors = new ArrayList<>();

    private final List<String> progress = new ArrayList<>();

    private ExamSummaryArchiveService service;

    private Exam exam;

    @BeforeEach
    void setup() {
        service = new ExamSummaryArchiveService(repository, pdfService, ZONE.getId(), 0);
        exam = new Exam();
        exam.setId(7L);
        var course = new Course();
        course.setLanguage(Language.GERMAN);
        exam.setCourse(course);
    }

    private StudentExam studentExam(long id) {
        var user = new User();
        user.setLogin("ge" + id);
        user.setRegistrationNumber("0" + id);
        var studentExam = new StudentExam();
        studentExam.setId(id);
        studentExam.setUser(user);
        when(repository.findByIdWithExercisesAndStudentParticipationsElseThrow(id)).thenReturn(studentExam);
        return studentExam;
    }

    private void studentExams(int count) {
        var ids = new ArrayList<Long>();
        for (long id = 1; id <= count; id++) {
            studentExam(id);
            ids.add(id);
        }
        when(repository.findIdsForSummaryArchive(7L)).thenReturn(ids);
    }

    private static final PreparedDocument PREPARED = new PreparedDocument(new byte[] { 1 }, "ignored.pdf", "abc123", Instant.parse("2026-12-19T13:05:00Z"));

    private static Download download() {
        return new Download("%PDF".getBytes(StandardCharsets.UTF_8), "ignored.pdf", "abc123", Instant.parse("2026-12-19T13:05:00Z"));
    }

    private void write() {
        service.writeSummaries(exam, directory, errors, progress::add);
    }

    @Test
    void writeSummaries_writesOneInstructorDocumentPerStudentExamAndAManifest() throws IOException {
        studentExams(12);
        when(pdfService.prepare(any(), eq(ExamSummaryViewProfile.INSTRUCTOR), eq(Locale.GERMAN), eq(ZONE))).thenReturn(PREPARED);
        when(pdfService.print(PREPARED)).thenReturn(download());

        write();

        assertThat(errors).isEmpty();
        assertThat(directory.resolve("student-exams/7-1-ge1.pdf")).hasContent("%PDF");
        var manifest = Files.readAllLines(directory.resolve("student-exams/manifest.csv"));
        assertThat(manifest).hasSize(13).startsWith("student_exam_id,login,registration_number,file,content_hash,generated_at", "1,ge1,01,7-1-ge1.pdf,abc123,2026-12-19T13:05:00Z");
        assertThat(progress).containsExactly("Rendering student exam summaries: 0/12 done", "Rendering student exam summaries: 10/12 done");
    }

    @Test
    void writeSummaries_aBusyRenderer_isTriedAgain() {
        studentExams(1);
        when(pdfService.prepare(any(), any(), any(), any())).thenReturn(PREPARED);
        when(pdfService.print(PREPARED)).thenThrow(new ServiceUnavailableException("busy")).thenThrow(new ServiceUnavailableException("busy")).thenReturn(download());

        write();

        assertThat(errors).isEmpty();
        assertThat(directory.resolve("student-exams/7-1-ge1.pdf")).exists();
        // the data is read and the pictures are drawn only once
        verify(pdfService, times(1)).prepare(any(), any(), any(), any());
    }

    @Test
    void writeSummaries_retriesUnavailableMathAndReusesThePreparedDocument() {
        studentExams(1);
        when(pdfService.prepare(any(), any(), any(), any())).thenThrow(new ServiceUnavailableException("math busy")).thenReturn(PREPARED);
        when(pdfService.print(PREPARED)).thenThrow(new ServiceUnavailableException("pdf busy")).thenReturn(download());

        write();

        assertThat(errors).isEmpty();
        assertThat(directory.resolve("student-exams/7-1-ge1.pdf")).exists();
        verify(pdfService, times(2)).prepare(any(), any(), any(), any());
        verify(pdfService, times(2)).print(PREPARED);
    }

    @Test
    void writeSummaries_aDocumentThatFails_isReportedAndDoesNotStopTheOthers() throws IOException {
        studentExams(3);
        when(pdfService.print(any())).thenReturn(download()).thenThrow(new InternalServerErrorException("secret text")).thenReturn(download());

        write();

        assertThat(errors).singleElement().asString().contains("student exam 2").doesNotContain("secret text");
        assertThat(directory.resolve("student-exams/7-3-ge3.pdf")).exists();
        assertThat(Files.readAllLines(directory.resolve("student-exams/manifest.csv"))).hasSize(3);
    }

    @Test
    void writeSummaries_aRendererThatIsDown_isNotAskedForEveryStudent() {
        studentExams(50);
        when(pdfService.print(any())).thenThrow(new ServiceUnavailableException("down"));

        write();

        verify(repository, times(3)).findByIdWithExercisesAndStudentParticipationsElseThrow(anyLong());
        assertThat(errors).hasSize(4);
        assertThat(errors.getLast()).contains("remaining 47 student exams");
    }

    @Test
    void writeSummaries_withoutStudentExams_writesNothing() {
        when(repository.findIdsForSummaryArchive(7L)).thenReturn(List.of());

        write();

        assertThat(directory).isEmptyDirectory();
    }

    @Test
    void anInvalidTimeZone_isReportedWithTheNameOfTheProperty() {
        assertThatIllegalArgumentException().isThrownBy(() -> new ExamSummaryArchiveService(repository, pdfService, "Mars/Olympus", 0))
                .withMessageContaining("artemis.exam-pdf.archive-time-zone");
    }
}
