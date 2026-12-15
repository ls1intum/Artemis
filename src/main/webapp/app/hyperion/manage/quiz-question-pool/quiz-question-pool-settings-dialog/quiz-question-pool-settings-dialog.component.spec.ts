import { describe, expect, it, vi } from 'vitest';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { TranslateService } from '@ngx-translate/core';
import { MockTranslateService } from 'test/helpers/mocks/service/mock-translate.service';
import { QuizQuestionPoolSettingsDialogComponent } from './quiz-question-pool-settings-dialog.component';
import { PoolSettings } from 'app/hyperion/manage/quiz-question-pool/quiz-question-pool.types';

describe('QuizQuestionPoolSettingsDialogComponent', () => {
    let fixture: ComponentFixture<QuizQuestionPoolSettingsDialogComponent>;
    let component: QuizQuestionPoolSettingsDialogComponent;

    const settings: PoolSettings = {
        studentPracticeEnabled: false,
        poolGenerationEnabled: false,
        singleChoiceQuestionsPerLectureUnit: 12,
        multipleChoiceEnabled: false,
        multipleChoiceQuestionsPerLectureUnit: 12,
        multipleChoiceMinCorrectOptions: 1,
        multipleChoiceMaxCorrectOptions: 4,
        easyPercent: 20,
        mediumPercent: 50,
        hardPercent: 30,
        transcriptsEnabled: false,
        visualAnalysisEnabled: false,
    };

    function setup(saving = false, stored = settings): void {
        TestBed.configureTestingModule({ providers: [{ provide: TranslateService, useClass: MockTranslateService }] });
        fixture = TestBed.createComponent(QuizQuestionPoolSettingsDialogComponent);
        component = fixture.componentInstance;
        fixture.componentRef.setInput('visible', true);
        fixture.componentRef.setInput('settings', stored);
        fixture.componentRef.setInput('saving', saving);
        fixture.detectChanges();
    }

    function query(selector: string): HTMLElement | null {
        return document.querySelector(selector);
    }

    it('should preserve edits when a refresh arrives and use the latest settings when reopened', () => {
        setup();
        expect(component.draft()).toEqual(settings);

        component.setSingleChoiceQuestionsPerLectureUnit(30);
        const refreshed = { ...settings, singleChoiceQuestionsPerLectureUnit: 6, multipleChoiceEnabled: true };
        fixture.componentRef.setInput('settings', refreshed);
        fixture.detectChanges();
        expect(component.draft()).toEqual({ ...settings, singleChoiceQuestionsPerLectureUnit: 30 });

        fixture.componentRef.setInput('visible', false);
        fixture.detectChanges();
        fixture.componentRef.setInput('visible', true);
        fixture.detectChanges();

        expect(component.draft()).toEqual(refreshed);
    });

    it('should emit the draft on save and nothing while it is invalid', () => {
        setup();
        const emitted = vi.fn();
        component.save.subscribe(emitted);

        component.setSingleChoiceQuestionsPerLectureUnit(0);
        expect(component.isValid()).toBe(false);
        component.submit();
        expect(emitted).not.toHaveBeenCalled();

        component.setSingleChoiceQuestionsPerLectureUnit(30);
        component.submit();

        expect(emitted).toHaveBeenCalledWith({ ...settings, singleChoiceQuestionsPerLectureUnit: 30 });
    });

    it('should show the multiple-choice count only while multiple-choice questions are enabled', () => {
        setup();
        expect(query('#pool-multiple-choice-questions')).toBeNull();

        component.setMultipleChoiceEnabled(true);
        fixture.detectChanges();

        expect(query('#pool-multiple-choice-questions')).not.toBeNull();
        component.setMultipleChoiceQuestionsPerLectureUnit(61);
        expect(component.isValid()).toBe(false);
        component.setMultipleChoiceQuestionsPerLectureUnit(5);
        expect(component.isValid()).toBe(true);
    });

    it('should refuse a correct-option range that is out of order while multiple-choice questions are enabled', () => {
        setup();
        component.setMultipleChoiceEnabled(true);
        fixture.detectChanges();
        expect(query('[data-testid="pool-correct-options"]')).not.toBeNull();
        expect(query('[data-testid="pool-correct-options-error"]')).toBeNull();

        component.setMultipleChoiceMinCorrectOptions(3);
        component.setMultipleChoiceMaxCorrectOptions(2);
        fixture.detectChanges();

        expect(component.correctOptionRangeOrdered()).toBe(false);
        expect(component.isValid()).toBe(false);
        expect(query('[data-testid="pool-correct-options-error"]')).not.toBeNull();
        expect(query('#pool-min-correct-options')?.getAttribute('aria-invalid')).toBe('true');
        expect(query('#pool-max-correct-options')?.getAttribute('aria-describedby')).toContain('pool-correct-options-feedback');

        component.setMultipleChoiceMaxCorrectOptions(5);
        expect(component.isValid()).toBe(false);
        component.setMultipleChoiceMaxCorrectOptions(4);
        fixture.detectChanges();

        expect(component.isValid()).toBe(true);
        expect(query('[data-testid="pool-correct-options-error"]')).toBeNull();
    });

    it('should save after switching off an invalid range, preserving the edited count and the stored range', async () => {
        const stored = { ...settings, multipleChoiceEnabled: true, multipleChoiceMinCorrectOptions: 2, multipleChoiceMaxCorrectOptions: 3 };
        setup(false, stored);
        await fixture.whenStable();
        const emitted = vi.fn();
        component.save.subscribe(emitted);

        const count = query('#pool-multiple-choice-questions') as HTMLInputElement;
        count.value = '7';
        count.dispatchEvent(new Event('input'));
        const minimum = query('#pool-min-correct-options') as HTMLInputElement;
        minimum.value = '4';
        minimum.dispatchEvent(new Event('input'));
        fixture.detectChanges();

        const save = query('[data-testid="pool-save-settings-button"]') as HTMLButtonElement;
        expect(save.disabled).toBe(true);
        query('#pool-multiple-choice-enabled')!.click();
        fixture.detectChanges();
        expect(query('#pool-min-correct-options')).toBeNull();
        expect(save.disabled).toBe(false);
        save.click();
        expect(emitted).toHaveBeenCalledWith({ ...stored, multipleChoiceEnabled: false, multipleChoiceQuestionsPerLectureUnit: 7 });
    });

    it('should restore an invalid hidden count without discarding a valid edited range', () => {
        setup();
        component.setMultipleChoiceEnabled(true);
        component.setMultipleChoiceQuestionsPerLectureUnit(undefined);
        component.setMultipleChoiceMinCorrectOptions(2);
        component.setMultipleChoiceMaxCorrectOptions(2);
        component.setMultipleChoiceEnabled(false);
        expect(component.isValid()).toBe(true);
        expect(component.draft()).toEqual({ ...settings, multipleChoiceMinCorrectOptions: 2, multipleChoiceMaxCorrectOptions: 2 });
    });

    it('should refuse a difficulty mix that does not add up to 100 percent', () => {
        setup();
        expect(query('[data-testid="pool-difficulty-mix-error"]')).toBeNull();

        component.setEasyPercent(30);
        fixture.detectChanges();

        expect(component.difficultyPercentSum()).toBe(110);
        expect(component.isValid()).toBe(false);
        expect(query('[data-testid="pool-difficulty-mix-error"]')?.textContent).toContain('difficultyMixOver');
        expect(query('#pool-easy-percent')?.getAttribute('aria-invalid')).toBe('true');
        expect(query('#pool-easy-percent')?.getAttribute('aria-describedby')).toContain('pool-difficulty-feedback');

        component.setHardPercent(10);
        fixture.detectChanges();
        expect(query('[data-testid="pool-difficulty-mix-error"]')?.textContent).toContain('difficultyMixShort');

        component.setMediumPercent(60);
        fixture.detectChanges();

        expect(component.isValid()).toBe(true);
        expect(query('[data-testid="pool-difficulty-mix-error"]')).toBeNull();
        expect(query('#pool-easy-percent')?.hasAttribute('aria-invalid')).toBe(false);
    });

    it('should lock the controls while a save is pending', () => {
        setup(true);

        expect((query('#pool-single-choice-questions') as HTMLInputElement).disabled).toBe(true);
        expect((query('#pool-multiple-choice-enabled') as HTMLInputElement).disabled).toBe(true);
        expect((query('[data-testid="pool-save-settings-button"]') as HTMLButtonElement).disabled).toBe(true);
    });

    it.each([
        ['transcripts', 'transcriptsEnabled', (dialog: QuizQuestionPoolSettingsDialogComponent) => dialog.setTranscriptsEnabled(true)],
        ['visual-analysis', 'visualAnalysisEnabled', (dialog: QuizQuestionPoolSettingsDialogComponent) => dialog.setVisualAnalysisEnabled(true)],
    ] as const)('should switch the %s option on, which is off by default', (option, setting, switchOn) => {
        setup();
        const emitted = vi.fn();
        component.save.subscribe(emitted);

        expect((query(`#pool-${option}-enabled`) as HTMLInputElement).checked).toBe(false);
        expect(query(`label[for="pool-${option}-enabled"]`)?.textContent).toContain(`artemisApp.hyperion.quizQuestionPool.settings.${setting}`);
        switchOn(component);
        component.submit();

        expect(emitted).toHaveBeenCalledWith({ ...settings, [setting]: true });
    });

    it('should mark the description of slide figures as not recommended', () => {
        setup();

        expect(query('[data-testid="pool-visual-analysis-not-recommended"]')?.textContent).toContain('artemisApp.hyperion.quizQuestionPool.settings.notRecommended');
    });

    it('should close on cancel', () => {
        setup();

        component.cancel();

        expect(component.visible()).toBe(false);
    });
});
