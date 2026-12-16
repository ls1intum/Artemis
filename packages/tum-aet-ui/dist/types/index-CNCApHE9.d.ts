import * as i0 from "@angular/core";
import { ControlValueAccessor } from "@angular/forms";
/** Numeric input with locale grouping, optional affixes, optional decimals and step controls. */
declare class TumAetUiInputNumberComponent implements ControlValueAccessor {
  /** Lower bound applied on blur and stepping. */
  readonly min: import("@angular/core").InputSignal<number | undefined>;
  /** Upper bound applied on blur and stepping. */
  readonly max: import("@angular/core").InputSignal<number | undefined>;
  /** Increment / decrement applied by the stepper buttons and Arrow Up / Down keys. */
  readonly step: import("@angular/core").InputSignalWithTransform<number, unknown>;
  /**
   * Makes a step from a value that is not a multiple of the step land on the next multiple in the direction of travel,
   * like `stepUp` and `stepDown` of a native number input: with a step of `0.5`, `1.3` steps up to `1.5` and down to `1`.
   * By default the step is added to the value as it is, so `1.3` steps up to `1.8`.
   */
  readonly snapToStep: import("@angular/core").InputSignalWithTransform<boolean, unknown>;
  /** Shows increment and decrement controls. */
  readonly showButtons: import("@angular/core").InputSignalWithTransform<boolean, unknown>;
  /** Text displayed before the formatted number. */
  readonly prefix: import("@angular/core").InputSignal<string | undefined>;
  /** Text displayed after the formatted number. */
  readonly suffix: import("@angular/core").InputSignal<string | undefined>;
  readonly placeholder: import("@angular/core").InputSignal<string | undefined>;
  readonly disabled: import("@angular/core").InputSignalWithTransform<boolean, unknown>;
  /** Marks the field invalid without changing its value. */
  readonly invalid: import("@angular/core").InputSignalWithTransform<boolean, unknown>;
  /** Expands the field to the available width. */
  readonly fluid: import("@angular/core").InputSignalWithTransform<boolean, unknown>;
  /** Enables locale-specific digit grouping. */
  readonly useGrouping: import("@angular/core").InputSignalWithTransform<boolean, unknown>;
  /**
   * Maximum fraction digits. `0` (the default) keeps the field integer-only; a positive value lets the user
   * type the locale's decimal separator, and the fraction is truncated — not rounded — to this many digits.
   */
  readonly maxFractionDigits: import("@angular/core").InputSignalWithTransform<number, unknown>;
  /** Locale used for formatting; omit it to use the browser locale. */
  readonly locale: import("@angular/core").InputSignal<string | undefined>;
  /** Additional symbols accepted as decimal separators while typing. */
  readonly acceptedDecimalSeparators: import("@angular/core").InputSignal<readonly string[]>;
  /**
   * `id` of the inner `<input>`, so an external `<label for>` associates. Defaults to the id of an enclosing
   * `tumaet-ui-form-field`, and to a unique per-instance id outside one.
   */
  readonly inputId: import("@angular/core").InputSignal<string | undefined>;
  /** Native input name. */
  readonly name: import("@angular/core").InputSignal<string | undefined>;
  /** Accessible name for the inner `<input>` when there is no visible `<label>`. */
  readonly ariaLabel: import("@angular/core").InputSignal<string | undefined>;
  /** Element `id` values that label the inner `<input>`. */
  readonly ariaLabelledBy: import("@angular/core").InputSignal<string | undefined>;
  /** Element `id` values that describe the inner `<input>`. */
  readonly ariaDescribedBy: import("@angular/core").InputSignal<string | undefined>;
  private readonly inputRef;
  private readonly cvaValue;
  private readonly cvaDisabled;
  protected readonly isDisabled: import("@angular/core").Signal<boolean>;
  protected readonly faChevronUp: import("@fortawesome/fontawesome-svg-core").IconDefinition;
  protected readonly faChevronDown: import("@fortawesome/fontawesome-svg-core").IconDefinition;
  private readonly numberFormatter;
  private readonly localeNumberSyntax;
  private readonly formattedValue;
  protected readonly displayText: import("@angular/core").WritableSignal<string>;
  protected readonly ariaValueNow: import("@angular/core").Signal<number | undefined>;
  protected readonly ariaValueText: import("@angular/core").Signal<string | null>;
  private onModelChange;
  private onModelTouched;
  private format;
  private createLocaleNumberSyntax;
  private stripAffixes;
  private parse;
  /**
   * True while the text holds a fraction the user is still entering that reformatting would swallow — a
   * trailing decimal separator (`12.`) or trailing fraction zeros (`12.50`). The raw text is kept until the
   * entry settles on blur, mirroring the lone-minus-sign guard in {@link onInput}.
   */
  private fractionEntryInProgress;
  private clamp;
  private matchAt;
  private toAsciiDigits;
  private digitCount;
  private caretAfterDigits;
  protected onInput(event: Event): void;
  private steppedValue;
  protected onStep(delta: number): void;
  protected onKeydown(event: KeyboardEvent): void;
  protected onBlurHandler(): void;
  writeValue(value: number | undefined): void;
  registerOnChange(fn: (value: number | undefined) => void): void;
  registerOnTouched(fn: () => void): void;
  setDisabledState(isDisabled: boolean): void;
  static ɵfac: i0.ɵɵFactoryDeclaration<TumAetUiInputNumberComponent, never>;
  static ɵcmp: i0.ɵɵComponentDeclaration<TumAetUiInputNumberComponent, "tumaet-ui-input-number", never, {
    "min": {
      "alias": "min";
      "required": false;
      "isSignal": true;
    };
    "max": {
      "alias": "max";
      "required": false;
      "isSignal": true;
    };
    "step": {
      "alias": "step";
      "required": false;
      "isSignal": true;
    };
    "snapToStep": {
      "alias": "snapToStep";
      "required": false;
      "isSignal": true;
    };
    "showButtons": {
      "alias": "showButtons";
      "required": false;
      "isSignal": true;
    };
    "prefix": {
      "alias": "prefix";
      "required": false;
      "isSignal": true;
    };
    "suffix": {
      "alias": "suffix";
      "required": false;
      "isSignal": true;
    };
    "placeholder": {
      "alias": "placeholder";
      "required": false;
      "isSignal": true;
    };
    "disabled": {
      "alias": "disabled";
      "required": false;
      "isSignal": true;
    };
    "invalid": {
      "alias": "invalid";
      "required": false;
      "isSignal": true;
    };
    "fluid": {
      "alias": "fluid";
      "required": false;
      "isSignal": true;
    };
    "useGrouping": {
      "alias": "useGrouping";
      "required": false;
      "isSignal": true;
    };
    "maxFractionDigits": {
      "alias": "maxFractionDigits";
      "required": false;
      "isSignal": true;
    };
    "locale": {
      "alias": "locale";
      "required": false;
      "isSignal": true;
    };
    "acceptedDecimalSeparators": {
      "alias": "acceptedDecimalSeparators";
      "required": false;
      "isSignal": true;
    };
    "inputId": {
      "alias": "inputId";
      "required": false;
      "isSignal": true;
    };
    "name": {
      "alias": "name";
      "required": false;
      "isSignal": true;
    };
    "ariaLabel": {
      "alias": "ariaLabel";
      "required": false;
      "isSignal": true;
    };
    "ariaLabelledBy": {
      "alias": "ariaLabelledBy";
      "required": false;
      "isSignal": true;
    };
    "ariaDescribedBy": {
      "alias": "ariaDescribedBy";
      "required": false;
      "isSignal": true;
    };
  }, {}, never, never, true, never>;
}
export { TumAetUiInputNumberComponent as t };