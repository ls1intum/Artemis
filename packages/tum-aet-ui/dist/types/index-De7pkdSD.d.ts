import { n as TumAetUiButtonSize, r as TumAetUiButtonVariant, t as TumAetUiButtonSeverity } from "./tumaet-ui-button.variants-CTXQbZG6.js";
import * as i0 from "@angular/core";
import { IconProp } from "@fortawesome/fontawesome-svg-core";
declare class TumAetUiButtonComponent {
  readonly severity: import("@angular/core").InputSignal<TumAetUiButtonSeverity>;
  readonly size: import("@angular/core").InputSignal<TumAetUiButtonSize>;
  readonly variant: import("@angular/core").InputSignal<TumAetUiButtonVariant>;
  readonly disabled: import("@angular/core").InputSignalWithTransform<boolean, unknown>;
  readonly rounded: import("@angular/core").InputSignalWithTransform<boolean, unknown>;
  /** Replaces the icon with a spinner and disables the button. */
  readonly loading: import("@angular/core").InputSignalWithTransform<boolean, unknown>;
  readonly icon: import("@angular/core").InputSignal<IconProp | undefined>;
  readonly type: import("@angular/core").InputSignal<"button" | "submit">;
  /** Accessible name required when projected content does not label the button. */
  readonly ariaLabel: import("@angular/core").InputSignal<string | undefined>;
  readonly ariaExpanded: import("@angular/core").InputSignal<boolean | undefined>;
  readonly ariaPressed: import("@angular/core").InputSignal<boolean | undefined>;
  readonly ariaControls: import("@angular/core").InputSignal<string | undefined>;
  readonly ariaDescribedBy: import("@angular/core").InputSignal<string | undefined>;
  readonly clicked: import("@angular/core").OutputEmitterRef<MouseEvent>;
  protected readonly faSpinner: import("@fortawesome/fontawesome-svg-core").IconDefinition;
  protected readonly isDisabled: import("@angular/core").Signal<boolean>;
  protected readonly buttonClasses: import("@angular/core").Signal<string>;
  protected onClick(event: MouseEvent): void;
  static ɵfac: i0.ɵɵFactoryDeclaration<TumAetUiButtonComponent, never>;
  static ɵcmp: i0.ɵɵComponentDeclaration<TumAetUiButtonComponent, "tumaet-ui-button", never, {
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
    "variant": {
      "alias": "variant";
      "required": false;
      "isSignal": true;
    };
    "disabled": {
      "alias": "disabled";
      "required": false;
      "isSignal": true;
    };
    "rounded": {
      "alias": "rounded";
      "required": false;
      "isSignal": true;
    };
    "loading": {
      "alias": "loading";
      "required": false;
      "isSignal": true;
    };
    "icon": {
      "alias": "icon";
      "required": false;
      "isSignal": true;
    };
    "type": {
      "alias": "type";
      "required": false;
      "isSignal": true;
    };
    "ariaLabel": {
      "alias": "ariaLabel";
      "required": false;
      "isSignal": true;
    };
    "ariaExpanded": {
      "alias": "ariaExpanded";
      "required": false;
      "isSignal": true;
    };
    "ariaPressed": {
      "alias": "ariaPressed";
      "required": false;
      "isSignal": true;
    };
    "ariaControls": {
      "alias": "ariaControls";
      "required": false;
      "isSignal": true;
    };
    "ariaDescribedBy": {
      "alias": "ariaDescribedBy";
      "required": false;
      "isSignal": true;
    };
  }, {
    "clicked": "clicked";
  }, never, ["*"], true, never>;
}
declare class TumAetUiButtonDirective {
  readonly severity: import("@angular/core").InputSignal<TumAetUiButtonSeverity>;
  readonly size: import("@angular/core").InputSignal<TumAetUiButtonSize>;
  readonly variant: import("@angular/core").InputSignal<TumAetUiButtonVariant>;
  /** Fully rounded presentation, e.g. for icon-only native buttons and links; matches `tumaet-ui-button [rounded]`. */
  readonly rounded: import("@angular/core").InputSignalWithTransform<boolean, unknown>;
  protected readonly hostClasses: import("@angular/core").Signal<string>;
  static ɵfac: i0.ɵɵFactoryDeclaration<TumAetUiButtonDirective, never>;
  static ɵcmp: i0.ɵɵComponentDeclaration<TumAetUiButtonDirective, "a[tumAetUiButton], button[tumAetUiButton]", never, {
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
    "variant": {
      "alias": "variant";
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
export { TumAetUiButtonComponent as n, TumAetUiButtonDirective as t };