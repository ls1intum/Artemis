import { ChangeDetectionStrategy, Component, ViewEncapsulation, effect, inject, input, signal } from '@angular/core';
import DOMPurify from 'dompurify';
import { SafeHtmlPipe } from 'app/foundation/pipes/safe-html.pipe';
import { MarkdownRenderService } from 'app/foundation/service/markdown-render.service';

/** Generated documents cannot load remote media or contain interactive controls. */
const FORBIDDEN_TAGS = ['style', 'form', 'input', 'button', 'select', 'option', 'optgroup', 'textarea', 'label', 'fieldset', 'legend', 'video', 'audio', 'source', 'track'];

/** Uses Artemis markdown rendering and feature-scoped typography, with stricter sanitisation for generated content. */
@Component({
    selector: 'jhi-hyperion-markdown',
    template: `<div class="hyperion-markdown-body" data-slot="prose" [attr.data-density]="density()" [innerHTML]="rendered() | safeHtml"></div>`,
    styleUrl: './hyperion-markdown.component.css',
    encapsulation: ViewEncapsulation.None,
    styles: `
        /* Keep styled descendants inside the document; scrolling preserves access to wide tables and formulas. */
        .hyperion-markdown-body {
            contain: paint;
            overflow: auto;
        }
    `,
    changeDetection: ChangeDetectionStrategy.OnPush,
    host: { '[attr.data-slot]': '"markdown"' },
    imports: [SafeHtmlPipe],
})
export class HyperionMarkdownComponent {
    private readonly renderer = inject(MarkdownRenderService);

    readonly markdown = input<string | undefined>();
    /** `compact` tightens the block spacing for prose inside a docked panel. */
    readonly density = input<'comfortable' | 'compact'>('comfortable');

    protected readonly rendered = signal('');

    constructor() {
        effect((onCleanup) => {
            let current = true;
            onCleanup(() => (current = false));
            void this.renderer.render(this.markdown(), { format: 'NO_HTML' }).then(
                (html) => current && this.rendered.set(withoutMedia(html)),
                () => current && this.rendered.set(''),
            );
        });
    }
}

/** Keep the stricter generated-content policy local. The only images are the formulas that the server has drawn. */
function withoutMedia(html: string): string {
    const body = new DOMParser().parseFromString(DOMPurify.sanitize(html, { FORBID_TAGS: FORBIDDEN_TAGS }), 'text/html').body;
    body.querySelectorAll('img:not(.artemis-math > img)').forEach((image) => image.remove());
    return body.innerHTML;
}
