package de.tum.cit.aet.artemis.exercise;

import static de.tum.cit.aet.artemis.exercise.util.ExerciseVersionUtilService.zonedDateTimeBiPredicate;
import static de.tum.cit.aet.artemis.exercise.web.ExerciseWebsocketTopics.EDITOR_SYNCHRONIZATION;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.reset;
import static org.mockito.Mockito.verify;

import java.time.ZonedDateTime;
import java.util.List;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.security.test.context.support.WithMockUser;

import de.tum.cit.aet.artemis.atlas.competency.util.CompetencyUtilService;
import de.tum.cit.aet.artemis.atlas.domain.competency.Competency;
import de.tum.cit.aet.artemis.atlas.test_repository.CompetencyExerciseLinkTestRepository;
import de.tum.cit.aet.artemis.course.domain.Course;
import de.tum.cit.aet.artemis.exercise.domain.ExerciseType;
import de.tum.cit.aet.artemis.exercise.domain.ExerciseVersion;
import de.tum.cit.aet.artemis.exercise.dto.synchronization.ExerciseNewVersionAlertDTO;
import de.tum.cit.aet.artemis.exercise.repository.ExerciseVersionTestRepository;
import de.tum.cit.aet.artemis.exercise.service.ExerciseVersionService;
import de.tum.cit.aet.artemis.exercise.util.ExerciseVersionUtilService;
import de.tum.cit.aet.artemis.shared.base.AbstractSpringIntegrationIndependentBatchTest;
import de.tum.cit.aet.artemis.text.domain.TextExercise;
import de.tum.cit.aet.artemis.text.util.TextExerciseUtilService;

/**
 * Integration tests for exercise versioning on base Exercise operations.
 */
class ExerciseVersionIntegrationTest extends AbstractSpringIntegrationIndependentBatchTest {

    private static final String TEST_PREFIX = "exerciseversion";

    @Autowired
    private TextExerciseUtilService textExerciseUtilService;

    private TextExercise textExercise;

    @Autowired
    private ExerciseVersionService exerciseVersionService;

    @Autowired
    private ExerciseVersionUtilService exerciseVersionUtilService;

    @Autowired
    private ExerciseVersionTestRepository exerciseVersionTestRepository;

    @Autowired
    private CompetencyUtilService competencyUtilService;

    @Autowired
    private CompetencyExerciseLinkTestRepository competencyExerciseLinkTestRepository;

    @BeforeEach
    void initTestCase() {
        userUtilService.addUsers(TEST_PREFIX, 2, 1, 1, 1);
        Course course = textExerciseUtilService.addEnrolledCourseWithOneReleasedTextExercise("Text", TEST_PREFIX);
        textExercise = (TextExercise) course.getExercises().iterator().next();
        exerciseVersionService.createExerciseVersion(textExercise);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void testToggleSecondCorrectionEnabled_createsExerciseVersion() throws Exception {

        ExerciseVersion previousVersion = exerciseVersionUtilService.verifyExerciseVersionCreated(textExercise.getId(), TEST_PREFIX + "instructor1", ExerciseType.TEXT);

        // Act: Toggle second correction enabled
        boolean result = request.putWithResponseBody("/api/exercise/exercises/" + textExercise.getId() + "/toggle-second-correction", null, Boolean.class, HttpStatus.OK);

        // Assert: Verify operation succeeded
        assertThat(result).isTrue();

        // Assert: Verify new exercise version was created
        ExerciseVersion newVersion = exerciseVersionUtilService.verifyExerciseVersionCreated(textExercise.getId(), TEST_PREFIX + "instructor1", ExerciseType.TEXT);

        // Verify that the new version is different from the previous version
        assertThat(newVersion.getId()).isNotEqualTo(previousVersion.getId());
        assertThat(newVersion.getExerciseSnapshot()).usingRecursiveComparison().withEqualsForType(zonedDateTimeBiPredicate, ZonedDateTime.class)
                .isNotEqualTo(previousVersion.getExerciseSnapshot());

    }

    /**
     * Both links have the same weight, so only the id of the competency tells the two versions apart. The other editors need this id to show the change.
     */
    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void replacingACompetency_createsAVersionWithTheIdOfTheNewCompetency() {
        Course course = textExercise.getCourseViaExerciseGroupOrCourseMember();
        Competency previousCompetency = competencyUtilService.createCompetency(course, " 1");
        Competency newCompetency = competencyUtilService.createCompetency(course, " 2");
        competencyUtilService.linkExerciseToCompetency(previousCompetency, textExercise);
        exerciseVersionService.createExerciseVersion(textExercise);
        assertThat(competencyIdsInNewestVersion()).containsExactly(previousCompetency.getId());
        reset(websocketMessagingService);

        competencyExerciseLinkTestRepository.deleteAll(competencyExerciseLinkTestRepository.findByExerciseIdWithCompetency(textExercise.getId()));
        competencyUtilService.linkExerciseToCompetency(newCompetency, textExercise);
        exerciseVersionService.createExerciseVersion(textExercise);

        assertThat(competencyIdsInNewestVersion()).containsExactly(newCompetency.getId());
        var alert = ArgumentCaptor.forClass(ExerciseNewVersionAlertDTO.class);
        verify(websocketMessagingService).sendMessage(eq(EDITOR_SYNCHRONIZATION.at(textExercise.getId())), alert.capture());
        assertThat(alert.getValue().changedFields()).containsExactly("competencyLinks");
    }

    private List<Long> competencyIdsInNewestVersion() {
        ExerciseVersion newestVersion = exerciseVersionTestRepository.findTopByExerciseIdOrderByCreatedDateDesc(textExercise.getId()).orElseThrow();
        return newestVersion.getExerciseSnapshot().competencyLinks().stream().map(link -> link.competencyId().competencyId()).toList();
    }

}
