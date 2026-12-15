import { ChangeDetectionStrategy, Component, booleanAttribute, computed, forwardRef, input, output, signal } from '@angular/core';
import { ControlValueAccessor, NG_VALUE_ACCESSOR } from '@angular/forms';

export interface TumAetUiRadioButtonSelectEvent {
    originalEvent: MouseEvent;
    value: unknown;
}

const UNSET = Symbol('tumaet-ui-radio-unset');

/**
 * Native radio control with TUM AET UI styling and Angular forms integration. Render one per option with a shared `name` and bind each
 * with `[(ngModel)]` to the same property: an option is checked while the property equals its `value`. Inside an `NgForm`, the options
 * register one control under that `name`, and removing any option removes the control from the form: keep every option rendered, or
 * bind them with `[ngModelOptions]="{ standalone: true }"`, which leaves the value out of the form. Do not share one `FormControl`
 * between the options, because the other options are not told when one is selected. It renders no label: point a `<label for>` at
 * `inputId`, or set `ariaLabel`.
 */
@Component({
    selector: 'tumaet-ui-radio-button',
    templateUrl: './tumaet-ui-radio-button.component.html',
    styleUrl: './tumaet-ui-radio-button.component.css',
    host: { class: 'tumaet-ui-radio-button' },
    providers: [{ provide: NG_VALUE_ACCESSOR, useExisting: forwardRef(() => TumAetUiRadioButtonComponent), multi: true }],
    changeDetection: ChangeDetectionStrategy.OnPush,
})
export class TumAetUiRadioButtonComponent implements ControlValueAccessor {
    /** Value written to the containing form when this option is selected. */
    readonly value = input<unknown>();
    /** Checked state for a parent that manages the group without Angular forms. When set, it takes precedence over the form value. */
    readonly checked = input<boolean>();

    /** Native radio-group name. Radios belong together when they share a form owner and name. */
    readonly name = input<string>();

    /** ID used to associate a consumer-provided label with the native radio. */
    readonly inputId = input<string>();
    readonly disabled = input(false, { transform: booleanAttribute });

    /** Accessible name used when no associated label is rendered. */
    readonly ariaLabel = input<string>();

    /** Emits the originating click and this option's `value` when the user selects it, even if it was selected already. A value written by the form does not emit. */
    readonly selected = output<TumAetUiRadioButtonSelectEvent>();

    private readonly cvaValue = signal<unknown>(UNSET);
    protected readonly isChecked = computed(() => this.checked() ?? (this.cvaValue() !== UNSET && this.cvaValue() === this.value()));

    private readonly cvaDisabled = signal(false);
    protected readonly isDisabled = computed(() => this.disabled() || this.cvaDisabled());

    protected readonly boxClasses = computed(() => {
        if (this.isDisabled()) {
            return 'tumaet:bg-disabled-background tumaet:border-control-border';
        }
        if (this.isChecked()) {
            return 'tumaet:bg-primary tumaet:border-primary';
        }
        return 'tumaet:bg-control-background tumaet:border-control-border';
    });

    protected readonly iconClasses = computed(() => (this.isDisabled() ? 'tumaet:bg-disabled' : 'tumaet:bg-primary-contrast'));

    private onModelChange: (value: unknown) => void = () => {};
    private onModelTouched: () => void = () => {};

    protected onInputClick(event: MouseEvent): void {
        if (this.isDisabled()) {
            return;
        }
        this.cvaValue.set(this.value());
        this.onModelChange(this.value());
        this.onModelTouched();
        this.selected.emit({ originalEvent: event, value: this.value() });
    }

    protected onBlur(): void {
        this.onModelTouched();
    }

    writeValue(value: unknown): void {
        this.cvaValue.set(value);
    }

    registerOnChange(fn: (value: unknown) => void): void {
        this.onModelChange = fn;
    }

    registerOnTouched(fn: () => void): void {
        this.onModelTouched = fn;
    }

    setDisabledState(isDisabled: boolean): void {
        this.cvaDisabled.set(isDisabled);
    }
}
