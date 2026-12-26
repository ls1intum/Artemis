import { ChangeDetectionStrategy, Component, computed, input } from '@angular/core';

/** The opacity of a slice without any use: faint, but there, so the strip keeps its length and an unused day reads as a gap. */
const EMPTY_OPACITY = 0.12;

/** The opacity of the quietest slice with use, so that one call is never mistaken for none. */
const MIN_OPACITY = 0.35;

/**
 * One small cell per slice of the window, darker the more was used, for the row of a table: when the feature was used, not
 * how much.
 *
 * A line would suggest that the shape is comparable between rows. It is not, because every row is scaled to its own busiest
 * slice, and a feature that went from three to five calls would look as dramatic as one that went from three thousand to five
 * thousand. A strip says only what holds for every row: whether use came every day, in bursts, or only recently. The number
 * next to it says how much.
 */
@Component({
    selector: 'jhi-feature-usage-activity-strip',
    changeDetection: ChangeDetectionStrategy.OnPush,
    host: { class: 'inline-flex gap-px align-middle', role: 'img', '[attr.aria-label]': 'label()' },
    template: `
        @for (opacity of cells(); track $index) {
            <span class="block h-4 w-1 rounded-xs bg-primary" [style.opacity]="opacity" aria-hidden="true"></span>
        }
    `,
})
export class FeatureUsageActivityStripComponent {
    /** One value per slice of the window, oldest first. */
    readonly values = input.required<number[]>();
    /** The text alternative, which states what the strip shows because the shading alone is not available to everyone. */
    readonly label = input<string>('');

    protected readonly cells = computed(() => {
        const max = Math.max(1, ...this.values());
        return this.values().map((value) => (value > 0 ? MIN_OPACITY + (1 - MIN_OPACITY) * (value / max) : EMPTY_OPACITY));
    });
}
