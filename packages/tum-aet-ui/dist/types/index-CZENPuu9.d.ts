import * as i0 from "@angular/core";
import { IconProp } from "@fortawesome/fontawesome-svg-core";
type TumAetUiIconFieldPosition = 'left' | 'right';
declare class TumAetUiIconFieldComponent {
  readonly icon: import("@angular/core").InputSignal<IconProp | undefined>;
  readonly iconPosition: import("@angular/core").InputSignal<TumAetUiIconFieldPosition>;
  static ɵfac: i0.ɵɵFactoryDeclaration<TumAetUiIconFieldComponent, never>;
  static ɵcmp: i0.ɵɵComponentDeclaration<TumAetUiIconFieldComponent, "tumaet-ui-icon-field", never, {
    "icon": {
      "alias": "icon";
      "required": false;
      "isSignal": true;
    };
    "iconPosition": {
      "alias": "iconPosition";
      "required": false;
      "isSignal": true;
    };
  }, {}, never, ["*"], true, never>;
}
export { TumAetUiIconFieldPosition as n, TumAetUiIconFieldComponent as t };