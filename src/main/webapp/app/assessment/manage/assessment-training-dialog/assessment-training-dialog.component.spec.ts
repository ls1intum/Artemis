import { ComponentFixture, TestBed } from '@angular/core/testing';
import { TranslateService } from '@ngx-translate/core';
import { beforeEach, describe, expect, it, vi } from 'vitest';
import { AssessmentTrainingDialogComponent } from 'app/assessment/manage/assessment-training-dialog/assessment-training-dialog.component';
import { ExampleSubmissionMode } from 'app/assessment/shared/entities/example-submission.model';
import { MockTranslateService } from 'test/helpers/mocks/service/mock-translate.service';

describe('AssessmentTrainingDialogComponent', () => {
    let fixture: ComponentFixture<AssessmentTrainingDialogComponent>;
    let component: AssessmentTrainingDialogComponent;

    beforeEach(() => {
        TestBed.configureTestingModule({
            imports: [AssessmentTrainingDialogComponent],
            providers: [{ provide: TranslateService, useClass: MockTranslateService }],
        });
        fixture = TestBed.createComponent(AssessmentTrainingDialogComponent);
        component = fixture.componentInstance;
        fixture.componentRef.setInput('visible', true);
        fixture.detectChanges();
    });

    it('should create an example to read without a title by default', () => {
        const confirmed = vi.spyOn(component.confirmed, 'emit');

        document.querySelector<HTMLButtonElement>('[data-testid="assessment-training-confirm"]')!.click();

        expect(confirmed).toHaveBeenCalledWith({ title: undefined, usedForTutorial: false });
        expect(component.visible()).toBe(false);
    });

    it('should emit the title without surrounding spaces and the chosen mode', () => {
        const confirmed = vi.spyOn(component.confirmed, 'emit');
        const title = document.querySelector<HTMLInputElement>('[data-testid="assessment-training-title"]')!;
        title.value = '  Missing association ';
        title.dispatchEvent(new Event('input'));
        component.mode.set(ExampleSubmissionMode.ASSESS_CORRECTLY);

        component.confirm();

        expect(confirmed).toHaveBeenCalledWith({ title: 'Missing association', usedForTutorial: true });
    });

    it('should start over when it opens again', () => {
        component.title.set('Missing association');
        component.mode.set(ExampleSubmissionMode.ASSESS_CORRECTLY);

        fixture.componentRef.setInput('visible', false);
        fixture.detectChanges();
        fixture.componentRef.setInput('visible', true);
        fixture.detectChanges();

        expect(component.title()).toBe('');
        expect(component.mode()).toBe(ExampleSubmissionMode.READ_AND_CONFIRM);
    });
});
