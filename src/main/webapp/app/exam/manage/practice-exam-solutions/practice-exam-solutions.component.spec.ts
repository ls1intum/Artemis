import { AccordionHarness } from '@angular/aria/accordion/testing';
import { TestbedHarnessEnvironment } from '@angular/cdk/testing/testbed';
import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { By } from '@angular/platform-browser';
import { ActivatedRoute, convertToParamMap } from '@angular/router';
import { TranslateService } from '@ngx-translate/core';
import { AccountService } from 'app/core/auth/account.service';
import { ExampleSolutionComponent } from 'app/exercise/example-solution/example-solution.component';
import { ProgrammingExerciseExampleSolutionRepoDownloadComponent } from 'app/programming/shared/actions/example-solution-repo-download/programming-exercise-example-solution-repo-download.component';
import { MockComponent } from 'ng-mocks';
import { BehaviorSubject } from 'rxjs';
import { MockTranslateService } from 'test/helpers/mocks/service/mock-translate.service';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { PracticeExamSolutionsComponent } from './practice-exam-solutions.component';

describe('PracticeExamSolutionsComponent', () => {
    let fixture: ComponentFixture<PracticeExamSolutionsComponent>;
    let http: HttpTestingController;
    let params: BehaviorSubject<ReturnType<typeof convertToParamMap>>;
    const isAtLeastTutorInCourseWithId = vi.fn();
    const groups = [
        {
            id: 3,
            title: 'Practice exercises',
            exercises: [
                { id: 4, title: 'Essay', programming: false },
                { id: 6, title: 'Programming', programming: true },
            ],
        },
    ];

    beforeEach(async () => {
        params = new BehaviorSubject(convertToParamMap({ courseId: '1', examId: '2' }));
        isAtLeastTutorInCourseWithId.mockReset().mockReturnValue(true);
        await TestBed.configureTestingModule({
            providers: [
                provideHttpClient(),
                provideHttpClientTesting(),
                { provide: ActivatedRoute, useValue: { paramMap: params, snapshot: { paramMap: params.value } } },
                { provide: TranslateService, useClass: MockTranslateService },
                { provide: AccountService, useValue: { isAtLeastTutorInCourseWithId } },
            ],
        })
            .overrideComponent(PracticeExamSolutionsComponent, {
                remove: { imports: [ExampleSolutionComponent, ProgrammingExerciseExampleSolutionRepoDownloadComponent] },
                add: { imports: [MockComponent(ExampleSolutionComponent), MockComponent(ProgrammingExerciseExampleSolutionRepoDownloadComponent)] },
            })
            .compileComponents();
        http = TestBed.inject(HttpTestingController);
        fixture = TestBed.createComponent(PracticeExamSolutionsComponent);
    });

    afterEach(() => http.verify());

    function loadExam(examId = 2) {
        fixture.detectChanges();
        return http.expectOne({ method: 'GET', url: `/api/exam/courses/1/exams/${examId}/solutions` });
    }

    it('opens only the selected variant and clears it when switching exams', async () => {
        loadExam().flush(groups);
        const loader = TestbedHarnessEnvironment.loader(fixture);
        const essay = await loader.getHarness(AccordionHarness.with({ title: 'Essay' }));
        const programming = await loader.getHarness(AccordionHarness.with({ title: 'Programming' }));
        const solution = By.directive(ExampleSolutionComponent);
        const download = By.directive(ProgrammingExerciseExampleSolutionRepoDownloadComponent);
        expect(fixture.debugElement.query(solution)).toBeNull();
        expect(fixture.debugElement.query(download)).toBeNull();

        await essay.expand();
        expect(fixture.debugElement.query(solution).componentInstance.exerciseId()).toBe(4);
        await programming.expand();
        expect(fixture.debugElement.query(solution)).toBeNull();
        expect(fixture.debugElement.query(download).componentInstance.exerciseId()).toBe(6);
        expect(fixture.debugElement.query(download).componentInstance.forStaff()).toBe(true);
        await essay.expand();
        expect(fixture.debugElement.query(download)).toBeNull();
        expect(fixture.debugElement.query(solution)).not.toBeNull();

        params.next(convertToParamMap({ courseId: '1', examId: '7' }));
        loadExam(7).flush([]);
        await fixture.whenStable();
        expect(fixture.debugElement.query(solution)).toBeNull();
        expect(await loader.getAllHarnesses(AccordionHarness)).toHaveLength(0);
        expect(fixture.debugElement.query(By.css('[jhiTranslate="artemisApp.examManagement.noExampleSolutions"]'))).not.toBeNull();
    });

    it('shows an error when the practice exam solutions are no longer published', async () => {
        loadExam().flush(null, { status: 403, statusText: 'Forbidden' });
        await fixture.whenStable();
        expect(fixture.debugElement.query(By.css('[role="alert"]'))).not.toBeNull();
    });

    it('does not request the index without a tutor role in the course', () => {
        isAtLeastTutorInCourseWithId.mockReturnValue(false);
        fixture.detectChanges();
        expect(isAtLeastTutorInCourseWithId).toHaveBeenCalledWith(1);
        http.expectNone('/api/exam/courses/1/exams/2/solutions');
    });
});
