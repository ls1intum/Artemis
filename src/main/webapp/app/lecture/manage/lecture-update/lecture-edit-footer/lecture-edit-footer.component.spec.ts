import { ComponentFixture, TestBed } from '@angular/core/testing';
import { By } from '@angular/platform-browser';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { TranslateService } from '@ngx-translate/core';
import { MockPipe } from 'ng-mocks';
import dayjs from 'dayjs/esm';
import { TumAetUiTooltipDirective } from '@tumaet/ui-angular/tooltip';
import { LectureEditFooterComponent } from 'app/lecture/manage/lecture-update/lecture-edit-footer/lecture-edit-footer.component';
import { MockTranslateService } from 'test/helpers/mocks/service/mock-translate.service';
import { ValidationReason } from 'app/exercise/shared/entities/exercise/exercise.model';
import { ArtemisDatePipe } from 'app/foundation/pipes/artemis-date.pipe';

const TITLE_MISSING: ValidationReason = {
    translateKey: 'artemisApp.exercise.form.title.undefined',
    translateValues: {},
    field: { labelKey: 'artemisApp.lecture.title', elementId: 'field_title' },
};

describe('LectureEditFooterComponent', () => {
    let fixture: ComponentFixture<LectureEditFooterComponent>;
    let component: LectureEditFooterComponent;

    beforeEach(async () => {
        // The mock translation service returns each key as its text, so the rendered texts show which key a state uses.
        await TestBed.configureTestingModule({
            imports: [LectureEditFooterComponent],
            providers: [{ provide: TranslateService, useClass: MockTranslateService }],
        })
            .overrideComponent(LectureEditFooterComponent, {
                remove: { imports: [ArtemisDatePipe] },
                add: { imports: [MockPipe(ArtemisDatePipe, (date: dayjs.Dayjs) => date.format('HH:mm'))] },
            })
            .compileComponents();

        fixture = TestBed.createComponent(LectureEditFooterComponent);
        component = fixture.componentInstance;
    });

    afterEach(() => {
        vi.restoreAllMocks();
    });

    function setInputs(
        inputs: Partial<Record<'hasChanges' | 'hasUnsavedContent' | 'isSaving' | 'isSavingContent' | 'isAddingContent' | 'isEditMode', boolean>> & {
            savedAt?: dayjs.Dayjs;
            changedSections?: string[];
            invalidReasons?: ValidationReason[];
        },
    ): void {
        for (const [name, value] of Object.entries(inputs)) {
            fixture.componentRef.setInput(name, value);
        }
        fixture.detectChanges();
    }

    function element(testId: string): HTMLElement {
        return fixture.nativeElement.querySelector(`[data-testid="${testId}"]`);
    }

    function text(testId: string): string {
        return element(testId).textContent?.trim() ?? '';
    }

    function saveTooltip(): ReturnType<TumAetUiTooltipDirective['content']> {
        return fixture.debugElement.query(By.css('[data-testid="lecture-edit-save"]')).injector.get(TumAetUiTooltipDirective).content();
    }

    it('should offer Close and block saving while nothing changed', () => {
        setInputs({ hasChanges: false, isEditMode: true });
        const saveSpy = vi.fn();
        component.save.subscribe(saveSpy);

        expect(text('lecture-edit-leave')).toBe('entity.action.close');
        expect(text('lecture-edit-footer-status')).toBe('artemisApp.lecture.editFooter.noChanges');
        expect(element('lecture-edit-save').getAttribute('aria-disabled')).toBe('true');
        expect(saveTooltip()).toEqual(['artemisApp.lecture.editFooter.nothingToSave']);

        element('lecture-edit-save').click();
        expect(saveSpy).not.toHaveBeenCalled();
    });

    it('should offer Cancel and name the content when only content could not be saved, which Save does not cover', () => {
        setInputs({ hasChanges: false, hasUnsavedContent: true, changedSections: ['artemisApp.lecture.sections.units'] });

        expect(text('lecture-edit-leave')).toBe('entity.action.cancel');
        expect(text('lecture-edit-footer-status')).toContain('artemisApp.lecture.sections.units');
        expect(element('lecture-edit-save').getAttribute('aria-disabled')).toBe('true');
    });

    it('should offer Cancel, name the changed sections and save once something changed', () => {
        setInputs({ hasChanges: true, changedSections: ['artemisApp.exercise.form.sections.general', 'artemisApp.exercise.form.sections.schedule'] });
        const saveSpy = vi.fn();
        component.save.subscribe(saveSpy);

        expect(text('lecture-edit-leave')).toBe('entity.action.cancel');
        const status = text('lecture-edit-footer-status');
        expect(status).toContain('artemisApp.lecture.editFooter.unsavedChanges');
        expect(status).toContain('artemisApp.exercise.form.sections.general,');
        expect(status).toContain('artemisApp.exercise.form.sections.schedule');
        expect(element('lecture-edit-save').getAttribute('aria-disabled')).toBe('false');
        expect(saveTooltip()).toEqual([]);

        element('lecture-edit-save').click();
        expect(saveSpy).toHaveBeenCalledOnce();
    });

    it('should explain why invalid changes cannot be saved', () => {
        setInputs({ hasChanges: true, invalidReasons: [TITLE_MISSING] });

        expect(element('lecture-edit-save').getAttribute('aria-disabled')).toBe('true');
        expect(saveTooltip()).toEqual(['artemisApp.exercise.form.title.undefined']);
        expect(text('form-footer-hint')).toContain('artemisApp.lecture.title');
        expect(element('lecture-edit-footer-hint')).toBeNull();
        expect(text('lecture-edit-footer-status')).toContain('artemisApp.lecture.editFooter.unsavedChanges');
    });

    it('should say what a new lecture is missing before anything was entered', () => {
        setInputs({ hasChanges: false, isEditMode: false, invalidReasons: [TITLE_MISSING] });

        expect(saveTooltip()).toEqual(['artemisApp.exercise.form.title.undefined']);
        expect(element('lecture-edit-footer-status')).toBeNull();
        expect(text('form-footer-hint')).toContain('artemisApp.lecture.title');
    });

    it('should block both buttons while saving', () => {
        setInputs({ hasChanges: true, isSaving: true });

        expect(text('lecture-edit-footer-status')).toBe('artemisApp.lecture.editFooter.saving');
        expect((element('lecture-edit-leave') as HTMLButtonElement).disabled).toBe(true);
        expect(element('lecture-edit-save').getAttribute('aria-disabled')).toBe('true');
        expect(saveTooltip()).toEqual([]);
    });

    it('should say that content is being saved instead of claiming there is nothing unsaved, and keep Close', () => {
        setInputs({ hasChanges: false, isSavingContent: true, savedAt: dayjs('2026-10-01T09:30') });

        expect(text('lecture-edit-footer-status')).toBe('artemisApp.lecture.editFooter.savingContent');
        // Close asks while content is saved; it does not discard anything, so it is no Cancel.
        expect(text('lecture-edit-leave')).toBe('entity.action.close');
        expect((element('lecture-edit-leave') as HTMLButtonElement).disabled).toBe(false);
        expect(saveTooltip()).toEqual(['artemisApp.lecture.editFooter.nothingToSave']);
    });

    it('should name unsaved changes before content that is being saved', () => {
        setInputs({ hasChanges: false, hasUnsavedContent: true, isSavingContent: true, changedSections: ['artemisApp.lecture.sections.units'] });

        expect(text('lecture-edit-footer-status')).toContain('artemisApp.lecture.editFooter.unsavedChanges');
    });

    it('should confirm when the details were saved until the next change', () => {
        setInputs({ hasChanges: false, savedAt: dayjs('2026-10-01T09:30') });

        expect(text('lecture-edit-footer-status')).toContain('artemisApp.lecture.editFooter.saved');

        setInputs({ hasChanges: true, changedSections: ['artemisApp.exercise.form.sections.general'] });

        expect(text('lecture-edit-footer-status')).not.toContain('artemisApp.lecture.editFooter.saved');
    });

    it('should say where content is saved, depending on whether the lecture exists', () => {
        setInputs({ isEditMode: false });
        expect(text('lecture-edit-footer-hint')).toBe('artemisApp.lecture.editFooter.createHint');

        setInputs({ isEditMode: true });
        expect(text('lecture-edit-footer-hint')).toBe('artemisApp.lecture.editFooter.contentHint');

        setInputs({ isAddingContent: true });
        expect(text('lecture-edit-footer-hint')).toBe('artemisApp.lecture.editFooter.newItemHint');
        expect(saveTooltip()).toEqual(['artemisApp.lecture.editFooter.newItemHint']);
    });

    it('should emit leave for Close and Cancel alike', () => {
        const leaveSpy = vi.fn();
        component.leave.subscribe(leaveSpy);
        setInputs({ hasChanges: false });

        element('lecture-edit-leave').click();
        setInputs({ hasChanges: true });
        element('lecture-edit-leave').click();

        expect(leaveSpy).toHaveBeenCalledTimes(2);
    });
});
