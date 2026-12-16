import { ChangeDetectionStrategy, Component, input } from '@angular/core';

/**
 * Surface that groups related content, with an optional title and subtitle above the projected content. An element marked
 * `tumAetUiCardHeader` goes above the padded body, edge to edge, so it brings its own padding; an element marked `tumAetUiCardFooter`
 * follows the content inside the body.
 */
@Component({
    selector: 'tumaet-ui-card',
    templateUrl: './tumaet-ui-card.component.html',
    host: {
        class: 'tumaet-ui-card tumaet:flex tumaet:flex-col tumaet:rounded-xl tumaet:shadow-sm tumaet:bg-overlay-background tumaet:text-text',
    },
    changeDetection: ChangeDetectionStrategy.OnPush,
})
export class TumAetUiCardComponent {
    /** Title above the content. It is not a heading element; project a heading instead where the card needs a place in the document outline. */
    readonly header = input<string>();

    readonly subheader = input<string>();
}
