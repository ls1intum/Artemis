package de.tum.cit.aet.artemis.exercise.dto.versioning;

import java.io.Serializable;
import java.time.ZoneOffset;
import java.time.ZonedDateTime;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

import org.jspecify.annotations.Nullable;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonInclude;

import de.tum.cit.aet.artemis.assessment.domain.AssessmentType;
import de.tum.cit.aet.artemis.assessment.dto.GradingCriterionDTO;
import de.tum.cit.aet.artemis.atlas.domain.competency.CompetencyExerciseLink;
import de.tum.cit.aet.artemis.core.util.CollectionUtil;
import de.tum.cit.aet.artemis.exercise.domain.DifficultyLevel;
import de.tum.cit.aet.artemis.exercise.domain.Exercise;
import de.tum.cit.aet.artemis.exercise.domain.ExerciseMode;
import de.tum.cit.aet.artemis.exercise.domain.IncludedInOverallScore;
import de.tum.cit.aet.artemis.exercise.dto.ExerciseSettingsDTO;
import de.tum.cit.aet.artemis.exercise.dto.TeamAssignmentConfigDTO;
import de.tum.cit.aet.artemis.fileupload.domain.FileUploadExercise;
import de.tum.cit.aet.artemis.modeling.domain.ModelingExercise;
import de.tum.cit.aet.artemis.plagiarism.dto.PlagiarismDetectionConfigDTO;
import de.tum.cit.aet.artemis.programming.domain.ProgrammingExercise;
import de.tum.cit.aet.artemis.programming.domain.ProgrammingExerciseBuildConfig;
import de.tum.cit.aet.artemis.programming.domain.submissionpolicy.SubmissionPolicy;
import de.tum.cit.aet.artemis.quiz.domain.QuizExercise;
import de.tum.cit.aet.artemis.text.domain.TextExercise;
import io.swagger.v3.oas.annotations.media.Schema;

@JsonInclude(JsonInclude.Include.NON_EMPTY)
@JsonIgnoreProperties(ignoreUnknown = true)
public record ExerciseSnapshotDTO(
        // fields of BaseExercise class
        @Schema(requiredMode = Schema.RequiredMode.REQUIRED) long id, String title, String shortName,
        // channelName is not a column of the exercise and is included here so metadata sync can detect and apply channel updates across editors.
        String channelName, Double maxPoints, Double bonusPoints, AssessmentType assessmentType, ZonedDateTime releaseDate, ZonedDateTime startDate, ZonedDateTime dueDate,
        ZonedDateTime assessmentDueDate, ZonedDateTime exampleSolutionPublicationDate, DifficultyLevel difficulty, ExerciseMode mode,

        // fields of Exercise class
        // not included fields: teams, studentParticipations, tutorParticipations, exampleSubmission, attachment, course, exerciseGroup
        Set<CompetencyExerciseLinkSnapshotDTO> competencyLinks, Boolean allowComplaintsForAutomaticAssessments, IncludedInOverallScore includedInOverallScore,
        String problemStatement, String gradingInstructions, Set<String> categories, TeamAssignmentConfigSnapshotDTO teamAssignmentConfig, Boolean presentationScoreEnabled,
        Boolean secondCorrectionEnabled, List<GradingCriterionDTO> gradingCriteria, PlagiarismDetectionConfigSnapshotDTO plagiarismDetectionConfig,
        ProgrammingExerciseSnapshotDTO programmingData, TextExerciseSnapshotDTO textData, ModelingExerciseSnapshotDTO modelingData, QuizExerciseSnapshotDTO quizData,
        FileUploadExerciseSnapshotDTO fileUploadData, Long variantGroupId

) implements Serializable {

    /**
     * Creates a snapshot of the given exercise.
     *
     * @param exercise                {@link Exercise}
     * @param buildConfig             the build configuration of a programming exercise, or {@code null}
     * @param submissionPolicy        the submission policy of a programming exercise, or {@code null}
     * @param settings                the stored team assignment and plagiarism detection configuration and the channel name of the exercise
     * @param programmingCommitHashes the pre-resolved git commit hashes for a programming exercise's repositories, or
     *                                    {@code null} for non-programming exercises
     * @return {@link ExerciseSnapshotDTO}
     */
    public static ExerciseSnapshotDTO of(Exercise exercise, @Nullable ProgrammingExerciseBuildConfig buildConfig, @Nullable SubmissionPolicy submissionPolicy,
            ExerciseSettingsDTO settings, ProgrammingExerciseSnapshotDTO.@Nullable CommitHashesDTO programmingCommitHashes) {

        var competencyLinks = CollectionUtil.nullIfEmpty(exercise.getCompetencyLinks().stream().map(CompetencyExerciseLinkSnapshotDTO::of).collect(Collectors.toSet()));
        var gradingCriteria = CollectionUtil.nullIfEmpty(GradingCriterionDTO.ofAll(exercise.getGradingCriteria()));
        var categories = CollectionUtil.nullIfEmpty(exercise.getCategories());
        var plagiarismDetectionConfig = PlagiarismDetectionConfigSnapshotDTO.of(settings.plagiarismDetectionConfig());

        var programmingData = exercise instanceof ProgrammingExercise programmingExercise
                ? ProgrammingExerciseSnapshotDTO.of(programmingExercise, buildConfig, submissionPolicy, programmingCommitHashes)
                : null;
        var textData = exercise instanceof TextExercise ? TextExerciseSnapshotDTO.of((TextExercise) exercise) : null;
        var modelingData = exercise instanceof ModelingExercise ? ModelingExerciseSnapshotDTO.of((ModelingExercise) exercise) : null;
        var quizData = exercise instanceof QuizExercise ? QuizExerciseSnapshotDTO.of((QuizExercise) exercise) : null;
        var fileUploadData = exercise instanceof FileUploadExercise ? FileUploadExerciseSnapshotDTO.of((FileUploadExercise) exercise) : null;
        return new ExerciseSnapshotDTO(exercise.getId(), exercise.getTitle(), exercise.getShortName(), settings.channelName(), exercise.getMaxPoints(), exercise.getBonusPoints(),
                exercise.getAssessmentType(), toUtc(exercise.getReleaseDate()), toUtc(exercise.getStartDate()), toUtc(exercise.getDueDate()),
                toUtc(exercise.getAssessmentDueDate()), toUtc(exercise.getExampleSolutionPublicationDate()), exercise.getDifficulty(), exercise.getMode(), competencyLinks,
                exercise.getAllowComplaintsForAutomaticAssessments(), exercise.getIncludedInOverallScore(), exercise.getProblemStatement(), exercise.getGradingInstructions(),
                categories, TeamAssignmentConfigSnapshotDTO.of(settings.teamAssignmentConfig()), exercise.getPresentationScoreEnabled(), exercise.getSecondCorrectionEnabled(),
                gradingCriteria, plagiarismDetectionConfig, programmingData, textData, modelingData, quizData, fileUploadData,
                exercise.getExerciseVariantGroup() == null ? null : exercise.getExerciseVariantGroup().getId());
    }

    @JsonInclude(JsonInclude.Include.NON_EMPTY)
    @JsonIgnoreProperties(ignoreUnknown = true)
    public record CompetencyExerciseLinkSnapshotDTO(CompetencyIdSnapshotDTO competencyId, @Schema(requiredMode = Schema.RequiredMode.REQUIRED) double weight)
            implements Serializable {

        private static CompetencyExerciseLinkSnapshotDTO of(@Nullable CompetencyExerciseLink link) {
            if (link == null) {
                return null;
            }
            return new CompetencyExerciseLinkSnapshotDTO(new CompetencyIdSnapshotDTO(link.getCompetency().getId()), link.getWeight());
        }
    }

    /**
     * The competency of a link. The id has its own object, because the stored versions already have this shape.
     *
     * @param competencyId the id of the competency, or {@code null} in versions stored before Artemis 10.11, which contain an empty object
     */
    @JsonInclude(JsonInclude.Include.NON_EMPTY)
    @JsonIgnoreProperties(ignoreUnknown = true)
    public record CompetencyIdSnapshotDTO(@Nullable Long competencyId) implements Serializable {
    }

    @JsonInclude(JsonInclude.Include.NON_EMPTY)
    @JsonIgnoreProperties(ignoreUnknown = true)
    public record TeamAssignmentConfigSnapshotDTO(@Schema(requiredMode = Schema.RequiredMode.REQUIRED) long id,
            @Schema(requiredMode = Schema.RequiredMode.REQUIRED) int minTeamSize, @Schema(requiredMode = Schema.RequiredMode.REQUIRED) int maxTeamSize) implements Serializable {

        private static TeamAssignmentConfigSnapshotDTO of(@Nullable TeamAssignmentConfigDTO config) {
            if (config == null) {
                return null;
            }
            return new TeamAssignmentConfigSnapshotDTO(config.id(), config.minTeamSize(), config.maxTeamSize());
        }
    }

    @JsonInclude(JsonInclude.Include.NON_EMPTY)
    @JsonIgnoreProperties(ignoreUnknown = true)
    public record PlagiarismDetectionConfigSnapshotDTO(@Schema(requiredMode = Schema.RequiredMode.REQUIRED) boolean continuousPlagiarismControlEnabled,
            @Schema(requiredMode = Schema.RequiredMode.REQUIRED) boolean continuousPlagiarismControlPostDueDateChecksEnabled,
            @Schema(requiredMode = Schema.RequiredMode.REQUIRED) int continuousPlagiarismControlPlagiarismCaseStudentResponsePeriod,
            @Schema(requiredMode = Schema.RequiredMode.REQUIRED) int similarityThreshold, @Schema(requiredMode = Schema.RequiredMode.REQUIRED) int minimumScore,
            @Schema(requiredMode = Schema.RequiredMode.REQUIRED) int minimumSize) implements Serializable {

        private static PlagiarismDetectionConfigSnapshotDTO of(@Nullable PlagiarismDetectionConfigDTO config) {
            if (config == null) {
                return null;
            }
            return new PlagiarismDetectionConfigSnapshotDTO(config.continuousPlagiarismControlEnabled(), config.continuousPlagiarismControlPostDueDateChecksEnabled(),
                    config.continuousPlagiarismControlPlagiarismCaseStudentResponsePeriod(), config.similarityThreshold(), config.minimumScore(), config.minimumSize());
        }
    }

    static ZonedDateTime toUtc(ZonedDateTime zdt) {
        return zdt == null ? null : zdt.withZoneSameInstant(ZoneOffset.UTC);
    }

}
