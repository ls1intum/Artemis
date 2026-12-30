import { Component, OnDestroy, OnInit, inject, signal } from '@angular/core';
import { CommonModule, DecimalPipe } from '@angular/common';
import { ActivatedRoute } from '@angular/router';
import { EMPTY, Observable, Subscription, catchError, finalize, forkJoin, of, throwError } from 'rxjs';
import { HttpErrorResponse } from '@angular/common/http';
import { FaIconComponent } from '@fortawesome/angular-fontawesome';
import { faCheck } from '@fortawesome/free-solid-svg-icons/faCheck';
import { faHistory } from '@fortawesome/free-solid-svg-icons/faHistory';
import { faListCheck } from '@fortawesome/free-solid-svg-icons/faListCheck';
import { faPlay } from '@fortawesome/free-solid-svg-icons/faPlay';
import { faRedo } from '@fortawesome/free-solid-svg-icons/faRedo';
import { TumAetUiButtonDirective } from '@tumaet/ui-angular/button';
import { TumAetUiTooltipDirective } from '@tumaet/ui-angular/tooltip';
import { AlertService } from 'app/foundation/service/alert.service';
import { ArtemisDatePipe } from 'app/foundation/pipes/artemis-date.pipe';
import { ArtemisTranslatePipe } from 'app/foundation/pipes/artemis-translate.pipe';
import { TranslateDirective } from 'app/foundation/language/translate.directive';
import { deepClone } from 'app/foundation/util/deep-clone.util';
import { parseJson } from 'app/foundation/util/json.util';
import { PracticeQuizApi } from 'app/openapi/api/practice-quiz-api';
import { MultipleChoiceSubmittedAnswerFromLiveClient } from 'app/openapi/model/multiple-choice-submitted-answer-from-live-client';
import { PracticeSession } from 'app/openapi/model/practice-session';
import { PracticeSessionReview } from 'app/openapi/model/practice-session-review';
import { PracticeSessionSummary } from 'app/openapi/model/practice-session-summary';
import { ArtemisQuizService } from 'app/quiz/shared/service/quiz.service';
import { MultipleChoiceQuestionComponent } from 'app/quiz/shared/questions/multiple-choice-question/multiple-choice-question.component';
import { MultipleChoiceQuestion } from 'app/quiz/shared/entities/multiple-choice-question.model';
import { AnswerOption } from 'app/quiz/shared/entities/answer-option.model';
import { toQuizQuestion } from 'app/quiz/shared/util/generated-quiz-question.util';
import { addTemporaryHighlightToQuestion } from 'app/quiz/shared/questions/quiz-stepwizard.util';
import { ScoringType } from 'app/quiz/shared/entities/quiz-question.model';
import { MultipleChoiceSubmittedAnswer } from 'app/quiz/shared/entities/multiple-choice-submitted-answer.model';
import { QuizSubmission } from 'app/quiz/shared/entities/quiz-submission.model';
import { Result } from 'app/exercise/shared/entities/result/result.model';

/** Finds the options the student chose. The server sends the stored answer as JSON text; one that cannot be read counts as no choice. */
function readSelectedOptions(question: MultipleChoiceQuestion, storedAnswer: string | undefined): AnswerOption[] {
    if (!storedAnswer) {
        return [];
    }
    let selectedOptionIds: number[];
    try {
        const parsed = parseJson<{ selectedOptions?: { id: number }[] }>(storedAnswer);
        selectedOptionIds = Array.isArray(parsed?.selectedOptions) ? parsed.selectedOptions.map((option) => option.id) : [];
    } catch {
        return [];
    }
    return (question.answerOptions ?? []).filter((option) => option.id !== undefined && selectedOptionIds.includes(option.id));
}

function toSubmittedAnswer(question: MultipleChoiceQuestion, selectedOptions: AnswerOption[], score: number): MultipleChoiceSubmittedAnswer {
    const submittedAnswer = new MultipleChoiceSubmittedAnswer();
    submittedAnswer.quizQuestion = question;
    submittedAnswer.selectedOptions = selectedOptions;
    submittedAnswer.scoreInPoints = score;
    return submittedAnswer;
}

/** The question components show their review from a quiz result, so the practice session is wrapped in one. */
function toSubmittedResult(review: PracticeSessionReview, submittedAnswers: MultipleChoiceSubmittedAnswer[]): Result {
    const submission = new QuizSubmission();
    submission.submittedAnswers = submittedAnswers;
    const result = new Result();
    result.id = review.id;
    result.score = review.score;
    result.submission = submission;
    return result;
}

@Component({
    selector: 'jhi-practice-quiz',
    templateUrl: './practice-quiz.component.html',
    styleUrls: ['../../../quiz/overview/participation/quiz-participation.component.css'],
    imports: [
        CommonModule,
        FaIconComponent,
        ArtemisDatePipe,
        ArtemisTranslatePipe,
        TranslateDirective,
        DecimalPipe,
        TumAetUiButtonDirective,
        TumAetUiTooltipDirective,
        MultipleChoiceQuestionComponent,
    ],
})
export class PracticeQuizComponent implements OnInit, OnDestroy {
    // 1. All inject() calls strictly before any other class members
    private readonly route = inject(ActivatedRoute);
    private readonly practiceQuizApi = inject(PracticeQuizApi);
    private readonly alertService = inject(AlertService);
    private readonly quizService = inject(ArtemisQuizService);

    // 2. Component inputs & signals
    readonly activeCourseId = signal<number | undefined>(undefined);

    readonly state = signal<'OVERVIEW' | 'QUIZ' | 'REVIEW' | 'UNAVAILABLE'>('OVERVIEW');
    readonly isLoading = signal<boolean>(false);
    readonly isSubmitting = signal<boolean>(false);
    readonly errorMessage = signal<string | null>(null);

    readonly currentSession = signal<PracticeSession | null>(null);
    readonly reviewSession = signal<PracticeSessionReview | null>(null);
    readonly pastSessions = signal<PracticeSessionSummary[] | undefined>(undefined);
    readonly practiceReady = signal<boolean | undefined>(undefined);
    readonly checkingReadiness = signal(false);

    // Questions and selections for active QUIZ mode
    readonly activeQuestions = signal<MultipleChoiceQuestion[]>([]);
    readonly selectedAnswerOptions = signal<Record<number, AnswerOption[]>>({});

    // Questions, selections, and scores for REVIEW mode
    readonly reviewQuestions = signal<MultipleChoiceQuestion[]>([]);
    readonly reviewSelectedAnswerOptions = signal<Record<number, AnswerOption[]>>({});
    readonly questionScores = signal<Record<number, number>>({});
    readonly reviewSubmittedResult = signal<Result | undefined>(undefined);

    // FontAwesome icons
    readonly faPlay = faPlay;
    readonly faCheck = faCheck;
    readonly faRedo = faRedo;
    readonly faListCheck = faListCheck;
    readonly faHistory = faHistory;

    private paramSub?: Subscription;
    /** Requests for the active course; cancelled when the course changes so a late response cannot overwrite the new course's view. */
    private courseRequests = new Subscription();

    ngOnInit(): void {
        this.paramSub = this.route.parent?.paramMap.subscribe((params) => {
            const idParam = params.get('courseId');
            if (idParam) {
                const id = parseInt(idParam, 10);
                if (id !== this.activeCourseId()) {
                    // The router reuses this component across courses, so drop the previous course's requests and quiz state
                    this.cancelCourseRequests();
                    this.resetView();
                    this.pastSessions.set([]);
                    this.practiceReady.set(undefined);
                    this.errorMessage.set(null);
                }
                this.activeCourseId.set(id);
                this.loadOverview();
            }
        });
    }

    ngOnDestroy(): void {
        this.paramSub?.unsubscribe();
        this.courseRequests.unsubscribe();
    }

    private cancelCourseRequests(): void {
        this.courseRequests.unsubscribe();
        this.courseRequests = new Subscription();
        this.isLoading.set(false);
        this.isSubmitting.set(false);
    }

    /** A course or platform switch can revoke access while any practice request is in flight. */
    private guardPracticeAccess<T>(request: Observable<T>): Observable<T> {
        return request.pipe(
            catchError((error: HttpErrorResponse) => {
                if (error.status !== 403) {
                    return throwError(() => error);
                }
                this.cancelCourseRequests();
                this.resetView();
                this.pastSessions.set([]);
                this.practiceReady.set(undefined);
                this.state.set('UNAVAILABLE');
                return EMPTY;
            }),
        );
    }

    /** A temporary failure in one part of the overview leaves the other available. A 403 closes both. */
    private overviewResult<T>(request: Observable<T>): Observable<T | undefined> {
        return request.pipe(catchError((error: HttpErrorResponse) => (error.status === 403 ? throwError(() => error) : of(undefined))));
    }

    /**
     * Loads past sessions and checks if an unfinished session is currently active.
     */
    loadOverview(): void {
        const cId = this.activeCourseId();
        if (!cId) {
            return;
        }

        this.isLoading.set(true);
        this.errorMessage.set(null);

        // Check for an active session in progress first
        this.courseRequests.add(
            this.guardPracticeAccess(this.practiceQuizApi.getLatestUnfinishedSession(cId)).subscribe({
                next: (session) => this.showSessionOrOverview(cId, session),
                error: () => {
                    this.loadOverviewDetails(cId);
                },
            }),
        );
    }

    private loadOverviewDetails(cId: number): void {
        // This refresh supersedes a readiness check started from the overview or review.
        this.cancelCourseRequests();
        this.isLoading.set(true);
        this.practiceReady.set(undefined);
        const overview = forkJoin({
            sessions: this.overviewResult(this.practiceQuizApi.getPracticeSessions(cId)),
            ready: this.overviewResult(this.practiceQuizApi.isPracticeReady(cId)),
        });
        this.courseRequests.add(
            this.guardPracticeAccess(overview).subscribe(({ sessions, ready }) => {
                this.pastSessions.set(sessions);
                this.practiceReady.set(ready);
                this.isLoading.set(false);
            }),
        );
    }

    checkReadiness(): void {
        const courseId = this.activeCourseId();
        if (!courseId || this.practiceReady() !== undefined || this.checkingReadiness() || (this.state() === 'OVERVIEW' && this.isLoading())) {
            return;
        }
        this.checkingReadiness.set(true);
        const readiness = this.overviewResult(this.practiceQuizApi.isPracticeReady(courseId));
        this.courseRequests.add(
            this.guardPracticeAccess(readiness)
                .pipe(finalize(() => this.checkingReadiness.set(false)))
                .subscribe((ready) => this.practiceReady.set(ready)),
        );
    }

    /**
     * Starts a new practice session and enters the quiz runner.
     */
    startNewQuiz(): void {
        const cId = this.activeCourseId();
        if (!cId || this.isLoading() || !this.practiceReady()) {
            return;
        }

        this.isLoading.set(true);
        this.errorMessage.set(null);

        this.courseRequests.add(
            this.guardPracticeAccess(this.practiceQuizApi.startPracticeQuiz(cId)).subscribe({
                next: (session) => this.showSessionOrOverview(cId, session),
                error: (err) => {
                    this.isLoading.set(false);
                    if (err?.error?.message === 'error.noQuestionsAvailable') {
                        // The last eligible question may have been withdrawn after the overview loaded.
                        this.practiceReady.set(false);
                        this.backToOverview();
                        return;
                    }
                    const msg = this.readableError(err, 'Failed to start the practice quiz.');
                    this.alertService.error(msg);
                    this.errorMessage.set(msg);
                },
            }),
        );
    }

    /**
     * Resumes the unfinished session of the selected row.
     */
    resumeSession(sessionId: number): void {
        const cId = this.activeCourseId();
        if (!cId || this.isLoading()) {
            return;
        }

        this.isLoading.set(true);
        this.errorMessage.set(null);

        this.courseRequests.add(
            this.guardPracticeAccess(this.practiceQuizApi.resumePracticeSession(cId, sessionId)).subscribe({
                next: (session) => this.showSessionOrOverview(cId, session),
                error: (err) => {
                    this.isLoading.set(false);
                    const msg = this.readableError(err, 'Failed to resume the practice session.');
                    this.alertService.error(msg);
                    this.errorMessage.set(msg);
                },
            }),
        );
    }

    private showSessionOrOverview(courseId: number, session: PracticeSession | null): void {
        if (session?.questions?.length) {
            this.setupQuizSession(session);
            this.isLoading.set(false);
        } else {
            // An empty attempt can coexist with other eligible questions in the course.
            this.resetView();
            this.loadOverviewDetails(courseId);
        }
    }

    setupQuizSession(session: PracticeSession): void {
        this.currentSession.set(session);
        const questions = (session.questions ?? []).map((q) => toQuizQuestion(q)).filter((q): q is MultipleChoiceQuestion => q instanceof MultipleChoiceQuestion);
        for (const q of questions) {
            q.scoringType = ScoringType.ALL_OR_NOTHING;
        }
        // Shuffle the answer options like a regular quiz; option ids stay stable for grading and review
        this.quizService.randomizeOrder(questions, false);
        this.activeQuestions.set(questions);
        this.selectedAnswerOptions.set({});
        this.state.set('QUIZ');
    }

    /**
     * Updates selected options for a specific question when modified through MultipleChoiceQuestionComponent.
     */
    onSelectedAnswerOptionsChange(questionId: number, options: AnswerOption[]): void {
        const current = deepClone(this.selectedAnswerOptions());
        current[questionId] = options;
        this.selectedAnswerOptions.set(current);
    }

    /**
     * Checks if a question has any selected answer options.
     */
    isAnswered(questionId: number): boolean {
        const answers = this.state() === 'REVIEW' ? this.reviewSelectedAnswerOptions()[questionId] : this.selectedAnswerOptions()[questionId];
        return (answers?.length ?? 0) > 0;
    }

    /**
     * Generates a tooltip string showing points achieved for a question in review mode.
     */
    questionTooltip(questionId: number, maxPoints: number): string {
        const score = this.questionScores()[questionId] ?? 0;
        return `${score}/${maxPoints} P`;
    }

    /**
     * Scrolls smoothly to the requested question index and applies a brief highlight pulse.
     */
    navigateToQuestion(index: number): void {
        const question = this.state() === 'QUIZ' ? this.activeQuestions()[index] : this.reviewQuestions()[index];
        if (question) {
            addTemporaryHighlightToQuestion(question);
        }
        const el = document.getElementById(`question${index}`);
        el?.scrollIntoView({ behavior: 'smooth', block: 'center' });
    }

    /**
     * Submits the answered quiz to the server.
     */
    submitQuiz(): void {
        const cId = this.activeCourseId();
        const session = this.currentSession();
        if (!cId || !session) {
            return;
        }

        this.isSubmitting.set(true);
        this.errorMessage.set(null);

        const answers: MultipleChoiceSubmittedAnswerFromLiveClient[] = this.activeQuestions().map((q) => {
            const selected = this.selectedAnswerOptions()[q.id!] ?? [];
            return {
                type: 'multiple-choice',
                quizQuestion: { id: q.id },
                selectedOptions: selected.map((opt) => ({ id: opt.id })),
            };
        });

        this.courseRequests.add(
            this.guardPracticeAccess(this.practiceQuizApi.submitPracticeQuiz(cId, session.id, { answers })).subscribe({
                next: (review) => {
                    this.setupReview(review);
                    this.currentSession.set(null);
                    this.activeQuestions.set([]);
                    this.isSubmitting.set(false);
                },
                error: (err) => {
                    this.isSubmitting.set(false);
                    const msg = this.readableError(err, 'Failed to submit quiz.');
                    this.alertService.error(msg);
                    this.errorMessage.set(msg);
                },
            }),
        );
    }

    /**
     * Opens the review for a specific session.
     */
    openReview(sessionId: number): void {
        const cId = this.activeCourseId();
        if (!cId || this.isLoading()) {
            return;
        }

        this.isLoading.set(true);
        this.errorMessage.set(null);

        this.courseRequests.add(
            this.guardPracticeAccess(this.practiceQuizApi.getPracticeSessionForReview(cId, sessionId)).subscribe({
                next: (review) => {
                    this.setupReview(review);
                    this.isLoading.set(false);
                },
                error: (err) => {
                    this.isLoading.set(false);
                    const msg = this.readableError(err, 'Failed to load session review.');
                    this.alertService.error(msg);
                },
            }),
        );
    }

    setupReview(review: PracticeSessionReview): void {
        this.reviewSession.set(review);

        const questions: MultipleChoiceQuestion[] = [];
        const selections: Record<number, AnswerOption[]> = {};
        const scores: Record<number, number> = {};
        const submittedAnswers: MultipleChoiceSubmittedAnswer[] = [];

        for (const item of review.questions ?? []) {
            const question = toQuizQuestion(item.question);
            if (!(question instanceof MultipleChoiceQuestion)) {
                continue;
            }
            question.scoringType = ScoringType.ALL_OR_NOTHING;
            questions.push(question);
            if (question.id === undefined) {
                continue;
            }
            const score = item.score ?? 0;
            const selectedOptions = readSelectedOptions(question, item.submittedAnswer);
            scores[question.id] = score;
            selections[question.id] = selectedOptions;
            submittedAnswers.push(toSubmittedAnswer(question, selectedOptions, score));
        }

        this.reviewSubmittedResult.set(toSubmittedResult(review, submittedAnswers));
        this.reviewQuestions.set(questions);
        this.reviewSelectedAnswerOptions.set(selections);
        this.questionScores.set(scores);
        this.state.set('REVIEW');
        // Resuming directly into a session skips the overview's readiness check.
        this.checkReadiness();
    }

    /**
     * Returns back to the overview dashboard.
     */
    backToOverview(): void {
        // Leaving while a submission or a new quiz is pending would let its response replace the next quiz
        if (this.isSubmitting() || this.isLoading()) {
            return;
        }
        this.resetView();
        const cId = this.activeCourseId();
        if (cId) {
            this.loadOverviewDetails(cId);
        }
    }

    private resetView(): void {
        // An error of the quiz being left must not stay on the overview
        this.errorMessage.set(null);
        this.state.set('OVERVIEW');
        this.reviewSession.set(null);
        this.currentSession.set(null);
        this.activeQuestions.set([]);
        this.selectedAnswerOptions.set({});
        this.reviewQuestions.set([]);
        this.reviewSelectedAnswerOptions.set({});
        this.questionScores.set({});
        this.reviewSubmittedResult.set(undefined);
    }

    /**
     * Returns the server's human-readable error title. Its `message` field holds a translation key such as `error.poolNotAvailable`.
     */
    private readableError(err: { error?: { title?: string } } | undefined, fallback: string): string {
        return err?.error?.title || fallback;
    }
}
