import { ApplicationRef } from '@angular/core';
import { TranslateService } from '@ngx-translate/core';
import { MockTranslateService } from 'test/helpers/mocks/service/mock-translate.service';
import { ExerciseUpdateWarningService } from 'app/exercise/exercise-update-warning/exercise-update-warning.service';
import { TestBed } from '@angular/core/testing';
import { GradingInstruction } from 'app/exercise/structured-grading-criterion/grading-instruction.model';
import { GradingCriterion } from 'app/exercise/structured-grading-criterion/grading-criterion.model';
import { Exercise } from 'app/exercise/shared/entities/exercise/exercise.model';
import { ExerciseUpdateWarningComponent } from 'app/exercise/exercise-update-warning/exercise-update-warning.component';
import { TumAetUiDialogService } from '@tumaet/ui-angular/dialog';
import { ProgrammingExercise } from 'app/programming/shared/entities/programming-exercise.model';
import dayjs from 'dayjs/esm';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';

describe('Exercise Update Warning Service', () => {
    let updateWarningService: ExerciseUpdateWarningService;
    let loadExerciseSpy: ReturnType<typeof vi.spyOn>;
    let openSpy: ReturnType<typeof vi.spyOn>;

    const gradingInstruction = { id: 1, credits: 1, gradingScale: 'scale', instructionDescription: 'description', feedback: 'feedback', usageCount: 0 } as GradingInstruction;
    const gradingInstructionCreditsChanged = { ...gradingInstruction, credits: 3 } as GradingInstruction;
    const gradingInstructionUsageCountChanged = { ...gradingInstruction, usageCount: 2 } as GradingInstruction;
    const gradingCriterion = { id: 1, title: 'testCriteria', structuredGradingInstructions: [gradingInstruction] } as GradingCriterion;
    const gradingCriterionCreditsChanged = { ...gradingCriterion, structuredGradingInstructions: [gradingInstructionCreditsChanged] } as GradingCriterion;
    const gradingCriterionUsageCountChanged = { ...gradingCriterion, structuredGradingInstructions: [gradingInstructionUsageCountChanged] } as GradingCriterion;
    const gradingCriterionWithoutInstruction = { id: 1, title: 'testCriteria' } as GradingCriterion;
    let exercise: Exercise;
    let backupExercise: Exercise;

    beforeEach(() => {
        TestBed.configureTestingModule({
            providers: [
                { provide: TumAetUiDialogService, useValue: { open: vi.fn() } },
                { provide: TranslateService, useClass: MockTranslateService },
            ],
        });
        updateWarningService = TestBed.inject(ExerciseUpdateWarningService);

        loadExerciseSpy = vi.spyOn(updateWarningService, 'loadExercise');
        openSpy = vi.spyOn(updateWarningService, 'open').mockReturnValue(undefined!);

        updateWarningService.instructionDeleted = false;
        updateWarningService.creditChanged = false;
        updateWarningService.usageCountChanged = false;
        updateWarningService.immediateReleaseWarning = '';

        exercise = { id: 1 } as Exercise;
        backupExercise = { id: 1 } as Exercise;
    });

    afterEach(() => {
        vi.restoreAllMocks();
    });

    it('should set instructionDeleted as true', () => {
        exercise.gradingCriteria = [gradingCriterionWithoutInstruction];
        backupExercise.gradingCriteria = [gradingCriterion];
        updateWarningService.loadExercise(exercise, backupExercise);
        expect(updateWarningService.instructionDeleted).toBe(true);
    });

    it('should set instructionDeleted as true when gradingCriteria is undefined', () => {
        exercise.gradingCriteria = undefined;
        backupExercise.gradingCriteria = [gradingCriterion];
        updateWarningService.loadExercise(exercise, backupExercise);
        expect(updateWarningService.instructionDeleted).toBe(true);
    });

    it('should set creditChanged as true', () => {
        exercise.gradingCriteria = [gradingCriterionCreditsChanged];
        backupExercise.gradingCriteria = [gradingCriterion];
        updateWarningService.loadExercise(exercise, backupExercise);
        expect(updateWarningService.creditChanged).toBe(true);
    });

    it('should set usageCountChanged as true', () => {
        exercise.gradingCriteria = [gradingCriterionUsageCountChanged];
        backupExercise.gradingCriteria = [gradingCriterion];
        updateWarningService.loadExercise(exercise, backupExercise);
        expect(updateWarningService.usageCountChanged).toBe(true);
    });

    it.each([
        { newExercise: {} as ProgrammingExercise, oldExercise: {} as ProgrammingExercise, expectedMessage: 'artemisApp.exercise.noReleaseAndStartDateWarning' },
        { newExercise: { startDate: dayjs() } as ProgrammingExercise, oldExercise: {} as ProgrammingExercise, expectedMessage: 'artemisApp.exercise.noReleaseDateWarning' },
        { newExercise: { releaseDate: dayjs() } as ProgrammingExercise, oldExercise: {} as ProgrammingExercise, expectedMessage: '' },
        { newExercise: { id: 1 } as ProgrammingExercise, oldExercise: { id: 1 } as ProgrammingExercise, expectedMessage: '' },
        { newExercise: { id: 1, releaseDate: dayjs() } as ProgrammingExercise, oldExercise: { id: 1 } as ProgrammingExercise, expectedMessage: '' },
        {
            newExercise: { id: 1 } as ProgrammingExercise,
            oldExercise: { id: 1, releaseDate: dayjs() } as ProgrammingExercise,
            expectedMessage: 'artemisApp.exercise.noReleaseAndStartDateWarning',
        },
        {
            newExercise: { id: 1, startDate: dayjs() } as ProgrammingExercise,
            oldExercise: { id: 1, releaseDate: dayjs() } as ProgrammingExercise,
            expectedMessage: 'artemisApp.exercise.noReleaseDateWarning',
        },
        { newExercise: { id: 1, releaseDate: dayjs() } as ProgrammingExercise, oldExercise: { id: 1, releaseDate: dayjs() } as ProgrammingExercise, expectedMessage: '' },
    ])('should correctly ask user about exercise without release date', async ({ newExercise, oldExercise, expectedMessage }) => {
        await updateWarningService.checkExerciseBeforeUpdate(newExercise, oldExercise, false);

        expect(updateWarningService.immediateReleaseWarning).toBe(expectedMessage);
    });

    it('warns only about immediate release when importing an exercise with a source ID', async () => {
        exercise.gradingCriteria = [gradingCriterionCreditsChanged];
        await updateWarningService.checkExerciseBeforeUpdate(exercise, undefined, false);

        expect(loadExerciseSpy).not.toHaveBeenCalled();
        expect(updateWarningService.immediateReleaseWarning).toBe('artemisApp.exercise.noReleaseAndStartDateWarning');
        expect(openSpy).toHaveBeenCalledOnce();
    });

    it('imports a scheduled exercise without offering re-evaluation', async () => {
        exercise.releaseDate = dayjs().add(1, 'day');
        exercise.gradingCriteria = [gradingCriterionUsageCountChanged];
        await updateWarningService.checkExerciseBeforeUpdate(exercise, undefined, false);

        expect(loadExerciseSpy).not.toHaveBeenCalled();
        expect(openSpy).not.toHaveBeenCalled();
    });

    it('should not check in test course', async () => {
        exercise.gradingCriteria = [gradingCriterionUsageCountChanged];
        exercise.releaseDate = undefined;
        exercise.course = { testCourse: true };
        backupExercise.gradingCriteria = [gradingCriterion];
        backupExercise.releaseDate = dayjs();
        await updateWarningService.checkExerciseBeforeUpdate(exercise, backupExercise, false);

        expect(updateWarningService.usageCountChanged).toBe(false);
        expect(updateWarningService.immediateReleaseWarning).toBe('');
    });

    it('should set creditChanged as true when only an earlier instruction has changed credits', () => {
        const instruction1 = { id: 1, credits: 1, gradingScale: 'scale', instructionDescription: 'description', feedback: 'feedback', usageCount: 0 } as GradingInstruction;
        const instruction2 = { id: 2, credits: 2, gradingScale: 'scale', instructionDescription: 'description', feedback: 'feedback', usageCount: 0 } as GradingInstruction;
        const instruction1Changed = { ...instruction1, credits: 5 } as GradingInstruction;

        const criterion = { id: 1, title: 'testCriteria', structuredGradingInstructions: [instruction1Changed, instruction2] } as GradingCriterion;
        const backupCriterion = { id: 1, title: 'testCriteria', structuredGradingInstructions: [instruction1, instruction2] } as GradingCriterion;

        exercise.gradingCriteria = [criterion];
        backupExercise.gradingCriteria = [backupCriterion];
        updateWarningService.loadExercise(exercise, backupExercise);
        expect(updateWarningService.creditChanged).toBe(true);
    });

    it('should set usageCountChanged as true when only an earlier instruction has changed usage count', () => {
        const instruction1 = { id: 1, credits: 1, gradingScale: 'scale', instructionDescription: 'description', feedback: 'feedback', usageCount: 0 } as GradingInstruction;
        const instruction2 = { id: 2, credits: 2, gradingScale: 'scale', instructionDescription: 'description', feedback: 'feedback', usageCount: 0 } as GradingInstruction;
        const instruction1Changed = { ...instruction1, usageCount: 3 } as GradingInstruction;

        const criterion = { id: 1, title: 'testCriteria', structuredGradingInstructions: [instruction1Changed, instruction2] } as GradingCriterion;
        const backupCriterion = { id: 1, title: 'testCriteria', structuredGradingInstructions: [instruction1, instruction2] } as GradingCriterion;

        exercise.gradingCriteria = [criterion];
        backupExercise.gradingCriteria = [backupCriterion];
        updateWarningService.loadExercise(exercise, backupExercise);
        expect(updateWarningService.usageCountChanged).toBe(true);
    });

    it('should not check releaseDate but grading criteria in exam', async () => {
        exercise.gradingCriteria = [gradingCriterionUsageCountChanged];
        exercise.releaseDate = undefined;
        backupExercise.gradingCriteria = [gradingCriterion];
        backupExercise.releaseDate = dayjs();
        await updateWarningService.checkExerciseBeforeUpdate(exercise, backupExercise, true);

        expect(updateWarningService.usageCountChanged).toBe(true);
        expect(updateWarningService.immediateReleaseWarning).toBe('');
    });

    it('should not check releaseDate in Exam', () => {
        backupExercise.releaseDate = dayjs();
        updateWarningService.isExamMode = true;
        updateWarningService.checkImmediateRelease(exercise, backupExercise);

        expect(updateWarningService.immediateReleaseWarning).toBe('');
    });

    it('should loadExercise and not open warning modal', async () => {
        exercise.gradingCriteria = [gradingCriterion];
        backupExercise.gradingCriteria = [gradingCriterion];
        await updateWarningService.checkExerciseBeforeUpdate(exercise, backupExercise, false);

        expect(updateWarningService.instructionDeleted).toBe(false);
        expect(updateWarningService.creditChanged).toBe(false);
        expect(updateWarningService.usageCountChanged).toBe(false);
        expect(updateWarningService.immediateReleaseWarning).toBe('');

        expect(loadExerciseSpy).toHaveBeenCalledTimes(1);
        expect(loadExerciseSpy).toHaveBeenCalledWith(exercise, backupExercise);
        expect(openSpy).not.toHaveBeenCalled();
    });

    it('should loadExercise and open warning model', async () => {
        exercise.gradingCriteria = undefined;
        backupExercise.gradingCriteria = [gradingCriterion];
        await updateWarningService.checkExerciseBeforeUpdate(exercise, backupExercise, false);

        expect(loadExerciseSpy).toHaveBeenCalledTimes(1);
        expect(loadExerciseSpy).toHaveBeenCalledWith(exercise, backupExercise);
        expect(openSpy).toHaveBeenCalledWith(ExerciseUpdateWarningComponent);
        expect(openSpy).toHaveBeenCalledTimes(1);
    });
});

describe('Exercise update warning dialog integration', () => {
    beforeEach(() => {
        TestBed.configureTestingModule({ providers: [{ provide: TranslateService, useClass: MockTranslateService }] });
    });

    afterEach(() => TestBed.inject(TumAetUiDialogService).closeAll());

    it('renders the warning in a named dialog and cancels a pending save on Escape', async () => {
        const service = TestBed.inject(ExerciseUpdateWarningService);
        service.creditChanged = true;
        const ref = service.open(ExerciseUpdateWarningComponent);
        const canceledSpy = vi.spyOn(ref.componentInstance.canceled, 'next');
        const app = TestBed.inject(ApplicationRef);
        app.tick();
        await app.whenStable();
        app.tick();

        const dialog = document.querySelector('[role="dialog"]');
        expect(dialog?.getAttribute('aria-label')).toBe('artemisApp.exercise.update.warning.warning');
        expect(dialog?.textContent).toContain('artemisApp.exercise.update.warning.creditChanged');
        dialog?.dispatchEvent(new KeyboardEvent('keydown', { key: 'Escape', bubbles: true }));
        await app.whenStable();
        app.tick();

        expect(canceledSpy).toHaveBeenCalledOnce();
        expect(TestBed.inject(TumAetUiDialogService).hasOpenDialogs()).toBe(false);
    });
});
