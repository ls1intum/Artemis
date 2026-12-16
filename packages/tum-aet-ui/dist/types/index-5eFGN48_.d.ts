import * as i0 from "@angular/core";
declare class TumAetUiCardComponent {
  readonly header: import("@angular/core").InputSignal<string | undefined>;
  readonly subheader: import("@angular/core").InputSignal<string | undefined>;
  static ɵfac: i0.ɵɵFactoryDeclaration<TumAetUiCardComponent, never>;
  static ɵcmp: i0.ɵɵComponentDeclaration<TumAetUiCardComponent, "tumaet-ui-card", never, {
    "header": {
      "alias": "header";
      "required": false;
      "isSignal": true;
    };
    "subheader": {
      "alias": "subheader";
      "required": false;
      "isSignal": true;
    };
  }, {}, never, ["[tumAetUiCardHeader]", "*", "[tumAetUiCardFooter]"], true, never>;
}
export { TumAetUiCardComponent as t };