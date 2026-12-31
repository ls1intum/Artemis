package de.tum.cit.aet.artemis.atlas.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.ZonedDateTime;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.IntStream;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.security.test.context.support.WithMockUser;

import de.tum.cit.aet.artemis.account.domain.User;
import de.tum.cit.aet.artemis.assessment.domain.AssessmentType;
import de.tum.cit.aet.artemis.atlas.domain.LearningObject;
import de.tum.cit.aet.artemis.atlas.domain.competency.Competency;
import de.tum.cit.aet.artemis.atlas.domain.competency.CompetencyExerciseLink;
import de.tum.cit.aet.artemis.atlas.domain.competency.CompetencyLearningObjectLink;
import de.tum.cit.aet.artemis.atlas.dto.CompetencyLearningObjectsDTO;
import de.tum.cit.aet.artemis.course.domain.Course;
import de.tum.cit.aet.artemis.exercise.domain.participation.Participation;
import de.tum.cit.aet.artemis.exercise.participation.util.ParticipationUtilService;
import de.tum.cit.aet.artemis.lecture.domain.TextUnit;
import de.tum.cit.aet.artemis.lecture.repository.LectureUnitRepository;
import de.tum.cit.aet.artemis.lecture.util.LectureUtilService;
import de.tum.cit.aet.artemis.programming.util.ProgrammingExerciseUtilService;
import de.tum.cit.aet.artemis.shared.base.AbstractSpringIntegrationIndependentBatchTest;
import de.tum.cit.aet.artemis.text.util.TextExerciseFactory;

class LearningObjectServiceTest extends AbstractSpringIntegrationIndependentBatchTest {

    private static final String TEST_PREFIX = "learningobjectservice";

    @Autowired
    private LearningObjectService learningObjectService;

    @Autowired
    private LectureUtilService lectureUtilService;

    @Autowired
    private ProgrammingExerciseUtilService programmingExerciseUtilService;

    @Autowired
    private ParticipationUtilService participationUtilService;

    private User student;

    private Course course;

    @Autowired
    private LectureUnitRepository lectureUnitRepository;

    @BeforeEach
    void setup() {
        userUtilService.addUsers(TEST_PREFIX, 1, 0, 0, 0);
        student = userUtilService.getUserByLogin(TEST_PREFIX + "student1");
        course = programmingExerciseUtilService.addEnrolledCourseWithOneProgrammingExercise(TEST_PREFIX);
    }

    @ParameterizedTest
    @ValueSource(ints = { 0, 1, 12, 60 })
    @WithMockUser(username = TEST_PREFIX + "student1")
    void batchProgressRoundsEachExerciseAndKeepsQueryCountBounded(int count) {
        var competency = new Competency();
        competency.setId(1L);
        competency.setCourse(course);
        course.setAccuracyOfScores(1);
        var exercises = exerciseRepository.saveAll(IntStream.range(0, count).mapToObj(index -> {
            var exercise = TextExerciseFactory.generateTextExercise(null, null, null, course);
            exercise.setAssessmentType(index == 1 ? AssessmentType.MANUAL : AssessmentType.SEMI_AUTOMATIC);
            exercise.setMaxPoints(3D);
            return exercise;
        }).toList());
        competency.setExerciseLinks(exercises.stream().map(exercise -> new CompetencyExerciseLink(competency, exercise, 1)).collect(Collectors.toSet()));
        for (int i = 0; i < Math.min(2, count); i++) {
            var participation = participationUtilService.createAndSaveParticipationForExercise(exercises.get(i), student.getLogin());
            participationUtilService.createSubmissionAndResult(participation, 81, false);
        }
        queryInterceptor.startQueryCount();
        var progress = learningObjectService.getExerciseProgress(CompetencyLearningObjectsDTO.of(competency, student), student);

        // Each 2.43 rounds to 2.4 before summing, whereas 4.86 would round to 4.9.
        int scored = Math.min(2, count);
        assertThat(progress.points()).isEqualTo(2.4 * scored);
        assertThat(progress.completedIds()).isEqualTo(exercises.stream().limit(scored).map(exercise -> exercise.getId()).collect(Collectors.toSet()));
        assertThat(queryInterceptor.getQueryCount()).isEqualTo(scored);
    }

    @ParameterizedTest(name = "{displayName} [{index}] {arguments}")
    @ValueSource(booleans = { true, false })
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void testIsCompletedByUserExercise(boolean completed) {
        var optionalExercise = course.getExercises().stream().findFirst();
        assertThat(optionalExercise).isPresent();
        var programmingExercise = optionalExercise.orElseThrow();
        var participation = participationUtilService.createAndSaveParticipationForExercise(programmingExercise, student.getLogin());
        participationUtilService.createSubmissionAndResult(participation, 100, true);
        var latest = participationUtilService.createSubmissionAndResult(participation, 80, false);
        if (!completed) {
            latest.setScore(79.9);
            resultRepository.save(latest);
        }
        queryInterceptor.startQueryCount();

        assertThat(learningObjectService.isCompletedByUser(programmingExercise, student)).isEqualTo(completed);
        assertThat(queryInterceptor.getQueryCount()).isOne();
    }

    @ParameterizedTest(name = "{displayName} [{index}] {arguments}")
    @ValueSource(booleans = { true, false })
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void testIsCompletedByUserManuallyAssessedExercise(boolean completed) {
        var optionalExercise = course.getExercises().stream().findFirst();
        assertThat(optionalExercise).isPresent();
        var programmingExercise = optionalExercise.orElseThrow();
        programmingExercise.setAssessmentType(AssessmentType.MANUAL);
        exerciseRepository.save(programmingExercise);

        if (completed) {
            Participation participation = participationUtilService.createAndSaveParticipationForExercise(programmingExercise, student.getLogin());
            programmingExerciseUtilService.createProgrammingSubmission(participation, false);
        }

        assertThat(learningObjectService.isCompletedByUser(programmingExercise, student)).isEqualTo(completed);
    }

    @ParameterizedTest(name = "{displayName} [{index}] {arguments}")
    @ValueSource(booleans = { true, false })
    void testIsCompletedByUserLectureUnit(boolean completed) {
        var lecture = lectureUtilService.createCourseWithLecture(true);
        var lectureUnit = new TextUnit();
        lectureUnit.setLecture(lecture);
        lectureUnit = lectureUnitRepository.save(lectureUnit);

        if (completed) {
            lectureUtilService.completeLectureUnitForUser(lectureUnit, student);
        }

        assertThat(learningObjectService.isCompletedByUser(lectureUnit, student)).isEqualTo(completed);
    }

    @Test
    void testIsCompletedByUserInvalidLearningObject() {
        LearningObject unexpectedSubclass = new LearningObject() {

            @Override
            public Optional<ZonedDateTime> getCompletionDate(User user) {
                return Optional.empty();
            }

            @Override
            public Long getId() {
                return 0L;
            }

            @Override
            public Set<CompetencyLearningObjectLink> getCompetencyLinks() {
                return Set.of();
            }

            @Override
            public boolean isVisibleToStudents() {
                return false;
            }
        };
        assertThatThrownBy(() -> learningObjectService.isCompletedByUser(unexpectedSubclass, student)).isInstanceOf(IllegalArgumentException.class);
    }
}
