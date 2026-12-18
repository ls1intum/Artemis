import { ChangeDetectionStrategy, Component, DestroyRef, OnInit, computed, inject, input, output, signal, viewChildren } from '@angular/core';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { HttpErrorResponse } from '@angular/common/http';
import { FormsModule } from '@angular/forms';
import { finalize } from 'rxjs/operators';
import { TumAetUiButtonDirective } from '@tumaet/ui-angular/button';
import { TumAetUiCheckboxComponent } from '@tumaet/ui-angular/checkbox';
import { TumAetUiFormFieldComponent } from '@tumaet/ui-angular/form-field';
import { TumAetUiInputDirective } from '@tumaet/ui-angular/input';
import { TumAetUiMessageComponent } from '@tumaet/ui-angular/message';
import { TumAetUiRadioButtonComponent } from '@tumaet/ui-angular/radio-button';
import { cloneWith } from 'app/foundation/util/deep-clone.util';
import { MAX_QUIZ_QUESTION_EXPLANATION_LENGTH_THRESHOLD, MAX_QUIZ_QUESTION_LENGTH_THRESHOLD } from 'app/foundation/constants/input.constants';
import { MarkdownEditorHeight, MarkdownEditorMonacoComponent } from 'app/editor/markdown-editor/monaco/markdown-editor-monaco.component';
import { TranslateDirective } from 'app/foundation/language/translate.directive';
import { ArtemisTranslatePipe } from 'app/foundation/pipes/artemis-translate.pipe';
import { QuizQuestionPoolService } from 'app/hyperion/manage/quiz-question-pool/quiz-question-pool.service';
import { PoolOptionEdit, PoolQuestion, PoolQuestionEdit } from 'app/hyperion/manage/quiz-question-pool/quiz-question-pool.types';

const KEY_PREFIX = 'artemisApp.hyperion.quizQuestionPool.edit.';

/**
 * The lengths of the texts without a shared limit that the server accepts for a pool question, so that every pool question can be stored in a
 * quiz. The title and the explanations follow the limits of every quiz question.
 */
const MAX_QUESTION_TEXT_LENGTH = 5000;
const MAX_OPTION_TEXT_LENGTH = 2000;

/** The checks of a generated question whose failure the server names and the editor explains; a check missing here gets a general message. */
const EXPLAINED_DEFECTS = new Set([
    'TYPE_NOT_REQUESTED',
    'BLANK_TEXT',
    'TEXT_TOO_LONG',
    'DANGLING_REFERENCE',
    'OPTIONS_IN_QUESTION_TEXT',
    'UNDELIMITED_MATH',
    'OPTION_COUNT',
    'BLANK_OPTION',
    'DUPLICATE_OPTIONS',
    'BANNED_CONSTRUCTION',
    'CONTAINED_OPTION',
    'CORRECT_COUNT',
    'POSITION_REFERENCE',
]);

/** The body of a refused edit: the server's error key and, for a failed check, the check and the course's range of correct options. */
interface EditRefusal {
    errorKey?: string;
    params?: { defect?: string; minCorrectOptions?: number; maxCorrectOptions?: number };
}

/** A message shown at the form: its translation key and values. */
interface EditError {
    key: string;
    values?: Record<string, number>;
}

/**
 * Edits one pool question the filter accepted in place of the question: its title, its text in the Markdown editor, the text, correctness and
 * explanation of every option, and the question's explanation in the Markdown editor. The question keeps its type: a single-choice question marks one option correct with radio
 * buttons, a multiple-choice question any number with checkboxes, and the server checks the count against the course's range. The editor
 * starts from the question shown when it opens and saves through the server, which runs the checks of a generated question and refuses an
 * edit of a question that changed since it was loaded; a refusal is shown at the form.
 */
@Component({
    selector: 'jhi-quiz-question-pool-item-editor',
    templateUrl: './quiz-question-pool-item-editor.component.html',
    imports: [
        FormsModule,
        TumAetUiButtonDirective,
        TumAetUiCheckboxComponent,
        TumAetUiFormFieldComponent,
        TumAetUiInputDirective,
        MarkdownEditorMonacoComponent,
        TumAetUiMessageComponent,
        TumAetUiRadioButtonComponent,
        TranslateDirective,
        ArtemisTranslatePipe,
    ],
    changeDetection: ChangeDetectionStrategy.OnPush,
})
export class QuizQuestionPoolItemEditorComponent implements OnInit {
    private readonly poolService = inject(QuizQuestionPoolService);
    private readonly destroyRef = inject(DestroyRef);

    readonly courseId = input.required<number>();
    readonly question = input.required<PoolQuestion>();
    /** Emits the question as the server stored it. */
    readonly saved = output<PoolQuestion>();
    readonly cancelled = output<void>();

    /** A quiz question's title must be shorter than the threshold. */
    protected readonly maxTitleLength = MAX_QUIZ_QUESTION_LENGTH_THRESHOLD - 1;
    protected readonly maxQuestionTextLength = MAX_QUESTION_TEXT_LENGTH;
    /** The limit of the question's explanation and of every option's explanation. */
    protected readonly maxExplanationLength = MAX_QUIZ_QUESTION_EXPLANATION_LENGTH_THRESHOLD;
    protected readonly maxOptionTextLength = MAX_OPTION_TEXT_LENGTH;
    protected readonly editorHeight = MarkdownEditorHeight;

    readonly title = signal('');
    readonly questionText = signal('');
    readonly explanation = signal('');
    readonly options = signal<PoolOptionEdit[]>([]);
    readonly saving = signal(false);
    readonly error = signal<EditError | undefined>(undefined);

    /** The Markdown editors of the question text and the explanation, which report an edit only after a short pause in typing. */
    private readonly markdownEditors = viewChildren(MarkdownEditorMonacoComponent);

    /** The question as the editor opened it; saving is offered once the draft differs from it. */
    private readonly initial = signal<PoolQuestionEdit | undefined>(undefined);
    /** The version of the question the editor opened; the server refuses the save when the stored question changed since, also when a refresh shows it meanwhile. */
    private readonly openedVersion = signal(0);

    readonly multipleChoice = computed(() => this.question().questionType === 'multiple-choice');
    /** The prefix of the ids of the editor's controls, unique per question. */
    readonly idPrefix = computed(() => `pool-editor-${this.question().id}`);
    readonly edit = computed<PoolQuestionEdit>(() => ({
        title: this.title(),
        questionText: this.questionText(),
        explanation: this.explanation().trim() ? this.explanation() : undefined,
        options: this.options().map((option) => ({ text: option.text, correct: option.correct, explanation: option.explanation?.trim() ? option.explanation : undefined })),
        version: this.openedVersion(),
    }));
    /** Whether the title, the text and every option have a text; the server checks everything else. */
    readonly complete = computed(() => !!this.title().trim() && !!this.questionText().trim() && this.options().every((option) => !!option.text.trim()));
    readonly changed = computed(() => {
        const initial = this.initial();
        return !!initial && !sameEdit(initial, this.edit());
    });
    /** Whether the question text is longer than the server accepts; the Markdown editor has no limit of its own, so the length is checked here. */
    readonly textTooLong = computed(() => this.questionText().length > MAX_QUESTION_TEXT_LENGTH);
    /** Whether the explanation is longer than the server accepts, checked here for the same reason. */
    readonly explanationTooLong = computed(() => this.explanation().length > MAX_QUIZ_QUESTION_EXPLANATION_LENGTH_THRESHOLD);
    readonly canSave = computed(() => !this.saving() && this.complete() && this.changed() && !this.textTooLong() && !this.explanationTooLong());

    ngOnInit(): void {
        this.openedVersion.set(this.question().version);
        const generated = this.question().question;
        this.title.set(generated?.title ?? '');
        this.questionText.set(generated?.questionText ?? '');
        this.explanation.set(generated?.explanation ?? '');
        this.options.set((generated?.options ?? []).map((option) => ({ text: option.text, correct: option.correct, explanation: option.explanation ?? '' })));
        this.initial.set(this.edit());
    }

    setOptionText(index: number, text: string): void {
        this.updateOption(index, (option) => cloneWith(option, { text }));
    }

    setOptionExplanation(index: number, explanation: string): void {
        this.updateOption(index, (option) => cloneWith(option, { explanation }));
    }

    /** Marks one option correct and every other one wrong, as a single-choice question has exactly one correct option. */
    selectCorrectOption(index: number): void {
        this.options.update((options) => options.map((option, position) => cloneWith(option, { correct: position === index })));
    }

    /** Marks one option of a multiple-choice question correct or wrong. */
    setOptionCorrect(index: number, correct: boolean): void {
        this.updateOption(index, (option) => cloneWith(option, { correct }));
    }

    /** Saves the edit; the server checks it like a generated question and the form shows why it refused it. */
    save(): void {
        // take over what was typed in the Markdown editors within their pause, so that it is checked and saved too
        this.markdownEditors().forEach((editor) => editor.flushPendingTextChange());
        if (!this.canSave()) {
            return;
        }
        this.saving.set(true);
        this.error.set(undefined);
        this.poolService
            .editQuestion(this.courseId(), this.question().id, this.edit())
            .pipe(
                finalize(() => this.saving.set(false)),
                takeUntilDestroyed(this.destroyRef),
            )
            .subscribe({
                next: (updated) => this.saved.emit(updated),
                error: (error: HttpErrorResponse) => this.error.set(this.errorOf(error)),
            });
    }

    cancel(): void {
        this.cancelled.emit();
    }

    private updateOption(index: number, change: (option: PoolOptionEdit) => PoolOptionEdit): void {
        this.options.update((options) => options.map((option, position) => (position === index ? change(option) : option)));
    }

    /** The message for a refused edit: the failed check of a generated question, a question the filter did not accept, a conflict or a failure. */
    private errorOf(error: HttpErrorResponse): EditError {
        const refusal = error.error as EditRefusal | undefined;
        if (error.status === 400 && refusal?.errorKey === 'invalidQuestion') {
            const defect = refusal.params?.defect;
            if (defect === 'CORRECT_COUNT' && !this.multipleChoice()) {
                return { key: KEY_PREFIX + 'defects.CORRECT_COUNT_SINGLE_CHOICE' };
            }
            if (defect && EXPLAINED_DEFECTS.has(defect)) {
                return { key: KEY_PREFIX + 'defects.' + defect, values: { min: refusal.params?.minCorrectOptions ?? 1, max: refusal.params?.maxCorrectOptions ?? 4 } };
            }
            return { key: KEY_PREFIX + 'defects.other' };
        }
        if (error.status === 400 && refusal?.errorKey === 'notAccepted') {
            return { key: KEY_PREFIX + 'errors.notAccepted' };
        }
        if (error.status === 409) {
            return { key: KEY_PREFIX + 'errors.conflict' };
        }
        if (error.status === 404) {
            return { key: KEY_PREFIX + 'errors.notFound' };
        }
        return { key: KEY_PREFIX + 'errors.saveFailed' };
    }
}

/** Whether two edits hold the same title, text, explanation and options. */
function sameEdit(first: PoolQuestionEdit, second: PoolQuestionEdit): boolean {
    return (
        first.title === second.title &&
        first.questionText === second.questionText &&
        first.explanation === second.explanation &&
        first.options.length === second.options.length &&
        first.options.every(
            (option, index) =>
                option.text === second.options[index].text && option.correct === second.options[index].correct && option.explanation === second.options[index].explanation,
        )
    );
}
