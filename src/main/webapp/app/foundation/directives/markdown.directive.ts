import { Directive, effect, inject, input, output, signal, untracked } from '@angular/core';
import { DomSanitizer, SafeHtml } from '@angular/platform-browser';
import { type MarkdownFormat, MarkdownRenderService } from 'app/foundation/service/markdown-render.service';
import { RevealedHtml } from 'app/foundation/util/revealed-html.util';

/**
 * Renders Markdown into the host element. The server does the work, see {@link MarkdownRenderService}. Keep the host element with its classes and bind the text to `[jhiMarkdown]`.
 *
 * The service sanitizes the HTML with DOMPurify, so it is marked as trusted and Angular does not strip it again.
 *
 * @example `<div class="markdown-preview" [jhiMarkdown]="exercise.problemStatement"></div>`
 */
@Directive({
    selector: '[jhiMarkdown]',
    host: { '[innerHTML]': 'renderedHtml()' },
})
export class MarkdownDirective {
    private readonly sanitizer = inject(DomSanitizer);
    private readonly renderer = inject(MarkdownRenderService);

    /** The markdown source text to render. */
    readonly jhiMarkdown = input<string>();
    /** The HTML of the text if the server has already sent it, for example for readers who are not signed in. */
    readonly markdownHtml = input<string>();
    /** Restricts the HTML tags kept during sanitization. */
    readonly markdownAllowedTags = input<string[]>();
    /** Restricts the HTML attributes kept during sanitization. */
    readonly markdownAllowedAttributes = input<string[]>();
    /** How to read the text, see {@link MarkdownFormat}. */
    readonly markdownFormat = input<MarkdownFormat>('STANDARD');
    /** For a text that is still being written: how much of it the reader may see, from 0 to 1. The text must be the whole text that has arrived so far. */
    readonly markdownRevealed = input<number>();
    /** Emits after the current markdown input has been converted, allowing layout-dependent consumers to react to the lazy render. */
    readonly markdownRendered = output<void>();

    protected readonly renderedHtml = signal<SafeHtml>('');
    private renderGeneration = 0;
    private renderedText?: string;
    private renderedGeneration = 0;
    private readonly revealed = new RevealedHtml('revealed-tail');

    constructor() {
        effect(() => {
            const text = this.jhiMarkdown();
            const serverHtml = this.markdownHtml();
            const allowedTags = this.markdownAllowedTags();
            const allowedAttributes = this.markdownAllowedAttributes();
            const format = this.markdownFormat();

            // Bump the generation counter first so that an in-flight render from a previous value is discarded even when
            // the content is cleared while that render is still pending.
            const generation = ++this.renderGeneration;
            if (!text) {
                this.renderedText = undefined;
                this.revealed.upTo(0);
                this.renderedHtml.set('');
                this.markdownRendered.emit();
                return;
            }

            const options = { allowedTags, allowedAttributes, format };
            const render = () => this.renderer.render(text, options);
            const htmlPromise = serverHtml ? this.renderer.prepare(serverHtml, options).then((html) => html ?? render()) : render();
            const source = document.createElement('span');
            source.textContent = text;
            const live = untracked(() => this.markdownRevealed() !== undefined);
            // The previous version of a text that is still being written stays visible until the next one is ready.
            if (this.renderedText !== text && !(live && this.renderedText)) {
                // Replaces an earlier text and reserves the space of the new one. The class shows it only if that takes long, so that no raw Markdown flashes up.
                source.className = 'statement-source';
                this.renderedHtml.set(source.outerHTML);
            }
            htmlPromise
                .then((html) => {
                    // Ignore a render whose inputs were superseded before the lazy chunk/conversion resolved.
                    // An older version of a text that is still being written is better than none, because the next version may already be waiting.
                    if (generation === this.renderGeneration || (live && this.jhiMarkdown() && generation > this.renderedGeneration)) {
                        this.renderedText = text;
                        this.renderedGeneration = generation;
                        this.revealed.update(html, text.length);
                        this.show(html);
                    }
                })
                .catch(() => {
                    // Neither the server nor the browser could render the text, for example because the connection is lost. It must stay readable.
                    if (generation === this.renderGeneration) {
                        this.renderedHtml.set(source.innerHTML);
                    }
                });
        });
        effect(() => {
            if (this.markdownRevealed() !== undefined && this.renderedText) {
                untracked(() => this.show(''));
            }
        });
    }

    private show(html: string): void {
        const share = this.markdownRevealed();
        const visible = share === undefined ? html : this.revealed.upTo(share * (this.jhiMarkdown()?.length ?? 0));
        // Reviewed false positive (Sonar S6268): the service sanitizes the rendered HTML with DOMPurify, and revealing it only removes elements.
        this.renderedHtml.set(this.sanitizer.bypassSecurityTrustHtml(visible)); // NOSONAR // nosemgrep
        this.markdownRendered.emit();
    }
}
