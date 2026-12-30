import dayjs from 'dayjs/esm';
import { describe, expect, it } from 'vitest';
import { exerciseDetailsFromResponse, exerciseFromResponse, exerciseFromUpcomingExercise } from 'app/exercise/services/exercise-response.mapper';
import { Course } from 'app/course/shared/entities/course.model';
import { ExerciseType } from 'app/exercise/shared/entities/exercise/exercise.model';
import { ProgrammingExerciseStudentParticipation } from 'app/exercise/shared/entities/participation/programming-exercise-student-participation.model';
import { TutorParticipationStatus } from 'app/exercise/shared/entities/participation/tutor-participation.model';
import { FileUploadExercise } from 'app/fileupload/shared/entities/file-upload-exercise.model';
import { ModelingExercise } from 'app/modeling/shared/entities/modeling-exercise.model';
import { ExamContext } from 'app/openapi/model/exam-context';
import { ExerciseCourse } from 'app/openapi/model/exercise-course';
import { ExerciseDetailsExercise } from 'app/openapi/model/exercise-details-exercise';
import { ExerciseResponse } from 'app/openapi/model/exercise-response';
import { ProgrammingExercise } from 'app/programming/shared/entities/programming-exercise.model';
import { QuizExercise } from 'app/quiz/shared/entities/quiz-exercise.model';
import { TextExercise } from 'app/text/shared/entities/text-exercise.model';

/** A date of its own for every field, so that a test notices when two fields are swapped. */
function day(dayOfMonth: number): string {
    return dayjs.utc('2026-01-01T10:00:00Z').date(dayOfMonth).toISOString();
}

/** Reads the given date fields of a model. A field that is missing or still text becomes undefined. */
function convertedDates(model: object | undefined, dates: Record<string, string>) {
    return Object.fromEntries(
        Object.keys(dates).map((field) => {
            const value: unknown = model && Reflect.get(model, field);
            return [field, dayjs.isDayjs(value) ? value.toISOString() : undefined];
        }),
    );
}

function response(overrides: Partial<ExerciseResponse> = {}): ExerciseResponse {
    const type = overrides.type ?? 'text';
    return {
        id: 42,
        type,
        exerciseType: type,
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

function exam(overrides: Partial<ExamContext> = {}): ExamContext {
    return { id: 9, examMode: 'REAL', examWithAttendanceCheck: false, workingTime: 3600, examMaxPoints: 100, course: course(), ...overrides };
}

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
            exerciseType: expectedType,
            teamMode: false,
            visibleToStudents: true,
            allowComplaintsForAutomaticAssessments: false,
            secondCorrectionEnabled: false,
        });
    });

    it('converts every date of the exercise, its course, its exam and its variant group', () => {
        const exerciseDates = {
            releaseDate: day(1),
            startDate: day(2),
            dueDate: day(3),
            assessmentDueDate: day(4),
            exampleSolutionPublicationDate: day(5),
            latestExamEndDate: day(6),
            assessmentPossibleFrom: day(7),
            buildAndTestStudentSubmissionsAfterDueDate: day(8),
        };
        const courseDates = { startDate: day(9), endDate: day(10), enrollmentStartDate: day(11), enrollmentEndDate: day(12), unenrollmentEndDate: day(13) };
        const variantGroupDates = {
            releaseDate: day(14),
            startDate: day(15),
            dueDate: day(16),
            assessmentDueDate: day(17),
            exampleSolutionPublicationDate: day(18),
        };
        const examDates = {
            visibleDate: day(19),
            startDate: day(20),
            endDate: day(21),
            publishResultsDate: day(22),
            examStudentReviewStart: day(23),
            examStudentReviewEnd: day(24),
            examSummaryPublicationDate: day(25),
            exampleSolutionPublicationDate: day(26),
        };

        const courseExercise = exerciseFromResponse(
            response({ type: 'programming', ...exerciseDates, course: course(courseDates), exerciseVariantGroup: { id: 3, ...variantGroupDates } }),
        );
        const examExercise = exerciseFromResponse(response({ exerciseGroup: { id: 8, exam: exam(examDates) } }));

        expect(convertedDates(courseExercise, exerciseDates)).toEqual(exerciseDates);
        expect(convertedDates(courseExercise.course, courseDates)).toEqual(courseDates);
        expect(convertedDates(courseExercise.exerciseVariantGroup, variantGroupDates)).toEqual(variantGroupDates);
        expect(convertedDates(examExercise.exerciseGroup?.exam, examDates)).toEqual(examDates);
    });

    it('converts the participations of a programming exercise for the assessment dashboard', () => {
        const exercise = exerciseFromResponse(
            response({
                type: 'programming',
                templateParticipation: { id: 11, type: 'template', repositoryUri: 'https://artemis.example/git/ABC/abc-exercise.git', buildPlanId: 'ABC-BASE' },
                solutionParticipation: { id: 12, type: 'solution', repositoryUri: 'https://artemis.example/git/ABC/abc-solution.git', buildPlanId: 'ABC-SOLUTION' },
                tutorParticipations: [{ id: 13, status: 'TRAINED', trainedExampleSubmissions: [{ id: 14, usedForTutorial: true }] }],
            }),
        ) as ProgrammingExercise;

        expect(exercise.templateParticipation).toMatchObject({ id: 11, repositoryUri: 'https://artemis.example/git/ABC/abc-exercise.git', buildPlanId: 'ABC-BASE' });
        expect(exercise.solutionParticipation).toMatchObject({ id: 12, repositoryUri: 'https://artemis.example/git/ABC/abc-solution.git', buildPlanId: 'ABC-SOLUTION' });
        expect(exercise.tutorParticipations).toEqual([{ id: 13, status: TutorParticipationStatus.TRAINED, trainedExampleSubmissions: [{ id: 14, usedForTutorial: true }] }]);
    });

    it('does not fill the course and the exam with the defaults of new ones', () => {
        const converted = exerciseFromResponse(response({ exerciseGroup: { id: 8, exam: exam() } })).exerciseGroup?.exam;

        expect(converted?.course).toBeInstanceOf(Course);
        expect(converted?.course?.maxComplaints).toBeUndefined();
        expect(converted?.numberOfCorrectionRoundsInExam).toBeUndefined();
    });

    it('keeps the submissions of the participations and the build window of the details', () => {
        const dto: ExerciseDetailsExercise = {
            ...response({ type: 'programming' }),
            studentAssignedTeamIdComputed: false,
            submissionPolicy: { type: 'submission_penalty', submissionLimit: 5, exceedingPenalty: 1.5 },
            buildConfig: { advancedSettings: { buildTimeWindow: { start: day(1), end: day(2) } } },
            studentParticipations: [
                {
                    id: 1,
                    type: 'programming',
                    testRun: false,
                    attempt: 0,
                    submissions: [
                        { id: 2, submissionExerciseType: 'programming', submissionDate: day(3), results: [{ id: 3, completionDate: day(4), rated: true, exerciseId: 42 }] },
                    ],
                },
            ],
        };
        const exercise = exerciseDetailsFromResponse({ exercise: dto }).exercise as ProgrammingExercise;

        const participation = exercise.studentParticipations?.[0];
        expect(participation).toBeInstanceOf(ProgrammingExerciseStudentParticipation);
        expect(participation?.submissions?.[0].submissionDate?.toISOString()).toBe(day(3));
        expect(participation?.submissions?.[0].results?.[0].completionDate?.toISOString()).toBe(day(4));
        expect(exercise.submissionPolicy?.exceedingPenalty).toBe(1.5);
        expect(exercise.buildConfig?.advancedSettings?.buildTimeWindow?.start?.toISOString()).toBe(day(1));
        expect(exercise.buildConfig?.advancedSettings?.buildTimeWindow?.end?.toISOString()).toBe(day(2));
    });

    it('converts an upcoming exercise with its course', () => {
        const exercise = exerciseFromUpcomingExercise({ id: 4, type: 'quiz', title: 'Quiz', releaseDate: day(1), dueDate: day(2), course: { id: 7, title: 'Course' } });

        expect(exercise).toBeInstanceOf(QuizExercise);
        expect(exercise.releaseDate?.toISOString()).toBe(day(1));
        expect(exercise.dueDate?.toISOString()).toBe(day(2));
        expect(exercise.course).toEqual(expect.objectContaining({ id: 7, title: 'Course' }));
        expect(exercise.course?.complaintsEnabled).toBeUndefined();
    });
});
