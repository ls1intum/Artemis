import * as i0 from "@angular/core";
import { ControlValueAccessor } from "@angular/forms";
interface TumAetUiRadioButtonSelectEvent {
  originalEvent: MouseEvent;
  value: unknown;
}
/** Native radio control with TUM AET UI styling and Angular forms integration. */
declare class TumAetUiRadioButtonComponent implements ControlValueAccessor {
  /** Value written to the containing form when this option is selected. */
  readonly value: import("@angular/core").InputSignal<unknown>;
  /** Bind the checked state directly when the parent manages a native radio group. */
  readonly checked: import("@angular/core").InputSignal<boolean | undefined>;
  /** Native radio-group name. Radios belong together when they share a form owner and name. */
  readonly name: import("@angular/core").InputSignal<string | undefined>;
  /** ID used to associate a consumer-provided label with the native radio. */
  readonly inputId: import("@angular/core").InputSignal<string | undefined>;
  readonly disabled: import("@angular/core").InputSignalWithTransform<boolean, unknown>;
  /** Accessible name used when no associated label is rendered. */
  readonly ariaLabel: import("@angular/core").InputSignal<string | undefined>;
  /** Emits the originating click and selected option value. */
  readonly selected: import("@angular/core").OutputEmitterRef<TumAetUiRadioButtonSelectEvent>;
  private readonly cvaValue;
  protected readonly isChecked: import("@angular/core").Signal<boolean>;
  private readonly cvaDisabled;
  protected readonly isDisabled: import("@angular/core").Signal<boolean>;
  protected readonly boxClasses: import("@angular/core").Signal<"tumaet:bg-disabled-background tumaet:border-control-border" | "tumaet:bg-primary tumaet:border-primary" | "tumaet:bg-control-background tumaet:border-control-border">;
  protected readonly iconClasses: import("@angular/core").Signal<"tumaet:bg-disabled" | "tumaet:bg-primary-contrast">;
  private onModelChange;
  private onModelTouched;
  protected onInputClick(event: MouseEvent): void;
  protected onBlur(): void;
  writeValue(value: unknown): void;
  registerOnChange(fn: (value: unknown) => void): void;
  registerOnTouched(fn: () => void): void;
  setDisabledState(isDisabled: boolean): void;
  static ɵfac: i0.ɵɵFactoryDeclaration<TumAetUiRadioButtonComponent, never>;
  static ɵcmp: i0.ɵɵComponentDeclaration<TumAetUiRadioButtonComponent, "tumaet-ui-radio-button", never, {
    "value": {
      "alias": "value";
      "required": false;
      "isSignal": true;
    };
    "checked": {
      "alias": "checked";
      "required": false;
      "isSignal": true;
    };
    "name": {
      "alias": "name";
      "required": false;
      "isSignal": true;
    };
    "inputId": {
      "alias": "inputId";
      "required": false;
      "isSignal": true;
    };
    "disabled": {
      "alias": "disabled";
      "required": false;
      "isSignal": true;
    };
    "ariaLabel": {
      "alias": "ariaLabel";
      "required": false;
      "isSignal": true;
    };
  }, {
    "selected": "selected";
  }, never, never, true, never>;
}
export { TumAetUiRadioButtonSelectEvent as n, TumAetUiRadioButtonComponent as t };