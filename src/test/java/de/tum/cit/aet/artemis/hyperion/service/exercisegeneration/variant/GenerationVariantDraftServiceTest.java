package de.tum.cit.aet.artemis.hyperion.service.exercisegeneration.variant;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import java.time.ZoneOffset;
import java.time.ZonedDateTime;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Function;
import java.util.function.Supplier;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import de.tum.cit.aet.artemis.course.domain.Course;
import de.tum.cit.aet.artemis.exam.domain.Exam;
import de.tum.cit.aet.artemis.exam.domain.ExerciseGroup;
import de.tum.cit.aet.artemis.exercise.domain.DifficultyLevel;
import de.tum.cit.aet.artemis.exercise.dto.ExerciseSettingsDTO;
import de.tum.cit.aet.artemis.exercise.dto.TeamAssignmentConfigDTO;
import de.tum.cit.aet.artemis.exercise.service.ExerciseConfigurationService;
import de.tum.cit.aet.artemis.hyperion.dto.VariantGenerationRequestDTO;
import de.tum.cit.aet.artemis.hyperion.service.exercisegeneration.profile.GenerationCapabilityService;
import de.tum.cit.aet.artemis.plagiarism.dto.PlagiarismDetectionConfigDTO;
import de.tum.cit.aet.artemis.programming.domain.ProgrammingExercise;
import de.tum.cit.aet.artemis.programming.domain.ProgrammingExerciseBuildConfig;
import de.tum.cit.aet.artemis.programming.repository.ProgrammingExerciseBuildConfigRepository;
import de.tum.cit.aet.artemis.programming.service.ProgrammingExerciseImportService;
import de.tum.cit.aet.artemis.programming.test_repository.ProgrammingExerciseTestRepository;

@ExtendWith(MockitoExtension.class)
class GenerationVariantDraftServiceTest {

    @Mock
    private ProgrammingExerciseTestRepository exercises;

    @Mock
    private ProgrammingExerciseBuildConfigRepository buildConfigs;

    @Mock
    private ProgrammingExerciseImportService imports;

    @Mock
    private GenerationCapabilityService capabilities;

    @Mock
    private ExerciseConfigurationService configurations;

    @Mock
    private de.tum.cit.aet.artemis.localvc.service.GitService git;

    private GenerationVariantDraftService service;

    private ProgrammingExercise source;

    private final ExerciseSettingsDTO settings = new ExerciseSettingsDTO(new TeamAssignmentConfigDTO(5L, 2, 4), new PlagiarismDetectionConfigDTO(6L, true, false, 14, 77, 33, 55),
            null);

    private final VariantGenerationRequestDTO request = new VariantGenerationRequestDTO(DifficultyLevel.HARD, "Library", null, null, null);

    @BeforeEach
    void setUp() {
        service = new GenerationVariantDraftService(exercises, buildConfigs, imports, capabilities, configurations, git, tools.jackson.databind.json.JsonMapper.builder().build(),
                "main");
        source = new ProgrammingExercise();
        source.setId(1L);
        source.setTitle("Source");
        source.setDifficulty(DifficultyLevel.EASY);
        source.setMaxPoints(10.0);
        var course = new Course();
        course.setId(10L);
        source.setCourse(course);
    }

    private void sourceGraph() {
        when(exercises.findForAuthoringImportById(1L)).thenReturn(Optional.of(source));
    }

    @Test
    void courseDraftIsUnreleasedAndReservedInsideTheMetadataTransactionWithoutCopying() {
        source.setReleaseDate(ZonedDateTime.now().minusDays(2));
        source.setPresentationScoreEnabled(true);
        source.setSecondCorrectionEnabled(true);
        sourceGraph();
        var config = new ProgrammingExerciseBuildConfig();
        when(buildConfigs.getProgrammingExerciseBuildConfigElseThrow(1L)).thenReturn(config);
        AtomicBoolean inTransaction = new AtomicBoolean();
        when(exercises.prepareAuthoringDraft(any())).thenAnswer(invocation -> {
            inTransaction.set(true);
            try {
                return invocation.<Supplier<Object>>getArgument(0).get();
            }
            finally {
                inTransaction.set(false);
            }
        });
        when(configurations.loadConfigurations(source)).thenReturn(settings);
        when(imports.prepareImport(eq(source), eq(config), any(), isNull(), isNull(), eq(settings))).thenAnswer(invocation -> {
            assertThat(inTransaction).isTrue();
            ProgrammingExercise draft = invocation.getArgument(2);
            draft.setId(2L);
            return draft;
        });

        var draft = service.prepare(1L, request, destination -> {
            assertThat(inTransaction).isTrue();
            assertThat(destination.getId()).isEqualTo(2L);
            return destination;
        });

        assertThat(inTransaction).isFalse();
        assertThat(draft.getCourseViaExerciseGroupOrCourseMember()).isSameAs(source.getCourseViaExerciseGroupOrCourseMember());
        assertThat(draft.getReleaseDate()).isAfter(ZonedDateTime.now());
        assertThat(draft.getReleaseDate().getZone()).isEqualTo(ZoneOffset.UTC);
        assertThat(draft.isReleased()).isFalse();
        assertThat(draft.getDifficulty()).isEqualTo(DifficultyLevel.HARD);
        assertThat(source.getDifficulty()).isEqualTo(DifficultyLevel.EASY);
        assertThat(source.getReleaseDate()).isBefore(ZonedDateTime.now());
        assertThat(draft.getMaxPoints()).isEqualTo(source.getMaxPoints());
        assertThat(draft.getPresentationScoreEnabled()).isTrue();
        assertThat(draft.getSecondCorrectionEnabled()).isTrue();
        verify(capabilities).requireSupportedConfiguration(source);
    }

    @Test
    void examConfigurationIsRejectedInsideTheDraftTransaction() {
        var exam = new Exam();
        exam.setId(20L);
        var group = new ExerciseGroup();
        group.setExam(exam);
        source.setCourse(null);
        source.setExerciseGroup(group);
        sourceGraph();
        AtomicBoolean inTransaction = new AtomicBoolean();
        when(exercises.prepareAuthoringDraft(any())).thenAnswer(invocation -> {
            inTransaction.set(true);
            return invocation.<Supplier<Object>>getArgument(0).get();
        });
        doThrow(new IllegalStateException("course exercises only")).when(capabilities).requireSupportedConfiguration(source);

        assertThatThrownBy(() -> service.prepare(1L, request, Function.identity())).hasMessage("course exercises only");

        assertThat(inTransaction).isTrue();
        verifyNoInteractions(imports, buildConfigs);
    }

    @Test
    void remoteCompletionUsesTheExistingImportPathOnlyAfterDestinationExists() {
        sourceGraph();
        var destination = new ProgrammingExercise();
        destination.setId(2L);
        when(exercises.findForCreationById(2L)).thenReturn(Optional.of(destination));

        service.complete(1L, 2L);

        verify(imports).completeImport(source, destination, true, false);
        verifyNoInteractions(buildConfigs, capabilities);
    }

    @Test
    void sourceBaselineRejectsChangedGitHeadsWithoutBlockingOrdinaryEdits() {
        sourceGraph();
        when(buildConfigs.getProgrammingExerciseBuildConfigElseThrow(1L)).thenReturn(new ProgrammingExerciseBuildConfig());
        when(configurations.loadConfigurations(source)).thenReturn(settings);
        when(git.getLastCommitHash(any(), eq("main"))).thenReturn("before");
        var baseline = service.captureSource(1L);
        service.verifySource(1L, baseline);
        when(git.getLastCommitHash(any(), eq("main"))).thenReturn("after");

        assertThatThrownBy(() -> service.verifySource(1L, baseline)).isInstanceOf(de.tum.cit.aet.artemis.core.exception.ConflictException.class);
        verifyNoInteractions(imports);
    }

    @Test
    void sourceBaselineFreezesMetadataAndRejectsAnInterveningEdit() {
        sourceGraph();
        when(buildConfigs.getProgrammingExerciseBuildConfigElseThrow(1L)).thenReturn(new ProgrammingExerciseBuildConfig());
        when(configurations.loadConfigurations(source)).thenReturn(settings);
        when(git.getLastCommitHash(any(), eq("main"))).thenReturn("unchanged");
        var baseline = service.captureSource(1L);
        source.setTitle("Edited by an instructor");

        assertThatThrownBy(() -> service.verifySource(1L, baseline)).isInstanceOf(de.tum.cit.aet.artemis.core.exception.ConflictException.class);
        assertThat(baseline.metadata().title()).isEqualTo("Source");
        verifyNoInteractions(imports);
    }

}
