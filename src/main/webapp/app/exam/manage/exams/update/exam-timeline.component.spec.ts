import { ComponentFixture, TestBed } from '@angular/core/testing';
import { By } from '@angular/platform-browser';
import { TranslateService } from '@ngx-translate/core';
import dayjs from 'dayjs/esm';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { TumAetUiDatePickerComponent } from '@tumaet/ui-angular/date-picker';
import { TimelineStatus } from 'app/shared-ui/timeline/timeline.component';
import { MockTranslateService } from 'test/helpers/mocks/service/mock-translate.service';
import { ExamTimelineComponent } from './exam-timeline.component';

describe('ExamTimelineComponent', () => {
    let fixture: ComponentFixture<ExamTimelineComponent>;
    let component: ExamTimelineComponent;

    const pickers = () => fixture.debugElement.queryAll(By.directive(TumAetUiDatePickerComponent));
    const picker = (index: number) => pickers()[index].componentInstance as TumAetUiDatePickerComponent;

    beforeEach(async () => {
        await TestBed.configureTestingModule({
            imports: [ExamTimelineComponent],
            providers: [{ provide: TranslateService, useClass: MockTranslateService }],
        }).compileComponents();

        fixture = TestBed.createComponent(ExamTimelineComponent);
        component = fixture.componentInstance;
        await fixture.whenStable();
    });

    afterEach(() => {
        vi.restoreAllMocks();
    });

    it('should expose the required exam dates in chronological order', () => {
        expect(component.timelineItems().map((item) => item.labelStringKey)).toEqual([
            'artemisApp.examManagement.visibleDate',
            'artemisApp.examManagement.startDate',
            'artemisApp.examManagement.endDate',
        ]);
        expect(component.timelineItems().map((item) => item.date)).toEqual([component.visibleDate, component.startDate, component.endDate]);
    });

    it('should use the working-window labels for a test exam', () => {
        fixture.componentRef.setInput('practiceExam', true);

        expect(component.timelineItems().map((item) => item.labelStringKey)).toEqual([
            'artemisApp.examManagement.visibleDate',
            'artemisApp.examManagement.practiceExam.startDate',
            'artemisApp.examManagement.practiceExam.endDate',
        ]);
    });

    it('should warn when the exam becomes visible more than four hours before it starts', () => {
        const visibleDate = dayjs('2026-01-01T10:00:00Z');
        component.visibleDate.set(visibleDate);
        component.startDate.set(visibleDate.add(240, 'minutes'));

        expect(component.timelineItems()[0].warningStringKey?.()).toBeUndefined();

        component.startDate.set(visibleDate.add(241, 'minutes'));

        expect(component.timelineItems()[0].warningStringKey?.()).toBe('entity.visibleDateWarningError');

        component.visibleDate.set(undefined);

        expect(component.timelineItems()[0].warningStringKey?.()).toBeUndefined();
    });

    it('should render one date field per date', () => {
        fixture.detectChanges();

        expect(pickers()).toHaveLength(3);
    });

    it('should write a date chosen in a field back to the matching model', () => {
        fixture.detectChanges();
        const date = dayjs('2026-03-01T12:00:00Z');

        picker(1).value.set(date);
        fixture.detectChanges();

        expect(component.startDate()).toBe(date);
        expect(component.visibleDate()).toBeUndefined();
    });

    it('should show the dates of the models in the fields', () => {
        const date = dayjs('2026-03-01T12:00:00Z');
        component.endDate.set(date);
        fixture.detectChanges();

        expect(picker(2).value()).toBe(date);
        expect(picker(0).value()).toBeUndefined();
    });

    it('should pass on the status of the dates', () => {
        const statuses: TimelineStatus[] = [];
        component.timelineStatusChange.subscribe((status) => statuses.push(status));
        fixture.detectChanges();

        const base = dayjs('2026-03-01T08:00:00Z');
        component.visibleDate.set(base);
        component.startDate.set(base);
        component.endDate.set(base.add(3, 'hour'));
        fixture.detectChanges();

        expect(statuses.at(-1)?.invalidItems.map((item) => [item.labelStringKey, item.reasonKey])).toEqual([
            ['artemisApp.examManagement.startDate', 'artemisApp.exercise.form.timeline.strictOrder'],
        ]);

        component.startDate.set(base.add(1, 'hour'));
        fixture.detectChanges();

        expect(statuses.at(-1)).toEqual({ valid: true, empty: false, invalidItems: [] });
    });

    it('should keep the error of a date when the exam becomes a practice exam and back', () => {
        const start = dayjs('2026-01-01T10:00:00Z');
        component.visibleDate.set(start.subtract(1, 'hour'));
        component.startDate.set(start);
        component.endDate.set(start.add(1, 'hour'));
        const statuses: TimelineStatus[] = [];
        component.timelineStatusChange.subscribe((status) => statuses.push(status));
        const setPracticeExam = (practiceExam: boolean) => {
            fixture.componentRef.setInput('practiceExam', practiceExam);
            fixture.detectChanges();
        };
        fixture.detectChanges();
        expect(statuses.at(-1)?.valid).toBe(true);

        picker(1).inputValidityChange.emit(false);
        setPracticeExam(true);
        expect(statuses.at(-1)?.valid).toBe(false);

        picker(1).inputValidityChange.emit(true);
        setPracticeExam(false);
        expect(statuses.at(-1)?.valid).toBe(true);
    });

    it('should emit when a working-time date changes', () => {
        fixture.detectChanges();
        const emitSpy = vi.spyOn(component.datesChanged, 'emit');

        component.startDate.set(dayjs());
        fixture.detectChanges();

        expect(emitSpy).toHaveBeenCalledOnce();
    });
});
