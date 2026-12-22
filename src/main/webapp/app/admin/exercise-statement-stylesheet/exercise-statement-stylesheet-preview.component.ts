import { ChangeDetectionStrategy, Component, ElementRef, ViewEncapsulation, effect, inject, input } from '@angular/core';
import { TranslateDirective } from 'app/foundation/language/translate.directive';

export type StylesheetPreview = CSSStyleSheet[] | 'invalid' | 'unavailable';

@Component({
    selector: 'jhi-exercise-statement-stylesheet-preview',
    changeDetection: ChangeDetectionStrategy.OnPush,
    encapsulation: ViewEncapsulation.ShadowDom,
    imports: [TranslateDirective],
    template: `
        @if (preview() === 'unavailable') {
            <p role="status" jhiTranslate="artemisApp.exerciseStatementStylesheet.previewUnavailable"></p>
        } @else if (preview() === 'invalid') {
            <p role="status" jhiTranslate="artemisApp.exerciseStatementStylesheet.previewInvalid"></p>
        } @else {
            <article artemis-exercise-statement>
                <h3 jhiTranslate="artemisApp.exerciseStatementStylesheet.sampleTitle"></h3>
                <p jhiTranslate="artemisApp.exerciseStatementStylesheet.sampleTask"></p>
                <div class="exercise-hint" jhiTranslate="artemisApp.exerciseStatementStylesheet.sampleHint"></div>
            </article>
        }
    `,
    styles: `
        :host {
            display: block;
            contain: paint;
            overflow: auto;
            max-block-size: 22rem;
        }
    `,
})
export class ExerciseStatementStylesheetPreviewComponent {
    private readonly host = inject<ElementRef<HTMLElement>>(ElementRef);
    readonly preview = input.required<StylesheetPreview>();

    constructor() {
        effect(() => {
            const preview = this.preview();
            if (preview !== 'unavailable') {
                this.host.nativeElement.shadowRoot!.adoptedStyleSheets = preview === 'invalid' ? [] : preview;
            }
        });
    }
}
