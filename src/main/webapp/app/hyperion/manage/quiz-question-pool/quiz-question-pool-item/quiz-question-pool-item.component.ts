import { ChangeDetectionStrategy, Component, computed, input, linkedSignal, output, signal } from '@angular/core';
import { isEqual } from 'lodash-es';
import { TumAetUiButtonDirective } from '@tumaet/ui-angular/button';
import { TumAetUiCheckboxComponent } from '@tumaet/ui-angular/checkbox';
import { TumAetUiTagComponent } from '@tumaet/ui-angular/tag';
import { TumAetUiTooltipDirective } from '@tumaet/ui-angular/tooltip';
import { FaIconComponent } from '@fortawesome/angular-fontawesome';
import { faBan } from '@fortawesome/free-solid-svg-icons/faBan';
import { faChevronDown } from '@fortawesome/free-solid-svg-icons/faChevronDown';
import { faChevronRight } from '@fortawesome/free-solid-svg-icons/faChevronRight';
import { faTriangleExclamation } from '@fortawesome/free-solid-svg-icons/faTriangleExclamation';
import { TranslateDirective } from 'app/foundation/language/translate.directive';
import { ArtemisTranslatePipe } from 'app/foundation/pipes/artemis-translate.pipe';
import { ArtemisDatePipe } from 'app/foundation/pipes/artemis-date.pipe';
import { MultipleChoiceQuestionComponent } from 'app/quiz/shared/questions/multiple-choice-question/multiple-choice-question.component';
import { MultipleChoiceQuestion } from 'app/quiz/shared/entities/multiple-choice-question.model';
import { toQuizQuestion } from 'app/quiz/shared/util/generated-quiz-question.util';
import { QuizQuestionPoolItemEditorComponent } from 'app/hyperion/manage/quiz-question-pool/quiz-question-pool-item-editor/quiz-question-pool-item-editor.component';
import { QuizQuestionPoolSlideDialogComponent } from 'app/hyperion/manage/quiz-question-pool/quiz-question-pool-slide-dialog/quiz-question-pool-slide-dialog.component';
import { PoolQuestion, PoolQuestionView, PoolReviewRequest, PoolReviewedRequest } from 'app/hyperion/manage/quiz-question-pool/quiz-question-pool.types';
import { difficultyLabelKey } from 'app/hyperion/manage/quiz-question-pool/quiz-question-pool.labels';

/**
 * One question of the pool, shown as student practice shows it after an answer, with its solution and its explanations as tooltips, together
 * with its tags, a button that shows the slides it tests and the buttons that exclude it or use it again, edit it in place, revert an edit
 * and delete it. Beside the exclusion, a checkbox marks the question as reviewed, with who reviewed it and when in its tooltip; it is disabled
 * while the question is excluded. An excluded question is dimmed. It can be folded to a single line with its title.
 */
@Component({
    selector: 'jhi-quiz-question-pool-item',
    templateUrl: './quiz-question-pool-item.component.html',
    imports: [
        FaIconComponent,
        TumAetUiButtonDirective,
        TumAetUiCheckboxComponent,
        TumAetUiTagComponent,
        TumAetUiTooltipDirective,
        TranslateDirective,
        ArtemisTranslatePipe,
        ArtemisDatePipe,
        MultipleChoiceQuestionComponent,
        QuizQuestionPoolItemEditorComponent,
        QuizQuestionPoolSlideDialogComponent,
    ],
    changeDetection: ChangeDetectionStrategy.OnPush,
})
export class QuizQuestionPoolItemComponent {
    readonly item = input.required<PoolQuestionView>();
    /** The course the question belongs to; editing needs it. */
    readonly courseId = input<number>();
    /** Shows the buttons that exclude the question or use it again, edit it and revert an edit. */
    readonly canReview = input(false);
    /** Shows the delete button; deleting is an instructor's action. */
    readonly canDelete = input(false);
    /** Disables the delete button and explains why, while a build runs. */
    readonly deletionBlocked = input(false);
    /** Asks to fold or unfold the question; the page keeps that state. */
    readonly toggleCollapsed = output<number>();
    readonly review = output<PoolReviewRequest>();
    /** Asks to mark the question as reviewed or to remove the mark, on the version shown. */
    readonly markReviewed = output<PoolReviewedRequest>();
    readonly delete = output<number>();
    /** Emits the question as the server stored it after an edit. */
    readonly edited = output<PoolQuestion>();
    /** Asks to restore the question as generated in place of an instructor's edit. */
    readonly revert = output<number>();

    readonly faTriangleExclamation = faTriangleExclamation;
    protected readonly faBan = faBan;
    protected readonly faChevronDown = faChevronDown;
    protected readonly faChevronRight = faChevronRight;

    /** Whether the editor is shown in place of the question. */
    readonly editing = signal(false);
    /** The translation key of the question's difficulty. */
    readonly difficultyKey = computed(() => difficultyLabelKey(this.item().question.difficulty));
    /**
     * The question as student practice shows it, with its solution and explanations. A refresh that brings the same content keeps it, so
     * that the student view does not render its options anew on every poll during a build.
     */
    readonly studentQuestion = computed(() => toStudentQuestion(this.item().question), { equal: isEqual });
    /** Whether the dialog with the slides the question tests is open. */
    readonly slideDialogVisible = signal(false);
    /** Whether the question offers its slides: to reviewers, when it tests pages of its lecture unit's stored PDF. */
    readonly canShowSlides = computed(() => this.canReview() && this.item().question.testedPages.length > 0 && !!this.item().question.slidesLink);
    /** Whether the question can be edited, whether it is in use or excluded. */
    readonly canEdit = computed(() => this.canReview() && this.courseId() !== undefined && !!this.item().question.question);
    /**
     * Whether the reviewed checkbox shows a tick. It follows the question as the page holds it, which changes only once the server stored a change;
     * a click ticks the box until the page marks the question as busy, which shows the stored state again until the server answers, as the exclusion
     * does, so that a refused change leaves no tick behind.
     */
    readonly reviewedShown = linkedSignal<PoolQuestionView, boolean>({ source: this.item, computation: (view) => !!view.question.reviewedAt });

    /** Excludes a question in use, or uses an excluded question again. */
    toggleExcluded(): void {
        const question = this.item().question;
        this.review.emit({ questionId: question.id, reviewState: question.reviewState === 'EXCLUDED' ? 'PENDING' : 'EXCLUDED' });
    }

    /**
     * Marks the question as reviewed or removes the mark, naming the version shown, so that the server refuses a mark on a question that changed
     * meanwhile.
     *
     * @param reviewed whether the question is marked as reviewed
     */
    toggleReviewed(reviewed: boolean): void {
        const question = this.item().question;
        this.markReviewed.emit({ questionId: question.id, reviewed, version: question.version });
    }

    startEditing(): void {
        this.editing.set(true);
    }

    stopEditing(): void {
        this.editing.set(false);
    }

    /** Closes the editor and hands the stored question to the page. */
    onSaved(updated: PoolQuestion): void {
        this.editing.set(false);
        this.edited.emit(updated);
    }
}

/** The points student practice gives every pool question. */
const PRACTICE_POINTS = 1;

/**
 * The pool question as the multiple-choice question student practice shows, mapped as the server maps it for practice: a single-choice
 * question allows one option, and every option carries whether it is correct and its explanation.
 *
 * @param question the pool question
 * @returns the question, or undefined while the pool question holds none
 */
function toStudentQuestion(question: PoolQuestion): MultipleChoiceQuestion | undefined {
    const generated = question.question;
    if (!generated) {
        return undefined;
    }
    return toQuizQuestion({
        id: question.id,
        type: 'multiple-choice',
        title: generated.title,
        text: generated.questionText,
        hint: generated.hint,
        explanation: generated.explanation,
        points: PRACTICE_POINTS,
        singleChoice: generated.type === 'single-choice',
        answerOptions: generated.options.map((option, index) => ({
            id: index,
            text: option.text,
            hint: option.hint,
            isCorrect: option.correct,
            explanation: option.explanation,
        })),
    });
}
