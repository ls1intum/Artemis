import { ChangeDetectionStrategy, Component, input, output } from '@angular/core';
import { MarkdownDirective } from 'app/foundation/directives/markdown.directive';
import type { MarkdownItPlugin } from 'app/foundation/util/markdown-it.types';

/** The tags that paragraphs, code and the highlighting of code are rendered with; the sanitizer removes every other one. */
const ALLOWED_TAGS = ['p', 'pre', 'code', 'span'];

/**
 * Reduces Markdown to paragraphs, code in backticks and fenced code blocks; every other character stays as it was typed. These texts are about code, in which
 * Markdown would read `i<n and j>0` as HTML, `n*n*2` as emphasis, `arr[i](j)` as a link and `$$a + $$b` as a formula, and would drop the characters it took
 * for markup.
 */
const onlyParagraphsAndCode: MarkdownItPlugin = (markdownIt) => {
    const parse = markdownIt.parse.bind(markdownIt);
    // The other plugins of the renderer add their rules after this one, so the rules are chosen when a text is parsed
    markdownIt.parse = (source, environment) => {
        markdownIt.core.ruler.enableOnly(['normalize', 'block', 'inline', 'text_join']);
        markdownIt.block.ruler.enableOnly(['fence', 'paragraph']);
        markdownIt.inline.ruler.enableOnly(['text', 'backticks']);
        return parse(source, environment);
    };
};

/**
 * The text of a question or of an answer, for the student and for the staff: code in backticks is formatted as code, everything else is shown as it was typed.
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
    protected readonly extensions = [onlyParagraphsAndCode];
}
