import * as i0 from "@angular/core";
type TumAetUiProgressBarSeverity = 'primary' | 'success' | 'warn' | 'danger' | 'info';
type TumAetUiProgressBarSize = 'small' | 'default';
declare class TumAetUiProgressBarComponent {
  readonly value: import("@angular/core").InputSignalWithTransform<number, unknown>;
  readonly ariaLabel: import("@angular/core").InputSignal<string | undefined>;
  readonly showValue: import("@angular/core").InputSignalWithTransform<boolean, unknown>;
  /** Track height. `small` is a slim rail for dense contexts such as table cells and has no room for the inline label. */
  readonly size: import("@angular/core").InputSignal<TumAetUiProgressBarSize>;
  /** Semantic color of the filled track. */
  readonly severity: import("@angular/core").InputSignal<TumAetUiProgressBarSeverity>;
  readonly unit: import("@angular/core").InputSignal<string>;
  protected readonly normalizedValue: import("@angular/core").Signal<number>;
  static ɵfac: i0.ɵɵFactoryDeclaration<TumAetUiProgressBarComponent, never>;
  static ɵcmp: i0.ɵɵComponentDeclaration<TumAetUiProgressBarComponent, "tumaet-ui-progress-bar", never, {
    "value": {
      "alias": "value";
      "required": false;
      "isSignal": true;
    };
    "ariaLabel": {
      "alias": "ariaLabel";
      "required": false;
      "isSignal": true;
    };
    "showValue": {
      "alias": "showValue";
      "required": false;
      "isSignal": true;
    };
    "size": {
      "alias": "size";
      "required": false;
      "isSignal": true;
    };
    "severity": {
      "alias": "severity";
      "required": false;
      "isSignal": true;
    };
    "unit": {
      "alias": "unit";
      "required": false;
      "isSignal": true;
    };
  }, {}, never, ["*"], true, never>;
}
export { TumAetUiProgressBarSeverity as n, TumAetUiProgressBarSize as r, TumAetUiProgressBarComponent as t };