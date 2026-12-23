import { Component, computed, effect, input, model, output } from '@angular/core';
import { Dayjs } from 'dayjs/esm';
import { TimelineComponent, TimelineItem, TimelineStatus } from 'app/shared-ui/timeline/timeline.component';

/** The three dates of an exam: visible from, start and end of the working time or window. */
@Component({
    selector: 'jhi-exam-timeline',
    imports: [TimelineComponent],
    templateUrl: './exam-timeline.component.html',
})
export class ExamTimelineComponent {
    readonly practiceExam = input(false);
    readonly visibleDate = model<Dayjs | undefined>();
    readonly startDate = model<Dayjs | undefined>();
    readonly endDate = model<Dayjs | undefined>();
    readonly timelineStatusChange = output<TimelineStatus>();
    readonly datesChanged = output<void>();

    private readonly visibleDateWarningStringKey = computed<string | undefined>(() => {
        const visibleDate = this.visibleDate();
        const startDate = this.startDate();
        if (visibleDate === undefined || startDate === undefined) {
            return undefined;
        }
        return startDate.diff(visibleDate, 'minute') > 240 ? 'entity.visibleDateWarningError' : undefined;
    });

    readonly timelineItems = computed<TimelineItem[]>(() => {
        const practiceExamKeyPart = this.practiceExam() ? '.practiceExam' : '';
        return [
            { kind: 'required', labelStringKey: 'artemisApp.examManagement.visibleDate', date: this.visibleDate, warningStringKey: this.visibleDateWarningStringKey },
            { id: 'startDate', kind: 'required', labelStringKey: `artemisApp.examManagement${practiceExamKeyPart}.startDate`, date: this.startDate },
            { id: 'endDate', kind: 'required', labelStringKey: `artemisApp.examManagement${practiceExamKeyPart}.endDate`, date: this.endDate },
        ];
    });

    constructor() {
        effect(() => {
            this.startDate();
            this.endDate();
            this.datesChanged.emit();
        });
    }
}
