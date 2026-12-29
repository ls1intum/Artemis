import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { LocalStorageService } from 'app/foundation/service/local-storage.service';
import { SessionStorageService } from 'app/foundation/service/session-storage.service';
import { WebsocketService } from 'app/foundation/service/websocket.service';
import { MockTranslateService } from 'test/helpers/mocks/service/mock-translate.service';
import { QuizExerciseService } from 'app/quiz/manage/service/quiz-exercise.service';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { ActivatedRoute } from '@angular/router';
import { TranslateService } from '@ngx-translate/core';
import { Course } from 'app/course/shared/entities/course.model';
import { QuizQuestionStatisticResponse } from 'app/quiz/manage/statistics/quiz-statistics-response.model';
import { provideHttpClient } from '@angular/common/http';
import { of } from 'rxjs';
import { DragAndDropQuestion } from 'app/quiz/shared/entities/drag-and-drop-question.model';
import { AccountService } from 'app/core/auth/account.service';
import { MockAccountService } from 'test/helpers/mocks/service/mock-account.service';
import { DragAndDropQuestionStatisticComponent } from 'app/quiz/manage/statistics/drag-and-drop-question-statistic/drag-and-drop-question-statistic.component';
import { DropLocation } from 'app/quiz/shared/entities/drop-location.model';
import { DragAndDropQuestionStatistic } from 'app/quiz/shared/entities/drag-and-drop-question-statistic.model';
import { DropLocationCounter } from 'app/quiz/shared/entities/drop-location-counter.model';
import { DragItem } from 'app/quiz/shared/entities/drag-item.model';
import { cloneWith } from 'app/foundation/util/deep-clone.util';
import { MockProvider } from 'ng-mocks';
import { ChangeDetectorRef } from '@angular/core';
import { provideHttpClientTesting } from '@angular/common/http/testing';
import { MockWebsocketService } from 'test/helpers/mocks/service/mock-websocket.service';

const route = { params: of({ courseId: 2, exerciseId: 42, questionId: 1 }) };
const dropLocation1 = { id: 1, posX: 5, invalid: false, tempID: 1 } as DropLocation;
const dropLocation2 = { id: 2, posX: 0, invalid: false, tempID: 2 } as DropLocation;
const dropLocationCounter1 = { dropLocationId: 1, ratedCounter: 0, unRatedCounter: 0 } as DropLocationCounter;
const dropLocationCounter2 = { dropLocationId: 2, ratedCounter: 0, unRatedCounter: 0 } as DropLocationCounter;
const questionStatistic = { dropLocationCounters: [dropLocationCounter1, dropLocationCounter2] } as DragAndDropQuestionStatistic;
const question = { id: 1, dropLocations: [dropLocation1, dropLocation2] } as DragAndDropQuestion;
const course = { id: 2 } as Course;
let quizExercise = { id: 42, quizStarted: true, course, quizQuestion: question, quizQuestionStatistic: questionStatistic } as QuizQuestionStatisticResponse;

describe('QuizExercise Drag And Drop Question Statistic Component', () => {
    let comp: DragAndDropQuestionStatisticComponent;
    let fixture: ComponentFixture<DragAndDropQuestionStatisticComponent>;
    let quizService: QuizExerciseService;
    let accountService: MockAccountService;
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
                provideHttpClient(),
                provideHttpClientTesting(),
            ],
        })
            .overrideTemplate(DragAndDropQuestionStatisticComponent, '')
            .compileComponents();

        fixture = TestBed.createComponent(DragAndDropQuestionStatisticComponent);
        comp = fixture.componentInstance;
        quizService = TestBed.inject(QuizExerciseService);
        accountService = TestBed.inject(AccountService) as unknown as MockAccountService;
        quizServiceFindSpy = vi.spyOn(quizService, 'findQuestionStatistic').mockReturnValue(of(quizExercise));
    });

    afterEach(() => {
        quizExercise = { id: 42, quizStarted: true, course, quizQuestion: question, quizQuestionStatistic: questionStatistic } as QuizQuestionStatisticResponse;
    });

    describe('onInit', () => {
        it('should call functions on Init', () => {
            accountService.isAtLeastTutor.set(true);
            const loadQuizSpy = vi.spyOn(comp, 'loadQuiz');
            comp.websocketChannelForData = '';

            comp.ngOnInit();

            expect(quizServiceFindSpy).toHaveBeenCalledWith(42, 1);
            expect(loadQuizSpy).toHaveBeenCalledWith(quizExercise, false);
            expect(comp.websocketChannelForData).toBe('/topic/statistic/42');
        });

        it('should not load Quiz if not authorised', () => {
            accountService.isAtLeastTutor.set(false);
            const loadQuizSpy = vi.spyOn(comp, 'loadQuiz');

            comp.ngOnInit();

            expect(quizServiceFindSpy).not.toHaveBeenCalled();
            expect(loadQuizSpy).not.toHaveBeenCalled();
        });
    });

    describe('loadLayout', () => {
        it('should order the rows by position and name the correct drag item', () => {
            const client = { id: 1, text: 'Client' } as DragItem;
            comp.question = {
                id: 1,
                dropLocations: [
                    { id: 1, posX: 50, invalid: false },
                    { id: 2, posX: 10, invalid: false },
                    { id: 3, posX: 90, invalid: true },
                ],
                dragItems: [client],
                correctMappings: [{ dragItem: client, dropLocation: { id: 2 } }],
            } as DragAndDropQuestion;

            comp.loadLayout();

            // drop locations without a correct drag item have no solution to show
            expect(comp.rows()).toEqual([
                { letter: 'A', solution: 'Client', invalid: false },
                { letter: 'B', solution: undefined, invalid: false },
                { letter: 'C', solution: undefined, invalid: true },
            ]);
        });

        it('should keep the rows in line with the data after a live update', () => {
            accountService.isAtLeastTutor.set(true);
            comp.ngOnInit();
            const refreshedQuestion = { id: 1, dropLocations: [dropLocation1, dropLocation2] } as DragAndDropQuestion;
            const counters = [cloneWith(dropLocationCounter1, { ratedCounter: 7 }), cloneWith(dropLocationCounter2, { ratedCounter: 3 })];

            comp.loadQuiz(
                cloneWith(quizExercise, { quizQuestion: refreshedQuestion, quizQuestionStatistic: { dropLocationCounters: counters } as DragAndDropQuestionStatistic }),
                true,
            );

            // the second drop location is further left, so it comes first
            expect(comp.data).toEqual([3, 7]);
        });
    });

    describe('loadData', () => {
        it('should call functions from loadData', () => {
            accountService.isAtLeastTutor.set(true);
            const resetDataSpy = vi.spyOn(comp, 'resetData');
            const loadDataInDiagramSpy = vi.spyOn(comp, 'loadDataInDiagram');

            comp.ngOnInit();
            comp.loadData();

            expect(resetDataSpy).toHaveBeenCalledTimes(2);
            expect(loadDataInDiagramSpy).toHaveBeenCalledTimes(2);
        });
    });
});
