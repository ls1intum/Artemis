import {
    ChangeDetectionStrategy,
    Component,
    ElementRef,
    HostAttributeToken,
    booleanAttribute,
    computed,
    forwardRef,
    inject,
    input,
    output,
    signal,
    viewChild,
} from '@angular/core';
import { ControlValueAccessor, NG_VALUE_ACCESSOR } from '@angular/forms';

/**
 * On/off switch on a native checkbox with the `switch` role. It has no `checked` input: bind its state with `ngModel` or a reactive form,
 * and listen to `changed` for user toggles. It renders no label: name it with `ariaLabel`, `ariaLabelledBy` or a `<label for>` that points
 * at `inputId`.
 */
@Component({
    selector: 'tumaet-ui-toggle-switch',
    templateUrl: './tumaet-ui-toggle-switch.component.html',
    styleUrl: './tumaet-ui-toggle-switch.component.css',
    host: {
        class: 'tumaet-ui-toggle-switch',
        '[class]': 'hostClasses()',
        '[attr.data-checked]': 'checked()',
        '[attr.data-disabled]': 'effectiveDisabled() || null',
    },
    providers: [{ provide: NG_VALUE_ACCESSOR, useExisting: forwardRef(() => TumAetUiToggleSwitchComponent), multi: true }],
    changeDetection: ChangeDetectionStrategy.OnPush,
})
export class TumAetUiToggleSwitchComponent implements ControlValueAccessor {
    private readonly hostAriaLabel = inject(new HostAttributeToken('aria-label'), { optional: true });
    private readonly hostAriaLabelledBy = inject(new HostAttributeToken('aria-labelledby'), { optional: true });

    readonly disabled = input(false, { transform: booleanAttribute });

    readonly inputId = input<string>();

    /**
     * Accessible name of the switch. A static `aria-label` attribute on the host is forwarded as well, but a bound one is not, so bind this
     * input for a name that changes, such as a translated one.
     */
    readonly ariaLabel = input<string>();

    /** Ids of the elements that name the switch. Like `ariaLabel`, it falls back to a static `aria-labelledby` attribute on the host. */
    readonly ariaLabelledBy = input<string>();

    /** Emits the new state when the user toggles the switch. A value written by the form does not emit. */
    readonly changed = output<boolean>();

    protected readonly checked = signal(false);
    private readonly nativeInput = viewChild<ElementRef<HTMLInputElement>>('nativeInput');
    private readonly cvaDisabled = signal(false);
    protected readonly effectiveDisabled = computed(() => this.disabled() || this.cvaDisabled());
    protected readonly effectiveAriaLabel = computed(() => this.ariaLabel() ?? this.hostAriaLabel);
    protected readonly effectiveAriaLabelledBy = computed(() => this.ariaLabelledBy() ?? this.hostAriaLabelledBy);

    protected onChange: (value: boolean) => void = () => {};
    protected onTouched: () => void = () => {};

    protected readonly hostClasses = computed(() => {
        const track = this.checked() ? 'tumaet:bg-primary' : 'tumaet:bg-control-border';
        return `${track} ${this.effectiveDisabled() ? 'tumaet:opacity-60' : ''}`.trim();
    });

    protected onInputChange(event: Event): void {
        const next = (event.target as HTMLInputElement).checked;
        this.checked.set(next);
        this.onChange(next);
        this.onTouched();
        this.changed.emit(next);
    }

    protected onInputBlur(): void {
        this.onTouched();
    }

    writeValue(value: boolean): void {
        this.checked.set(!!value);
        // A click changes the native input before a render; writing back the value last rendered would leave the [checked] binding unchanged
        const nativeInput = this.nativeInput()?.nativeElement;
        if (nativeInput) {
            nativeInput.checked = !!value;
        }
    }

    registerOnChange(fn: (value: boolean) => void): void {
        this.onChange = fn;
    }

    registerOnTouched(fn: () => void): void {
        this.onTouched = fn;
    }

    setDisabledState(isDisabled: boolean): void {
        this.cvaDisabled.set(isDisabled);
    }
}
