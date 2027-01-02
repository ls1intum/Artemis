import { User } from 'app/account/user/user.model';
import { newExerciseModel } from 'app/course/shared/entities/course-content-response.dto';
import { Course } from 'app/course/shared/entities/course.model';
import { Exercise } from 'app/exercise/shared/entities/exercise/exercise.model';
import { ProgrammingExerciseStudentParticipation } from 'app/exercise/shared/entities/participation/programming-exercise-student-participation.model';
import { createSubmission } from 'app/exercise/shared/entities/participation/student-participation.dto';
import { StudentParticipation } from 'app/exercise/shared/entities/participation/student-participation.model';
import { Submission } from 'app/exercise/shared/entities/submission/submission.model';
import { Team } from 'app/exercise/shared/entities/team/team.model';
import { exerciseTypeByValue, initializationStateByValue, submissionExerciseTypeByValue, submissionTypeByValue } from 'app/exercise/shared/util/enum-by-value.util';
import { newParticipation, resultFromResponse, submissionFromResponse } from 'app/exercise/submission/submission-response.mapper';
import { convertDateStringFromServer } from 'app/foundation/util/date.utils';
import { hydrate } from 'app/foundation/util/deep-clone.util';
import { AssessmentQueueTeam as AssessmentQueueTeamResponse } from 'app/openapi/model/assessment-queue-team';
import { CourseWithTeamExercises } from 'app/openapi/model/course-with-team-exercises';
import { ExerciseType as ExerciseTypeResponse } from 'app/openapi/model/exercise-type';
import { SubmissionOverview } from 'app/openapi/model/submission-overview';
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
        // the server leaves out the list of a team without students
        students: dto.students?.map((student) => hydrate(new User(), student)) ?? [],
        createdDate: convertDateStringFromServer(dto.createdDate),
        lastModifiedDate: convertDateStringFromServer(dto.lastModifiedDate),
    });
}

export function assessmentQueueTeamFromResponse(dto: AssessmentQueueTeamResponse): AssessmentQueueTeam {
    return { participationId: dto.participationId, id: dto.id, shortName: dto.shortName, submission: submissionFromResponse(dto.submission) };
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

/** The submissions of an exercise all have the type of the exercise. */
function submissionFromOverview(dto: SubmissionOverview, exerciseType: ExerciseTypeResponse): Submission {
    const { submissionExerciseType: _, type, submissionDate, results, ...fields } = dto;
    return hydrate(createSubmission(submissionExerciseTypeByValue[exerciseType]), fields, {
        type: type && submissionTypeByValue[type],
        submissionDate: convertDateStringFromServer(submissionDate),
        results: results?.map(resultFromResponse),
    });
}
