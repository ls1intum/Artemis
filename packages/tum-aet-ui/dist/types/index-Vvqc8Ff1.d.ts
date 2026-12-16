import * as i0 from "@angular/core";
import { TemplateRef } from "@angular/core";
import { ControlValueAccessor } from "@angular/forms";
interface TumAetUiAutoCompleteSearchEvent {
  originalEvent?: Event;
  query: string;
}
interface TumAetUiAutoCompleteOptionEvent {
  originalEvent?: Event;
  value: unknown;
}
/** Single- or multi-value ControlValueAccessor with consumer-supplied suggestions. */
declare class TumAetUiAutoCompleteComponent implements ControlValueAccessor {
  private readonly overlayService;
  private readonly viewContainerRef;
  private readonly destroyRef;
  private readonly document;
  private readonly formField;
  /** Suggestions supplied in response to a search request. */
  readonly suggestions: import("@angular/core").InputSignal<readonly unknown[]>;
  /** Property name used as the visible label for object values. */
  readonly optionLabel: import("@angular/core").InputSignal<string | undefined>;
  /** Boolean property marking suggestions that remain visible but cannot be selected. */
  readonly optionDisabled: import("@angular/core").InputSignal<string | undefined>;
  /** Optional rich suggestion content. Selection and accessibility remain owned by the control. */
  readonly optionTemplate: import("@angular/core").InputSignal<TemplateRef<{
    $implicit: unknown;
  }> | undefined>;
  readonly multiple: import("@angular/core").InputSignalWithTransform<boolean, unknown>;
  readonly placeholder: import("@angular/core").InputSignal<string | undefined>;
  readonly disabled: import("@angular/core").InputSignalWithTransform<boolean, unknown>;
  /** Minimum query length before a search request emits. */
  readonly minLength: import("@angular/core").InputSignalWithTransform<number, unknown>;
  /** Delay between the latest input and a search request. */
  readonly debounceMs: import("@angular/core").InputSignalWithTransform<number, unknown>;
  /** Requests suggestions when the empty input receives focus. */
  readonly completeOnFocus: import("@angular/core").InputSignalWithTransform<boolean, unknown>;
  /**
   * `id` of the text input, so an external `<label for>` associates. Defaults to the id of an enclosing
   * `tumaet-ui-form-field`, and to a unique per-instance id outside one.
   */
  readonly inputId: import("@angular/core").InputSignal<string | undefined>;
  /**
   * Reports the field as required to assistive technology. A `tumaet-ui-form-field` marker is decorative, so a
   * required field sets this as well. Validation stays with the form control.
   */
  readonly required: import("@angular/core").InputSignalWithTransform<boolean, unknown>;
  readonly name: import("@angular/core").InputSignal<string | undefined>;
  readonly ariaLabel: import("@angular/core").InputSignal<string | undefined>;
  readonly removeAriaLabel: import("@angular/core").InputSignal<string | undefined>;
  /** Message shown when a completed search returns no suggestions. */
  readonly emptyMessage: import("@angular/core").InputSignal<string | undefined>;
  /** Message shown below the suggestions inside the panel, for example that only the first matches are listed. */
  readonly footerMessage: import("@angular/core").InputSignal<string | undefined>;
  /** Requests suggestions for the current text query. */
  readonly searchRequested: import("@angular/core").OutputEmitterRef<TumAetUiAutoCompleteSearchEvent>;
  readonly optionSelected: import("@angular/core").OutputEmitterRef<TumAetUiAutoCompleteOptionEvent>;
  readonly optionRemoved: import("@angular/core").OutputEmitterRef<TumAetUiAutoCompleteOptionEvent>;
  private readonly fallbackInputId;
  protected readonly resolvedInputId: import("@angular/core").Signal<string>;
  protected readonly describedBy: import("@angular/core").Signal<string | null>;
  protected readonly isInvalid: import("@angular/core").Signal<boolean>;
  protected readonly listboxId: string;
  private readonly container;
  private readonly textInput;
  private readonly panel;
  private overlayRef?;
  protected readonly selectedValues: import("@angular/core").WritableSignal<unknown[]>;
  private readonly singleValue;
  protected readonly query: import("@angular/core").WritableSignal<string>;
  protected readonly isFocused: import("@angular/core").WritableSignal<boolean>;
  private readonly hasSearched;
  protected readonly activeIndex: import("@angular/core").WritableSignal<number>;
  private readonly disabledByForm;
  private debounceTimer?;
  private onChangeCallback;
  private onTouchedCallback;
  protected readonly isDisabled: import("@angular/core").Signal<boolean>;
  private readonly labelKey;
  protected readonly panelVisible: import("@angular/core").Signal<boolean>;
  protected readonly activeOptionId: import("@angular/core").Signal<string | undefined>;
  protected readonly inputPlaceholder: import("@angular/core").Signal<string | undefined>;
  protected readonly inputText: import("@angular/core").Signal<string>;
  constructor();
  writeValue(value: unknown): void;
  registerOnChange(fn: (value: unknown) => void): void;
  registerOnTouched(fn: () => void): void;
  setDisabledState(isDisabled: boolean): void;
  /** Clear the query and selected value, notify the form, and dismiss pending suggestions. */
  clear(): void;
  /** Dismiss suggestions and cancel a search that has not emitted yet. */
  hide(): void;
  protected isOptionDisabled(option: unknown): boolean;
  protected valueLabel(value: unknown): string;
  private toText;
  private valuesMatch;
  protected isAlreadySelected(option: unknown): boolean;
  protected optionId(index: number): string;
  protected focusInput(): void;
  protected onFocus(event: FocusEvent): void;
  protected onBlur(): void;
  protected onInput(event: Event): void;
  private fireComplete;
  protected onInputKeydown(event: KeyboardEvent): void;
  protected setActive(index: number): void;
  protected selectOption(option: unknown, event?: Event): void;
  protected removeAt(index: number, event?: Event): void;
  private clearInput;
  private moveActive;
  private openPanel;
  private closePanel;
  protected optionClasses(option: unknown, index: number): string;
  protected containerClasses(): string;
  static ɵfac: i0.ɵɵFactoryDeclaration<TumAetUiAutoCompleteComponent, never>;
  static ɵcmp: i0.ɵɵComponentDeclaration<TumAetUiAutoCompleteComponent, "tumaet-ui-autocomplete", never, {
    "suggestions": {
      "alias": "suggestions";
      "required": false;
      "isSignal": true;
    };
    "optionLabel": {
      "alias": "optionLabel";
      "required": false;
      "isSignal": true;
    };
    "optionDisabled": {
      "alias": "optionDisabled";
      "required": false;
      "isSignal": true;
    };
    "optionTemplate": {
      "alias": "optionTemplate";
      "required": false;
      "isSignal": true;
    };
    "multiple": {
      "alias": "multiple";
      "required": false;
      "isSignal": true;
    };
    "placeholder": {
      "alias": "placeholder";
      "required": false;
      "isSignal": true;
    };
    "disabled": {
      "alias": "disabled";
      "required": false;
      "isSignal": true;
    };
    "minLength": {
      "alias": "minLength";
      "required": false;
      "isSignal": true;
    };
    "debounceMs": {
      "alias": "debounceMs";
      "required": false;
      "isSignal": true;
    };
    "completeOnFocus": {
      "alias": "completeOnFocus";
      "required": false;
      "isSignal": true;
    };
    "inputId": {
      "alias": "inputId";
      "required": false;
      "isSignal": true;
    };
    "required": {
      "alias": "required";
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
    "removeAriaLabel": {
      "alias": "removeAriaLabel";
      "required": false;
      "isSignal": true;
    };
    "emptyMessage": {
      "alias": "emptyMessage";
      "required": false;
      "isSignal": true;
    };
    "footerMessage": {
      "alias": "footerMessage";
      "required": false;
      "isSignal": true;
    };
  }, {
    "searchRequested": "searchRequested";
    "optionSelected": "optionSelected";
    "optionRemoved": "optionRemoved";
  }, never, never, true, never>;
}
export { TumAetUiAutoCompleteOptionEvent as n, TumAetUiAutoCompleteSearchEvent as r, TumAetUiAutoCompleteComponent as t };