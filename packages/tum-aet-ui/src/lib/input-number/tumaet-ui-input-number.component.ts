import { ChangeDetectionStrategy, Component, ElementRef, booleanAttribute, computed, forwardRef, input, linkedSignal, numberAttribute, signal, viewChild } from '@angular/core';
import { NgTemplateOutlet } from '@angular/common';
import { ControlValueAccessor, NG_VALUE_ACCESSOR } from '@angular/forms';
import { FaIconComponent } from '@fortawesome/angular-fontawesome';
import { faChevronDown, faChevronUp, faMinus, faPlus } from '@fortawesome/free-solid-svg-icons';
import { TumAetUiTranslatePipe } from '../i18n/tumaet-ui-translate.pipe';
import { TumAetUiInputDirective } from '../input/tumaet-ui-input.directive';

interface LocaleNumberSyntax {
    digitBySymbol: ReadonlyMap<string, string>;
    digitSymbols: readonly string[];
    groupSeparators: readonly string[];
    decimalSeparators: readonly string[];
    minusSigns: readonly string[];
}

/**
 * Numeric input with locale grouping, optional affixes, optional decimals and step controls. It is a form control without a value input:
 * bind it with `ngModel` or a reactive form. The value is a `number`, or `undefined` while the field is empty.
 */
@Component({
    selector: 'tumaet-ui-input-number',
    templateUrl: './tumaet-ui-input-number.component.html',
    styleUrl: './tumaet-ui-input-number.component.css',
    imports: [TumAetUiInputDirective, FaIconComponent, NgTemplateOutlet, TumAetUiTranslatePipe],
    host: {
        class: 'tumaet-ui-input-number',
        '[class.tumaet-ui-input-number-fluid]': 'fluid()',
        '[class.tumaet-ui-input-number-buttons]': 'showButtons()',
        '[class.tumaet-ui-input-number-horizontal]': 'horizontalButtons() && showButtons()',
    },
    providers: [{ provide: NG_VALUE_ACCESSOR, useExisting: forwardRef(() => TumAetUiInputNumberComponent), multi: true }],
    changeDetection: ChangeDetectionStrategy.OnPush,
})
export class TumAetUiInputNumberComponent implements ControlValueAccessor {
    /** Lower bound applied on blur and stepping. */
    readonly min = input<number>();
    /** Upper bound applied on blur and stepping. */
    readonly max = input<number>();
    /** Increment / decrement applied by the stepper buttons and Arrow Up / Down keys. */
    readonly step = input(1, { transform: numberAttribute });
    /**
     * Makes a step from a value that is not a multiple of the step land on the next multiple in the direction of travel,
     * like `stepUp` and `stepDown` of a native number input: with a step of `0.5`, `1.3` steps up to `1.5` and down to `1`.
     * By default the step is added to the value as it is, so `1.3` steps up to `1.8`.
     */
    readonly snapToStep = input(false, { transform: booleanAttribute });
    /**
     * Shows increment and decrement controls. Stacked at the end of the field, they serve the pointer only: they take no focus and are hidden
     * from assistive technology, which steps with Arrow Up and Down. `horizontalButtons` makes them focusable buttons.
     */
    readonly showButtons = input(false, { transform: booleanAttribute });
    /** Places the controls on both sides of the field, minus before and plus after, instead of stacked at its end. */
    readonly horizontalButtons = input(false, { transform: booleanAttribute });
    /** Accessible name of the increment control; defaults to the package's translated "Increase value". */
    readonly incrementLabel = input<string>();
    /** Accessible name of the decrement control; defaults to the package's translated "Decrease value". */
    readonly decrementLabel = input<string>();
    /** Text displayed before the formatted number. */
    readonly prefix = input<string>();
    /** Text displayed after the formatted number. */
    readonly suffix = input<string>();
    readonly placeholder = input<string>();
    readonly disabled = input(false, { transform: booleanAttribute });
    /** Marks the field invalid without changing its value. */
    readonly invalid = input(false, { transform: booleanAttribute });
    /** Expands the field to the available width. */
    readonly fluid = input(false, { transform: booleanAttribute });
    /** Enables locale-specific digit grouping. */
    readonly useGrouping = input(true, { transform: booleanAttribute });
    /**
     * Maximum fraction digits. `0` (the default) keeps the field integer-only; a positive value lets the user
     * type the locale's decimal separator, and the fraction is truncated — not rounded — to this many digits.
     */
    readonly maxFractionDigits = input(0, { transform: numberAttribute });
    /** Locale used for formatting; omit it to use the browser locale. */
    readonly locale = input<string>();
    /**
     * Additional symbols accepted as decimal separators while typing, e.g. `['.', ',']`; they take effect only with a positive
     * `maxFractionDigits`. Turn off `useGrouping` when a symbol is also the locale's group separator, or a grouped number is read as a fraction.
     */
    readonly acceptedDecimalSeparators = input<readonly string[]>([]);
    /**
     * `id` of the inner `<input>`, so an external `<label for>` associates. Defaults to the id of an enclosing
     * `tumaet-ui-form-field`, and to a unique per-instance id outside one.
     */
    readonly inputId = input<string>();
    /** Native input name. */
    readonly name = input<string>();
    /** Accessible name for the inner `<input>` when there is no visible `<label>`. */
    readonly ariaLabel = input<string>();
    /** Element `id` values that label the inner `<input>`. */
    readonly ariaLabelledBy = input<string>();
    /** Element `id` values that describe the inner `<input>`. */
    readonly ariaDescribedBy = input<string>();
    private readonly inputRef = viewChild.required<ElementRef<HTMLInputElement>>('inputEl');
    private readonly cvaValue = signal<number | undefined>(undefined);
    private readonly cvaDisabled = signal(false);
    protected readonly isDisabled = computed(() => this.disabled() || this.cvaDisabled());

    protected readonly faChevronUp = faChevronUp;
    protected readonly faChevronDown = faChevronDown;
    protected readonly faMinus = faMinus;
    protected readonly faPlus = faPlus;

    private readonly numberFormatter = computed(() => new Intl.NumberFormat(this.locale(), { useGrouping: this.useGrouping(), maximumFractionDigits: this.maxFractionDigits() }));
    private readonly localeNumberSyntax = computed(() => this.createLocaleNumberSyntax());
    private readonly formattedValue = computed(() => this.format(this.cvaValue()));
    protected readonly displayText = linkedSignal(() => this.formattedValue());
    protected readonly ariaValueNow = computed(() => this.cvaValue());
    protected readonly ariaValueText = computed(() => this.formattedValue() || null);

    private onModelChange: (value: number | undefined) => void = () => {};
    private onModelTouched: () => void = () => {};

    private format(value: number | undefined): string {
        if (value === undefined || value === null || Number.isNaN(value)) {
            return '';
        }
        const formatted = this.numberFormatter().format(value);
        return `${this.prefix() ?? ''}${formatted}${this.suffix() ?? ''}`;
    }

    private createLocaleNumberSyntax(): LocaleNumberSyntax {
        const formatter = new Intl.NumberFormat(this.locale(), { useGrouping: true, maximumFractionDigits: 0 });
        const digitBySymbol = new Map<string, string>();
        for (let digit = 0; digit <= 9; digit++) {
            const localizedDigit = formatter
                .formatToParts(digit)
                .filter((part) => part.type === 'integer')
                .map((part) => part.value)
                .join('');
            const asciiDigit = String(digit);
            digitBySymbol.set(asciiDigit, asciiDigit);
            digitBySymbol.set(localizedDigit, asciiDigit);
        }
        const digitSymbols = [...digitBySymbol.keys()].sort((left, right) => right.length - left.length);
        const groupSeparators = [
            ...new Set(
                formatter
                    .formatToParts(123456789)
                    .filter((part) => part.type === 'group')
                    .map((part) => part.value),
            ),
        ].sort((left, right) => right.length - left.length);
        const minusSigns = [
            ...new Set([
                '-',
                ...formatter
                    .formatToParts(-1)
                    .filter((part) => part.type === 'minusSign')
                    .map((part) => part.value),
            ]),
        ].sort((left, right) => right.length - left.length);
        // By default only the locale's own decimal symbol counts. Consumers can opt into alternatives for
        // fields that deliberately do not support digit grouping and therefore have no separator ambiguity.
        const decimalSeparators = [
            ...new Set([
                ...new Intl.NumberFormat(this.locale(), { minimumFractionDigits: 1 })
                    .formatToParts(1.1)
                    .filter((part) => part.type === 'decimal')
                    .map((part) => part.value),
                ...this.acceptedDecimalSeparators(),
            ]),
        ].sort((left, right) => right.length - left.length);
        return { digitBySymbol, digitSymbols, groupSeparators, decimalSeparators, minusSigns };
    }

    private stripAffixes(text: string): string {
        let body = text;
        const prefix = this.prefix();
        const suffix = this.suffix();
        if (prefix && body.startsWith(prefix)) {
            body = body.slice(prefix.length);
        }
        if (suffix && body.endsWith(suffix)) {
            body = body.slice(0, body.length - suffix.length);
        }
        return body;
    }

    private parse(text: string): number | undefined {
        const body = this.stripAffixes(text);
        const syntax = this.localeNumberSyntax();
        const maxFractionDigits = this.maxFractionDigits();
        let integerDigits = '';
        let fractionDigits = '';
        let negative = false;
        let inFraction = false;
        for (let index = 0; index < body.length;) {
            const digit = this.matchAt(body, index, syntax.digitSymbols);
            if (digit) {
                if (inFraction) {
                    // Truncate rather than round: the user is still typing, and rounding here would fight the caret.
                    if (fractionDigits.length < maxFractionDigits) {
                        fractionDigits += syntax.digitBySymbol.get(digit)!;
                    }
                } else {
                    integerDigits += syntax.digitBySymbol.get(digit)!;
                }
                index += digit.length;
                continue;
            }
            const minusSign = this.matchAt(body, index, syntax.minusSigns);
            if (minusSign) {
                negative ||= integerDigits.length === 0;
                index += minusSign.length;
                continue;
            }
            if (maxFractionDigits > 0 && !inFraction) {
                const decimalSeparator = this.matchAt(body, index, syntax.decimalSeparators);
                if (decimalSeparator) {
                    inFraction = true;
                    index += decimalSeparator.length;
                    continue;
                }
            }
            const groupSeparator = this.matchAt(body, index, syntax.groupSeparators);
            index += groupSeparator?.length ?? (body.codePointAt(index)! > 0xffff ? 2 : 1);
        }
        if (integerDigits === '' && fractionDigits === '') {
            return undefined;
        }
        // Always assembled with an ASCII `.`, which is what Number.parseFloat understands regardless of locale.
        const parsed = Number.parseFloat(`${negative ? '-' : ''}${integerDigits || '0'}.${fractionDigits || '0'}`);
        return Number.isNaN(parsed) ? undefined : parsed;
    }

    /**
     * True while the text holds a fraction the user is still entering that reformatting would swallow — a
     * trailing decimal separator (`12.`) or trailing fraction zeros (`12.50`). The raw text is kept until the
     * entry settles on blur, mirroring the lone-minus-sign guard in {@link onInput}.
     */
    private fractionEntryInProgress(text: string): boolean {
        if (this.maxFractionDigits() === 0) {
            return false;
        }
        const body = this.stripAffixes(text);
        const syntax = this.localeNumberSyntax();
        for (let index = 0; index < body.length;) {
            const decimalSeparator = this.matchAt(body, index, syntax.decimalSeparators);
            if (decimalSeparator) {
                // Compared as ASCII so locales with their own digit symbols are handled like any other.
                const fraction = this.toAsciiDigits(body.slice(index + decimalSeparator.length));
                return fraction === '' || fraction.endsWith('0');
            }
            index += body.codePointAt(index)! > 0xffff ? 2 : 1;
        }
        return false;
    }

    private clamp(value: number): number {
        const min = this.min();
        const max = this.max();
        let clamped = value;
        if (min !== undefined && clamped < min) {
            clamped = min;
        }
        if (max !== undefined && clamped > max) {
            clamped = max;
        }
        return clamped;
    }

    private matchAt(text: string, index: number, candidates: readonly string[]): string | undefined {
        return candidates.find((candidate) => candidate.length > 0 && text.startsWith(candidate, index));
    }

    private toAsciiDigits(text: string): string {
        const syntax = this.localeNumberSyntax();
        let digits = '';
        for (let index = 0; index < text.length;) {
            const digit = this.matchAt(text, index, syntax.digitSymbols);
            if (digit) {
                digits += syntax.digitBySymbol.get(digit)!;
                index += digit.length;
                continue;
            }
            index += text.codePointAt(index)! > 0xffff ? 2 : 1;
        }
        return digits;
    }

    private digitCount(text: string): number {
        const digitSymbols = this.localeNumberSyntax().digitSymbols;
        let count = 0;
        for (let index = 0; index < text.length;) {
            const digit = this.matchAt(text, index, digitSymbols);
            if (digit) {
                count++;
                index += digit.length;
                continue;
            }
            index += text.codePointAt(index)! > 0xffff ? 2 : 1;
        }
        return count;
    }

    private caretAfterDigits(text: string, digitCount: number): number {
        const start = (this.prefix() ?? '').length;
        if (digitCount <= 0) {
            return start;
        }
        const end = text.length - (this.suffix() ?? '').length;
        const digitSymbols = this.localeNumberSyntax().digitSymbols;
        let seen = 0;
        for (let index = start; index < end;) {
            const digit = this.matchAt(text, index, digitSymbols);
            if (digit) {
                seen++;
                if (seen === digitCount) {
                    return index + digit.length;
                }
            }
            index += digit?.length ?? (text.codePointAt(index)! > 0xffff ? 2 : 1);
        }
        return end;
    }

    protected onInput(event: Event): void {
        const el = event.target as HTMLInputElement;
        const caret = el.selectionStart ?? el.value.length;
        const prefixLength = (this.prefix() ?? '').length;
        const digitsBeforeCaret = this.digitCount(el.value.slice(prefixLength, caret));
        const parsed = this.parse(el.value);
        this.cvaValue.set(parsed);
        this.onModelChange(parsed);
        const syntax = this.localeNumberSyntax();
        if (parsed === undefined && syntax.minusSigns.some((minusSign) => el.value.includes(minusSign)) && this.digitCount(el.value) === 0) {
            this.displayText.set(el.value);
            return;
        }
        if (this.fractionEntryInProgress(el.value)) {
            this.displayText.set(el.value);
            return;
        }
        const formatted = this.format(parsed);
        this.displayText.set(formatted);
        el.value = formatted;
        const nextCaret = this.caretAfterDigits(formatted, digitsBeforeCaret);
        el.setSelectionRange(nextCaret, nextCaret);
    }

    private steppedValue(base: number, delta: number): number {
        const step = Math.abs(delta);
        if (!this.snapToStep() || step === 0) {
            return base + delta;
        }
        const gridPosition = base / step;
        if (Math.abs(gridPosition - Math.round(gridPosition)) < 1e-9) {
            return base + delta;
        }
        return (delta > 0 ? Math.ceil(gridPosition) : Math.floor(gridPosition)) * step;
    }

    protected onStep(delta: number): void {
        if (this.isDisabled()) {
            return;
        }
        const base = this.cvaValue() ?? 0;
        // Round to the field's precision so a fractional step does not leak binary float error into the model
        // (0.2 + 0.1 is 0.30000000000000004). Harmless in integer mode, where the step is a whole number.
        const stepped = Number(this.steppedValue(base, delta).toFixed(this.maxFractionDigits()));
        const next = this.clamp(stepped);
        this.cvaValue.set(next);
        this.displayText.set(this.format(next));
        this.onModelChange(next);
        this.inputRef().nativeElement.focus();
    }

    protected onKeydown(event: KeyboardEvent): void {
        if (event.key === 'ArrowUp') {
            event.preventDefault();
            this.onStep(this.step());
        } else if (event.key === 'ArrowDown') {
            event.preventDefault();
            this.onStep(-this.step());
        }
    }

    protected onBlurHandler(): void {
        const value = this.cvaValue();
        if (value !== undefined) {
            const clamped = this.clamp(value);
            if (clamped !== value) {
                this.cvaValue.set(clamped);
                this.onModelChange(clamped);
            }
        }
        this.displayText.set(this.format(this.cvaValue()));
        this.onModelTouched();
    }

    writeValue(value: number | undefined): void {
        this.cvaValue.set(value ?? undefined);
    }

    registerOnChange(fn: (value: number | undefined) => void): void {
        this.onModelChange = fn;
    }

    registerOnTouched(fn: () => void): void {
        this.onModelTouched = fn;
    }

    setDisabledState(isDisabled: boolean): void {
        this.cvaDisabled.set(isDisabled);
    }
}
