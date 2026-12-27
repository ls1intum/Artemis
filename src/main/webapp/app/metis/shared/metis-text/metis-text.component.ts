import { ChangeDetectionStrategy, Component, input, output } from '@angular/core';
import { MarkdownDirective } from 'app/foundation/directives/markdown.directive';

/** The tags that paragraphs, code and the highlighting of code are rendered with; the sanitizer removes every other one. */
const ALLOWED_TAGS = ['p', 'pre', 'code', 'span'];

/**
 * The text of a question or of an answer, for the student and for the staff: code in backticks is formatted as code, everything else, such as `n*n*2` or `arr[i](j)`, is shown as it was typed.
 *
 * A student writes the answers, and the model writes the questions after reading the student's code. Neither can place an image or a link here, which would
 * send the reader's browser to a server of the author's choice.
 */
@Component({
    selector: 'jhi-metis-text',
    templateUrl: './metis-text.component.html',
    changeDetection: ChangeDetectionStrategy.OnPush,
    imports: [MarkdownDirective],
    host: { class: 'block' },
})
export class MetisTextComponent {
    /** The text as it is stored. */
    readonly text = input.required<string>();
    /** Emits once the current text is on the page; the renderer is loaded lazily. */
    readonly rendered = output<void>();

    protected readonly allowedTags = ALLOWED_TAGS;
}
