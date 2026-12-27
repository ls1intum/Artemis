import { vi } from 'vitest';
import { ApplicationRef, DebugElement } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { MockComponent } from 'ng-mocks';
import { ExerciseUpdateNotificationComponent } from 'app/exercise/exercise-update-notification/exercise-update-notification.component';
import { By } from '@angular/platform-browser';
import { MockTranslateService } from 'test/helpers/mocks/service/mock-translate.service';
import { TranslateService } from '@ngx-translate/core';
import { provideHttpClient } from '@angular/common/http';
import { FormFooterComponent } from 'app/shared-ui/form/form-footer/form-footer.component';
import { FormFooterHintComponent } from 'app/shared-ui/form/form-footer/form-footer-hint.component';
import { TumAetUiButtonDirective } from '@tumaet/ui-angular/button';
import { TumAetUiTooltipDirective } from '@tumaet/ui-angular/tooltip';
import { ValidationReason } from 'app/exercise/shared/entities/exercise/exercise.model';
import { FormSectionStatus } from 'app/shared-ui/form/form-section/form-section-status';
import { scrollToFormField, scrollToFormSection } from 'app/shared-ui/form/form-section/form-section-scroll';

vi.mock('app/shared-ui/form/form-section/form-section-scroll', () => ({ scrollToFormField: vi.fn(), scrollToFormSection: vi.fn() }));

describe('FormFooterComponent', () => {
    let fixture: ComponentFixture<FormFooterComponent>;
    let comp: FormFooterComponent;

    beforeEach(() => {
        TestBed.configureTestingModule({
            imports: [MockComponent(ExerciseUpdateNotificationComponent)],
            providers: [{ provide: TranslateService, useClass: MockTranslateService }, provideHttpClient()],
        })
            .compileComponents()
            .then(() => {
                fixture = TestBed.createComponent(FormFooterComponent);
                comp = fixture.componentInstance;
            });
    });

    afterEach(() => {
        if (vi.isFakeTimers()) {
            vi.runOnlyPendingTimers();
            vi.useRealTimers();
        }
        vi.restoreAllMocks();
    });

    const findSubmitTooltipHost = (): DebugElement => {
        const host = fixture.debugElement.queryAll(By.directive(TumAetUiTooltipDirective)).find((candidate) => (candidate.nativeElement as HTMLElement).id === 'save-entity');
        if (!host) {
            throw new Error('expected the submit button to carry the tooltip');
        }
        return host;
    };

    const showTooltip = (host: DebugElement): void => {
        (host.nativeElement as HTMLElement).dispatchEvent(new MouseEvent('mouseenter'));
        vi.advanceTimersByTime(200);
        TestBed.inject(ApplicationRef).tick();
    };

    it('uses the texts of other entities and leaves out the message to the students', async () => {
        fixture.componentRef.setInput('createKey', 'some.create');
        fixture.componentRef.setInput('hasNotification', false);
        fixture.componentRef.setInput('isCreation', true);
        expect(comp.saveTitle()).toBe('some.create');

        fixture.componentRef.setInput('isCreation', false);
        await fixture.whenStable();
        expect(comp.saveTitle()).toBe('entity.action.save');
        expect(fixture.debugElement.query(By.directive(ExerciseUpdateNotificationComponent))).toBeNull();
    });

    it('saves with Enter only where the form asks for it', async () => {
        const button = (): HTMLButtonElement => fixture.nativeElement.querySelector('#save-entity');
        await fixture.whenStable();
        expect(button().type).toBe('button');

        fixture.componentRef.setInput('submitsWithEnter', true);
        await fixture.whenStable();
        expect(button().type).toBe('submit');
    });

    it('update title depending on input signals', () => {
        fixture.componentRef.setInput('isCreation', true);
        fixture.componentRef.setInput('isImport', false);
        expect(comp.saveTitle()).toBe('artemisApp.exercise.form.create');

        fixture.componentRef.setInput('isImport', true);
        expect(comp.saveTitle()).toBe('entity.action.import');

        fixture.componentRef.setInput('isImport', false);
        fixture.componentRef.setInput('isCreation', false);

        expect(comp.saveTitle()).toBe('entity.action.save');
    });

    it('says that a new entry can be created, or what the page names instead', () => {
        fixture.componentRef.setInput('isCreation', true);
        fixture.componentRef.setInput('isImport', false);
        fixture.detectChanges();
        expect(fixture.nativeElement.textContent).toContain('artemisApp.exercise.form.footer.readyToCreate');

        fixture.componentRef.setInput('readyToCreateKey', 'some.ready');
        fixture.detectChanges();
        expect(fixture.nativeElement.textContent).toContain('some.ready');
        expect(fixture.nativeElement.textContent).not.toContain('artemisApp.exercise.form.footer.readyToCreate');
    });

    it.each([true, false])('gives the save button the main color (import: %s)', (isImport) => {
        fixture.componentRef.setInput('isImport', isImport);
        fixture.detectChanges();
        const saveButton = fixture.debugElement.query(By.css('#save-entity'));
        expect(saveButton.injector.get(TumAetUiButtonDirective).severity()).toBe('primary');
    });

    it('should render the save button label from the resolved title', () => {
        fixture.componentRef.setInput('isCreation', true);
        fixture.componentRef.setInput('isImport', false);
        fixture.detectChanges();

        const saveButton = fixture.debugElement.query(By.css('#save-entity')).nativeElement as HTMLElement;
        expect(saveButton.querySelector('span')?.textContent).toBe('artemisApp.exercise.form.create');
    });

    it('should display saving badge when isSaving is true', () => {
        fixture.componentRef.setInput('isSaving', true);
        fixture.detectChanges();
        const savingBadge = fixture.debugElement.query(By.css('[data-testid="form-footer-saving"]'));
        expect(savingBadge).toBeTruthy();
    });

    it('should not display the exercise update notification when in creation or import mode', () => {
        fixture.componentRef.setInput('isCreation', true);
        fixture.componentRef.setInput('isImport', false);
        fixture.detectChanges();
        const notificationComponent = fixture.debugElement.query(By.css('jhi-exercise-update-notification'));
        expect(notificationComponent).toBeNull();
    });

    it('should not render an invalid input badge', () => {
        fixture.componentRef.setInput('invalidReasons', [{ translateKey: 'test.key', translateValues: {} }]);
        fixture.detectChanges();

        expect(fixture.debugElement.query(By.css('tumaet-ui-tag'))).toBeNull();
    });

    it('should render every invalid reason as its own list item', () => {
        vi.useFakeTimers();
        fixture.componentRef.setInput('invalidReasons', [
            { translateKey: 'first.reason', translateValues: {} },
            { translateKey: 'second.reason', translateValues: {} },
        ]);
        fixture.detectChanges();

        showTooltip(findSubmitTooltipHost());

        const items = Array.from(document.querySelectorAll('.tumaet-ui-tooltip-bubble li'));
        expect(items.map((item) => item.textContent?.trim())).toEqual(['first.reason', 'second.reason']);
    });

    // aria-disabled keeps pointer events, so the blocked button itself can host the tooltip.
    it('should attach the tooltip to the submit button itself', () => {
        fixture.componentRef.setInput('invalidReasons', [{ translateKey: 'test.key', translateValues: {} }]);
        fixture.detectChanges();

        expect((findSubmitTooltipHost().nativeElement as HTMLElement).tagName).toBe('BUTTON');
    });

    it('should not open the submit tooltip when the form is valid', () => {
        vi.useFakeTimers();
        fixture.componentRef.setInput('invalidReasons', []);
        fixture.detectChanges();

        showTooltip(findSubmitTooltipHost());

        expect(document.querySelector('.tumaet-ui-tooltip-bubble')).toBeNull();
    });

    it('should mark the save button aria-disabled but keep it focusable when there are invalid reasons', () => {
        fixture.componentRef.setInput('invalidReasons', [{ translateKey: 'test.key', translateValues: {} }]);
        fixture.componentRef.setInput('isDisabled', false);
        fixture.detectChanges();

        const saveButton = fixture.debugElement.query(By.css('#save-entity')).nativeElement as HTMLButtonElement;
        expect(saveButton.getAttribute('aria-disabled')).toBe('true');
        // a natively disabled button leaves the tab order, so keyboard users could never reach the reasons
        expect(saveButton.disabled).toBeFalsy();
        expect(saveButton.getAttribute('aria-describedby')).toBe('form-footer-invalid-reasons');
        expect(document.getElementById('form-footer-invalid-reasons')).not.toBeNull();
    });

    it('should describe the blocked save button only once while its tooltip is open', () => {
        vi.useFakeTimers();
        fixture.componentRef.setInput('invalidReasons', [
            { translateKey: 'reason.one', translateValues: {} },
            { translateKey: 'reason.two', translateValues: {} },
        ]);
        fixture.detectChanges();

        const host = findSubmitTooltipHost();
        const button = host.nativeElement as HTMLElement;
        button.dispatchEvent(new FocusEvent('focusin', { bubbles: true }));
        vi.advanceTimersByTime(300);
        TestBed.inject(ApplicationRef).tick();

        // The tooltip renders the same reasons, so letting it describe the host too would announce each one twice.
        expect(document.querySelector('.tumaet-ui-tooltip-bubble')).not.toBeNull();
        expect(button.getAttribute('aria-describedby')).toBe('form-footer-invalid-reasons');
    });

    it('should not emit save when the blocked button is clicked', () => {
        fixture.componentRef.setInput('invalidReasons', [{ translateKey: 'test.key', translateValues: {} }]);
        fixture.detectChanges();
        const saveSpy = vi.fn();
        fixture.componentInstance.save.subscribe(saveSpy);

        (fixture.debugElement.query(By.css('#save-entity')).nativeElement as HTMLButtonElement).click();

        expect(saveSpy).not.toHaveBeenCalled();
    });

    describe('when the displayed reasons may be outdated', () => {
        const staleReasons = [{ translateKey: 'test.key', translateValues: {} }];
        const clickSave = () => (fixture.debugElement.query(By.css('#save-entity')).nativeElement as HTMLButtonElement).click();

        it('should emit save when the form is valid on a fresh check', () => {
            fixture.componentRef.setInput('invalidReasons', staleReasons);
            fixture.componentRef.setInput('revalidate', () => []);
            fixture.detectChanges();
            const saveSpy = vi.fn();
            fixture.componentInstance.save.subscribe(saveSpy);

            clickSave();

            expect(saveSpy).toHaveBeenCalledOnce();
        });

        it('should not emit save when the fresh check still finds reasons', () => {
            fixture.componentRef.setInput('invalidReasons', staleReasons);
            fixture.componentRef.setInput('revalidate', () => staleReasons);
            fixture.detectChanges();
            const saveSpy = vi.fn();
            fixture.componentInstance.save.subscribe(saveSpy);

            clickSave();

            expect(saveSpy).not.toHaveBeenCalled();
        });

        it('should not let a fresh check override a save that is already in progress', () => {
            fixture.componentRef.setInput('invalidReasons', staleReasons);
            fixture.componentRef.setInput('revalidate', () => []);
            fixture.componentRef.setInput('isSaving', true);
            fixture.detectChanges();
            const saveSpy = vi.fn();
            fixture.componentInstance.save.subscribe(saveSpy);

            clickSave();

            expect(saveSpy).not.toHaveBeenCalled();
        });

        it('should block save when there are reasons and no way to check them again', () => {
            // the text, modeling and file upload update pages pass no revalidate, so their displayed reasons stay authoritative
            fixture.componentRef.setInput('invalidReasons', staleReasons);
            fixture.detectChanges();
            const saveSpy = vi.fn();
            fixture.componentInstance.save.subscribe(saveSpy);

            clickSave();

            expect(saveSpy).not.toHaveBeenCalled();
        });

        it('should not check the form again when no reasons are displayed', () => {
            const revalidate = vi.fn(() => staleReasons);
            fixture.componentRef.setInput('invalidReasons', []);
            fixture.componentRef.setInput('revalidate', revalidate);
            fixture.detectChanges();
            const saveSpy = vi.fn();
            fixture.componentInstance.save.subscribe(saveSpy);

            clickSave();

            expect(revalidate).not.toHaveBeenCalled();
            expect(saveSpy).toHaveBeenCalledOnce();
        });

        it('should check the form again once for every click that the displayed reasons block', () => {
            const revalidate = vi.fn<() => ValidationReason[]>().mockReturnValueOnce(staleReasons).mockReturnValueOnce([]);
            fixture.componentRef.setInput('invalidReasons', staleReasons);
            fixture.componentRef.setInput('revalidate', revalidate);
            fixture.detectChanges();
            const saveSpy = vi.fn();
            fixture.componentInstance.save.subscribe(saveSpy);

            clickSave();
            expect(revalidate).toHaveBeenCalledTimes(1);
            expect(saveSpy).not.toHaveBeenCalled();

            // the answer is read at click time and not remembered from the click before
            clickSave();
            expect(revalidate).toHaveBeenCalledTimes(2);
            expect(saveSpy).toHaveBeenCalledOnce();
        });

        it.each([
            { name: 'the footer is disabled', input: 'isDisabled' },
            { name: 'a save is running', input: 'isSaving' },
        ])('should neither emit nor check the form again when $name', ({ input }) => {
            const revalidate = vi.fn(() => []);
            fixture.componentRef.setInput('invalidReasons', staleReasons);
            fixture.componentRef.setInput('revalidate', revalidate);
            fixture.componentRef.setInput(input, true);
            fixture.detectChanges();
            const saveSpy = vi.fn();
            fixture.componentInstance.save.subscribe(saveSpy);

            clickSave();

            expect(saveSpy).not.toHaveBeenCalled();
            expect(revalidate).not.toHaveBeenCalled();
        });
    });

    it('should emit save when the button is not blocked', () => {
        fixture.componentRef.setInput('invalidReasons', []);
        fixture.componentRef.setInput('isDisabled', false);
        fixture.componentRef.setInput('isSaving', false);
        fixture.detectChanges();
        const saveSpy = vi.fn();
        fixture.componentInstance.save.subscribe(saveSpy);

        (fixture.debugElement.query(By.css('#save-entity')).nativeElement as HTMLButtonElement).click();

        expect(saveSpy).toHaveBeenCalledOnce();
    });

    it('should enable save button when form is valid', () => {
        fixture.componentRef.setInput('invalidReasons', []);
        fixture.componentRef.setInput('isDisabled', false);
        fixture.componentRef.setInput('isSaving', false);
        fixture.detectChanges();
        const saveButton = fixture.debugElement.query(By.css('#save-entity')).nativeElement as HTMLButtonElement;
        expect(saveButton.getAttribute('aria-disabled')).toBe('false');
        expect(saveButton.getAttribute('aria-describedby')).toBeNull();
    });

    it('should disable save button when saving is in progress', () => {
        fixture.componentRef.setInput('invalidReasons', []);
        fixture.componentRef.setInput('isDisabled', false);
        fixture.componentRef.setInput('isSaving', true);
        fixture.detectChanges();
        const saveButton = fixture.debugElement.query(By.css('#save-entity')).nativeElement as HTMLButtonElement;
        expect(saveButton.getAttribute('aria-disabled')).toBe('true');
    });

    it('offers normal save and cancel without an AI-generation entry point', () => {
        fixture.componentRef.setInput('isCreation', true);
        fixture.detectChanges();
        expect(fixture.nativeElement.querySelector('#save-entity')).not.toBeNull();
        expect(fixture.nativeElement.querySelector('#cancel-save')).not.toBeNull();
        expect(fixture.nativeElement.querySelector('#generate-with-ai')).toBeNull();
    });

    describe('hint', () => {
        const footer = 'artemisApp.exercise.form.footer';
        const packageName = { translateKey: 'reason.package', translateValues: {}, field: { labelKey: 'label.package', elementId: 'field_packageName' } };
        const points = { translateKey: 'reason.points', translateValues: {}, field: { labelKey: 'label.points', elementId: 'field_points' } };
        const withoutField = { translateKey: 'reason', translateValues: {} };
        const question = (index: number): ValidationReason => ({ translateKey: 'reason.question', translateValues: { index } });
        const sections: FormSectionStatus[] = [
            { title: 'general', valid: true },
            { title: 'grading', valid: false },
        ];

        const query = (testId: string) => fixture.nativeElement.querySelector(`[data-testid="${testId}"]`) as HTMLElement;
        const render = async (inputs: Record<string, unknown>) => {
            Object.entries(inputs).forEach(([name, value]) => fixture.componentRef.setInput(name, value));
            await fixture.whenStable();
        };

        beforeEach(() => {
            vi.mocked(scrollToFormField).mockReset().mockReturnValue(true);
            vi.mocked(scrollToFormSection).mockReset();
        });

        it('names the first field to correct and jumps to it', async () => {
            await render({ isCreation: true, invalidReasons: [packageName, points] });
            const hint = query('form-footer-hint');
            expect(hint.textContent).toContain('label.package');
            expect(hint.textContent).not.toContain('label.points');
            hint.querySelector('button')!.click();
            expect(scrollToFormField).toHaveBeenCalledExactlyOnceWith('field_packageName');
            expect(scrollToFormSection).not.toHaveBeenCalled();
        });

        it('names the next field once the first one is corrected', async () => {
            await render({ isCreation: true, invalidReasons: [packageName, points] });
            expect(query('form-footer-hint').textContent).toContain(`${footer}.fieldsToCorrect`);
            await render({ invalidReasons: [points] });
            expect(query('form-footer-hint').textContent).toContain(`${footer}.fieldToCorrect`);
            expect(query('form-footer-hint').textContent).toContain('label.points');
        });

        it('counts a field with two reasons once', async () => {
            await render({ isCreation: true, invalidReasons: [packageName, packageName] });
            expect((fixture.debugElement.query(By.directive(FormFooterHintComponent)).componentInstance as FormFooterHintComponent).fieldCount()).toBe(1);
        });

        it.each([
            { reasons: [question(1), question(2)], count: 2 },
            { reasons: [question(1), question(1)], count: 1 },
            { reasons: [withoutField, question(1)], count: 2 },
            // A field counts once, even if the values of its reasons differ.
            { reasons: [packageName, Object.assign({}, packageName, { translateKey: 'reason.length', translateValues: { max: 5 } })], count: 1 },
        ])('counts $count for reasons with and without values %#', async ({ reasons, count }) => {
            await render({ isCreation: true, invalidReasons: reasons, sections });
            expect((fixture.debugElement.query(By.directive(FormFooterHintComponent)).componentInstance as FormFooterHintComponent).fieldCount()).toBe(count);
        });

        it('names the question instead of the section for a numbered reason', async () => {
            const translate = vi.spyOn(TestBed.inject(TranslateService), 'get');
            await render({ isCreation: true, invalidReasons: [question(3)], sections });
            const button = query('form-footer-hint').querySelector('button')!;
            expect(button.textContent).toContain(`${footer}.question`);
            expect(translate).toHaveBeenCalledWith(`${footer}.question`, { index: 3 });
            button.click();
            expect(scrollToFormSection).toHaveBeenCalledExactlyOnceWith('grading');
        });

        it('names the section for a reason without a field', async () => {
            await render({ isCreation: true, invalidReasons: [withoutField], sections });
            const hint = query('form-footer-hint');
            expect(hint.textContent).toContain('grading');
            hint.querySelector('button')!.click();
            expect(scrollToFormSection).toHaveBeenCalledExactlyOnceWith('grading');
            expect(scrollToFormField).not.toHaveBeenCalled();
        });

        it('names the section when the first reason has no field, although a later one has', async () => {
            await render({ isCreation: true, invalidReasons: [withoutField, points], sections });
            const hint = query('form-footer-hint');
            expect(hint.textContent).toContain('grading');
            expect(hint.textContent).not.toContain('label.points');
            hint.querySelector('button')!.click();
            expect(scrollToFormSection).toHaveBeenCalledExactlyOnceWith('grading');
            expect(scrollToFormField).not.toHaveBeenCalled();
        });

        it('shows the first reason when it has no field and every section is valid, although a later reason has a field', async () => {
            await render({ isCreation: true, invalidReasons: [withoutField, points], sections: [{ title: 'general', valid: true }] });
            const hint = query('form-footer-hint');
            expect(hint.textContent).toContain('reason');
            expect(hint.textContent).not.toContain('label.points');
            expect(hint.querySelector('button')).toBeNull();
        });

        it('jumps to the first invalid section when the field is not in the page', async () => {
            vi.mocked(scrollToFormField).mockReturnValue(false);
            await render({ isCreation: true, invalidReasons: [packageName], sections });
            query('form-footer-hint').querySelector('button')!.click();
            expect(scrollToFormSection).toHaveBeenCalledExactlyOnceWith('grading');
        });

        it('shows the reason itself when neither a field nor a section is known', async () => {
            await render({ isCreation: true, invalidReasons: [withoutField] });
            expect(query('form-footer-hint').textContent).toContain('reason');
            expect(query('form-footer-hint').querySelector('button')).toBeNull();
        });

        it('says that the exercise can be created when nothing blocks saving', async () => {
            await render({ isCreation: true, invalidReasons: [], sections: [{ title: 'general', valid: false }] });
            expect(query('form-footer-hint').textContent).toContain('artemisApp.exercise.form.footer.readyToCreate');
        });

        it('says that the exercise can be imported when nothing blocks saving', async () => {
            await render({ isCreation: true, isImport: true, invalidReasons: [] });
            expect(query('form-footer-hint').textContent).toContain(`${footer}.readyToImport`);
        });

        it.each(['isDisabled', 'isSaving'])('does not claim to be ready while %s blocks the button', async (input) => {
            await render({ isCreation: true, invalidReasons: [], [input]: true });
            expect(query('form-footer-hint')).toBeNull();
        });

        it('says that an existing entity has unsaved changes', async () => {
            fixture.componentRef.setInput('isCreation', false);
            fixture.componentRef.setInput('hasNotification', false);
            fixture.componentRef.setInput('hasUnsavedChanges', true);
            await fixture.whenStable();

            expect(fixture.nativeElement.querySelector('[data-testid="form-footer-hint"]').textContent).toContain('artemisApp.exercise.form.footer.unsavedChanges');
        });

        it('leaves the space to the message to students while editing, except for a field to correct', async () => {
            await render({ invalidReasons: [] });
            expect(query('form-footer-hint')).toBeNull();
            await render({ invalidReasons: [points] });
            expect(query('form-footer-hint').textContent).toContain('label.points');
        });
    });
});
