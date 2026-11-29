import { Component, signal } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { vi } from 'vitest';
import { By } from '@angular/platform-browser';
import { FormField, form, required } from '@angular/forms/signals';
import { FontAwesomeTestingModule } from '@fortawesome/angular-fontawesome/testing';
import dayjs from 'dayjs/esm';
import utc from 'dayjs/esm/plugin/utc';
import { TumAetUiDatePickerComponent } from './tumaet-ui-date-picker.component';

@Component({
    imports: [TumAetUiDatePickerComponent],
    template: `<tumaet-ui-date-picker [(value)]="value" />`,
})
class TwoWayHostComponent {
    value?: dayjs.Dayjs;
}

@Component({
    imports: [TumAetUiDatePickerComponent, FormField],
    template: `<tumaet-ui-date-picker [formField]="date" />`,
})
class SignalFormHostComponent {
    readonly model = signal<dayjs.Dayjs | undefined>(dayjs('2026-06-13T08:30'));
    readonly date = form(this.model, (path) => required(path));
}

@Component({
    imports: [TumAetUiDatePickerComponent],
    template: `<tumaet-ui-date-picker labelName="Release" [hideLabelName]="hideLabel()" inputId="release-date">
        <span tumAetUiDatePickerLabelAddon data-testid="label-addon">?</span>
    </tumaet-ui-date-picker>`,
})
class LabelAddonHostComponent {
    readonly hideLabel = signal(false);
}

describe('TumAetUiDatePickerComponent', () => {
    let component: TumAetUiDatePickerComponent;
    let fixture: ComponentFixture<TumAetUiDatePickerComponent>;

    beforeEach(async () => {
        vi.useFakeTimers({ toFake: ['Date'] });
        vi.setSystemTime(new Date('2026-07-15T12:00:00'));
        await TestBed.configureTestingModule({
            imports: [TumAetUiDatePickerComponent, FontAwesomeTestingModule],
        }).compileComponents();
        fixture = TestBed.createComponent(TumAetUiDatePickerComponent);
        component = fixture.componentInstance;
        fixture.detectChanges();
    });

    afterEach(() => {
        vi.unstubAllEnvs();
        vi.useRealTimers();
        vi.restoreAllMocks();
    });

    function input(): HTMLInputElement {
        return fixture.debugElement.query(By.css('input[type="text"]')).nativeElement;
    }

    it('uses the normal padding by default and the compact one for the small size', () => {
        expect(input().className).toContain('tumaet:py-2');
        expect(input().className).not.toContain('tumaet:text-sm');
        expect(fixture.nativeElement.classList).not.toContain('tumaet-ui-date-picker--small');

        fixture.componentRef.setInput('size', 'small');
        fixture.detectChanges();

        // a toolbar field: the text of a small input and less room, but still the end padding for the clear and calendar buttons
        expect(input().className).toContain('tumaet:text-sm');
        expect(input().className).toContain('tumaet:py-1.5');
        expect(input().className).toContain('tumaet:pe-16');
        expect(input().className).not.toContain('tumaet:py-2 ');
        expect(fixture.nativeElement.classList).toContain('tumaet-ui-date-picker--small');
    });

    it('keeps the error border when the size changes', () => {
        fixture.componentRef.setInput('size', 'small');
        fixture.componentRef.setInput('invalid', true);
        fixture.detectChanges();

        expect(input().className).toContain('tumaet:border-state-danger');
        expect(input().className).toContain('tumaet:text-sm');
    });

    it('reflects an external value as formatted text and is valid', () => {
        fixture.componentRef.setInput('value', dayjs('2026-06-13T08:30'));
        fixture.detectChanges();
        expect(input().value).toBe('13.06.2026 08:30');
        expect(component.isValid()).toBe(true);
    });

    it('parses typed text into the value', () => {
        input().value = '13.06.2026 09:15';
        input().dispatchEvent(new Event('input'));
        expect(component.value()?.format('DD.MM.YYYY HH:mm')).toBe('13.06.2026 09:15');
        expect(component.isValid()).toBe(true);
    });

    it('flags invalid typed text without changing the value or wiping the text', () => {
        fixture.componentRef.setInput('value', dayjs('2026-06-13T08:30'));
        fixture.detectChanges();
        input().value = '13.06.2026 08:30xx';
        input().dispatchEvent(new Event('input'));
        expect(component.isValid()).toBe(false);
        expect(component.value()?.format('DD.MM.YYYY HH:mm')).toBe('13.06.2026 08:30');
        expect(input().value).toBe('13.06.2026 08:30xx');
    });

    it('defers text errors until blur without allowing an incomplete date to be submitted', () => {
        fixture.componentRef.setInput('validateOnBlur', true);
        fixture.detectChanges();
        input().value = '13.06.';
        input().dispatchEvent(new Event('input'));
        fixture.detectChanges();
        expect(component.isValid()).toBe(false);
        expect(input().getAttribute('aria-invalid')).toBe('false');
        expect(fixture.nativeElement.querySelector('[role="alert"]')).toBeNull();

        input().dispatchEvent(new Event('blur'));
        fixture.detectChanges();
        expect(input().getAttribute('aria-invalid')).toBe('true');
        expect(fixture.nativeElement.querySelector('[role="alert"]')).not.toBeNull();

        input().value = '13.06.2026 09:15';
        input().dispatchEvent(new Event('input'));
        input().dispatchEvent(new Event('blur'));
        fixture.detectChanges();
        expect(component.isValid()).toBe(true);
        expect(fixture.nativeElement.querySelector('[role="alert"]')).toBeNull();
    });

    it('clears the value and the displayed text', () => {
        fixture.componentRef.setInput('value', dayjs('2026-06-13T08:30'));
        fixture.detectChanges();
        const clear = fixture.debugElement.query(By.css('button[aria-label="Clear date"]')).nativeElement as HTMLButtonElement;
        clear.focus();
        clear.click();
        fixture.detectChanges();
        expect(component.value()).toBeUndefined();
        expect(input().value).toBe('');
        expect(document.activeElement).toBe(input());
    });

    it('re-validates when the value changes externally after invalid input', () => {
        input().value = 'garbage';
        input().dispatchEvent(new Event('input'));
        expect(component.isValid()).toBe(false);
        fixture.componentRef.setInput('value', dayjs('2026-06-13T08:30'));
        fixture.detectChanges();
        expect(component.isValid()).toBe(true);
        expect(input().value).toBe('13.06.2026 08:30');
    });

    it('does not wipe in-progress invalid text when the value is re-supplied as an equal-but-fresh instance', () => {
        fixture.componentRef.setInput('value', dayjs('2026-06-13T08:30'));
        fixture.detectChanges();
        input().value = '13.06.2026 08:30xx';
        input().dispatchEvent(new Event('input'));
        expect(component.isValid()).toBe(false);
        fixture.componentRef.setInput('value', dayjs('2026-06-13T08:30'));
        fixture.detectChanges();
        expect(component.isValid()).toBe(false);
        expect(input().value).toBe('13.06.2026 08:30xx');
    });

    describe('replaceValue', () => {
        function type(text: string) {
            input().value = text;
            input().dispatchEvent(new Event('input'));
            fixture.detectChanges();
        }

        it('discards invalid text even when the new value displays like the current one', () => {
            fixture.componentRef.setInput('value', dayjs('2026-06-13T08:30'));
            fixture.detectChanges();
            type('13.06.2026 08:30xx');
            expect(component.isValid()).toBe(false);

            component.replaceValue(dayjs('2026-06-13T08:30'));
            fixture.detectChanges();

            expect(component.isValid()).toBe(true);
            expect(input().value).toBe('13.06.2026 08:30');
        });

        it('discards invalid text typed into an empty picker when it is emptied again', () => {
            type('garbage');
            expect(component.isValid()).toBe(false);

            component.replaceValue(undefined);
            fixture.detectChanges();

            expect(component.isValid()).toBe(true);
            expect(input().value).toBe('');
            expect(component.value()).toBeUndefined();
        });

        it('shows and reports a different value', () => {
            const emitted: boolean[] = [];
            component.inputValidityChange.subscribe((valid) => emitted.push(valid));
            type('garbage');

            component.replaceValue(dayjs('2026-08-01T10:00'));
            fixture.detectChanges();

            expect(input().value).toBe('01.08.2026 10:00');
            expect(component.value()?.format('YYYY-MM-DD HH:mm')).toBe('2026-08-01 10:00');
            expect(emitted.at(-1)).toBe(true);
        });
    });

    it('exposes external invalid state to assistive technology', () => {
        fixture.componentRef.setInput('invalid', true);
        fixture.detectChanges();
        expect(input().getAttribute('aria-invalid')).toBe('true');
        expect(component.isValid()).toBe(false);
    });

    it('leaves explaining an external error to the consumer and describes only text that is not a date', () => {
        fixture.componentRef.setInput('invalid', true);
        fixture.detectChanges();
        expect(fixture.debugElement.query(By.css('[role="alert"]'))).toBeNull();
        expect(input().getAttribute('aria-describedby')).toBeNull();

        input().value = 'not a date';
        input().dispatchEvent(new Event('input'));
        input().dispatchEvent(new Event('blur'));
        fixture.detectChanges();
        expect(fixture.debugElement.query(By.css('[role="alert"]'))).not.toBeNull();
        expect(input().getAttribute('aria-describedby')).toBe(`${input().id}-error`);
    });

    it('points to the description the consumer gives for an external error', () => {
        fixture.componentRef.setInput('invalid', true);
        fixture.componentRef.setInput('ariaDescribedBy', 'range-error');
        fixture.detectChanges();
        expect(input().getAttribute('aria-describedby')).toBe('range-error');

        input().value = 'not a date';
        input().dispatchEvent(new Event('input'));
        input().dispatchEvent(new Event('blur'));
        fixture.detectChanges();
        expect(input().getAttribute('aria-describedby')).toBe(`${input().id}-error range-error`);
    });

    it('emits text-input validity independently of external invalid state', () => {
        const validityChanges = vi.fn();
        component.inputValidityChange.subscribe(validityChanges);
        fixture.componentRef.setInput('invalid', true);
        fixture.detectChanges();

        input().value = 'not a date';
        input().dispatchEvent(new Event('input'));
        fixture.detectChanges();
        expect(component.isValid()).toBe(false);

        input().value = '13.06.2026 09:15';
        input().dispatchEvent(new Event('input'));
        fixture.detectChanges();
        expect(component.isValid()).toBe(false);
        expect(validityChanges).toHaveBeenCalledWith(false);
        expect(validityChanges).toHaveBeenLastCalledWith(true);
    });

    it('opens the calendar overlay on trigger click and closes via Done', () => {
        const trigger = fixture.debugElement.query(By.css('button[aria-haspopup="dialog"]')).nativeElement as HTMLButtonElement;
        trigger.focus();
        trigger.click();
        fixture.detectChanges();
        const dialog = document.querySelector('[role="dialog"]');
        expect(dialog).not.toBeNull();
        expect(dialog?.getAttribute('aria-modal')).toBe('true');
        expect(dialog?.getAttribute('aria-label')).toBe('Choose date and time');
        expect(input().getAttribute('role')).toBe('combobox');
        expect(input().getAttribute('aria-expanded')).toBe('true');
        expect(input().getAttribute('aria-controls')).toBe(dialog?.id);
        pickerButton('Done')!.click();
        fixture.detectChanges();
        expect(document.querySelector('tumaet-ui-calendar')).toBeNull();
        expect(document.activeElement).toBe(trigger);
    });

    function pickerButton(label: string, container: ParentNode = document.querySelector('[role="dialog"]')!): HTMLButtonElement | undefined {
        return Array.from(container.querySelectorAll<HTMLButtonElement>('button')).find((button) => button.textContent.trim() === label);
    }

    it('selects the current instant at click time and closes the dialog', () => {
        fixture.componentRef.setInput('value', dayjs('2026-07-15T14:37:00'));
        openPanel();
        vi.setSystemTime(new Date('2026-07-15T14:37:26.123'));

        pickerButton('Now')!.click();
        fixture.detectChanges();

        expect(component.value()?.valueOf()).toBe(Date.now());
        expect(input().value).toBe('15.07.2026 14:37');
        expect(input().getAttribute('aria-expanded')).toBe('false');
    });

    it('selects Now in a combined inline picker and honors its disabled state', () => {
        fixture.componentRef.setInput('inline', true);
        fixture.componentRef.setInput('disabled', true);
        fixture.detectChanges();
        const button = pickerButton('Now', fixture.nativeElement)!;
        expect(button.disabled).toBe(true);
        button.click();
        expect(component.value()).toBeUndefined();

        fixture.componentRef.setInput('disabled', false);
        fixture.detectChanges();
        button.click();
        expect(component.value()?.valueOf()).toBe(Date.now());
    });

    it.each([
        ['America/Los_Angeles', 'min', '2026-07-16T05:00:00Z', '2026-07-16T12:00:00Z'],
        ['Europe/Berlin', 'max', '2026-07-15T22:30:00Z', '2026-07-15T12:00:00Z'],
    ] as const)('respects the local calendar day in %s for a UTC %s', (timezone, bound, now, limit) => {
        vi.stubEnv('TZ', timezone);
        dayjs.extend(utc);
        vi.setSystemTime(new Date(now));
        fixture.componentRef.setInput(bound, dayjs.utc(limit));
        openPanel();

        const button = pickerButton('Now')!;
        expect(button.disabled).toBe(true);
        button.click();
        expect(component.value()).toBeUndefined();
    });

    it.each([
        ['min', '2026-07-16'],
        ['max', '2026-07-14'],
    ] as const)('disables Now when today is outside the %s date', (bound, date) => {
        fixture.componentRef.setInput(bound, dayjs(date));
        openPanel();
        const button = pickerButton('Now')!;
        expect(button.disabled).toBe(true);
        button.click();
        expect(component.value()).toBeUndefined();
    });

    it.each([
        ['min', '2026-07-16', true],
        ['max', '2026-07-15', false],
    ] as const)('updates Now when the open picker crosses its %s day boundary', async (bound, date, disabledBeforeMidnight) => {
        vi.useRealTimers();
        vi.useFakeTimers({ toFake: ['Date', 'setTimeout', 'clearTimeout'] });
        vi.setSystemTime(new Date('2026-07-15T23:59:59'));
        fixture.componentRef.setInput(bound, dayjs(date));
        openPanel();
        const button = pickerButton('Now')!;
        expect(button.disabled).toBe(disabledBeforeMidnight);

        await vi.advanceTimersByTimeAsync(1100);
        await fixture.whenStable();

        expect(button.disabled).toBe(!disabledBeforeMidnight);
    });

    describe('startAt', () => {
        function openedMonthLabel(): string | undefined {
            fixture.debugElement.query(By.css('button[aria-haspopup="dialog"]')).nativeElement.click();
            fixture.detectChanges();
            return document.querySelector('tumaet-ui-calendar [role="grid"]')?.getAttribute('aria-label') ?? undefined;
        }

        it('opens the calendar on the current month when nothing is set', () => {
            expect(openedMonthLabel()).toContain('July');
        });

        it('opens an empty picker on the month startAt names', () => {
            fixture.componentRef.setInput('startAt', dayjs('2026-12-24T10:00'));
            fixture.detectChanges();
            expect(openedMonthLabel()).toContain('December');
        });

        it('lets a held value win over startAt', () => {
            fixture.componentRef.setInput('startAt', dayjs('2026-12-24T10:00'));
            fixture.componentRef.setInput('value', dayjs('2026-03-02T10:00'));
            fixture.detectChanges();
            expect(openedMonthLabel()).toContain('March');
        });
    });

    describe('min and max', () => {
        const openCalendar = () => {
            fixture.debugElement.query(By.css('button[aria-haspopup="dialog"]')).nativeElement.click();
            fixture.detectChanges();
        };
        const dayButton = (iso: string) => document.querySelector(`tumaet-ui-calendar button[data-date="${iso}"]`) as HTMLButtonElement;

        it('limits the days of the calendar to the range', () => {
            fixture.componentRef.setInput('min', dayjs('2026-07-20'));
            fixture.componentRef.setInput('max', dayjs('2026-07-25'));
            fixture.detectChanges();
            openCalendar();

            expect(dayButton('2026-07-19').getAttribute('aria-disabled')).toBe('true');
            expect(dayButton('2026-07-20').getAttribute('aria-disabled')).toBeNull();
            expect(dayButton('2026-07-26').getAttribute('aria-disabled')).toBe('true');

            dayButton('2026-07-19').click();
            fixture.detectChanges();
            expect(component.value()).toBeUndefined();

            dayButton('2026-07-22').click();
            fixture.detectChanges();
            expect(component.value()?.format('YYYY-MM-DD')).toBe('2026-07-22');
        });

        it('opens an empty picker on the month of min when today lies before it', () => {
            fixture.componentRef.setInput('min', dayjs('2026-11-03'));
            fixture.detectChanges();
            openCalendar();

            expect(document.querySelector('tumaet-ui-calendar [role="grid"]')?.getAttribute('aria-label')).toContain('November');
        });

        it('opens an empty picker on the month of max when today lies after it', () => {
            fixture.componentRef.setInput('max', dayjs('2026-02-10'));
            fixture.detectChanges();
            openCalendar();

            expect(document.querySelector('tumaet-ui-calendar [role="grid"]')?.getAttribute('aria-label')).toContain('February');
        });

        it('does not reject text typed outside the range, which is the consumer to judge', () => {
            fixture.componentRef.setInput('min', dayjs('2026-07-20'));
            fixture.detectChanges();

            input().value = '01.07.2026 10:00';
            input().dispatchEvent(new Event('input'));
            fixture.detectChanges();

            expect(component.value()?.format('YYYY-MM-DD')).toBe('2026-07-01');
        });
    });

    it('closes only the calendar on Escape, so a dialog around the field stays open', () => {
        const reachedDocument = vi.fn();
        document.addEventListener('keydown', reachedDocument);
        const trigger = fixture.debugElement.query(By.css('button[aria-haspopup="dialog"]')).nativeElement as HTMLButtonElement;
        trigger.click();
        fixture.detectChanges();
        expect(document.querySelector('[role="dialog"]')).not.toBeNull();

        document.querySelector('[role="dialog"]')!.dispatchEvent(new KeyboardEvent('keydown', { key: 'Escape', bubbles: true }));
        fixture.detectChanges();
        document.removeEventListener('keydown', reachedDocument);

        expect(document.querySelector('[role="dialog"]')).toBeNull();
        expect(reachedDocument).not.toHaveBeenCalled();
    });

    it('keeps the calendar icon out of the tab order because the input opens the same dialog', () => {
        const trigger = fixture.debugElement.query(By.css('button[aria-haspopup="dialog"]')).nativeElement as HTMLButtonElement;
        expect(trigger.tabIndex).toBe(-1);
    });

    it('opens the calendar from the input with ArrowDown', () => {
        input().dispatchEvent(new KeyboardEvent('keydown', { key: 'ArrowDown', bubbles: true, cancelable: true }));
        fixture.detectChanges();
        expect(document.querySelector('[role="dialog"]')).not.toBeNull();
    });

    it('opens the calendar when the input itself is clicked and openOnClick is set', () => {
        fixture.componentRef.setInput('openOnClick', true);
        fixture.detectChanges();
        input().dispatchEvent(new MouseEvent('click', { bubbles: true }));
        fixture.detectChanges();
        expect(document.querySelector('[role="dialog"]')).not.toBeNull();
    });

    it('does not open on input click by default, so the field can be typed into', () => {
        input().dispatchEvent(new MouseEvent('click', { bubbles: true }));
        fixture.detectChanges();
        expect(document.querySelector('[role="dialog"]')).toBeNull();
    });

    it('rejects trailing garbage on blur', () => {
        input().value = '13.06.2026 08:30 and more';
        input().dispatchEvent(new Event('blur'));
        expect(component.isValid()).toBe(false);
    });

    it('sets the value to undefined when the input is emptied', () => {
        fixture.componentRef.setInput('value', dayjs('2026-06-13T08:30'));
        fixture.detectChanges();
        input().value = '';
        input().dispatchEvent(new Event('input'));
        expect(component.value()).toBeUndefined();
    });

    function openPanel(): void {
        fixture.debugElement.query(By.css('button[aria-haspopup="dialog"]')).nativeElement.click();
        fixture.detectChanges();
    }

    function timeField(label: 'Hour' | 'Minute'): HTMLInputElement {
        return document.querySelector(`[role="dialog"] input[aria-label="${label}"]`) as HTMLInputElement;
    }

    it('updates and normalizes typed hours and minutes', () => {
        fixture.componentRef.setInput('value', dayjs('2026-06-13T08:30'));
        fixture.detectChanges();
        openPanel();
        timeField('Hour').value = '9';
        timeField('Hour').dispatchEvent(new Event('change'));
        timeField('Minute').value = '5';
        timeField('Minute').dispatchEvent(new Event('change'));
        expect(component.value()?.format('DD.MM.YYYY HH:mm')).toBe('13.06.2026 09:05');
        expect(timeField('Hour').value).toBe('09');
        expect(timeField('Minute').value).toBe('05');
    });

    it('wraps spinner steps without changing the day', () => {
        fixture.componentRef.setInput('value', dayjs('2026-06-13T23:00'));
        fixture.detectChanges();
        openPanel();
        (document.querySelector('button[aria-label="Increment hour"]') as HTMLButtonElement).click();
        (document.querySelector('button[aria-label="Decrement minute"]') as HTMLButtonElement).click();
        expect(component.value()?.format('DD.MM.YYYY HH:mm')).toBe('13.06.2026 00:59');
    });

    it('steps from an uncommitted field value with the arrow keys', () => {
        fixture.componentRef.setInput('value', dayjs('2026-06-13T08:30'));
        fixture.detectChanges();
        openPanel();
        timeField('Hour').value = '10';
        timeField('Hour').dispatchEvent(new KeyboardEvent('keydown', { key: 'ArrowUp' }));
        expect(component.value()?.format('HH:mm')).toBe('11:30');
        expect(timeField('Hour').value).toBe('11');
    });

    it('selects a day from the calendar overlay', () => {
        fixture.debugElement.query(By.css('button[aria-haspopup="dialog"]')).nativeElement.click();
        fixture.detectChanges();
        (document.querySelector('td[role="gridcell"] button') as HTMLElement).click();
        expect(component.value()).toBeDefined();
        expect(component.value()?.format('HH:mm')).toBe('00:00');
    });

    it('does not open when disabled', () => {
        fixture.componentRef.setInput('disabled', true);
        fixture.detectChanges();
        fixture.debugElement.query(By.css('button[aria-haspopup="dialog"]')).nativeElement.click();
        fixture.detectChanges();
        expect(document.querySelector('tumaet-ui-calendar')).toBeNull();
    });

    it('closes the overlay when the control is disabled while the panel is open', () => {
        fixture.debugElement.query(By.css('button[aria-haspopup="dialog"]')).nativeElement.click();
        fixture.detectChanges();
        expect(document.querySelector('tumaet-ui-calendar')).not.toBeNull();
        fixture.componentRef.setInput('disabled', true);
        fixture.detectChanges();
        expect(document.querySelector('tumaet-ui-calendar')).toBeNull();
    });

    it('bases the date on today, not the 1st of the month, when the time is set on an empty picker', () => {
        expect(component.value()).toBeUndefined();
        openPanel();
        timeField('Hour').value = '10';
        timeField('Hour').dispatchEvent(new Event('change'));
        timeField('Minute').value = '45';
        timeField('Minute').dispatchEvent(new Event('change'));
        expect(component.value()?.format('YYYY-MM-DD')).toBe(dayjs().format('YYYY-MM-DD'));
        expect(component.value()?.format('HH:mm')).toBe('10:45');
    });

    it('accepts a non-breaking space between date and time and shows the text the way the picker writes it', () => {
        input().value = '13.06.2026\u00a009:15';
        input().dispatchEvent(new Event('input'));
        input().dispatchEvent(new FocusEvent('blur'));
        fixture.detectChanges();

        expect(component.isValid()).toBe(true);
        expect(component.value()?.format('DD.MM.YYYY HH:mm')).toBe('13.06.2026 09:15');
        expect(input().value).toBe('13.06.2026 09:15');
    });

    it('rewrites text that only differs in whitespace from the committed value', () => {
        fixture.componentRef.setInput('value', dayjs('2026-06-13T09:15'));
        fixture.detectChanges();
        input().value = '  13.06.2026 09:15 ';
        input().dispatchEvent(new Event('input'));
        input().dispatchEvent(new FocusEvent('blur'));
        fixture.detectChanges();

        expect(component.isValid()).toBe(true);
        expect(input().value).toBe('13.06.2026 09:15');
    });

    it('marks the host with its mode, so the minimum width of a date or time field follows its text', () => {
        const host = fixture.nativeElement as HTMLElement;
        expect(host.classList.contains('tumaet-ui-date-picker--date-only')).toBe(false);
        fixture.componentRef.setInput('dateOnly', true);
        fixture.detectChanges();
        expect(host.classList.contains('tumaet-ui-date-picker--date-only')).toBe(true);
        fixture.componentRef.setInput('dateOnly', false);
        fixture.componentRef.setInput('timeOnly', true);
        fixture.detectChanges();
        expect(host.classList.contains('tumaet-ui-date-picker--time-only')).toBe(true);
        fixture.componentRef.setInput('timeOnly', false);
        fixture.componentRef.setInput('inline', true);
        fixture.detectChanges();
        expect(host.classList.contains('tumaet-ui-date-picker--inline')).toBe(true);
    });

    describe('label addon', () => {
        it('shows the projected element on the label row, before the time-zone indicator', () => {
            const hostFixture = TestBed.createComponent(LabelAddonHostComponent);
            hostFixture.detectChanges();

            const addon = hostFixture.debugElement.query(By.css('[data-testid="label-addon"]')).nativeElement as HTMLElement;
            const label = hostFixture.debugElement.query(By.css('label')).nativeElement as HTMLLabelElement;
            const zone = hostFixture.debugElement.query(By.css('[role="img"][tabindex="0"]')).nativeElement as HTMLElement;
            expect(addon.parentElement).toBe(label.parentElement);
            expect(label.nextElementSibling).toBe(addon);
            expect(addon.nextElementSibling).toBe(zone);
        });

        it('drops the projected element together with a hidden label', () => {
            const hostFixture = TestBed.createComponent(LabelAddonHostComponent);
            hostFixture.componentInstance.hideLabel.set(true);
            hostFixture.detectChanges();

            expect(hostFixture.debugElement.query(By.css('[data-testid="label-addon"]'))).toBeNull();
        });
    });

    it('renders the timezone warning by default and hides it when disabled', () => {
        expect(fixture.debugElement.query(By.css('[role="img"][tabindex="0"]'))).not.toBeNull();
        fixture.componentRef.setInput('shouldDisplayTimeZoneWarning', false);
        fixture.detectChanges();
        expect(fixture.debugElement.query(By.css('[role="img"][tabindex="0"]'))).toBeNull();
    });

    it('exposes the timezone warning to keyboard and screen-reader users', () => {
        const warning = fixture.debugElement.query(By.css('[role="img"][tabindex="0"]')).nativeElement as HTMLElement;
        expect(warning.getAttribute('tabindex')).toBe('0');
        expect(warning.getAttribute('role')).toBe('img');
        expect(warning.getAttribute('aria-label')).toBeTruthy();
    });

    describe('inline', () => {
        beforeEach(() => {
            fixture.componentRef.setInput('inline', true);
            fixture.componentRef.setInput('timeOnly', true);
            fixture.detectChanges();
        });

        const hour = () => document.querySelector('input[aria-label="Hour"]') as HTMLInputElement;
        const minute = () => document.querySelector('input[aria-label="Minute"]') as HTMLInputElement;

        it('names the inline group and marks the time inputs required for assistive technology', () => {
            fixture.componentRef.setInput('ariaLabelledBy', 'external-label');
            fixture.componentRef.setInput('ariaRequired', true);
            fixture.detectChanges();

            const group = document.querySelector('[role="group"][aria-labelledby="external-label"]');
            expect(group).not.toBeNull();
            // aria-required is not honored on role="group"; it belongs on the actual textboxes.
            expect(group?.hasAttribute('aria-required')).toBe(false);
            expect(hour().getAttribute('aria-required')).toBe('true');
            expect(minute().getAttribute('aria-required')).toBe('true');
        });

        it('shows the steppers with no text field, trigger icon, or overlay', () => {
            // The date field is the combobox; the numeric stepper inputs are type=text too, so match the role.
            expect(fixture.debugElement.query(By.css('input[role="combobox"]'))).toBeNull();
            expect(document.querySelector('button[aria-haspopup="dialog"]')).toBeNull();
            expect(document.querySelector('[role="dialog"]')).toBeNull();
            expect(hour()).not.toBeNull();
            expect(minute()).not.toBeNull();
        });

        it('leaves the steppers empty until a value is committed, so an unset field does not read as 00:00', () => {
            expect(component.value()).toBeUndefined();
            expect(hour().value).toBe('');
            expect(minute().value).toBe('');
        });

        it('reflects an external value in the steppers', () => {
            fixture.componentRef.setInput('value', dayjs('2026-06-13T08:30'));
            fixture.detectChanges();

            expect(hour().value).toBe('08');
            expect(minute().value).toBe('30');
        });

        it('emits a value when a stepper is used', () => {
            (document.querySelector('button[aria-label="Increment hour"]') as HTMLButtonElement).click();
            fixture.detectChanges();

            // Empty picker starts from the fixed clock's day at midnight, so one step up is 01:00.
            expect(component.value()?.format('DD.MM.YYYY HH:mm')).toBe('15.07.2026 01:00');
        });
    });

    describe('dateOnly', () => {
        beforeEach(() => {
            fixture.componentRef.setInput('dateOnly', true);
            fixture.detectChanges();
        });

        it('shows an existing value as a date on its own', () => {
            fixture.componentRef.setInput('value', dayjs('2026-06-13T08:30'));
            fixture.detectChanges();
            expect(input().value).toBe('13.06.2026');
        });

        it('parses a typed date and keeps it at the start of the day', () => {
            input().value = '13.06.2026';
            input().dispatchEvent(new Event('input'));
            expect(component.value()?.format('DD.MM.YYYY HH:mm')).toBe('13.06.2026 00:00');
        });

        it('rejects a date and time, because that is not what this field accepts', () => {
            input().value = '13.06.2026 09:15';
            input().dispatchEvent(new Event('input'));
            expect(component.isValid()).toBe(false);
        });

        it('opens a dialog with a calendar and no time steppers', () => {
            fixture.debugElement.query(By.css('button[aria-haspopup="dialog"]')).nativeElement.click();
            fixture.detectChanges();
            expect(document.querySelector('tumaet-ui-calendar')).not.toBeNull();
            expect(document.querySelector('[role="dialog"] input[aria-label="Hour"]')).toBeNull();
            expect(pickerButton('Now')).toBeUndefined();
        });
    });

    describe('timeOnly', () => {
        beforeEach(() => {
            fixture.componentRef.setInput('timeOnly', true);
            fixture.detectChanges();
        });

        it('shows an existing value as a time on its own', () => {
            fixture.componentRef.setInput('value', dayjs('2026-06-13T08:30'));
            fixture.detectChanges();

            expect(input().value).toBe('08:30');
        });

        it('keeps the date it already had and changes only the time', () => {
            fixture.componentRef.setInput('value', dayjs('2026-06-13T08:30'));
            fixture.detectChanges();

            input().value = '09:15';
            input().dispatchEvent(new Event('input'));

            expect(component.value()?.format('DD.MM.YYYY HH:mm')).toBe('13.06.2026 09:15');
            expect(component.isValid()).toBe(true);
        });

        it("puts a time typed into an empty field on today's date", () => {
            input().value = '07:45';
            input().dispatchEvent(new Event('input'));

            expect(component.value()?.format('DD.MM.YYYY HH:mm')).toBe('15.07.2026 07:45');
        });

        it('rejects a full date and time, because that is not what this field accepts', () => {
            input().value = '13.06.2026 09:15';
            input().dispatchEvent(new Event('input'));

            expect(component.isValid()).toBe(false);
            expect(component.value()).toBeUndefined();
        });

        it('flags an incomplete time on blur', () => {
            input().value = '9:1';
            input().dispatchEvent(new Event('input'));
            input().dispatchEvent(new FocusEvent('blur'));
            fixture.detectChanges();

            expect(component.isValid()).toBe(false);
            expect(input().getAttribute('aria-invalid')).toBe('true');
        });

        it('opens a dialog with the clock and no calendar', () => {
            openPanel();

            const dialog = document.querySelector('[role="dialog"]')!;
            expect(dialog.getAttribute('aria-label')).toBe('Choose time');
            expect(pickerButton('Now')).toBeUndefined();
            expect(dialog.querySelector('tumaet-ui-calendar')).toBeNull();
            expect(timeField('Hour')).not.toBeNull();
            expect(timeField('Minute')).not.toBeNull();
        });

        it('moves focus into the dialog, which has no calendar to take it', async () => {
            openPanel();
            // The focus trap waits for the overlay content to settle before it captures focus.
            await fixture.whenStable();

            expect(document.activeElement).toBe(timeField('Hour'));
        });

        it('commits a time stepped in the dialog back to the field', () => {
            fixture.componentRef.setInput('value', dayjs('2026-06-13T08:30'));
            fixture.detectChanges();
            openPanel();

            timeField('Hour').value = '10';
            timeField('Hour').dispatchEvent(new Event('change'));
            fixture.detectChanges();

            expect(component.value()?.format('DD.MM.YYYY HH:mm')).toBe('13.06.2026 10:30');
            expect(input().value).toBe('10:30');
        });

        it('says the time is invalid rather than the date and time', () => {
            input().value = 'nonsense';
            input().dispatchEvent(new Event('input'));
            fixture.detectChanges();

            expect(fixture.debugElement.query(By.css('[role="alert"]')).nativeElement.textContent.trim()).toBe('Enter a valid time.');
        });
    });

    describe('two-way [(value)] binding', () => {
        function hostInput(host: ComponentFixture<TwoWayHostComponent>): HTMLInputElement {
            return host.debugElement.query(By.css('input[type="text"]')).nativeElement;
        }

        it('writes a committed value back to the parent', () => {
            const host = TestBed.createComponent(TwoWayHostComponent);
            host.detectChanges();
            const inp = hostInput(host);
            inp.value = '13.06.2026 09:15';
            inp.dispatchEvent(new Event('input'));
            host.detectChanges();
            expect(host.componentInstance.value?.format('DD.MM.YYYY HH:mm')).toBe('13.06.2026 09:15');
        });

        it('does not wipe the typed text on an invalid edit', () => {
            const host = TestBed.createComponent(TwoWayHostComponent);
            host.componentInstance.value = dayjs('2026-06-13T08:30');
            host.detectChanges();
            const inp = hostInput(host);
            inp.value = '13.06.2026 08:3';
            inp.dispatchEvent(new Event('input'));
            host.detectChanges();
            expect(inp.value).toBe('13.06.2026 08:3');
            expect(host.componentInstance.value?.format('DD.MM.YYYY HH:mm')).toBe('13.06.2026 08:30');
        });
    });

    it('integrates value, touch, and focus with Signal Forms', () => {
        const host = TestBed.createComponent(SignalFormHostComponent);
        host.detectChanges();
        const picker = host.debugElement.query(By.directive(TumAetUiDatePickerComponent));
        const field = picker.injector.get(FormField);
        const dateInput = picker.query(By.css('input[type="text"]')).nativeElement as HTMLInputElement;

        expect(dateInput.value).toBe('13.06.2026 08:30');
        expect(host.componentInstance.date().touched()).toBe(false);

        host.componentInstance.model.set(undefined);
        host.detectChanges();
        expect(dateInput.getAttribute('aria-invalid')).toBe('true');

        host.componentInstance.model.set(dayjs('2026-06-13T08:30'));
        host.detectChanges();
        field.focus();
        expect(document.activeElement).toBe(dateInput);
        dateInput.dispatchEvent(new FocusEvent('blur'));
        host.detectChanges();
        expect(host.componentInstance.date().touched()).toBe(true);

        dateInput.value = '14.06.2026 09:45';
        dateInput.dispatchEvent(new Event('input'));
        host.detectChanges();
        expect(host.componentInstance.model()?.format('DD.MM.YYYY HH:mm')).toBe('14.06.2026 09:45');
    });
});
