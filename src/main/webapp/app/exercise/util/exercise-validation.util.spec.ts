import { describe, expect, it } from 'vitest';
import { signal } from '@angular/core';
import dayjs from 'dayjs/esm';
import { TextExercise } from 'app/text/shared/entities/text-exercise.model';
import { Exercise, ExerciseMode, IncludedInOverallScore } from 'app/exercise/shared/entities/exercise/exercise.model';
import { TeamAssignmentConfig } from 'app/exercise/shared/entities/team/team-assignment-config.model';
import {
    ExerciseValidationViewState,
    getCommonExerciseInvalidReasons,
    getGeneralSectionInvalidReasons,
    getGradingSectionInvalidReasons,
    getModeSectionInvalidReasons,
    getPlagiarismInvalidReasons,
    getScheduleSectionInvalidReasons,
} from 'app/exercise/util/exercise-validation.util';
import { InvalidTimelineItem } from 'app/shared-ui/timeline/timeline.component';
import { ExerciseUpdatePlagiarismComponent } from 'app/plagiarism/manage/exercise-update-plagiarism/exercise-update-plagiarism.component';

describe('ExerciseValidationUtil', () => {
    const validViewState = (): ExerciseValidationViewState => ({
        isExamMode: false,
        minTitleLength: 3,
        isTitleDisallowed: false,
        isChannelNameRequired: true,
        timelineStatus: { valid: true, empty: false, invalidItems: [] },
    });

    const validExercise = (): Exercise => {
        const exercise = new TextExercise(undefined, undefined);
        exercise.title = 'Valid title';
        exercise.channelName = 'valid-title';
        exercise.mode = ExerciseMode.INDIVIDUAL;
        exercise.includedInOverallScore = IncludedInOverallScore.INCLUDED_COMPLETELY;
        exercise.maxPoints = 10;
        exercise.bonusPoints = 0;
        return exercise;
    };

    const dueDateItem: InvalidTimelineItem = {
        labelStringKey: 'artemisApp.exercise.dueDate',
        reasonKey: 'artemisApp.exercise.form.timeline.order',
        dateName: 'Due Date',
        elementId: 'datepicker-2',
    };

    const translateKeys = (exercise: Exercise, viewState: ExerciseValidationViewState) => getCommonExerciseInvalidReasons(exercise, viewState).map((reason) => reason.translateKey);

    it('should report no reason for a fully valid exercise', () => {
        expect(getCommonExerciseInvalidReasons(validExercise(), validViewState())).toEqual([]);
    });

    describe('title', () => {
        it('should report a missing title', () => {
            const exercise = validExercise();
            exercise.title = undefined;

            expect(translateKeys(exercise, validViewState())).toEqual(['artemisApp.exercise.form.title.undefined']);
        });

        it('should report an empty title', () => {
            const exercise = validExercise();
            exercise.title = '';

            expect(translateKeys(exercise, validViewState())).toEqual(['artemisApp.exercise.form.title.undefined']);
        });

        it('should report a title shorter than the minimum', () => {
            const exercise = validExercise();
            exercise.title = 'ab';

            expect(getCommonExerciseInvalidReasons(exercise, validViewState())).toEqual([
                {
                    translateKey: 'artemisApp.exercise.form.title.minlength',
                    translateValues: { min: 3 },
                    field: { labelKey: 'artemisApp.lecture.title', elementId: 'field_title' },
                },
            ]);
        });

        it('should not enforce a minimum length when none is configured', () => {
            const exercise = validExercise();
            exercise.title = 'ab';

            expect(translateKeys(exercise, { ...validViewState(), minTitleLength: undefined })).toEqual([]);
        });

        it('should report a title already used by another exercise', () => {
            expect(translateKeys(validExercise(), { ...validViewState(), isTitleDisallowed: true })).toEqual(['artemisApp.exercise.form.title.disallowedValue']);
        });
    });

    describe('channel name', () => {
        it('should report a missing channel name when one is required', () => {
            const exercise = validExercise();
            exercise.channelName = '';

            expect(translateKeys(exercise, validViewState())).toEqual(['artemisApp.exercise.form.channelName.empty']);
        });

        it('should ignore a missing channel name when none is required', () => {
            const exercise = validExercise();
            exercise.channelName = undefined;

            expect(translateKeys(exercise, { ...validViewState(), isChannelNameRequired: false })).toEqual([]);
        });
    });

    describe('points', () => {
        it('should report missing points', () => {
            const exercise = validExercise();
            exercise.maxPoints = undefined;

            expect(translateKeys(exercise, validViewState())).toEqual(['artemisApp.exercise.form.points.undefined']);
        });

        it('should report a null points value as missing', () => {
            const exercise = validExercise();
            exercise.maxPoints = null as unknown as number;

            expect(translateKeys(exercise, validViewState())).toEqual(['artemisApp.exercise.form.points.undefined']);
        });

        it('should report points below the minimum', () => {
            const exercise = validExercise();
            exercise.maxPoints = 0;

            expect(translateKeys(exercise, validViewState())).toEqual(['artemisApp.exercise.form.points.customMin']);
        });

        it('should report points above the maximum', () => {
            const exercise = validExercise();
            exercise.maxPoints = 10000;

            expect(translateKeys(exercise, validViewState())).toEqual(['artemisApp.exercise.form.points.customMax']);
        });

        it('should accept points at the maximum boundary', () => {
            const exercise = validExercise();
            exercise.maxPoints = 9999;

            expect(translateKeys(exercise, validViewState())).toEqual([]);
        });
    });

    describe('bonus points', () => {
        it('should report missing bonus points when the exercise is included completely', () => {
            const exercise = validExercise();
            exercise.bonusPoints = undefined;

            expect(translateKeys(exercise, validViewState())).toEqual(['artemisApp.exercise.form.bonusPoints.undefined']);
        });

        it('should report a null bonus points value as missing', () => {
            const exercise = validExercise();
            exercise.bonusPoints = null as unknown as number;

            expect(translateKeys(exercise, validViewState())).toEqual(['artemisApp.exercise.form.bonusPoints.undefined']);
        });

        it('should not require bonus points when the exercise is not included completely', () => {
            const exercise = validExercise();
            exercise.includedInOverallScore = IncludedInOverallScore.INCLUDED_AS_BONUS;
            exercise.bonusPoints = undefined;

            expect(translateKeys(exercise, validViewState())).toEqual([]);
        });

        it('should report bonus points outside the allowed range', () => {
            const exercise = validExercise();
            exercise.bonusPoints = -1;

            expect(translateKeys(exercise, validViewState())).toEqual(['artemisApp.exercise.form.bonusPoints.customMin']);

            exercise.bonusPoints = 10000;

            expect(translateKeys(exercise, validViewState())).toEqual(['artemisApp.exercise.form.bonusPoints.customMax']);
        });

        // The forms hide the input once the score stops including it, so an out-of-range leftover would block a save
        // the user can no longer unblock — and every save path resets the value to 0 before it reaches the server.
        it.each([IncludedInOverallScore.INCLUDED_AS_BONUS, IncludedInOverallScore.NOT_INCLUDED])(
            'should stop enforcing bonus points bounds once the score is %s',
            (includedInOverallScore) => {
                const exercise = validExercise();
                exercise.includedInOverallScore = includedInOverallScore;

                exercise.bonusPoints = 10000;
                expect(translateKeys(exercise, validViewState())).toEqual([]);

                exercise.bonusPoints = -1;
                expect(translateKeys(exercise, validViewState())).toEqual([]);
            },
        );

        it('should release the block when an invalid bonus value stops applying, and restore it on the way back', () => {
            const exercise = validExercise();
            exercise.bonusPoints = -1;

            expect(translateKeys(exercise, validViewState())).toEqual(['artemisApp.exercise.form.bonusPoints.customMin']);

            exercise.includedInOverallScore = IncludedInOverallScore.NOT_INCLUDED;
            expect(translateKeys(exercise, validViewState())).toEqual([]);

            exercise.includedInOverallScore = IncludedInOverallScore.INCLUDED_COMPLETELY;
            expect(translateKeys(exercise, validViewState())).toEqual(['artemisApp.exercise.form.bonusPoints.customMin']);
        });
    });

    describe('team size', () => {
        const teamExercise = (minTeamSize?: number, maxTeamSize?: number): Exercise => {
            const exercise = validExercise();
            exercise.mode = ExerciseMode.TEAM;
            exercise.teamAssignmentConfig = new TeamAssignmentConfig();
            exercise.teamAssignmentConfig.minTeamSize = minTeamSize;
            exercise.teamAssignmentConfig.maxTeamSize = maxTeamSize;
            return exercise;
        };

        it('should ignore team size for individual exercises', () => {
            expect(translateKeys(validExercise(), validViewState())).toEqual([]);
        });

        it('should report missing team sizes', () => {
            expect(translateKeys(teamExercise(undefined, undefined), validViewState())).toEqual([
                'artemisApp.exercise.form.minTeamSize.required',
                'artemisApp.exercise.form.maxTeamSize.required',
            ]);
        });

        it('should report team sizes outside the allowed range', () => {
            expect(translateKeys(teamExercise(0, 100), validViewState())).toEqual(['artemisApp.exercise.form.minTeamSize.min', 'artemisApp.exercise.form.maxTeamSize.max']);
        });

        it('should report a minimum above the maximum at the minimum', () => {
            expect(getModeSectionInvalidReasons(teamExercise(5, 2))).toEqual([
                {
                    translateKey: 'artemisApp.exercise.form.minTeamSize.greaterThanMax',
                    translateValues: {},
                    field: { labelKey: 'artemisApp.exercise.teamAssignmentConfig.teamSize', elementId: 'field_minTeamSize' },
                },
            ]);
            expect(getModeSectionInvalidReasons(teamExercise(2, 2))).toEqual([]);
        });

        it('should accept valid team sizes', () => {
            expect(translateKeys(teamExercise(1, 5), validViewState())).toEqual([]);
        });

        it('should accept a team size at the maximum boundary', () => {
            expect(translateKeys(teamExercise(1, 99), validViewState())).toEqual([]);
        });
    });

    describe('timeline and example solution publication date', () => {
        it('should forward the timeline reasons with the offending date name', () => {
            const viewState: ExerciseValidationViewState = {
                ...validViewState(),
                timelineStatus: {
                    valid: false,
                    empty: true,
                    invalidItems: [dueDateItem],
                },
            };

            expect(getCommonExerciseInvalidReasons(validExercise(), viewState)).toEqual([
                {
                    translateKey: 'artemisApp.exercise.form.timeline.order',
                    translateValues: { dateName: 'Due Date' },
                    field: { labelKey: 'artemisApp.exercise.dueDate', elementId: 'datepicker-2' },
                },
            ]);
        });

        it('should report an example solution publication date before an earlier date of the exercise', () => {
            const exercise = validExercise();
            exercise.dueDate = dayjs().add(2, 'days');
            exercise.exampleSolutionPublicationDate = exercise.dueDate.subtract(1, 'day');

            expect(translateKeys(exercise, validViewState())).toEqual(['artemisApp.exercise.exampleSolutionPublicationDateError']);
        });

        it('should take the ordering error from the dates, not from the flag the date validation of the exercise service leaves behind', () => {
            const exercise = validExercise();
            exercise.dueDate = dayjs().add(2, 'days');
            exercise.exampleSolutionPublicationDate = exercise.dueDate.add(1, 'day');
            exercise.exampleSolutionPublicationDateError = true;

            expect(translateKeys(exercise, validViewState())).toEqual([]);
        });

        it('should report a malformed example solution publication date through the timeline', () => {
            const viewState: ExerciseValidationViewState = {
                ...validViewState(),
                timelineStatus: {
                    valid: false,
                    empty: false,
                    invalidItems: [
                        {
                            labelStringKey: 'artemisApp.exercise.exampleSolutionPublicationDate',
                            reasonKey: 'artemisApp.exercise.form.timeline.invalidInput',
                            dateName: 'Example Solution Publication Date',
                            elementId: 'datepicker-4',
                        },
                    ],
                },
            };

            expect(getCommonExerciseInvalidReasons(validExercise(), viewState)).toEqual([
                {
                    translateKey: 'artemisApp.exercise.form.timeline.invalidInput',
                    translateValues: { dateName: 'Example Solution Publication Date' },
                    field: { labelKey: 'artemisApp.exercise.exampleSolutionPublicationDate', elementId: 'datepicker-4' },
                },
            ]);
        });

        it('should still report an invalid title in exam mode', () => {
            const exercise = validExercise();
            exercise.title = undefined;

            expect(translateKeys(exercise, { ...validViewState(), isExamMode: true })).toEqual(['artemisApp.exercise.form.title.undefined']);
        });

        it('should skip timeline and solution date checks in exam mode', () => {
            const exercise = validExercise();
            exercise.exampleSolutionPublicationDateError = true;
            const viewState: ExerciseValidationViewState = {
                ...validViewState(),
                isExamMode: true,
                timelineStatus: {
                    valid: false,
                    empty: true,
                    invalidItems: [dueDateItem],
                },
            };

            expect(translateKeys(exercise, viewState)).toEqual([]);
        });
    });

    describe('fields', () => {
        const fields = (exercise: Exercise, viewState = validViewState()) => getCommonExerciseInvalidReasons(exercise, viewState).map((reason) => reason.field);

        it('should name the field of every reason outside the timeline', () => {
            const exercise = validExercise();
            exercise.title = undefined;
            exercise.channelName = undefined;
            exercise.mode = ExerciseMode.TEAM;
            exercise.maxPoints = undefined;
            exercise.bonusPoints = undefined;

            expect(fields(exercise)).toEqual([
                { labelKey: 'artemisApp.lecture.title', elementId: 'field_title' },
                { labelKey: 'artemisApp.lecture.channelName', elementId: 'field_channel_name' },
                { labelKey: 'artemisApp.exercise.teamAssignmentConfig.teamSize', elementId: 'field_minTeamSize' },
                { labelKey: 'artemisApp.exercise.teamAssignmentConfig.teamSize', elementId: 'field_maxTeamSize' },
                { labelKey: 'artemisApp.exercise.points', elementId: 'field_points' },
                { labelKey: 'artemisApp.exercise.bonusPoints', elementId: 'field_bonusPoints' },
            ]);
        });

        it('should name the same field for both reasons of a publication date that is too early', () => {
            const exercise = validExercise();
            exercise.dueDate = dayjs().add(2, 'days');
            exercise.exampleSolutionPublicationDate = exercise.dueDate.subtract(1, 'day');
            const publicationDateItem: InvalidTimelineItem = {
                labelStringKey: 'artemisApp.exercise.exampleSolutionPublicationDate',
                reasonKey: 'artemisApp.exercise.form.timeline.strictOrder',
                dateName: 'Example Solution Publication Date',
                elementId: 'datepicker-4',
            };
            const field = { labelKey: 'artemisApp.exercise.exampleSolutionPublicationDate', elementId: 'datepicker-4' };

            expect(fields(exercise, { ...validViewState(), timelineStatus: { valid: false, empty: false, invalidItems: [publicationDateItem] } })).toEqual([field, field]);
        });
    });

    describe('getPlagiarismInvalidReasons', () => {
        const plagiarismComponent = (invalidControlNames: string[]) =>
            ({
                invalidControlNames: signal(invalidControlNames),
                getMinimumSizeLabel: () => 'artemisApp.plagiarism.minimumSize',
            }) as Partial<ExerciseUpdatePlagiarismComponent> as ExerciseUpdatePlagiarismComponent;

        it('should report nothing when no component is rendered', () => {
            expect(getPlagiarismInvalidReasons(undefined)).toEqual([]);
        });

        it('should report nothing when no plagiarism control is invalid', () => {
            expect(getPlagiarismInvalidReasons(plagiarismComponent([]))).toEqual([]);
        });

        it('should ignore an invalid control that has no message of its own', () => {
            expect(getPlagiarismInvalidReasons(plagiarismComponent(['continuousPlagiarismControlEnabled']))).toEqual([]);
        });

        it('should report one reason per invalid plagiarism control', () => {
            expect(getPlagiarismInvalidReasons(plagiarismComponent(['similarityThreshold', 'minimumSize']))).toEqual([
                {
                    translateKey: 'artemisApp.exercise.form.continuousPlagiarismControl.similarityThreshold.pattern',
                    translateValues: {},
                    field: { labelKey: 'artemisApp.plagiarism.similarityThreshold', elementId: 'plagiarism-similarity-threshold' },
                },
                {
                    translateKey: 'artemisApp.exercise.form.continuousPlagiarismControl.minimumSize.customMin',
                    translateValues: {},
                    field: { labelKey: 'artemisApp.plagiarism.minimumSize', elementId: 'plagiarism-minimum-size' },
                },
            ]);
        });
    });

    describe('sections', () => {
        const keys = (reasons: { translateKey: string }[]) => reasons.map((reason) => reason.translateKey);

        it('should split the common reasons into the sections that show them, in the same order', () => {
            const exercise = validExercise();
            exercise.title = undefined;
            exercise.mode = ExerciseMode.TEAM;
            exercise.teamAssignmentConfig = undefined;
            exercise.maxPoints = undefined;
            const viewState: ExerciseValidationViewState = { ...validViewState(), timelineStatus: { valid: false, empty: false, invalidItems: [dueDateItem] } };

            const general = keys(getGeneralSectionInvalidReasons(exercise, viewState));
            const mode = keys(getModeSectionInvalidReasons(exercise));
            const schedule = keys(getScheduleSectionInvalidReasons(exercise, viewState));
            const grading = keys(getGradingSectionInvalidReasons(exercise));

            expect(general).toEqual(['artemisApp.exercise.form.title.undefined']);
            expect(mode).toEqual(['artemisApp.exercise.form.minTeamSize.required', 'artemisApp.exercise.form.maxTeamSize.required']);
            expect(schedule).toEqual(['artemisApp.exercise.form.timeline.order']);
            expect(grading).toEqual(['artemisApp.exercise.form.points.undefined']);
            expect(translateKeys(exercise, viewState)).toEqual([...general, ...mode, ...schedule, ...grading]);
        });

        it('should put the channel name into the general section', () => {
            const exercise = validExercise();
            exercise.channelName = undefined;

            expect(keys(getGeneralSectionInvalidReasons(exercise, validViewState()))).toEqual(['artemisApp.exercise.form.channelName.empty']);
            expect(getGradingSectionInvalidReasons(exercise)).toEqual([]);
        });

        it('should report dates in the schedule and points in the grading', () => {
            const exercise = validExercise();
            exercise.maxPoints = undefined;
            const viewState: ExerciseValidationViewState = { ...validViewState(), timelineStatus: { valid: false, empty: false, invalidItems: [dueDateItem] } };

            expect(keys(getGradingSectionInvalidReasons(exercise))).toEqual(['artemisApp.exercise.form.points.undefined']);
            expect(keys(getScheduleSectionInvalidReasons(exercise, viewState))).toEqual(['artemisApp.exercise.form.timeline.order']);
            expect(getScheduleSectionInvalidReasons(exercise, { ...viewState, isExamMode: true })).toEqual([]);
        });

        // The footer leads to the first reason, and the publication date is the last date of the timeline.
        it('should report the dates in the order of the timeline', () => {
            const exercise = validExercise();
            exercise.dueDate = dayjs().add(2, 'days');
            exercise.exampleSolutionPublicationDate = exercise.dueDate.subtract(1, 'day');
            const viewState: ExerciseValidationViewState = { ...validViewState(), timelineStatus: { valid: false, empty: false, invalidItems: [dueDateItem] } };

            expect(keys(getScheduleSectionInvalidReasons(exercise, viewState))).toEqual([
                'artemisApp.exercise.form.timeline.order',
                'artemisApp.exercise.exampleSolutionPublicationDateError',
            ]);
        });
    });
});
