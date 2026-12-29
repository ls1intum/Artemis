import { Directive, effect, inject, input, output, signal } from '@angular/core';
import { DomSanitizer, SafeHtml } from '@angular/platform-browser';
import { type MarkdownFormat, type MarkdownOptions, MarkdownRenderService } from 'app/foundation/service/markdown-render.service';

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
    /** Renders the text in the browser, see {@link MarkdownOptions}. */
    readonly markdownInBrowser = input<boolean>(false);
    /** Emits after the current markdown input has been converted, allowing layout-dependent consumers to react to the lazy render. */
    readonly markdownRendered = output<void>();

    protected readonly renderedHtml = signal<SafeHtml>('');
    private renderGeneration = 0;
    private renderedText?: string;

    constructor() {
        effect(() => {
            const text = this.jhiMarkdown();
            const serverHtml = this.markdownHtml();
            const allowedTags = this.markdownAllowedTags();
            const allowedAttributes = this.markdownAllowedAttributes();
            const format = this.markdownFormat();
            const inBrowser = this.markdownInBrowser();

            // Bump the generation counter first so that an in-flight render from a previous value is discarded even when
            // the content is cleared while that render is still pending.
            const generation = ++this.renderGeneration;
            if (!text) {
                this.renderedText = undefined;
                this.renderedHtml.set('');
                this.markdownRendered.emit();
                return;
            }

            const options: MarkdownOptions = { allowedTags, allowedAttributes, format, inBrowser };
            const render = () => this.renderer.render(text, options);
            const htmlPromise = serverHtml ? this.renderer.prepare(serverHtml, options).then((html) => html ?? render()) : render();
            const source = document.createElement('span');
            source.textContent = text;
            // The browser needs only a moment, so the previous text stays until the new one is ready.
            if (!inBrowser && this.renderedText !== text) {
                // Replaces an earlier text and reserves the space of the new one. The class shows it only if that takes long, so that no raw Markdown flashes up.
                source.className = 'statement-source';
                this.renderedHtml.set(source.outerHTML);
            }
            htmlPromise
                .then((html) => {
                    // Ignore a render whose inputs were superseded before the lazy chunk/conversion resolved.
                    if (generation === this.renderGeneration) {
                        // Reviewed false positive (Sonar S6268): the service sanitizes the rendered HTML with DOMPurify.
                        this.renderedHtml.set(this.sanitizer.bypassSecurityTrustHtml(html)); // NOSONAR // nosemgrep
                        this.renderedText = text;
                        this.markdownRendered.emit();
                    }
                })
                .catch(() => {
                    // Neither the server nor the browser could render the text, for example because the connection is lost. It must stay readable.
                    if (generation === this.renderGeneration) {
                        this.renderedHtml.set(source.innerHTML);
                    }
                });
        });
    }
}
