import { ComponentFixture, TestBed } from '@angular/core/testing';
import { TranslateService } from '@ngx-translate/core';
import { beforeEach, describe, expect, it, vi } from 'vitest';
import { AssessmentType } from 'app/assessment/shared/entities/assessment-type.model';
import { DifficultyLevel, Exercise, ExerciseType } from 'app/exercise/shared/entities/exercise/exercise.model';
import { DifficultyPickerComponent } from 'app/exercise/difficulty-picker/difficulty-picker.component';
import { MockTranslateService } from 'test/helpers/mocks/service/mock-translate.service';
import dayjs from 'dayjs/esm';

function createExercise(): Exercise {
    return {
        id: 1,
        title: 'Sample Exercise',
        maxPoints: 100,
        dueDate: dayjs().subtract(3, 'hours'),
        assessmentType: AssessmentType.AUTOMATIC,
        type: ExerciseType.PROGRAMMING,
    } as Exercise;
}

describe('DifficultyPickerComponent', () => {
    let component: DifficultyPickerComponent;
    let fixture: ComponentFixture<DifficultyPickerComponent>;
    let exercise: Exercise;

    beforeEach(async () => {
        await TestBed.configureTestingModule({
            imports: [DifficultyPickerComponent],
            providers: [{ provide: TranslateService, useClass: MockTranslateService }],
        }).compileComponents();

        exercise = createExercise();
        fixture = TestBed.createComponent(DifficultyPickerComponent);
        component = fixture.componentInstance;
        fixture.componentRef.setInput('exercise', exercise);
        fixture.componentRef.setInput('difficulty', exercise.difficulty);
        fixture.detectChanges();
    });

    it('should create', () => {
        expect(component).toBeTruthy();
    });

    it('should set the difficulty level when setDifficulty is called', () => {
        component.setDifficulty(DifficultyLevel.HARD);

        expect(exercise.difficulty).toBe(DifficultyLevel.HARD);
    });

    it('should emit a change event when difficulty is set', () => {
        const emitSpy = vi.spyOn(component.ngModelChange, 'emit');

        component.setDifficulty(DifficultyLevel.MEDIUM);

        expect(emitSpy).toHaveBeenCalledTimes(1);
    });

    it('should follow a difficulty that is changed elsewhere in the same exercise, so that it can be cleared again', async () => {
        exercise.difficulty = DifficultyLevel.HARD;
        fixture.componentRef.setInput('difficulty', exercise.difficulty);
        await fixture.whenStable();
        expect(options()[3].closest('button')?.getAttribute('aria-pressed')).toBe('true');

        options()[0].click();

        expect(exercise.difficulty).toBeUndefined();
    });

    const options = () => Array.from<HTMLElement>(fixture.nativeElement.querySelectorAll('[data-testid="picker-option"]'));

    it('is one segmented control that reports the chosen value', async () => {
        const emitSpy = vi.spyOn(component.ngModelChange, 'emit');
        await fixture.whenStable();
        expect(fixture.nativeElement.querySelectorAll('tumaet-ui-select-button')).toHaveLength(1);
        expect(options()).toHaveLength(4);
        // A value without a difficulty selects "None", and showing it reports nothing.
        expect(options()[0].textContent?.trim()).toBe('artemisApp.exercise.noDifficulty');
        expect(options()[0].closest('button')?.getAttribute('aria-pressed')).toBe('true');
        expect(emitSpy).not.toHaveBeenCalled();
        options()[2].click();
        expect(exercise.difficulty).toBe(DifficultyLevel.MEDIUM);
        expect(emitSpy).toHaveBeenCalledTimes(1);
    });

    it('removes the difficulty when "None" is chosen', async () => {
        fixture.componentRef.setInput('exercise', Object.assign(createExercise(), { difficulty: DifficultyLevel.HARD }));
        fixture.componentRef.setInput('difficulty', DifficultyLevel.HARD);
        await fixture.whenStable();
        options()[0].click();
        expect(component.exercise().difficulty).toBeUndefined();
    });
});
