import * as i0 from "@angular/core";
import { TemplateRef } from "@angular/core";
import { ControlValueAccessor } from "@angular/forms";
type TumAetUiSelectButtonOption = unknown;
type TumAetUiSelectButtonSize = 'small' | 'large';
interface NormalizedOption {
  readonly raw: TumAetUiSelectButtonOption;
  readonly value: unknown;
  readonly label: string;
  readonly selected: boolean;
}
/** ControlValueAccessor for choosing one value from a small, persistent option set. */
declare class TumAetUiSelectButtonComponent implements ControlValueAccessor {
  /** Options that yield neither a primitive label nor an item template are omitted. */
  readonly options: import("@angular/core").InputSignal<readonly unknown[]>;
  /** Object property used as the visible option label. */
  readonly optionLabel: import("@angular/core").InputSignal<string | undefined>;
  /** Object property written to the form value; omit it to write the option. */
  readonly optionValue: import("@angular/core").InputSignal<string | undefined>;
  readonly size: import("@angular/core").InputSignal<TumAetUiSelectButtonSize | undefined>;
  /** Allows the selected option to be toggled back to `undefined`. */
  readonly allowEmpty: import("@angular/core").InputSignalWithTransform<boolean, unknown>;
  readonly disabled: import("@angular/core").InputSignalWithTransform<boolean, unknown>;
  /** Optional presentation template; the option remains its implicit context value. */
  readonly itemTemplate: import("@angular/core").InputSignal<TemplateRef<{
    $implicit: TumAetUiSelectButtonOption;
  }> | undefined>;
  /** Emits the selected value, or `undefined` when cleared. */
  readonly changed: import("@angular/core").OutputEmitterRef<unknown>;
  private readonly value;
  private readonly cvaDisabled;
  protected readonly effectiveDisabled: import("@angular/core").Signal<boolean>;
  protected onChange: (value: unknown) => void;
  protected onTouched: () => void;
  protected readonly normalizedOptions: import("@angular/core").Signal<NormalizedOption[]>;
  protected optionClasses(selected: boolean): string;
  protected select(option: NormalizedOption): void;
  writeValue(value: unknown): void;
  registerOnChange(fn: (value: unknown) => void): void;
  registerOnTouched(fn: () => void): void;
  setDisabledState(isDisabled: boolean): void;
  static ɵfac: i0.ɵɵFactoryDeclaration<TumAetUiSelectButtonComponent, never>;
  static ɵcmp: i0.ɵɵComponentDeclaration<TumAetUiSelectButtonComponent, "tumaet-ui-select-button", never, {
    "options": {
      "alias": "options";
      "required": false;
      "isSignal": true;
    };
    "optionLabel": {
      "alias": "optionLabel";
      "required": false;
      "isSignal": true;
    };
    "optionValue": {
      "alias": "optionValue";
      "required": false;
      "isSignal": true;
    };
    "size": {
      "alias": "size";
      "required": false;
      "isSignal": true;
    };
    "allowEmpty": {
      "alias": "allowEmpty";
      "required": false;
      "isSignal": true;
    };
    "disabled": {
      "alias": "disabled";
      "required": false;
      "isSignal": true;
    };
    "itemTemplate": {
      "alias": "itemTemplate";
      "required": false;
      "isSignal": true;
    };
  }, {
    "changed": "changed";
  }, never, never, true, never>;
}
export { TumAetUiSelectButtonOption as n, TumAetUiSelectButtonSize as r, TumAetUiSelectButtonComponent as t };