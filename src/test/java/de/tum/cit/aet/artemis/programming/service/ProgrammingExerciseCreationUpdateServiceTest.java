package de.tum.cit.aet.artemis.programming.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import java.util.Optional;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.dao.DataAccessResourceFailureException;

import de.tum.cit.aet.artemis.account.test_repository.UserTestRepository;
import de.tum.cit.aet.artemis.communication.service.conversation.ChannelService;
import de.tum.cit.aet.artemis.core.exception.BadRequestAlertException;
import de.tum.cit.aet.artemis.core.service.ModuleFeatureService;
import de.tum.cit.aet.artemis.course.domain.Course;
import de.tum.cit.aet.artemis.course.repository.CourseConfigurationRepository;
import de.tum.cit.aet.artemis.exercise.repository.PlagiarismDetectionConfigRepository;
import de.tum.cit.aet.artemis.exercise.repository.TeamAssignmentConfigRepository;
import de.tum.cit.aet.artemis.exercise.service.CompetencyExerciseLinkService;
import de.tum.cit.aet.artemis.exercise.service.ExerciseConfigurationService;
import de.tum.cit.aet.artemis.exercise.service.ExerciseService;
import de.tum.cit.aet.artemis.localvc.service.GitService;
import de.tum.cit.aet.artemis.localvc.service.LocalVCRepositoryUri;
import de.tum.cit.aet.artemis.localvc.service.RepositoryVcsAccessTokenService;
import de.tum.cit.aet.artemis.localvc.service.vcs.VersionControlService;
import de.tum.cit.aet.artemis.programming.domain.ProgrammingExercise;
import de.tum.cit.aet.artemis.programming.domain.ProgrammingExerciseBuildConfig;
import de.tum.cit.aet.artemis.programming.domain.ProgrammingLanguage;
import de.tum.cit.aet.artemis.programming.repository.AuxiliaryRepositoryRepository;
import de.tum.cit.aet.artemis.programming.repository.ProgrammingExerciseBuildConfigRepository;
import de.tum.cit.aet.artemis.programming.repository.SolutionProgrammingExerciseParticipationRepository;
import de.tum.cit.aet.artemis.programming.repository.TemplateProgrammingExerciseParticipationRepository;
import de.tum.cit.aet.artemis.programming.test_repository.ProgrammingExerciseTestRepository;

@ExtendWith(MockitoExtension.class)
class ProgrammingExerciseCreationUpdateServiceTest {

    @Mock
    private ModuleFeatureService moduleFeatureService;

    @Mock
    private UserTestRepository userRepository;

    @Mock
    private ProgrammingExerciseTestRepository exercises;

    @Mock
    private VersionControlService vcs;

    private ProgrammingExerciseCreationUpdateService programmingExerciseCreationUpdateService;

    @BeforeEach
    void setUp() {
        programmingExerciseCreationUpdateService = new ProgrammingExerciseCreationUpdateService(mock(ProgrammingExerciseRepositoryService.class),
                mock(ProgrammingExerciseBuildConfigRepository.class), mock(ProgrammingSubmissionService.class), userRepository, mock(ExerciseService.class), exercises,
                mock(ChannelService.class), mock(ProgrammingExerciseTaskService.class), mock(ProgrammingExerciseBuildPlanService.class),
                mock(ProgrammingExerciseCreationScheduleService.class), mock(ProgrammingExerciseAtlasIrisService.class), moduleFeatureService,
                mock(TemplateProgrammingExerciseParticipationRepository.class), mock(SolutionProgrammingExerciseParticipationRepository.class),
                mock(AuxiliaryRepositoryRepository.class), Optional.of(vcs), mock(GitService.class), mock(CompetencyExerciseLinkService.class), Optional.empty(),
                mock(RepositoryVcsAccessTokenService.class), mock(TeamAssignmentConfigRepository.class), mock(PlagiarismDetectionConfigRepository.class),
                mock(ExerciseConfigurationService.class), mock(CourseConfigurationRepository.class));
    }

    @Test
    void createProgrammingExercise_emptyRepositoriesAndHyperionDisabled_throwsBadRequest() {
        var exercise = createExercise(ProgrammingLanguage.JAVA);
        when(moduleFeatureService.isHyperionEnabled()).thenReturn(false);

        assertThatThrownBy(() -> programmingExerciseCreationUpdateService.createProgrammingExercise(exercise, new ProgrammingExerciseBuildConfig(), true))
                .isInstanceOfSatisfying(BadRequestAlertException.class, ex -> {
                    assertThat(ex.getMessage()).isEqualTo("Hyperion is disabled on this server");
                    assertThat(ex.getErrorKey()).isEqualTo("hyperionDisabled");
                });
        verifyNoInteractions(userRepository);
    }

    @Test
    void fileImportUsesTheDestinationTestRepositoryFromItsFirstSave() {
        var course = new Course();
        course.setShortName("course");
        var exercise = createExercise(ProgrammingLanguage.JAVA);
        exercise.setCourse(course);
        exercise.setShortName("copy");
        exercise.setTestRepositoryUri("https://former.example/git/SOURCE/source-tests.git");
        var target = new LocalVCRepositoryUri("https://example.org/git/COURSECOPY/coursecopy-tests.git");
        when(vcs.getCloneRepositoryUri("COURSECOPY", "coursecopy-tests")).thenReturn(target);
        var interrupted = new DataAccessResourceFailureException("Interrupted exercise creation");
        when(exercises.save(exercise)).thenThrow(interrupted);

        assertThatThrownBy(() -> programmingExerciseCreationUpdateService.createProgrammingExercise(exercise, new ProgrammingExerciseBuildConfig(), false, true))
                .isSameAs(interrupted);
        assertThat(exercise.getTestRepositoryUri()).isEqualTo(target.toString());
    }

    @Test
    void createProgrammingExercise_emptyRepositoriesAndUnsupportedLanguage_throwsBadRequest() {
        var exercise = createExercise(ProgrammingLanguage.PYTHON);
        when(moduleFeatureService.isHyperionEnabled()).thenReturn(true);
        assertThatThrownBy(() -> programmingExerciseCreationUpdateService.createProgrammingExercise(exercise, new ProgrammingExerciseBuildConfig(), true))
                .isInstanceOfSatisfying(BadRequestAlertException.class, ex -> {
                    assertThat(ex.getMessage()).isEqualTo("AI generation is only supported for Java");
                    assertThat(ex.getErrorKey()).isEqualTo("aiGenerationUnsupportedLanguage");
                });
        verifyNoInteractions(userRepository);
    }

    @Test
    void createProgrammingExercise_nullExercise_throwsBadRequest() {
        assertThatThrownBy(() -> programmingExerciseCreationUpdateService.createProgrammingExercise(null, new ProgrammingExerciseBuildConfig(), false))
                .isInstanceOfSatisfying(BadRequestAlertException.class, ex -> {
                    assertThat(ex.getMessage()).isEqualTo("ProgrammingExercise must not be null");
                    assertThat(ex.getErrorKey()).isEqualTo("programmingExerciseNull");
                });
        verifyNoInteractions(userRepository);
    }

    @Test
    void createProgrammingExercise_missingBuildConfig_throwsBadRequest() {
        var exercise = new ProgrammingExercise();
        exercise.setProgrammingLanguage(ProgrammingLanguage.JAVA);

        assertThatThrownBy(() -> programmingExerciseCreationUpdateService.createProgrammingExercise(exercise, null, false)).isInstanceOfSatisfying(BadRequestAlertException.class,
                ex -> {
                    assertThat(ex.getMessage()).isEqualTo("ProgrammingExercise build config must not be null");
                    assertThat(ex.getErrorKey()).isEqualTo("buildConfigMissing");
                });
        verifyNoInteractions(userRepository);
    }

    private static ProgrammingExercise createExercise(ProgrammingLanguage language) {
        var exercise = new ProgrammingExercise();
        exercise.setProgrammingLanguage(language);
        return exercise;
    }
}
