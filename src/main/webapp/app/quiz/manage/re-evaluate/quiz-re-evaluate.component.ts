import { isExamExerciseRoute } from 'app/exercise/util/exercise-detail-route-context';
import { Component, OnDestroy, OnInit, ViewEncapsulation, computed, inject, signal, viewChildren } from '@angular/core';
import { IncludedInOverallScorePickerComponent } from 'app/exercise/included-in-overall-score-picker/included-in-overall-score-picker.component';
import { Subscription } from 'rxjs';
import { ActivatedRoute } from '@angular/router';
import { CdkScrollable } from '@angular/cdk/scrolling';
import { TumAetUiButtonDirective } from '@tumaet/ui-angular/button';
import { TumAetUiCheckboxComponent } from '@tumaet/ui-angular/checkbox';
import { TumAetUiDatePickerComponent } from '@tumaet/ui-angular/date-picker';
import { TumAetUiInputDirective } from '@tumaet/ui-angular/input';
import { TumAetUiTooltipDirective } from '@tumaet/ui-angular/tooltip';
import { QuizReEvaluateWarningComponent } from './warning/quiz-re-evaluate-warning.component';
import { DragAndDropQuestionUtil } from 'app/quiz/shared/service/drag-and-drop-question-util.service';
import dayjs from 'dayjs/esm';
import { QuizQuestion } from 'app/quiz/shared/entities/quiz-question.model';
import { QuizExerciseService } from 'app/quiz/manage/service/quiz-exercise.service';
import { QuizExercise } from 'app/quiz/shared/entities/quiz-exercise.model';
import { QuizExercisePopupService } from 'app/quiz/manage/service/quiz-exercise-popup.service';
import { Duration } from 'app/quiz/manage/interfaces/quiz-exercise-interfaces';
import { ArtemisNavigationUtilService } from 'app/foundation/util/navigation.utils';
import { IncludedInOverallScore } from 'app/exercise/shared/entities/exercise/exercise.model';
import { QuizExerciseValidationDirective } from 'app/quiz/manage/util/quiz-exercise-validation.directive';
import { ShortAnswerQuestionUtil } from 'app/quiz/shared/service/short-answer-question-util.service';
import { faArrowLeft } from '@fortawesome/free-solid-svg-icons/faArrowLeft';
import { faBan } from '@fortawesome/free-solid-svg-icons/faBan';
import { faExclamationTriangle } from '@fortawesome/free-solid-svg-icons/faExclamationTriangle';
import { faFloppyDisk } from '@fortawesome/free-solid-svg-icons/faFloppyDisk';
import { faUndo } from '@fortawesome/free-solid-svg-icons/faUndo';
import { ReEvaluateDragAndDropQuestionComponent } from 'app/quiz/manage/re-evaluate/drag-and-drop-question/re-evaluate-drag-and-drop-question.component';
import { TranslateDirective } from 'app/foundation/language/translate.directive';
import { FaIconComponent } from '@fortawesome/angular-fontawesome';
import { FormsModule } from '@angular/forms';
import { ReEvaluateShortAnswerQuestionComponent } from './short-answer-question/re-evaluate-short-answer-question.component';
import { QuizSaveStatusComponent } from 'app/quiz/manage/util/quiz-save-status.component';
import { ArtemisTranslatePipe } from 'app/foundation/pipes/artemis-translate.pipe';
import { ReEvaluateMultipleChoiceQuestionComponent } from 'app/quiz/manage/re-evaluate/multiple-choice-question/re-evaluate-multiple-choice-question.component';
import { TumAetUiMessageComponent } from '@tumaet/ui-angular/message';
import { deepClone } from 'app/foundation/util/deep-clone.util';
import { toCategoryStrings } from 'app/quiz/shared/util/quiz-exercise-creation-request.util';
import { QuizExerciseCreationUpdateApi } from 'app/openapi/api/quiz-exercise-creation-update-api';
import { HttpErrorResponse, HttpResponse } from '@angular/common/http';
import { CourseManagementService } from 'app/course/manage/services/course-management.service';
import { ExerciseService } from 'app/exercise/services/exercise.service';
import { AlertService } from 'app/foundation/service/alert.service';
import { onError } from 'app/foundation/util/global.utils';
import { ExerciseCategory } from 'app/exercise/shared/entities/exercise/exercise-category.model';
import { CategorySelectorComponent } from 'app/exercise/category-selector/category-selector.component';
import { HelpIconComponent } from 'app/shared-ui/components/help-icon/help-icon.component';

@Component({
    selector: 'jhi-quiz-re-evaluate',
    templateUrl: './quiz-re-evaluate.component.html',
    styleUrls: ['./quiz-re-evaluate.component.css', '../../shared/quiz.css'],
    encapsulation: ViewEncapsulation.None,
    providers: [DragAndDropQuestionUtil, ShortAnswerQuestionUtil],
    imports: [
        TranslateDirective,
        CdkScrollable,
        FaIconComponent,
        FormsModule,
        TumAetUiButtonDirective,
        TumAetUiCheckboxComponent,
        TumAetUiInputDirective,
        TumAetUiTooltipDirective,
        TumAetUiDatePickerComponent,
        IncludedInOverallScorePickerComponent,
        ReEvaluateDragAndDropQuestionComponent,
        ReEvaluateShortAnswerQuestionComponent,
        QuizSaveStatusComponent,
        ArtemisTranslatePipe,
        ReEvaluateMultipleChoiceQuestionComponent,
        CategorySelectorComponent,
        HelpIconComponent,
        TumAetUiMessageComponent,
    ],
})
export class QuizReEvaluateComponent extends QuizExerciseValidationDirective implements OnInit, OnDestroy {
    private quizExerciseService = inject(QuizExerciseService);
    private quizExerciseCreationUpdateApi = inject(QuizExerciseCreationUpdateApi);
    private route = inject(ActivatedRoute);
    private quizExercisePopupService = inject(QuizExercisePopupService);
    private navigationUtilService = inject(ArtemisNavigationUtilService);
    private courseService = inject(CourseManagementService);
    private exerciseService = inject(ExerciseService);
    private alertService = inject(AlertService);

    private subscription?: Subscription;

    readonly reEvaluateDragAndDropQuestionComponents = viewChildren(ReEvaluateDragAndDropQuestionComponent);

    popupService!: QuizExercisePopupService; // assigned from the injected service in ngOnInit()

    readonly isSaving = signal<boolean>(false);
    readonly duration = signal<Duration>(new Duration(0, 0));
    readonly exerciseCategories = signal<ExerciseCategory[]>([]);
    readonly existingCategories = signal<ExerciseCategory[]>([]);
    // An exam quiz also carries its course, so the route tells whether it belongs to an exam.
    readonly isCourseQuiz = signal(false);

    // Icons
    protected readonly faArrowLeft = faArrowLeft;
    protected readonly faBan = faBan;
    protected readonly faFloppyDisk = faFloppyDisk;
    faUndo = faUndo;
    faExclamationTriangle = faExclamationTriangle;

    ngOnInit(): void {
        this.subscription = this.route.params.subscribe((params) => {
            (isExamExerciseRoute(this.route.snapshot) ? this.quizExerciseService.findForExam(params['exerciseId']) : this.quizExerciseService.find(params['exerciseId'])).subscribe(
                (quizExercise) => {
                    this.quizState.set(quizExercise);
                    this.isCourseQuiz.set(!isExamExerciseRoute(this.route.snapshot) && !!quizExercise.course);
                    this.prepareEntity(this.quizExercise());
                    this.savedEntity = deepClone(this.quizExercise());
                    this.updateDuration();
                    this.loadCategories();
                },
            );
        });
        this.popupService = this.quizExercisePopupService;

        /** Initialize constants **/
        this.isSaving.set(false);
        this.duration.set(new Duration(0, 0));
    }

    /**
     * @function deleteQuestion
     * @desc Remove question from the quiz
     * @param questionToBeDeleted {QuizQuestion} the question to remove
     */
    deleteQuestion(questionToBeDeleted: QuizQuestion): void {
        this.quizState.patch(
            'quizQuestions',
            this.quizExercise().quizQuestions?.filter((question) => question !== questionToBeDeleted),
        );
    }

    /**
     * @function onQuestionUpdated
     * @desc Handles the change of a question by replacing the array with a copy
     *                                      (allows for shallow comparison)
     */
    onQuestionUpdated(): void {
        this.quizState.patch('quizQuestions', Array.from(this.quizExercise().quizQuestions!));
    }

    /** Target of the save button's aria-describedby; the reason list is rendered under this id. */
    protected readonly saveReasonsId = 'quiz-re-evaluate-invalid-reasons';

    readonly isSaveDisabled = computed(() => !this.pendingChanges() || !this.quizIsValid() || this.isSaving());

    // The save button is aria-disabled rather than disabled so it stays focusable and can explain itself,
    // which leaves it clickable — hence the guard.
    onSaveClick(): void {
        if (!this.isSaveDisabled()) {
            this.save();
        }
    }

    /**
     * @function save
     * @desc Open Warning-Modal
     *  -> if confirmed: send changed quiz to server (in Modal-controller)
     *                              and go back to parent-template
     *  -> if canceled: close Modal
     */
    save(): void {
        if (this.onlyCategoriesChanged()) {
            this.saveCategories();
            return;
        }
        const files = new Map<string, File>();
        for (const component of this.reEvaluateDragAndDropQuestionComponents()) {
            component.fileMap.forEach((value, filename) => {
                files.set(filename, value.file);
            });
        }
        const includeCategories = this.isCourseQuiz() && this.categoriesChanged();
        void this.popupService.open(QuizReEvaluateWarningComponent, this.quizExercise(), files, includeCategories).then((res) => {
            res?.onClose.subscribe((confirmed) => {
                // Escape closes the dialog without a result, even if the changes are already saved. It then acts like the close button.
                const dismissedAfterSaving = !confirmed && !!(res.componentInstance as QuizReEvaluateWarningComponent | undefined)?.successful();
                if (confirmed || dismissedAfterSaving) {
                    this.savedEntity = deepClone(this.quizExercise());
                }
                if (dismissedAfterSaving) {
                    // Closing the dialog navigates as well, which would cancel an immediate navigation.
                    setTimeout(() => this.back());
                }
            });
        });
    }

    /**
     * Whether the categories differ from the saved ones. The order does not matter.
     */
    categoriesChanged(categories = this.quizExercise().categories): boolean {
        const sortedCategories = (values: ExerciseCategory[] | undefined) => (toCategoryStrings(values) ?? []).sort();
        return JSON.stringify(sortedCategories(categories)) !== JSON.stringify(sortedCategories(this.savedEntity.categories));
    }

    /**
     * Whether the categories of a course quiz are the only change. They do not affect any result, so they are saved
     * without the confirmation that other changes need.
     */
    onlyCategoriesChanged(): boolean {
        if (!this.isCourseQuiz() || !this.categoriesChanged()) {
            return false;
        }
        const withSavedCategories = deepClone(this.quizExercise());
        withSavedCategories.categories = this.savedEntity.categories;
        return JSON.stringify(withSavedCategories) === JSON.stringify(this.savedEntity);
    }

    /**
     * Saves only the categories, without a confirmation. The server keeps everything that is not sent, so corrections another
     * instructor made in the meantime stay.
     */
    private saveCategories(): void {
        this.isSaving.set(true);
        const sentQuizExercise = deepClone(this.quizExercise());
        this.quizExerciseCreationUpdateApi
            .updateQuizExercise(sentQuizExercise.id!, { type: 're-evaluate', categories: toCategoryStrings(sentQuizExercise.categories) ?? [] })
            .subscribe({
                next: () => {
                    this.isSaving.set(false);
                    this.savedEntity = sentQuizExercise;
                    this.alertService.success('artemisApp.quizExercise.edit.saved');
                },
                error: (error: HttpErrorResponse) => {
                    this.isSaving.set(false);
                    onError(this.alertService, error);
                },
            });
    }

    /**
     * Return to the exercise overview page
     */
    back(): void {
        this.navigationUtilService.navigateBackFromExerciseUpdate(this.quizExercise());
    }

    /**
     * @function prepareEntity
     * @desc Makes sure the quizExercise is well-formed and its fields are of the correct types
     * @param quizExercise
     */
    prepareEntity(quizExercise: QuizExercise) {
        quizExercise.releaseDate = quizExercise.releaseDate ? quizExercise.releaseDate : dayjs();
        quizExercise.duration = Number(quizExercise.duration);
        quizExercise.duration = isNaN(quizExercise.duration) ? 10 : quizExercise.duration;
    }

    /**
     * @function resetAll
     * @desc Resets the whole Quiz
     */
    resetAll(): void {
        this.quizState.set(deepClone(this.savedEntity));
        this.exerciseCategories.set(this.quizExercise().categories ?? []);
    }

    /**
     * Shows the categories of a course quiz and offers the categories already used in its course.
     * Categories are not offered for exam quizzes, so nothing is loaded for them.
     */
    private loadCategories(): void {
        const courseId = this.quizExercise().course?.id;
        if (!this.isCourseQuiz() || courseId === undefined) {
            return;
        }
        this.exerciseCategories.set(this.quizExercise().categories ?? []);
        this.courseService.findAllCategoriesOfCourse(courseId).subscribe({
            next: (response: HttpResponse<string[]>) => {
                this.existingCategories.set(this.exerciseService.convertExerciseCategoriesAsStringFromServer(response.body ?? []));
            },
            error: (error: HttpErrorResponse) => onError(this.alertService, error),
        });
    }

    /**
     * Replaces the categories of the quiz with the ones the instructor selected.
     * @param categories the selected categories
     */
    updateCategories(categories: ExerciseCategory[]): void {
        this.exerciseCategories.set(categories);
        this.quizState.patch('categories', this.categoriesChanged(categories) ? categories : this.savedEntity.categories);
    }

    /**
     * @function resetQuizTitle
     * @desc Resets the quiz title
     */
    resetQuizTitle() {
        this.quizState.patch('title', this.savedEntity.title);
    }

    /**
     * @function moveUp
     * @desc Move the question one position up
     * @param question {QuizQuestion} the question to move
     */
    moveUp(question: QuizQuestion): void {
        const index = this.quizExercise().quizQuestions!.indexOf(question);
        if (index === 0) {
            return;
        }
        const questionToMove: QuizQuestion = deepClone(this.quizExercise().quizQuestions![index]);
        /**
         * The splice() method adds/removes items to/from an array, and returns the removed item(s).
         * We create a copy of the question we want to move and remove it from the questions array.
         * Then we reinsert it at index - 1 => move up by 1 position
         */
        this.quizState.update((quiz) => {
            quiz.quizQuestions!.splice(index, 1);
            quiz.quizQuestions!.splice(index - 1, 0, questionToMove);
        });
    }

    /**
     * @function moveDown
     * @desc Move the question one position down
     * @param question {QuizQuestion} the question to move
     */
    moveDown(question: QuizQuestion): void {
        const index = this.quizExercise().quizQuestions!.indexOf(question);
        if (index === this.quizExercise().quizQuestions!.length - 1) {
            return;
        }
        const questionToMove: QuizQuestion = deepClone(this.quizExercise().quizQuestions![index]);
        /**
         * The splice() method adds/removes items to/from an array, and returns the removed item(s).
         * We create a copy of the question we want to move and remove it from the questions array.
         * Then we reinsert it at index + 1 => move down by 1 position
         */
        this.quizState.update((quiz) => {
            quiz.quizQuestions!.splice(index, 1);
            quiz.quizQuestions!.splice(index + 1, 0, questionToMove);
        });
    }

    ngOnDestroy(): void {
        if (this.subscription) {
            this.subscription.unsubscribe();
        }
    }

    /**
     * handles how the exercise is calculated into the course/ exam score
     */
    includedInOverallScoreChange(includedInOverallScore: IncludedInOverallScore) {
        this.quizState.patch('includedInOverallScore', includedInOverallScore);
    }

    /**
     @function updateDuration
     @desc Set duration according quiz exercise duration
    */
    updateDuration(): void {
        const duration = dayjs.duration(this.quizExercise().duration ?? 0, 'seconds');
        this.duration.set(new Duration(duration.minutes(), duration.seconds(), Math.floor(duration.asHours())));
    }
}
