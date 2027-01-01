import { AccordionHarness } from '@angular/aria/accordion/testing';
import { TestbedHarnessEnvironment } from '@angular/cdk/testing/testbed';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { By } from '@angular/platform-browser';
import { ActivatedRoute, convertToParamMap } from '@angular/router';
import { TranslateService } from '@ngx-translate/core';
import { AccountService } from 'app/core/auth/account.service';
import { ExamManagementService } from 'app/exam/manage/services/exam-management.service';
import { QuizExamSummaryComponent } from 'app/exam/overview/summary/exercises/quiz-exam-summary/quiz-exam-summary.component';
import { ExampleSolutionComponent } from 'app/exercise/example-solution/example-solution.component';
import { ExerciseType } from 'app/exercise/shared/entities/exercise/exercise.model';
import { ProgrammingExerciseExampleSolutionRepoDownloadComponent } from 'app/programming/shared/actions/example-solution-repo-download/programming-exercise-example-solution-repo-download.component';
import { MultipleChoiceQuestion } from 'app/quiz/shared/entities/multiple-choice-question.model';
import { MockComponent } from 'ng-mocks';
import { BehaviorSubject, of } from 'rxjs';
import { MockTranslateService } from 'test/helpers/mocks/service/mock-translate.service';
import { beforeEach, describe, expect, it, vi } from 'vitest';
import { TestExamSolutionsComponent } from './test-exam-solutions.component';

describe('TestExamSolutionsComponent', () => {
    let fixture: ComponentFixture<TestExamSolutionsComponent>;
    let routeParams: BehaviorSubject<ReturnType<typeof convertToParamMap>>;
    const groups = [
        {
            id: 3,
            title: 'Practice exercises',
            exercises: [
                { id: 4, title: 'Essay', type: ExerciseType.TEXT },
                { id: 5, title: 'Quiz', type: ExerciseType.QUIZ },
                { id: 6, title: 'Programming', type: ExerciseType.PROGRAMMING },
            ],
        },
    ];
    const getTestExamSolutionGroups = vi.fn();
    const getTestExamQuizSolutions = vi.fn();
    const isAtLeastTutorInCourseWithId = vi.fn();

    beforeEach(async () => {
        routeParams = new BehaviorSubject(convertToParamMap({ courseId: '1', examId: '2' }));
        getTestExamSolutionGroups.mockReset().mockReturnValue(of(groups));
        getTestExamQuizSolutions.mockReset().mockReturnValue(of([new MultipleChoiceQuestion()]));
        isAtLeastTutorInCourseWithId.mockReset().mockReturnValue(true);
        const solutionViews = [ExampleSolutionComponent, QuizExamSummaryComponent, ProgrammingExerciseExampleSolutionRepoDownloadComponent];

        await TestBed.configureTestingModule({
            providers: [
                { provide: ActivatedRoute, useValue: { paramMap: routeParams, snapshot: { paramMap: routeParams.value } } },
                { provide: TranslateService, useClass: MockTranslateService },
                { provide: ExamManagementService, useValue: { getTestExamSolutionGroups, getTestExamQuizSolutions } },
                { provide: AccountService, useValue: { isAtLeastTutorInCourseWithId } },
            ],
        })
            .overrideComponent(TestExamSolutionsComponent, {
                remove: { imports: solutionViews },
                add: {
                    imports: [
                        MockComponent(ExampleSolutionComponent),
                        MockComponent(QuizExamSummaryComponent),
                        MockComponent(ProgrammingExerciseExampleSolutionRepoDownloadComponent),
                    ],
                },
            })
            .compileComponents();
        fixture = TestBed.createComponent(TestExamSolutionsComponent);
        fixture.detectChanges();
        await fixture.whenStable();
    });

    function solution(title: string) {
        return TestbedHarnessEnvironment.loader(fixture).getHarness(AccordionHarness.with({ title }));
    }

    it('opens the appropriate solution view on demand and clears the selection when it closes', async () => {
        expect(getTestExamSolutionGroups).toHaveBeenCalledExactlyOnceWith(1, 2);
        expect(getTestExamQuizSolutions).not.toHaveBeenCalled();

        await (await solution('Essay')).expand();
        expect(fixture.debugElement.query(By.css('jhi-example-solution'))).not.toBeNull();
        expect(getTestExamQuizSolutions).not.toHaveBeenCalled();

        await (await solution('Essay')).collapse();
        expect(fixture.debugElement.query(By.css('jhi-example-solution'))).toBeNull();

        const quiz = await solution('Quiz');
        await quiz.expand();
        expect(getTestExamQuizSolutions).toHaveBeenCalledExactlyOnceWith(1, 2, 5);
        expect(fixture.debugElement.query(By.css('jhi-quiz-exam-summary'))).not.toBeNull();

        await (await solution('Programming')).expand();
        expect(await quiz.isExpanded()).toBe(false);
        expect(fixture.debugElement.query(By.css('jhi-quiz-exam-summary'))).toBeNull();
        expect(fixture.debugElement.query(By.css('jhi-programming-exercise-example-solution-repo-download'))).not.toBeNull();
    });

    it('keeps the newly opened variant selected when switching in either direction within a group', async () => {
        const essay = await solution('Essay');
        const programming = await solution('Programming');

        await programming.expand();
        await essay.expand();
        expect(await essay.isExpanded()).toBe(true);
        expect(await programming.isExpanded()).toBe(false);
        expect(fixture.debugElement.query(By.css('jhi-example-solution'))).not.toBeNull();

        await programming.expand();
        expect(await essay.isExpanded()).toBe(false);
        expect(await programming.isExpanded()).toBe(true);
    });

    it('loads the new exam’s groups and clears the previous solution when navigation reuses the page', async () => {
        await (await solution('Essay')).expand();
        expect(fixture.debugElement.query(By.css('jhi-example-solution'))).not.toBeNull();

        getTestExamSolutionGroups.mockReturnValue(of([]));
        routeParams.next(convertToParamMap({ courseId: '1', examId: '7' }));
        fixture.detectChanges();
        await fixture.whenStable();

        expect(getTestExamSolutionGroups).toHaveBeenLastCalledWith(1, 7);
        expect(fixture.debugElement.query(By.css('jhi-example-solution'))).toBeNull();
        expect(await TestbedHarnessEnvironment.loader(fixture).getAllHarnesses(AccordionHarness)).toHaveLength(0);
    });

    it('does not request solution groups for a course where the user is not a tutor', async () => {
        getTestExamSolutionGroups.mockClear();
        fixture.destroy();
        isAtLeastTutorInCourseWithId.mockReturnValue(false);
        fixture = TestBed.createComponent(TestExamSolutionsComponent);
        fixture.detectChanges();
        await fixture.whenStable();

        expect(isAtLeastTutorInCourseWithId).toHaveBeenCalledWith(1);
        expect(getTestExamSolutionGroups).not.toHaveBeenCalled();
        expect(getTestExamQuizSolutions).not.toHaveBeenCalled();
    });
});
