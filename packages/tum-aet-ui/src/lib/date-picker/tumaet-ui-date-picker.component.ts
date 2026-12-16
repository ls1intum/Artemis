import {
    ChangeDetectionStrategy,
    Component,
    DestroyRef,
    ElementRef,
    TemplateRef,
    ViewContainerRef,
    afterRenderEffect,
    booleanAttribute,
    computed,
    effect,
    inject,
    input,
    linkedSignal,
    model,
    output,
    signal,
    viewChild,
} from '@angular/core';
import { A11yModule } from '@angular/cdk/a11y';
import { DOCUMENT, NgTemplateOutlet } from '@angular/common';
import { OverlayRef } from '@angular/cdk/overlay';
import { TemplatePortal } from '@angular/cdk/portal';
import type { FormValueControl } from '@angular/forms/signals';
import dayjs from 'dayjs/esm';
import { FaIconComponent, FaStackComponent, FaStackItemSizeDirective } from '@fortawesome/angular-fontawesome';
import { faCalendar, faChevronDown, faChevronUp, faClock, faGlobe, faXmark } from '@fortawesome/free-solid-svg-icons';
import { TumAetUiButtonComponent } from '../button/tumaet-ui-button.component';
import { TumAetUiOverlayService } from '../overlay/tumaet-ui-overlay.service';
import { TumAetUiTooltipDirective } from '../tooltip/tumaet-ui-tooltip.directive';
import { TumAetUiCalendarComponent } from './tumaet-ui-calendar.component';
import {
    TIME_REGEX,
    combineDateAndTime,
    formatDisplay,
    isDayOutsideRange,
    matchesDisplayFormat,
    normalizeDisplayText,
    parseDisplay,
    valuesEqual,
} from './tumaet-ui-date-picker.util';
import { TumAetUiTranslatePipe } from '../i18n/tumaet-ui-translate.pipe';
import type { TumAetUiInputSize } from '../input/tumaet-ui-input.variants';

let nextDatePickerId = 0;

/**
 * Text size and padding of the field per size, the same sizes as the kit's input. The end padding keeps the text clear of the clear and calendar buttons,
 * which are 24px wide each and sit 36px and 8px from the end.
 */
const INPUT_SIZE: Record<TumAetUiInputSize, string> = {
    small: 'tumaet:text-sm tumaet:py-1.5 tumaet:ps-2.5 tumaet:pe-16',
    large: 'tumaet:text-lg tumaet:py-2.5 tumaet:ps-3.5 tumaet:pe-17',
};
const INPUT_SIZE_NORMAL = 'tumaet:py-2 tumaet:ps-3 tumaet:pe-17';

/**
 * Date-and-time field with typed input and an accessible calendar dialog; `dateOnly` and `timeOnly` reduce it to a date or a time.
 * It is a signal forms value control, not a `ControlValueAccessor`: bind `[(value)]` or `[formField]`, since `ngModel` and the reactive
 * form directives do not apply.
 *
 * An element marked `tumAetUiDatePickerLabelAddon`, such as a help icon, is shown right after the visible label, so it stays on
 * one line with the label and the time-zone indicator. It needs `labelName` and is dropped together with the label by `hideLabelName`.
 */
@Component({
    selector: 'tumaet-ui-date-picker',
    templateUrl: './tumaet-ui-date-picker.component.html',
    styleUrl: './tumaet-ui-date-picker.component.css',
    host: {
        class: 'tumaet-ui-date-picker',
        '[class.tumaet-ui-date-picker--date-only]': 'dateOnly()',
        '[class.tumaet-ui-date-picker--time-only]': 'timeOnly()',
        '[class.tumaet-ui-date-picker--inline]': 'inline()',
        '[class.tumaet-ui-date-picker--small]': "size() === 'small'",
    },
    imports: [
        A11yModule,
        FaIconComponent,
        FaStackComponent,
        FaStackItemSizeDirective,
        NgTemplateOutlet,
        TumAetUiButtonComponent,
        TumAetUiCalendarComponent,
        TumAetUiTooltipDirective,
        TumAetUiTranslatePipe,
    ],
    changeDetection: ChangeDetectionStrategy.OnPush,
})
export class TumAetUiDatePickerComponent implements FormValueControl<dayjs.Dayjs | undefined> {
    private readonly overlayService = inject(TumAetUiOverlayService);
    private readonly viewContainerRef = inject(ViewContainerRef);
    private readonly destroyRef = inject(DestroyRef);
    private readonly document = inject(DOCUMENT);

    /**
     * Last committed date. Invalid text remains visible without updating it.
     * Observe `inputValidityChange` when validity must react to uncommitted text.
     */
    readonly value = model<dayjs.Dayjs | undefined>(undefined);

    /**
     * Adds an external validation error without discarding the last committed value. It marks the field only: the built-in
     * message is about text that is not a date, so the consumer explains an external error, such as an end before the start.
     */
    readonly invalid = input(false, { transform: booleanAttribute });
    readonly disabled = input(false, { transform: booleanAttribute });
    /** Hides the visible label and the label addon. The label then no longer names the input, so set `ariaLabel` or `ariaLabelledBy`. */
    readonly hideLabelName = input(false, { transform: booleanAttribute });
    /** Hides the built-in validation message without changing validity or `aria-invalid`. */
    readonly hideValidationMessage = input(false, { transform: booleanAttribute });
    /** Hides the current-time shortcut for fields that require a future instant, such as a hide-until date. */
    readonly hideNow = input(false, { transform: booleanAttribute });
    /** Defer text errors until blur while continuing to emit validity during typing. */
    readonly validateOnBlur = input(false, { transform: booleanAttribute });
    /** Shows the browser time-zone indicator beside the label. */
    readonly shouldDisplayTimeZoneWarning = input(true, { transform: booleanAttribute });
    /** Edit `HH:mm` without a calendar, preserving the value's date or using today when empty. */
    readonly timeOnly = input(false, { transform: booleanAttribute });

    /** Reduces the field to a date: the text is `DD.MM.YYYY`, the dialog drops the time steppers, and the value is kept at the start of the day. */
    readonly dateOnly = input(false, { transform: booleanAttribute });

    /**
     * Renders the picker's controls in place instead of behind a field and overlay: no text input, no trigger
     * icon and no popup, only the calendar and time steppers, always visible. Pairs with `timeOnly` to show a bare
     * time stepper the reader never has to open.
     */
    readonly inline = input(false, { transform: booleanAttribute });
    /** Size of the field, like the kit's input. `small` is for toolbars: a field of about 34px with the text of a small input and a narrower minimum width. */
    readonly size = input<TumAetUiInputSize | undefined>(undefined);

    /**
     * Opens the calendar when the input itself is clicked, not only its trigger icon. Off by default: the panel
     * traps focus, so a picker whose readers type the date want a plain cursor on click, while one used purely by
     * pointer wants the calendar.
     */
    readonly openOnClick = input(false, { transform: booleanAttribute });

    /**
     * Month the calendar opens on while the field is empty; a held value always wins. Defaults to the current month, or to the month
     * of `min` or `max` when today lies outside them.
     */
    readonly startAt = input<dayjs.Dayjs>();

    /**
     * Days before this day are shown but cannot be selected in the calendar. Only the calendar is limited: text typed into the field
     * is not checked against it, so the consumer validates the value and explains an error, as for any external error.
     */
    readonly min = input<dayjs.Dayjs>();
    /** Days after this day are shown but cannot be selected in the calendar; see {@link min}. */
    readonly max = input<dayjs.Dayjs>();

    /** ID used to associate the input, label, validation message, and dialog. */
    readonly inputId = input(`tumaet-ui-date-picker-${nextDatePickerId++}`);
    /** Visible label text. It goes through the kit's translator, which `provideTumAetUiTranslator` replaces, so it may also be a translation key. */
    readonly labelName = input<string>();
    /** Accessible name used when no visible label is rendered. */
    readonly ariaLabel = input<string>();
    /** Ids of elements that describe the field as well, such as the consumer's message for an external error. */
    readonly ariaDescribedBy = input<string>();
    /** IDs of elements that name the field, when a visible label lives outside the component (e.g. a form row label). */
    readonly ariaLabelledBy = input<string>();
    /** Marks the control required for assistive technology, independent of any visible asterisk. */
    readonly ariaRequired = input(false, { transform: booleanAttribute });
    /** Emits text-input validity independently of the external `invalid` state. */
    readonly inputValidityChange = output<boolean>();
    /** Emits when the text input loses focus. */
    readonly touch = output<void>();

    protected readonly faCalendar = faCalendar;
    protected readonly faXmark = faXmark;
    protected readonly faGlobe = faGlobe;
    protected readonly faClock = faClock;
    protected readonly faChevronUp = faChevronUp;
    protected readonly faChevronDown = faChevronDown;
    protected get currentTimeZone(): string {
        return Intl.DateTimeFormat().resolvedOptions().timeZone;
    }

    // Equivalent Dayjs instances must not reset uncommitted text; key linked state by its displayed value.
    private readonly valueKey = computed(() => {
        const current = this.value();
        return current ? formatDisplay(current, this.timeOnly(), this.dateOnly()) : '';
    });
    private readonly isInputValid = linkedSignal(() => {
        this.valueKey();
        return true;
    });
    protected readonly isOpen = signal(false);
    protected readonly showNow = computed(() => !this.hideNow() && !this.dateOnly() && !this.timeOnly());
    protected readonly nowAllowed = signal(true);
    protected readonly panelId = computed(() => `${this.inputId()}-dialog`);
    protected readonly activeMonth = signal(dayjs().startOf('month'));
    // Kept in step with the value so the inline steppers show it without a dialog ever opening.
    protected readonly timeText = linkedSignal(() => this.value()?.format('HH:mm') ?? '');
    protected readonly inputText = linkedSignal(() => this.valueKey());

    private readonly panel = viewChild.required('panel', { read: TemplateRef });
    private readonly dateInput = viewChild<ElementRef<HTMLInputElement>>('dateInput');
    private readonly triggerWrapper = viewChild<ElementRef<HTMLElement>>('triggerWrapper');
    private readonly hourField = viewChild<ElementRef<HTMLInputElement>>('hourInput');
    private overlayRef?: OverlayRef;
    private restoreFocusElement?: HTMLElement;
    private pendingHourFocus = false;

    private readonly isEditingText = signal(false);
    private readonly showTextError = computed(() => !this.isInputValid() && (!this.validateOnBlur() || !this.isEditingText()));
    protected readonly showErrorBorder = computed(() => this.invalid() || this.showTextError());

    /** Size and border classes of the field. Spelled out as literals, so that the stylesheet build finds them. */
    protected readonly inputClasses = computed(() => {
        const size = this.size();
        return `${size ? INPUT_SIZE[size] : INPUT_SIZE_NORMAL} ${this.showErrorBorder() ? 'tumaet:border-state-danger' : 'tumaet:border-control-border'}`;
    });
    protected readonly showValidationMessage = computed(() => !this.hideValidationMessage() && this.showTextError());
    protected readonly describedBy = computed(() => {
        const ids = [this.showValidationMessage() ? `${this.inputId()}-error` : undefined, this.ariaDescribedBy()].filter(Boolean);
        return ids.length ? ids.join(' ') : null;
    });
    protected readonly placeholderKey = computed(() =>
        this.dateOnly() ? 'tumAetUi.datePicker.datePlaceholder' : this.timeOnly() ? 'tumAetUi.datePicker.timePlaceholder' : 'tumAetUi.datePicker.placeholder',
    );
    protected readonly dialogLabelKey = computed(() =>
        this.dateOnly() ? 'tumAetUi.datePicker.dateDialog' : this.timeOnly() ? 'tumAetUi.datePicker.timeDialog' : 'tumAetUi.datePicker.dialog',
    );
    protected readonly invalidMessageKey = computed(() =>
        this.dateOnly() ? 'tumAetUi.datePicker.invalidDate' : this.timeOnly() ? 'tumAetUi.datePicker.invalidTime' : 'tumAetUi.datePicker.invalid',
    );
    protected readonly openLabelKey = computed(() =>
        this.dateOnly() ? 'tumAetUi.datePicker.open' : this.timeOnly() ? 'tumAetUi.datePicker.openTime' : 'tumAetUi.datePicker.open',
    );
    protected readonly showClear = computed(() => !!this.inputText());
    // Empty, not '00', until a real time is committed - otherwise an unset required field reads as midnight, and
    // a user who wants midnight cannot commit it without first changing the shown value and changing it back.
    protected readonly displayHour = computed(() => (TIME_REGEX.test(this.timeText()) ? this.timeText().split(':')[0] : ''));
    protected readonly displayMinute = computed(() => (TIME_REGEX.test(this.timeText()) ? this.timeText().split(':')[1] : ''));

    constructor() {
        this.destroyRef.onDestroy(() => this.overlayRef?.dispose());
        effect(() => this.inputValidityChange.emit(this.isInputValid()));
        effect(() => {
            if (this.disabled()) {
                this.close();
            }
        });
        effect((onCleanup) => {
            if ((!this.inline() && !this.isOpen()) || !this.showNow() || this.disabled()) {
                return;
            }

            const min = this.min();
            const max = this.max();
            const firstDay = min && dayjs(min.toDate()).startOf('day');
            const afterLastDay = max && dayjs(max.toDate()).add(1, 'day').startOf('day');
            let timeout: ReturnType<typeof setTimeout>;
            const refresh = () => {
                const now = dayjs();
                this.nowAllowed.set(!isDayOutsideRange(now, min, max));
                // Only the first allowed midnight and the first excluded midnight can change availability.
                const next = firstDay?.isAfter(now) ? firstDay : afterLastDay;
                if (next?.isAfter(now)) {
                    // A timeout longer than a signed 32-bit delay would otherwise fire immediately.
                    timeout = setTimeout(refresh, Math.min(next.diff(now), 2_147_483_647));
                }
            };
            refresh();
            onCleanup(() => clearTimeout(timeout));
        });
        // Time-only mode has no calendar, so focus the hour field when the dialog opens.
        afterRenderEffect(() => {
            const field = this.hourField()?.nativeElement;
            if (field && this.pendingHourFocus) {
                this.pendingHourFocus = false;
                field.focus();
            }
        });
    }
    /** Whether the entered text parses successfully and the external `invalid` state is clear. */
    readonly isValid = computed(() => !this.invalid() && this.isInputValid());

    protected onInput(raw: string): void {
        this.isEditingText.set(true);
        this.inputText.set(raw);
        const parsed = parseDisplay(raw, this.timeOnly(), this.value(), this.dateOnly());
        if (parsed) {
            this.commit(parsed);
        } else if (!raw.trim()) {
            if (this.value() !== undefined) {
                this.value.set(undefined);
            } else {
                this.isInputValid.set(true);
            }
        } else {
            this.isInputValid.set(false);
        }
    }

    protected onBlur(raw: string): void {
        this.isEditingText.set(false);
        const trimmed = normalizeDisplayText(raw);
        const current = this.value();
        if (trimmed && !matchesDisplayFormat(trimmed, this.timeOnly(), this.dateOnly())) {
            this.isInputValid.set(false);
        } else if (trimmed && current && this.isInputValid()) {
            // Text that only differs in whitespace leaves the displayed value unchanged, so the binding does not rewrite the field.
            const field = this.dateInput()?.nativeElement;
            if (field) {
                field.value = formatDisplay(current, this.timeOnly(), this.dateOnly());
            }
        }
        this.touch.emit();
    }
    protected stepHour(delta: number): void {
        const { hour, minute } = this.currentTimeParts();
        this.commitTime((hour + delta + 24) % 24, minute);
    }

    protected stepMinute(delta: number): void {
        const { hour, minute } = this.currentTimeParts();
        this.commitTime(hour, (minute + delta + 60) % 60);
    }

    protected onHourInput(input: HTMLInputElement): void {
        const parsed = this.parseTimePart(input.value, 23);
        if (parsed === undefined) {
            input.value = this.displayHour();
            return;
        }
        this.commitTime(parsed, this.currentTimeParts().minute);
        input.value = this.displayHour();
    }

    protected onMinuteInput(input: HTMLInputElement): void {
        const parsed = this.parseTimePart(input.value, 59);
        if (parsed === undefined) {
            input.value = this.displayMinute();
            return;
        }
        this.commitTime(this.currentTimeParts().hour, parsed);
        input.value = this.displayMinute();
    }

    protected onTimeKeydown(event: KeyboardEvent, input: HTMLInputElement, field: 'hour' | 'minute'): void {
        const delta = event.key === 'ArrowUp' ? 1 : event.key === 'ArrowDown' ? -1 : 0;
        if (delta === 0) {
            return;
        }
        event.preventDefault();
        const { hour, minute } = this.currentTimeParts();
        if (field === 'hour') {
            const base = this.parseTimePart(input.value, 23) ?? hour;
            this.commitTime((base + delta + 24) % 24, minute);
            input.value = this.displayHour();
        } else {
            const base = this.parseTimePart(input.value, 59) ?? minute;
            this.commitTime(hour, (base + delta + 60) % 60);
            input.value = this.displayMinute();
        }
    }

    private currentTimeParts(): { hour: number; minute: number } {
        const text = this.timeText();
        if (!TIME_REGEX.test(text)) {
            return { hour: 0, minute: 0 };
        }
        const [hour, minute] = text.split(':').map(Number);
        return { hour, minute };
    }

    private parseTimePart(raw: string, max: number): number | undefined {
        const trimmed = raw.trim();
        if (!/^\d{1,2}$/.test(trimmed)) {
            return undefined;
        }
        const value = Number(trimmed);
        return value <= max ? value : undefined;
    }
    private commitTime(hour: number, minute: number): void {
        this.timeText.set(`${String(hour).padStart(2, '0')}:${String(minute).padStart(2, '0')}`);
        const base = this.value() ?? dayjs().startOf('day');
        this.commit(base.hour(hour).minute(minute).second(0).millisecond(0));
    }

    protected onDaySelect(day: dayjs.Dayjs): void {
        if (this.dateOnly()) {
            this.commit(day.startOf('day'));
            return;
        }
        const time = this.value() ?? dayjs().startOf('day');
        this.commit(combineDateAndTime(day, time));
    }

    protected selectNow(): void {
        const now = dayjs();
        if (!isDayOutsideRange(now, this.min(), this.max())) {
            this.replaceValue(now);
            this.close();
        }
    }

    protected clear(): void {
        this.isInputValid.set(true);
        this.inputText.set('');
        if (this.value() !== undefined) {
            this.value.set(undefined);
        }
        this.dateInput()?.nativeElement.focus();
    }

    protected toggle(): void {
        if (this.isOpen()) {
            this.close();
        } else {
            this.open();
        }
    }

    protected openFromInput(event: Event): void {
        event.preventDefault();
        this.open();
    }

    protected onFieldClick(): void {
        if (this.openOnClick()) {
            this.open();
        }
    }

    protected open(): void {
        if (this.isOpen() || this.disabled()) {
            return;
        }
        const trigger = this.triggerWrapper();
        if (!trigger) {
            return;
        }
        const anchor = this.value() ?? this.startAt() ?? this.nearestAllowedDay(dayjs());
        this.activeMonth.set(anchor.startOf('month'));
        const activeElement = this.document.activeElement;
        this.restoreFocusElement = activeElement && typeof (activeElement as HTMLElement).focus === 'function' ? (activeElement as HTMLElement) : undefined;
        this.overlayRef = this.overlayService.createConnectedOverlay(trigger, 'bottom', { hasBackdrop: true });
        this.overlayRef.attach(new TemplatePortal(this.panel(), this.viewContainerRef));
        this.overlayRef.backdropClick().subscribe(() => this.close());
        this.overlayRef.keydownEvents().subscribe((event) => {
            if (event.key === 'Escape') {
                // The Escape that closes the calendar must not also reach a dialog the field sits in.
                event.stopPropagation();
                this.close();
            }
        });
        this.pendingHourFocus = this.timeOnly();
        this.isOpen.set(true);
    }

    protected close(): void {
        if (!this.isOpen()) {
            return;
        }
        this.overlayRef?.dispose();
        this.overlayRef = undefined;
        this.isOpen.set(false);
        if (!this.disabled() && this.restoreFocusElement?.isConnected) {
            this.restoreFocusElement.focus();
        }
        this.restoreFocusElement = undefined;
    }

    private nearestAllowedDay(day: dayjs.Dayjs): dayjs.Dayjs {
        const min = this.min();
        const max = this.max();
        if (min && day.isBefore(min, 'day')) {
            return min;
        }
        if (max && day.isAfter(max, 'day')) {
            return max;
        }
        return day;
    }

    focus(options?: FocusOptions): void {
        this.dateInput()?.nativeElement.focus(options);
    }

    /**
     * Replaces the value from the outside and discards text that was typed but not committed, also when the new value
     * displays like the current one. Assigning the `value` model alone keeps invalid text in the field in that case,
     * because the draft is keyed by the displayed value, so a form reset or a preset that sets a value on purpose uses this.
     *
     * @param next the value to show, or undefined to empty the field
     */
    replaceValue(next: dayjs.Dayjs | undefined): void {
        this.isInputValid.set(true);
        this.inputText.set(next ? formatDisplay(next, this.timeOnly(), this.dateOnly()) : '');
        this.timeText.set(next?.format('HH:mm') ?? '');
        if (next) {
            this.activeMonth.set(next.startOf('month'));
        }
        this.value.set(next);
    }

    private commit(next: dayjs.Dayjs): void {
        this.isInputValid.set(true);
        if (valuesEqual(this.value(), next)) {
            this.inputText.set(formatDisplay(next, this.timeOnly(), this.dateOnly()));
            return;
        }
        this.activeMonth.set(next.startOf('month'));
        this.timeText.set(next.format('HH:mm'));
        this.value.set(next);
    }
}
