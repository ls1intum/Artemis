import { Component, computed, input, output } from '@angular/core';
import { RouterLink } from '@angular/router';
import { faChevronLeft } from '@fortawesome/free-solid-svg-icons/faChevronLeft';
import { faChevronRight } from '@fortawesome/free-solid-svg-icons/faChevronRight';
import { faPause } from '@fortawesome/free-solid-svg-icons/faPause';
import { faPlay } from '@fortawesome/free-solid-svg-icons/faPlay';
import { FontAwesomeModule } from '@fortawesome/angular-fontawesome';
import { TumAetUiButtonDirective } from '@tumaet/ui-angular/button';
import { TumAetUiProgressBarComponent } from '@tumaet/ui-angular/progress-bar';
import { ArtemisTranslatePipe } from 'app/foundation/pipes/artemis-translate.pipe';
import { toColumns } from 'app/exam/manage/supervision/seating-plan/seating-plan-paging';
import type { ExamSupervisionSeatingPlanIdentifierEnum } from 'app/openapi/model/exam-supervision-seating-plan';
import type { ExamSupervisionSeatingPlanEntry } from 'app/openapi/model/exam-supervision-seating-plan-entry';

/**
 * The non-retryable failures a projector can show instead of a plan.
 *
 * The window maps a rejected request to one of these states; the display only names them, so it stays free of
 * HTTP and error handling.
 */
export type SeatingPlanDisplayError = 'loadError' | 'forbidden' | 'roomNotFound';

/** Maps the identifier the plan is sorted and shown by to the label the header and the sort note use. */
const IDENTIFIER_LABEL_KEYS: Record<ExamSupervisionSeatingPlanIdentifierEnum, string> = {
    NAME: 'artemisApp.examSupervision.seatingPlan.identifierName',
    REGISTRATION_NUMBER: 'artemisApp.examSupervision.seatingPlan.identifierRegistrationNumber',
    LOGIN: 'artemisApp.examSupervision.seatingPlan.identifierLogin',
};

/** Maps the identifier to the note that names the sort order in the footer. */
const SORT_NOTE_KEYS: Record<ExamSupervisionSeatingPlanIdentifierEnum, string> = {
    NAME: 'artemisApp.examSupervision.projector.sortedBy.name',
    REGISTRATION_NUMBER: 'artemisApp.examSupervision.projector.sortedBy.registrationNumber',
    LOGIN: 'artemisApp.examSupervision.projector.sortedBy.login',
};

/** Maps the identifier to the label of the range of the current page in the header. */
const RANGE_LABEL_KEYS: Record<ExamSupervisionSeatingPlanIdentifierEnum, string> = {
    NAME: 'artemisApp.examSupervision.projector.range.name',
    REGISTRATION_NUMBER: 'artemisApp.examSupervision.projector.range.registrationNumber',
    LOGIN: 'artemisApp.examSupervision.projector.range.login',
};

/** Maps a display error to the message of the full-stage state. */
const ERROR_MESSAGE_KEYS: Record<SeatingPlanDisplayError, string> = {
    loadError: 'artemisApp.examSupervision.projector.loadError',
    forbidden: 'artemisApp.examSupervision.projector.forbidden',
    roomNotFound: 'artemisApp.examSupervision.projector.roomNotFound',
};

/**
 * Renders one page of the seating plan filling the whole projector window.
 *
 * The component is pure presentation: the window owns the timer, the paging and the plan request, and passes the
 * current page in. The display only lays the entries out in the five columns of the plan, fills them column by
 * column and reports the three controls back. It never sorts, slices or fetches, so the server order is kept and
 * the layout can be tested without fake timers.
 *
 * A missing label or seat renders an em dash and keeps the row: an incomplete entry is still a student that has
 * to appear on the plan.
 */
@Component({
    selector: 'jhi-seating-plan-display',
    imports: [RouterLink, FontAwesomeModule, TumAetUiButtonDirective, TumAetUiProgressBarComponent, ArtemisTranslatePipe],
    templateUrl: './seating-plan-display.component.html',
    styleUrl: './seating-plan-display.component.css',
})
export class SeatingPlanDisplayComponent {
    /** The room number shown in the header, e.g. the building and hall code. */
    readonly roomNumber = input.required<string>();
    /** The human-readable room name shown in the title. */
    readonly roomName = input.required<string>();
    /** The title of the exam, shown before the room name; absent while it is unknown. */
    readonly examTitle = input<string>();
    /** The identifier the plan is sorted and shown by; only its label is rendered. */
    readonly identifier = input.required<ExamSupervisionSeatingPlanIdentifierEnum>();
    /** The entries of the current page, in server order. */
    readonly entries = input.required<readonly ExamSupervisionSeatingPlanEntry[]>();
    /** The entries of the page the timer turns to next, in server order; empty while there is no next page. */
    readonly nextPageEntries = input<readonly ExamSupervisionSeatingPlanEntry[]>([]);
    /** The 1-based index of the current page. */
    readonly pageIndex = input.required<number>();
    /** The number of pages of the plan. */
    readonly pageCount = input.required<number>();
    /** The elapsed share of the page interval, from 0 to 1. */
    readonly progress = input.required<number>();
    /** Whether the automatic paging is paused. */
    readonly paused = input.required<boolean>();
    /** Whether the connection is lost, which pauses the plan and disables the controls. */
    readonly offline = input.required<boolean>();
    /** The failure to show instead of the plan, absent while a plan is available. */
    readonly error = input<SeatingPlanDisplayError>();

    /** Requests the previous page; the window wraps at the ends. */
    readonly previous = output<void>();
    /** Requests the next page; the window wraps at the ends. */
    readonly next = output<void>();
    /** Requests toggling the automatic paging. */
    readonly togglePause = output<void>();

    /** The current page arranged in the five columns of the stage. */
    protected readonly columns = computed(() => toColumns(this.entries()));

    /** The translation key of the identifier label. */
    protected readonly identifierLabelKey = computed(() => IDENTIFIER_LABEL_KEYS[this.identifier()]);

    /** The translation key of the footer note that names the sort order. */
    protected readonly sortNoteKey = computed(() => SORT_NOTE_KEYS[this.identifier()]);

    /** The translation key of the label above the range of the current page. */
    protected readonly rangeLabelKey = computed(() => RANGE_LABEL_KEYS[this.identifier()]);

    /** The labels of the first and last student of the current page, e.g. `Abel – Hartmann`, so students find their page. */
    protected readonly pageRange = computed(() => this.rangeOf(this.entries()));

    /** Whether the current page has entries; an empty plan shows the empty state instead of the columns. */
    protected readonly hasPlan = computed(() => this.entries().length > 0);

    /**
     * The labels of the first and last student of the next page, e.g. `Hoffmann – Pohl`.
     *
     * The footer shows it so the supervisors can prepare for the students who turn up next. The window passes the
     * page the timer will show, which is the first page after the last one, so the hint follows the same wrap as the
     * timer. A single page has no next page and no hint.
     */
    protected readonly nextPageHint = computed(() => this.rangeOf(this.nextPageEntries()));

    /** The translation key of the failure message, absent while there is no failure. */
    protected readonly errorMessageKey = computed(() => {
        const error = this.error();
        return error === undefined ? undefined : ERROR_MESSAGE_KEYS[error];
    });

    /** The labels of the first and last entry, absent for no entries. */
    private rangeOf(entries: readonly ExamSupervisionSeatingPlanEntry[]): string | undefined {
        const first = entries[0];
        const last = entries[entries.length - 1];
        return first && last ? `${this.hintLabel(first)} – ${this.hintLabel(last)}` : undefined;
    }

    /**
     * The label of one entry as the header range and the footer hint show it.
     *
     * A name entry is labelled `Last, First`, and the hint only needs the surname, like the mockup. The other
     * identifiers are short enough to be shown unchanged; a missing label keeps the dash of the rows.
     */
    private hintLabel(entry: ExamSupervisionSeatingPlanEntry): string {
        const label = entry.label || '—';
        const comma = label.indexOf(',');
        return this.identifier() === 'NAME' && comma > 0 ? label.slice(0, comma).trim() : label;
    }

    protected readonly faChevronLeft = faChevronLeft;
    protected readonly faChevronRight = faChevronRight;
    protected readonly faPause = faPause;
    protected readonly faPlay = faPlay;
}
