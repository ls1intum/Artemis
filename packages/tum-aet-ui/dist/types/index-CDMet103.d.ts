import * as i0 from "@angular/core";
import { ControlValueAccessor } from "@angular/forms";
declare class TumAetUiToggleSwitchComponent implements ControlValueAccessor {
  private readonly hostAriaLabel;
  private readonly hostAriaLabelledBy;
  readonly disabled: import("@angular/core").InputSignalWithTransform<boolean, unknown>;
  readonly inputId: import("@angular/core").InputSignal<string | undefined>;
  readonly ariaLabel: import("@angular/core").InputSignal<string | undefined>;
  readonly ariaLabelledBy: import("@angular/core").InputSignal<string | undefined>;
  readonly changed: import("@angular/core").OutputEmitterRef<boolean>;
  protected readonly checked: import("@angular/core").WritableSignal<boolean>;
  private readonly nativeInput;
  private readonly cvaDisabled;
  protected readonly effectiveDisabled: import("@angular/core").Signal<boolean>;
  protected readonly effectiveAriaLabel: import("@angular/core").Signal<string | null>;
  protected readonly effectiveAriaLabelledBy: import("@angular/core").Signal<string | null>;
  protected onChange: (value: boolean) => void;
  protected onTouched: () => void;
  protected readonly hostClasses: import("@angular/core").Signal<string>;
  protected onInputChange(event: Event): void;
  protected onInputBlur(): void;
  writeValue(value: boolean): void;
  registerOnChange(fn: (value: boolean) => void): void;
  registerOnTouched(fn: () => void): void;
  setDisabledState(isDisabled: boolean): void;
  static ɵfac: i0.ɵɵFactoryDeclaration<TumAetUiToggleSwitchComponent, never>;
  static ɵcmp: i0.ɵɵComponentDeclaration<TumAetUiToggleSwitchComponent, "tumaet-ui-toggle-switch", never, {
    "disabled": {
      "alias": "disabled";
      "required": false;
      "isSignal": true;
    };
    "inputId": {
      "alias": "inputId";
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
  }, {
    "changed": "changed";
  }, never, never, true, never>;
}
export { TumAetUiToggleSwitchComponent as t };