import { ChangeDetectionStrategy, Component, booleanAttribute, computed, input, numberAttribute } from '@angular/core';

export type TumAetUiProgressBarSeverity = 'primary' | 'success' | 'warn' | 'danger' | 'info';
export type TumAetUiProgressBarSize = 'small' | 'default';

/**
 * Determinate progress bar, exposed to assistive technology as a `progressbar` from 0 to 100; name it with `ariaLabel`. Projected
 * content replaces the value label inside the filled part.
 */
@Component({
    selector: 'tumaet-ui-progress-bar',
    templateUrl: './tumaet-ui-progress-bar.component.html',
    styleUrl: './tumaet-ui-progress-bar.component.css',
    host: {
        class: 'tumaet-ui-progress-bar tumaet:bg-border',
        role: 'progressbar',
        '[attr.data-size]': 'size()',
        '[attr.aria-valuemin]': '0',
        '[attr.aria-valuemax]': '100',
        '[attr.aria-valuenow]': 'normalizedValue()',
        '[attr.aria-label]': 'ariaLabel()',
    },
    changeDetection: ChangeDetectionStrategy.OnPush,
})
export class TumAetUiProgressBarComponent {
    /** Progress in percent. Values outside 0 to 100 are clamped, and a value that is not a finite number, including `Infinity`, counts as 0. */
    readonly value = input(0, { transform: numberAttribute });

    readonly ariaLabel = input<string>();

    /** Shows the value and `unit` inside the filled part. It is never shown at 0 or in the `small` size, which has no room for it. */
    readonly showValue = input(true, { transform: booleanAttribute });

    /** Track height. `small` is a slim rail for dense contexts such as table cells and has no room for the inline label. */
    readonly size = input<TumAetUiProgressBarSize>('default');

    /** Semantic color of the filled track. */
    readonly severity = input<TumAetUiProgressBarSeverity>('primary');

    /** Text after the value in the label. It changes the label only: the bar and `aria-valuenow` stay on a scale of 0 to 100. */
    readonly unit = input<string>('%');

    protected readonly normalizedValue = computed(() => {
        const value = this.value();
        return Number.isFinite(value) ? Math.max(0, Math.min(100, value)) : 0;
    });
}
