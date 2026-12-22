import dayjs from 'dayjs/esm';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { TranslateService } from '@ngx-translate/core';
import { TumAetUiConfirmationService } from '@tumaet/ui-angular/confirm-dialog';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { AssessmentType } from 'app/assessment/shared/entities/assessment-type.model';
import { IS_DISPLAYED_IN_SIMPLE_MODE } from 'app/programming/manage/update/programming-exercise-update.helper';
import { ProgrammingExerciseAssessmentOptionsComponent } from 'app/programming/shared/programming-exercise-assessment-options/programming-exercise-assessment-options.component';
import { MockTranslateService } from 'test/helpers/mocks/service/mock-translate.service';

describe('ProgrammingExerciseAssessmentOptionsComponent', () => {
    let fixture: ComponentFixture<ProgrammingExerciseAssessmentOptionsComponent>;
    let component: ProgrammingExerciseAssessmentOptionsComponent;

    beforeEach(() => {
        TestBed.configureTestingModule({ providers: [{ provide: TranslateService, useClass: MockTranslateService }] });
    });

    afterEach(() => {
        vi.restoreAllMocks();
    });

    /** Finds a button of the open confirmation dialog by its label; the translate mock renders the key. */
    function findConfirmDialogButton(label: string): HTMLButtonElement {
        const button = Array.from(document.querySelectorAll<HTMLButtonElement>('button')).find((candidate) => candidate.textContent?.trim() === label);
        if (!button) {
            throw new Error(`No button labelled "${label}" found`);
        }
        return button;
    }

    function renderOptions(options: { assessmentType?: AssessmentType; dueDate?: dayjs.Dayjs; allowComplaints?: boolean } = {}) {
        fixture = TestBed.createComponent(ProgrammingExerciseAssessmentOptionsComponent);
        component = fixture.componentInstance;
        fixture.componentRef.setInput('isExamMode', false);
        fixture.componentRef.setInput('complaintsInCourseEnabled', true);
        fixture.componentRef.setInput('dueDate', 'dueDate' in options ? options.dueDate : dayjs().add(6, 'days'));
        fixture.componentRef.setInput('assessmentType', options.assessmentType ?? AssessmentType.AUTOMATIC);
        fixture.componentRef.setInput('allowComplaintsForAutomaticAssessments', options.allowComplaints);
        fixture.detectChanges();
    }

    const byId = (id: string) => fixture.nativeElement.querySelector(`#${id}`) as HTMLInputElement | null;

    it('switches complaints off with manual assessment and keeps them otherwise', () => {
        renderOptions({ allowComplaints: true });
        expect(component.allowComplaintsForAutomaticAssessments()).toBe(true);

        fixture.componentRef.setInput('assessmentType', AssessmentType.SEMI_AUTOMATIC);
        fixture.detectChanges();
        expect(component.allowComplaintsForAutomaticAssessments()).toBe(false);

        // Only the user switches them on again: the choice has a meaning for automatic assessment (issue #13070).
        fixture.componentRef.setInput('assessmentType', AssessmentType.AUTOMATIC);
        component.allowComplaintsForAutomaticAssessments.set(true);
        fixture.detectChanges();
        expect(component.allowComplaintsForAutomaticAssessments()).toBe(true);
    });

    it('offers complaints in a course only if the course allows them', () => {
        renderOptions();
        expect(byId('allowComplaintsForAutomaticAssessment')).not.toBeNull();
        fixture.componentRef.setInput('complaintsInCourseEnabled', false);
        fixture.detectChanges();
        expect(byId('allowComplaintsForAutomaticAssessment')).toBeNull();
        fixture.componentRef.setInput('isExamMode', true);
        fixture.detectChanges();
        expect(byId('allowComplaintsForAutomaticAssessment')).not.toBeNull();
    });

    it('stores whether students see the test names', () => {
        renderOptions();
        byId('field_showTestNamesToStudents')!.click();
        expect(component.showTestNamesToStudents()).toBe(true);
    });

    it('shows nothing in the simple mode, but still switches complaints off with manual assessment', () => {
        renderOptions({ allowComplaints: true });
        fixture.componentRef.setInput('isInputDisplayedAccordingToCurrentOfSimpleOrAdvancedModeRecord', IS_DISPLAYED_IN_SIMPLE_MODE);
        fixture.componentRef.setInput('assessmentType', AssessmentType.SEMI_AUTOMATIC);
        fixture.detectChanges();
        expect(fixture.nativeElement.querySelector('input')).toBeNull();
        expect(component.allowComplaintsForAutomaticAssessments()).toBe(false);
    });

    it('should change the value for allowing complaints for exercise with automatic assessment', () => {
        renderOptions({ allowComplaints: false });

        const checkbox: HTMLInputElement = fixture.debugElement.nativeElement.querySelector('#allowComplaintsForAutomaticAssessment');

        expect(component.allowComplaintsForAutomaticAssessments()).toBe(false);
        expect(checkbox.checked).toBe(false);

        checkbox.click();
        fixture.detectChanges();

        expect(component.allowComplaintsForAutomaticAssessments()).toBe(true);
    });

    it('should preserve a persisted allowComplaintsForAutomaticAssessments on load for automatic assessment (issue #13070)', () => {
        renderOptions({ allowComplaints: true });

        // The on-load effect must not reset the persisted value in AUTOMATIC mode, otherwise the setting is lost
        // (saved as false) every time the exercise editor is opened.
        expect(component.allowComplaintsForAutomaticAssessments()).toBe(true);
    });

    it('should enable checkbox for complaints on automatic assessments for exam exercises with automatic assessment', () => {
        renderOptions({ dueDate: undefined });
        fixture.componentRef.setInput('isExamMode', true);
        fixture.detectChanges();

        expect(fixture.debugElement.nativeElement.querySelector('#allowComplaintsForAutomaticAssessment').disabled).toBe(false);
    });

    it.each([true, false])('should disable checkbox for complaints on automatic assessments for exercises without automatic assessment', async (examMode: boolean) => {
        renderOptions({ assessmentType: AssessmentType.SEMI_AUTOMATIC });
        fixture.componentRef.setInput('isExamMode', examMode);
        await fixture.whenStable();
        fixture.detectChanges();

        expect(fixture.debugElement.nativeElement.querySelector('#allowComplaintsForAutomaticAssessment').disabled).toBe(true);
    });

    it('should disable checkbox for complaints on automatic assessments for course exercises with automatic assessment but without due date', async () => {
        renderOptions({ dueDate: undefined });

        fixture.componentRef.setInput('isExamMode', false);
        await fixture.whenStable();
        fixture.detectChanges();

        expect(fixture.debugElement.nativeElement.querySelector('#allowComplaintsForAutomaticAssessment').disabled).toBe(true);
    });

    it('should show a confirmation dialog when unchecking setTestCaseVisibilityToAfterDueDate in exam mode during import', async () => {
        renderOptions();
        fixture.componentRef.setInput('isImport', true);
        fixture.componentRef.setInput('isExamMode', true);
        fixture.componentRef.setInput('canChangeTestCaseVisibility', true);
        fixture.componentRef.setInput('setTestCaseVisibilityToAfterDueDate', true);
        await fixture.whenStable();
        fixture.detectChanges();

        const confirmationService = fixture.debugElement.injector.get(TumAetUiConfirmationService);
        const confirmSpy = vi.spyOn(confirmationService, 'confirm');

        const checkbox = fixture.debugElement.nativeElement.querySelector('#setTestCaseVisibilityToAfterDueDate-checkbox');
        checkbox.click();
        fixture.detectChanges();

        expect(confirmSpy).toHaveBeenCalledOnce();
    });

    it('should stay checked when the user cancels the setTestCaseVisibilityToAfterDueDate confirmation dialog', async () => {
        renderOptions();
        fixture.componentRef.setInput('isImport', true);
        fixture.componentRef.setInput('isExamMode', true);
        fixture.componentRef.setInput('canChangeTestCaseVisibility', true);
        fixture.componentRef.setInput('setTestCaseVisibilityToAfterDueDate', true);
        await fixture.whenStable();
        fixture.detectChanges();

        const checkbox = fixture.debugElement.nativeElement.querySelector('#setTestCaseVisibilityToAfterDueDate-checkbox');
        checkbox.click();
        fixture.detectChanges();
        await fixture.whenStable();

        const rejectButton = findConfirmDialogButton('entity.action.cancel');
        rejectButton.click();
        fixture.detectChanges();
        await fixture.whenStable();

        expect(component.setTestCaseVisibilityToAfterDueDate()).toBe(true);
        // The native input has to agree with the drawn box, or the next click would check it again without a prompt.
        expect(checkbox.checked).toBe(true);
    });

    it('should uncheck when the user confirms the setTestCaseVisibilityToAfterDueDate confirmation dialog', async () => {
        renderOptions();
        fixture.componentRef.setInput('isImport', true);
        fixture.componentRef.setInput('isExamMode', true);
        fixture.componentRef.setInput('canChangeTestCaseVisibility', true);
        fixture.componentRef.setInput('setTestCaseVisibilityToAfterDueDate', true);
        await fixture.whenStable();
        fixture.detectChanges();

        const checkbox = fixture.debugElement.nativeElement.querySelector('#setTestCaseVisibilityToAfterDueDate-checkbox');
        checkbox.click();
        fixture.detectChanges();
        await fixture.whenStable();

        const acceptButton = findConfirmDialogButton('entity.action.confirm');
        acceptButton.click();
        fixture.detectChanges();
        await fixture.whenStable();

        expect(component.setTestCaseVisibilityToAfterDueDate()).toBe(false);
    });

    it('should not show a confirmation dialog when checking setTestCaseVisibilityToAfterDueDate in exam mode during import', async () => {
        renderOptions();
        fixture.componentRef.setInput('isImport', true);
        fixture.componentRef.setInput('isExamMode', true);
        fixture.componentRef.setInput('canChangeTestCaseVisibility', true);
        fixture.componentRef.setInput('setTestCaseVisibilityToAfterDueDate', false);
        await fixture.whenStable();
        fixture.detectChanges();

        const confirmationService = fixture.debugElement.injector.get(TumAetUiConfirmationService);
        const confirmSpy = vi.spyOn(confirmationService, 'confirm');

        const checkbox = fixture.debugElement.nativeElement.querySelector('#setTestCaseVisibilityToAfterDueDate-checkbox');
        checkbox.click();
        fixture.detectChanges();

        expect(confirmSpy).not.toHaveBeenCalled();
        expect(component.setTestCaseVisibilityToAfterDueDate()).toBe(true);
    });
});
