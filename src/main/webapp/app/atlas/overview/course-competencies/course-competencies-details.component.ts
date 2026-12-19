import { TumAetUiButtonDirective } from '@tumaet/ui-angular/button';
import { TumAetUiProgressSpinnerComponent } from '@tumaet/ui-angular/progress-spinner';
import { TumAetUiTagComponent } from '@tumaet/ui-angular/tag';
import { TumAetUiProgressBarComponent } from '@tumaet/ui-angular/progress-bar';
import { TumAetUiEmptyStateComponent } from '@tumaet/ui-angular/empty-state';
import dayjs from 'dayjs/esm';
import { Component, OnDestroy, OnInit, inject, signal } from '@angular/core';
import { ActivatedRoute, RouterLink } from '@angular/router';
import {
    Competency,
    CompetencyLectureUnitLink,
    CompetencyProgress,
    ConfidenceReason,
    CourseCompetencyType,
    MEDIUM_COMPETENCY_LINK_WEIGHT,
    getConfidence,
    getIcon,
    getMastery,
    getProgress,
    isMasteryReached,
} from 'app/atlas/shared/entities/competency.model';
import { AlertService } from 'app/foundation/service/alert.service';
import { onError } from 'app/foundation/util/global.utils';
import { HttpErrorResponse } from '@angular/common/http';
import { LectureUnitType } from 'app/lecture/shared/entities/lecture-unit/lectureUnit.model';
import { LectureUnitCompletionEvent } from 'app/lecture/overview/course-lectures/details/course-lecture-details.component';
import { LectureUnitService } from 'app/lecture/manage/lecture-units/services/lecture-unit.service';
import { ExerciseUnit } from 'app/lecture/shared/entities/lecture-unit/exerciseUnit.model';
import { faPencilAlt } from '@fortawesome/free-solid-svg-icons/faPencilAlt';
import { faBookOpen } from '@fortawesome/free-solid-svg-icons/faBookOpen';
import { Subscription, combineLatest } from 'rxjs';
import { CourseStorageService } from 'app/course/manage/services/course-storage.service';
import { Course } from 'app/course/shared/entities/course.model';
import { CourseCompetencyService } from 'app/atlas/shared/services/course-competency.service';
import { TranslateDirective } from 'app/foundation/language/translate.directive';
import { FaIconComponent } from '@fortawesome/angular-fontawesome';
import { ExerciseUnitComponent } from 'app/lecture/overview/course-lectures/exercise-unit/exercise-unit.component';
import { AttachmentVideoUnitComponent } from 'app/lecture/overview/course-lectures/attachment-video-unit/attachment-video-unit.component';
import { TextUnitComponent } from 'app/lecture/overview/course-lectures/text-unit/text-unit.component';
import { OnlineUnitComponent } from 'app/lecture/overview/course-lectures/online-unit/online-unit.component';
import { CompetencyRingsComponent } from 'app/atlas/shared/competency-rings/competency-rings.component';
import { HelpIconComponent } from 'app/shared-ui/components/help-icon/help-icon.component';
import { ArtemisTranslatePipe } from 'app/foundation/pipes/artemis-translate.pipe';
import { ArtemisTimeAgoPipe } from 'app/foundation/pipes/artemis-time-ago.pipe';
import { MarkdownDirective } from 'app/foundation/directives/markdown.directive';
import { CourseTitleBarActionsDirective } from 'app/course/shared/directives/course-title-bar-actions.directive';
import { FireworksComponent } from 'app/atlas/overview/fireworks/fireworks.component';
import { ScienceEventType } from 'app/foundation/science/science.model';
import { ScienceService } from 'app/foundation/science/science.service';
import { cloneWith, hydrate } from 'app/foundation/util/deep-clone.util';

/**
 * Compares two dates, earliest first; a missing date comes last.
 */
function compareOptionalDates(first?: dayjs.Dayjs, second?: dayjs.Dayjs): number {
    if (!first || !second) {
        return (first ? 0 : 1) - (second ? 0 : 1);
    }
    return first.valueOf() - second.valueOf();
}

/**
 * Orders lecture units by their release date, then by id, which follows the order they were created in.
 */
function compareLectureUnitLinks(first: CompetencyLectureUnitLink, second: CompetencyLectureUnitLink): number {
    return compareOptionalDates(first.lectureUnit?.releaseDate, second.lectureUnit?.releaseDate) || (first.lectureUnit?.id ?? 0) - (second.lectureUnit?.id ?? 0);
}

/**
 * The group of an exercise in the order: upcoming exercises first, then those whose due date has passed, then those without a due date.
 */
function dueDateGroup(dueDate: dayjs.Dayjs | undefined, now: dayjs.Dayjs): number {
    if (!dueDate) {
        return 2;
    }
    return dueDate.isBefore(now) ? 1 : 0;
}

/**
 * Orders exercises so the next one to work on comes first: upcoming exercises by due date, soonest first,
 * then exercises whose due date has passed, most recent first, then exercises without a due date. Ties are sorted by title.
 */
function compareExerciseUnitLinks(first: CompetencyLectureUnitLink, second: CompetencyLectureUnitLink, now: dayjs.Dayjs): number {
    const firstExercise = (first.lectureUnit as ExerciseUnit).exercise;
    const secondExercise = (second.lectureUnit as ExerciseUnit).exercise;
    const firstGroup = dueDateGroup(firstExercise?.dueDate, now);
    const secondGroup = dueDateGroup(secondExercise?.dueDate, now);
    if (firstGroup !== secondGroup) {
        return firstGroup - secondGroup;
    }
    const byDueDate = compareOptionalDates(firstExercise?.dueDate, secondExercise?.dueDate);
    return (
        (firstGroup === 1 ? -byDueDate : byDueDate) ||
        (firstExercise?.title ?? '').localeCompare(secondExercise?.title ?? '') ||
        (firstExercise?.id ?? 0) - (secondExercise?.id ?? 0)
    );
}

@Component({
    selector: 'jhi-course-competencies-details',
    templateUrl: './course-competencies-details.component.html',
    imports: [
        FireworksComponent,
        TranslateDirective,
        FaIconComponent,
        TumAetUiButtonDirective,
        TumAetUiProgressSpinnerComponent,
        TumAetUiTagComponent,
        TumAetUiProgressBarComponent,
        TumAetUiEmptyStateComponent,
        RouterLink,
        ExerciseUnitComponent,
        AttachmentVideoUnitComponent,
        TextUnitComponent,
        OnlineUnitComponent,
        CompetencyRingsComponent,
        HelpIconComponent,
        ArtemisTranslatePipe,
        ArtemisTimeAgoPipe,
        MarkdownDirective,
        CourseTitleBarActionsDirective,
    ],
})
export class CourseCompetenciesDetailsComponent implements OnInit, OnDestroy {
    private courseStorageService = inject(CourseStorageService);
    private alertService = inject(AlertService);
    private activatedRoute = inject(ActivatedRoute);
    private courseCompetencyService = inject(CourseCompetencyService);
    private lectureUnitService = inject(LectureUnitService);
    private readonly scienceService = inject(ScienceService);

    competencyId?: number;
    course?: Course;
    readonly courseId = signal<number | undefined>(undefined);
    readonly isLoading = signal(false);
    readonly competency = signal<Competency | undefined>(undefined);
    readonly competencyProgress = signal<CompetencyProgress | undefined>(undefined);
    readonly showFireworks = signal(false);
    paramsSubscription?: Subscription;

    readonly LectureUnitType = LectureUnitType;
    readonly CourseCompetencyType = CourseCompetencyType;
    protected readonly ConfidenceReason = ConfidenceReason;

    faPencilAlt = faPencilAlt;
    faBookOpen = faBookOpen;
    getIcon = getIcon;

    ngOnInit(): void {
        // example route looks like: /courses/1/competencies/10
        const courseIdParams$ = this.activatedRoute.parent?.parent?.params;
        const competencyIdParams$ = this.activatedRoute.params;

        if (courseIdParams$) {
            this.paramsSubscription = combineLatest([courseIdParams$, competencyIdParams$]).subscribe(([courseIdParams, competencyIdParams]) => {
                this.competencyId = Number(competencyIdParams.competencyId);
                this.courseId.set(Number(courseIdParams.courseId));
                this.course = this.courseStorageService.getCourse(this.courseId()!);
                if (this.competencyId && this.courseId()) {
                    this.loadData();
                }

                this.scienceService.logEvent(ScienceEventType.COMPETENCY__OPEN, this.competencyId, this.courseId());
            });
        }
    }

    ngOnDestroy(): void {
        this.paramsSubscription?.unsubscribe();
    }

    private loadData() {
        this.isLoading.set(true);

        this.courseCompetencyService.findById(this.competencyId!, this.courseId()!).subscribe({
            next: (competencyResp) => {
                this.competency.set(competencyResp.body!);
                this.competencyProgress.set(this.getUserProgress());

                this.handleExerciseLinks();

                this.isLoading.set(false);
            },
            error: (errorResponse: HttpErrorResponse) => {
                this.isLoading.set(false);
                onError(this.alertService, errorResponse);
            },
        });
    }

    /**
     * Add exercises as lecture units for display, after the lecture units.
     * The server sends the links in no particular order, so both are sorted to keep the same order on every load.
     * @private
     */
    private handleExerciseLinks() {
        const competency = this.competency();
        if (!competency) {
            return;
        }
        const lectureUnitLinks = [...(competency.lectureUnitLinks ?? [])].sort(compareLectureUnitLinks);
        const exerciseUnitLinks = (competency.exerciseLinks ?? []).map((exerciseLink) => {
            const exerciseUnit = new ExerciseUnit();
            exerciseUnit.id = exerciseLink.exercise?.id;
            exerciseUnit.exercise = exerciseLink.exercise;
            // Keep the weight the instructor set, so the relevance arrows show the real relevance of the exercise
            return new CompetencyLectureUnitLink(competency, exerciseUnit, exerciseLink.weight ?? MEDIUM_COMPETENCY_LINK_WEIGHT);
        });
        const now = dayjs();
        exerciseUnitLinks.sort((first, second) => compareExerciseUnitLinks(first, second, now));
        competency.lectureUnitLinks = [...lectureUnitLinks, ...exerciseUnitLinks];
    }

    showFireworksIfMastered() {
        if (this.isMastered && !this.showFireworks()) {
            setTimeout(() => this.showFireworks.set(true), 1000);
            setTimeout(() => this.showFireworks.set(false), 6000);
        }
    }

    getUserProgress(): CompetencyProgress {
        const userProgress = this.competency()?.userProgress;
        if (userProgress?.length) {
            return userProgress.first()!;
        }
        return { progress: 0, confidence: 1 };
    }

    get progress(): number {
        return getProgress(this.competencyProgress());
    }

    get confidence(): number {
        return getConfidence(this.competencyProgress());
    }

    get mastery(): number {
        return getMastery(this.competencyProgress());
    }

    get isMastered(): boolean {
        return isMasteryReached(this.competencyProgress(), this.competency()?.masteryThreshold);
    }

    completeLectureUnit(event: LectureUnitCompletionEvent): void {
        if (!event.lectureUnit.lecture || !event.lectureUnit.visibleToStudents || event.lectureUnit.completed === event.completed) {
            return;
        }

        // Route through the shared helper so the completion request and the (zoneless) reactivity handling stay consistent.
        this.lectureUnitService.completeLectureUnit(event.lectureUnit.lecture, event, () => {
            // Publish a fresh lecture-unit reference so the unit card's signal input updates.
            this.publishLectureUnitCompletion(event.lectureUnit.id!, event.completed);

            this.courseCompetencyService.getProgress(this.competencyId!, this.courseId()!, true).subscribe({
                next: (resp) => {
                    this.competencyProgress.set(resp.body!);
                    // Publish a new competency reference (a same-reference update would not notify zoneless change detection).
                    this.competency.update((competency) =>
                        competency ? hydrate(Object.create(Object.getPrototypeOf(competency)), competency, { userProgress: [resp.body!] }) : competency,
                    );
                    this.showFireworksIfMastered();
                },
            });
        });
    }

    /**
     * Replaces the matching lecture unit inside the competency with a fresh reference carrying the new completion state,
     * so the unit card reacts. A plain in-place mutation would keep the same object reference and not notify change detection.
     */
    private publishLectureUnitCompletion(lectureUnitId: number, completed: boolean): void {
        this.competency.update((competency) => {
            if (!competency?.lectureUnitLinks) {
                return competency;
            }
            const lectureUnitLinks = competency.lectureUnitLinks.map((link) =>
                link.lectureUnit?.id === lectureUnitId
                    ? hydrate(Object.create(Object.getPrototypeOf(link)), link, { lectureUnit: cloneWith(link.lectureUnit, { completed }) })
                    : link,
            );
            return hydrate(Object.create(Object.getPrototypeOf(competency)), competency, { lectureUnitLinks });
        });
    }

    get hasLearningMaterial(): boolean {
        return !!this.competency()?.lectureUnitLinks?.length;
    }

    get showsMastery(): boolean {
        return this.hasLearningMaterial || this.isMastered;
    }

    get softDueDatePassed(): boolean {
        return dayjs().isAfter(this.competency()?.softDueDate);
    }
}
