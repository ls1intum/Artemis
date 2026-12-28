package de.tum.cit.aet.artemis.plagiarism;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.ZonedDateTime;
import java.util.List;
import java.util.Set;

import org.junit.jupiter.api.Test;

import de.tum.cit.aet.artemis.course.domain.Course;
import de.tum.cit.aet.artemis.exam.domain.Exam;
import de.tum.cit.aet.artemis.exam.domain.ExerciseGroup;
import de.tum.cit.aet.artemis.exercise.domain.ExerciseType;
import de.tum.cit.aet.artemis.plagiarism.domain.PlagiarismComparison;
import de.tum.cit.aet.artemis.plagiarism.domain.PlagiarismDetectionConfig;
import de.tum.cit.aet.artemis.plagiarism.domain.PlagiarismMatch;
import de.tum.cit.aet.artemis.plagiarism.domain.PlagiarismStatus;
import de.tum.cit.aet.artemis.plagiarism.domain.PlagiarismSubmission;
import de.tum.cit.aet.artemis.plagiarism.domain.PlagiarismSubmissionElement;
import de.tum.cit.aet.artemis.plagiarism.dto.PlagiarismCaseDetailDTO;
import de.tum.cit.aet.artemis.plagiarism.dto.PlagiarismCaseExerciseDTO;
import de.tum.cit.aet.artemis.plagiarism.dto.PlagiarismCaseOverviewDTO;
import de.tum.cit.aet.artemis.plagiarism.dto.PlagiarismComparisonDTO;
import de.tum.cit.aet.artemis.plagiarism.dto.PlagiarismDetectionConfigDTO;
import de.tum.cit.aet.artemis.plagiarism.dto.PlagiarismSubmissionElementDTO;
import de.tum.cit.aet.artemis.text.domain.TextExercise;

/**
 * The DTOs are what the client receives instead of the entities, so a field they lose or mix up is lost or mixed up for the client.
 */
class PlagiarismDtoMappingTest {

    private static PlagiarismSubmission submission(long submissionId, String login) {
        var submission = new PlagiarismSubmission();
        submission.setSubmissionId(submissionId);
        submission.setStudentLogin(login);
        submission.setSize(12);
        submission.setScore(80.0);
        return submission;
    }

    @Test
    void comparisonKeepsItsSidesItsMatchesAndItsSimilarity() {
        var comparison = new PlagiarismComparison();
        comparison.setId(5L);
        comparison.setSimilarity(73.5);
        comparison.setStatus(PlagiarismStatus.CONFIRMED);
        comparison.setSubmissionA(submission(1L, "student1"));
        comparison.setSubmissionB(submission(2L, "student2"));
        var match = new PlagiarismMatch();
        match.setStartA(1);
        match.setStartB(2);
        match.setLength(3);
        comparison.setMatches(Set.of(match));

        var dto = PlagiarismComparisonDTO.fromComparison(comparison);

        assertThat(dto.id()).isEqualTo(5L);
        assertThat(dto.similarity()).isEqualTo(73.5);
        assertThat(dto.status()).isEqualTo(PlagiarismStatus.CONFIRMED);
        assertThat(dto.submissionA().submissionId()).isEqualTo(1L);
        assertThat(dto.submissionA().studentLogin()).isEqualTo("student1");
        assertThat(dto.submissionB().submissionId()).isEqualTo(2L);
        assertThat(dto.submissionB().studentLogin()).isEqualTo("student2");
        assertThat(dto.submissionA().size()).isEqualTo(12);
        assertThat(dto.submissionA().score()).isEqualTo(80.0);
        assertThat(dto.matches()).singleElement().satisfies(matchDto -> {
            assertThat(matchDto.startA()).isEqualTo(1);
            assertThat(matchDto.startB()).isEqualTo(2);
            assertThat(matchDto.length()).isEqualTo(3);
        });
    }

    @Test
    void comparisonWithoutSubmissionsOrMatchesHasNoSidesAndNoMatches() {
        var comparison = new PlagiarismComparison();
        comparison.setMatches(null);

        var dto = PlagiarismComparisonDTO.fromComparison(comparison);

        assertThat(dto.submissionA()).isNull();
        assertThat(dto.submissionB()).isNull();
        assertThat(dto.matches()).isNull();
    }

    @Test
    void submissionKeepsItsElementsInOrder() {
        var submission = submission(1L, "student1");
        var first = new PlagiarismSubmissionElement();
        first.setLine(1);
        first.setColumn(2);
        first.setFile("src/Main.java");
        first.setEndLine(3);
        first.setEndColumn(4);
        var second = new PlagiarismSubmissionElement();
        second.setLine(5);
        submission.setElements(List.of(first, second));
        var comparison = new PlagiarismComparison();

        var dto = PlagiarismComparisonDTO.fromComparison(comparison, submission, null);

        assertThat(dto.submissionA().elements()).extracting(PlagiarismSubmissionElementDTO::line).containsExactly(1, 5);
        assertThat(dto.submissionA().elements().getFirst()).satisfies(element -> {
            assertThat(element.column()).isEqualTo(2);
            assertThat(element.file()).isEqualTo("src/Main.java");
            assertThat(element.endLine()).isEqualTo(3);
            assertThat(element.endColumn()).isEqualTo(4);
        });
        assertThat(dto.submissionB()).isNull();
    }

    @Test
    void detectionConfigSurvivesTheRoundTripThroughItsDto() {
        var config = new PlagiarismDetectionConfig();
        config.setId(9L);
        config.setContinuousPlagiarismControlEnabled(true);
        config.setContinuousPlagiarismControlPostDueDateChecksEnabled(true);
        config.setContinuousPlagiarismControlPlagiarismCaseStudentResponsePeriod(11);
        config.setSimilarityThreshold(55);
        config.setMinimumScore(33);
        config.setMinimumSize(44);

        var dto = PlagiarismDetectionConfigDTO.of(config);
        var copy = dto.withoutId().toEntity();

        assertThat(dto.id()).isEqualTo(9L);
        assertThat(dto.withoutId().id()).isNull();
        assertThat(copy.getId()).isNull();
        assertThat(copy.isContinuousPlagiarismControlEnabled()).isTrue();
        assertThat(copy.isContinuousPlagiarismControlPostDueDateChecksEnabled()).isTrue();
        assertThat(copy.getContinuousPlagiarismControlPlagiarismCaseStudentResponsePeriod()).isEqualTo(11);
        assertThat(copy.getSimilarityThreshold()).isEqualTo(55);
        assertThat(copy.getMinimumScore()).isEqualTo(33);
        assertThat(copy.getMinimumSize()).isEqualTo(44);
        assertThat(PlagiarismDetectionConfigDTO.of(null)).isNull();
    }

    @Test
    void exerciseOfACourseCarriesTheCourseAndTheResponsePeriod() {
        var course = new Course();
        course.setId(3L);
        course.setTitle("Course");
        var exercise = new TextExercise();
        exercise.setId(4L);
        exercise.setTitle("Essay");
        exercise.setShortName("essay");
        exercise.setCourse(course);
        var config = new PlagiarismDetectionConfig();
        config.setContinuousPlagiarismControlPlagiarismCaseStudentResponsePeriod(14);
        exercise.setPlagiarismDetectionConfig(config);

        var dto = PlagiarismCaseExerciseDTO.fromExercise(exercise);

        assertThat(dto.id()).isEqualTo(4L);
        assertThat(dto.title()).isEqualTo("Essay");
        assertThat(dto.shortName()).isEqualTo("essay");
        assertThat(dto.type()).isEqualTo(ExerciseType.TEXT);
        assertThat(dto.courseId()).isEqualTo(3L);
        assertThat(dto.courseTitle()).isEqualTo("Course");
        assertThat(dto.examId()).isNull();
        assertThat(dto.examTitle()).isNull();
        assertThat(dto.continuousPlagiarismControlPlagiarismCaseStudentResponsePeriod()).isEqualTo(14);
    }

    @Test
    void exerciseOfAnExamCarriesTheExamAndItsCourse() {
        var course = new Course();
        course.setId(3L);
        var exam = new Exam();
        exam.setId(6L);
        exam.setTitle("Final exam");
        exam.setCourse(course);
        var exerciseGroup = new ExerciseGroup();
        exerciseGroup.setExam(exam);
        var exercise = new TextExercise();
        exercise.setExerciseGroup(exerciseGroup);

        var dto = PlagiarismCaseExerciseDTO.fromExercise(exercise);

        assertThat(dto.courseId()).isEqualTo(3L);
        assertThat(dto.examId()).isEqualTo(6L);
        assertThat(dto.examTitle()).isEqualTo("Final exam");
        assertThat(dto.continuousPlagiarismControlPlagiarismCaseStudentResponsePeriod()).as("no configuration, no response period").isNull();
    }

    @Test
    void detailJoinsTheNamesItHasAndCapsTheSubmissionCountAtTheIntegerRange() {
        var withBothNames = new PlagiarismCaseDetailDTO(1L, null, 2L, "student", "Ada", "Lovelace", 7L, null, null, null, null, null, null, null, Integer.MAX_VALUE + 1L, false,
                null, 0);
        var withFirstNameOnly = new PlagiarismCaseDetailDTO(1L, null, 2L, "student", "Ada", "", null, null, null, null, null, null, null, null, 2L, false, null, 0);
        var withoutNames = new PlagiarismCaseDetailDTO(1L, null, 2L, "student", null, null, null, null, null, null, null, null, null, null, 2L, false, null, 0);

        assertThat(withBothNames.student().name()).isEqualTo("Ada Lovelace");
        assertThat(withBothNames.post().id()).isEqualTo(7L);
        assertThat(withBothNames.plagiarismSubmissionCount()).isEqualTo(Integer.MAX_VALUE);
        assertThat(withBothNames.verdictBy()).as("no verdict yet").isNull();
        assertThat(withFirstNameOnly.student().name()).isEqualTo("Ada");
        assertThat(withFirstNameOnly.post()).as("not communicated yet").isNull();
        assertThat(withFirstNameOnly.plagiarismSubmissionCount()).isEqualTo(2);
        assertThat(withoutNames.student().name()).isNull();
    }

    @Test
    void overviewKeepsThePostAndCapsTheSubmissionCountAtTheIntegerRange() {
        var postCreationDate = ZonedDateTime.now();
        var communicated = new PlagiarismCaseOverviewDTO(1L, null, 2L, "student", "Ada", "Lovelace", 7L, postCreationDate, true, null, null, null, null, null, null,
                Integer.MAX_VALUE + 1L, true);
        var notCommunicated = new PlagiarismCaseOverviewDTO(1L, null, null, null, null, null, null, null, false, null, null, null, null, null, null, 2L, false);

        assertThat(communicated.post().id()).isEqualTo(7L);
        assertThat(communicated.post().creationDate()).isEqualTo(postCreationDate);
        assertThat(communicated.plagiarismSubmissionCount()).isEqualTo(Integer.MAX_VALUE);
        assertThat(communicated.hasStudentAnswer()).isTrue();
        assertThat(communicated.createdByContinuousPlagiarismControl()).isTrue();
        assertThat(notCommunicated.post()).isNull();
        assertThat(notCommunicated.student()).isNull();
        assertThat(notCommunicated.plagiarismSubmissionCount()).isEqualTo(2);
    }
}
