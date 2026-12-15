import { ChangeDetectionStrategy, Component, booleanAttribute, computed, input } from '@angular/core';
import { TumAetUiButtonSeverity, TumAetUiButtonSize, TumAetUiButtonVariant, tumAetUiButtonClasses } from './tumaet-ui-button.variants';

/**
 * The `tumAetUiButton` attribute gives a native `<button>` or `<a>` the kit's button styles, for a link that looks like a button or when
 * other attributes or directives must sit on the native element. It takes the same `severity`, `variant`, `size` and `rounded` as
 * `tumaet-ui-button`, without its icon and loading state. It keeps the native `type`, so a button in a form that must not submit it
 * needs `type="button"`.
 */
@Component({
    selector: 'a[tumAetUiButton], button[tumAetUiButton]',
    template: '<ng-content />',
    host: {
        '[class]': 'hostClasses()',
    },
    changeDetection: ChangeDetectionStrategy.OnPush,
})
export class TumAetUiButtonDirective {
    readonly severity = input<TumAetUiButtonSeverity>('primary');
    readonly size = input<TumAetUiButtonSize>('default');

    readonly variant = input<TumAetUiButtonVariant>('solid');
    /** Fully rounded presentation, e.g. for icon-only native buttons and links; matches `tumaet-ui-button [rounded]`. */
    readonly rounded = input(false, { transform: booleanAttribute });

    protected readonly hostClasses = computed(() => {
        const classes = tumAetUiButtonClasses({ severity: this.severity(), size: this.size(), variant: this.variant() });
        return this.rounded() ? `${classes} tumaet-ui-btn-rounded` : classes;
    });
}
