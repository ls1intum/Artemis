import { User } from 'app/account/user/user.model';
import { AssessmentType } from 'app/assessment/shared/entities/assessment-type.model';
import { newExerciseModel } from 'app/course/shared/entities/course-content-response.dto';
import { Course, Language } from 'app/course/shared/entities/course.model';
import { Exercise, ExerciseType } from 'app/exercise/shared/entities/exercise/exercise.model';
import { InitializationState, ParticipationType } from 'app/exercise/shared/entities/participation/participation.model';
import { ProgrammingExerciseStudentParticipation } from 'app/exercise/shared/entities/participation/programming-exercise-student-participation.model';
import { createSubmission } from 'app/exercise/shared/entities/participation/student-participation.dto';
import { StudentParticipation } from 'app/exercise/shared/entities/participation/student-participation.model';
import { Result } from 'app/exercise/shared/entities/result/result.model';
import { SubmissionExerciseType } from 'app/exercise/shared/entities/submission/submission-exercise-type.model';
import { SubmissionType } from 'app/exercise/shared/entities/submission/submission-type.model';
import { Submission } from 'app/exercise/shared/entities/submission/submission.model';
import { Team } from 'app/exercise/shared/entities/team/team.model';
import { convertDateStringFromServer } from 'app/foundation/util/date.utils';
import { hydrate } from 'app/foundation/util/deep-clone.util';
import { AssessmentQueueTeam as AssessmentQueueTeamResponse } from 'app/openapi/model/assessment-queue-team';
import { AssessmentType as AssessmentTypeResponse } from 'app/openapi/model/assessment-type';
import { CourseWithTeamExercises } from 'app/openapi/model/course-with-team-exercises';
import { ExerciseType as ExerciseTypeResponse } from 'app/openapi/model/exercise-type';
import { InitializationState as InitializationStateResponse } from 'app/openapi/model/initialization-state';
import { Language as LanguageResponse } from 'app/openapi/model/language';
import { ResultOverview } from 'app/openapi/model/result-overview';
import { SubmissionOverview } from 'app/openapi/model/submission-overview';
import { SubmissionParticipation } from 'app/openapi/model/submission-participation';
import { SubmissionResponse } from 'app/openapi/model/submission-response';
import { SubmissionResult } from 'app/openapi/model/submission-result';
import { SubmissionType as SubmissionTypeResponse } from 'app/openapi/model/submission-type';
import { Team as TeamReference } from 'app/openapi/model/team';
import { TeamExercise } from 'app/openapi/model/team-exercise';
import { TeamImport } from 'app/openapi/model/team-import';
import { TeamInput } from 'app/openapi/model/team-input';
import { TeamParticipation } from 'app/openapi/model/team-participation';
import { TeamResponse } from 'app/openapi/model/team-response';

/** A team with the submission that the assessment dashboard lists for it. */
export interface AssessmentQueueTeam {
    participationId: number;
    id: number;
    shortName?: string;
    submission: Submission;
}

const exerciseTypeByValue: Record<ExerciseTypeResponse, ExerciseType> = {
    programming: ExerciseType.PROGRAMMING,
    modeling: ExerciseType.MODELING,
    text: ExerciseType.TEXT,
    'file-upload': ExerciseType.FILE_UPLOAD,
    quiz: ExerciseType.QUIZ,
};

const submissionExerciseTypeByValue: Record<ExerciseTypeResponse, SubmissionExerciseType> = {
    programming: SubmissionExerciseType.PROGRAMMING,
    modeling: SubmissionExerciseType.MODELING,
    text: SubmissionExerciseType.TEXT,
    'file-upload': SubmissionExerciseType.FILE_UPLOAD,
    quiz: SubmissionExerciseType.QUIZ,
};

const submissionTypeByValue: Record<SubmissionTypeResponse, SubmissionType> = {
    MANUAL: SubmissionType.MANUAL,
    TIMEOUT: SubmissionType.TIMEOUT,
    TEST: SubmissionType.TEST,
    OTHER: SubmissionType.OTHER,
    INSTRUCTOR: SubmissionType.INSTRUCTOR,
    EXTERNAL: SubmissionType.EXTERNAL,
};

const assessmentTypeByValue: Record<AssessmentTypeResponse, AssessmentType> = {
    AUTOMATIC: AssessmentType.AUTOMATIC,
    SEMI_AUTOMATIC: AssessmentType.SEMI_AUTOMATIC,
    MANUAL: AssessmentType.MANUAL,
    AUTOMATIC_ATHENA: AssessmentType.AUTOMATIC_ATHENA,
};

const initializationStateByValue: Record<InitializationStateResponse, InitializationState> = {
    UNINITIALIZED: InitializationState.UNINITIALIZED,
    REPO_COPIED: InitializationState.REPO_COPIED,
    REPO_CONFIGURED: InitializationState.REPO_CONFIGURED,
    INACTIVE: InitializationState.INACTIVE,
    BUILD_PLAN_COPIED: InitializationState.BUILD_PLAN_COPIED,
    BUILD_PLAN_CONFIGURED: InitializationState.BUILD_PLAN_CONFIGURED,
    INITIALIZED: InitializationState.INITIALIZED,
    FINISHED: InitializationState.FINISHED,
};

const languageByValue: Record<LanguageResponse, Language> = {
    ENGLISH: Language.ENGLISH,
    GERMAN: Language.GERMAN,
};

/** The students and the owner are sent as IDs. */
export function toTeamInput(team: Team): TeamInput {
    return {
        id: team.id,
        name: team.name ?? '',
        shortName: team.shortName ?? '',
        image: team.image,
        students: team.students?.map((student) => student.id).filter((id) => id !== undefined) ?? [],
        ownerId: team.owner?.id,
    };
}

/** The students are identified by login or registration number, because teams from a file have no user IDs. */
export function toTeamImport(team: Team): TeamImport {
    return {
        name: team.name ?? '',
        shortName: team.shortName ?? '',
        image: team.image,
        students: team.students?.map((student) => ({ login: student.login, visibleRegistrationNumber: student.visibleRegistrationNumber })) ?? [],
    };
}

export function teamFromResponse(dto: TeamResponse): Team {
    return hydrate(new Team(), dto, {
        owner: dto.owner && hydrate(new User(), dto.owner),
        students: dto.students?.map((student) => hydrate(new User(), student)),
        createdDate: convertDateStringFromServer(dto.createdDate),
        lastModifiedDate: convertDateStringFromServer(dto.lastModifiedDate),
    });
}

export function assessmentQueueTeamFromResponse(dto: AssessmentQueueTeamResponse): AssessmentQueueTeam {
    return { participationId: dto.participationId, id: dto.id, shortName: dto.shortName, submission: submissionFromQueue(dto.submission) };
}

export function courseFromTeamExercises(dto: CourseWithTeamExercises): Course {
    return hydrate(new Course(), { id: dto.id, exercises: dto.exercises?.map(exerciseFromTeamExercise) });
}

function exerciseFromTeamExercise(dto: TeamExercise): Exercise {
    return hydrate(newExerciseModel(exerciseTypeByValue[dto.type]), {
        id: dto.id,
        title: dto.title,
        releaseDate: convertDateStringFromServer(dto.releaseDate),
        dueDate: convertDateStringFromServer(dto.dueDate),
        teams: dto.teams?.map(teamFromReference),
        studentParticipations: dto.studentParticipations?.map((participation) => participationFromTeamExercise(participation, dto.type)),
    });
}

function teamFromReference(dto: TeamReference): Team {
    return hydrate(new Team(), dto, { students: dto.students?.map((student) => hydrate(new User(), student)) });
}

function participationFromTeamExercise(dto: TeamParticipation, exerciseType: ExerciseTypeResponse): StudentParticipation {
    const { type, initializationState, initializationDate, individualDueDate, repositoryUri, team, submissions, ...fields } = dto;
    const participation = newParticipation(type);
    if (participation instanceof ProgrammingExerciseStudentParticipation) {
        participation.repositoryUri = repositoryUri;
    }
    return hydrate(participation, fields, {
        initializationState: initializationState && initializationStateByValue[initializationState],
        initializationDate: convertDateStringFromServer(initializationDate),
        individualDueDate: convertDateStringFromServer(individualDueDate),
        team: team && teamFromReference(team),
        submissions: submissions?.map((submission) => submissionFromOverview(submission, exerciseType)),
    });
}

function newParticipation(type: string): StudentParticipation {
    return type === ParticipationType.PROGRAMMING ? new ProgrammingExerciseStudentParticipation() : new StudentParticipation(ParticipationType.STUDENT);
}

/** The submissions of an exercise all have the type of the exercise. */
function submissionFromOverview(dto: SubmissionOverview, exerciseType: ExerciseTypeResponse): Submission {
    const { submissionExerciseType: _, type, submissionDate, results, ...fields } = dto;
    return hydrate(createSubmission(submissionExerciseTypeByValue[exerciseType]), fields, {
        type: type && submissionTypeByValue[type],
        submissionDate: convertDateStringFromServer(submissionDate),
        results: results?.map(resultFromResponse),
    });
}

/** The server lists neither the feedback of a submission nor the other submissions of its participation here. */
function submissionFromQueue(dto: SubmissionResponse): Submission {
    const { submissionExerciseType, type, submissionDate, participation, results, language, ...fields } = dto;
    return hydrate(createSubmission(submissionExerciseTypeByValue[submissionExerciseType]), fields, {
        type: type && submissionTypeByValue[type],
        language: language && languageByValue[language],
        submissionDate: convertDateStringFromServer(submissionDate),
        participation: participation && participationFromQueue(participation),
        results: results?.map((result) => hydrate(resultFromResponse(result), { assessor: result.assessor && hydrate(new User(), result.assessor), feedbacks: undefined })),
    });
}

function participationFromQueue(dto: SubmissionParticipation): StudentParticipation {
    return hydrate(newParticipation(dto.type), {
        id: dto.id,
        testRun: dto.testRun,
        initializationState: dto.initializationState && initializationStateByValue[dto.initializationState],
        initializationDate: convertDateStringFromServer(dto.initializationDate),
        individualDueDate: convertDateStringFromServer(dto.individualDueDate),
        participantName: dto.participantName,
    });
}

function resultFromResponse(dto: ResultOverview | SubmissionResult): Result {
    return hydrate(new Result(), dto, {
        // The model starts with false. An assessment that is not finished has no value yet.
        successful: dto.successful,
        completionDate: convertDateStringFromServer(dto.completionDate),
        assessmentType: dto.assessmentType && assessmentTypeByValue[dto.assessmentType],
    });
}
