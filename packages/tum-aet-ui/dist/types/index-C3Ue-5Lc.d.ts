import * as i0 from "@angular/core";
type TumAetUiTagSeverity = 'secondary' | 'success' | 'info' | 'warn' | 'danger' | 'contrast';
/**
 * `md` is the standalone tag. `sm` is for a tag that annotates something else, such as a row of status
 * markers above a card, where the default weight competes with the content it is describing.
 */
type TumAetUiTagSize = 'sm' | 'md';
declare class TumAetUiTagComponent {
  readonly severity: import("@angular/core").InputSignal<TumAetUiTagSeverity>;
  readonly size: import("@angular/core").InputSignal<TumAetUiTagSize>;
  readonly value: import("@angular/core").InputSignal<string | undefined>;
  readonly rounded: import("@angular/core").InputSignalWithTransform<boolean, unknown>;
  protected readonly tagClasses: import("@angular/core").Signal<string>;
  static ɵfac: i0.ɵɵFactoryDeclaration<TumAetUiTagComponent, never>;
  static ɵcmp: i0.ɵɵComponentDeclaration<TumAetUiTagComponent, "tumaet-ui-tag", never, {
    "severity": {
      "alias": "severity";
      "required": false;
      "isSignal": true;
    };
    "size": {
      "alias": "size";
      "required": false;
      "isSignal": true;
    };
    "value": {
      "alias": "value";
      "required": false;
      "isSignal": true;
    };
    "rounded": {
      "alias": "rounded";
      "required": false;
      "isSignal": true;
    };
  }, {}, never, ["*"], true, never>;
}
export { TumAetUiTagSeverity as n, TumAetUiTagSize as r, TumAetUiTagComponent as t };