import * as i0 from "@angular/core";
import { InjectionToken, Signal } from "@angular/core";
/**
 * Contract a {@link TumAetUiFormFieldComponent} exposes to the control it wraps, so the control can adopt the
 * field's label target, description, and validity without the consumer repeating any of them.
 *
 * A control opts in by injecting {@link TUM_AET_UI_FORM_FIELD} optionally. A component that renders another
 * TUM AET UI control inside its own view must shadow the token in `viewProviders` and forward what it needs, so the
 * field's wiring is applied once rather than by both the wrapper and the control nested inside it.
 *
 * Ids resolve in one direction at a time, so the label can never point at an element that is not there:
 * an `explicitControlId` set on the field wins and the control adopts it; otherwise a control that brought
 * an id of its own reports it through {@link adoptControlId} and the field labels that; otherwise the
 * control adopts the field's generated {@link labelTargetId}.
 */
interface TumAetUiFormFieldContext {
  /** Id the host set explicitly on the field, which overrides any id the control brought. */
  readonly explicitControlId: Signal<string | undefined>;
  /** Id the field's `<label for>` points at; a control without an id of its own adopts it. */
  readonly labelTargetId: Signal<string>;
  /**
   * Id of the field's `<label>` element. A control whose focusable element is not natively labelable (a `div` with
   * `role="combobox"`, say) points `aria-labelledby` at it, because `<label for>` does not name such an element.
   */
  readonly labelId: Signal<string>;
  /** Space-separated ids of the text currently describing the field, or `undefined` when it shows none. */
  readonly describedBy: Signal<string | undefined>;
  /** Whether the field is currently showing an error, so the control can render its invalid state. */
  readonly invalid: Signal<boolean>;
  /** Reports the id a control brought with it, so the label targets the real control. */
  adoptControlId(id: string): void;
}
declare const TUM_AET_UI_FORM_FIELD: InjectionToken<TumAetUiFormFieldContext | null>;
/**
 * Labelled wrapper around a single form control: it owns the label, the required marker, and the hint and
 * error text, and wires `for`, `aria-describedby`, and the invalid state to the control it wraps.
 *
 * The control adopts the field's generated id, so a minimal field needs no ids at all:
 *
 * ```html
 * <tumaet-ui-form-field label="Login" required [invalid]="control.dirty && control.invalid">
 *     <input tumAetUiInput formControlName="login" />
 *     <ng-container tumAetUiFormFieldError>
 *         @if (control.errors?.required) { <span>Login is required</span> }
 *     </ng-container>
 * </tumaet-ui-form-field>
 * ```
 *
 * The error region is always rendered so its `role="alert"` announces when it appears; it stays hidden, and
 * out of the control's description, while `invalid` is false. An error replaces the hint as the description,
 * matching how a screen reader should report a field that has just failed validation.
 *
 * `tumaet-ui-date-picker` renders its own label and validation message, so it is already a complete field and
 * does not need this wrapper.
 */
declare class TumAetUiFormFieldComponent implements TumAetUiFormFieldContext {
  private readonly document;
  /** Label text. Omit it when projecting a `[tumAetUiFormFieldLabel]` slot instead. */
  readonly label: import("@angular/core").InputSignal<string>;
  /**
   * Id of the control this field labels. Defaults to a generated id, which a TUM AET UI control adopts unless
   * it carries an id of its own. Set it when the id has to be stable, such as for an end-to-end selector.
   */
  readonly controlId: import("@angular/core").InputSignal<string | undefined>;
  /**
   * Renders the required marker. The marker is decorative: the control still needs its own `required`, which
   * is what assistive technology reports.
   */
  readonly required: import("@angular/core").InputSignalWithTransform<boolean, unknown>;
  /** Helper text shown below the control while the field is valid. */
  readonly hint: import("@angular/core").InputSignal<string | undefined>;
  /** Shows the error region and marks the wrapped control invalid. */
  readonly invalid: import("@angular/core").InputSignalWithTransform<boolean, unknown>;
  /** Error text. Project a `[tumAetUiFormFieldError]` slot instead when several messages can apply. */
  readonly error: import("@angular/core").InputSignal<string | undefined>;
  /** Id a wrapped control reported because it brought one of its own. */
  private readonly reportedControlId;
  private readonly fieldId;
  private readonly generatedControlId;
  protected readonly hintId: string;
  protected readonly errorId: string;
  readonly explicitControlId: import("@angular/core").InputSignal<string | undefined>;
  readonly labelId: import("@angular/core").Signal<string>;
  readonly labelTargetId: import("@angular/core").Signal<string>;
  adoptControlId(id: string): void;
  /**
   * A click on the label focuses the control it labels. The browser does this for a labelable element by itself;
   * this covers the one that is not, such as a `div` with `role="combobox"`, which is focusable through `tabindex`.
   */
  protected onClick(event: MouseEvent): void;
  protected readonly showHint: import("@angular/core").Signal<boolean>;
  readonly describedBy: import("@angular/core").Signal<string | undefined>;
  static ɵfac: i0.ɵɵFactoryDeclaration<TumAetUiFormFieldComponent, never>;
  static ɵcmp: i0.ɵɵComponentDeclaration<TumAetUiFormFieldComponent, "tumaet-ui-form-field", never, {
    "label": {
      "alias": "label";
      "required": false;
      "isSignal": true;
    };
    "controlId": {
      "alias": "controlId";
      "required": false;
      "isSignal": true;
    };
    "required": {
      "alias": "required";
      "required": false;
      "isSignal": true;
    };
    "hint": {
      "alias": "hint";
      "required": false;
      "isSignal": true;
    };
    "invalid": {
      "alias": "invalid";
      "required": false;
      "isSignal": true;
    };
    "error": {
      "alias": "error";
      "required": false;
      "isSignal": true;
    };
  }, {}, never, ["[tumAetUiFormFieldLabel]", "*", "[tumAetUiFormFieldError]"], true, never>;
}
export { TUM_AET_UI_FORM_FIELD as n, TumAetUiFormFieldContext as r, TumAetUiFormFieldComponent as t };