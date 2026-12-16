import * as i0 from "@angular/core";
import { ControlValueAccessor } from "@angular/forms";
interface TumAetUiCheckboxChangeEvent {
  originalEvent: Event;
  checked: boolean;
}
declare class TumAetUiCheckboxComponent implements ControlValueAccessor {
  readonly disabled: import("@angular/core").InputSignalWithTransform<boolean, unknown>;
  readonly inputId: import("@angular/core").InputSignal<string | undefined>;
  readonly name: import("@angular/core").InputSignal<string | undefined>;
  readonly ariaLabel: import("@angular/core").InputSignal<string | undefined>;
  /** Id of the element that describes the checkbox, e.g. a hint below it. Read out by screen readers, also while the checkbox is disabled. */
  readonly ariaDescribedBy: import("@angular/core").InputSignal<string | undefined>;
  readonly checked: import("@angular/core").ModelSignal<boolean>;
  /**
   * Renders the partial-selection dash instead of the tick, for a select-all control whose rows are only
   * partly selected. Purely visual: it never changes `checked`, the model, or what `changed` emits.
   */
  readonly indeterminate: import("@angular/core").InputSignalWithTransform<boolean, unknown>;
  readonly changed: import("@angular/core").OutputEmitterRef<TumAetUiCheckboxChangeEvent>;
  protected readonly faCheck: import("@fortawesome/fontawesome-svg-core").IconDefinition;
  protected readonly faMinus: import("@fortawesome/fontawesome-svg-core").IconDefinition;
  protected readonly showDash: import("@angular/core").Signal<boolean>;
  protected readonly showTick: import("@angular/core").Signal<boolean>;
  private readonly cvaDisabled;
  protected readonly isDisabled: import("@angular/core").Signal<boolean>;
  protected readonly boxClasses: import("@angular/core").Signal<"tumaet:bg-disabled-background tumaet:border-control-border" | "tumaet:bg-primary tumaet:border-primary" | "tumaet:bg-control-background tumaet:border-control-border">;
  protected readonly iconClasses: import("@angular/core").Signal<"tumaet:text-disabled" | "tumaet:text-primary-contrast">;
  private onModelChange;
  private onModelTouched;
  protected onInputChange(event: Event): void;
  protected onBlur(): void;
  writeValue(value: boolean): void;
  registerOnChange(fn: (value: boolean) => void): void;
  registerOnTouched(fn: () => void): void;
  setDisabledState(isDisabled: boolean): void;
  static ɵfac: i0.ɵɵFactoryDeclaration<TumAetUiCheckboxComponent, never>;
  static ɵcmp: i0.ɵɵComponentDeclaration<TumAetUiCheckboxComponent, "tumaet-ui-checkbox", never, {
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
    "ariaDescribedBy": {
      "alias": "ariaDescribedBy";
      "required": false;
      "isSignal": true;
    };
    "checked": {
      "alias": "checked";
      "required": false;
      "isSignal": true;
    };
    "indeterminate": {
      "alias": "indeterminate";
      "required": false;
      "isSignal": true;
    };
  }, {
    "checked": "checkedChange";
    "changed": "changed";
  }, never, never, true, never>;
}
export { TumAetUiCheckboxComponent as n, TumAetUiCheckboxChangeEvent as t };