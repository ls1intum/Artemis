import { t as TumAetUiInputSize } from "./tumaet-ui-input.variants-EO3Y1Jk3.js";
import * as i0 from "@angular/core";
/** Text field for filtering a view: a leading magnifier and a clear control that appears once there is a term. */
declare class TumAetUiSearchFieldComponent {
  /** Two-way bindable term. Emits on every keystroke; debounce in the consumer if the term drives a request. */
  readonly value: import("@angular/core").ModelSignal<string>;
  /** Translation key, resolved through the configured translator. */
  readonly placeholder: import("@angular/core").InputSignal<string>;
  /** Translation key for the accessible name. Falls back to the placeholder. */
  readonly ariaLabel: import("@angular/core").InputSignal<string | undefined>;
  readonly disabled: import("@angular/core").InputSignalWithTransform<boolean, unknown>;
  readonly size: import("@angular/core").InputSignal<TumAetUiInputSize | undefined>;
  protected readonly faMagnifyingGlass: import("@fortawesome/fontawesome-svg-core").IconDefinition;
  protected readonly faXmark: import("@fortawesome/fontawesome-svg-core").IconDefinition;
  protected readonly accessibleNameKey: import("@angular/core").Signal<string>;
  private readonly inputElement;
  protected onInput(term: string): void;
  /** Clears the term and returns focus to the field, so the reader can keep typing without reaching for the mouse. */
  protected clear(): void;
  static ɵfac: i0.ɵɵFactoryDeclaration<TumAetUiSearchFieldComponent, never>;
  static ɵcmp: i0.ɵɵComponentDeclaration<TumAetUiSearchFieldComponent, "tumaet-ui-search-field", never, {
    "value": {
      "alias": "value";
      "required": false;
      "isSignal": true;
    };
    "placeholder": {
      "alias": "placeholder";
      "required": false;
      "isSignal": true;
    };
    "ariaLabel": {
      "alias": "ariaLabel";
      "required": false;
      "isSignal": true;
    };
    "disabled": {
      "alias": "disabled";
      "required": false;
      "isSignal": true;
    };
    "size": {
      "alias": "size";
      "required": false;
      "isSignal": true;
    };
  }, {
    "value": "valueChange";
  }, never, never, true, never>;
}
export { TumAetUiSearchFieldComponent as t };