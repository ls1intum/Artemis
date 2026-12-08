import { ChangeDetectionStrategy, Component, computed, input, linkedSignal, model, output, untracked } from '@angular/core';
import { FormsModule } from '@angular/forms';
import { TumAetUiButtonDirective } from '@tumaet/ui-angular/button';
import { TumAetUiDialogComponent } from '@tumaet/ui-angular/dialog';
import { TumAetUiFormFieldComponent } from '@tumaet/ui-angular/form-field';
import { TumAetUiInputNumberComponent } from '@tumaet/ui-angular/input-number';
import { TumAetUiPanelComponent } from '@tumaet/ui-angular/panel';
import { TumAetUiTagComponent } from '@tumaet/ui-angular/tag';
import { TumAetUiToggleSwitchComponent } from '@tumaet/ui-angular/toggle-switch';
import { HelpIconComponent } from 'app/shared-ui/components/help-icon/help-icon.component';
import { cloneWith, deepClone } from 'app/foundation/util/deep-clone.util';
import { TranslateDirective } from 'app/foundation/language/translate.directive';
import { ArtemisTranslatePipe } from 'app/foundation/pipes/artemis-translate.pipe';
import { PoolSettings, PoolSettingsUpdate } from 'app/hyperion/manage/quiz-question-pool/quiz-question-pool.types';

/** Bounds of the questions of one type per 10 slides, a whole number, matching the server's validation. */
const MIN_QUESTIONS_PER_TEN_SLIDES = 1;
const MAX_QUESTIONS_PER_TEN_SLIDES = 50;
/** Bounds of one difficulty share in percent. */
const MIN_PERCENT = 0;
const MAX_PERCENT = 100;
/** Bounds of the correct answer options of a multiple-choice question, matching the server's validation. */
const MIN_CORRECT_OPTIONS = 1;
const MAX_CORRECT_OPTIONS = 4;

/**
 * Lets an instructor edit the pool settings of a course in a dialog: the single-choice questions per 10 slides and the optional multiple-choice
 * questions per 10 slides, and in a folded section of advanced settings the range of correct options of a multiple-choice question, the difficulty
 * mix, whether students see explanations, whether students get only reviewed questions and whether the material includes lecture transcripts and
 * descriptions of slide figures. Each setting explains itself in the tooltip of a help icon. Edits stay in the dialog's draft until it emits them to
 * save; whether students see explanations and whether they get only reviewed questions are emitted only when the instructor changed them in the
 * dialog, so that saving the other settings keeps a change another instructor made meanwhile.
 */
@Component({
    selector: 'jhi-quiz-question-pool-settings-dialog',
    templateUrl: './quiz-question-pool-settings-dialog.component.html',
    imports: [
        FormsModule,
        TumAetUiButtonDirective,
        TumAetUiDialogComponent,
        TumAetUiFormFieldComponent,
        TumAetUiInputNumberComponent,
        TumAetUiPanelComponent,
        TumAetUiTagComponent,
        TumAetUiToggleSwitchComponent,
        HelpIconComponent,
        TranslateDirective,
        ArtemisTranslatePipe,
    ],
    changeDetection: ChangeDetectionStrategy.OnPush,
})
export class QuizQuestionPoolSettingsDialogComponent {
    readonly visible = model.required<boolean>();
    readonly settings = input.required<PoolSettings>();
    readonly saving = input(false);
    readonly save = output<PoolSettingsUpdate>();

    readonly minQuestionsPerTenSlides = MIN_QUESTIONS_PER_TEN_SLIDES;
    readonly maxQuestionsPerTenSlides = MAX_QUESTIONS_PER_TEN_SLIDES;
    readonly minPercent = MIN_PERCENT;
    readonly maxPercent = MAX_PERCENT;
    readonly minCorrectOptions = MIN_CORRECT_OPTIONS;
    readonly maxCorrectOptions = MAX_CORRECT_OPTIONS;

    /**
     * A snapshot of the stored settings as the dialog opened with them. It is taken anew each time the dialog opens or closes, also when the parent
     * passes the same settings object again, so that the draft of a cancelled edit is not kept; a refresh while the dialog is open changes neither.
     */
    private readonly opened = linkedSignal<PoolSettings>(() => {
        this.visible();
        return deepClone(untracked(this.settings));
    });

    /** The settings as edited in the dialog; starts from the stored settings each time the dialog opens. */
    readonly draft = linkedSignal<PoolSettings>(() => deepClone(this.opened()));

    /** The difficulty shares added up; the draft is valid only when this is 100. */
    readonly difficultyPercentSum = computed(() => {
        const draft = this.draft();
        return draft.easyPercent + draft.mediumPercent + draft.hardPercent;
    });
    readonly difficultyMixValid = computed(() => {
        const { easyPercent, mediumPercent, hardPercent } = this.draft();
        return this.difficultyPercentSum() === 100 && [easyPercent, mediumPercent, hardPercent].every((share) => share >= MIN_PERCENT && share <= MAX_PERCENT);
    });
    /** Whether the fewest correct options do not exceed the most. */
    readonly correctOptionRangeOrdered = computed(() => this.draft().multipleChoiceMinCorrectOptions <= this.draft().multipleChoiceMaxCorrectOptions);
    readonly correctOptionRangeValid = computed(() => {
        const draft = this.draft();
        return draft.multipleChoiceMinCorrectOptions >= MIN_CORRECT_OPTIONS && draft.multipleChoiceMaxCorrectOptions <= MAX_CORRECT_OPTIONS && this.correctOptionRangeOrdered();
    });
    /** Whether a field among the advanced settings is invalid. */
    private readonly advancedInvalid = computed(() => !this.correctOptionRangeValid() || !this.difficultyMixValid());
    /**
     * Whether the panel of advanced settings is folded. It starts folded each time the dialog opens and unfolds on its own when one of its fields
     * becomes invalid, so the instructor sees why the settings cannot be saved; it stays unfolded once the field is valid again.
     */
    readonly advancedCollapsed = linkedSignal<{ visible: boolean; invalid: boolean }, boolean>({
        source: () => ({ visible: this.visible(), invalid: this.advancedInvalid() }),
        computation: (source, previous) => !source.invalid && (previous === undefined || previous.source.visible !== source.visible || previous.value),
    });
    readonly isValid = computed(() => {
        const draft = this.draft();
        return (
            this.validQuestionsPerTenSlides(draft.singleChoiceQuestionsPerTenSlides) &&
            this.validQuestionsPerTenSlides(draft.multipleChoiceQuestionsPerTenSlides) &&
            this.correctOptionRangeValid() &&
            this.difficultyMixValid()
        );
    });

    /** Whether a number of questions per 10 slides is a whole number within the bounds the server accepts. */
    validQuestionsPerTenSlides(questionsPerTenSlides: number): boolean {
        return Number.isInteger(questionsPerTenSlides) && questionsPerTenSlides >= MIN_QUESTIONS_PER_TEN_SLIDES && questionsPerTenSlides <= MAX_QUESTIONS_PER_TEN_SLIDES;
    }

    setSingleChoiceQuestionsPerTenSlides(questionsPerTenSlides: number | undefined): void {
        this.change({ singleChoiceQuestionsPerTenSlides: questionsPerTenSlides ?? 0 });
    }

    setExplanationsEnabled(enabled: boolean): void {
        this.change({ explanationsEnabled: enabled });
    }

    /** Sets whether students get only the questions an instructor marked as reviewed, in practice and in quizzes created from the pool. */
    setOnlyReviewedQuestions(enabled: boolean): void {
        this.change({ onlyReviewedQuestions: enabled });
    }

    /** Sets whether the material of lecture units with slides includes their transcripts, for material read from the next build on. */
    setTranscriptsEnabled(enabled: boolean): void {
        this.change({ transcriptsEnabled: enabled });
    }

    /** Sets whether the material of lecture units with slides includes descriptions of their figures, for material read from the next build on. */
    setVisualAnalysisEnabled(enabled: boolean): void {
        this.change({ visualAnalysisEnabled: enabled });
    }

    setMultipleChoiceEnabled(enabled: boolean): void {
        const changes: Partial<PoolSettings> = { multipleChoiceEnabled: enabled };
        // The server validates these fields even when generation of multiple-choice questions is off.
        if (!enabled) {
            const stored = this.settings();
            if (!this.validQuestionsPerTenSlides(this.draft().multipleChoiceQuestionsPerTenSlides)) {
                changes.multipleChoiceQuestionsPerTenSlides = stored.multipleChoiceQuestionsPerTenSlides;
            }
            if (!this.correctOptionRangeValid()) {
                changes.multipleChoiceMinCorrectOptions = stored.multipleChoiceMinCorrectOptions;
                changes.multipleChoiceMaxCorrectOptions = stored.multipleChoiceMaxCorrectOptions;
            }
        }
        this.change(changes);
    }

    setMultipleChoiceQuestionsPerTenSlides(questionsPerTenSlides: number | undefined): void {
        this.change({ multipleChoiceQuestionsPerTenSlides: questionsPerTenSlides ?? 0 });
    }

    setMultipleChoiceMinCorrectOptions(options: number | undefined): void {
        this.change({ multipleChoiceMinCorrectOptions: options ?? 0 });
    }

    setMultipleChoiceMaxCorrectOptions(options: number | undefined): void {
        this.change({ multipleChoiceMaxCorrectOptions: options ?? 0 });
    }

    setEasyPercent(percent: number | undefined): void {
        this.change({ easyPercent: percent ?? 0 });
    }

    setMediumPercent(percent: number | undefined): void {
        this.change({ mediumPercent: percent ?? 0 });
    }

    setHardPercent(percent: number | undefined): void {
        this.change({ hardPercent: percent ?? 0 });
    }

    /** Emits the draft to save, without the switches for students that the instructor left as they were when the dialog opened. */
    submit(): void {
        if (this.isValid() && !this.saving()) {
            const { explanationsEnabled, onlyReviewedQuestions, ...generation } = this.draft();
            const opened = this.opened();
            const update: PoolSettingsUpdate = generation;
            if (explanationsEnabled !== opened.explanationsEnabled) {
                update.explanationsEnabled = explanationsEnabled;
            }
            if (onlyReviewedQuestions !== opened.onlyReviewedQuestions) {
                update.onlyReviewedQuestions = onlyReviewedQuestions;
            }
            this.save.emit(update);
        }
    }

    cancel(): void {
        this.visible.set(false);
    }

    /**
     * Folds or unfolds the advanced settings when a click lands anywhere in the header row of their panel, as the lecture units panel of the
     * page does. The panel's own toggle button handles its clicks itself and stays the control for keyboard users.
     */
    toggleAdvancedFromHeader(event: MouseEvent): void {
        const target = event.target as Element | null;
        if (target?.closest('.tumaet-ui-panel-header') && !target.closest('.tumaet-ui-panel-toggler')) {
            this.advancedCollapsed.update((collapsed) => !collapsed);
        }
    }

    private change(changes: Partial<PoolSettings>): void {
        this.draft.update((draft) => cloneWith(draft, changes));
    }
}
