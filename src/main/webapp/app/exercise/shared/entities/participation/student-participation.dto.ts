import { User } from 'app/account/user/user.model';
import { addPublicFilePrefix } from 'app/app.constants';
import { ParticipationType } from 'app/exercise/shared/entities/participation/participation.model';
import { ProgrammingExerciseStudentParticipation } from 'app/exercise/shared/entities/participation/programming-exercise-student-participation.model';
import { StudentParticipation } from 'app/exercise/shared/entities/participation/student-participation.model';
import { Result } from 'app/exercise/shared/entities/result/result.model';
import { Submission } from 'app/exercise/shared/entities/submission/submission.model';
import { SubmissionExerciseType } from 'app/exercise/shared/entities/submission/submission-exercise-type.model';
import { Team } from 'app/exercise/shared/entities/team/team.model';
import { assessmentTypeByValue, initializationStateByValue, languageByValue, submissionExerciseTypeByValue } from 'app/exercise/shared/util/enum-by-value.util';
import { convertDateStringFromServer } from 'app/foundation/util/date.utils';
import { hydrate } from 'app/foundation/util/deep-clone.util';
import { FileUploadSubmission } from 'app/fileupload/shared/entities/file-upload-submission.model';
import { ModelingSubmission } from 'app/modeling/shared/entities/modeling-submission.model';
import { ProgrammingSubmission } from 'app/programming/shared/entities/programming-submission.model';
import { ParticipationSubmission } from 'app/openapi/model/participation-submission';
import { ParticipationSubmissionResult } from 'app/openapi/model/participation-submission-result';
import { StudentParticipation as StudentParticipationResponse } from 'app/openapi/model/student-participation';
import { Team as TeamResponse } from 'app/openapi/model/team';
import { QuizSubmission } from 'app/quiz/shared/entities/quiz-submission.model';
import { TextSubmission } from 'app/text/shared/entities/text-submission.model';

/**
 * Converts a participation wire DTO into the existing component-facing model and reconnects its nested relationships.
 */
export function fromStudentParticipationDTO(dto: StudentParticipationResponse): StudentParticipation {
    const participation = dto.type === ParticipationType.PROGRAMMING ? new ProgrammingExerciseStudentParticipation() : new StudentParticipation(ParticipationType.STUDENT);
    participation.id = dto.id;
    participation.initializationState = dto.initializationState && initializationStateByValue[dto.initializationState];
    participation.initializationDate = convertDateStringFromServer(dto.initializationDate);
    participation.individualDueDate = convertDateStringFromServer(dto.individualDueDate);
    participation.presentationScore = dto.presentationScore;
    participation.testRun = dto.testRun;
    participation.participantName = dto.participantName;
    participation.participantIdentifier = dto.participantIdentifier;
    participation.student = dto.student ? hydrate(new User(), dto.student) : undefined;
    participation.team = dto.team ? fromTeamDTO(dto.team) : undefined;

    if (participation instanceof ProgrammingExerciseStudentParticipation) {
        participation.repositoryUri = dto.repositoryUri;
        participation.buildPlanId = dto.buildPlanId;
        participation.branch = dto.branch;
    }

    participation.submissions = dto.submissions?.map(fromParticipationSubmissionDTO);
    participation.submissions?.forEach((submission) => {
        submission.participation = participation;
        submission.results?.forEach((result) => (result.submission = submission));
    });
    return participation;
}

function fromTeamDTO(dto: TeamResponse): Team {
    const team = new Team();
    team.id = dto.id;
    team.name = dto.name;
    team.shortName = dto.shortName;
    team.students = dto.students?.map((student) => hydrate(new User(), student));
    return team;
}

function fromParticipationSubmissionDTO(dto: ParticipationSubmission): Submission {
    const submission = createSubmission(submissionExerciseTypeByValue[dto.submissionExerciseType]);
    submission.id = dto.id;
    submission.submitted = dto.submitted;
    submission.submissionDate = convertDateStringFromServer(dto.submissionDate);
    submission.results = dto.results?.map(fromParticipationSubmissionResultDTO);
    if (submission instanceof ProgrammingSubmission) {
        submission.commitHash = dto.commitHash;
    } else if (submission instanceof TextSubmission) {
        submission.text = dto.text;
        submission.language = dto.language && languageByValue[dto.language];
    } else if (submission instanceof ModelingSubmission) {
        submission.model = dto.model;
        submission.explanationText = dto.explanationText;
    } else if (submission instanceof FileUploadSubmission) {
        submission.filePath = dto.filePath;
        submission.filePathUrl = addPublicFilePrefix(dto.filePath);
    }
    return submission;
}

export function createSubmission(type: SubmissionExerciseType): Submission {
    switch (type) {
        case SubmissionExerciseType.PROGRAMMING:
            return new ProgrammingSubmission();
        case SubmissionExerciseType.MODELING:
            return new ModelingSubmission();
        case SubmissionExerciseType.QUIZ:
            return new QuizSubmission();
        case SubmissionExerciseType.TEXT:
            return new TextSubmission();
        case SubmissionExerciseType.FILE_UPLOAD:
            return new FileUploadSubmission();
        default:
            throw new Error(`Unsupported submission exercise type: ${String(type)}`);
    }
}

function fromParticipationSubmissionResultDTO(dto: ParticipationSubmissionResult): Result {
    const result = new Result();
    result.id = dto.id;
    result.completionDate = convertDateStringFromServer(dto.completionDate);
    result.successful = dto.successful;
    result.score = dto.score;
    result.rated = dto.rated;
    result.assessmentType = dto.assessmentType && assessmentTypeByValue[dto.assessmentType];
    result.testCaseCount = dto.testCaseCount;
    result.passedTestCaseCount = dto.passedTestCaseCount;
    result.codeIssueCount = dto.codeIssueCount;
    return result;
}
