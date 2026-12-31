package de.tum.cit.aet.artemis.exercise.dto;

import java.time.ZonedDateTime;
import java.util.Objects;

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
import de.tum.cit.aet.artemis.text.domain.TextExercise;

/**
 * The stored values of an exercise of any type, without its associations. The exercise responses are built from it, no matter whether the exercise was read by a query or was
 * already loaded to change it.
 *
 * @param programming                the values of a programming exercise, null for other types
 * @param quiz                       the values of a quiz exercise, null for other types
 * @param exampleSolution            the example solution of a text or file upload exercise
 * @param filePattern                the accepted file pattern of a file upload exercise
 * @param diagramType                the diagram type of a modeling exercise
 * @param exampleSolutionModel       the example solution model of a modeling exercise
 * @param exampleSolutionExplanation the example solution explanation of a modeling exercise
 */
@JsonInclude(JsonInclude.Include.NON_EMPTY)
public record ExerciseFieldsDTO(Long id, ExerciseType type, @Nullable String title, @Nullable String shortName, @Nullable String problemStatement,
        @Nullable String gradingInstructions, @Nullable ZonedDateTime releaseDate, @Nullable ZonedDateTime startDate, @Nullable ZonedDateTime dueDate,
        @Nullable ZonedDateTime assessmentDueDate, @Nullable ZonedDateTime exampleSolutionPublicationDate, @Nullable Double maxPoints, @Nullable Double bonusPoints,
        @Nullable AssessmentType assessmentType, @Nullable DifficultyLevel difficulty, @Nullable ExerciseMode mode, @Nullable IncludedInOverallScore includedInOverallScore,
        boolean allowComplaintsForAutomaticAssessments, @Nullable Boolean presentationScoreEnabled, boolean secondCorrectionEnabled, @Nullable ProgrammingFieldsDTO programming,
        @Nullable QuizFieldsDTO quiz, @Nullable String exampleSolution, @Nullable String filePattern, @Nullable DiagramType diagramType, @Nullable String exampleSolutionModel,
        @Nullable String exampleSolutionExplanation) {

    /** The values only a programming exercise has. */
    @JsonInclude(JsonInclude.Include.NON_EMPTY)
    public record ProgrammingFieldsDTO(@Nullable Boolean allowOnlineEditor, @Nullable Boolean allowOfflineIde, @Nullable Boolean allowOnlineIde,
            @Nullable Boolean staticCodeAnalysisEnabled, @Nullable Integer maxStaticCodeAnalysisPenalty, @Nullable Boolean showTestNamesToStudents,
            @Nullable ZonedDateTime buildAndTestStudentSubmissionsAfterDueDate, @Nullable Boolean releaseTestsWithExampleSolution,
            @Nullable ProgrammingLanguage programmingLanguage, @Nullable ProjectType projectType, @Nullable String packageName, @Nullable String projectKey,
            @Nullable String testRepositoryUri, boolean testCasesChanged) {

        private static ProgrammingFieldsDTO of(ProgrammingExercise exercise) {
            return new ProgrammingFieldsDTO(exercise.isAllowOnlineEditor(), exercise.isAllowOfflineIde(), exercise.isAllowOnlineIde(), exercise.isStaticCodeAnalysisEnabled(),
                    exercise.getMaxStaticCodeAnalysisPenalty(), exercise.getShowTestNamesToStudents(), exercise.getBuildAndTestStudentSubmissionsAfterDueDate(),
                    exercise.isReleaseTestsWithExampleSolution(), exercise.getProgrammingLanguage(), exercise.getProjectType(), exercise.getPackageName(), exercise.getProjectKey(),
                    exercise.getTestRepositoryUri(), exercise.getTestCasesChanged());
        }

        private ProgrammingFieldsDTO withoutTestRepositoryUri() {
            return new ProgrammingFieldsDTO(allowOnlineEditor, allowOfflineIde, allowOnlineIde, staticCodeAnalysisEnabled, maxStaticCodeAnalysisPenalty, showTestNamesToStudents,
                    buildAndTestStudentSubmissionsAfterDueDate, releaseTestsWithExampleSolution, programmingLanguage, projectType, packageName, projectKey, null, testCasesChanged);
        }
    }

    /** The values only a quiz exercise has. */
    @JsonInclude(JsonInclude.Include.NON_EMPTY)
    public record QuizFieldsDTO(@Nullable Boolean randomizeQuestionOrder, @Nullable QuizMode quizMode, @Nullable Integer duration) {
    }

    /** Maps the columns of a query. The columns of the other exercise types are null. */
    public ExerciseFieldsDTO(long id, Class<?> exerciseClass, String title, String shortName, String problemStatement, String gradingInstructions, ZonedDateTime releaseDate,
            ZonedDateTime startDate, ZonedDateTime dueDate, ZonedDateTime assessmentDueDate, ZonedDateTime exampleSolutionPublicationDate, Double maxPoints, Double bonusPoints,
            AssessmentType assessmentType, DifficultyLevel difficulty, ExerciseMode mode, IncludedInOverallScore includedInOverallScore,
            boolean allowComplaintsForAutomaticAssessments, Boolean presentationScoreEnabled, Boolean secondCorrectionEnabled, Boolean allowOnlineEditor, Boolean allowOfflineIde,
            Boolean allowOnlineIde, Boolean staticCodeAnalysisEnabled, Integer maxStaticCodeAnalysisPenalty, Boolean showTestNamesToStudents,
            ZonedDateTime buildAndTestStudentSubmissionsAfterDueDate, Boolean releaseTestsWithExampleSolution, ProgrammingLanguage programmingLanguage, ProjectType projectType,
            String packageName, String projectKey, String testRepositoryUri, Boolean testCasesChanged, Boolean randomizeQuestionOrder, QuizMode quizMode, Integer duration,
            String textExampleSolution, String fileUploadExampleSolution, String filePattern, DiagramType diagramType, String exampleSolutionModel,
            String exampleSolutionExplanation) {
        ExerciseType type = ExerciseType.getExerciseTypeFromClass(exerciseClass);
        ProgrammingFieldsDTO programming = type != ExerciseType.PROGRAMMING ? null
                : new ProgrammingFieldsDTO(allowOnlineEditor, allowOfflineIde, allowOnlineIde, staticCodeAnalysisEnabled, maxStaticCodeAnalysisPenalty, showTestNamesToStudents,
                        buildAndTestStudentSubmissionsAfterDueDate, releaseTestsWithExampleSolution, programmingLanguage, projectType, packageName, projectKey, testRepositoryUri,
                        Objects.requireNonNullElse(testCasesChanged, false));
        this(Long.valueOf(id), type, title, shortName, problemStatement, gradingInstructions, releaseDate, startDate, dueDate, assessmentDueDate, exampleSolutionPublicationDate,
                maxPoints, bonusPoints, type == ExerciseType.PROGRAMMING ? ProgrammingExercise.assessmentTypeOrDefault(assessmentType) : assessmentType, difficulty, mode,
                includedInOverallScore, allowComplaintsForAutomaticAssessments, presentationScoreEnabled, Boolean.TRUE.equals(secondCorrectionEnabled), programming,
                type == ExerciseType.QUIZ ? new QuizFieldsDTO(randomizeQuestionOrder, quizMode, duration) : null,
                type == ExerciseType.FILE_UPLOAD ? fileUploadExampleSolution : textExampleSolution, filePattern, diagramType, exampleSolutionModel, exampleSolutionExplanation);
    }

    /**
     * Reads the values of a loaded exercise.
     *
     * @param exercise the exercise
     * @return its values
     */
    public static ExerciseFieldsDTO of(Exercise exercise) {
        ProgrammingFieldsDTO programming = null;
        QuizFieldsDTO quiz = null;
        String exampleSolution = null;
        String filePattern = null;
        DiagramType diagramType = null;
        String exampleSolutionModel = null;
        String exampleSolutionExplanation = null;
        switch (exercise) {
            case ProgrammingExercise programmingExercise -> programming = ProgrammingFieldsDTO.of(programmingExercise);
            case QuizExercise quizExercise -> quiz = new QuizFieldsDTO(quizExercise.isRandomizeQuestionOrder(), quizExercise.getQuizMode(), quizExercise.getDuration());
            case TextExercise textExercise -> exampleSolution = textExercise.getExampleSolution();
            case ModelingExercise modelingExercise -> {
                diagramType = modelingExercise.getDiagramType();
                exampleSolutionModel = modelingExercise.getExampleSolutionModel();
                exampleSolutionExplanation = modelingExercise.getExampleSolutionExplanation();
            }
            case FileUploadExercise fileUploadExercise -> {
                exampleSolution = fileUploadExercise.getExampleSolution();
                filePattern = fileUploadExercise.getFilePattern();
            }
            // a new type of exercise needs a case above; it fails here instead of silently losing its fields
            default -> throw new IllegalArgumentException("Unsupported exercise type: " + exercise.getClass().getName());
        }
        return new ExerciseFieldsDTO(exercise.getId(), exercise.getExerciseType(), exercise.getTitle(), exercise.getShortName(), exercise.getProblemStatement(),
                exercise.getGradingInstructions(), exercise.getReleaseDate(), exercise.getStartDate(), exercise.getDueDate(), exercise.getAssessmentDueDate(),
                exercise.getExampleSolutionPublicationDate(), exercise.getMaxPoints(), exercise.getBonusPoints(), exercise.getAssessmentType(), exercise.getDifficulty(),
                exercise.getMode(), exercise.getIncludedInOverallScore(), exercise.getAllowComplaintsForAutomaticAssessments(), exercise.getPresentationScoreEnabled(),
                exercise.getSecondCorrectionEnabled(), programming, quiz, exampleSolution, filePattern, diagramType, exampleSolutionModel, exampleSolutionExplanation);
    }

    public boolean isTeamMode() {
        return mode == ExerciseMode.TEAM;
    }

    /**
     * Leaves out what students must not see, like {@link Exercise#filterSensitiveInformation()} does for a loaded exercise.
     *
     * @param exampleSolutionPublished whether students can already see the example solution
     * @return the values that students can see
     */
    ExerciseFieldsDTO withoutSensitiveInformation(boolean exampleSolutionPublished) {
        return new ExerciseFieldsDTO(id, type, title, shortName, problemStatement, null, releaseDate, startDate, dueDate, assessmentDueDate, exampleSolutionPublicationDate,
                maxPoints, bonusPoints, assessmentType, difficulty, mode, includedInOverallScore, allowComplaintsForAutomaticAssessments, presentationScoreEnabled,
                secondCorrectionEnabled, programming == null ? null : programming.withoutTestRepositoryUri(), quiz, exampleSolutionPublished ? exampleSolution : null, filePattern,
                diagramType, exampleSolutionPublished ? exampleSolutionModel : null, exampleSolutionPublished ? exampleSolutionExplanation : null);
    }
}
