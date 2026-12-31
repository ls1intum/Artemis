import { Directive, effect, inject, input, output, signal } from '@angular/core';
import { DomSanitizer, SafeHtml } from '@angular/platform-browser';
import { ProblemStatementRenderService } from 'app/exercise/services/problem-statement-render.service';
import type { MarkdownItPlugin } from 'app/foundation/util/markdown-it.types';
import { renderMarkdownToHtml } from 'app/foundation/util/markdown-render.util';
import { from, of, switchMap, tap } from 'rxjs';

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
    /** Extensions for the case that the browser has to render the statement. The server always renders tasks and diagrams. */
    readonly browserExtensions = input<MarkdownItPlugin[]>([]);
    /** Emits after the browser has rendered the statement with the extensions. */
    readonly renderedByBrowser = output<void>();
    protected readonly content = signal<SafeHtml>('');
    private formatted?: string;

    constructor() {
        effect((onCleanup) => {
            const markdown = this.jhiProblemStatement() ?? '';
            const literal = document.createElement('span');
            literal.className = 'statement-source';
            literal.textContent = markdown;
            const live = this.liveExamId();
            // A new theme keeps the formatted text until the server answers. The class shows the source only if that takes long.
            if (markdown !== this.formatted) {
                this.content.set(this.renderer.enabled(!!live) ? literal.outerHTML : '');
                this.formatted = undefined;
            }
            if (!markdown) {
                return;
            }
            const saved = this.savedExerciseId();
            const render = this.renderer.render(markdown, undefined, live ? { kind: 'exam', exerciseId: live } : saved ? { kind: 'saved', exerciseId: saved } : undefined);
            const extensions = this.browserExtensions();
            const inBrowser = () => from(renderMarkdownToHtml(markdown, extensions)).pipe(tap(() => queueMicrotask(() => this.renderedByBrowser.emit())));
            const subscription = render.pipe(switchMap((html) => (html !== undefined ? of(html) : inBrowser()))).subscribe({
                next: (html) => {
                    // Both renderers restrict the content with DOMPurify before Angular sees the fragment.
                    this.content.set(this.sanitizer.bypassSecurityTrustHtml(html)); // NOSONAR // nosemgrep
                    this.formatted = markdown;
                },
                error: () => this.content.set(literal.innerHTML),
            });
            onCleanup(() => subscription.unsubscribe());
        });
    }
}
