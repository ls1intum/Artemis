import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { LocalStorageService } from 'app/foundation/service/local-storage.service';
import { WebsocketService } from 'app/foundation/service/websocket.service';
import { MockTranslateService } from 'test/helpers/mocks/service/mock-translate.service';
import { QuizExerciseService } from 'app/quiz/manage/service/quiz-exercise.service';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { ActivatedRoute, Router } from '@angular/router';
import { TranslateService } from '@ngx-translate/core';
import { Course } from 'app/course/shared/entities/course.model';
import { QuizPointStatisticsResponse } from 'app/quiz/manage/statistics/quiz-statistics-response.model';
import { provideHttpClient } from '@angular/common/http';
import { Observable, Subject, of } from 'rxjs';
import { MockRouter } from 'test/helpers/mocks/mock-router';
import { QuizQuestion } from 'app/quiz/shared/entities/quiz-question.model';
import { AccountService } from 'app/core/auth/account.service';
import { MockAccountService } from 'test/helpers/mocks/service/mock-account.service';
import { QuizPointStatisticComponent } from 'app/quiz/manage/statistics/quiz-point-statistic/quiz-point-statistic.component';
import { QuizPointStatistic } from 'app/quiz/shared/entities/quiz-point-statistic.model';
import { MockProvider } from 'ng-mocks';
import { ChangeDetectorRef } from '@angular/core';
import { provideHttpClientTesting } from '@angular/common/http/testing';
import { SessionStorageService } from 'app/foundation/service/session-storage.service';
import { MockWebsocketService } from 'test/helpers/mocks/service/mock-websocket.service';
import { TumAetUiChartTooltipConfig } from '@tumaet/ui-angular/chart';
import { QuizExercise } from 'app/quiz/shared/entities/quiz-exercise.model';
import { cloneWith } from 'app/foundation/util/deep-clone.util';

const route = { params: of({ courseId: '2', exerciseId: '42' }) };
const question = { id: 1 } as QuizQuestion;
const course = { id: 2 } as Course;
const pointCounters = [
    { points: 1, ratedCounter: 2, unRatedCounter: 3 },
    { points: 4, ratedCounter: 5, unRatedCounter: 6 },
];
let quizExercise = {
    id: 42,
    quizStarted: true,
    course,
    quizQuestions: [question],
    quizPointStatistic: { pointCounters } as QuizPointStatistic,
} as QuizPointStatisticsResponse;

describe('QuizExercise Point Statistic Component', () => {
    let comp: QuizPointStatisticComponent;
    let fixture: ComponentFixture<QuizPointStatisticComponent>;
    let quizService: QuizExerciseService;
    let accountService: MockAccountService;
    let websocketService: MockWebsocketService;
    let router: Router;
    let quizServiceFindSpy: any;

    beforeEach(async () => {
        vi.spyOn(Date, 'now').mockReturnValue(new Date(Date.UTC(2017, 0, 1)).valueOf());
        await TestBed.configureTestingModule({
            providers: [
                { provide: ActivatedRoute, useValue: route },
                LocalStorageService,
                SessionStorageService,
                { provide: TranslateService, useClass: MockTranslateService },
                { provide: Router, useClass: MockRouter },
                { provide: AccountService, useClass: MockAccountService },
                { provide: WebsocketService, useClass: MockWebsocketService },
                provideHttpClient(),
                provideHttpClientTesting(),
                MockProvider(ChangeDetectorRef),
            ],
        })
            .overrideTemplate(QuizPointStatisticComponent, '')
            .compileComponents();

        fixture = TestBed.createComponent(QuizPointStatisticComponent);
        comp = fixture.componentInstance;
        quizService = TestBed.inject(QuizExerciseService);
        websocketService = TestBed.inject(WebsocketService) as unknown as MockWebsocketService;
        accountService = TestBed.inject(AccountService) as unknown as MockAccountService;
        router = TestBed.inject(Router);
        quizServiceFindSpy = vi.spyOn(quizService, 'findPointStatistic').mockReturnValue(of(quizExercise));
    });

    afterEach(() => {
        vi.restoreAllMocks();
        quizExercise = { id: 42, quizStarted: true, course, quizQuestions: [question], quizPointStatistic: { pointCounters } } as QuizPointStatisticsResponse;
    });

    describe('onInit', () => {
        it('should load the point statistic and configure websocket channels on Init', () => {
            // setup
            accountService.isAtLeastTutor.set(true);
            const loadQuizSuccessSpy = vi.spyOn(comp, 'loadQuizSuccess');
            comp.quizExerciseChannel = '';
            comp.waitingForQuizStart = true;
            comp.quizExercise.set(quizExercise);
            const quizPointStatistic = new QuizPointStatistic();
            quizPointStatistic.pointCounters = pointCounters;
            comp.quizExercise()!.quizPointStatistic = quizPointStatistic;

            // call
            comp.ngOnInit();

            // check
            expect(quizServiceFindSpy).toHaveBeenCalledWith(42);
            expect(loadQuizSuccessSpy).toHaveBeenCalledWith(quizExercise);
            expect(comp.quizExerciseChannel).toBe('/topic/courses/2/quizExercises');
        });

        it('should refresh when a waiting quiz starts', () => {
            accountService.isAtLeastTutor.set(true);
            const waitingQuizExercise = cloneWith(quizExercise, { quizStarted: false });
            quizServiceFindSpy.mockReturnValueOnce(of(waitingQuizExercise)).mockReturnValueOnce(of(quizExercise));

            comp.ngOnInit();
            expect(comp.waitingForQuizStart).toBe(true);
            websocketService.emit('/topic/courses/2/quizExercises', { id: 42 } as QuizExercise);

            expect(quizServiceFindSpy).toHaveBeenCalledTimes(2);
            expect(quizServiceFindSpy).toHaveBeenLastCalledWith(42);
            expect(comp.waitingForQuizStart).toBe(false);
        });

        it('should ignore a superseded initial point-statistics response', () => {
            accountService.isAtLeastTutor.set(true);
            const initialRequest = new Subject<QuizPointStatisticsResponse>();
            const refreshRequest = new Subject<QuizPointStatisticsResponse>();
            quizServiceFindSpy.mockReturnValueOnce(initialRequest.asObservable()).mockReturnValueOnce(refreshRequest.asObservable());
            const initialStatistic = cloneWith(quizExercise, { maxPoints: 1 });
            const refreshedStatistic = cloneWith(quizExercise, { maxPoints: 2 });

            comp.ngOnInit();
            websocketService.emit('/topic/statistic/42', 42);
            refreshRequest.next(refreshedStatistic);
            expect(comp.quizExercise()).toBe(refreshedStatistic);

            initialRequest.next(initialStatistic);
            expect(comp.quizExercise()).toBe(refreshedStatistic);
        });

        it('should cancel superseded refresh requests and the active request on destroy', () => {
            accountService.isAtLeastTutor.set(true);
            let nextRequestId = 0;
            const cancelledRequestIds: number[] = [];
            quizServiceFindSpy.mockImplementation(
                () =>
                    new Observable(() => {
                        const requestId = nextRequestId++;
                        return () => cancelledRequestIds.push(requestId);
                    }),
            );
            comp.waitingForQuizStart = true;
            comp.ngOnInit();

            websocketService.emit('/topic/courses/2/quizExercises', { id: 42 } as QuizExercise);
            websocketService.emit('/topic/statistic/42', 42);

            expect(cancelledRequestIds).toEqual([0, 1]);

            fixture.destroy();
            expect(cancelledRequestIds).toEqual([0, 1, 2]);
        });

        it('should not load QuizSuccess if not authorised', async () => {
            accountService.isAtLeastTutor.set(false);
            const loadQuizSuccessSpy = vi.spyOn(comp, 'loadQuizSuccess');

            comp.ngOnInit();

            expect(quizServiceFindSpy).not.toHaveBeenCalled();
            expect(loadQuizSuccessSpy).not.toHaveBeenCalled();
        });
    });

    describe('loadQuizSuccess', () => {
        let loadDataSpy: any;
        let routerSpy: any;

        beforeEach(() => {
            loadDataSpy = vi.spyOn(comp, 'loadData');
            routerSpy = vi.spyOn(router, 'navigate');
        });

        afterEach(() => {
            loadDataSpy.mockClear();
            routerSpy.mockClear();
        });

        it('should call router if called by student', () => {
            // setup
            accountService.isAtLeastTutor.set(false);
            quizExercise.quizPointStatistic = new QuizPointStatistic();
            quizExercise.quizPointStatistic.pointCounters = pointCounters;

            // call
            comp.loadQuizSuccess(quizExercise);

            // check
            expect(routerSpy).toHaveBeenCalledWith(['courses']);
        });

        it('should load the quiz', () => {
            // setup
            accountService.isAtLeastTutor.set(true);
            quizExercise.quizPointStatistic = new QuizPointStatistic();
            quizExercise.quizPointStatistic.pointCounters = pointCounters;

            // call
            comp.loadQuizSuccess(quizExercise);

            // check
            expect(routerSpy).not.toHaveBeenCalled();
            expect(comp.quizExercise()).toEqual(quizExercise);
            expect(comp.waitingForQuizStart).toBe(false);
            expect(loadDataSpy).toHaveBeenCalledOnce();
        });
    });

    it('should calculate the MaxScore if no quiz questions are contained', () => {
        // setup
        quizExercise.quizQuestions = undefined;
        quizExercise.maxPoints = 42;
        comp.quizExercise.set(quizExercise);
        accountService.isAtLeastTutor.set(true);

        vi.spyOn(comp, 'loadData').mockImplementation(() => {});

        // call
        comp.loadQuizSuccess(quizExercise);

        // check
        expect(comp.maxScore()).toBe(42);
    });

    describe('loadData', () => {
        it('should set data', () => {
            // setup
            const loadDataInDiagramSpy = vi.spyOn(comp, 'loadDataInDiagram');
            comp.quizPointStatistic = new QuizPointStatistic();
            comp.quizPointStatistic.pointCounters = pointCounters;
            comp.maxScore.set(4);

            // call
            comp.loadData();

            // check
            expect(loadDataInDiagramSpy).toHaveBeenCalledOnce();
            expect(comp.label).toEqual(['1', '4']);
            expect(comp.ranges).toEqual(['[0.5 - 1.5)', '[3.5 - 4]']);
            expect(comp.ratedData).toEqual([2, 5]);
            expect(comp.unratedData).toEqual([3, 6]);
        });
    });

    describe('chart', () => {
        beforeEach(() => {
            comp.quizPointStatistic = new QuizPointStatistic();
            comp.quizPointStatistic.pointCounters = pointCounters;
            comp.quizPointStatistic.participantsRated = 20;
            comp.maxScore.set(4);
        });

        it('explains the range of scores behind a bar in the tooltip', () => {
            const instantSpy = vi.spyOn(TestBed.inject(TranslateService), 'instant');
            comp.loadData();
            const tooltip = comp.chartConfig().tooltip as TumAetUiChartTooltipConfig;

            tooltip.label!({ seriesIndex: 0, index: 1, label: '4', value: 5 });

            expect(instantSpy).toHaveBeenLastCalledWith('artemisApp.showStatistic.tooltip.pointRange', { count: 5, participants: 20, range: '[3.5 - 4]', percent: 25 });
        });

        it('shows no number above empty bars and leaves room above the highest bar', () => {
            comp.loadData();
            const { dataLabels, yAxis } = comp.chartConfig();
            const datum = { seriesIndex: 0, index: 0, label: '' };

            expect(dataLabels!.formatter(0, { ...datum, value: 0 })).toBe('');
            expect(dataLabels!.formatter(5, { ...datum, value: 5 })).toBe('5');
            expect(yAxis!.max).toBe(6);
        });
    });
});
