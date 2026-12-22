package de.tum.cit.aet.artemis.exam.service.summary;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;
import java.util.List;
import java.util.function.UnaryOperator;

import org.junit.jupiter.api.Test;

import tools.jackson.databind.json.JsonMapper;

import de.tum.cit.aet.artemis.assessment.domain.ComplaintType;
import de.tum.cit.aet.artemis.exam.domain.ExamMode;
import de.tum.cit.aet.artemis.exam.domain.ExamSummaryFeedbackKind;
import de.tum.cit.aet.artemis.exam.domain.ExamSummaryNotice;
import de.tum.cit.aet.artemis.exam.domain.ExamSummaryViewProfile;
import de.tum.cit.aet.artemis.exam.dto.summary.pdf.ExamSummaryDocumentDTO;
import de.tum.cit.aet.artemis.exam.dto.summary.pdf.ExamSummaryDocumentDTO.ComplaintSummaryDTO;
import de.tum.cit.aet.artemis.exam.dto.summary.pdf.ExamSummaryDocumentDTO.ExamInfoDTO;
import de.tum.cit.aet.artemis.exam.dto.summary.pdf.ExamSummaryDocumentDTO.ExerciseSummaryDTO;
import de.tum.cit.aet.artemis.exam.dto.summary.pdf.ExamSummaryDocumentDTO.FeedbackSummaryDTO;
import de.tum.cit.aet.artemis.exam.dto.summary.pdf.ExamSummaryDocumentDTO.MetaDTO;
import de.tum.cit.aet.artemis.exam.dto.summary.pdf.ExamSummaryDocumentDTO.StudentInfoDTO;
import de.tum.cit.aet.artemis.exam.dto.summary.pdf.ExamSummaryDocumentDTO.TextSubmissionDetailsDTO;
import de.tum.cit.aet.artemis.exercise.domain.ExerciseType;

/**
 * The content hash is the integrity feature of the server-rendered exam summary: it must not change when the same persisted state is rendered again, and it must change with
 * every content a reader could rely on.
 */
class ExamSummaryHasherTest {

    private static final Instant GENERATED_AT = Instant.parse("2026-12-19T10:00:00Z");

    private final ExamSummaryHasher hasher = new ExamSummaryHasher(JsonMapper.builder().build());

    private static ExamSummaryDocumentDTO document() {
        var meta = new MetaDTO(GENERATED_AT, "1", "en", "Europe/Berlin", ExamSummaryViewProfile.STUDENT);
        var exam = new ExamInfoDTO(1L, 2L, "Final exam", "IN2000", "Introduction to Informatics", "Prof. Example", ExamMode.REAL, Instant.parse("2026-12-01T08:00:00Z"),
                Instant.parse("2026-12-01T10:00:00Z"), 7200, 180, null, null, 3);
        var student = new StudentInfoDTO(3L, "Ada Lovelace", "ada", "01234567", false, true, 7200, Instant.parse("2026-12-01T08:01:00Z"), Instant.parse("2026-12-01T09:59:00Z"));
        var feedback = new FeedbackSummaryDTO(ExamSummaryFeedbackKind.REVIEW, "Clarity", "Well explained", 2.0, null, true, null, null, null);
        var exercise = new ExerciseSummaryDTO(4L, 1, "Group A", "Essay", ExerciseType.TEXT, null, 10.0, 0.0, false, "Write an essay", 8.0, 80.0,
                Instant.parse("2026-12-10T12:00:00Z"), List.of(feedback), null, new TextSubmissionDetailsDTO("Some text", "ENGLISH", 2, 9, List.of(), null), null);
        return new ExamSummaryDocumentDTO(meta, exam, student, List.of(ExamSummaryNotice.INSTRUCTOR_COPY), null, List.of(exercise));
    }

    private String hashOf(UnaryOperator<ExamSummaryDocumentDTO> change) {
        return hasher.contentHash(change.apply(document()));
    }

    @Test
    void contentHash_samePersistedState_sameHash() {
        assertThat(hasher.contentHash(document())).isEqualTo(hasher.contentHash(document())).matches("[0-9a-f]{64}");
    }

    @Test
    void contentHash_generationTimeLanguageAndZone_areNotPartOfTheContent() {
        String original = hasher.contentHash(document());

        String regenerated = hashOf(doc -> new ExamSummaryDocumentDTO(new MetaDTO(GENERATED_AT.plusSeconds(3600), "1", "de", "UTC", doc.meta().viewProfile()), doc.exam(),
                doc.student(), doc.notices(), doc.result(), doc.exercises()));

        assertThat(regenerated).isEqualTo(original);
    }

    @Test
    void contentHash_rendererVersionAndViewProfile_arePartOfTheContent() {
        String original = hasher.contentHash(document());

        String otherVersion = hashOf(doc -> new ExamSummaryDocumentDTO(new MetaDTO(GENERATED_AT, "2", "en", "Europe/Berlin", doc.meta().viewProfile()), doc.exam(), doc.student(),
                doc.notices(), doc.result(), doc.exercises()));
        String otherProfile = hashOf(doc -> new ExamSummaryDocumentDTO(new MetaDTO(GENERATED_AT, "1", "en", "Europe/Berlin", ExamSummaryViewProfile.INSTRUCTOR), doc.exam(),
                doc.student(), doc.notices(), doc.result(), doc.exercises()));

        assertThat(otherVersion).isNotEqualTo(original);
        assertThat(otherProfile).isNotEqualTo(original).isNotEqualTo(otherVersion);
    }

    @Test
    void contentHash_changedScore_changesHash() {
        String original = hasher.contentHash(document());

        String changed = hashOf(doc -> withExercise(doc,
                exercise -> new ExerciseSummaryDTO(exercise.exerciseId(), exercise.position(), exercise.groupTitle(), exercise.title(), exercise.type(), exercise.difficulty(),
                        exercise.maxPoints(), exercise.bonusPoints(), exercise.notSubmitted(), exercise.problemStatement(), 9.0, 90.0, exercise.resultCompletedAt(),
                        exercise.feedback(), null, exercise.submission(), exercise.complaint())));

        assertThat(changed).isNotEqualTo(original);
    }

    @Test
    void contentHash_changedFeedbackText_changesHash() {
        String original = hasher.contentHash(document());

        String changed = hashOf(doc -> withExercise(doc,
                exercise -> new ExerciseSummaryDTO(exercise.exerciseId(), exercise.position(), exercise.groupTitle(), exercise.title(), exercise.type(), exercise.difficulty(),
                        exercise.maxPoints(), exercise.bonusPoints(), exercise.notSubmitted(), exercise.problemStatement(), exercise.achievedPoints(), exercise.percentage(),
                        exercise.resultCompletedAt(),
                        List.of(new FeedbackSummaryDTO(ExamSummaryFeedbackKind.REVIEW, "Clarity", "Poorly explained", 2.0, null, true, null, null, null)), null,
                        exercise.submission(), exercise.complaint())));

        assertThat(changed).isNotEqualTo(original);
    }

    @Test
    void contentHash_aComplaintResponse_changesHash() {
        String original = hasher.contentHash(document());

        String changed = hashOf(doc -> withExercise(doc,
                exercise -> new ExerciseSummaryDTO(exercise.exerciseId(), exercise.position(), exercise.groupTitle(), exercise.title(), exercise.type(), exercise.difficulty(),
                        exercise.maxPoints(), exercise.bonusPoints(), exercise.notSubmitted(), exercise.problemStatement(), exercise.achievedPoints(), exercise.percentage(),
                        exercise.resultCompletedAt(), exercise.feedback(), null, exercise.submission(), new ComplaintSummaryDTO(ComplaintType.COMPLAINT,
                                Instant.parse("2026-12-11T09:00:00Z"), "Please check task 2", true, "Accepted", Instant.parse("2026-12-12T09:00:00Z")))));

        assertThat(changed).isNotEqualTo(original);
    }

    @Test
    void contentHash_changedSubmissionText_changesHash() {
        String original = hasher.contentHash(document());

        String changed = hashOf(doc -> withExercise(doc,
                exercise -> new ExerciseSummaryDTO(exercise.exerciseId(), exercise.position(), exercise.groupTitle(), exercise.title(), exercise.type(), exercise.difficulty(),
                        exercise.maxPoints(), exercise.bonusPoints(), exercise.notSubmitted(), exercise.problemStatement(), exercise.achievedPoints(), exercise.percentage(),
                        exercise.resultCompletedAt(), exercise.feedback(), null, new TextSubmissionDetailsDTO("Some other text", "ENGLISH", 3, 15, List.of(), null),
                        exercise.complaint())));

        assertThat(changed).isNotEqualTo(original);
    }

    private static ExamSummaryDocumentDTO withExercise(ExamSummaryDocumentDTO doc, UnaryOperator<ExerciseSummaryDTO> change) {
        return new ExamSummaryDocumentDTO(doc.meta(), doc.exam(), doc.student(), doc.notices(), doc.result(), List.of(change.apply(doc.exercises().getFirst())));
    }
}
