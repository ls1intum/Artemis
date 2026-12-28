import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { LocalStorageService } from 'app/foundation/service/local-storage.service';
import { SessionStorageService } from 'app/foundation/service/session-storage.service';
import { WebsocketService } from 'app/foundation/service/websocket.service';
import { MockTranslateService } from 'test/helpers/mocks/service/mock-translate.service';
import { QuizExerciseService } from 'app/quiz/manage/service/quiz-exercise.service';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { ActivatedRoute, Router } from '@angular/router';
import { TranslateService } from '@ngx-translate/core';
import { Course } from 'app/course/shared/entities/course.model';
import { QuizQuestionStatisticResponse } from 'app/quiz/manage/statistics/quiz-statistics-response.model';
import { provideHttpClient } from '@angular/common/http';
import { Subject, of } from 'rxjs';
import { AccountService } from 'app/core/auth/account.service';
import { MockAccountService } from 'test/helpers/mocks/service/mock-account.service';
import { MultipleChoiceQuestionStatisticComponent } from 'app/quiz/manage/statistics/multiple-choice-question-statistic/multiple-choice-question-statistic.component';
import { MultipleChoiceQuestion } from 'app/quiz/shared/entities/multiple-choice-question.model';
import { MultipleChoiceQuestionStatistic } from 'app/quiz/shared/entities/multiple-choice-question-statistic.model';
import { AnswerCounter } from 'app/quiz/shared/entities/answer-counter.model';
import { AnswerOption } from 'app/quiz/shared/entities/answer-option.model';
import { MockComponent, MockProvider } from 'ng-mocks';
import { ChangeDetectorRef } from '@angular/core';
import { QuizStatisticsFooterComponent } from 'app/quiz/manage/statistics/quiz-statistics-footer/quiz-statistics-footer.component';
import { provideHttpClientTesting } from '@angular/common/http/testing';
import { By } from '@angular/platform-browser';
import { QuizStatisticBarComponent } from 'app/quiz/manage/statistics/quiz-statistic-bar/quiz-statistic-bar.component';
import { MockWebsocketService } from 'test/helpers/mocks/service/mock-websocket.service';

const route = { params: of({ courseId: 3, exerciseId: 22, questionId: 1 }) };
const answerOption1 = { id: 5 } as AnswerOption;
const answerCounter = { answerId: answerOption1.id } as AnswerCounter;
const questionStatistic = { answerCounters: [answerCounter] } as MultipleChoiceQuestionStatistic;
const question = { id: 1, answerOptions: [answerOption1] } as MultipleChoiceQuestion;
const course = { id: 3 } as Course;
let quizExercise = { id: 22, quizStarted: true, course, quizQuestion: question, quizQuestionStatistic: questionStatistic } as QuizQuestionStatisticResponse;

describe('QuizExercise Multiple Choice Question Statistic Component', () => {
    let comp: MultipleChoiceQuestionStatisticComponent;
    let fixture: ComponentFixture<MultipleChoiceQuestionStatisticComponent>;
    let quizService: QuizExerciseService;
    let accountService: MockAccountService;
    let websocketService: MockWebsocketService;
    let router: Router;
    let quizServiceFindSpy: any;

    beforeEach(async () => {
        await TestBed.configureTestingModule({
            providers: [
                { provide: ActivatedRoute, useValue: route },
                LocalStorageService,
                SessionStorageService,
                { provide: TranslateService, useClass: MockTranslateService },
                { provide: AccountService, useClass: MockAccountService },
                { provide: WebsocketService, useClass: MockWebsocketService },
                MockProvider(ChangeDetectorRef),
                MockProvider(Router),
                provideHttpClient(),
                provideHttpClientTesting(),
            ],
        })
            .overrideTemplate(MultipleChoiceQuestionStatisticComponent, '')
            .compileComponents();

        fixture = TestBed.createComponent(MultipleChoiceQuestionStatisticComponent);
        comp = fixture.componentInstance;
        quizService = TestBed.inject(QuizExerciseService);
        accountService = TestBed.inject(AccountService) as unknown as MockAccountService;
        websocketService = TestBed.inject(WebsocketService) as unknown as MockWebsocketService;
        quizServiceFindSpy = vi.spyOn(quizService, 'findQuestionStatistic').mockReturnValue(of(quizExercise));
        router = TestBed.inject(Router);
    });

    afterEach(() => {
        quizExercise = { id: 22, quizStarted: true, course, quizQuestion: question, quizQuestionStatistic: questionStatistic } as QuizQuestionStatisticResponse;
    });

    describe('onInit', () => {
        it('should call functions on Init', () => {
            accountService.isAtLeastTutor.set(true);
            const loadQuizSpy = vi.spyOn(comp, 'loadQuiz');
            comp.websocketChannelForData = '';

            comp.ngOnInit();

            expect(quizServiceFindSpy).toHaveBeenCalledWith(22, 1);
            expect(loadQuizSpy).toHaveBeenCalledWith(quizExercise, false);
            expect(comp.websocketChannelForData).toBe('/topic/statistic/22');
        });

        it('should not load Quiz if not authorised', () => {
            accountService.isAtLeastTutor.set(false);
            const loadQuizSpy = vi.spyOn(comp, 'loadQuiz');

            comp.ngOnInit();

            expect(quizServiceFindSpy).not.toHaveBeenCalled();
            expect(loadQuizSpy).not.toHaveBeenCalled();
        });

        it('should ignore an older request after a websocket refresh completes', () => {
            accountService.isAtLeastTutor.set(true);
            const initialResponse = new Subject<QuizQuestionStatisticResponse>();
            const refreshedResponse = new Subject<QuizQuestionStatisticResponse>();
            const refreshedStatistic = { answerCounters: [answerCounter] } as MultipleChoiceQuestionStatistic;
            const refreshedQuiz = { ...quizExercise, quizQuestionStatistic: refreshedStatistic };
            quizServiceFindSpy.mockReset().mockReturnValueOnce(initialResponse).mockReturnValueOnce(refreshedResponse);
            const loadQuizSpy = vi.spyOn(comp, 'loadQuiz');

            comp.ngOnInit();
            websocketService.emit('/topic/statistic/22', 22);
            refreshedResponse.next(refreshedQuiz);
            initialResponse.next(quizExercise);

            expect(loadQuizSpy).toHaveBeenCalledOnce();
            expect(loadQuizSpy).toHaveBeenCalledWith(refreshedQuiz, true);
            expect(comp.questionStatistic).toBe(refreshedStatistic);
        });
    });

    it('should continue with two letters after 26 answers', () => {
        expect([0, 25, 26, 27, 51, 52].map((index) => comp.getLetter(index))).toEqual(['A', 'Z', 'AA', 'AB', 'AZ', 'BA']);
    });

    describe('loadData', () => {
        it('should call functions from loadData', () => {
            accountService.isAtLeastTutor.set(true);
            const resetDataSpy = vi.spyOn(comp, 'resetData');
            const addDataSpy = vi.spyOn(comp, 'addData');
            const loadDataInDiagramSpy = vi.spyOn(comp, 'loadDataInDiagram');

            comp.ngOnInit();
            comp.loadData();

            expect(resetDataSpy).toHaveBeenCalledTimes(2);
            expect(addDataSpy).toHaveBeenCalledTimes(2);
            expect(loadDataInDiagramSpy).toHaveBeenCalledTimes(2);
        });

        it('should navigate back if the response question does not match the requested question', () => {
            accountService.isAtLeastTutor.set(true);
            const navigateByUrlMock = vi.spyOn(router, 'navigateByUrl').mockResolvedValue(true);
            const mismatchedQuizExercise: QuizQuestionStatisticResponse = { ...quizExercise, quizQuestion: { ...question, id: 2 } };

            const result = comp.loadQuizCommon(mismatchedQuizExercise);

            expect(navigateByUrlMock).toHaveBeenCalledOnce();
            expect(navigateByUrlMock).toHaveBeenCalledWith('courses');
            expect(result).toBeUndefined();
        });
    });
});

describe('Multiple Choice Question Statistic view', () => {
    let fixture: ComponentFixture<MultipleChoiceQuestionStatisticComponent>;

    beforeEach(() => {
        const answerOptions = [
            { id: 1, text: 'right', isCorrect: true, invalid: false },
            { id: 2, text: 'wrong', isCorrect: false, invalid: false },
            { id: 3, text: 'removed', isCorrect: true, invalid: true },
        ] as AnswerOption[];
        const answerCounters = [
            { answerId: 1, ratedCounter: 3, unRatedCounter: 1 },
            { answerId: 2, ratedCounter: 1, unRatedCounter: 0 },
            { answerId: 3, ratedCounter: 2, unRatedCounter: 0 },
        ] as AnswerCounter[];
        const response = {
            id: 22,
            quizQuestion: { id: 1, text: 'Question', answerOptions } as MultipleChoiceQuestion,
            quizQuestionStatistic: {
                participantsRated: 4,
                participantsUnrated: 1,
                ratedCorrectCounter: 2,
                unRatedCorrectCounter: 1,
                answerCounters,
            } as MultipleChoiceQuestionStatistic,
        } as QuizQuestionStatisticResponse;
        TestBed.configureTestingModule({
            providers: [
                { provide: ActivatedRoute, useValue: route },
                { provide: TranslateService, useClass: MockTranslateService },
                { provide: AccountService, useClass: MockAccountService },
                { provide: WebsocketService, useClass: MockWebsocketService },
                MockProvider(Router),
                MockProvider(QuizExerciseService, { findQuestionStatistic: () => of(response) }),
            ],
        }).overrideComponent(MultipleChoiceQuestionStatisticComponent, {
            remove: { imports: [QuizStatisticsFooterComponent] },
            add: { imports: [MockComponent(QuizStatisticsFooterComponent)] },
        });
        (TestBed.inject(AccountService) as unknown as MockAccountService).isAtLeastTutor.set(true);
        fixture = TestBed.createComponent(MultipleChoiceQuestionStatisticComponent);
        fixture.detectChanges();
    });

    const rows = () => Array.from<HTMLElement>(fixture.nativeElement.querySelectorAll('li'));
    const states = () => fixture.debugElement.queryAll(By.directive(QuizStatisticBarComponent)).map((bar) => bar.componentInstance.state());

    it('should show each answer with its share and mark correct, wrong and invalid answers in the solution', () => {
        expect(rows().map((row) => row.textContent!.replace(/\s+/g, ' ').trim())).toEqual([
            expect.stringMatching(/^A ?right.*3 \(75%\)$/),
            expect.stringMatching(/^B ?wrong.*1 \(25%\)$/),
            expect.stringMatching(/^C ?removed.*2 \(50%\)$/),
        ]);
        expect(states()).toEqual(['neutral', 'neutral', 'invalid']);
        expect(fixture.nativeElement.querySelector('li fa-icon')).toBeNull();

        const [solutionButton] = fixture.nativeElement.querySelectorAll('button');
        solutionButton.click();
        fixture.detectChanges();

        expect(states()).toEqual(['correct', 'incorrect', 'invalid']);
        expect(rows().map((row) => row.querySelector('fa-icon')?.getAttribute('aria-label'))).toEqual([
            'artemisApp.showStatistic.questionStatistic.correct',
            'artemisApp.showStatistic.questionStatistic.incorrect',
            undefined,
        ]);
        expect(fixture.componentInstance.correctShare).toBe('2 (50%)');
    });

    it('should switch to the unrated results', () => {
        const [, ratedButton] = fixture.nativeElement.querySelectorAll('button');
        ratedButton.click();
        fixture.detectChanges();

        expect(rows()[0].textContent).toContain('1 (100%)');
        expect(fixture.componentInstance.correctShare).toBe('1 (100%)');
    });
});
