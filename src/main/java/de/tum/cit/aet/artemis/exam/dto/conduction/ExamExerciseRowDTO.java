package de.tum.cit.aet.artemis.exam.dto.conduction;

import java.time.ZonedDateTime;

import org.jspecify.annotations.Nullable;

import com.fasterxml.jackson.annotation.JsonInclude;

import de.tum.cit.aet.artemis.assessment.domain.AssessmentType;
import de.tum.cit.aet.artemis.exercise.domain.DifficultyLevel;
import de.tum.cit.aet.artemis.exercise.domain.Exercise;
import de.tum.cit.aet.artemis.exercise.domain.ExerciseMode;
import de.tum.cit.aet.artemis.exercise.domain.ExerciseType;
import de.tum.cit.aet.artemis.exercise.domain.IncludedInOverallScore;
import de.tum.cit.aet.artemis.fileupload.domain.FileUploadExercise;
import de.tum.cit.aet.artemis.modeling.domain.DiagramType;
import de.tum.cit.aet.artemis.modeling.domain.ModelingExercise;
import de.tum.cit.aet.artemis.programming.domain.ProgrammingExercise;
import de.tum.cit.aet.artemis.programming.domain.ProgrammingLanguage;
import de.tum.cit.aet.artemis.programming.domain.ProjectType;
import de.tum.cit.aet.artemis.quiz.domain.QuizExercise;
import de.tum.cit.aet.artemis.quiz.domain.QuizMode;

/**
 * The stored values of an exercise of a student exam that {@link ExamExerciseForConductionDTO} contains. It does not contain the exam, the course or the parts of the exercise
 * that students must not see. The values of the other exercise types are null.
 */
@JsonInclude(JsonInclude.Include.NON_EMPTY)
public record ExamExerciseRowDTO(ExerciseType type, long id, String title, String shortName, Double maxPoints, Double bonusPoints, DifficultyLevel difficulty, ExerciseMode mode,
        IncludedInOverallScore includedInOverallScore, String problemStatement, Boolean presentationScoreEnabled, boolean secondCorrectionEnabled,
        boolean allowComplaintsForAutomaticAssessments, boolean visibleToStudents, AssessmentType assessmentType, @Nullable ZonedDateTime dueDate,
        @Nullable ExerciseGroupForConductionDTO exerciseGroup, @Nullable QuizRowDTO quiz, @Nullable ProgrammingRowDTO programming, @Nullable DiagramType diagramType,
        @Nullable String filePattern) {

    @JsonInclude(JsonInclude.Include.NON_EMPTY)
    public record QuizRowDTO(@Nullable Integer duration, @Nullable QuizMode quizMode, @Nullable Boolean randomizeQuestionOrder) {
    }

    @JsonInclude(JsonInclude.Include.NON_EMPTY)
    public record ProgrammingRowDTO(@Nullable Boolean allowOfflineIde, @Nullable Boolean allowOnlineEditor, boolean allowOnlineIde, @Nullable String packageName,
            @Nullable ProgrammingLanguage programmingLanguage, @Nullable String projectKey, @Nullable ProjectType projectType, boolean releaseTestsWithExampleSolution,
            @Nullable Boolean showTestNamesToStudents, @Nullable Boolean staticCodeAnalysisEnabled, boolean testCasesChanged) {
    }

    /**
     * Used by queries for the exercises of an exam, which are never released to students outside of the exam.
     */
    public ExamExerciseRowDTO(Class<? extends Exercise> type, long id, String title, String shortName, Double maxPoints, Double bonusPoints, DifficultyLevel difficulty,
            ExerciseMode mode, IncludedInOverallScore includedInOverallScore, String problemStatement, Boolean presentationScoreEnabled, boolean secondCorrectionEnabled,
            boolean allowComplaintsForAutomaticAssessments, AssessmentType assessmentType, ZonedDateTime dueDate, ExerciseGroupForConductionDTO exerciseGroup, QuizRowDTO quiz,
            ProgrammingRowDTO programming, DiagramType diagramType, String filePattern) {
        this(ExerciseType.getExerciseTypeFromClass(type), id, title, shortName, maxPoints, bonusPoints, difficulty, mode, includedInOverallScore, problemStatement,
                presentationScoreEnabled, secondCorrectionEnabled, allowComplaintsForAutomaticAssessments, false,
                type == ProgrammingExercise.class ? ProgrammingExercise.assessmentTypeOrDefault(assessmentType) : assessmentType, dueDate, exerciseGroup,
                type == QuizExercise.class ? quiz : null, type == ProgrammingExercise.class ? programming : null, diagramType, filePattern);
    }

    /**
     * @param exercise a loaded exercise
     * @return its values
     */
    public static ExamExerciseRowDTO of(Exercise exercise) {
        QuizRowDTO quiz = exercise instanceof QuizExercise quizExercise
                ? new QuizRowDTO(quizExercise.getDuration(), quizExercise.getQuizMode(), quizExercise.isRandomizeQuestionOrder())
                : null;
        ProgrammingRowDTO programming = exercise instanceof ProgrammingExercise programmingExercise
                ? new ProgrammingRowDTO(programmingExercise.isAllowOfflineIde(), programmingExercise.isAllowOnlineEditor(), programmingExercise.isAllowOnlineIde(),
                        programmingExercise.getPackageName(), programmingExercise.getProgrammingLanguage(), programmingExercise.getProjectKey(),
                        programmingExercise.getProjectType(), programmingExercise.isReleaseTestsWithExampleSolution(), programmingExercise.getShowTestNamesToStudents(),
                        programmingExercise.isStaticCodeAnalysisEnabled(), programmingExercise.getTestCasesChanged())
                : null;
        return new ExamExerciseRowDTO(exercise.getExerciseType(), exercise.getId(), exercise.getTitle(), exercise.getShortName(), exercise.getMaxPoints(),
                exercise.getBonusPoints(), exercise.getDifficulty(), exercise.getMode(), exercise.getIncludedInOverallScore(), exercise.getProblemStatement(),
                exercise.getPresentationScoreEnabled(), exercise.getSecondCorrectionEnabled(), exercise.getAllowComplaintsForAutomaticAssessments(), exercise.isVisibleToStudents(),
                exercise.getAssessmentType(), exercise.getDueDate(), ExerciseGroupForConductionDTO.of(exercise.getExerciseGroup()), quiz, programming,
                exercise instanceof ModelingExercise modelingExercise ? modelingExercise.getDiagramType() : null,
                exercise instanceof FileUploadExercise fileUploadExercise ? fileUploadExercise.getFilePattern() : null);
    }
}
