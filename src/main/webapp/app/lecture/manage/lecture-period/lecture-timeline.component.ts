import { ChangeDetectionStrategy, Component, effect, model, output } from '@angular/core';
import { TimelineComponent, TimelineItem, TimelineStatus } from 'app/shared-ui/timeline/timeline.component';
import { Dayjs } from 'dayjs/esm';

/** Start and end of a lecture. Both are optional; when both are set, the end has to come after the start. */
@Component({
    selector: 'jhi-lecture-timeline',
    templateUrl: './lecture-timeline.component.html',
    imports: [TimelineComponent],
    changeDetection: ChangeDetectionStrategy.OnPush,
})
export class LectureTimelineComponent {
    readonly startDate = model<Dayjs | undefined>();
    readonly endDate = model<Dayjs | undefined>();
    /** Whether each field holds a date or nothing and the end comes after the start, and which dates have to be corrected. */
    readonly timelineStatusChange = output<TimelineStatus>();
    readonly datesChanged = output<void>();

    protected readonly timelineItems: TimelineItem[] = [
        { kind: 'optional', labelStringKey: 'artemisApp.lecture.startDate', date: this.startDate },
        { kind: 'optional', labelStringKey: 'artemisApp.lecture.endDate', date: this.endDate },
    ];

    constructor() {
        effect(() => {
            this.startDate();
            this.endDate();
            this.datesChanged.emit();
        });
    }
}
