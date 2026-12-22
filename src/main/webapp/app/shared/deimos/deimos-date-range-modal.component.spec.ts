import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { TranslateService } from '@ngx-translate/core';
import dayjs from 'dayjs/esm';

import { DeimosDateRangeModalComponent } from 'app/shared/deimos/deimos-date-range-modal.component';
import { ProfileInfo } from 'app/core/layouts/profiles/profile-info.model';
import { ProfileService } from 'app/core/layouts/profiles/shared/profile.service';
import { MockTranslateService } from 'test/helpers/mocks/service/mock-translate.service';

describe('DeimosDateRangeModalComponent', () => {
    let fixture: ComponentFixture<DeimosDateRangeModalComponent>;
    let component: DeimosDateRangeModalComponent;
    let deimosMaxWindowDays: number | undefined;

    function createComponent() {
        fixture = TestBed.createComponent(DeimosDateRangeModalComponent);
        component = fixture.componentInstance;
        fixture.componentRef.setInput('titleTranslationKey', 'artemisApp.deimos.modal.title.course');
        fixture.detectChanges();
    }

    beforeEach(async () => {
        deimosMaxWindowDays = 31;
        await TestBed.configureTestingModule({
            imports: [DeimosDateRangeModalComponent],
            providers: [
                { provide: TranslateService, useClass: MockTranslateService },
                // The limit comes from the server's info endpoint, so client and server cannot disagree about it.
                { provide: ProfileService, useValue: { getProfileInfo: () => ({ deimosMaxWindowDays }) as ProfileInfo } },
            ],
        }).compileComponents();

        createComponent();
    });

    afterEach(() => {
        vi.restoreAllMocks();
    });

    it('enables submission when the selected end passes without another edit', () => {
        vi.useFakeTimers({ toFake: ['Date', 'setTimeout', 'clearTimeout'] });
        try {
            component.open(dayjs().subtract(1, 'day'), dayjs().add(1, 'minute'));
            fixture.detectChanges();
            vi.advanceTimersByTime(59_999);
            expect(component.isSubmitDisabled()).toBe(true);
            vi.advanceTimersByTime(1);
            expect(component.isSubmitDisabled()).toBe(false);
        } finally {
            vi.useRealTimers();
        }
    });

    it('should disable submit when dates are missing', () => {
        expect(component.isSubmitDisabled()).toBe(true);
    });

    it('should disable submit when from is after to', () => {
        component.fromDate.set(dayjs('2026-01-10T12:00:00Z'));
        component.toDate.set(dayjs('2026-01-01T12:00:00Z'));

        expect(component.isOrderInvalid()).toBe(true);
        expect(component.isSubmitDisabled()).toBe(true);
    });

    it('should disable submit when window exceeds maxWindowDays', () => {
        component.fromDate.set(dayjs('2026-01-01T00:00:00Z'));
        component.toDate.set(dayjs('2026-02-15T00:00:00Z'));

        expect(component.isWindowTooLarge()).toBe(true);
        expect(component.isSubmitDisabled()).toBe(true);
    });

    it('should allow a window of exactly maxWindowDays', () => {
        component.fromDate.set(dayjs('2026-01-01T00:00:00Z'));
        component.toDate.set(dayjs('2026-02-01T00:00:00Z'));

        // The server permits exactly 31 * 24h (Duration.between(from, to) > Duration.ofDays(31)), so the client must too.
        expect(component.isWindowTooLarge()).toBe(false);
        expect(component.isSubmitDisabled()).toBe(false);
    });

    it('should reject a window one hour past maxWindowDays', () => {
        component.fromDate.set(dayjs('2026-01-01T00:00:00Z'));
        component.toDate.set(dayjs('2026-02-01T01:00:00Z'));

        expect(component.isWindowTooLarge()).toBe(true);
    });

    it('should reject a window that only fits within maxWindowDays because of a DST transition', () => {
        // 1 October to 1 November in Europe/Berlin: the offset moves from +02:00 to +01:00, so 31 calendar days are
        // 31 days AND one hour of elapsed time. dayjs' .diff(..., 'day', true) compensates for the offset change and
        // reported exactly 31, which enabled Submit for a window the server then rejected with a 400.
        // Explicit offsets keep this independent of the machine timezone, so it cannot silently pass under UTC in CI.
        component.fromDate.set(dayjs('2026-10-01T00:00:00+02:00'));
        component.toDate.set(dayjs('2026-11-01T00:00:00+01:00'));

        // Asserted on elapsed time, not on dayjs' .diff(..., 'day', true): that expression is itself timezone
        // dependent (31 under Europe/Berlin, 31.0416... under UTC), so asserting on it would pass locally and fail
        // in CI. The elapsed span is the same instant arithmetic the server performs, in every timezone.
        const elapsedMs = component.toDate()!.valueOf() - component.fromDate()!.valueOf();
        expect(elapsedMs).toBe((31 * 24 + 1) * 60 * 60 * 1000);
        expect(component.isWindowTooLarge()).toBe(true);
        expect(component.isSubmitDisabled()).toBe(true);
    });

    it('should use the maxWindowDays published by the server rather than a hard-coded limit', () => {
        deimosMaxWindowDays = 7;
        createComponent();
        component.fromDate.set(dayjs('2026-01-01T00:00:00Z'));
        component.toDate.set(dayjs('2026-01-08T00:00:00Z'));
        expect(component.isWindowTooLarge()).toBe(false);

        component.toDate.set(dayjs('2026-01-08T00:00:01Z'));
        expect(component.isWindowTooLarge()).toBe(true);
    });

    it('should name the published maxWindowDays in the window message', () => {
        deimosMaxWindowDays = 7;
        const getSpy = vi.spyOn(TestBed.inject(TranslateService), 'get');
        createComponent();
        component.open(dayjs('2026-01-01T00:00:00Z'), dayjs('2026-01-09T00:00:00Z'));
        fixture.detectChanges();

        expect(component.isWindowTooLarge()).toBe(true);
        expect(getSpy).toHaveBeenCalledWith('artemisApp.deimos.modal.validation.window', { maxWindowDays: 7 });
        component.cancel();
        fixture.detectChanges();
    });

    it('should leave the window check to the server when no limit is published', () => {
        deimosMaxWindowDays = undefined;
        createComponent();
        component.fromDate.set(dayjs('2026-01-01T00:00:00Z'));
        component.toDate.set(dayjs('2026-03-01T00:00:00Z'));

        expect(component.isWindowTooLarge()).toBe(false);
        expect(component.isSubmitDisabled()).toBe(false);
    });

    it('should disable submit while parent reports submitting', () => {
        component.fromDate.set(dayjs('2026-01-01T00:00:00Z'));
        component.toDate.set(dayjs('2026-01-07T00:00:00Z'));
        fixture.componentRef.setInput('isSubmitting', true);
        fixture.detectChanges();

        expect(component.isSubmitDisabled()).toBe(true);
    });

    it('should enable submit for a valid range within maxWindowDays', () => {
        component.fromDate.set(dayjs('2026-01-01T00:00:00Z'));
        component.toDate.set(dayjs('2026-01-07T00:00:00Z'));

        expect(component.isSubmitDisabled()).toBe(false);
    });

    it('open should set default dates and show the dialog', () => {
        const from = dayjs('2026-01-01T00:00:00Z');
        const to = dayjs('2026-01-08T00:00:00Z');

        component.open(from, to);

        expect(component.visible()).toBe(true);
        expect(component.fromDate()!.toISOString()).toBe(from.toISOString());
        expect(component.toDate()!.toISOString()).toBe(to.toISOString());
    });

    it('submit should emit selection and close when valid', () => {
        const emitSpy = vi.spyOn(component.confirmSelection, 'emit');
        component.fromDate.set(dayjs('2026-01-01T00:00:00Z'));
        component.toDate.set(dayjs('2026-01-07T00:00:00Z'));
        component.visible.set(true);

        component.submit();

        expect(emitSpy).toHaveBeenCalledOnce();
        expect(emitSpy.mock.calls[0][0].from.toISOString()).toBe(dayjs('2026-01-01T00:00:00Z').toISOString());
        expect(emitSpy.mock.calls[0][0].to.toISOString()).toBe(dayjs('2026-01-07T00:00:00Z').toISOString());
        expect(component.visible()).toBe(false);
    });

    it('submit should no-op when disabled', () => {
        const emitSpy = vi.spyOn(component.confirmSelection, 'emit');

        component.submit();

        expect(emitSpy).not.toHaveBeenCalled();
    });

    it('cancel should hide the dialog', () => {
        component.visible.set(true);

        component.cancel();

        expect(component.visible()).toBe(false);
    });
    describe('with the dialog open', () => {
        function field(id: string): HTMLInputElement | null {
            return document.querySelector(`#${id}`);
        }

        function type(input: HTMLInputElement, text: string) {
            input.value = text;
            input.dispatchEvent(new Event('input'));
            fixture.detectChanges();
        }

        async function openDialog(from?: dayjs.Dayjs, to?: dayjs.Dayjs) {
            component.open(from, to);
            fixture.detectChanges();
            await fixture.whenStable();
            fixture.detectChanges();
        }

        afterEach(() => {
            component.cancel();
            fixture.detectChanges();
        });

        it('should render both pickers filled with the default range', async () => {
            await openDialog(dayjs('2026-01-01T08:30'), dayjs('2026-01-08T17:45'));

            expect(field('deimos-from')?.value).toBe('01.01.2026 08:30');
            expect(field('deimos-to')?.value).toBe('08.01.2026 17:45');
        });

        it('should write typed dates into the signals and enable submit', async () => {
            await openDialog();

            type(field('deimos-from')!, '01.01.2026 08:00');
            type(field('deimos-to')!, '03.01.2026 08:00');

            expect(component.fromDate()?.format('YYYY-MM-DD HH:mm')).toBe('2026-01-01 08:00');
            expect(component.toDate()?.format('YYYY-MM-DD HH:mm')).toBe('2026-01-03 08:00');
            expect(component.isSubmitDisabled()).toBe(false);
        });

        it('should flag both pickers and explain the order error when from is after to', async () => {
            await openDialog(dayjs('2026-01-10T12:00'), dayjs('2026-01-01T12:00'));

            expect(field('deimos-from')?.getAttribute('aria-invalid')).toBe('true');
            expect(field('deimos-to')?.getAttribute('aria-describedby')).toBe('deimos-order-error');
            expect(document.querySelector('#deimos-order-error')).not.toBeNull();
        });

        it('should explain a future end date and allow a corrected range', async () => {
            const now = dayjs();
            const emitSpy = vi.spyOn(component.confirmSelection, 'emit');
            await openDialog(now.subtract(1, 'day'), now.add(1, 'hour'));

            expect(field('deimos-to')?.getAttribute('aria-describedby')).toBe('deimos-future-error');
            expect(document.querySelector('#deimos-future-error')).not.toBeNull();
            expect(component.isSubmitDisabled()).toBe(true);
            component.submit();
            expect(emitSpy).not.toHaveBeenCalled();

            component.toDate.set(now);
            fixture.detectChanges();
            expect(document.querySelector('#deimos-future-error')).toBeNull();
            expect(component.isSubmitDisabled()).toBe(false);
        });

        it('should keep submit disabled while a typed date does not parse', async () => {
            await openDialog(dayjs('2026-01-01T08:00'), dayjs('2026-01-03T08:00'));
            expect(component.isSubmitDisabled()).toBe(false);

            type(field('deimos-to')!, '03.01.');

            expect(component.toTextValid()).toBe(false);
            expect(component.isSubmitDisabled()).toBe(true);
        });
    });
});
