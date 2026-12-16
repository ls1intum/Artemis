import { t as TumAetUiInputSize } from "./tumaet-ui-input.variants-EO3Y1Jk3.js";
import * as i0 from "@angular/core";
import { FormValueControl } from "@angular/forms/signals";
import dayjs from "dayjs/esm";
/**
 * Date-and-time field with typed input and an accessible calendar dialog; `timeOnly` reduces it to a time.
 *
 * An element marked `tumAetUiDatePickerLabelAddon`, such as a help icon, is shown right after the visible label, so it stays on
 * one line with the label and the time-zone indicator. It needs `labelName` and is dropped together with the label by `hideLabelName`.
 */
declare class TumAetUiDatePickerComponent implements FormValueControl<dayjs.Dayjs | undefined> {
  private readonly overlayService;
  private readonly viewContainerRef;
  private readonly destroyRef;
  private readonly document;
  /**
   * Last committed date. Invalid text remains visible without updating it.
   * Observe `inputValidityChange` when validity must react to uncommitted text.
   */
  readonly value: import("@angular/core").ModelSignal<dayjs.Dayjs | undefined>;
  /**
   * Adds an external validation error without discarding the last committed value. It marks the field only: the built-in
   * message is about text that is not a date, so the consumer explains an external error, such as an end before the start.
   */
  readonly invalid: import("@angular/core").InputSignalWithTransform<boolean, unknown>;
  readonly disabled: import("@angular/core").InputSignalWithTransform<boolean, unknown>;
  /** Hides the visible label while retaining the input's accessible name. */
  readonly hideLabelName: import("@angular/core").InputSignalWithTransform<boolean, unknown>;
  /** Hides the built-in validation message without changing validity or `aria-invalid`. */
  readonly hideValidationMessage: import("@angular/core").InputSignalWithTransform<boolean, unknown>;
  /** Hides the current-time shortcut for fields that require a future instant, such as a hide-until date. */
  readonly hideNow: import("@angular/core").InputSignalWithTransform<boolean, unknown>;
  /** Defer text errors until blur while continuing to emit validity during typing. */
  readonly validateOnBlur: import("@angular/core").InputSignalWithTransform<boolean, unknown>;
  /** Shows the browser time-zone indicator beside the label. */
  readonly shouldDisplayTimeZoneWarning: import("@angular/core").InputSignalWithTransform<boolean, unknown>;
  /** Edit `HH:mm` without a calendar, preserving the value's date or using today when empty. */
  readonly timeOnly: import("@angular/core").InputSignalWithTransform<boolean, unknown>;
  /** Reduces the field to a date: the text is `DD.MM.YYYY`, the dialog drops the time steppers, and the value is kept at the start of the day. */
  readonly dateOnly: import("@angular/core").InputSignalWithTransform<boolean, unknown>;
  /**
   * Renders the picker's controls in place instead of behind a field and overlay: no text input, no trigger
   * icon, no popup - just the calendar and time steppers, always visible. Pairs with `timeOnly` to show a bare
   * time stepper the reader never has to open.
   */
  readonly inline: import("@angular/core").InputSignalWithTransform<boolean, unknown>;
  /** Size of the field, like the kit's input. `small` is for toolbars: a field of about 34px with the text of a small input and a narrower minimum width. */
  readonly size: import("@angular/core").InputSignal<TumAetUiInputSize | undefined>;
  /**
   * Opens the calendar when the input itself is clicked, not only its trigger icon. Off by default: the panel
   * traps focus, so a picker whose readers type the date want a plain cursor on click, while one used purely by
   * pointer wants the calendar. The session form asks for it; the date fields that are typed into do not.
   */
  readonly openOnClick: import("@angular/core").InputSignalWithTransform<boolean, unknown>;
  /** Month the calendar opens on while the field is empty; a held value always wins. Defaults to the current month. */
  readonly startAt: import("@angular/core").InputSignal<dayjs.Dayjs | undefined>;
  /**
   * Days before this day are shown but cannot be selected in the calendar. Only the calendar is limited: text typed into the field
   * is not checked against it, so the consumer validates the value and explains an error, as for any external error.
   */
  readonly min: import("@angular/core").InputSignal<dayjs.Dayjs | undefined>;
  /** Days after this day are shown but cannot be selected in the calendar; see {@link min}. */
  readonly max: import("@angular/core").InputSignal<dayjs.Dayjs | undefined>;
  /** ID used to associate the input, label, validation message, and dialog. */
  readonly inputId: import("@angular/core").InputSignal<string>;
  /** Visible label text or package translation key. */
  readonly labelName: import("@angular/core").InputSignal<string | undefined>;
  /** Accessible name used when no visible label is rendered. */
  readonly ariaLabel: import("@angular/core").InputSignal<string | undefined>;
  /** Ids of elements that describe the field as well, such as the consumer's message for an external error. */
  readonly ariaDescribedBy: import("@angular/core").InputSignal<string | undefined>;
  /** IDs of elements that name the field, when a visible label lives outside the component (e.g. a form row label). */
  readonly ariaLabelledBy: import("@angular/core").InputSignal<string | undefined>;
  /** Marks the control required for assistive technology, independent of any visible asterisk. */
  readonly ariaRequired: import("@angular/core").InputSignalWithTransform<boolean, unknown>;
  /** Emits text-input validity independently of the external `invalid` state. */
  readonly inputValidityChange: import("@angular/core").OutputEmitterRef<boolean>;
  /** Emits when the text input loses focus. */
  readonly touch: import("@angular/core").OutputEmitterRef<void>;
  protected readonly faCalendar: import("@fortawesome/fontawesome-svg-core").IconDefinition;
  protected readonly faXmark: import("@fortawesome/fontawesome-svg-core").IconDefinition;
  protected readonly faGlobe: import("@fortawesome/fontawesome-svg-core").IconDefinition;
  protected readonly faClock: import("@fortawesome/fontawesome-svg-core").IconDefinition;
  protected readonly faChevronUp: import("@fortawesome/fontawesome-svg-core").IconDefinition;
  protected readonly faChevronDown: import("@fortawesome/fontawesome-svg-core").IconDefinition;
  protected get currentTimeZone(): string;
  private readonly valueKey;
  private readonly isInputValid;
  protected readonly isOpen: import("@angular/core").WritableSignal<boolean>;
  protected readonly showNow: import("@angular/core").Signal<boolean>;
  protected readonly nowAllowed: import("@angular/core").WritableSignal<boolean>;
  protected readonly panelId: import("@angular/core").Signal<string>;
  protected readonly activeMonth: import("@angular/core").WritableSignal<dayjs.Dayjs>;
  protected readonly timeText: import("@angular/core").WritableSignal<string>;
  protected readonly inputText: import("@angular/core").WritableSignal<string>;
  private readonly panel;
  private readonly dateInput;
  private readonly triggerWrapper;
  private readonly hourField;
  private overlayRef?;
  private restoreFocusElement?;
  private pendingHourFocus;
  private readonly isEditingText;
  private readonly showTextError;
  protected readonly showErrorBorder: import("@angular/core").Signal<boolean>;
  /** Size and border classes of the field. Spelled out as literals, so that the stylesheet build finds them. */
  protected readonly inputClasses: import("@angular/core").Signal<string>;
  protected readonly showValidationMessage: import("@angular/core").Signal<boolean>;
  protected readonly describedBy: import("@angular/core").Signal<string | null>;
  protected readonly placeholderKey: import("@angular/core").Signal<"tumAetUi.datePicker.datePlaceholder" | "tumAetUi.datePicker.timePlaceholder" | "tumAetUi.datePicker.placeholder">;
  protected readonly dialogLabelKey: import("@angular/core").Signal<"tumAetUi.datePicker.dateDialog" | "tumAetUi.datePicker.timeDialog" | "tumAetUi.datePicker.dialog">;
  protected readonly invalidMessageKey: import("@angular/core").Signal<"tumAetUi.datePicker.invalidDate" | "tumAetUi.datePicker.invalidTime" | "tumAetUi.datePicker.invalid">;
  protected readonly openLabelKey: import("@angular/core").Signal<"tumAetUi.datePicker.open" | "tumAetUi.datePicker.openTime">;
  protected readonly showClear: import("@angular/core").Signal<boolean>;
  protected readonly displayHour: import("@angular/core").Signal<string>;
  protected readonly displayMinute: import("@angular/core").Signal<string>;
  constructor();
  /** Whether the entered text parses successfully and the external `invalid` state is clear. */
  readonly isValid: import("@angular/core").Signal<boolean>;
  protected onInput(raw: string): void;
  protected onBlur(raw: string): void;
  protected stepHour(delta: number): void;
  protected stepMinute(delta: number): void;
  protected onHourInput(input: HTMLInputElement): void;
  protected onMinuteInput(input: HTMLInputElement): void;
  protected onTimeKeydown(event: KeyboardEvent, input: HTMLInputElement, field: 'hour' | 'minute'): void;
  private currentTimeParts;
  private parseTimePart;
  private commitTime;
  protected onDaySelect(day: dayjs.Dayjs): void;
  protected selectNow(): void;
  protected clear(): void;
  protected toggle(): void;
  protected openFromInput(event: Event): void;
  protected onFieldClick(): void;
  protected open(): void;
  protected close(): void;
  private nearestAllowedDay;
  focus(options?: FocusOptions): void;
  /**
   * Replaces the value from the outside and discards text that was typed but not committed, also when the new value
   * displays like the current one. Assigning the `value` model alone keeps invalid text in the field in that case,
   * because the draft is keyed by the displayed value, so a form reset or a preset that sets a value on purpose uses this.
   *
   * @param next the value to show, or undefined to empty the field
   */
  replaceValue(next: dayjs.Dayjs | undefined): void;
  private commit;
  static ɵfac: i0.ɵɵFactoryDeclaration<TumAetUiDatePickerComponent, never>;
  static ɵcmp: i0.ɵɵComponentDeclaration<TumAetUiDatePickerComponent, "tumaet-ui-date-picker", never, {
    "value": {
      "alias": "value";
      "required": false;
      "isSignal": true;
    };
    "invalid": {
      "alias": "invalid";
      "required": false;
      "isSignal": true;
    };
    "disabled": {
      "alias": "disabled";
      "required": false;
      "isSignal": true;
    };
    "hideLabelName": {
      "alias": "hideLabelName";
      "required": false;
      "isSignal": true;
    };
    "hideValidationMessage": {
      "alias": "hideValidationMessage";
      "required": false;
      "isSignal": true;
    };
    "hideNow": {
      "alias": "hideNow";
      "required": false;
      "isSignal": true;
    };
    "validateOnBlur": {
      "alias": "validateOnBlur";
      "required": false;
      "isSignal": true;
    };
    "shouldDisplayTimeZoneWarning": {
      "alias": "shouldDisplayTimeZoneWarning";
      "required": false;
      "isSignal": true;
    };
    "timeOnly": {
      "alias": "timeOnly";
      "required": false;
      "isSignal": true;
    };
    "dateOnly": {
      "alias": "dateOnly";
      "required": false;
      "isSignal": true;
    };
    "inline": {
      "alias": "inline";
      "required": false;
      "isSignal": true;
    };
    "size": {
      "alias": "size";
      "required": false;
      "isSignal": true;
    };
    "openOnClick": {
      "alias": "openOnClick";
      "required": false;
      "isSignal": true;
    };
    "startAt": {
      "alias": "startAt";
      "required": false;
      "isSignal": true;
    };
    "min": {
      "alias": "min";
      "required": false;
      "isSignal": true;
    };
    "max": {
      "alias": "max";
      "required": false;
      "isSignal": true;
    };
    "inputId": {
      "alias": "inputId";
      "required": false;
      "isSignal": true;
    };
    "labelName": {
      "alias": "labelName";
      "required": false;
      "isSignal": true;
    };
    "ariaLabel": {
      "alias": "ariaLabel";
      "required": false;
      "isSignal": true;
    };
    "ariaDescribedBy": {
      "alias": "ariaDescribedBy";
      "required": false;
      "isSignal": true;
    };
    "ariaLabelledBy": {
      "alias": "ariaLabelledBy";
      "required": false;
      "isSignal": true;
    };
    "ariaRequired": {
      "alias": "ariaRequired";
      "required": false;
      "isSignal": true;
    };
  }, {
    "value": "valueChange";
    "inputValidityChange": "inputValidityChange";
    "touch": "touch";
  }, never, ["[tumAetUiDatePickerLabelAddon]"], true, never>;
}
export { TumAetUiDatePickerComponent as t };