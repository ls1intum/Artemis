import { t as TumAetUiInputSize } from "./tumaet-ui-input.variants-EO3Y1Jk3.js";
import * as i0 from "@angular/core";
declare class TumAetUiInputDirective {
  private readonly elementRef;
  private readonly formField;
  readonly tumAetUiInputSize: import("@angular/core").InputSignal<TumAetUiInputSize | undefined>;
  readonly tumAetUiInputInvalid: import("@angular/core").InputSignalWithTransform<boolean, unknown>;
  /**
   * Overrides the element id. Set it from a wrapper that owns the id; a plain `id` attribute on the element
   * works just as well and is left untouched.
   */
  readonly tumAetUiInputId: import("@angular/core").InputSignal<string | undefined>;
  /** Extra description ids to merge in, for a wrapper component that owns describing text of its own. */
  readonly tumAetUiInputDescribedBy: import("@angular/core").InputSignal<string | undefined>;
  private readonly staticId;
  private readonly staticDescribedBy;
  private readonly fallbackId;
  /** The id this element brought with it, if any, as opposed to one adopted from a form field. */
  private readonly ownId;
  /**
   * Resolved element id. A form field told to label a specific id wins, so the label can never point at an
   * element that is not there; otherwise an id the element brought wins, then the field's, then a generated
   * one.
   */
  readonly controlId: import("@angular/core").Signal<string>;
  protected readonly describedBy: import("@angular/core").Signal<string | null>;
  protected readonly isInvalid: import("@angular/core").Signal<boolean>;
  protected readonly hostClasses: import("@angular/core").Signal<string>;
  constructor();
  static ɵfac: i0.ɵɵFactoryDeclaration<TumAetUiInputDirective, never>;
  static ɵdir: i0.ɵɵDirectiveDeclaration<TumAetUiInputDirective, "input[tumAetUiInput], textarea[tumAetUiInput], textarea[tumAetUiTextarea]", never, {
    "tumAetUiInputSize": {
      "alias": "tumAetUiInputSize";
      "required": false;
      "isSignal": true;
    };
    "tumAetUiInputInvalid": {
      "alias": "tumAetUiInputInvalid";
      "required": false;
      "isSignal": true;
    };
    "tumAetUiInputId": {
      "alias": "tumAetUiInputId";
      "required": false;
      "isSignal": true;
    };
    "tumAetUiInputDescribedBy": {
      "alias": "tumAetUiInputDescribedBy";
      "required": false;
      "isSignal": true;
    };
  }, {}, never, never, true, never>;
}
export { TumAetUiInputDirective as t };