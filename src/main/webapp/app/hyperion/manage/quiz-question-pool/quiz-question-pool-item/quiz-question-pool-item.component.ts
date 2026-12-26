import { ChangeDetectionStrategy, Component, computed, input, output } from '@angular/core';
import { isEqual } from 'lodash-es';
import { TumAetUiButtonDirective } from '@tumaet/ui-angular/button';
import { TumAetUiTagComponent } from '@tumaet/ui-angular/tag';
import { TumAetUiTooltipDirective } from '@tumaet/ui-angular/tooltip';
import { FaIconComponent } from '@fortawesome/angular-fontawesome';
import { faBan } from '@fortawesome/free-solid-svg-icons/faBan';
import { faChevronDown } from '@fortawesome/free-solid-svg-icons/faChevronDown';
import { faChevronRight } from '@fortawesome/free-solid-svg-icons/faChevronRight';
import { TranslateDirective } from 'app/foundation/language/translate.directive';
import { ArtemisTranslatePipe } from 'app/foundation/pipes/artemis-translate.pipe';
import { MultipleChoiceQuestionComponent } from 'app/quiz/shared/questions/multiple-choice-question/multiple-choice-question.component';
import { MultipleChoiceQuestion } from 'app/quiz/shared/entities/multiple-choice-question.model';
import { toQuizQuestion } from 'app/quiz/shared/util/generated-quiz-question.util';
import { PoolQuestion, PoolQuestionView, PoolReviewRequest } from 'app/hyperion/manage/quiz-question-pool/quiz-question-pool.types';
import { difficultyLabelKey } from 'app/hyperion/manage/quiz-question-pool/quiz-question-pool.labels';

/**
 * One question of the pool, shown as student practice shows it after an answer, with its solution and its explanations as tooltips, together
 * with its tags and the buttons that exclude it or use it again and delete it. An excluded question is dimmed. It can be folded to a single
 * line with its title.
 */
@Component({
    selector: 'jhi-quiz-question-pool-item',
    templateUrl: './quiz-question-pool-item.component.html',
    imports: [FaIconComponent, TumAetUiButtonDirective, TumAetUiTagComponent, TumAetUiTooltipDirective, TranslateDirective, ArtemisTranslatePipe, MultipleChoiceQuestionComponent],
    changeDetection: ChangeDetectionStrategy.OnPush,
})
export class QuizQuestionPoolItemComponent {
    readonly item = input.required<PoolQuestionView>();
    /** Shows the buttons that exclude the question or use it again. */
    readonly canReview = input(false);
    /** Shows the delete button; deleting is an instructor's action. */
    readonly canDelete = input(false);
    /** Disables the delete button and explains why, while a build runs. */
    readonly deletionBlocked = input(false);
    /** Asks to fold or unfold the question; the page keeps that state. */
    readonly toggleCollapsed = output<number>();
    readonly review = output<PoolReviewRequest>();
    readonly delete = output<number>();

    protected readonly faBan = faBan;
    protected readonly faChevronDown = faChevronDown;
    protected readonly faChevronRight = faChevronRight;

    /** The translation key of the question's difficulty. */
    readonly difficultyKey = computed(() => difficultyLabelKey(this.item().question.difficulty));
    /**
     * The question as student practice shows it, with its solution and explanations. A refresh that brings the same content keeps it, so
     * that the student view does not render its options anew on every poll during a build.
     */
    readonly studentQuestion = computed(() => toStudentQuestion(this.item().question), { equal: isEqual });

    /** Excludes a question in use, or uses an excluded question again. */
    toggleExcluded(): void {
        const question = this.item().question;
        this.review.emit({ questionId: question.id, reviewState: question.reviewState === 'EXCLUDED' ? 'PENDING' : 'EXCLUDED' });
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
