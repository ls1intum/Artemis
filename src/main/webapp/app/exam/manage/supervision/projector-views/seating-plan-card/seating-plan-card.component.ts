import { Component, computed, inject, input, signal } from '@angular/core';
import { FormsModule } from '@angular/forms';
import { faArrowUpRightFromSquare } from '@fortawesome/free-solid-svg-icons/faArrowUpRightFromSquare';
import { FaIconComponent } from '@fortawesome/angular-fontawesome';
import { TumAetUiButtonDirective } from '@tumaet/ui-angular/button';
import { TumAetUiCardComponent } from '@tumaet/ui-angular/card';
import { TumAetUiInputNumberComponent } from '@tumaet/ui-angular/input-number';
import { TumAetUiRadioButtonComponent } from '@tumaet/ui-angular/radio-button';
import { ArtemisTranslatePipe } from 'app/foundation/pipes/artemis-translate.pipe';
import { ArtemisNavigationUtilService } from 'app/foundation/util/navigation.utils';
import { pageCount } from 'app/exam/manage/supervision/seating-plan/seating-plan-paging';
import { SECONDS_DEFAULT, SECONDS_MAX, SECONDS_MIN, clampSeconds, isValidSeconds } from 'app/exam/manage/supervision/seating-plan/seating-plan-parameters';
import type { ExamSupervisionRoom } from 'app/openapi/model/exam-supervision-room';
import type { ExamSupervisionSeatingPlanIdentifierEnum } from 'app/openapi/model/exam-supervision-seating-plan';
import { HelpIconComponent } from 'app/shared-ui/components/help-icon/help-icon.component';

/**
 * One selectable identifier of the seating plan, with the translation key of its radio label and, for an identifier
 * whose format is not obvious, the translation key of an example shown behind the label.
 */
interface IdentifierOption {
    value: ExamSupervisionSeatingPlanIdentifierEnum;
    labelKey: string;
    exampleKey?: string;
}

/**
 * The identifiers the plan can be sorted and printed by, in the order the server knows them.
 *
 * The card shows one radio per option and never requests the other identifiers: the plan response carries exactly
 * the identifier named in the projector URL. Only the TUM ID needs an example, because its shape is not obvious.
 */
const IDENTIFIER_OPTIONS: readonly IdentifierOption[] = [
    { value: 'NAME', labelKey: 'artemisApp.examSupervision.seatingPlan.identifierName' },
    { value: 'REGISTRATION_NUMBER', labelKey: 'artemisApp.examSupervision.seatingPlan.identifierRegistrationNumber' },
    { value: 'LOGIN', labelKey: 'artemisApp.examSupervision.seatingPlan.identifierLogin', exampleKey: 'artemisApp.examSupervision.seatingPlan.identifierLoginExample' },
];

/**
 * The `window.open` features of the projector window: a popup of about 16:9 at a size that fits a laptop screen, so
 * the window opens without a tab strip and the projector can be given the whole screen.
 */
const PROJECTOR_WINDOW_FEATURES = 'popup=yes,width=1600,height=900';

/**
 * The seating-plan card of the Projector Views page.
 *
 * The card only prepares the projector window: it chooses the identifier and the seconds per page, shows the
 * student and page counts of the selected room and opens the projector in its own named window. It never fetches the plan
 * itself; that request belongs to the projector window, which is opened on demand.
 */
@Component({
    selector: 'jhi-seating-plan-card',
    imports: [
        FormsModule,
        ArtemisTranslatePipe,
        FaIconComponent,
        HelpIconComponent,
        TumAetUiButtonDirective,
        TumAetUiCardComponent,
        TumAetUiInputNumberComponent,
        TumAetUiRadioButtonComponent,
    ],
    templateUrl: './seating-plan-card.component.html',
    styleUrl: './seating-plan-card.component.css',
})
export class SeatingPlanCardComponent {
    private readonly navigationUtil = inject(ArtemisNavigationUtilService);

    readonly courseId = input.required<number>();
    readonly examId = input.required<number>();
    readonly room = input.required<ExamSupervisionRoom>();
    readonly offline = input.required<boolean>();

    /** The identifier the projector window will show, `NAME` until the user chooses another one. */
    readonly identifier = signal<ExamSupervisionSeatingPlanIdentifierEnum>('NAME');
    /** The requested seconds per page, clamped into the allowed range when the window is opened. */
    readonly seconds = signal<number>(SECONDS_DEFAULT);

    protected readonly identifierOptions = IDENTIFIER_OPTIONS;
    protected readonly SECONDS_MIN = SECONDS_MIN;
    protected readonly SECONDS_MAX = SECONDS_MAX;
    protected readonly faArrowUpRightFromSquare = faArrowUpRightFromSquare;

    /** The students of the selected room; a room without a count has none. */
    readonly students = computed(() => this.room().studentCount ?? 0);
    /** The pages the plan will need; zero students have no page at all. */
    readonly pages = computed(() => pageCount(this.students()));
    /** Whether the entered seconds lie inside the allowed range, for the input's invalid state only. */
    protected readonly secondsValid = computed(() => isValidSeconds(this.seconds()));
    /** The open button needs a room with students and a connection; a missing room never renders the card. */
    readonly openDisabled = computed(() => this.offline() || this.students() === 0);

    /** Selects the identifier the plan will be requested with; this never triggers a request. */
    protected selectIdentifier(value: ExamSupervisionSeatingPlanIdentifierEnum): void {
        this.identifier.set(value);
    }

    /**
     * Opens the projector window for the selected room.
     *
     * The seconds are clamped here rather than in the input, so an out-of-range but visible value still opens a
     * usable plan: `4` becomes `5`, `601` becomes `600` and an empty or unparsable field falls back to the default.
     *
     * The plan opens in its own named window rather than in a tab, because it is projected and not read in the
     * application. The name is exam-scoped, so opening another room of the same exam reuses the window instead of
     * leaving one behind per room.
     */
    protected open(): void {
        const value = this.seconds();
        const seconds = clampSeconds(Number.isFinite(value) ? value : SECONDS_DEFAULT);
        this.navigationUtil.routeInWindow(
            ['/course-management', this.courseId(), 'exams', this.examId(), 'supervision', 'seating-plan'],
            { name: `artemis-seating-plan-${this.examId()}`, features: PROJECTOR_WINDOW_FEATURES },
            { queryParams: { roomId: this.room().id, identifier: this.identifier(), seconds } },
        );
    }
}
