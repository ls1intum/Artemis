import { t as OptionControl } from "./option-control-CfZWr_8O.js";
import * as i0 from "@angular/core";
import { TemplateRef } from "@angular/core";
import { ControlValueAccessor } from "@angular/forms";
type TumAetUiMultiSelectSize = 'small' | 'large';
/** `outlined` matches an outlined primary button, for a control that sits in a toolbar beside such buttons. */
type TumAetUiMultiSelectVariant = 'default' | 'outlined';
/**
 * ControlValueAccessor that chooses any number of values from a listbox overlay. The value is an array of the chosen
 * options (or of their `optionValue` property); the panel stays open while options are toggled, and a backdrop closes
 * it on outside clicks.
 *
 * The trigger is a `div` with `role="combobox"` rather than a `button`, so that a projected `#selectedItems` template
 * may hold interactive content of its own (a chip with a remove button, say).
 *
 * Content projection slots, matched by template reference name:
 * - `<ng-template #option let-option let-selected="selected">`: replaces the label of an option row.
 * - `<ng-template #selectedItems let-options>`: replaces the summary inside the trigger; `$implicit` is the array of chosen options.
 */
declare class TumAetUiMultiSelectComponent extends OptionControl implements ControlValueAccessor {
  private readonly overlayService;
  private readonly viewContainerRef;
  private readonly destroyRef;
  private readonly document;
  private readonly injector;
  private readonly formField;
  readonly size: import("@angular/core").InputSignal<TumAetUiMultiSelectSize | undefined>;
  readonly variant: import("@angular/core").InputSignal<TumAetUiMultiSelectVariant>;
  /**
   * How many chosen labels the default summary lists before it falls back to a count. A `#selectedItems` template
   * replaces the summary and ignores this.
   */
  readonly maxSelectedLabels: import("@angular/core").InputSignal<number>;
  /** `id` of the trigger, so an external `<label for>` associates. Defaults to the id of an enclosing `tumaet-ui-form-field`. */
  readonly inputId: import("@angular/core").InputSignal<string | undefined>;
  readonly name: import("@angular/core").InputSignal<string | undefined>;
  readonly ariaLabel: import("@angular/core").InputSignal<string | undefined>;
  readonly emptyMessage: import("@angular/core").InputSignal<string | undefined>;
  /** Emits the new array of chosen values whenever an option is toggled. */
  readonly selectionChange: import("@angular/core").OutputEmitterRef<unknown[]>;
  protected readonly optionTemplate: import("@angular/core").Signal<TemplateRef<unknown> | undefined>;
  protected readonly selectedItemsTemplate: import("@angular/core").Signal<TemplateRef<unknown> | undefined>;
  protected readonly faChevronDown: import("@fortawesome/fontawesome-svg-core").IconDefinition;
  protected readonly faCheck: import("@fortawesome/fontawesome-svg-core").IconDefinition;
  private readonly fallbackInputId;
  protected readonly resolvedInputId: import("@angular/core").Signal<string>;
  /** The label of an enclosing form field names the trigger, unless the consumer gave it an `ariaLabel` of its own. */
  protected readonly labelledBy: import("@angular/core").Signal<string | null>;
  protected readonly describedBy: import("@angular/core").Signal<string | null>;
  protected readonly isInvalid: import("@angular/core").Signal<boolean>;
  protected readonly listboxId: string;
  private readonly trigger;
  private readonly panel;
  private overlayRef?;
  protected readonly isOpen: import("@angular/core").WritableSignal<boolean>;
  protected readonly activeIndex: import("@angular/core").WritableSignal<number>;
  private readonly selectedValues;
  private readonly disabledByForm;
  private onChangeCallback;
  private onTouchedCallback;
  protected readonly isDisabled: import("@angular/core").Signal<boolean>;
  /** The chosen options in the order of the option list, so the summary does not depend on the order of choosing. */
  protected readonly selectedOptions: import("@angular/core").Signal<unknown[]>;
  protected readonly hasSelection: import("@angular/core").Signal<boolean>;
  protected readonly summaryLabels: import("@angular/core").Signal<string[]>;
  protected readonly showCount: import("@angular/core").Signal<boolean>;
  protected readonly summaryText: import("@angular/core").Signal<string>;
  protected readonly activeOptionId: import("@angular/core").Signal<string | undefined>;
  protected readonly triggerClasses: import("@angular/core").Signal<string>;
  protected readonly chevronClasses: import("@angular/core").Signal<"tumaet:text-accent" | "tumaet:text-muted">;
  private readonly keyManagerOptions;
  private readonly keyManager;
  constructor();
  writeValue(value: unknown): void;
  registerOnChange(fn: (value: unknown[]) => void): void;
  registerOnTouched(fn: () => void): void;
  setDisabledState(isDisabled: boolean): void;
  protected isSelected(option: unknown): boolean;
  protected optionId(index: number): string;
  protected toggle(): void;
  private open;
  private close;
  /**
   * Reports the control as touched when focus leaves it for good. While the panel is open, focus staying on the
   * trigger or moving into the panel is not leaving; closing the panel reports touched itself.
   */
  protected onTriggerFocusOut(event: FocusEvent): void;
  protected toggleOption(option: unknown): void;
  protected setActive(index: number): void;
  protected onTriggerKeydown(event: KeyboardEvent): void;
  private scrollOptionIntoView;
  private buildTriggerClasses;
  protected optionClasses(index: number): string;
  protected boxClasses(option: unknown): string;
  static ɵfac: i0.ɵɵFactoryDeclaration<TumAetUiMultiSelectComponent, never>;
  static ɵcmp: i0.ɵɵComponentDeclaration<TumAetUiMultiSelectComponent, "tumaet-ui-multi-select", never, {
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
    "maxSelectedLabels": {
      "alias": "maxSelectedLabels";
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
    "emptyMessage": {
      "alias": "emptyMessage";
      "required": false;
      "isSignal": true;
    };
  }, {
    "selectionChange": "selectionChange";
  }, ["optionTemplate", "selectedItemsTemplate"], never, true, never>;
}
export { TumAetUiMultiSelectSize as n, TumAetUiMultiSelectVariant as r, TumAetUiMultiSelectComponent as t };