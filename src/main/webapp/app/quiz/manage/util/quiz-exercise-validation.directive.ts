import { ExerciseFormState } from 'app/exercise/util/exercise-form-state';
import { Directive, HostListener, computed, inject, signal } from '@angular/core';
import { TranslateService } from '@ngx-translate/core';
import { ComponentCanDeactivate } from 'app/foundation/guard/can-deactivate.model';
import { TITLE_FIELD, translateValidationReasons } from 'app/exercise/util/exercise-validation.util';
import { getCurrentLocaleSignal } from 'app/foundation/util/global.utils';
import { QuizExercise, QuizMode } from 'app/quiz/shared/entities/quiz-exercise.model';
import { QuizQuestion, QuizQuestionType } from 'app/quiz/shared/entities/quiz-question.model';
import { MultipleChoiceQuestion } from 'app/quiz/shared/entities/multiple-choice-question.model';
import { ValidationField, ValidationReason } from 'app/exercise/shared/entities/exercise/exercise.model';
import { ButtonType } from 'app/shared-ui/components/buttons/button/button.component';
import { MAX_QUIZ_QUESTION_LENGTH_THRESHOLD } from 'app/foundation/constants/input.constants';
import { checkForInvalidFlaggedQuestions, computeQuizQuestionInvalidReason, isQuizQuestionValid } from 'app/quiz/shared/service/quiz-manage-util.service';
import { DragAndDropQuestionUtil } from 'app/quiz/shared/service/drag-and-drop-question-util.service';
import { ShortAnswerQuestionUtil } from 'app/quiz/shared/service/short-answer-question-util.service';

const DURATION_FIELD: ValidationField = { labelKey: 'artemisApp.quizExercise.duration', elementId: 'quiz-duration-hours' };

@Directive()
export abstract class QuizExerciseValidationDirective implements ComponentCanDeactivate {
    protected dragAndDropQuestionUtil = inject(DragAndDropQuestionUtil);
    protected shortAnswerQuestionUtil = inject(ShortAnswerQuestionUtil);
    protected readonly translateService = inject(TranslateService);

    // Make constants available to html for comparison
    readonly DRAG_AND_DROP = QuizQuestionType.DRAG_AND_DROP;
    readonly MULTIPLE_CHOICE = QuizQuestionType.MULTIPLE_CHOICE;
    readonly SHORT_ANSWER = QuizQuestionType.SHORT_ANSWER;
    readonly QuizMode = QuizMode;
    readonly ButtonType = ButtonType;

    readonly quizIsValid = computed(() => this.isValidQuiz());
    readonly quizState = new ExerciseFormState<QuizExercise>();
    readonly quizExercise = this.quizState.exercise;

    private readonly baseline = signal<QuizExercise>(undefined!);

    get savedEntity(): QuizExercise {
        return this.baseline();
    }

    set savedEntity(value: QuizExercise) {
        this.baseline.set(value);
    }

    readonly isExamMode = signal<boolean>(false);
    readonly isImport = signal<boolean>(false);

    readonly invalidReasons = computed(() => this.computeInvalidReasons());
    readonly invalidWarnings = computed(() => this.computeInvalidWarnings());

    protected readonly currentLocale = getCurrentLocaleSignal(this.translateService);

    /** The reasons as plain strings, for the save button's tooltip. */
    readonly invalidReasonTexts = computed<string[]>(() => {
        this.currentLocale();
        return translateValidationReasons(this.invalidReasons(), this.translateService);
    });

    isValidQuiz(): boolean {
        if (!this.quizExercise()) {
            return false;
        }

        const isGenerallyValid =
            this.quizExercise().title != undefined &&
            this.quizExercise().title !== '' &&
            this.quizExercise().title!.length < MAX_QUIZ_QUESTION_LENGTH_THRESHOLD &&
            this.quizExercise().duration !== 0 &&
            this.quizExercise().quizQuestions != undefined &&
            !!this.quizExercise().quizQuestions!.length;

        const areAllQuestionsValid = this.quizExercise().quizQuestions?.every((question) => {
            return isQuizQuestionValid(question, this.dragAndDropQuestionUtil, this.shortAnswerQuestionUtil);
        });
        const maxPointsReachableInQuiz = this.quizExercise()
            .quizQuestions?.map((quizQuestion) => quizQuestion.points ?? 0)
            .reduce((a, b) => a + b, 0);

        return (
            isGenerallyValid &&
            areAllQuestionsValid === true &&
            maxPointsReachableInQuiz !== undefined &&
            maxPointsReachableInQuiz > 0 &&
            !this.testRunExistsAndShouldNotBeIgnored()
        );
    }

    /**
     * Checks if the test runs for the quiz exist and should be ignored
     * @returns {boolean} true if a test run exists for the quiz and should not be ignored
     */
    testRunExistsAndShouldNotBeIgnored(): boolean {
        return !this.isImport() && this.isExamMode() && !!this.quizExercise().testRunParticipationsExist;
    }

    /**
     * Get the reasons, why the quiz needs warnings
     * @returns {Array} array of objects with fields 'translateKey' and 'translateValues'
     */
    computeInvalidWarnings(): ValidationReason[] {
        const warnings: ValidationReason[] = [];
        this.quizExercise()?.quizQuestions?.forEach((question, index) => {
            if (question.type === QuizQuestionType.MULTIPLE_CHOICE && (question as MultipleChoiceQuestion).answerOptions?.some((option) => !option.explanation)) {
                warnings.push({
                    translateKey: 'artemisApp.quizExercise.invalidReasons.explanationIsMissing',
                    translateValues: { index: index + 1 },
                });
            }
        });
        return warnings;
    }

    /**
     * Get the reasons, why the quiz is invalid
     * @returns {Array} array of objects with fields 'translateKey' and 'translateValues'
     */
    computeInvalidReasons(): ValidationReason[] {
        const invalidReasons = new Array<ValidationReason>();
        if (!this.quizExercise()) {
            return [];
        }

        const title = this.quizExercise().title;
        if (!title) {
            invalidReasons.push({
                translateKey: 'artemisApp.quizExercise.invalidReasons.quizTitle',
                translateValues: {},
                field: TITLE_FIELD,
            });
        } else if (title.length >= MAX_QUIZ_QUESTION_LENGTH_THRESHOLD) {
            invalidReasons.push({
                translateKey: 'artemisApp.quizExercise.invalidReasons.quizTitleLength',
                translateValues: { threshold: MAX_QUIZ_QUESTION_LENGTH_THRESHOLD },
                field: TITLE_FIELD,
            });
        }
        if (!this.quizExercise().duration) {
            invalidReasons.push({
                translateKey: 'artemisApp.quizExercise.invalidReasons.quizDuration',
                translateValues: {},
                // An exam sets the schedule, so the form of the quiz has no duration then.
                field: this.isExamMode() ? undefined : DURATION_FIELD,
                // isValidQuiz() accepts a quiz without any duration.
                isRemark: this.quizExercise().duration !== 0,
            });
        }
        if (!this.quizExercise().quizQuestions || this.quizExercise().quizQuestions!.length === 0) {
            invalidReasons.push({
                translateKey: 'artemisApp.quizExercise.invalidReasons.noQuestion',
                translateValues: {},
            });
        }
        if (this.testRunExistsAndShouldNotBeIgnored()) {
            invalidReasons.push({
                translateKey: 'artemisApp.quizExercise.edit.testRunSubmissionsExist',
                translateValues: {},
            });
        }

        // TODO: quiz cleanup: properly validate start (and due) date and deduplicate the checks (see isValidQuiz)
        /** We only verify the releaseDate if the checkbox is activated **/
        // if (this.quizExercise().isPlannedToStart) {
        //     if (!this.quizExercise().releaseDate || !dayjs(this.quizExercise().releaseDate).isValid()) {
        //         invalidReasons.push({
        //             translateKey: 'artemisApp.quizExercise.invalidReasons.invalidStartTime',
        //             translateValues: {},
        //         });
        //     }
        // }
        const questions = this.quizExercise().quizQuestions ?? [];
        questions.forEach((question: QuizQuestion, index: number) => {
            computeQuizQuestionInvalidReason(invalidReasons, question, index, this.dragAndDropQuestionUtil, this.shortAnswerQuestionUtil);
        });
        const flagged = checkForInvalidFlaggedQuestions(questions);
        questions.forEach((question, index) => {
            if (flagged[question.id!]) {
                invalidReasons.push({
                    translateKey: 'artemisApp.quizExercise.invalidReasons.questionHasInvalidFlaggedElements',
                    translateValues: { index: index + 1 },
                    // Saving resets the flags.
                    isRemark: true,
                });
            }
        });
        return invalidReasons;
    }

    /**
     * @function pendingChanges
     * @desc Determine if there are any changes waiting to be saved
     * @returns {boolean} true if there are any pending changes, false otherwise
     */
    readonly pendingChanges = computed(() => {
        if (!this.quizExercise() || !this.savedEntity) {
            return false;
        }
        return JSON.stringify(this.quizExercise()) !== JSON.stringify(this.savedEntity);
    });

    /**
     * Returns whether the page can be left without losing changes.
     */
    canDeactivate(): boolean {
        return !this.pendingChanges();
    }

    /**
     * Displays the alert for confirming refreshing or closing the page if there are unsaved changes
     * NOTE: while the beforeunload event might be deprecated in the future, it is currently the only way to display a confirmation dialog when the user tries to leave the page
     * @param event the beforeunload event
     */
    @HostListener('window:beforeunload', ['$event'])
    unloadNotification(event: BeforeUnloadEvent) {
        if (!this.canDeactivate()) {
            event.preventDefault();
            return this.translateService.instant('pendingChanges');
        }
        return true;
    }

    /**
     * check if Dictionary is empty
     * @param obj the dictionary to be checked
     */
    protected isEmpty(obj: object) {
        return Object.keys(obj).length === 0;
    }
}
