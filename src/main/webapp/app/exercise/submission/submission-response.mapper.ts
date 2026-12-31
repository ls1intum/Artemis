import { User } from 'app/account/user/user.model';
import { toFeedback } from 'app/assessment/shared/util/feedback-response.util';
import { newExerciseModel } from 'app/course/shared/entities/course-content-response.dto';
import { ExerciseService } from 'app/exercise/services/exercise.service';
import { ParticipationType } from 'app/exercise/shared/entities/participation/participation.model';
import { ProgrammingExerciseStudentParticipation } from 'app/exercise/shared/entities/participation/programming-exercise-student-participation.model';
import { createSubmission } from 'app/exercise/shared/entities/participation/student-participation.dto';
import { StudentParticipation } from 'app/exercise/shared/entities/participation/student-participation.model';
import { Result } from 'app/exercise/shared/entities/result/result.model';
import { SubmissionExerciseType } from 'app/exercise/shared/entities/submission/submission-exercise-type.model';
import { Submission } from 'app/exercise/shared/entities/submission/submission.model';
import { Team } from 'app/exercise/shared/entities/team/team.model';
import {
    assessmentTypeByValue,
    exerciseTypeByValue,
    initializationStateByValue,
    languageByValue,
    submissionExerciseTypeByValue,
    submissionTypeByValue,
} from 'app/exercise/shared/util/enum-by-value.util';
import { convertDateStringFromServer } from 'app/foundation/util/date.utils';
import { hydrate } from 'app/foundation/util/deep-clone.util';
import { DetailedParticipation } from 'app/openapi/model/detailed-participation';
import { DetailedResult } from 'app/openapi/model/detailed-result';
import { DetailedSubmission } from 'app/openapi/model/detailed-submission';
import { ParticipantTeam } from 'app/openapi/model/participant-team';
import { ResultOverview } from 'app/openapi/model/result-overview';
import { SubmissionParticipation } from 'app/openapi/model/submission-participation';
import { SubmissionResponse } from 'app/openapi/model/submission-response';
import { SubmissionResult } from 'app/openapi/model/submission-result';

/** Converts a submission of the lists for the assessment dashboards and the import of example submissions. */
export function submissionFromResponse(dto: SubmissionResponse): Submission {
    const { participation, results, ...fields } = dto;
    return hydrate(submissionWithoutRelations(fields), {
        participation: participation && participationFromResponse(participation, submissionExerciseTypeByValue[dto.submissionExerciseType]),
        results: results?.map(resultWithFeedbackFromResponse),
    });
}

/** Converts a submission of the list for one participation. Every submission repeats the participation and its exercise. */
export function submissionFromDetails(dto: DetailedSubmission): Submission {
    const { participation, results, ...fields } = dto;
    return hydrate(submissionWithoutRelations(fields), {
        participation: participation && participationFromDetails(participation),
        results: results?.map((result) => hydrate(resultFromResponse(result), { assessor: result.assessor && hydrate(new User(), result.assessor) })),
    });
}

export function newParticipation(type: string): StudentParticipation {
    return type === ParticipationType.PROGRAMMING ? new ProgrammingExerciseStudentParticipation() : new StudentParticipation(ParticipationType.STUDENT);
}

export function resultFromResponse(dto: ResultOverview | SubmissionResult | DetailedResult): Result {
    return hydrate(new Result(), dto, {
        // The model starts with false. An assessment that is not finished has no value yet.
        successful: dto.successful,
        completionDate: convertDateStringFromServer(dto.completionDate),
        assessmentType: dto.assessmentType && assessmentTypeByValue[dto.assessmentType],
    });
}

function submissionWithoutRelations(dto: Omit<SubmissionResponse, 'participation' | 'results'> | Omit<DetailedSubmission, 'participation' | 'results'>): Submission {
    const { submissionExerciseType, type, submissionDate, language, submitted, ...fields } = dto;
    return hydrate(createSubmission(submissionExerciseTypeByValue[submissionExerciseType]), fields, {
        // The model starts with false. The server leaves the field out if it does not know the value.
        submitted,
        type: type && submissionTypeByValue[type],
        language: language && languageByValue[language],
        submissionDate: convertDateStringFromServer(submissionDate),
    });
}

function resultWithFeedbackFromResponse(dto: SubmissionResult): Result {
    return hydrate(resultFromResponse(dto), { assessor: dto.assessor && hydrate(new User(), dto.assessor), feedbacks: dto.feedbacks?.map(toFeedback) });
}

/** The submissions of a participation all have the type of its exercise. */
function participationFromResponse(dto: SubmissionParticipation, submissionExerciseType: SubmissionExerciseType): StudentParticipation {
    return hydrate(newParticipation(dto.type), {
        id: dto.id,
        testRun: dto.testRun,
        initializationState: dto.initializationState && initializationStateByValue[dto.initializationState],
        initializationDate: convertDateStringFromServer(dto.initializationDate),
        individualDueDate: convertDateStringFromServer(dto.individualDueDate),
        participantName: dto.participantName,
        submissions: dto.submissions?.map((submission) =>
            hydrate(createSubmission(submissionExerciseType), {
                id: submission.id,
                submitted: undefined,
                submissionDate: convertDateStringFromServer(submission.submissionDate),
                results: submission.results?.map(resultWithFeedbackFromResponse),
            }),
        ),
    });
}

/** Converts a participation of the exercise details, which carries its submissions but not its exercise. */
export function participationWithSubmissionsFromDetails(dto: DetailedParticipation): StudentParticipation {
    return hydrate(participationFromDetails(dto), { submissions: dto.submissions?.map(submissionFromDetails) });
}

function participationFromDetails(dto: DetailedParticipation): StudentParticipation {
    const { type, initializationState, initializationDate, individualDueDate, student, team, exercise, submissions: _, ...fields } = dto;
    return hydrate(newParticipation(type), fields, {
        initializationState: initializationState && initializationStateByValue[initializationState],
        initializationDate: convertDateStringFromServer(initializationDate),
        individualDueDate: convertDateStringFromServer(individualDueDate),
        student: student && hydrate(new User(), student),
        team: team && teamFromParticipant(team),
        // The screens read the ID of the exercise here, and the course for the access rights.
        exercise: ExerciseService.convertExerciseDatesFromServer(exercise && hydrate(newExerciseModel(exerciseTypeByValue[exercise.type]), exercise)),
    });
}

function teamFromParticipant(dto: ParticipantTeam): Team {
    return hydrate(new Team(), dto, {
        createdDate: convertDateStringFromServer(dto.createdDate),
        lastModifiedDate: convertDateStringFromServer(dto.lastModifiedDate),
        students: dto.students?.map((student) => hydrate(new User(), student)),
        owner: dto.owner && hydrate(new User(), dto.owner),
    });
}
