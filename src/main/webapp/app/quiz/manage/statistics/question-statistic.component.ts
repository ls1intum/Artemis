import { QuizQuestion } from 'app/quiz/shared/entities/quiz-question.model';
import { QuizQuestionStatistic } from 'app/quiz/shared/entities/quiz-question-statistic.model';
import { AccountService } from 'app/core/auth/account.service';
import { QuizExerciseService } from 'app/quiz/manage/service/quiz-exercise.service';
import { WebsocketService } from 'app/foundation/service/websocket.service';
import { EMPTY, map, startWith, switchMap } from 'rxjs';
import { SafeHtml } from '@angular/platform-browser';
import { ActivatedRoute, Router } from '@angular/router';
import { Component, DestroyRef, OnInit, inject, signal } from '@angular/core';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { AbstractQuizStatisticComponent } from 'app/quiz/manage/statistics/quiz-statistics';
import { formatParticipantShare } from 'app/quiz/manage/statistics/quiz-statistic/quiz-statistics.utils';
import { QuizQuestionStatisticResponse } from 'app/quiz/manage/statistics/quiz-statistics-response.model';

@Component({
    template: '',
})
export abstract class QuestionStatisticComponent extends AbstractQuizStatisticComponent implements OnInit {
    protected route = inject(ActivatedRoute);
    protected router = inject(Router);
    protected accountService = inject(AccountService);
    protected quizExerciseService = inject(QuizExerciseService);
    protected websocketService = inject(WebsocketService);
    private readonly destroyRef = inject(DestroyRef);

    question!: QuizQuestion; // set in loadQuizCommon() before the chart is rendered
    questionStatistic!: QuizQuestionStatistic; // set in loadQuizCommon() before the chart is rendered

    // A signal so that setting it after the (async) quiz load schedules zoneless change detection.
    // As a plain field the initial load would not render until an unrelated event (e.g. a click),
    // because the `@if (quizExercise())` guard keeps the chart (the only other signal consumer) out of the DOM.
    readonly quizExercise = signal<QuizQuestionStatisticResponse>(undefined!); // set in loadQuizCommon() before it is read
    questionIdParam!: number; // set in ngOnInit() from the route params

    showSolution = false;
    websocketChannelForData!: string; // set in ngOnInit() from the route params before use

    questionTextRendered?: SafeHtml;

    ngOnInit() {
        this.route.params
            .pipe(
                switchMap((params) => {
                    const exerciseId = Number(params['exerciseId']);
                    const questionId = Number(params['questionId']);
                    this.questionIdParam = questionId;
                    this.websocketChannelForData = `/topic/statistic/${exerciseId}`;

                    if (!this.accountService.isAtLeastTutor()) {
                        return EMPTY;
                    }

                    return this.websocketService.subscribe<number>(this.websocketChannelForData).pipe(
                        map(() => true),
                        startWith(false),
                        switchMap((refresh) => this.quizExerciseService.findQuestionStatistic(exerciseId, questionId).pipe(map((response) => ({ response, questionId, refresh })))),
                    );
                }),
                takeUntilDestroyed(this.destroyRef),
            )
            .subscribe(({ response, questionId, refresh }) => {
                this.questionIdParam = questionId;
                this.loadQuiz(response, refresh);
            });
    }

    resetData() {
        this.ratedData = [];
        this.unratedData = [];
    }

    addData(rated: number, unrated: number) {
        this.ratedData.push(rated);
        this.unratedData.push(unrated);
    }

    /**
     * converts a number to letters like the ordered list of the answers does (0 -> A, 25 -> Z, 26 -> AA, 27 -> AB, ...)
     *
     * @param index the given number
     */
    getLetter(index: number): string {
        const lastLetter = String.fromCharCode(65 + (index % 26));
        return index < 26 ? lastLetter : this.getLetter(Math.floor(index / 26) - 1) + lastLetter;
    }

    /**
     * the number of participants who answered the whole question correctly
     */
    get correctCount(): number {
        return (this.rated ? this.questionStatistic.ratedCorrectCounter : this.questionStatistic.unRatedCorrectCounter) ?? 0;
    }

    get correctShare(): string {
        return formatParticipantShare(this.correctCount, this.participants);
    }

    /**
     * switch between showing and hiding the solution
     */
    switchSolution() {
        this.showSolution = !this.showSolution;
    }

    /**
     * This functions loads the Quiz, which is necessary to build the Web-Template
     *
     * @param quiz the quizExercise, which the selected question is part of.
     * @param refresh true if method is called from Websocket
     */
    abstract loadQuiz(quiz: QuizQuestionStatisticResponse, refresh: boolean): void;

    loadQuizCommon(quiz: QuizQuestionStatisticResponse) {
        // if the Student finds a way to the Website
        //      -> the Student will be sent back to Courses
        if (!this.accountService.isAtLeastTutor()) {
            void this.router.navigateByUrl('courses');
        }
        // Use the page-specific question response instead of loading every question in the quiz.
        this.quizExercise.set(quiz);
        const updatedQuestion = quiz.quizQuestion;
        const questionStatistic = quiz.quizQuestionStatistic;
        // if anyone finds a way to the Website, with a wrong combination of QuizId and QuestionId, go back to Courses
        if (!updatedQuestion || !questionStatistic || this.questionIdParam !== updatedQuestion.id) {
            void this.router.navigateByUrl('courses');
            return undefined;
        }
        this.question = updatedQuestion;
        this.questionStatistic = questionStatistic;
        return updatedQuestion;
    }

    /**
     * check if the rated or unrated, then load the rated or unrated data into the diagram
     */
    loadDataInDiagram() {
        this.setData(this.questionStatistic);
    }
}
