import { Directive, effect, inject, input, signal } from '@angular/core';
import { DomSanitizer, SafeHtml } from '@angular/platform-browser';
import { ProblemStatementRenderService } from 'app/exercise/services/problem-statement-render.service';
import { renderMarkdownToHtml } from 'app/foundation/util/markdown-render.util';
import { from, of, switchMap } from 'rxjs';

/** Keeps the existing statement host and scoped exercise stylesheet. Cancel stale renders on every revision and theme change. */
@Directive({
    selector: '[jhiProblemStatement]',
    host: { '[innerHTML]': 'content()' },
})
export class ProblemStatementDirective {
    private readonly renderer = inject(ProblemStatementRenderService);
    private readonly sanitizer = inject(DomSanitizer);
    readonly jhiProblemStatement = input<string>();
    readonly liveExamId = input<number>();
    readonly savedExerciseId = input<number>();
    protected readonly content = signal<SafeHtml>('');

    constructor() {
        effect((onCleanup) => {
            const markdown = this.jhiProblemStatement() ?? '';
            const literal = document.createElement('span');
            literal.textContent = markdown;
            const live = this.liveExamId();
            // Only the wait for the server is long enough to show the source. The local renderer answers almost at once.
            this.content.set(this.renderer.enabled(!!live) ? literal.innerHTML : '');
            if (!markdown) {
                return;
            }
            const saved = this.savedExerciseId();
            const render = this.renderer.render(markdown, undefined, live ? { kind: 'exam', exerciseId: live } : saved ? { kind: 'saved', exerciseId: saved } : undefined);
            const subscription = render.pipe(switchMap((html) => (html !== undefined ? of(html) : from(renderMarkdownToHtml(markdown))))).subscribe({
                next: (html) => {
                    // Both renderers restrict the content with DOMPurify before Angular sees the fragment.
                    this.content.set(this.sanitizer.bypassSecurityTrustHtml(html)); // NOSONAR // nosemgrep
                },
                error: () => this.content.set(literal.innerHTML),
            });
            onCleanup(() => subscription.unsubscribe());
        });
    }
}
