import { ComponentFixture, TestBed } from '@angular/core/testing';
import { By } from '@angular/platform-browser';
import { Course } from 'app/course/shared/entities/course.model';
import { ModelingExercise } from 'app/modeling/shared/entities/modeling-exercise.model';
import { ModelingSubmission } from 'app/modeling/shared/entities/modeling-submission.model';
import { ModelingExamSummaryComponent } from 'app/exam/overview/summary/exercises/modeling-exam-summary/modeling-exam-summary.component';
import { ModelingSubmissionComponent } from 'app/modeling/overview/modeling-submission/modeling-submission.component';
import { UMLDiagramType } from '@tumaet/apollon/model';
import { provideHttpClientTesting } from '@angular/common/http/testing';
import { provideHttpClient } from '@angular/common/http';
import { AccountService } from 'app/core/auth/account.service';
import { MockAccountService } from 'test/helpers/mocks/service/mock-account.service';
import { AlertService } from 'app/foundation/service/alert.service';
import { MockProvider } from 'ng-mocks';
import { MockActivatedRoute } from 'test/helpers/mocks/activated-route/mock-activated-route';
import { ActivatedRoute } from '@angular/router';
import { ProfileService } from 'app/core/layouts/profiles/shared/profile.service';
import { MockProfileService } from 'test/helpers/mocks/service/mock-profile.service';
import { MockTranslateService } from 'test/helpers/mocks/service/mock-translate.service';
import { TranslateService } from '@ngx-translate/core';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';

describe('ModelingExamSummaryComponent', () => {
    let fixture: ComponentFixture<ModelingExamSummaryComponent>;
    let component: ModelingExamSummaryComponent;

    beforeEach(async () => {
        await TestBed.configureTestingModule({
            providers: [
                { provide: AccountService, useClass: MockAccountService },
                MockProvider(AlertService),
                { provide: TranslateService, useClass: MockTranslateService },
                { provide: ActivatedRoute, useValue: new MockActivatedRoute() },
                { provide: ProfileService, useClass: MockProfileService },
                provideHttpClient(),
                provideHttpClientTesting(),
            ],
        }).compileComponents();
        fixture = TestBed.createComponent(ModelingExamSummaryComponent);
        component = fixture.componentInstance;
    });

    afterEach(() => {
        vi.restoreAllMocks();
    });

    it('should initialize', () => {
        fixture.detectChanges();
        expect(ModelingExamSummaryComponent).not.toBeNull();
        expect(component).not.toBeNull();
    });

    it('should show no submission when there is no uml model', () => {
        fixture.detectChanges();
        const el = fixture.debugElement.query((de) => de.nativeElement.textContent === 'No submission');
        expect(el).not.toBeNull();
        const modelingEditor = fixture.debugElement.query(By.directive(ModelingSubmissionComponent));
        expect(modelingEditor).toBeNull();
    });

    it('should show modeling submission when there is submission and exercise', () => {
        const mockSubmission = {
            explanationText: 'Test Explanation',
            model: JSON.stringify({
                id: 'test-diagram-id',
                version: '4.0.0',
                title: 'Test Diagram',
                type: 'ClassDiagram',
                nodes: [],
                edges: [],
                assessments: {},
            }),
        } as ModelingSubmission;
        const course = new Course();
        const exercise = { course: course, exerciseGroup: undefined, diagramType: UMLDiagramType.ClassDiagram, studentParticipations: [{ id: 1 }] } as ModelingExercise;
        course.isAtLeastInstructor = true;
        fixture.componentRef.setInput('exercise', exercise);
        fixture.componentRef.setInput('submission', mockSubmission);

        fixture.detectChanges();

        const modelingSubmissionComponent = fixture.debugElement.query(By.directive(ModelingSubmissionComponent))?.componentInstance;
        expect(modelingSubmissionComponent).toBeTruthy();
        expect(modelingSubmissionComponent.viewingPurpose()).toBe('owner');
    });

    it('should not show modeling submission when there is no submission or exercise', () => {
        fixture.detectChanges();

        const modelingSubmissionComponent = fixture.debugElement.query(By.directive(ModelingSubmissionComponent))?.componentInstance;
        expect(modelingSubmissionComponent).not.toBeTruthy();
    });
    it.each(['owner', 'staff-preview'] as const)('passes explicit %s purpose to its reusable editor', (purpose) => {
        fixture.componentRef.setInput('viewingPurpose', purpose);
        fixture.componentRef.setInput('exercise', { diagramType: UMLDiagramType.ClassDiagram, studentParticipations: [{ id: 1 }] } as ModelingExercise);
        fixture.componentRef.setInput('submission', {} as ModelingSubmission);
        fixture.detectChanges();
        const editor = fixture.debugElement.query(By.directive(ModelingSubmissionComponent)).componentInstance as ModelingSubmissionComponent;
        expect(editor.viewingPurpose()).toBe(purpose);
    });
});
