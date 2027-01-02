import { HttpContext } from '@angular/common/http';
import {
    ChangeDetectionStrategy,
    Component,
    DestroyRef,
    ElementRef,
    OnInit,
    WritableSignal,
    afterRenderEffect,
    computed,
    inject,
    input,
    output,
    signal,
    viewChild,
} from '@angular/core';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { FormsModule } from '@angular/forms';
import { TumAetUiButtonDirective } from '@tumaet/ui-angular/button';
import { TumAetUiInputDirective } from '@tumaet/ui-angular/input';
import { SKIP_HTTP_ERROR_ALERT } from 'app/core/interceptor/errorhandler.interceptor';
import { TranslateDirective } from 'app/foundation/language/translate.directive';
import { ArtemisTranslatePipe } from 'app/foundation/pipes/artemis-translate.pipe';
import { HyperionExerciseGenerationApi } from 'app/openapi/api/hyperion-exercise-generation-api';

/** Created only when the author requests questions. Closing the interview cancels its request. */
@Component({
    selector: 'jhi-hyperion-brief-interview',
    templateUrl: './hyperion-brief-interview.component.html',
    changeDetection: ChangeDetectionStrategy.OnPush,
    imports: [FormsModule, TumAetUiButtonDirective, TumAetUiInputDirective, TranslateDirective, ArtemisTranslatePipe],
})
export class HyperionBriefInterviewComponent implements OnInit {
    private readonly api = inject(HyperionExerciseGenerationApi);
    private readonly destroyRef = inject(DestroyRef);

    readonly courseId = input.required<number>();
    readonly brief = input.required<string>();
    readonly language = input<string>();
    readonly maximumLength = input.required<number>();
    readonly applied = output<string>();
    readonly dismissed = output<'empty' | 'failed' | undefined>();

    private readonly firstAnswer = viewChild<ElementRef<HTMLTextAreaElement>>('answerInput');
    protected readonly questions = signal<{ question: string; answer: WritableSignal<string>; skipped: WritableSignal<boolean>; examples: boolean }[]>([]);
    protected readonly addition = computed(() =>
        this.questions()
            .filter((item) => !item.skipped() && item.answer().trim())
            .map((item) => {
                const answer = item.answer().trim();
                return item.examples
                    ? answer
                          .split('\n')
                          .filter((line) => line.trim())
                          .map((line) => '@example ' + line.trim())
                          .join('\n')
                    : item.question + '\n' + answer;
            })
            .join('\n\n'),
    );
    private readonly combined = computed(() => this.brief() + '\n\n' + this.addition());
    protected readonly tooLong = computed(() => !!this.addition() && this.combined().length > this.maximumLength());

    constructor() {
        afterRenderEffect(() => this.firstAnswer()?.nativeElement.focus());
    }

    ngOnInit(): void {
        const prompt = this.brief().trim();
        const qualified = 'Programming language: ' + this.language() + '\n' + prompt;
        this.api
            .suggestBriefQuestions(
                this.courseId(),
                { prompt: this.language() && qualified.length <= this.maximumLength() ? qualified : prompt },
                { context: new HttpContext().set(SKIP_HTTP_ERROR_ALERT, true) },
            )
            .pipe(takeUntilDestroyed(this.destroyRef))
            .subscribe({
                next: (questions) => {
                    if (!questions.length) {
                        this.dismissed.emit('empty');
                        return;
                    }
                    this.questions.set(
                        questions.map(({ question, recommendation }) => {
                            const examples = recommendation.startsWith('@example ');
                            const answer = examples ? recommendation.replace(/^@example /gm, '') : recommendation;
                            return { question, answer: signal(answer), skipped: signal(false), examples };
                        }),
                    );
                },
                error: () => this.dismissed.emit('failed'),
            });
    }

    protected apply(): void {
        if (this.addition() && !this.tooLong()) {
            this.applied.emit(this.combined());
        }
    }
}
