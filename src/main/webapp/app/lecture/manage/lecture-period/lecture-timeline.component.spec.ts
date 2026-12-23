import { ComponentFixture, TestBed } from '@angular/core/testing';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { LectureTimelineComponent } from 'app/lecture/manage/lecture-period/lecture-timeline.component';
import { MockTranslateService } from 'test/helpers/mocks/service/mock-translate.service';
import { TranslateService } from '@ngx-translate/core';
import { TimelineStatus } from 'app/shared-ui/timeline/timeline.component';
import dayjs from 'dayjs/esm';

describe('LectureTimelineComponent', () => {
    let fixture: ComponentFixture<LectureTimelineComponent>;
    let component: LectureTimelineComponent;

    beforeEach(async () => {
        await TestBed.configureTestingModule({
            imports: [LectureTimelineComponent],
            providers: [{ provide: TranslateService, useClass: MockTranslateService }],
        }).compileComponents();

        fixture = TestBed.createComponent(LectureTimelineComponent);
        component = fixture.componentInstance;
        fixture.detectChanges();
    });

    afterEach(() => {
        vi.restoreAllMocks();
    });

    function lastStatus(): () => TimelineStatus | undefined {
        const statuses: TimelineStatus[] = [];
        component.timelineStatusChange.subscribe((status) => statuses.push(status));
        return () => statuses.at(-1);
    }

    it('should label both date fields', () => {
        const labels = Array.from(fixture.nativeElement.querySelectorAll('label')).map((label) => (label as HTMLLabelElement).textContent?.trim());

        expect(labels).toEqual(['artemisApp.lecture.startDate', 'artemisApp.lecture.endDate']);
    });

    it('should accept a period whose end follows its start, and an empty one', () => {
        const status = lastStatus();
        component.startDate.set(dayjs('2026-10-01T10:00'));
        component.endDate.set(dayjs('2026-10-01T12:00'));
        fixture.detectChanges();
        expect(status()).toEqual({ valid: true, empty: false, invalidItems: [] });

        component.startDate.set(undefined);
        component.endDate.set(undefined);
        fixture.detectChanges();
        expect(status()).toEqual({ valid: true, empty: true, invalidItems: [] });
    });

    it.each([
        ['before', dayjs('2026-10-01T08:00')],
        ['equal to', dayjs('2026-10-01T10:00')],
    ])('should reject an end %s the start and say why', (_, endDate) => {
        const status = lastStatus();

        component.startDate.set(dayjs('2026-10-01T10:00'));
        component.endDate.set(endDate);
        fixture.detectChanges();

        expect(status()?.valid).toBe(false);
        expect(status()?.invalidItems).toEqual([
            expect.objectContaining({ labelStringKey: 'artemisApp.lecture.endDate', reasonKey: 'artemisApp.exercise.form.timeline.strictOrder' }),
        ]);
    });

    it('should report typed text that is not a date yet as invalid', () => {
        const status = lastStatus();
        const startField: HTMLInputElement = fixture.nativeElement.querySelector('input');

        startField.value = '01.10.';
        startField.dispatchEvent(new Event('input'));
        startField.dispatchEvent(new Event('blur'));
        fixture.detectChanges();

        expect(status()?.valid).toBe(false);
    });

    it('should emit when a lecture date changes', () => {
        const emitSpy = vi.spyOn(component.datesChanged, 'emit');

        component.startDate.set(dayjs());
        fixture.detectChanges();

        expect(emitSpy).toHaveBeenCalledOnce();
    });
});
