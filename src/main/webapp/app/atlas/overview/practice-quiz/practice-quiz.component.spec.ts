import { ComponentFixture, TestBed } from '@angular/core/testing';
import { BehaviorSubject, Subject, of, throwError } from 'rxjs';
import { ActivatedRoute, ParamMap, convertToParamMap } from '@angular/router';
import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { MockComponent, MockPipe, MockProvider } from 'ng-mocks';
import { ArtemisDatePipe } from 'app/foundation/pipes/artemis-date.pipe';
import { ArtemisTranslatePipe } from 'app/foundation/pipes/artemis-translate.pipe';
import { AlertService } from 'app/foundation/service/alert.service';
import { PracticeQuizComponent } from 'app/atlas/overview/practice-quiz/practice-quiz.component';
import { PracticeQuizApi } from 'app/openapi/api/practice-quiz-api';
import { ArtemisQuizService } from 'app/quiz/shared/service/quiz.service';
import { PracticeSession } from 'app/openapi/model/practice-session';
import { PracticeSessionReview } from 'app/openapi/model/practice-session-review';
import { PracticeSessionSummary } from 'app/openapi/model/practice-session-summary';
import { ScoringType } from 'app/quiz/shared/entities/quiz-question.model';
import { QuizSubmission } from 'app/quiz/shared/entities/quiz-submission.model';
import { MultipleChoiceQuestionComponent } from 'app/quiz/shared/questions/multiple-choice-question/multiple-choice-question.component';
import { AnswerOption } from 'app/quiz/shared/entities/answer-option.model';
import { TranslateService } from '@ngx-translate/core';
import { MockTranslateService } from 'test/helpers/mocks/service/mock-translate.service';

describe('PracticeQuizComponent', () => {
    let fixture: ComponentFixture<PracticeQuizComponent>;
    let component: PracticeQuizComponent;
    let practiceQuizApi: PracticeQuizApi;
    let paramMap: BehaviorSubject<ParamMap>;

    const sessionWithoutQuestions: PracticeSession = {
        id: 42,
        courseId: 1,
        startTime: '2026-11-17T12:00:00Z',
    };

    const mockSession: PracticeSession = {
        ...sessionWithoutQuestions,
        questions: [
            {
                id: 101,
                title: 'Question 1',
                text: 'Polymorphism',
                points: 2,
                type: 'multiple-choice',
                singleChoice: false,
                answerOptions: [
                    { id: 201, text: 'A' },
                    { id: 202, text: 'B' },
                ],
            },
        ],
    };

    const mockReview: PracticeSessionReview = {
        id: 42,
        courseId: 1,
        startTime: '2026-11-17T12:00:00Z',
        completedAt: '2026-11-17T12:05:00Z',
        score: 2,
        maxPoints: 2,
        questions: [
            {
                question: {
                    id: 101,
                    title: 'Question 1',
                    text: 'Polymorphism',
                    points: 2,
                    type: 'multiple-choice',
                    answerOptions: [
                        { id: 201, text: 'A', isCorrect: true, explanation: 'Correct' },
                        { id: 202, text: 'B', isCorrect: false },
                    ],
                },
                score: 2,
                submittedAnswer: '{"selectedOptions":[{"id":201}]}',
            },
        ],
    };

    const mockSummary: PracticeSessionSummary = {
        id: 42,
        courseId: 1,
        startTime: '2026-11-17T12:00:00Z',
        completedAt: '2026-11-17T12:05:00Z',
        score: 2,
        maxPoints: 2,
        completed: true,
    };

    beforeEach(async () => {
        paramMap = new BehaviorSubject(convertToParamMap({ courseId: '1' }));
        await TestBed.configureTestingModule({
            imports: [PracticeQuizComponent, MockPipe(ArtemisDatePipe), MockPipe(ArtemisTranslatePipe), MockComponent(MultipleChoiceQuestionComponent)],
            providers: [
                provideHttpClient(),
                provideHttpClientTesting(),
                MockProvider(AlertService),
                { provide: TranslateService, useClass: MockTranslateService },
                MockProvider(PracticeQuizApi),
                {
                    provide: ActivatedRoute,
                    useValue: {
                        parent: {
                            paramMap,
                        },
                    },
                },
            ],
        }).compileComponents();

        fixture = TestBed.createComponent(PracticeQuizComponent);
        component = fixture.componentInstance;
        practiceQuizApi = TestBed.inject(PracticeQuizApi);
        vi.spyOn(practiceQuizApi, 'isPracticeReady').mockReturnValue(of(true));
    });

    afterEach(() => {
        vi.restoreAllMocks();
    });

    it('should stay in OVERVIEW when no active session exists', () => {
        vi.spyOn(practiceQuizApi, 'getLatestUnfinishedSession').mockReturnValue(of(null));
        vi.spyOn(practiceQuizApi, 'getPracticeSessions').mockReturnValue(of([mockSummary]));

        component.ngOnInit();

        expect(component.state()).toBe('OVERVIEW');
        expect(component.pastSessions()).toEqual([mockSummary]);
        expect(component.currentSession()).toBeNull();
    });

    it('should resume into QUIZ state when an active session is returned', () => {
        vi.spyOn(practiceQuizApi, 'getLatestUnfinishedSession').mockReturnValue(of(mockSession));

        component.ngOnInit();

        expect(component.state()).toBe('QUIZ');
        expect(component.currentSession()).toEqual(mockSession);
        expect(component.activeQuestions()).toHaveLength(1);
        expect(component.activeQuestions()[0].id).toBe(101);
    });

    it('should start a new quiz session on startNewQuiz', () => {
        vi.spyOn(practiceQuizApi, 'getLatestUnfinishedSession').mockReturnValue(of(null));
        vi.spyOn(practiceQuizApi, 'getPracticeSessions').mockReturnValue(of([]));
        vi.spyOn(practiceQuizApi, 'startPracticeQuiz').mockReturnValue(of(mockSession));

        component.ngOnInit();
        component.startNewQuiz();

        expect(component.state()).toBe('QUIZ');
        expect(component.currentSession()).toEqual(mockSession);
        expect(component.activeQuestions()).toHaveLength(1);
        expect(component.activeQuestions()[0].id).toBe(101);
    });

    it('shows a waiting state and keeps history available when no questions are eligible', () => {
        vi.spyOn(practiceQuizApi, 'getLatestUnfinishedSession').mockReturnValue(of(null));
        vi.spyOn(practiceQuizApi, 'getPracticeSessions').mockReturnValue(of([mockSummary]));
        vi.mocked(practiceQuizApi.isPracticeReady).mockReturnValue(of(false));
        const start = vi.spyOn(practiceQuizApi, 'startPracticeQuiz');

        fixture.detectChanges();
        expect(fixture.nativeElement.querySelector('[data-testid="start-practice-quiz"]')).toBeNull();
        expect(component.practiceReady()).toBe(false);
        expect(fixture.nativeElement.querySelector('[data-testid="retry-practice-readiness"]')).toBeNull();
        expect(component.pastSessions()).toEqual([mockSummary]);
        component.startNewQuiz();
        expect(start).not.toHaveBeenCalled();
    });

    it('closes the practice view without requesting history or readiness when the current session is forbidden', () => {
        vi.spyOn(practiceQuizApi, 'getLatestUnfinishedSession').mockReturnValue(throwError(() => ({ status: 403 })));
        const history = vi.spyOn(practiceQuizApi, 'getPracticeSessions');

        fixture.detectChanges();

        expect(component.state()).toBe('UNAVAILABLE');
        expect(fixture.nativeElement.querySelector('[data-testid="practice-unavailable"]')).not.toBeNull();
        expect(history).not.toHaveBeenCalled();
        expect(practiceQuizApi.isPracticeReady).not.toHaveBeenCalled();
    });

    it('withdraws an open quiz when the course disables practice before submission', () => {
        vi.spyOn(practiceQuizApi, 'getLatestUnfinishedSession').mockReturnValue(of(mockSession));
        vi.spyOn(practiceQuizApi, 'submitPracticeQuiz').mockReturnValue(throwError(() => ({ status: 403 })));
        fixture.detectChanges();
        component.onSelectedAnswerOptionsChange(101, [{ id: 201 } as AnswerOption]);

        component.submitQuiz();

        expect(component.state()).toBe('UNAVAILABLE');
        expect(component.currentSession()).toBeNull();
        expect(component.activeQuestions()).toEqual([]);
        expect(component.selectedAnswerOptions()).toEqual({});
        expect(component.isSubmitting()).toBe(false);
    });

    it('keeps history and its review available if readiness fails, and prevents starting a quiz', () => {
        vi.spyOn(practiceQuizApi, 'getLatestUnfinishedSession').mockReturnValue(of(null));
        vi.spyOn(practiceQuizApi, 'getPracticeSessions').mockReturnValue(of([mockSummary]));
        vi.mocked(practiceQuizApi.isPracticeReady).mockReturnValue(throwError(() => ({ status: 503 })));
        vi.spyOn(practiceQuizApi, 'getPracticeSessionForReview').mockReturnValue(of(mockReview));
        const start = vi.spyOn(practiceQuizApi, 'startPracticeQuiz');

        fixture.detectChanges();
        expect(component.pastSessions()).toEqual([mockSummary]);
        expect(component.practiceReady()).toBeUndefined();
        expect(fixture.nativeElement.querySelector('[data-testid="start-practice-quiz"]')).toBeNull();

        component.openReview(mockSummary.id);
        expect(component.reviewSession()).toEqual(mockReview);
        component.startNewQuiz();
        expect(start).not.toHaveBeenCalled();
    });

    it('retries only readiness after a temporary failure and enables Generate when questions are ready', () => {
        const retryResult = new Subject<boolean>();
        vi.spyOn(practiceQuizApi, 'getLatestUnfinishedSession').mockReturnValue(of(null));
        const history = vi.spyOn(practiceQuizApi, 'getPracticeSessions').mockReturnValue(of([]));
        const readiness = vi
            .mocked(practiceQuizApi.isPracticeReady)
            .mockReturnValueOnce(throwError(() => ({ status: 503 })))
            .mockReturnValue(retryResult);
        fixture.detectChanges();

        const retry = fixture.nativeElement.querySelector('[data-testid="retry-practice-readiness"]') as HTMLButtonElement;
        retry.click();
        retry.click();
        fixture.detectChanges();
        expect(retry.disabled).toBe(true);
        expect(readiness).toHaveBeenCalledTimes(2);
        expect(history).toHaveBeenCalledExactlyOnceWith(1);

        retryResult.next(true);
        retryResult.complete();
        fixture.detectChanges();
        expect(fixture.nativeElement.querySelector('[data-testid="retry-practice-readiness"]')).toBeNull();
        expect(fixture.nativeElement.querySelector('[data-testid="start-practice-quiz"]')).not.toBeNull();
    });

    it('keeps fresh overview readiness when an earlier retry fails after resuming an empty attempt', () => {
        const retryResult = new Subject<boolean>();
        vi.spyOn(practiceQuizApi, 'getLatestUnfinishedSession').mockReturnValue(of(null));
        vi.spyOn(practiceQuizApi, 'getPracticeSessions').mockReturnValue(of([{ ...sessionWithoutQuestions, completed: false }]));
        vi.spyOn(practiceQuizApi, 'resumePracticeSession').mockReturnValue(of(sessionWithoutQuestions));
        vi.mocked(practiceQuizApi.isPracticeReady)
            .mockReturnValueOnce(throwError(() => ({ status: 503 })))
            .mockReturnValueOnce(retryResult)
            .mockReturnValue(of(true));
        fixture.detectChanges();

        fixture.nativeElement.querySelector('[data-testid="retry-practice-readiness"]').click();
        expect(retryResult.observed).toBe(true);
        fixture.nativeElement.querySelector('tbody button').click();
        expect(component.practiceReady()).toBe(true);
        retryResult.error({ status: 503 });
        fixture.detectChanges();

        expect(fixture.nativeElement.querySelector('[data-testid="start-practice-quiz"]')).not.toBeNull();
    });

    it('cancels a pending readiness retry when switching courses', () => {
        const retryResult = new Subject<boolean>();
        vi.spyOn(practiceQuizApi, 'getLatestUnfinishedSession').mockReturnValue(of(null));
        vi.spyOn(practiceQuizApi, 'getPracticeSessions').mockReturnValue(of([]));
        vi.mocked(practiceQuizApi.isPracticeReady)
            .mockReturnValueOnce(throwError(() => ({ status: 503 })))
            .mockReturnValueOnce(retryResult)
            .mockReturnValue(of(false));
        fixture.detectChanges();
        fixture.nativeElement.querySelector('[data-testid="retry-practice-readiness"]').click();

        paramMap.next(convertToParamMap({ courseId: '2' }));
        expect(retryResult.observed).toBe(false);
        retryResult.error({ status: 403 });
        expect(component.checkingReadiness()).toBe(false);
        expect(component.state()).toBe('OVERVIEW');
        expect(component.practiceReady()).toBe(false);
    });

    it('allows starting a ready quiz when history fails to load', () => {
        vi.spyOn(practiceQuizApi, 'getLatestUnfinishedSession').mockReturnValue(of(null));
        vi.spyOn(practiceQuizApi, 'getPracticeSessions').mockReturnValue(throwError(() => ({ status: 503 })));
        const start = vi.spyOn(practiceQuizApi, 'startPracticeQuiz').mockReturnValue(of(mockSession));

        fixture.detectChanges();

        expect(fixture.nativeElement.querySelector('[data-testid="practice-history-unavailable"]')).not.toBeNull();
        fixture.nativeElement.querySelector('[data-testid="start-practice-quiz"]').click();
        expect(start).toHaveBeenCalledExactlyOnceWith(1);
        expect(component.state()).toBe('QUIZ');
    });

    it.each(['history', 'readiness'])('closes the overview when %s returns a 403', (denied) => {
        vi.spyOn(practiceQuizApi, 'getLatestUnfinishedSession').mockReturnValue(of(null));
        const forbidden = throwError(() => ({ status: 403 }));
        vi.spyOn(practiceQuizApi, 'getPracticeSessions').mockReturnValue(denied === 'history' ? forbidden : of([mockSummary]));
        vi.mocked(practiceQuizApi.isPracticeReady).mockReturnValue(denied === 'readiness' ? forbidden : of(true));

        fixture.detectChanges();

        expect(component.state()).toBe('UNAVAILABLE');
        expect(component.pastSessions()).toEqual([]);
        expect(fixture.nativeElement.querySelector('[data-testid="start-practice-quiz"]')).toBeNull();
    });

    it('cancels the review readiness check before loading fresh overview data', () => {
        const reviewReadiness = new Subject<boolean>();
        vi.spyOn(practiceQuizApi, 'getLatestUnfinishedSession').mockReturnValue(of(mockSession));
        vi.spyOn(practiceQuizApi, 'submitPracticeQuiz').mockReturnValue(of(mockReview));
        vi.spyOn(practiceQuizApi, 'getPracticeSessions').mockReturnValue(of([mockSummary]));
        vi.mocked(practiceQuizApi.isPracticeReady).mockReturnValueOnce(reviewReadiness).mockReturnValue(of(true));

        component.ngOnInit();
        component.submitQuiz();
        expect(component.state()).toBe('REVIEW');
        expect(reviewReadiness.observed).toBe(true);
        component.backToOverview();

        expect(reviewReadiness.observed).toBe(false);
        reviewReadiness.next(false);
        reviewReadiness.error({ status: 403 });
        expect(component.state()).toBe('OVERVIEW');
        expect(component.practiceReady()).toBe(true);
        expect(component.pastSessions()).toEqual([mockSummary]);
    });

    it('returns to the waiting state if the last question is withdrawn before starting', () => {
        vi.spyOn(practiceQuizApi, 'getLatestUnfinishedSession').mockReturnValue(of(null));
        vi.spyOn(practiceQuizApi, 'getPracticeSessions').mockReturnValue(of([mockSummary]));
        vi.mocked(practiceQuizApi.isPracticeReady).mockReturnValueOnce(of(true)).mockReturnValue(of(false));
        vi.spyOn(practiceQuizApi, 'startPracticeQuiz').mockReturnValue(throwError(() => ({ error: { message: 'error.noQuestionsAvailable' } })));
        const alert = vi.spyOn(TestBed.inject(AlertService), 'error');

        component.ngOnInit();
        component.startNewQuiz();

        expect(component.practiceReady()).toBe(false);
        expect(component.pastSessions()).toEqual([mockSummary]);
        expect(component.errorMessage()).toBeNull();
        expect(alert).not.toHaveBeenCalled();
    });

    it('should update selected options on onSelectedAnswerOptionsChange and report isAnswered', () => {
        const optionA = { id: 201, text: 'Option A' } as AnswerOption;
        const optionB = { id: 202, text: 'Option B' } as AnswerOption;

        expect(component.isAnswered(101)).toBe(false);

        component.onSelectedAnswerOptionsChange(101, [optionA]);
        expect(component.selectedAnswerOptions()[101]).toEqual([optionA]);
        expect(component.isAnswered(101)).toBe(true);

        component.onSelectedAnswerOptionsChange(101, [optionA, optionB]);
        expect(component.selectedAnswerOptions()[101]).toEqual([optionA, optionB]);

        // Zero-based option IDs across multiple questions
        const optionZero = { id: 0, text: 'Option 0' } as AnswerOption;
        component.onSelectedAnswerOptionsChange(101, [optionZero]);
        expect(component.isAnswered(101)).toBe(true);
        expect(component.selectedAnswerOptions()[101]).toEqual([optionZero]);

        const optionQ2 = { id: 0, text: 'Q2 Option 0' } as AnswerOption;
        component.onSelectedAnswerOptionsChange(102, [optionQ2]);
        expect(component.selectedAnswerOptions()[101]).toEqual([optionZero]);
        expect(component.selectedAnswerOptions()[102]).toEqual([optionQ2]);
    });

    it('should generate question tooltip in review mode and support navigateToQuestion', () => {
        component.setupReview(mockReview);

        expect(component.questionTooltip(101, 2)).toBe('2/2 P');
        expect(component.reviewQuestions()[0].scoringType).toBe(ScoringType.ALL_OR_NOTHING);
        expect(component.reviewSubmittedResult()).toBeDefined();
        const submission = component.reviewSubmittedResult()?.submission;
        expect(submission).toBeInstanceOf(QuizSubmission);
        expect(submission instanceof QuizSubmission ? submission.submittedAnswers : undefined).toHaveLength(1);

        const scrollSpy = vi.fn();
        const mockEl = { scrollIntoView: scrollSpy } as unknown as HTMLElement;
        vi.spyOn(document, 'getElementById').mockReturnValue(mockEl);

        component.navigateToQuestion(0);
        expect(scrollSpy).toHaveBeenCalledWith({ behavior: 'smooth', block: 'center' });
    });

    it('should submit answers and transition to REVIEW state', () => {
        vi.spyOn(practiceQuizApi, 'getLatestUnfinishedSession').mockReturnValue(of(null));
        vi.spyOn(practiceQuizApi, 'getPracticeSessions').mockReturnValue(of([]));
        component.ngOnInit();

        component.setupQuizSession(mockSession);
        const optionA = { id: 201, text: 'Option A' } as AnswerOption;
        component.onSelectedAnswerOptionsChange(101, [optionA]);

        const submitSpy = vi.spyOn(practiceQuizApi, 'submitPracticeQuiz').mockReturnValue(of(mockReview));

        component.submitQuiz();

        expect(submitSpy).toHaveBeenCalledWith(1, 42, {
            answers: [
                {
                    type: 'multiple-choice',
                    quizQuestion: { id: 101 },
                    selectedOptions: [{ id: 201 }],
                },
            ],
        });
        expect(component.state()).toBe('REVIEW');
        expect(component.reviewSession()).toEqual(mockReview);
        expect(component.reviewQuestions()).toHaveLength(1);
        expect(component.reviewSelectedAnswerOptions()[101]).toHaveLength(1);
        expect(component.reviewSelectedAnswerOptions()[101][0].id).toBe(201);
        expect(component.questionScores()[101]).toBe(2);
        expect(component.currentSession()).toBeNull();
    });

    it('opens only one review while the selected review is loading', () => {
        const pendingReview = new Subject<PracticeSessionReview>();
        vi.spyOn(practiceQuizApi, 'getLatestUnfinishedSession').mockReturnValue(of(null));
        vi.spyOn(practiceQuizApi, 'getPracticeSessions').mockReturnValue(of([mockSummary, { ...mockSummary, id: 43 }]));
        const getReview = vi.spyOn(practiceQuizApi, 'getPracticeSessionForReview').mockReturnValue(pendingReview);
        fixture.detectChanges();

        const reviewButtons = Array.from<HTMLButtonElement>(fixture.nativeElement.querySelectorAll('tbody button'));
        reviewButtons[0].click();
        reviewButtons[1].click();
        expect(getReview).toHaveBeenCalledExactlyOnceWith(1, 42);
        expect(component.isLoading()).toBe(true);
        pendingReview.next(mockReview);
        expect(component.reviewSession()?.id).toBe(42);
        expect(component.isLoading()).toBe(false);
    });

    it('should open review of past session and return back to overview', () => {
        vi.spyOn(practiceQuizApi, 'getLatestUnfinishedSession').mockReturnValue(of(null));
        vi.spyOn(practiceQuizApi, 'getPracticeSessions').mockReturnValue(of([mockSummary]));
        vi.spyOn(practiceQuizApi, 'getPracticeSessionForReview').mockReturnValue(of(mockReview));

        component.ngOnInit();
        component.openReview(42);

        expect(component.state()).toBe('REVIEW');
        expect(component.reviewSession()).toEqual(mockReview);
        expect(component.reviewQuestions()).toHaveLength(1);
        expect(component.questionScores()[101]).toBe(2);

        component.backToOverview();
        expect(component.state()).toBe('OVERVIEW');
        expect(component.reviewSession()).toBeNull();
        expect(component.reviewQuestions()).toEqual([]);
    });

    it('should reset the previous course quiz when the route switches to another course', () => {
        vi.spyOn(practiceQuizApi, 'getLatestUnfinishedSession').mockImplementation((courseId: number) => of(courseId === 1 ? mockSession : null));
        const pastSpy = vi.spyOn(practiceQuizApi, 'getPracticeSessions').mockReturnValue(of([]));

        component.ngOnInit();
        component.onSelectedAnswerOptionsChange(101, [{ id: 201 } as AnswerOption]);
        expect(component.state()).toBe('QUIZ');

        paramMap.next(convertToParamMap({ courseId: '2' }));

        expect(component.activeCourseId()).toBe(2);
        expect(component.state()).toBe('OVERVIEW');
        expect(component.currentSession()).toBeNull();
        expect(component.activeQuestions()).toEqual([]);
        expect(component.selectedAnswerOptions()).toEqual({});
        expect(pastSpy).toHaveBeenCalledWith(2);
    });

    it('should resume the session of the selected row instead of the latest one', () => {
        vi.spyOn(practiceQuizApi, 'getLatestUnfinishedSession').mockReturnValue(of(null));
        vi.spyOn(practiceQuizApi, 'getPracticeSessions').mockReturnValue(of([mockSummary]));
        const resumeSpy = vi.spyOn(practiceQuizApi, 'resumePracticeSession').mockReturnValue(of(mockSession));

        component.ngOnInit();
        component.onSelectedAnswerOptionsChange(101, [{ id: 201 } as AnswerOption]);
        component.resumeSession(42);

        expect(resumeSpy).toHaveBeenCalledWith(1, 42);
        expect(component.state()).toBe('QUIZ');
        expect(component.currentSession()).toEqual(mockSession);
        expect(component.selectedAnswerOptions()).toEqual({});
    });

    it.each([
        { session: sessionWithoutQuestions, courseReady: false },
        { session: { ...sessionWithoutQuestions, questions: [] }, courseReady: true },
    ])('refreshes the overview after an empty resume when course readiness is $courseReady', ({ session, courseReady }) => {
        const unfinished = { ...sessionWithoutQuestions, completed: false };
        const readiness = new Subject<boolean>();
        vi.spyOn(practiceQuizApi, 'getLatestUnfinishedSession').mockReturnValue(of(null));
        vi.spyOn(practiceQuizApi, 'getPracticeSessions').mockReturnValue(of([unfinished]));
        vi.mocked(practiceQuizApi.isPracticeReady).mockReturnValueOnce(of(!courseReady)).mockReturnValue(readiness);
        const resume = vi.spyOn(practiceQuizApi, 'resumePracticeSession').mockReturnValue(of(session));
        fixture.detectChanges();

        fixture.nativeElement.querySelector('tbody button').click();
        expect(resume).toHaveBeenCalledExactlyOnceWith(1, unfinished.id);
        expect(component.state()).toBe('OVERVIEW');
        expect(component.currentSession()).toBeNull();
        expect(component.isLoading()).toBe(true);

        readiness.next(courseReady);
        readiness.complete();
        fixture.detectChanges();
        expect(component.isLoading()).toBe(false);
        expect(component.pastSessions()).toEqual([unfinished]);
        expect(!!fixture.nativeElement.querySelector('[data-testid="start-practice-quiz"]')).toBe(courseReady);
        expect(component.practiceReady()).toBe(courseReady);
    });

    it('should label each question navigation button with its number and block cancelling while submitting', () => {
        vi.spyOn(practiceQuizApi, 'getLatestUnfinishedSession').mockReturnValue(of(mockSession));
        fixture.detectChanges();
        component.isSubmitting.set(true);
        fixture.detectChanges();

        const navButtons: HTMLButtonElement[] = Array.from(fixture.nativeElement.querySelectorAll('.quiz-nav-step'));
        expect(navButtons.map((button) => button.getAttribute('aria-label'))).toEqual(['Question 1']);
        const cancelButtons = Array.from<HTMLButtonElement>(fixture.nativeElement.querySelectorAll('button')).filter((button) => button.textContent?.trim() === 'Cancel');
        expect(cancelButtons).toHaveLength(2);
        expect(cancelButtons.every((button) => button.disabled)).toBe(true);

        // Even if leaving is triggered, a pending submission keeps the quiz on screen
        component.backToOverview();
        expect(component.state()).toBe('QUIZ');
    });

    it('should clear a failed submission error when returning to the overview', () => {
        vi.spyOn(practiceQuizApi, 'getLatestUnfinishedSession').mockReturnValue(of(mockSession));
        vi.spyOn(practiceQuizApi, 'getPracticeSessions').mockReturnValue(of([]));
        vi.spyOn(practiceQuizApi, 'submitPracticeQuiz').mockReturnValue(throwError(() => ({})));
        component.ngOnInit();
        component.submitQuiz();
        expect(component.errorMessage()).not.toBeNull();

        component.backToOverview();

        expect(component.state()).toBe('OVERVIEW');
        expect(component.errorMessage()).toBeNull();
    });

    it('should keep the review open while a new quiz from Practice Again is still loading', () => {
        const pendingStart = new Subject<PracticeSession>();
        vi.spyOn(practiceQuizApi, 'getLatestUnfinishedSession').mockReturnValue(of(null));
        vi.spyOn(practiceQuizApi, 'getPracticeSessions').mockReturnValue(of([mockSummary]));
        vi.spyOn(practiceQuizApi, 'getPracticeSessionForReview').mockReturnValue(of(mockReview));
        vi.spyOn(practiceQuizApi, 'startPracticeQuiz').mockReturnValue(pendingStart);
        fixture.detectChanges();
        component.openReview(42);
        component.startNewQuiz();
        fixture.detectChanges();

        const backButtons = Array.from<HTMLButtonElement>(fixture.nativeElement.querySelectorAll('button')).filter((button) => button.textContent?.trim() === 'Back to Overview');
        expect(backButtons).toHaveLength(2);
        expect(backButtons.every((button) => button.disabled)).toBe(true);

        // Leaving is ignored, so the delayed response cannot replace a quiz started later
        component.backToOverview();
        expect(component.state()).toBe('REVIEW');
        expect(component.isLoading()).toBe(true);

        pendingStart.next(mockSession);
        expect(component.state()).toBe('QUIZ');
        expect(component.currentSession()).toEqual(mockSession);
    });

    it('should cancel pending requests of the previous course when the route switches to another course', () => {
        const pendingStart = new Subject<PracticeSession>();
        vi.spyOn(practiceQuizApi, 'getLatestUnfinishedSession').mockReturnValue(of(null));
        vi.spyOn(practiceQuizApi, 'getPracticeSessions').mockReturnValue(of([]));
        vi.spyOn(practiceQuizApi, 'startPracticeQuiz').mockReturnValue(pendingStart);

        component.ngOnInit();
        component.startNewQuiz();
        expect(component.isLoading()).toBe(true);
        expect(pendingStart.observed).toBe(true);

        paramMap.next(convertToParamMap({ courseId: '2' }));

        expect(pendingStart.observed).toBe(false);
        pendingStart.next(mockSession);
        expect(component.activeCourseId()).toBe(2);
        expect(component.state()).toBe('OVERVIEW');
        expect(component.currentSession()).toBeNull();
        expect(component.isLoading()).toBe(false);
    });

    it('should show the readable server error instead of its translation key when generation fails', () => {
        vi.spyOn(practiceQuizApi, 'getLatestUnfinishedSession').mockReturnValue(of(null));
        vi.spyOn(practiceQuizApi, 'getPracticeSessions').mockReturnValue(of([]));
        vi.spyOn(practiceQuizApi, 'startPracticeQuiz').mockReturnValue(
            throwError(() => ({ error: { title: 'Quiz question pool service is not available', message: 'error.poolNotAvailable' } })),
        );

        component.ngOnInit();
        component.startNewQuiz();

        expect(component.state()).toBe('OVERVIEW');
        expect(component.isLoading()).toBe(false);
        expect(component.errorMessage()).toBe('Quiz question pool service is not available');
    });

    it('should fall back to a default message when an error has no title', () => {
        vi.spyOn(practiceQuizApi, 'getLatestUnfinishedSession').mockReturnValue(throwError(() => ({})));
        vi.spyOn(practiceQuizApi, 'getPracticeSessions').mockReturnValue(throwError(() => ({ error: { message: 'error.http.500' } })));

        component.ngOnInit();
        expect(component.pastSessions()).toBeUndefined();

        component.setupQuizSession(mockSession);
        vi.spyOn(practiceQuizApi, 'submitPracticeQuiz').mockReturnValue(throwError(() => ({})));
        component.submitQuiz();
        expect(component.isSubmitting()).toBe(false);
        expect(component.state()).toBe('QUIZ');
        expect(component.errorMessage()).toBe('Failed to submit quiz.');

        vi.spyOn(practiceQuizApi, 'getPracticeSessionForReview').mockReturnValue(throwError(() => ({})));
        component.openReview(42);
        expect(component.isLoading()).toBe(false);
        expect(component.state()).toBe('QUIZ');
    });

    it('should shuffle answer options through the quiz service when a quiz starts', () => {
        const randomizeSpy = vi.spyOn(TestBed.inject(ArtemisQuizService), 'randomizeOrder');

        component.setupQuizSession(mockSession);

        expect(randomizeSpy).toHaveBeenCalledWith(component.activeQuestions(), false);
        expect(component.activeQuestions()[0].randomizeOrder).toBe(true);
        expect(
            component
                .activeQuestions()[0]
                .answerOptions?.map((option) => option.id)
                .sort(),
        ).toEqual([201, 202]);
    });

    it.each([
        { action: 'resume', method: 'GET', path: '/resume', act: () => component.resumeSession(42) },
        { action: 'review', method: 'GET', path: '', act: () => component.openReview(42) },
        { action: 'submit', method: 'POST', path: '/submit', act: () => component.submitQuiz() },
    ])('should $action the session of the course on screen', ({ method, path, act }) => {
        // The course and the session both have a numeric id, so swapped ids would compile.
        TestBed.resetTestingModule();
        TestBed.configureTestingModule({
            imports: [PracticeQuizComponent],
            providers: [provideHttpClient(), provideHttpClientTesting(), { provide: TranslateService, useClass: MockTranslateService }, { provide: ActivatedRoute, useValue: {} }],
        });
        component = TestBed.createComponent(PracticeQuizComponent).componentInstance;
        component.activeCourseId.set(7);
        component.setupQuizSession(mockSession);

        act();

        const { request } = TestBed.inject(HttpTestingController).expectOne({ method, url: `/api/atlas/courses/7/smart-quizzes/sessions/42${path}` });
        expect(request.body).toEqual(method === 'POST' ? { answers: [{ type: 'multiple-choice', quizQuestion: { id: 101 }, selectedOptions: [] }] } : null);
    });
});
