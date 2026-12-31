package de.tum.cit.aet.artemis.programming.dto;

import java.time.ZonedDateTime;
import java.util.Objects;

import com.fasterxml.jackson.annotation.JsonInclude;

import de.tum.cit.aet.artemis.account.domain.User;
import de.tum.cit.aet.artemis.assessment.domain.AssessmentType;
import de.tum.cit.aet.artemis.exercise.domain.DifficultyLevel;
import de.tum.cit.aet.artemis.exercise.domain.ExerciseMode;
import de.tum.cit.aet.artemis.exercise.domain.ExerciseType;
import de.tum.cit.aet.artemis.exercise.domain.IncludedInOverallScore;
import de.tum.cit.aet.artemis.programming.domain.ProgrammingLanguage;

/**
 * DTO for the endpoint
 * {@link de.tum.cit.aet.artemis.programming.web.ProgrammingExerciseParticipationResource#getStudentParticipationByRepoName(String)}
 * constructing a participation DTO including exercise and course information
 */
@JsonInclude(JsonInclude.Include.NON_EMPTY)
public record RepoNameProgrammingStudentParticipationDTO(long id, ZonedDateTime individualDueDate, String participantName, String participantIdentifier, String repositoryUri,
        String buildPlanId, String branch, RepoNameProgrammingExerciseDTO exercise) {

    /**
     * Constructor for queries. Either the student or the team is given.
     */
    public RepoNameProgrammingStudentParticipationDTO(long id, ZonedDateTime individualDueDate, String firstName, String lastName, String login, String teamName,
            String teamShortName, String repositoryUri, String buildPlanId, String branch, RepoNameProgrammingExerciseDTO exercise) {
        this(id, individualDueDate, login == null ? teamName : User.displayName(firstName, lastName, login), login == null ? teamShortName : login, repositoryUri, buildPlanId,
                branch, exercise);
    }

    @JsonInclude(JsonInclude.Include.NON_EMPTY)
    public record RepoNameProgrammingExerciseDTO(long id, String problemStatement, String title, String shortName, ZonedDateTime releaseDate, ZonedDateTime startDate,
            ZonedDateTime dueDate, ZonedDateTime assessmentDueDate, Double maxPoints, Double bonusPoints, AssessmentType assessmentType,
            boolean allowComplaintsForAutomaticAssessments, DifficultyLevel difficulty, ExerciseMode mode, IncludedInOverallScore includedInOverallScore, ExerciseType exerciseType,
            ZonedDateTime exampleSolutionPublicationDate, RepoNameCourseDTO course, String projectKey, ProgrammingLanguage programmingLanguage, Boolean showTestNamesToStudents) {

        /**
         * Constructor for queries. An exercise without an assessment type is assessed automatically.
         */
        public RepoNameProgrammingExerciseDTO(long id, String problemStatement, String title, String shortName, ZonedDateTime releaseDate, ZonedDateTime startDate,
                ZonedDateTime dueDate, ZonedDateTime assessmentDueDate, Double maxPoints, Double bonusPoints, AssessmentType assessmentType,
                boolean allowComplaintsForAutomaticAssessments, DifficultyLevel difficulty, ExerciseMode mode, IncludedInOverallScore includedInOverallScore,
                ZonedDateTime exampleSolutionPublicationDate, RepoNameCourseDTO course, String projectKey, ProgrammingLanguage programmingLanguage,
                Boolean showTestNamesToStudents) {
            this(id, problemStatement, title, shortName, releaseDate, startDate, dueDate, assessmentDueDate, maxPoints, bonusPoints,
                    Objects.requireNonNullElse(assessmentType, AssessmentType.AUTOMATIC), allowComplaintsForAutomaticAssessments, difficulty, mode, includedInOverallScore,
                    ExerciseType.PROGRAMMING, exampleSolutionPublicationDate, course, projectKey, programmingLanguage, showTestNamesToStudents);
        }
    }

    @JsonInclude(JsonInclude.Include.NON_EMPTY)
    public record RepoNameCourseDTO(long id, String title, String shortName) {
    }
}
