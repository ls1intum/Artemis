package de.tum.cit.aet.artemis.localci.service;

import java.util.Objects;

import de.tum.cit.aet.artemis.assessment.domain.AssessmentType;
import de.tum.cit.aet.artemis.assessment.domain.Result;
import de.tum.cit.aet.artemis.buildagent.dto.FinishedBuildJobDTO;
import de.tum.cit.aet.artemis.buildagent.dto.FinishedBuildJobDTO.ResultDTO;
import de.tum.cit.aet.artemis.exercise.domain.ExerciseType;
import de.tum.cit.aet.artemis.exercise.dto.ParticipationDTO;
import de.tum.cit.aet.artemis.exercise.dto.ParticipationDTO.CourseDTO;
import de.tum.cit.aet.artemis.exercise.dto.ParticipationDTO.ParticipationExerciseDTO;
import de.tum.cit.aet.artemis.exercise.dto.SubmissionDTO;
import de.tum.cit.aet.artemis.exercise.service.ParticipationMapper;
import de.tum.cit.aet.artemis.exercise.service.SubmissionMapper;
import de.tum.cit.aet.artemis.localci.domain.BuildJob;
import de.tum.cit.aet.artemis.localci.repository.BuildJobRepository.FinishedJobRow;

/** Maps persisted data to the records exchanged with clients and build agents. */
public final class FinishedBuildJobMapper {

    private FinishedBuildJobMapper() {
    }

    /**
     * Converts a Result into a ResultDTO
     *
     * @param result to convert
     * @return the converted DTO
     */
    private static ResultDTO result(Result result) {
        SubmissionDTO submissionDTO = SubmissionMapper.of(result.getSubmission(), false, null, null);

        return new ResultDTO(result.getId(), result.getCompletionDate(), result.isSuccessful(), result.getScore(), result.isRated(),
                ParticipationMapper.of(result.getSubmission().getParticipation()), submissionDTO, result.getAssessmentType(), result.getTestCaseCount(),
                result.getPassedTestCaseCount(), result.getCodeIssueCount());
    }

    /**
     * Map a projected result without touching the job's lazy result association.
     *
     * @param row the row in the finished job list
     * @return the same job representation used for individual jobs
     */
    public static FinishedBuildJobDTO fromRow(FinishedJobRow row) {
        if (row.resultId() == null) {
            return of(row, null);
        }
        var course = row.courseId() == null ? null : new CourseDTO(row.courseId(), row.accuracyOfScores());
        // The scalar projection bypasses ProgrammingExercise.getAssessmentType().
        var assessmentType = Objects.requireNonNullElse(row.exerciseAssessmentType(), AssessmentType.AUTOMATIC);
        var exercise = row.exerciseId() == null ? null
                : new ParticipationExerciseDTO(row.exerciseId(), ExerciseType.PROGRAMMING, "programming", assessmentType, row.dueDate(), row.assessmentDueDate(), row.maxPoints(),
                        course);
        var participation = row.participationId() == null ? null
                : new ParticipationDTO(row.participationId(), Boolean.TRUE.equals(row.testRun()), row.participationType(), row.state(), null, exercise);
        var submission = row.submissionId() == null ? null
                : new SubmissionDTO(row.submissionId(), Boolean.TRUE.equals(row.submitted()), row.submissionType(), row.submissionDate(), row.commitHash(), row.buildFailed(),
                        participation, "programming", false, null, null);
        var result = new ResultDTO(row.resultId(), row.completionDate(), row.successful(), row.score(), Boolean.TRUE.equals(row.rated()), participation, submission,
                row.assessmentType(), row.testCaseCount(), row.passedTestCaseCount(), row.codeIssueCount());
        return of(row, result);
    }

    /**
     * Converts a BuildJob into a FinishedBuildJobDTO
     *
     * @param buildJob to convert
     * @return the converted DTO
     */
    public static FinishedBuildJobDTO of(BuildJob buildJob) {
        return of(buildJob, buildJob.getResult() == null ? null : result(buildJob.getResult()));
    }

    private static FinishedBuildJobDTO of(FinishedJobRow row, ResultDTO resultDTO) {
        return new FinishedBuildJobDTO(row.jobBuildJobId(), row.jobName(), row.jobBuildAgentAddress(), row.jobParticipationId(), row.jobCourseId(), row.jobExerciseId(),
                row.jobBuildStatus(), row.jobRepositoryType(), row.jobRepositoryName(), row.jobTriggeredByPushTo(), row.jobBuildSubmissionDate(), row.jobBuildStartDate(),
                row.jobBuildCompletionDate(), row.jobCommitHash(), resultDTO, row.jobBuildAgentDisplayName());
    }

    private static FinishedBuildJobDTO of(BuildJob buildJob, ResultDTO resultDTO) {

        return new FinishedBuildJobDTO(buildJob.getBuildJobId(), buildJob.getName(), buildJob.getBuildAgentAddress(), buildJob.getParticipationId(), buildJob.getCourseId(),
                buildJob.getExerciseId(), buildJob.getBuildStatus(), buildJob.getRepositoryType(), buildJob.getRepositoryName(), buildJob.getTriggeredByPushTo(),
                buildJob.getBuildSubmissionDate(), buildJob.getBuildStartDate(), buildJob.getBuildCompletionDate(), buildJob.getCommitHash(), resultDTO,
                buildJob.getBuildAgentDisplayName());
    }
}
