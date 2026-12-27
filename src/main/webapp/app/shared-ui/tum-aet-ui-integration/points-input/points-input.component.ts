import { ChangeDetectionStrategy, ChangeDetectorRef, Component, booleanAttribute, computed, effect, forwardRef, inject, input, numberAttribute, signal } from '@angular/core';
import { AbstractControl, ControlValueAccessor, FormsModule, NG_VALIDATORS, NG_VALUE_ACCESSOR, ValidationErrors, Validator } from '@angular/forms';
import { TumAetUiInputNumberComponent } from '@tumaet/ui-angular/input-number';

/** Default fraction digit limit when the form does not validate against a course precision. */
export const POINTS_MAX_FRACTION_DIGITS = 3;

/** Whether a changed points value would require more decimal places than the course allows. */
export function exceedsScorePrecision(value: number, accuracy: number, previousValue?: number): boolean {
    return value !== previousValue && Number(value.toFixed(accuracy)) !== value;
}

/**
 * The input for points, bonus points and credits, so that all of them accept and show a number in the same way:
 * up to {@link POINTS_MAX_FRACTION_DIGITS} fraction digits by default, `.` and `,` as decimal separator in every browser
 * language, and no digit grouping. The bounds are applied when the field is left, like in `tumaet-ui-input-number`,
 * and reported as `min` and `max` errors of the form control as long as they are violated.
 */
@Component({
    selector: 'jhi-points-input',
    templateUrl: './points-input.component.html',
    styleUrl: './points-input.component.css',
    imports: [FormsModule, TumAetUiInputNumberComponent],
    host: {
        '[class.jhi-points-input-fluid]': 'fluid()',
    },
    providers: [
        { provide: NG_VALUE_ACCESSOR, useExisting: forwardRef(() => PointsInputComponent), multi: true },
        { provide: NG_VALIDATORS, useExisting: forwardRef(() => PointsInputComponent), multi: true },
    ],
    changeDetection: ChangeDetectionStrategy.OnPush,
})
export class PointsInputComponent implements ControlValueAccessor, Validator {
    private readonly changeDetector = inject(ChangeDetectorRef);

    /** Lower bound applied when the field is left, and reported as `min` error while it is violated. */
    readonly min = input<number>();
    /** Upper bound applied when the field is left, and reported as `max` error while it is violated. */
    readonly max = input<number>();
    /** Increment of the arrow keys and of the step buttons. */
    readonly step = input(1, { transform: numberAttribute });
    /** Steps a value that is not a multiple of the step to the next multiple in the direction of travel instead of adding the step to it. */
    readonly snapToStep = input(false, { transform: booleanAttribute });
    /** Places the step buttons on both sides of the field, minus before and plus after, instead of stacked at its end. */
    readonly horizontalButtons = input(false, { transform: booleanAttribute });
    /** Accessible name of the increment button; defaults to the TUM AET UI translation "Increase value". */
    readonly incrementLabel = input<string>();
    /** Accessible name of the decrement button; defaults to the TUM AET UI translation "Decrease value". */
    readonly decrementLabel = input<string>();
    readonly showButtons = input(false, { transform: booleanAttribute });
    readonly fluid = input(false, { transform: booleanAttribute });
    readonly invalid = input(false, { transform: booleanAttribute });
    readonly placeholder = input<string>();
    /** `id` of the inner `<input>`, so that an external `<label for>` and the end-to-end tests find it. */
    readonly inputId = input<string>();
    readonly name = input<string>();
    readonly ariaLabel = input<string>();
    readonly ariaLabelledBy = input<string>();
    readonly ariaDescribedBy = input<string>();

    /** Validate a course-specific precision and show the entered digits so authors can correct them. */
    readonly scoreAccuracy = input<number>();
    /** An existing exercise can retain its stored points when it is edited after the course precision changes. */
    readonly previousValue = input<number>();
    /** Fraction digits the field accepts. Without it, the limit is {@link POINTS_MAX_FRACTION_DIGITS}, or 20 when a {@link scoreAccuracy} is validated. Unlike {@link scoreAccuracy} it adds no validator. */
    readonly maxFractionDigits = input<number>();
    // In a course-validated field the author needs to see the offending fraction, including on an imported exercise.
    // Twenty fraction digits preserve the significant digits of ordinary double-precision point values.
    protected readonly effectiveMaxFractionDigits = computed(() => this.maxFractionDigits() ?? (this.scoreAccuracy() === undefined ? POINTS_MAX_FRACTION_DIGITS : 20));
    protected readonly acceptedDecimalSeparators = ['.', ','];
    protected readonly value = signal<number | undefined>(undefined);
    protected readonly isDisabled = signal(false);

    private onModelChange: (value: number | undefined) => void = () => {};
    private onModelTouched: () => void = () => {};

    private onValidatorChange = () => {};

    constructor() {
        effect(() => {
            this.scoreAccuracy();
            this.previousValue();
            this.onValidatorChange();
            this.changeDetector.markForCheck();
        });
    }

    registerOnValidatorChange(fn: () => void): void {
        this.onValidatorChange = fn;
    }

    protected onValueChange(value: number | undefined): void {
        this.value.set(value);
        this.onModelChange(value);
    }

    protected onFocusOut(): void {
        this.onModelTouched();
    }

    writeValue(value: number | undefined | null): void {
        this.value.set(value ?? undefined);
    }

    registerOnChange(fn: (value: number | undefined) => void): void {
        this.onModelChange = fn;
    }

    registerOnTouched(fn: () => void): void {
        this.onModelTouched = fn;
    }

    setDisabledState(isDisabled: boolean): void {
        this.isDisabled.set(isDisabled);
    }

    validate(control: AbstractControl): ValidationErrors | null {
        const actual = control.value;
        if (typeof actual !== 'number' || Number.isNaN(actual)) {
            return null;
        }
        const min = this.min();
        if (min !== undefined && actual < min) {
            return { min: { min, actual } };
        }
        const max = this.max();
        if (max !== undefined && actual > max) {
            return { max: { max, actual } };
        }
        const accuracy = this.scoreAccuracy();
        if (accuracy !== undefined && exceedsScorePrecision(actual, accuracy, this.previousValue())) {
            return { scorePrecision: { accuracy } };
        }
        return null;
    }
}
