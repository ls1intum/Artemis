import {
    ApplicationRef,
    Component,
    ComponentRef,
    DestroyRef,
    ElementRef,
    EnvironmentInjector,
    SecurityContext,
    afterRenderEffect,
    createComponent,
    effect,
    inject,
    input,
    output,
    signal,
} from '@angular/core';
import { DomSanitizer, SafeHtml } from '@angular/platform-browser';
import { PostingContentPart } from 'app/communication/communication.util';
import { PostingContentPartComponent } from 'app/communication/posting-content/posting-content-part/posting-content-part.components';
import { MarkdownRenderService } from 'app/foundation/service/markdown-render.service';
import { isFormulaStyle } from 'app/foundation/util/server-html.util';
import { setInputs } from 'app/foundation/util/set-inputs.util';

// Angular's sanitizer preserves classes, but removes custom data attributes.
const REFERENCE_CLASS_PREFIX = 'posting-reference-';
const REFERENCE_CLASS_PATTERN = /^posting-reference-(\d+)$/;

/** Marks the spot of the reference with this index in the Markdown that {@link PostingMarkdownComponent} renders. */
export function postingReferencePlaceholder(index: number): string {
    // The index is a number the posting computed itself, so no user text enters the markup.
    return ['<span class="', REFERENCE_CLASS_PREFIX, String(index), '"></span>'].join('');
}

/**
 * Renders the Markdown of a posting as one document and mounts each of its references where the Markdown placed it.
 * Lists, quotes and line breaks that surround a reference therefore render as they do in the message editor;
 * rendering the text before and after each reference separately would break them apart.
 */
@Component({
    selector: 'jhi-posting-markdown',
    // A span like the one the posting always rendered in: rendered-content.css keeps its last paragraph inline, so a label such as "(edited)" follows the text.
    template: '<span class="markdown-preview posting-markdown" [innerHTML]="rendered().html"></span>',
})
export class PostingMarkdownComponent {
    private readonly applicationRef = inject(ApplicationRef);
    private readonly environmentInjector = inject(EnvironmentInjector);
    private readonly host = inject<ElementRef<HTMLElement>>(ElementRef);
    private readonly renderer = inject(MarkdownRenderService);
    private readonly sanitizer = inject(DomSanitizer);

    /** Markdown in which every reference is replaced by its {@link postingReferencePlaceholder}. */
    readonly markdown = input.required<string>();
    readonly references = input<PostingContentPart[]>([]);
    readonly userReferenceClicked = output<string>();
    readonly channelReferenceClicked = output<number>();

    // The references travel with the HTML they belong to, so a placeholder never meets the reference of a newer posting content.
    protected readonly rendered = signal<{ html: SafeHtml; references: PostingContentPart[] }>({ html: '', references: [] });

    private readonly allowedHtmlTags = [
        'a',
        'b',
        'br',
        'blockquote',
        'code',
        'del',
        'em',
        'hr',
        'h1',
        'h2',
        'h3',
        'h4',
        'h5',
        'h6',
        'i',
        'ins',
        'li',
        'mark',
        'p',
        'pre',
        'small',
        's',
        'span',
        'strong',
        'sub',
        'sup',
        'ul',
        'ol',
    ];
    private readonly allowedHtmlAttributes = ['href', 'class'];

    private renderGeneration = 0;
    private mountedReferences: ComponentRef<PostingContentPartComponent>[] = [];

    constructor() {
        effect(() => {
            const markdown = this.markdown();
            const references = this.references();
            // An earlier render that is still pending must not overwrite this one.
            const generation = ++this.renderGeneration;
            this.renderer
                .render(markdown, { format: 'LINE_BREAKS', allowedTags: this.allowedHtmlTags, allowedAttributes: this.allowedHtmlAttributes })
                .then((html) => {
                    if (generation === this.renderGeneration) {
                        this.rendered.set({ html: this.sanitizeAgain(html), references });
                    }
                })
                .catch(() => {
                    // The lazy markdown chunk failed to load: show nothing rather than leak an unhandled rejection.
                    if (generation === this.renderGeneration) {
                        this.rendered.set({ html: '', references: [] });
                    }
                });
        });
        // Runs after Angular has written the HTML, which replaced the elements of the previously mounted references.
        afterRenderEffect(() => this.mountReferences(this.rendered().references));
        inject(DestroyRef).onDestroy(() => this.unmountReferences());
    }

    /** Cleans the HTML of the render service a second time with the sanitizer of Angular, because every member of a course can write messages. */
    private sanitizeAgain(html: string): SafeHtml {
        const parser = new DOMParser();
        const document = parser.parseFromString(this.sanitizer.sanitize(SecurityContext.HTML, html) ?? '', 'text/html');
        // Angular removes every style. The formulas of the server need theirs for their size.
        const formulas = '.artemis-math, .artemis-math > img';
        const cleaned = document.querySelectorAll(formulas);
        parser
            .parseFromString(html, 'text/html')
            .querySelectorAll(formulas)
            .forEach((element, index) => {
                if (isFormulaStyle(element)) {
                    cleaned[index]?.setAttribute('style', element.getAttribute('style')!);
                }
            });
        // Only reference markers need a class. User-supplied utility classes could otherwise position a link
        // over the rest of the application, even though its HTML and URL pass both sanitizers.
        document.querySelectorAll<HTMLElement>('[class]').forEach((element) => {
            if (element.tagName !== 'SPAN' || !REFERENCE_CLASS_PATTERN.test(element.className)) {
                element.removeAttribute('class');
            }
        });
        // Reviewed false positive (Sonar S6268): DOMPurify and Angular have cleaned the HTML, and only the fixed styles of formulas were added.
        return this.sanitizer.bypassSecurityTrustHtml(document.body.innerHTML); // NOSONAR // nosemgrep
    }

    private mountReferences(references: PostingContentPart[]): void {
        this.unmountReferences();
        this.host.nativeElement.querySelectorAll<HTMLElement>(`span[class^="${REFERENCE_CLASS_PREFIX}"]`).forEach((placeholder) => {
            const match = REFERENCE_CLASS_PATTERN.exec(placeholder.className);
            if (!match) {
                return;
            }
            const reference = references[Number(match[1])];
            if (!reference) {
                return;
            }
            // A reference inside a link label would nest its anchor in the link and lead off site when clicked, so the link shows its text.
            if (placeholder.closest('a')) {
                placeholder.textContent = reference.referenceStr ?? '';
                return;
            }
            const component = createComponent(PostingContentPartComponent, { environmentInjector: this.environmentInjector, hostElement: placeholder });
            setInputs(component, { postingContentPart: reference });
            component.instance.userReferenceClicked.subscribe((login) => this.userReferenceClicked.emit(login));
            component.instance.channelReferenceClicked.subscribe((channelId) => this.channelReferenceClicked.emit(channelId));
            this.applicationRef.attachView(component.hostView);
            this.mountedReferences.push(component);
        });
    }

    private unmountReferences(): void {
        this.mountedReferences.forEach((component) => {
            // Destroying a dynamic component removes its host. Keep an empty placeholder for a references-only
            // update: Angular does not rewrite innerHTML when the rendered HTML string has not changed.
            const host: HTMLElement = component.location.nativeElement;
            host.replaceWith(host.cloneNode(false));
            component.destroy();
        });
        this.mountedReferences = [];
    }
}
