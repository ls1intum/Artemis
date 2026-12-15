import { Directive, booleanAttribute, input } from '@angular/core';

/**
 * An unnamed chart is decorative; a label or visible heading makes its SVG available to assistive technology. A named chart is an
 * image, unless its data points are buttons: the children of an image are presentational, so an interactive chart is a group instead.
 */
@Directive({
    selector: 'svg[tumAetUiChartCanvas]',
    host: {
        class: 'tumaet-ui-chart-canvas',
        '[attr.role]': 'interactive() ? "group" : "img"',
        '[attr.aria-label]': 'ariaLabel()',
        '[attr.aria-labelledby]': 'ariaLabelledBy()',
        '[attr.aria-hidden]': 'ariaLabel() || ariaLabelledBy() ? undefined : true',
    },
})
export class TumAetUiChartCanvasDirective {
    readonly ariaLabel = input<string>();
    readonly ariaLabelledBy = input<string>();
    /** The chart draws its data points as buttons. */
    readonly interactive = input(false, { transform: booleanAttribute });
}
