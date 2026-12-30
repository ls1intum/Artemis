import dayjs from 'dayjs/esm';
import { describe, expect, it } from 'vitest';
import { exerciseDetailsFromResponse, exerciseFromResponse, exerciseFromUpcomingExercise } from 'app/exercise/services/exercise-response.mapper';
import { Course } from 'app/course/shared/entities/course.model';
import { ExerciseType } from 'app/exercise/shared/entities/exercise/exercise.model';
import { ProgrammingExerciseStudentParticipation } from 'app/exercise/shared/entities/participation/programming-exercise-student-participation.model';
import { FileUploadExercise } from 'app/fileupload/shared/entities/file-upload-exercise.model';
import { ModelingExercise } from 'app/modeling/shared/entities/modeling-exercise.model';
import { ExerciseCourse } from 'app/openapi/model/exercise-course';
import { ExerciseDetailsExercise } from 'app/openapi/model/exercise-details-exercise';
import { ExerciseGroupContext } from 'app/openapi/model/exercise-group-context';
import { ExerciseResponse } from 'app/openapi/model/exercise-response';
import { ProgrammingExercise } from 'app/programming/shared/entities/programming-exercise.model';
import { QuizExercise } from 'app/quiz/shared/entities/quiz-exercise.model';
import { TextExercise } from 'app/text/shared/entities/text-exercise.model';

const date = '2026-01-01T10:00:00Z';

function response(overrides: Partial<ExerciseResponse> = {}): ExerciseResponse {
    return {
        id: 42,
        type: 'text',
        exerciseType: 'text',
        teamMode: false,
        visibleToStudents: true,
        allowComplaintsForAutomaticAssessments: false,
        secondCorrectionEnabled: false,
        ...overrides,
    };
}

function course(overrides: Partial<ExerciseCourse> = {}): ExerciseCourse {
    return {
        id: 7,
        testCourse: false,
        onlineCourse: false,
        maxComplaintTimeDays: 0,
        maxComplaintTextLimit: 100,
        maxComplaintResponseTextLimit: 100,
        complaintsEnabled: false,
        requestMoreFeedbackEnabled: false,
        maxRequestMoreFeedbackTimeDays: 0,
        unenrollmentEnabled: false,
        onboardingDone: true,
        learningPathsEnabled: false,
        ...overrides,
    };
}

const exerciseGroup: ExerciseGroupContext = {
    id: 8,
    exam: { id: 9, examMode: 'REAL', examWithAttendanceCheck: false, workingTime: 3600, examMaxPoints: 100, endDate: date, course: course() },
};

describe('exercise response mapper', () => {
    it.each([
        ['text', TextExercise, ExerciseType.TEXT],
        ['modeling', ModelingExercise, ExerciseType.MODELING],
        ['programming', ProgrammingExercise, ExerciseType.PROGRAMMING],
        ['quiz', QuizExercise, ExerciseType.QUIZ],
        ['file-upload', FileUploadExercise, ExerciseType.FILE_UPLOAD],
    ] as const)('creates the model of a %s exercise without values that the server left out', (type, model, expectedType) => {
        const exercise = exerciseFromResponse(response({ type }));

        expect(exercise).toBeInstanceOf(model);
        const set = Object.entries(exercise).filter(([, value]) => value !== undefined);
        expect(Object.fromEntries(set)).toEqual({
            id: 42,
            type: expectedType,
            exerciseType: 'text',
            teamMode: false,
            visibleToStudents: true,
            allowComplaintsForAutomaticAssessments: false,
            secondCorrectionEnabled: false,
        });
    });

    it('converts every date of the exercise, its course, its exam and its variant group', () => {
        const courseExercise = exerciseFromResponse(
            response({
                type: 'programming',
                releaseDate: date,
                startDate: date,
                dueDate: date,
                assessmentDueDate: date,
                exampleSolutionPublicationDate: date,
                latestExamEndDate: date,
                assessmentPossibleFrom: date,
                buildAndTestStudentSubmissionsAfterDueDate: date,
                course: course({ startDate: date, endDate: date, enrollmentStartDate: date, enrollmentEndDate: date, unenrollmentEndDate: date }),
                exerciseVariantGroup: { id: 3, dueDate: date },
            }),
        ) as ProgrammingExercise;

        const dates = [
            courseExercise.releaseDate,
            courseExercise.startDate,
            courseExercise.dueDate,
            courseExercise.assessmentDueDate,
            courseExercise.exampleSolutionPublicationDate,
            courseExercise.latestExamEndDate,
            courseExercise.assessmentPossibleFrom,
            courseExercise.buildAndTestStudentSubmissionsAfterDueDate,
            courseExercise.course?.startDate,
            courseExercise.course?.endDate,
            courseExercise.course?.enrollmentStartDate,
            courseExercise.course?.enrollmentEndDate,
            courseExercise.course?.unenrollmentEndDate,
            courseExercise.exerciseVariantGroup?.dueDate,
            exerciseFromResponse(response({ exerciseGroup })).exerciseGroup?.exam?.endDate,
        ];
        dates.forEach((converted) => expect(dayjs.isDayjs(converted)).toBe(true));
    });

    it('does not fill the course and the exam with the defaults of new ones', () => {
        const exam = exerciseFromResponse(response({ exerciseGroup })).exerciseGroup?.exam;

        expect(exam?.course).toBeInstanceOf(Course);
        expect(exam?.course?.maxComplaints).toBeUndefined();
        expect(exam?.numberOfCorrectionRoundsInExam).toBeUndefined();
    });

    it('keeps the submissions of the participations and the build window of the details', () => {
        const dto: ExerciseDetailsExercise = {
            ...response({ type: 'programming' }),
            studentAssignedTeamIdComputed: false,
            submissionPolicy: { type: 'submission_penalty', submissionLimit: 5, exceedingPenalty: 1.5 },
            buildConfig: { advancedSettings: { buildTimeWindow: { start: date, end: date } } },
            studentParticipations: [
                {
                    id: 1,
                    type: 'programming',
                    testRun: false,
                    attempt: 0,
                    submissions: [{ id: 2, submissionExerciseType: 'programming', submissionDate: date, results: [{ id: 3, completionDate: date, rated: true, exerciseId: 42 }] }],
                },
            ],
        };
        const exercise = exerciseDetailsFromResponse({ exercise: dto }).exercise as ProgrammingExercise;

        const participation = exercise.studentParticipations?.[0];
        expect(participation).toBeInstanceOf(ProgrammingExerciseStudentParticipation);
        expect(participation?.submissions?.[0].submissionDate?.isSame(date)).toBe(true);
        expect(participation?.submissions?.[0].results?.[0].completionDate?.isSame(date)).toBe(true);
        expect(exercise.submissionPolicy?.exceedingPenalty).toBe(1.5);
        expect(exercise.buildConfig?.advancedSettings?.buildTimeWindow?.start?.isSame(date)).toBe(true);
        expect(exercise.buildConfig?.advancedSettings?.buildTimeWindow?.end?.isSame(date)).toBe(true);
    });

    it('converts an upcoming exercise with its course', () => {
        const exercise = exerciseFromUpcomingExercise({ id: 4, type: 'quiz', title: 'Quiz', dueDate: date, course: { id: 7, title: 'Course' } });

        expect(exercise).toBeInstanceOf(QuizExercise);
        expect(exercise.dueDate?.isSame(date)).toBe(true);
        expect(exercise.course).toEqual(expect.objectContaining({ id: 7, title: 'Course' }));
        expect(exercise.course?.complaintsEnabled).toBeUndefined();
    });
});
