import { ArtemisTranslatePipe } from 'app/foundation/pipes/artemis-translate.pipe';
import { Component, Signal, WritableSignal, computed, effect, inject, input, signal } from '@angular/core';
import { CdkScrollable } from '@angular/cdk/scrolling';
import { FaIconComponent } from '@fortawesome/angular-fontawesome';
import { faPenToSquare } from '@fortawesome/free-solid-svg-icons/faPenToSquare';
import { faPlus } from '@fortawesome/free-solid-svg-icons/faPlus';
import { faTrash } from '@fortawesome/free-solid-svg-icons/faTrash';
import { TumAetUiButtonDirective } from '@tumaet/ui-angular/button';
import { TumAetUiDatePickerComponent } from '@tumaet/ui-angular/date-picker';
import { LectureSeriesDraftEditModalComponent } from 'app/lecture/manage/lecture-series-edit-modal/lecture-series-draft-edit-modal.component';
import { LectureApi } from 'app/openapi/api/lecture-api';
import { toLectureSeriesCreateRequest } from 'app/lecture/shared/util/generated-lecture.util';
import { AlertService } from 'app/foundation/service/alert.service';
import { ArtemisNavigationUtilService } from 'app/foundation/util/navigation.utils';
import { Router } from '@angular/router';
import { TranslateDirective } from 'app/foundation/language/translate.directive';
import { Dayjs } from 'dayjs/esm';
import { Lecture } from 'app/lecture/shared/entities/lecture.model';
import { isFirstDateAfterOrEqualSecond } from 'app/foundation/util/date.utils';
import { generateUuid } from 'app/foundation/util/crypto.utils';
import { getCurrentLocaleSignal } from 'app/foundation/util/global.utils';
import { ArtemisDatePipe } from 'app/foundation/pipes/artemis-date.pipe';
import { ValidationReason } from 'app/exercise/shared/entities/exercise/exercise.model';
import { FormFooterComponent } from 'app/shared-ui/form/form-footer/form-footer.component';
import { FormSectionComponent } from 'app/shared-ui/form/form-section/form-section.component';
import { FormSectionNavigationComponent } from 'app/shared-ui/form/form-section-navigation/form-section-navigation.component';
import { FormSectionStatus, formSectionKey } from 'app/shared-ui/form/form-section/form-section-status';
import { TranslateService } from '@ngx-translate/core';

const SCHEDULE_SECTION = formSectionKey('schedule');
const LECTURES_SECTION = 'artemisApp.lecture.createSeries.lectures';

const START_DATE_LABEL = 'artemisApp.lecture.createSeries.inputLabel.startDate';
const END_DATE_LABEL = 'artemisApp.lecture.createSeries.inputLabel.endDate';
const SERIES_END_DATE_LABEL = 'artemisApp.lecture.createSeries.inputLabel.seriesEndDate';

interface InitialLecture {
    id: string;
    startDate: WritableSignal<Dayjs | undefined>;
    endDate: WritableSignal<Dayjs | undefined>;
    /** Whether the text typed into the start field is a date; the picker keeps the last committed value while it is not. */
    isStartTextValid: WritableSignal<boolean>;
    isEndTextValid: WritableSignal<boolean>;
    isStartDateInvalid: Signal<boolean>;
    isEndDateInvalid: Signal<boolean>;
}

export interface LectureDraft {
    id: string;
    state: LectureDraftState;
    title: string;
    startDate?: Dayjs;
    endDate?: Dayjs;
}

export enum LectureDraftState {
    EDITED = 'edited',
    REGULAR = 'regular',
}

/**
 * A component for scaffolding lectures (creating lectures by specifying title and timing but no contents).
 *
 * Users define:
 * - `InitialLecture`s: encapsulate title, startDate and endDate of the *first* occurrence of a weekly lecture.
 * - `seriesEndDate`: the last day up to which weekly lectures should be generated.
 *
 * Based on initialLectures and existingLectures the component creates:
 * - `LectureDraft`s: encapsulate title and timing for a single potential lecture. Can be edited by the user without affecting other drafts.
 *
 * For each InitialLecture, the component generates weekly drafts (one per week) until the series end date.
 * It assigns default titles in the format `Lecture ${index + 1}` by sorting the union of existingLectures and lectureDrafts by the earliest
 * available of `startDate` or `endDate`; items missing both dates are placed at the end.
 *
 */
@Component({
    selector: 'jhi-lecture-series-create',
    imports: [
        ArtemisTranslatePipe,
        TumAetUiButtonDirective,
        CdkScrollable,
        ArtemisDatePipe,
        FormFooterComponent,
        FormSectionComponent,
        FormSectionNavigationComponent,
        TranslateDirective,
        TumAetUiDatePickerComponent,
        FaIconComponent,
        LectureSeriesDraftEditModalComponent,
    ],
    templateUrl: './lecture-series-create.component.html',
})
export class LectureSeriesCreateComponent {
    private lectureApi = inject(LectureApi);
    private alertService = inject(AlertService);
    private router = inject(Router);
    private navigationUtilService = inject(ArtemisNavigationUtilService);
    private translateService = inject(TranslateService);
    private readonly currentLocale = getCurrentLocaleSignal(this.translateService);

    protected readonly faPenToSquare = faPenToSquare;
    protected readonly faTrash = faTrash;
    protected readonly faPlus = faPlus;
    protected readonly LectureDraftState = LectureDraftState;
    protected readonly SCHEDULE_SECTION = SCHEDULE_SECTION;
    protected readonly LECTURES_SECTION = LECTURES_SECTION;

    existingLectures = input.required<Lecture[]>();
    courseId = input.required<number>();
    seriesEndDate = signal<Dayjs | undefined>(undefined);
    isSeriesEndTextValid = signal(true);
    isSeriesEndDateInvalid = computed<boolean>(() => this.computeIsSeriesEndDateInvalid());
    lectureDrafts = signal<LectureDraft[]>([]);
    noDraftsGenerated = computed(() => this.lectureDrafts().length === 0);
    initialLectures = signal<InitialLecture[]>([this.createInitialLecture()]);
    isLoading = signal(false);
    /** What is missing or wrong in the schedule, in the order of the page. */
    protected readonly scheduleReasons = computed<ValidationReason[]>(() => this.computeScheduleReasons());
    readonly invalidReasons = computed<ValidationReason[]>(() => {
        const scheduleReasons = this.scheduleReasons();
        return scheduleReasons.length || !this.noDraftsGenerated() ? scheduleReasons : [{ translateKey: 'artemisApp.lecture.createSeries.allRemoved', translateValues: {} }];
    });
    readonly formSections = computed<FormSectionStatus[]>(() => {
        const isScheduleValid = !this.scheduleReasons().length;
        return [
            { title: SCHEDULE_SECTION, valid: isScheduleValid },
            // Without a valid schedule there are no lectures yet, which is not a mistake of its own.
            { title: LECTURES_SECTION, valid: !isScheduleValid || !this.noDraftsGenerated(), empty: this.noDraftsGenerated() },
        ];
    });

    constructor() {
        effect(() => this.updateLectureDraftsAndExistingLecturesBasedOnInitialLecturesAndSeriesEndDate());
    }

    addInitialLecture() {
        this.initialLectures.update((initialLectures) => [...initialLectures, this.createInitialLecture()]);
    }

    removeInitialLecture(initialLecture: InitialLecture) {
        this.initialLectures.update((initialLectures) => initialLectures.filter((otherInitialLecture) => otherInitialLecture.id !== initialLecture.id));
    }

    deleteLectureDraft(lectureDraft: LectureDraft) {
        this.lectureDrafts.update((oldDrafts) => oldDrafts.filter((otherDraft) => otherDraft !== lectureDraft));
    }

    cancel() {
        const courseId = this.courseId();
        this.navigationUtilService.navigateBack(['course-management', courseId, 'lectures']);
    }

    save() {
        this.isLoading.set(true);
        const courseId = this.courseId();
        this.saveNewLectures(courseId);
    }

    private saveNewLectures(courseId: number) {
        const lecturesToSave = this.lectureDrafts().map(toLectureSeriesCreateRequest);
        this.lectureApi.createLectureSeries(courseId, lecturesToSave).subscribe({
            next: () => {
                void this.router.navigate(['course-management', courseId, 'lectures']);
                this.isLoading.set(false);
            },
            error: () => {
                this.alertService.addErrorAlert('artemisApp.lecture.createSeries.seriesCreationError');
                this.isLoading.set(false);
            },
        });
    }

    private updateLectureDraftsAndExistingLecturesBasedOnInitialLecturesAndSeriesEndDate() {
        const lectureDrafts = this.computeLectureDraftsBasedOnSeriesEndDateAndInitialLectures();

        if (lectureDrafts.length === 0) {
            this.lectureDrafts.set([]);
            return;
        }

        const sortedLectureDrafts = this.sort(lectureDrafts, (draft) => this.getSortingKeyFor(draft));
        const sortedExistingLectures = this.sort(this.existingLectures(), (lecture) => this.getSortingKeyFor(lecture));
        this.assignTitlesToNewLectures(sortedLectureDrafts, sortedExistingLectures);

        this.lectureDrafts.set(sortedLectureDrafts);
    }

    /* Helpers */

    private computeLectureDraftsBasedOnSeriesEndDateAndInitialLectures(): LectureDraft[] {
        const rawSeriesEndDate = this.seriesEndDate();
        const initialLectures = this.initialLectures();
        const anyInputInvalid =
            initialLectures.some(
                (initialLecture) =>
                    initialLecture.isEndDateInvalid() || initialLecture.isStartDateInvalid() || !initialLecture.isStartTextValid() || !initialLecture.isEndTextValid(),
            ) ||
            this.isSeriesEndDateInvalid() ||
            !this.isSeriesEndTextValid();
        if (!rawSeriesEndDate || anyInputInvalid) {
            return [];
        }
        const endDate = rawSeriesEndDate.endOf('day');
        let lectureDrafts: LectureDraft[] = [];
        for (const initialLecture of this.initialLectures()) {
            const lectureDraftsFromInitialLecture = this.computeLectureDraftsForInitialLecture(initialLecture, endDate);
            lectureDrafts = [...lectureDrafts, ...lectureDraftsFromInitialLecture];
        }
        return lectureDrafts;
    }

    private computeLectureDraftsForInitialLecture(initialLecture: InitialLecture, seriesEndDate: Dayjs): LectureDraft[] {
        const startDate = initialLecture.startDate();
        const endDate = initialLecture.endDate();
        if (!startDate && !endDate) {
            return [];
        }

        const lectureDates = this.generateDatePairs(seriesEndDate, startDate, endDate);
        const newDrafts: LectureDraft[] = [];
        lectureDates.forEach(([startDate, endDate]) => {
            newDrafts.push({
                id: generateUuid(),
                state: LectureDraftState.REGULAR,
                title: '',
                startDate,
                endDate,
            });
        });
        return newDrafts;
    }

    private generateDatePairs(seriesEndDate: Dayjs, startDate?: Dayjs, endDate?: Dayjs): [Dayjs?, Dayjs?][] {
        if (startDate && !endDate) {
            return this.generateDatePairsWithSingleDate(seriesEndDate, startDate, 'startDate');
        } else if (!startDate && endDate) {
            return this.generateDatePairsWithSingleDate(seriesEndDate, endDate, 'endDate');
        } else {
            return this.generateDatePairsWithBothDates(seriesEndDate, startDate!, endDate!);
        }
    }

    private generateDatePairsWithBothDates(seriesEndDate: Dayjs, startDate: Dayjs, endDate: Dayjs): [Dayjs, Dayjs][] {
        let currentStart = startDate;
        let currentEnd = endDate;
        const pairs: [Dayjs, Dayjs][] = [];
        while (!currentEnd.isAfter(seriesEndDate)) {
            pairs.push([currentStart, currentEnd]);
            currentStart = currentStart.add(1, 'week');
            currentEnd = currentEnd.add(1, 'week');
        }
        return pairs;
    }

    private generateDatePairsWithSingleDate(seriesEndDate: Dayjs, date: Dayjs, dateType: 'startDate' | 'endDate'): [Dayjs?, Dayjs?][] {
        const pairs: [Dayjs?, Dayjs?][] = [];
        let current = date;
        while (!current.isAfter(seriesEndDate)) {
            if (dateType === 'startDate') {
                pairs.push([current, undefined]);
            } else {
                pairs.push([undefined, current]);
            }
            current = current.add(1, 'week');
        }
        return pairs;
    }

    private sort<T>(items: T[], keyProvider: (item: T) => number | undefined): T[] {
        return [...items].sort((first, second) => {
            const firstKey = keyProvider(first);
            const secondKey = keyProvider(second);

            const firstHasKey = firstKey !== undefined;
            const secondHasKey = secondKey !== undefined;

            if (!firstHasKey && !secondHasKey) {
                return 0;
            }
            if (!firstHasKey) {
                return 1;
            }
            if (!secondHasKey) {
                return -1;
            }
            return firstKey - secondKey;
        });
    }

    private getSortingKeyFor(lectureRepresentation: LectureDraft | Lecture): number | undefined {
        const keyDate = lectureRepresentation.startDate ?? lectureRepresentation.endDate;
        if (keyDate) {
            return keyDate.valueOf();
        } else {
            return undefined;
        }
    }

    private assignTitlesToNewLectures(sortedLectureDrafts: LectureDraft[], sortedExistingLectures: Lecture[]) {
        const sortedLectureRepresentations = this.mergeSortedLectureRepresentations(sortedExistingLectures, sortedLectureDrafts);
        sortedLectureRepresentations.forEach((lectureRepresentation, index) => {
            if (!lectureRepresentation.title) {
                lectureRepresentation.title = `Lecture ${index + 1}`;
            }
        });
    }

    private mergeSortedLectureRepresentations(sortedExistingLectures: Lecture[], sortedDrafts: LectureDraft[]): (Lecture | LectureDraft)[] {
        const sortedResult: (Lecture | LectureDraft)[] = [];
        let existingLectureIndex = 0;
        let draftIndex = 0;
        while (existingLectureIndex < sortedExistingLectures.length && draftIndex < sortedDrafts.length) {
            const draft = sortedDrafts[draftIndex];
            const existingLecture = sortedExistingLectures[existingLectureIndex];
            const draftKey = this.getSortingKeyFor(draft);
            const existingLectureKey = this.getSortingKeyFor(existingLecture);
            if (draftKey !== undefined && existingLectureKey !== undefined) {
                if (existingLectureKey <= draftKey) {
                    sortedResult.push(existingLecture);
                    existingLectureIndex++;
                } else {
                    sortedResult.push(draft);
                    draftIndex++;
                }
            } else {
                // our validation logic enforces that there must be a key for all drafts
                sortedResult.push(draft);
                draftIndex++;
            }
        }
        while (existingLectureIndex < sortedExistingLectures.length) {
            sortedResult.push(sortedExistingLectures[existingLectureIndex++]);
        }
        while (draftIndex < sortedDrafts.length) {
            sortedResult.push(sortedDrafts[draftIndex++]);
        }
        return sortedResult;
    }

    private createInitialLecture(): InitialLecture {
        const id = generateUuid();
        const startDate = signal<Dayjs | undefined>(undefined);
        const endDate = signal<Dayjs | undefined>(undefined);
        const isStartTextValid = signal(true);
        const isEndTextValid = signal(true);
        const isStartDateInvalid = computed(() => isFirstDateAfterOrEqualSecond(startDate(), endDate()) || isFirstDateAfterOrEqualSecond(startDate(), this.seriesEndDate()));
        const isEndDateInvalid = computed(() => isFirstDateAfterOrEqualSecond(startDate(), endDate()) || isFirstDateAfterOrEqualSecond(endDate(), this.seriesEndDate()));
        return { id, startDate, endDate, isStartTextValid, isEndTextValid, isStartDateInvalid, isEndDateInvalid };
    }

    /**
     * Names one field per mistake. A wrong order marks both dates, but the user only has to correct the later one.
     */
    private computeScheduleReasons(): ValidationReason[] {
        this.currentLocale();
        const reasons: ValidationReason[] = [];
        const addReason = (problem: 'required' | 'invalidInput' | 'strictOrder', labelKey: string, elementId: string) =>
            reasons.push({
                translateKey: `artemisApp.exercise.form.timeline.${problem}`,
                translateValues: { dateName: this.translateService.instant(labelKey) },
                field: { labelKey, elementId },
            });

        const initialLectures = this.initialLectures();
        initialLectures.forEach((initialLecture, index) => {
            if (!initialLecture.isStartTextValid()) {
                addReason('invalidInput', START_DATE_LABEL, `start-date-${index + 1}`);
            }
            if (!initialLecture.isEndTextValid()) {
                addReason('invalidInput', END_DATE_LABEL, `end-date-${index + 1}`);
            } else if (isFirstDateAfterOrEqualSecond(initialLecture.startDate(), initialLecture.endDate())) {
                addReason('strictOrder', END_DATE_LABEL, `end-date-${index + 1}`);
            }
        });
        if (!reasons.length && initialLectures.every((initialLecture) => !initialLecture.startDate() && !initialLecture.endDate())) {
            addReason('required', START_DATE_LABEL, 'start-date-1');
        }

        if (!this.isSeriesEndTextValid()) {
            addReason('invalidInput', SERIES_END_DATE_LABEL, 'series-end-date');
        } else if (!this.seriesEndDate()) {
            addReason('required', SERIES_END_DATE_LABEL, 'series-end-date');
        } else if (this.isSeriesEndDateInvalid()) {
            addReason('strictOrder', SERIES_END_DATE_LABEL, 'series-end-date');
        }
        return reasons;
    }

    private computeIsSeriesEndDateInvalid(): boolean {
        const latestInitialLectureDate = this.initialLectures()
            .flatMap((lecture) => [lecture.startDate(), lecture.endDate()])
            .filter((date): date is Dayjs => date !== undefined)
            .sort((first, second) => second.valueOf() - first.valueOf())[0];
        return isFirstDateAfterOrEqualSecond(latestInitialLectureDate, this.seriesEndDate());
    }
}
