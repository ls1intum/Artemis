package de.tum.cit.aet.artemis.fileupload.dto;

import java.time.ZonedDateTime;
import java.util.List;
import java.util.Set;

import org.hibernate.Hibernate;
import org.jspecify.annotations.Nullable;

import com.fasterxml.jackson.annotation.JsonInclude;

import de.tum.cit.aet.artemis.assessment.domain.AssessmentType;
import de.tum.cit.aet.artemis.assessment.domain.GradingCriterion;
import de.tum.cit.aet.artemis.assessment.dto.GradingCriterionDTO;
import de.tum.cit.aet.artemis.course.domain.CourseInformationSharingConfiguration;
import de.tum.cit.aet.artemis.course.dto.CourseManagementExerciseDTO;
import de.tum.cit.aet.artemis.exercise.domain.DifficultyLevel;
import de.tum.cit.aet.artemis.exercise.domain.ExerciseMode;
import de.tum.cit.aet.artemis.exercise.domain.IncludedInOverallScore;
import de.tum.cit.aet.artemis.exercise.dto.ExerciseCourseDTO;
import de.tum.cit.aet.artemis.exercise.dto.ExerciseDataDTO;
import de.tum.cit.aet.artemis.exercise.dto.ExerciseFieldsDTO;
import de.tum.cit.aet.artemis.exercise.dto.ExerciseGroupContextDTO;
import de.tum.cit.aet.artemis.exercise.dto.ExerciseSettingsDTO;
import de.tum.cit.aet.artemis.exercise.dto.ExerciseVariantGroupReferenceDTO;
import de.tum.cit.aet.artemis.fileupload.domain.FileUploadExercise;
import de.tum.cit.aet.artemis.lecture.dto.CompetencyLinkDTO;
import io.swagger.v3.oas.annotations.media.Schema;

/**
 * DTO-safe response contract for file upload exercise CRUD, import, search, and course-list endpoints.
 *
 * @param id                                     the exercise identifier
 * @param type                                   the client discriminator, always {@code file-upload}
 * @param title                                  the exercise title
 * @param channelName                            the communication channel name
 * @param shortName                              the exercise short name
 * @param problemStatement                       the problem statement
 * @param categories                             the JSON-encoded exercise categories, when initialized
 * @param difficulty                             the exercise difficulty
 * @param maxPoints                              the maximum points
 * @param bonusPoints                            the bonus points
 * @param includedInOverallScore                 how the exercise contributes to the course score
 * @param assessmentType                         the assessment type
 * @param mode                                   whether the exercise is individual or team-based
 * @param teamMode                               whether the exercise is team-based
 * @param teamAssignmentConfig                   the team-assignment settings of a team exercise, when the response reports them
 * @param allowComplaintsForAutomaticAssessments whether complaints for automatic assessments are allowed
 *
 * @param presentationScoreEnabled               whether presentation scores are enabled
 * @param secondCorrectionEnabled                whether a second correction round is enabled
 * @param gradingInstructions                    the free-text grading instructions
 * @param releaseDate                            the release date
 * @param startDate                              the start date
 * @param dueDate                                the due date
 * @param assessmentDueDate                      the assessment due date
 * @param exampleSolutionPublicationDate         the example-solution publication date
 * @param exampleSolution                        the example solution
 * @param filePattern                            the accepted file extensions
 * @param gradingInstructionFeedbackUsed         whether existing feedback uses structured grading instructions
 * @param course                                 the minimal course context for a course exercise
 * @param exerciseGroup                          the minimal exercise-group and exam context for an exam exercise
 * @param exerciseVariantGroup                   the minimal exercise-variant-group context, when initialized
 * @param gradingCriteria                        the grading criteria, when initialized together with their instructions
 * @param competencyLinks                        the competency links, when initialized
 * @param plagiarismDetectionConfig              the plagiarism-detection settings, when the response reports them
 */
@JsonInclude(JsonInclude.Include.NON_EMPTY)
public record FileUploadExerciseDTO(@Schema(requiredMode = Schema.RequiredMode.REQUIRED) Long id, @Schema(requiredMode = Schema.RequiredMode.REQUIRED) String type,
        @Nullable String title, @Nullable String channelName, @Nullable String shortName, @Nullable String problemStatement, @Nullable Set<String> categories,
        @Nullable DifficultyLevel difficulty, @Nullable Double maxPoints, @Nullable Double bonusPoints, @Nullable IncludedInOverallScore includedInOverallScore,
        @Nullable AssessmentType assessmentType, @Nullable ExerciseMode mode, @Schema(requiredMode = Schema.RequiredMode.REQUIRED) boolean teamMode,
        @Nullable FileUploadTeamAssignmentConfigDTO teamAssignmentConfig, @Nullable Boolean allowComplaintsForAutomaticAssessments, @Nullable Boolean presentationScoreEnabled,
        @Nullable Boolean secondCorrectionEnabled, @Nullable String gradingInstructions, @Nullable ZonedDateTime releaseDate, @Nullable ZonedDateTime startDate,
        @Nullable ZonedDateTime dueDate, @Nullable ZonedDateTime assessmentDueDate, @Nullable ZonedDateTime exampleSolutionPublicationDate, @Nullable String exampleSolution,
        @Nullable String filePattern, @Schema(requiredMode = Schema.RequiredMode.REQUIRED) boolean gradingInstructionFeedbackUsed, @Nullable FileUploadExerciseCourseDTO course,
        @Nullable FileUploadExerciseExamGroupDTO exerciseGroup, @Nullable ExerciseVariantGroupReferenceDTO exerciseVariantGroup,
        @Nullable List<GradingCriterionDTO> gradingCriteria, @Nullable Set<CompetencyLinkDTO> competencyLinks,
        @Nullable FileUploadPlagiarismDetectionConfigDTO plagiarismDetectionConfig) implements CourseManagementExerciseDTO {

    /**
     * Maps a full response without the settings that are stored outside the exercise. Optional associations are included only when Hibernate has initialized them.
     *
     * @param exercise the exercise to map
     * @return the full response DTO
     */
    public static FileUploadExerciseDTO of(FileUploadExercise exercise) {
        return of(exercise, ExerciseSettingsDTO.NONE);
    }

    /**
     * Maps a full response together with the settings that are stored outside the exercise. Optional associations are included only when Hibernate has initialized them.
     *
     * @param exercise the exercise to map
     * @param settings its settings that are stored outside the exercise
     * @return the full response DTO
     */
    public static FileUploadExerciseDTO of(FileUploadExercise exercise, ExerciseSettingsDTO settings) {
        return map(exercise, settings, false, false);
    }

    /**
     * Maps the response for the pages on which the exercise is managed, which also warn about changes of grading instructions that are already in use.
     *
     * @param exercise                       the exercise to map
     * @param settings                       its settings that are stored outside the exercise
     * @param gradingInstructionFeedbackUsed whether feedback already refers to one of its grading instructions
     * @return the full response DTO
     */
    public static FileUploadExerciseDTO ofForManagement(FileUploadExercise exercise, ExerciseSettingsDTO settings, boolean gradingInstructionFeedbackUsed) {
        return map(exercise, settings, gradingInstructionFeedbackUsed, false);
    }

    /**
     * Maps the record written into the exercise details file of an archive: the full response without the ids of the
     * team assignment configuration and the grading criteria, which are rows of this instance and mean nothing in a file
     * read back elsewhere.
     * The plagiarism configuration of a file upload exercise carries no id.
     *
     * @param exercise the exercise to export
     * @param settings its settings that are stored outside the exercise
     * @return the export response DTO
     */
    public static FileUploadExerciseDTO forExport(FileUploadExercise exercise, ExerciseSettingsDTO settings) {
        return map(exercise, settings.withoutIds(), false, true);
    }

    /**
     * Maps the record written into the file of a single exported exercise, see {@link #forExport(FileUploadExercise, ExerciseSettingsDTO)}.
     *
     * @param exercise        the exercise to export
     * @param settings        its settings that are stored outside the exercise
     * @param gradingCriteria its grading criteria
     * @return the export response DTO
     */
    public static FileUploadExerciseDTO forExport(ExerciseDataDTO exercise, ExerciseSettingsDTO settings, List<GradingCriterionDTO> gradingCriteria) {
        return map(exercise.withoutExerciseVariantGroup(), settings.withoutIds(), false, true, gradingCriteria.stream().map(GradingCriterionDTO::withoutIds).toList(), null);
    }

    /**
     * Maps a lean search result. Course or exam context is retained, while team, grading, competency, and plagiarism associations remain omitted.
     *
     * @param exercise the search result to map
     * @return the lean search response DTO
     */
    public static FileUploadExerciseDTO forSearch(ExerciseDataDTO exercise) {
        return map(exercise, ExerciseSettingsDTO.NONE, false, true, null, null);
    }

    /**
     * Maps a lean course-management list entry. Categories and exercise-variant-group context are retained when fetched; course context and other optional associations are
     * intentionally omitted.
     *
     * @param exercise the course exercise to map
     * @return the lean course-list response DTO
     */
    public static FileUploadExerciseDTO forCourseList(FileUploadExercise exercise) {
        return map(ExerciseDataDTO.of(exercise, null), ExerciseSettingsDTO.NONE, false, false, null, null);
    }

    private static FileUploadExerciseDTO map(FileUploadExercise exercise, ExerciseSettingsDTO settings, boolean gradingInstructionFeedbackUsed, boolean forExport) {
        List<GradingCriterionDTO> gradingCriteria = mapGradingCriteria(exercise.getGradingCriteria());
        if (forExport && gradingCriteria != null) {
            gradingCriteria = gradingCriteria.stream().map(GradingCriterionDTO::withoutIds).toList();
        }
        return map(ExerciseDataDTO.of(exercise, null), settings, gradingInstructionFeedbackUsed, true, gradingCriteria,
                CompetencyLinkDTO.ofAllIfInitialized(exercise.getCompetencyLinks()));
    }

    private static FileUploadExerciseDTO map(ExerciseDataDTO exercise, ExerciseSettingsDTO settings, boolean gradingInstructionFeedbackUsed, boolean includeContext,
            @Nullable List<GradingCriterionDTO> gradingCriteria, @Nullable Set<CompetencyLinkDTO> competencyLinks) {
        ExerciseFieldsDTO fields = exercise.fields();
        FileUploadTeamAssignmentConfigDTO teamAssignmentConfig = settings.teamAssignmentConfig() == null ? null
                : FileUploadTeamAssignmentConfigDTO.of(settings.teamAssignmentConfig());
        FileUploadPlagiarismDetectionConfigDTO plagiarismDetectionConfig = settings.plagiarismDetectionConfig() == null ? null
                : FileUploadPlagiarismDetectionConfigDTO.of(settings.plagiarismDetectionConfig());
        FileUploadExerciseCourseDTO course = includeContext && exercise.isCourseExercise() ? FileUploadExerciseCourseDTO.of(exercise.course()) : null;
        FileUploadExerciseExamGroupDTO exerciseGroup = includeContext && exercise.isExamExercise() ? FileUploadExerciseExamGroupDTO.of(exercise.exerciseGroup()) : null;

        return new FileUploadExerciseDTO(fields.id(), "file-upload", fields.title(), settings.channelName(), fields.shortName(), fields.problemStatement(), exercise.categories(),
                fields.difficulty(), fields.maxPoints(), fields.bonusPoints(), fields.includedInOverallScore(), fields.assessmentType(), fields.mode(), fields.isTeamMode(),
                teamAssignmentConfig, fields.allowComplaintsForAutomaticAssessments(), fields.presentationScoreEnabled(), fields.secondCorrectionEnabled(),
                fields.gradingInstructions(), fields.releaseDate(), fields.startDate(), fields.dueDate(), fields.assessmentDueDate(), fields.exampleSolutionPublicationDate(),
                fields.exampleSolution(), fields.filePattern(), gradingInstructionFeedbackUsed, course, exerciseGroup, exercise.exerciseVariantGroup(), gradingCriteria,
                competencyLinks, plagiarismDetectionConfig);
    }

    private static List<GradingCriterionDTO> mapGradingCriteria(@Nullable Set<GradingCriterion> gradingCriteria) {
        if (!initialized(gradingCriteria)
                || gradingCriteria.stream().map(GradingCriterion::getStructuredGradingInstructions).anyMatch(instructions -> !Hibernate.isInitialized(instructions))) {
            return null;
        }
        return GradingCriterionDTO.ofAll(gradingCriteria);
    }

    private static boolean initialized(@Nullable Object association) {
        return association != null && Hibernate.isInitialized(association);
    }

    /**
     * Minimal course information needed by file upload exercise management and client-side access-right checks.
     *
     * @param id                                    the course identifier
     * @param title                                 the course title
     * @param shortName                             the course short name
     * @param testCourse                            whether this is a test course
     * @param presentationScore                     the configured number of presentation scores
     * @param courseInformationSharingConfiguration the communication and messaging configuration
     * @param accuracyOfScores                      the score display accuracy
     */
    @JsonInclude(JsonInclude.Include.NON_EMPTY)
    public record FileUploadExerciseCourseDTO(@Schema(requiredMode = Schema.RequiredMode.REQUIRED) Long id, @Nullable String title, @Nullable String shortName,
            @Nullable Boolean testCourse, @Nullable Integer presentationScore, @Nullable CourseInformationSharingConfiguration courseInformationSharingConfiguration,
            @Nullable Integer accuracyOfScores) {

        /**
         * Maps a course without exposing exercises or other course graphs.
         *
         * @param course the course to map
         * @return the minimal course context
         */
        public static FileUploadExerciseCourseDTO of(ExerciseCourseDTO course) {
            return new FileUploadExerciseCourseDTO(course.id(), course.title(), course.shortName(), course.testCourse(), course.presentationScore(),
                    course.courseInformationSharingConfiguration(), course.accuracyOfScores());
        }
    }

    /**
     * Minimal exercise-group context for an exam exercise.
     *
     * @param id   the exercise-group identifier
     * @param exam the containing exam context
     */
    @JsonInclude(JsonInclude.Include.NON_EMPTY)
    public record FileUploadExerciseExamGroupDTO(@Schema(requiredMode = Schema.RequiredMode.REQUIRED) Long id, @Nullable FileUploadExerciseExamDTO exam) {

        /**
         * Maps an exercise group without exposing its exercise collection.
         *
         * @param exerciseGroup the exercise group to map
         * @return the minimal exercise-group context
         */
        public static FileUploadExerciseExamGroupDTO of(ExerciseGroupContextDTO exerciseGroup) {
            return new FileUploadExerciseExamGroupDTO(exerciseGroup.id(), exerciseGroup.exam() == null ? null : FileUploadExerciseExamDTO.of(exerciseGroup.exam()));
        }
    }

    /**
     * Minimal exam context needed by file upload exercise management and route construction.
     *
     * @param id                             the exam identifier
     * @param title                          the exam title
     * @param course                         the minimal containing course
     * @param startDate                      the exam start date
     * @param endDate                        the exam end date
     * @param exampleSolutionPublicationDate the example-solution publication date
     * @param numberOfCorrectionRoundsInExam the number of correction rounds
     */
    @JsonInclude(JsonInclude.Include.NON_EMPTY)
    public record FileUploadExerciseExamDTO(@Schema(requiredMode = Schema.RequiredMode.REQUIRED) Long id, @Nullable String title, @Nullable FileUploadExerciseCourseDTO course,
            @Nullable ZonedDateTime startDate, @Nullable ZonedDateTime endDate, @Nullable ZonedDateTime exampleSolutionPublicationDate,
            @Nullable Integer numberOfCorrectionRoundsInExam) {

        /**
         * Maps an exam without exposing exercise groups, exercises, or student exams.
         *
         * @param exam the exam to map
         * @return the minimal exam context
         */
        public static FileUploadExerciseExamDTO of(ExerciseGroupContextDTO.ExamContextDTO exam) {
            return new FileUploadExerciseExamDTO(exam.id(), exam.title(), exam.course() == null ? null : FileUploadExerciseCourseDTO.of(exam.course()), exam.startDate(),
                    exam.endDate(), exam.exampleSolutionPublicationDate(), exam.numberOfCorrectionRoundsInExam());
        }
    }
}
