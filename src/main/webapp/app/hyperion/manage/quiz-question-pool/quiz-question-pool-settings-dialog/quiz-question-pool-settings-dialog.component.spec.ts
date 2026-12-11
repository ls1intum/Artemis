import { afterEach, describe, expect, it, vi } from 'vitest';
import { ApplicationRef } from '@angular/core';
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
        openStudentPracticeWhenComplete: false,
        poolGenerationEnabled: false,
        singleChoiceQuestionsPerTenSlides: 10,
        multipleChoiceEnabled: false,
        multipleChoiceQuestionsPerTenSlides: 10,
        multipleChoiceMinCorrectOptions: 1,
        multipleChoiceMaxCorrectOptions: 4,
        easyPercent: 20,
        mediumPercent: 50,
        hardPercent: 30,
        explanationsEnabled: false,
        transcriptsEnabled: false,
        visualAnalysisEnabled: false,
        onlyReviewedQuestions: false,
    };

    const withMultipleChoice: PoolSettings = { ...settings, multipleChoiceEnabled: true };

    /**
     * The settings as a save sends them while the instructor left the switches for students, the visibility of explanations and whether students
     * get only reviewed questions, as the dialog opened with them.
     */
    const { explanationsEnabled: _explanationsEnabled, onlyReviewedQuestions: _onlyReviewedQuestions, ...withoutExplanations } = settings;

    function setup(saving = false, stored = settings): void {
        TestBed.configureTestingModule({ providers: [{ provide: TranslateService, useClass: MockTranslateService }] });
        fixture = TestBed.createComponent(QuizQuestionPoolSettingsDialogComponent);
        component = fixture.componentInstance;
        fixture.componentRef.setInput('visible', true);
        fixture.componentRef.setInput('settings', stored);
        fixture.componentRef.setInput('saving', saving);
        fixture.detectChanges();
    }

    /** Closes the dialog and opens it again. */
    function reopen(): void {
        fixture.componentRef.setInput('visible', false);
        fixture.detectChanges();
        fixture.componentRef.setInput('visible', true);
        fixture.detectChanges();
    }

    function query(selector: string): HTMLElement | null {
        return document.querySelector(selector);
    }

    /** The toggle button of the panel of advanced settings. */
    function advancedToggle(): HTMLButtonElement {
        return query('[data-testid="pool-advanced-settings"] button[aria-expanded]') as HTMLButtonElement;
    }

    /** Unfolds the advanced settings with the toggle of their panel. */
    function expandAdvanced(): void {
        advancedToggle().click();
        fixture.detectChanges();
    }

    /** The error region of the form field with the given test id, which shows the field's error while the field is invalid. */
    function fieldError(testId: string): HTMLElement {
        return query(`[data-testid="${testId}"] [role="alert"]`)!;
    }

    /** The text of the open tooltip bubble, if any. */
    function tooltipText(): string | undefined {
        return document.querySelector('.tumaet-ui-tooltip-bubble')?.textContent ?? undefined;
    }

    /** Lets the tooltip's show delay pass and renders the overlay, which lies outside the fixture's view. */
    function flushTooltip(): void {
        vi.advanceTimersByTime(200);
        TestBed.inject(ApplicationRef).tick();
    }

    afterEach(() => {
        if (vi.isFakeTimers()) {
            vi.runOnlyPendingTimers();
            vi.useRealTimers();
        }
    });

    it('should preserve edits when a refresh arrives and use the latest settings when reopened', () => {
        setup();
        expect(component.draft()).toEqual(settings);

        component.setSingleChoiceQuestionsPerTenSlides(25);
        const refreshed = { ...settings, singleChoiceQuestionsPerTenSlides: 5, multipleChoiceEnabled: true };
        fixture.componentRef.setInput('settings', refreshed);
        fixture.detectChanges();
        expect(component.draft()).toEqual({ ...settings, singleChoiceQuestionsPerTenSlides: 25 });

        fixture.componentRef.setInput('visible', false);
        fixture.detectChanges();
        fixture.componentRef.setInput('visible', true);
        fixture.detectChanges();

        expect(component.draft()).toEqual(refreshed);
    });

    it('should drop a cancelled edit when the dialog opens again with the same settings', () => {
        setup();
        component.setSingleChoiceQuestionsPerTenSlides(25);

        // cancelled and opened again, while the parent still holds the same settings object
        reopen();

        expect(component.draft()).toEqual(settings);
    });

    it('should emit the draft on save and nothing while it is invalid', () => {
        setup();
        const emitted = vi.fn();
        component.save.subscribe(emitted);

        component.setSingleChoiceQuestionsPerTenSlides(0);
        expect(component.isValid()).toBe(false);
        component.submit();
        expect(emitted).not.toHaveBeenCalled();

        component.setSingleChoiceQuestionsPerTenSlides(25);
        component.submit();

        expect(emitted).toHaveBeenCalledWith({ ...withoutExplanations, singleChoiceQuestionsPerTenSlides: 25 });
    });

    it('should send whether students see explanations only when the instructor changed it in the dialog', () => {
        setup();
        const emitted = vi.fn();
        component.save.subscribe(emitted);
        // another instructor showed the explanations while the dialog was open, and a refresh brought the change
        fixture.componentRef.setInput('settings', { ...settings, explanationsEnabled: true });
        fixture.detectChanges();

        component.setSingleChoiceQuestionsPerTenSlides(25);
        component.submit();
        expect(emitted).toHaveBeenLastCalledWith({ ...withoutExplanations, singleChoiceQuestionsPerTenSlides: 25 });
        expect(emitted.mock.lastCall![0]).not.toHaveProperty('explanationsEnabled');

        component.setExplanationsEnabled(true);
        component.submit();
        expect(emitted).toHaveBeenLastCalledWith({ ...withoutExplanations, singleChoiceQuestionsPerTenSlides: 25, explanationsEnabled: true });

        component.setExplanationsEnabled(false);
        component.submit();
        expect(emitted.mock.lastCall![0]).not.toHaveProperty('explanationsEnabled');
    });

    it('should send whether students get only reviewed questions only when the instructor changed it in the dialog', () => {
        setup();
        const emitted = vi.fn();
        component.save.subscribe(emitted);
        // another instructor turned the setting on while the dialog was open, and a refresh brought the change
        fixture.componentRef.setInput('settings', { ...settings, onlyReviewedQuestions: true });
        fixture.detectChanges();

        component.setSingleChoiceQuestionsPerTenSlides(25);
        component.submit();
        expect(emitted.mock.lastCall![0]).not.toHaveProperty('onlyReviewedQuestions');

        component.setOnlyReviewedQuestions(true);
        component.submit();
        expect(emitted).toHaveBeenLastCalledWith({ ...withoutExplanations, singleChoiceQuestionsPerTenSlides: 25, onlyReviewedQuestions: true });

        component.setOnlyReviewedQuestions(false);
        component.submit();
        expect(emitted.mock.lastCall![0]).not.toHaveProperty('onlyReviewedQuestions');
    });

    it('should show the stored choice for reviewed questions when the dialog opens and keep it on a save that leaves it alone', async () => {
        setup(false, { ...settings, onlyReviewedQuestions: true });
        expandAdvanced();
        await fixture.whenStable();
        const emitted = vi.fn();
        component.save.subscribe(emitted);

        expect((query('#pool-only-reviewed-enabled') as HTMLInputElement).checked).toBe(true);
        component.submit();

        expect(emitted).toHaveBeenCalledWith(withoutExplanations);
    });

    it('should accept whole numbers from 1 to 50 questions per 10 slides', async () => {
        setup();
        await fixture.whenStable();

        expect(component.validQuestionsPerTenSlides(1)).toBe(true);
        expect(component.validQuestionsPerTenSlides(50)).toBe(true);
        expect(component.validQuestionsPerTenSlides(0)).toBe(false);
        expect(component.validQuestionsPerTenSlides(51)).toBe(false);
        expect(component.validQuestionsPerTenSlides(2.5)).toBe(false);
        expect(query('label[for="pool-single-choice-questions"]')?.textContent).toContain('artemisApp.hyperion.quizQuestionPool.settings.singleChoiceQuestionsPerTenSlides');

        const input = query('#pool-single-choice-questions') as HTMLInputElement;
        input.value = '15';
        input.dispatchEvent(new Event('input'));
        fixture.detectChanges();

        expect(component.draft().singleChoiceQuestionsPerTenSlides).toBe(15);
        input.dispatchEvent(new KeyboardEvent('keydown', { key: 'ArrowUp' }));
        fixture.detectChanges();
        expect(component.draft().singleChoiceQuestionsPerTenSlides).toBe(16);
    });

    it('should show the counts per 10 slides and the multiple-choice switch, and fold every other setting into the panel of advanced settings', () => {
        setup(false, withMultipleChoice);
        const panel = query('[data-testid="pool-advanced-settings"]')!;
        const advanced = [
            '[data-testid="pool-correct-options"]',
            '[data-testid="pool-difficulty-mix"]',
            '#pool-explanations-enabled',
            '#pool-only-reviewed-enabled',
            '#pool-transcripts-enabled',
            '#pool-visual-analysis-enabled',
        ];

        expect(query('#pool-single-choice-questions')?.closest('[inert]')).toBeNull();
        expect(query('#pool-multiple-choice-enabled')?.closest('[inert]')).toBeNull();
        expect(query('#pool-multiple-choice-questions')?.closest('[inert]')).toBeNull();
        expect(panel.textContent).toContain('artemisApp.hyperion.quizQuestionPool.settings.advanced');
        expect(advancedToggle().getAttribute('aria-expanded')).toBe('false');
        for (const folded of advanced) {
            expect(panel.querySelector(folded)?.closest('[inert]')).not.toBeNull();
        }

        expandAdvanced();

        expect(component.advancedCollapsed()).toBe(false);
        expect(advancedToggle().getAttribute('aria-expanded')).toBe('true');
        for (const shown of advanced) {
            expect(panel.querySelector(shown)?.closest('[inert]')).toBeNull();
        }

        // A click anywhere in the header row folds the panel as well, as on the lecture units panel of the page.
        (panel.querySelector('.tumaet-ui-panel-title') as HTMLElement).click();
        fixture.detectChanges();
        expect(component.advancedCollapsed()).toBe(true);
        expect(advancedToggle().getAttribute('aria-expanded')).toBe('false');
    });

    it('should unfold the advanced settings when one of their fields becomes invalid, keep them unfolded once it is valid again and fold them on reopening', () => {
        setup();
        expect(component.advancedCollapsed()).toBe(true);

        component.setEasyPercent(30);
        fixture.detectChanges();

        expect(component.advancedCollapsed()).toBe(false);
        expect(advancedToggle().getAttribute('aria-expanded')).toBe('true');
        expect(query('[data-testid="pool-difficulty-mix-error"]')).not.toBeNull();

        component.setEasyPercent(20);
        fixture.detectChanges();
        expect(component.advancedCollapsed()).toBe(false);

        reopen();
        expect(component.advancedCollapsed()).toBe(true);
    });

    it('should show the range of the counts per 10 slides in their tooltips and an error below a field only while it is invalid', () => {
        setup(false, withMultipleChoice);

        expect(query('[data-testid="pool-single-choice-help"]')?.textContent).toContain('artemisApp.hyperion.quizQuestionPool.settings.singleChoiceHelp');
        expect(query('[data-testid="pool-multiple-choice-per-ten-slides-help"]')?.textContent).toContain(
            'artemisApp.hyperion.quizQuestionPool.settings.multipleChoiceQuestionsPerTenSlidesHelp',
        );
        expect(fieldError('pool-single-choice-field').hidden).toBe(true);
        expect(query('#pool-single-choice-questions')?.getAttribute('aria-describedby')).toBe('pool-single-choice-help');

        component.setSingleChoiceQuestionsPerTenSlides(undefined);
        component.setMultipleChoiceQuestionsPerTenSlides(60);
        fixture.detectChanges();

        expect(fieldError('pool-single-choice-field').hidden).toBe(false);
        expect(fieldError('pool-single-choice-field').textContent).toContain('artemisApp.hyperion.quizQuestionPool.settings.countInvalid');
        expect(fieldError('pool-multiple-choice-per-ten-slides-field').textContent).toContain('artemisApp.hyperion.quizQuestionPool.settings.countInvalid');
        expect(query('#pool-single-choice-questions')?.getAttribute('aria-describedby')).toBe(`pool-single-choice-help ${fieldError('pool-single-choice-field').id}`);
        expect(component.advancedCollapsed()).toBe(true);
    });

    it('should put the help icons of the counts per 10 slides into the labels of their fields', () => {
        setup(false, withMultipleChoice);

        for (const setting of ['single-choice', 'multiple-choice-per-ten-slides']) {
            expect(query(`[data-testid="pool-${setting}-info"] span[tabindex="0"]`)?.closest('label')).not.toBeNull();
        }
    });

    it.each([
        ['single-choice', 'artemisApp.hyperion.quizQuestionPool.settings.singleChoiceHelp'],
        ['multiple-choice-per-ten-slides', 'artemisApp.hyperion.quizQuestionPool.settings.multipleChoiceQuestionsPerTenSlidesHelp'],
        ['multiple-choice', 'artemisApp.hyperion.quizQuestionPool.settings.multipleChoiceHelp'],
        ['correct-options', 'artemisApp.hyperion.quizQuestionPool.settings.correctOptionsHelp'],
        ['difficulty', 'artemisApp.hyperion.quizQuestionPool.settings.difficultyMixHelp'],
        ['explanations', 'artemisApp.hyperion.quizQuestionPool.settings.explanationsHelp'],
        ['only-reviewed', 'artemisApp.hyperion.quizQuestionPool.settings.onlyReviewedQuestionsHelp'],
        ['transcripts', 'artemisApp.hyperion.quizQuestionPool.settings.transcriptsHelp'],
        ['visual-analysis', 'artemisApp.hyperion.quizQuestionPool.settings.visualAnalysisHelp'],
    ])('should describe the %s setting through the shared help icon, a focusable icon with a tooltip, instead of a text below it', (setting, helpKey) => {
        setup(false, withMultipleChoice);
        expandAdvanced();
        const info = query(`[data-testid="pool-${setting}-info"] span[tabindex="0"]`)!;

        vi.useFakeTimers();
        info.dispatchEvent(new MouseEvent('mouseenter'));
        flushTooltip();
        expect(tooltipText()).toContain(helpKey);

        info.dispatchEvent(new MouseEvent('mouseleave'));
        flushTooltip();
        expect(tooltipText()).toBeUndefined();
    });

    it.each([
        ['single-choice', '#pool-single-choice-questions', 'artemisApp.hyperion.quizQuestionPool.settings.singleChoiceHelp'],
        ['multiple-choice-per-ten-slides', '#pool-multiple-choice-questions', 'artemisApp.hyperion.quizQuestionPool.settings.multipleChoiceQuestionsPerTenSlidesHelp'],
        ['correct-options', '[data-testid="pool-correct-options"]', 'artemisApp.hyperion.quizQuestionPool.settings.correctOptionsHelp'],
        ['difficulty', '[data-testid="pool-difficulty-mix"]', 'artemisApp.hyperion.quizQuestionPool.settings.difficultyMixHelp'],
    ])('should keep a copy of the %s help for screen readers, which the field it explains refers to', (setting, field, helpKey) => {
        setup(false, withMultipleChoice);
        expandAdvanced();
        const help = query(`[data-testid="pool-${setting}-help"]`)!;

        expect(help.classList).toContain('sr-only');
        expect(help.textContent).toContain(helpKey);
        expect(query(field)?.getAttribute('aria-describedby')?.split(' ')).toContain(`pool-${setting}-help`);
    });

    it('should name an out-of-range number of correct options below the fields', () => {
        setup(false, withMultipleChoice);
        component.setMultipleChoiceMinCorrectOptions(undefined);
        fixture.detectChanges();

        expect(component.advancedCollapsed()).toBe(false);
        expect(query('[data-testid="pool-correct-options-error"]')).toBeNull();
        expect(query('[data-testid="pool-correct-options-range-error"]')?.textContent).toContain('artemisApp.hyperion.quizQuestionPool.settings.correctOptionsRange');
    });

    it.each([
        ['explanations', 'explanationsEnabled', (dialog: QuizQuestionPoolSettingsDialogComponent) => dialog.setExplanationsEnabled(true)],
        ['only-reviewed', 'onlyReviewedQuestions', (dialog: QuizQuestionPoolSettingsDialogComponent) => dialog.setOnlyReviewedQuestions(true)],
        ['transcripts', 'transcriptsEnabled', (dialog: QuizQuestionPoolSettingsDialogComponent) => dialog.setTranscriptsEnabled(true)],
        ['visual-analysis', 'visualAnalysisEnabled', (dialog: QuizQuestionPoolSettingsDialogComponent) => dialog.setVisualAnalysisEnabled(true)],
    ])('should switch the %s option on, which is off by default', (option, setting, switchOn) => {
        setup();
        expandAdvanced();
        const emitted = vi.fn();
        component.save.subscribe(emitted);

        expect((query(`#pool-${option}-enabled`) as HTMLInputElement).checked).toBe(false);
        expect(query(`label[for="pool-${option}-enabled"]`)?.textContent?.trim()).toBe(`artemisApp.hyperion.quizQuestionPool.settings.${setting}`);
        switchOn(component);
        component.submit();

        expect(emitted).toHaveBeenCalledWith({ ...withoutExplanations, [setting]: true });
    });

    it('should show the tooltip of a help icon on keyboard focus', () => {
        setup();
        expandAdvanced();
        const info = query('[data-testid="pool-transcripts-info"] span[tabindex="0"]')!;

        vi.useFakeTimers();
        document.dispatchEvent(new KeyboardEvent('keydown', { key: 'Tab' }));
        info.dispatchEvent(new FocusEvent('focusin', { bubbles: true }));
        flushTooltip();
        expect(tooltipText()).toContain('artemisApp.hyperion.quizQuestionPool.settings.transcriptsHelp');
        expect(info.getAttribute('aria-describedby')).toMatch(/^tumaet-ui-tooltip-/);

        info.dispatchEvent(new FocusEvent('focusout', { bubbles: true }));
        flushTooltip();
        expect(tooltipText()).toBeUndefined();
    });

    it('should mark the figure descriptions as not recommended', () => {
        setup();
        expandAdvanced();
        const tag = query('[data-testid="pool-visual-analysis-not-recommended"]')!;

        expect(tag.textContent?.trim()).toBe('artemisApp.hyperion.quizQuestionPool.settings.notRecommended');
        expect(tag.querySelector('span')?.getAttribute('data-severity')).toBe('warn');
    });

    it('should show the multiple-choice count only while multiple-choice questions are enabled', () => {
        setup();
        expect(query('#pool-multiple-choice-questions')).toBeNull();

        component.setMultipleChoiceEnabled(true);
        fixture.detectChanges();

        expect(query('#pool-multiple-choice-questions')).not.toBeNull();
        component.setMultipleChoiceQuestionsPerTenSlides(55);
        expect(component.isValid()).toBe(false);
        component.setMultipleChoiceQuestionsPerTenSlides(5);
        expect(component.isValid()).toBe(true);
    });

    it('should refuse a correct-option range that is out of order while multiple-choice questions are enabled', () => {
        setup();
        component.setMultipleChoiceEnabled(true);
        fixture.detectChanges();
        expandAdvanced();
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
        expandAdvanced();
        await fixture.whenStable();
        const emitted = vi.fn();
        component.save.subscribe(emitted);

        const count = query('#pool-multiple-choice-questions') as HTMLInputElement;
        count.value = '0.7';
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
        const { explanationsEnabled: _unchanged, onlyReviewedQuestions: _unchangedReviewed, ...storedWithoutExplanations } = stored;
        expect(emitted).toHaveBeenCalledWith({ ...storedWithoutExplanations, multipleChoiceEnabled: false, multipleChoiceQuestionsPerTenSlides: 7 });
    });

    it('should restore an invalid hidden count without discarding a valid edited range', () => {
        setup();
        component.setMultipleChoiceEnabled(true);
        component.setMultipleChoiceQuestionsPerTenSlides(undefined);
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

    it('should close on cancel', () => {
        setup();

        component.cancel();

        expect(component.visible()).toBe(false);
    });
});
