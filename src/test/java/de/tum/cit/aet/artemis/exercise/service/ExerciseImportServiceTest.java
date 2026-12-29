package de.tum.cit.aet.artemis.exercise.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Set;

import org.junit.jupiter.api.Test;

import de.tum.cit.aet.artemis.assessment.domain.AssessmentType;
import de.tum.cit.aet.artemis.assessment.domain.ExampleParticipation;
import de.tum.cit.aet.artemis.assessment.domain.GradingCriterion;
import de.tum.cit.aet.artemis.assessment.domain.TutorParticipation;
import de.tum.cit.aet.artemis.atlas.domain.competency.Competency;
import de.tum.cit.aet.artemis.atlas.domain.competency.CompetencyExerciseLink;
import de.tum.cit.aet.artemis.course.domain.Course;
import de.tum.cit.aet.artemis.exam.domain.Exam;
import de.tum.cit.aet.artemis.exam.domain.ExerciseGroup;
import de.tum.cit.aet.artemis.exercise.domain.DifficultyLevel;
import de.tum.cit.aet.artemis.exercise.domain.Exercise;
import de.tum.cit.aet.artemis.exercise.domain.ExerciseMode;
import de.tum.cit.aet.artemis.exercise.domain.Team;
import de.tum.cit.aet.artemis.exercise.domain.participation.StudentParticipation;
import de.tum.cit.aet.artemis.exercise.dto.ExerciseSettingsDTO;
import de.tum.cit.aet.artemis.exercise.dto.TeamAssignmentConfigDTO;
import de.tum.cit.aet.artemis.exercise.repository.ExerciseDefaultConfigurationsRepository;
import de.tum.cit.aet.artemis.exercise.repository.PlagiarismDetectionConfigRepository;
import de.tum.cit.aet.artemis.exercise.repository.TeamAssignmentConfigRepository;
import de.tum.cit.aet.artemis.plagiarism.domain.PlagiarismCase;
import de.tum.cit.aet.artemis.plagiarism.dto.PlagiarismDetectionConfigDTO;
import de.tum.cit.aet.artemis.text.domain.TextExercise;

/**
 * Focused unit test for the backfill contract of {@link ExerciseImportService#copyExerciseBasis}. This is the exact
 * logic that silently dropped content during bulk import (exam / course-material) before it was fixed: the merge rule
 * must keep the caller's value on {@code newExercise} where present and otherwise take it from {@code sourceExercise}.
 */
class ExerciseImportServiceTest {

    /**
     * Minimal concrete subclass exposing the protected copy helpers. {@code copyExerciseBasis} and
     * {@code prepareNewExerciseForImport} do not use any injected dependency, so passing {@code null} is safe here.
     */
    private static final class TestableExerciseImport extends ExerciseImportService {

        private TestableExerciseImport() {
            super(null, null, null, null, mock(ExerciseConfigurationService.class));
        }

        private void copyBasis(Exercise newExercise, Exercise sourceExercise) {
            copyExerciseBasis(newExercise, sourceExercise, new HashMap<>());
        }
    }

    private static final TeamAssignmentConfigDTO TEAM_SETTINGS = new TeamAssignmentConfigDTO(77L, 2, 4);

    private final TestableExerciseImport service = new TestableExerciseImport();

    private final TeamAssignmentConfigRepository teamAssignmentConfigRepository = mock();

    private final PlagiarismDetectionConfigRepository plagiarismDetectionConfigRepository = mock();

    /** Stores the settings of an imported exercise, which the exercise does not carry by itself. */
    private final ExerciseConfigurationService configurationService = new ExerciseConfigurationService(teamAssignmentConfigRepository, plagiarismDetectionConfigRepository,
            mock(ExerciseDefaultConfigurationsRepository.class));

    private TextExercise sourceWithContent() {
        Course course = new Course();
        TextExercise source = new TextExercise();
        source.setCourse(course);
        source.setTitle("Source title");
        source.setProblemStatement("Source problem statement");
        source.setDifficulty(DifficultyLevel.HARD);
        source.setAssessmentType(AssessmentType.SEMI_AUTOMATIC);
        source.setGradingInstructions("Source grading instructions");
        source.setMaxPoints(7.0);
        source.setBonusPoints(1.0);
        GradingCriterion criterion = new GradingCriterion();
        criterion.setTitle("Source criterion");
        source.setGradingCriteria(new HashSet<>(Set.of(criterion)));
        return source;
    }

    @Test
    void backfillsEveryContentFieldFromSourceWhenNewExerciseIsAnEmptySkeleton() {
        TextExercise source = sourceWithContent();
        // A bulk-import skeleton: only the destination is set, everything else is a fresh default. Bulk callers null the
        // grading criteria to request the deep copy from the source (see ExerciseImportService#copyExerciseBasis).
        TextExercise newExercise = new TextExercise();
        newExercise.setCourse(source.getCourseViaExerciseGroupOrCourseMember());
        newExercise.setGradingCriteria(null);

        service.copyBasis(newExercise, source);

        assertThat(newExercise.getProblemStatement()).isEqualTo("Source problem statement");
        assertThat(newExercise.getDifficulty()).isEqualTo(DifficultyLevel.HARD);
        assertThat(newExercise.getAssessmentType()).isEqualTo(AssessmentType.SEMI_AUTOMATIC);
        assertThat(newExercise.getGradingInstructions()).isEqualTo("Source grading instructions");
        // Grading criteria must be deep-copied from the source, not left as the skeleton's empty set (regression guard).
        assertThat(newExercise.getGradingCriteria()).hasSize(1);
        assertThat(newExercise.getGradingCriteria().iterator().next().getTitle()).isEqualTo("Source criterion");
        assertThat(newExercise.getGradingCriteria().iterator().next()).isNotSameAs(source.getGradingCriteria().iterator().next());
    }

    @Test
    void keepsTheCallersOwnValuesAndBackfillsOnlyTheGaps() {
        TextExercise source = sourceWithContent();
        // A standalone import: the caller (edited body) already carries its own values, which must win over the source.
        TextExercise newExercise = new TextExercise();
        newExercise.setCourse(source.getCourseViaExerciseGroupOrCourseMember());
        newExercise.setProblemStatement("Edited problem statement");
        newExercise.setDifficulty(DifficultyLevel.EASY);
        // assessmentType and gradingInstructions are left unset, so they must be backfilled from the source.

        service.copyBasis(newExercise, source);

        assertThat(newExercise.getProblemStatement()).isEqualTo("Edited problem statement");
        assertThat(newExercise.getDifficulty()).isEqualTo(DifficultyLevel.EASY);
        assertThat(newExercise.getAssessmentType()).isEqualTo(AssessmentType.SEMI_AUTOMATIC);
        assertThat(newExercise.getGradingInstructions()).isEqualTo("Source grading instructions");
    }

    @Test
    void reusesTheResolvedExamCourseWhenTheMergeReturnsOnlyAGroupReference() {
        var course = new Course();
        var exam = new Exam();
        exam.setCourse(course);
        var group = new ExerciseGroup();
        group.setId(42L);
        group.setExam(exam);
        var firstSave = new TextExercise();
        firstSave.setExerciseGroup(group);

        var merged = new TextExercise();
        var groupReference = new ExerciseGroup();
        groupReference.setId(group.getId());
        merged.setExerciseGroup(groupReference);

        service.restoreAfterCompetencyLinkMerge(firstSave, merged);

        assertThat(merged.getCourseViaExerciseGroupOrCourseMember()).isSameAs(course);
    }

    @Test
    void preservesCompetencyLinkProvenanceWhenRebindingLinksToTheImportedExercise() {
        TextExercise source = sourceWithContent();
        TextExercise newExercise = new TextExercise();
        newExercise.setCourse(source.getCourseViaExerciseGroupOrCourseMember());
        CompetencyExerciseLink link = new CompetencyExerciseLink(new Competency(), newExercise, 0.5);
        link.setGeneratedByAi(true);
        newExercise.setCompetencyLinks(new HashSet<>(Set.of(link)));

        service.copyBasis(newExercise, source);

        assertThat(newExercise.getCompetencyLinks()).singleElement().satisfies(copiedLink -> {
            assertThat(copiedLink.getExercise()).isSameAs(newExercise);
            assertThat(copiedLink.isGeneratedByAi()).isTrue();
        });
    }

    @Test
    void keepsAnEmptyGradingCriteriaCollectionTheCallerOwns() {
        TextExercise source = sourceWithContent();
        // A standalone import whose form had every grading criterion deleted: the caller's (initialized) empty collection
        // must win, otherwise the deleted criteria silently reappear on the imported exercise.
        TextExercise newExercise = new TextExercise();
        newExercise.setCourse(source.getCourseViaExerciseGroupOrCourseMember());
        newExercise.setGradingCriteria(new HashSet<>());

        service.copyBasis(newExercise, source);

        assertThat(newExercise.getGradingCriteria()).isEmpty();
    }

    @Test
    void appliesTheTeamSettingsOnlyToATeamCourseExercise() {
        // A client-supplied body may carry team settings that must not be stored for an individual exercise.
        TextExercise individualExercise = exerciseWithId(21L);
        individualExercise.setMode(ExerciseMode.INDIVIDUAL);

        configurationService.initializeImport(individualExercise, exerciseWithId(11L), new ExerciseSettingsDTO(TEAM_SETTINGS, null, null));

        verify(teamAssignmentConfigRepository).applyTo(21L, null);

        // The same holds for an exam exercise, which is always individual.
        TextExercise examExercise = exerciseWithId(22L);
        examExercise.setExerciseGroup(new ExerciseGroup());
        examExercise.setMode(ExerciseMode.TEAM);

        service.copyBasis(examExercise, sourceWithContent());
        configurationService.initializeImport(examExercise, exerciseWithId(11L), new ExerciseSettingsDTO(TEAM_SETTINGS, null, null));

        assertThat(examExercise.getMode()).isEqualTo(ExerciseMode.INDIVIDUAL);
        verify(teamAssignmentConfigRepository).applyTo(22L, null);
    }

    @Test
    void appliesTheRequestedTeamSettingsToATeamCourseExercise() {
        TextExercise newExercise = exerciseWithId(21L);
        newExercise.setMode(ExerciseMode.TEAM);

        configurationService.initializeImport(newExercise, exerciseWithId(11L), new ExerciseSettingsDTO(TEAM_SETTINGS, null, null));

        verify(teamAssignmentConfigRepository).applyTo(21L, TEAM_SETTINGS);
    }

    @Test
    void takesThePlagiarismDetectionSettingsOfTheSourceWhenTheCallerCarriesNone() {
        var sourceSettings = new PlagiarismDetectionConfigDTO(500L, false, false, 7, 66, 0, 77);
        when(plagiarismDetectionConfigRepository.loadFor(11L)).thenReturn(sourceSettings);

        configurationService.initializeImport(exerciseWithId(21L), exerciseWithId(11L), ExerciseSettingsDTO.NONE);

        verify(plagiarismDetectionConfigRepository).applyTo(21L, sourceSettings);
        verify(plagiarismDetectionConfigRepository, never().description("the source's settings are left alone")).applyTo(eq(11L), any());
    }

    @Test
    void appliesTheCallersOwnPlagiarismDetectionSettingsInsteadOfTheSourcesOnes() {
        when(plagiarismDetectionConfigRepository.loadFor(11L)).thenReturn(new PlagiarismDetectionConfigDTO(500L, false, false, 7, 66, 0, 77));
        var callerSettings = new PlagiarismDetectionConfigDTO(null, false, false, 7, 31, 0, 50);

        configurationService.initializeImport(exerciseWithId(21L), exerciseWithId(11L), new ExerciseSettingsDTO(null, callerSettings, null));

        verify(plagiarismDetectionConfigRepository).applyTo(21L, callerSettings);
    }

    @Test
    void keepsTheDefaultPlagiarismDetectionSettingsWhenNeitherSideHasAny() {
        configurationService.initializeImport(exerciseWithId(21L), exerciseWithId(11L), ExerciseSettingsDTO.NONE);

        verify(plagiarismDetectionConfigRepository).applyTo(21L, null);
    }

    private static TextExercise exerciseWithId(long id) {
        TextExercise exercise = new TextExercise();
        exercise.setId(id);
        return exercise;
    }

    @Test
    void prepareNewExerciseForImportClearsIdAndParticipationState() {
        TextExercise newExercise = new TextExercise();
        newExercise.setId(42L);
        // Pre-populate every collection the helper has to reset, so the assertions below cannot pass vacuously on the
        // empty collections a fresh entity already carries.
        newExercise.setStudentParticipations(new HashSet<>(Set.of(new StudentParticipation())));
        newExercise.setTutorParticipations(new HashSet<>(Set.of(new TutorParticipation())));
        newExercise.setExampleParticipations(new HashSet<>(Set.of(new ExampleParticipation())));
        newExercise.setPlagiarismCases(new HashSet<>(Set.of(new PlagiarismCase())));
        newExercise.setTeams(new HashSet<>(Set.of(new Team())));

        ExerciseImportService.prepareNewExerciseForImport(newExercise);

        assertThat(newExercise.getId()).isNull();
        assertThat(newExercise.getStudentParticipations()).isEmpty();
        assertThat(newExercise.getTutorParticipations()).isEmpty();
        assertThat(newExercise.getExampleParticipations()).isEmpty();
        assertThat(newExercise.getPlagiarismCases()).isEmpty();
        // teams has orphanRemoval enabled, so a carried-over team would fail to persist under the new owner.
        assertThat(newExercise.getTeams()).isEmpty();
    }

    @Test
    void keepsTheEditableFlagsTheCallerSubmitted() {
        TextExercise source = sourceWithContent();
        source.setSecondCorrectionEnabled(false);
        // The standalone import form owns these fields; develop reset them to the entity defaults because the new exercise
        // was built from scratch. They must survive the backfill unchanged.
        TextExercise newExercise = new TextExercise();
        newExercise.setCourse(source.getCourseViaExerciseGroupOrCourseMember());
        newExercise.setSecondCorrectionEnabled(true);
        newExercise.setAllowComplaintsForAutomaticAssessments(true);

        service.copyBasis(newExercise, source);

        assertThat(newExercise.getSecondCorrectionEnabled()).isTrue();
        assertThat(newExercise.getAllowComplaintsForAutomaticAssessments()).isTrue();
    }
}
