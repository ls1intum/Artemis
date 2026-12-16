import { t as OptionControl } from "./option-control-CfZWr_8O.js";
import * as i0 from "@angular/core";
import { ControlValueAccessor } from "@angular/forms";
import { IconProp } from "@fortawesome/fontawesome-svg-core";
type TumAetUiSelectSize = 'small' | 'large';
/** Single-value ControlValueAccessor backed by a listbox overlay. */
declare class TumAetUiSelectComponent extends OptionControl implements ControlValueAccessor {
  private readonly overlayService;
  private readonly viewContainerRef;
  private readonly destroyRef;
  private readonly document;
  private readonly injector;
  private readonly formField;
  /** Keep the panel aligned to the trigger; disable for content-sized menus. */
  readonly matchTriggerWidth: import("@angular/core").InputSignalWithTransform<boolean, unknown>;
  readonly showClear: import("@angular/core").InputSignalWithTransform<boolean, unknown>;
  /** Object property containing a Font Awesome IconProp to display before the option label in the list and the trigger. */
  readonly optionIcon: import("@angular/core").InputSignal<string | undefined>;
  /** Adds a search field above the option list, for option sets too long to scan. */
  readonly filter: import("@angular/core").InputSignalWithTransform<boolean, unknown>;
  /**
   * Comma-separated property names searched by the filter, for object options whose match should not be
   * limited to the visible label — `"name,login"`, say. Defaults to the label alone.
   */
  readonly filterBy: import("@angular/core").InputSignal<string | undefined>;
  readonly filterPlaceholder: import("@angular/core").InputSignal<string | undefined>;
  readonly size: import("@angular/core").InputSignal<TumAetUiSelectSize | undefined>;
  /**
   * `id` of the trigger, so an external `<label for>` associates. Defaults to the id of an enclosing
   * `tumaet-ui-form-field`, and to a unique per-instance id outside one.
   */
  readonly inputId: import("@angular/core").InputSignal<string | undefined>;
  readonly name: import("@angular/core").InputSignal<string | undefined>;
  readonly ariaLabel: import("@angular/core").InputSignal<string | undefined>;
  readonly clearAriaLabel: import("@angular/core").InputSignal<string | undefined>;
  readonly emptyMessage: import("@angular/core").InputSignal<string | undefined>;
  readonly filterAriaLabel: import("@angular/core").InputSignal<string | undefined>;
  readonly selectionChange: import("@angular/core").OutputEmitterRef<unknown>;
  protected readonly faChevronDown: import("@fortawesome/fontawesome-svg-core").IconDefinition;
  protected readonly faCheck: import("@fortawesome/fontawesome-svg-core").IconDefinition;
  protected readonly faXmark: import("@fortawesome/fontawesome-svg-core").IconDefinition;
  private readonly fallbackInputId;
  protected readonly resolvedInputId: import("@angular/core").Signal<string>;
  protected readonly describedBy: import("@angular/core").Signal<string | null>;
  protected readonly isInvalid: import("@angular/core").Signal<boolean>;
  protected readonly listboxId: string;
  private readonly trigger;
  private readonly panel;
  private readonly filterInput;
  private overlayRef?;
  protected readonly isOpen: import("@angular/core").WritableSignal<boolean>;
  protected readonly activeIndex: import("@angular/core").WritableSignal<number>;
  protected readonly filterText: import("@angular/core").WritableSignal<string>;
  private readonly selectedValue;
  private readonly disabledByForm;
  private onChangeCallback;
  private onTouchedCallback;
  protected readonly isDisabled: import("@angular/core").Signal<boolean>;
  protected readonly selectedOption: import("@angular/core").Signal<unknown>;
  protected readonly isFiltering: import("@angular/core").Signal<boolean>;
  /** Keyboard navigation, option IDs and aria-activedescendant share this filtered order. */
  protected readonly visibleOptions: import("@angular/core").Signal<readonly unknown[]>;
  protected readonly hasSelection: import("@angular/core").Signal<boolean>;
  protected readonly displayLabel: import("@angular/core").Signal<string>;
  protected readonly showClearButton: import("@angular/core").Signal<boolean>;
  protected readonly triggerClasses: import("@angular/core").Signal<string>;
  protected readonly activeOptionId: import("@angular/core").Signal<string | undefined>;
  private readonly keyManagerOptions;
  private readonly keyManager;
  private typeaheadSequence;
  private pendingFilterFocus;
  private typeaheadReset?;
  constructor();
  writeValue(value: unknown): void;
  registerOnChange(fn: (value: unknown) => void): void;
  registerOnTouched(fn: () => void): void;
  setDisabledState(isDisabled: boolean): void;
  /** The strings the filter searches for one option: the named `filterBy` fields, or the visible label. */
  private filterFields;
  private valuesMatch;
  protected icon(option: unknown): IconProp | undefined;
  /**
   * The value of an option as a `data-value` attribute, for values that have a stable text form. It gives tests and
   * scripts a way to address an option that does not depend on its translated label.
   */
  protected optionDataValue(option: unknown): string | null;
  protected isSelected(option: unknown): boolean;
  protected optionId(index: number): string;
  protected toggle(): void;
  private open;
  private close;
  protected selectOption(option: unknown): void;
  protected clear(event: MouseEvent): void;
  protected setActive(index: number): void;
  protected onTriggerKeydown(event: KeyboardEvent): void;
  protected onFilterInput(event: Event): void;
  protected onFilterKeydown(event: KeyboardEvent): void;
  private handleTypeahead;
  private resetTypeahead;
  private scrollOptionIntoView;
  private buildTriggerClasses;
  protected optionClasses(option: unknown, index: number): string;
  static ɵfac: i0.ɵɵFactoryDeclaration<TumAetUiSelectComponent, never>;
  static ɵcmp: i0.ɵɵComponentDeclaration<TumAetUiSelectComponent, "tumaet-ui-select", never, {
    "matchTriggerWidth": {
      "alias": "matchTriggerWidth";
      "required": false;
      "isSignal": true;
    };
    "showClear": {
      "alias": "showClear";
      "required": false;
      "isSignal": true;
    };
    "optionIcon": {
      "alias": "optionIcon";
      "required": false;
      "isSignal": true;
    };
    "filter": {
      "alias": "filter";
      "required": false;
      "isSignal": true;
    };
    "filterBy": {
      "alias": "filterBy";
      "required": false;
      "isSignal": true;
    };
    "filterPlaceholder": {
      "alias": "filterPlaceholder";
      "required": false;
      "isSignal": true;
    };
    "size": {
      "alias": "size";
      "required": false;
      "isSignal": true;
    };
    "inputId": {
      "alias": "inputId";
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
    "clearAriaLabel": {
      "alias": "clearAriaLabel";
      "required": false;
      "isSignal": true;
    };
    "emptyMessage": {
      "alias": "emptyMessage";
      "required": false;
      "isSignal": true;
    };
    "filterAriaLabel": {
      "alias": "filterAriaLabel";
      "required": false;
      "isSignal": true;
    };
  }, {
    "selectionChange": "selectionChange";
  }, never, never, true, never>;
}
export { TumAetUiSelectSize as n, TumAetUiSelectComponent as t };