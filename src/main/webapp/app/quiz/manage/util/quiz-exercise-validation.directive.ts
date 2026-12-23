import { Directive, computed, inject, signal } from '@angular/core';
import { TranslateService } from '@ngx-translate/core';
import { TITLE_FIELD, translateValidationReasons } from 'app/exercise/util/exercise-validation.util';
import { getCurrentLocaleSignal } from 'app/foundation/util/global.utils';
import { QuizExercise, QuizMode } from 'app/quiz/shared/entities/quiz-exercise.model';
import { QuizQuestion, QuizQuestionType } from 'app/quiz/shared/entities/quiz-question.model';
import { MultipleChoiceQuestion } from 'app/quiz/shared/entities/multiple-choice-question.model';
import { ValidationField, ValidationReason } from 'app/exercise/shared/entities/exercise/exercise.model';
import { ButtonType } from 'app/shared-ui/components/buttons/button/button.component';
import { MAX_QUIZ_QUESTION_LENGTH_THRESHOLD } from 'app/foundation/constants/input.constants';
import { InvalidFlaggedQuestions, checkForInvalidFlaggedQuestions, computeQuizQuestionInvalidReason, isQuizQuestionValid } from 'app/quiz/shared/service/quiz-manage-util.service';
import { DragAndDropQuestionUtil } from 'app/quiz/shared/service/drag-and-drop-question-util.service';
import { ShortAnswerQuestionUtil } from 'app/quiz/shared/service/short-answer-question-util.service';

const DURATION_FIELD: ValidationField = { labelKey: 'artemisApp.quizExercise.duration', elementId: 'quiz-duration-hours' };

@Directive()
export abstract class QuizExerciseValidationDirective {
    protected dragAndDropQuestionUtil = inject(DragAndDropQuestionUtil);
    protected shortAnswerQuestionUtil = inject(ShortAnswerQuestionUtil);
    protected readonly translateService = inject(TranslateService);

    // Make constants available to html for comparison
    readonly DRAG_AND_DROP = QuizQuestionType.DRAG_AND_DROP;
    readonly MULTIPLE_CHOICE = QuizQuestionType.MULTIPLE_CHOICE;
    readonly SHORT_ANSWER = QuizQuestionType.SHORT_ANSWER;
    readonly QuizMode = QuizMode;
    readonly ButtonType = ButtonType;

    readonly warningQuizCache = signal(false);
    readonly quizIsValid = signal<boolean>(false);
    // `equal: () => false` so the signal emits even when `set` receives the same reference: the editor mutates the
    // exercise and its questions in place, and rebuilding the object to change its identity would detach the
    // questions the child editors hold.
    readonly quizExercise = signal<QuizExercise>(undefined!, { equal: () => false });

    savedEntity!: QuizExercise; // assigned in the subclass init()/save flow before pending-change checks read it
    readonly isExamMode = signal<boolean>(false);
    readonly isImport = signal<boolean>(false);

    readonly invalidReasons = signal<ValidationReason[]>([]);
    readonly invalidWarnings = signal<ValidationReason[]>([]);

    protected readonly currentLocale = getCurrentLocaleSignal(this.translateService);

    /** The reasons as plain strings, for the save button's tooltip. */
    readonly invalidReasonTexts = computed<string[]>(() => {
        this.currentLocale();
        return translateValidationReasons(this.invalidReasons(), this.translateService);
    });

    protected invalidFlaggedQuestions: InvalidFlaggedQuestions = {};
    readonly pendingChangesCache = signal<boolean>(false);

    /**
     * 1. Check whether the inputs in the quiz are valid
     * 2. Check if warning are needed for the inputs
     * 3. Display the warnings/invalid reasons in the html file if needed
     */
    cacheValidation(): void {
        this.warningQuizCache.set(this.computeInvalidWarnings().length > 0);
        this.quizIsValid.set(this.isValidQuiz());
        this.pendingChangesCache.set(this.pendingChanges());
        this.checkForInvalidFlaggedQuestions();
        this.invalidReasons.set(this.computeInvalidReasons());
        this.invalidWarnings.set(this.computeInvalidWarnings());
    }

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
        const invalidWarnings = !this.quizExercise()
            ? []
            : this.quizExercise()
                  .quizQuestions?.map((question, index) => {
                      if (question.type === QuizQuestionType.MULTIPLE_CHOICE && (question as MultipleChoiceQuestion).answerOptions!.some((option) => !option.explanation)) {
                          return {
                              translateKey: 'artemisApp.quizExercise.invalidReasons.explanationIsMissing',
                              translateValues: { index: index + 1 },
                          };
                      }
                      return undefined;
                  })
                  .filter(Boolean);

        return invalidWarnings as ValidationReason[];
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

        if (!this.quizExercise().title || this.quizExercise().title === '') {
            invalidReasons.push({
                translateKey: 'artemisApp.quizExercise.invalidReasons.quizTitle',
                translateValues: {},
                field: TITLE_FIELD,
            });
        }
        if (this.quizExercise().title!.length >= MAX_QUIZ_QUESTION_LENGTH_THRESHOLD) {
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
        this.quizExercise().quizQuestions!.forEach((question: QuizQuestion, index: number) => {
            computeQuizQuestionInvalidReason(invalidReasons, question, index, this.dragAndDropQuestionUtil, this.shortAnswerQuestionUtil);
        });
        const invalidFlaggedReasons = !this.quizExercise()
            ? []
            : this.quizExercise()
                  .quizQuestions?.map((question, index) => {
                      if (this.invalidFlaggedQuestions[question.id!]) {
                          return {
                              translateKey: 'artemisApp.quizExercise.invalidReasons.questionHasInvalidFlaggedElements',
                              translateValues: { index: index + 1 },
                              // Saving resets the flags.
                              isRemark: true,
                          };
                      }
                      return undefined;
                  })
                  .filter(Boolean);

        return invalidReasons.concat(invalidFlaggedReasons as ValidationReason[]);
    }

    /**
     * @function pendingChanges
     * @desc Determine if there are any changes waiting to be saved
     * @returns {boolean} true if there are any pending changes, false otherwise
     */
    pendingChanges(): boolean {
        if (!this.quizExercise() || !this.savedEntity) {
            return false;
        }
        return JSON.stringify(this.quizExercise()) !== JSON.stringify(this.savedEntity);
    }

    checkForInvalidFlaggedQuestions() {
        if (!this.quizExercise()) {
            return;
        }
        this.invalidFlaggedQuestions = checkForInvalidFlaggedQuestions(this.quizExercise().quizQuestions ?? []);
    }

    /**
     * check if Dictionary is empty
     * @param obj the dictionary to be checked
     */
    protected isEmpty(obj: object) {
        return Object.keys(obj).length === 0;
    }
}
