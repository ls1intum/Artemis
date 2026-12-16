import * as i0 from "@angular/core";
import { IconProp } from "@fortawesome/fontawesome-svg-core";
type TumAetUiMessageSeverity = 'info' | 'success' | 'warn' | 'error' | 'secondary' | 'contrast';
declare class TumAetUiMessageComponent {
  readonly severity: import("@angular/core").InputSignal<TumAetUiMessageSeverity>;
  readonly text: import("@angular/core").InputSignal<string | undefined>;
  readonly icon: import("@angular/core").InputSignal<IconProp | undefined>;
  /** Shows a dismiss button at the end of the message. The message does not hide itself: the host removes it on {@link dismissed}. */
  readonly dismissible: import("@angular/core").InputSignalWithTransform<boolean, unknown>;
  /** Accessible name of the dismiss button; defaults to the translated "Dismiss". */
  readonly dismissButtonAriaLabel: import("@angular/core").InputSignal<string | undefined>;
  readonly dismissed: import("@angular/core").OutputEmitterRef<void>;
  protected readonly faXmark: import("@fortawesome/fontawesome-svg-core").IconDefinition;
  protected readonly messageRole: import("@angular/core").Signal<"alert" | "status">;
  protected readonly hostClasses: import("@angular/core").Signal<string>;
  static ɵfac: i0.ɵɵFactoryDeclaration<TumAetUiMessageComponent, never>;
  static ɵcmp: i0.ɵɵComponentDeclaration<TumAetUiMessageComponent, "tumaet-ui-message", never, {
    "severity": {
      "alias": "severity";
      "required": false;
      "isSignal": true;
    };
    "text": {
      "alias": "text";
      "required": false;
      "isSignal": true;
    };
    "icon": {
      "alias": "icon";
      "required": false;
      "isSignal": true;
    };
    "dismissible": {
      "alias": "dismissible";
      "required": false;
      "isSignal": true;
    };
    "dismissButtonAriaLabel": {
      "alias": "dismissButtonAriaLabel";
      "required": false;
      "isSignal": true;
    };
  }, {
    "dismissed": "dismissed";
  }, never, ["*"], true, never>;
}
export { TumAetUiMessageSeverity as n, TumAetUiMessageComponent as t };