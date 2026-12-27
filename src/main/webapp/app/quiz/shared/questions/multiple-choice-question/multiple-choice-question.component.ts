import { Component, ViewEncapsulation, effect, input, output } from '@angular/core';
import { MarkdownDirective } from 'app/foundation/directives/markdown.directive';
import { SafeHtmlPipe } from 'app/foundation/pipes/safe-html.pipe';
import { AnswerOption } from 'app/quiz/shared/entities/answer-option.model';
import { MultipleChoiceQuestion } from 'app/quiz/shared/entities/multiple-choice-question.model';
import { QuizQuestion } from 'app/quiz/shared/entities/quiz-question.model';
import { Result } from 'app/exercise/shared/entities/result/result.model';
import { faExclamationCircle } from '@fortawesome/free-solid-svg-icons/faExclamationCircle';
import { faExclamationTriangle } from '@fortawesome/free-solid-svg-icons/faExclamationTriangle';
import { faQuestionCircle } from '@fortawesome/free-solid-svg-icons/faQuestionCircle';
import { faCheckSquare } from '@fortawesome/free-regular-svg-icons/faCheckSquare';
import { faCircle } from '@fortawesome/free-regular-svg-icons/faCircle';
import { faDotCircle } from '@fortawesome/free-regular-svg-icons/faDotCircle';
import { faSquare } from '@fortawesome/free-regular-svg-icons/faSquare';
import { NgClass } from '@angular/common';
import { TranslateDirective } from 'app/foundation/language/translate.directive';
import { TumAetUiTooltipDirective } from '@tumaet/ui-angular/tooltip';
import { FaIconComponent } from '@fortawesome/angular-fontawesome';
import { QuizScoringInfoStudentModalComponent } from '../quiz-scoring-infostudent-modal/quiz-scoring-info-student-modal.component';
import { ArtemisTranslatePipe } from 'app/foundation/pipes/artemis-translate.pipe';

@Component({
    selector: 'jhi-multiple-choice-question',
    templateUrl: './multiple-choice-question.component.html',
    styleUrls: ['./multiple-choice-question.component.css', '../../../overview/participation/quiz-participation.css'],
    encapsulation: ViewEncapsulation.None,
    imports: [NgClass, TranslateDirective, TumAetUiTooltipDirective, FaIconComponent, QuizScoringInfoStudentModalComponent, ArtemisTranslatePipe, MarkdownDirective, SafeHtmlPipe],
})
export class MultipleChoiceQuestionComponent {
    question = input.required<MultipleChoiceQuestion>();
    selectedAnswerOptions = input.required<AnswerOption[]>();
    clickDisabled = input<boolean>(false);
    showResult = input<boolean>(false);
    questionIndex = input<number>(0);
    score = input<number>(0);
    forceSampleSolution = input<boolean>(false);
    fnOnSelection = input<() => void>();
    submittedResult = input<Result>();
    quizQuestions = input<QuizQuestion[] | undefined>();

    selectedAnswerOptionsChange = output<AnswerOption[]>();

    /**
     * Working copy of the current selection that accumulates changes made within a single change-detection frame.
     * It is reset whenever the authoritative `selectedAnswerOptions` input changes, so it never goes stale (which was
     * the original answer-loss bug). It exists so that several rapid toggles within the same frame - before the parent
     * has round-tripped the emitted value back into the input (in zoneless mode the input only updates on the next
     * change-detection cycle) - build on each other instead of each starting from the same stale input and dropping
     * the previous selection.
     */
    private pendingSelectedAnswerOptions?: AnswerOption[];

    constructor() {
        effect(() => {
            // Discard the working copy whenever the authoritative input changes (parent round-trip, reload, recreation),
            // so the next toggle starts from the up-to-date input rather than a stale local copy.
            this.selectedAnswerOptions();
            this.pendingSelectedAnswerOptions = undefined;
        });
    }

    // Icons
    faQuestionCircle = faQuestionCircle;
    faExclamationTriangle = faExclamationTriangle;
    faExclamationCircle = faExclamationCircle;
    faSquare = faSquare;
    faCheckSquare = faCheckSquare;
    faCircle = faCircle;
    faDotCircle = faDotCircle;

    /**
     * Returns the current selection, preferring the in-frame working copy over the input so that several toggles in the
     * same change-detection frame accumulate correctly instead of each reading the same (not-yet-updated) input.
     */
    private currentSelectedAnswerOptions(): AnswerOption[] {
        return this.pendingSelectedAnswerOptions ?? this.selectedAnswerOptions();
    }

    /**
     * Toggles the selection state of a multiple choice answer option
     * @param answerOption The answer option to toggle
     */
    toggleSelection(answerOption: AnswerOption): void {
        if (this.clickDisabled()) {
            // Do nothing
            return;
        }
        // Always derive the new selection from the current selection (working copy or input). Building on top of it
        // preserves existing answers - including selections loaded from a previously saved submission and selections
        // made by earlier toggles in the same frame. Mutating a separate, never-synced local copy used to drop
        // previously selected options after a reload, recreation, or rapid clicking, causing answer loss in exams.
        const current = this.currentSelectedAnswerOptions();
        let updatedSelection: AnswerOption[];
        if (this.isAnswerOptionSelected(answerOption)) {
            updatedSelection = current.filter((selectedAnswerOption) => {
                if (answerOption.id !== undefined && answerOption.id !== null) {
                    return selectedAnswerOption.id !== answerOption.id;
                }
                return selectedAnswerOption !== answerOption;
            });
        } else if (this.isSingleChoice) {
            updatedSelection = [answerOption];
        } else {
            updatedSelection = [...current, answerOption];
        }
        this.pendingSelectedAnswerOptions = updatedSelection;
        this.selectedAnswerOptionsChange.emit(updatedSelection);
        /** Only execute the onSelection function if we received such input **/
        const fnOnSelectionFn = this.fnOnSelection();
        if (fnOnSelectionFn && typeof fnOnSelectionFn === 'function') {
            fnOnSelectionFn();
        }
    }

    /**
     * Getter whether the given answer option is selected
     * @param answerOption Answer option to be checked for selection state
     */
    isAnswerOptionSelected(answerOption: AnswerOption): boolean {
        return (
            this.currentSelectedAnswerOptions().findIndex((selectedAnswerOption) => {
                if (answerOption.id !== undefined && answerOption.id !== null) {
                    return selectedAnswerOption.id === answerOption.id;
                }
                return selectedAnswerOption === answerOption;
            }) !== -1
        );
    }

    get isSingleChoice() {
        return this.question().singleChoice;
    }
}
