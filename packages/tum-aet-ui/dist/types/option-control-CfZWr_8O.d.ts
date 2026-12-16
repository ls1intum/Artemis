import * as i0 from "@angular/core";
/** Common option and value semantics for single-value and multi-value listbox controls. */
declare abstract class OptionControl {
  readonly options: import("@angular/core").InputSignal<readonly unknown[]>;
  /** Property name used as the visible label for object options. */
  readonly optionLabel: import("@angular/core").InputSignal<string | undefined>;
  /** Property name written to the form value; omit it to write the option itself. */
  readonly optionValue: import("@angular/core").InputSignal<string | undefined>;
  readonly placeholder: import("@angular/core").InputSignal<string | undefined>;
  readonly disabled: import("@angular/core").InputSignalWithTransform<boolean, unknown>;
  /** Reports the control as required to assistive technology. Validation stays with the form control. */
  readonly required: import("@angular/core").InputSignalWithTransform<boolean, unknown>;
  protected label(option: unknown): string;
  protected resolveValue(option: unknown): unknown;
  protected toText(value: unknown): string;
  private propertyValue;
  static ɵfac: i0.ɵɵFactoryDeclaration<OptionControl, never>;
  static ɵdir: i0.ɵɵDirectiveDeclaration<OptionControl, never, never, {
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
    "required": {
      "alias": "required";
      "required": false;
      "isSignal": true;
    };
  }, {}, never, never, true, never>;
}
export { OptionControl as t };