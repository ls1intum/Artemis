import { TumAetUiButtonDirective } from '@tumaet/ui-angular/button';
import { TumAetUiProgressSpinnerComponent } from '@tumaet/ui-angular/progress-spinner';
import { TumAetUiTagComponent } from '@tumaet/ui-angular/tag';
import { TumAetUiTooltipDirective } from '@tumaet/ui-angular/tooltip';
import dayjs from 'dayjs/esm';
import { Component, OnDestroy, OnInit, inject, signal } from '@angular/core';
import { ActivatedRoute, RouterLink } from '@angular/router';
import {
    CompetencyLectureUnitLink,
    CompetencyProgress,
    ConfidenceReason,
    CourseCompetency,
    MEDIUM_COMPETENCY_LINK_WEIGHT,
    getConfidence,
    getIcon,
    getMastery,
    getProgress,
} from 'app/atlas/shared/entities/competency.model';
import { AlertService } from 'app/foundation/service/alert.service';
import { onError } from 'app/foundation/util/global.utils';
import { HttpErrorResponse } from '@angular/common/http';
import { LectureUnitType } from 'app/lecture/shared/entities/lecture-unit/lectureUnit.model';
import { LectureUnitCompletionEvent } from 'app/lecture/overview/course-lectures/details/course-lecture-details.component';
import { LectureUnitService } from 'app/lecture/manage/lecture-units/services/lecture-unit.service';
import { ExerciseUnit } from 'app/lecture/shared/entities/lecture-unit/exerciseUnit.model';
import { faPencilAlt } from '@fortawesome/free-solid-svg-icons/faPencilAlt';
import { CourseCompetencyApi } from 'app/openapi/api/course-competency-api';
import type { CompetencyProgress as UpdatedProgress } from 'app/openapi/model/competency-progress';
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
import { SidePanelComponent } from 'app/shared-ui/side-panel/side-panel.component';
import { HelpIconComponent } from 'app/shared-ui/components/help-icon/help-icon.component';
import { ArtemisTranslatePipe } from 'app/foundation/pipes/artemis-translate.pipe';
import { ArtemisTimeAgoPipe } from 'app/foundation/pipes/artemis-time-ago.pipe';
import { MarkdownDirective } from 'app/foundation/directives/markdown.directive';
import { FireworksComponent } from 'app/atlas/overview/fireworks/fireworks.component';
import { ScienceEventType } from 'app/openapi/model/science-event-type';
import { ScienceService } from 'app/foundation/science/science.service';
import { cloneWith, hydrate } from 'app/foundation/util/deep-clone.util';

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
        TumAetUiTooltipDirective,
        RouterLink,
        ExerciseUnitComponent,
        AttachmentVideoUnitComponent,
        TextUnitComponent,
        OnlineUnitComponent,
        CompetencyRingsComponent,
        SidePanelComponent,
        HelpIconComponent,
        ArtemisTranslatePipe,
        ArtemisTimeAgoPipe,
        MarkdownDirective,
    ],
})
export class CourseCompetenciesDetailsComponent implements OnInit, OnDestroy {
    private courseStorageService = inject(CourseStorageService);
    private alertService = inject(AlertService);
    private activatedRoute = inject(ActivatedRoute);
    private courseCompetencyService = inject(CourseCompetencyService);
    private lectureUnitService = inject(LectureUnitService);
    private readonly scienceService = inject(ScienceService);
    private readonly competencyApi = inject(CourseCompetencyApi);
    private videoRefresh?: Subscription;

    competencyId?: number;
    course?: Course;
    readonly courseId = signal<number | undefined>(undefined);
    readonly isLoading = signal(false);
    readonly competency = signal<CourseCompetency | undefined>(undefined);
    readonly competencyProgress = signal<CompetencyProgress | undefined>(undefined);
    readonly showFireworks = signal(false);
    paramsSubscription?: Subscription;

    readonly LectureUnitType = LectureUnitType;
    protected readonly ConfidenceReason = ConfidenceReason;

    faPencilAlt = faPencilAlt;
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

                this.scienceService.logEvent(ScienceEventType.CompetencyOpen, this.competencyId, this.courseId());
            });
        }
    }

    ngOnDestroy(): void {
        this.paramsSubscription?.unsubscribe();
        this.videoRefresh?.unsubscribe();
    }

    private loadData() {
        this.isLoading.set(true);

        this.courseCompetencyService.findById(this.competencyId!, this.courseId()!).subscribe({
            next: (competency) => {
                this.competency.set(competency);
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
     * Add exercises as lecture units for display
     * @private
     */
    private handleExerciseLinks() {
        const competency = this.competency();
        if (competency?.exerciseLinks) {
            competency.lectureUnitLinks = competency.lectureUnitLinks ?? [];
            competency.lectureUnitLinks.push(
                ...competency.exerciseLinks.map((exerciseLink) => {
                    const exerciseUnit = new ExerciseUnit();
                    exerciseUnit.id = exerciseLink.exercise?.id;
                    exerciseUnit.exercise = exerciseLink.exercise;
                    return new CompetencyLectureUnitLink(competency, exerciseUnit, MEDIUM_COMPETENCY_LINK_WEIGHT);
                }),
            );
        }
    }

    showFireworksIfMastered() {
        if (this.mastery >= 100 && !this.showFireworks()) {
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
        return this.mastery >= 100;
    }

    refreshVideoProgress(): void {
        const courseId = this.courseId();
        const competencyId = this.competencyId;
        if (!courseId || !competencyId || this.competency()?.course?.isAtLeastTutor) {
            return;
        }
        // The asynchronous update for other competencies may still be running.
        this.videoRefresh?.unsubscribe();
        this.videoRefresh = this.competencyApi.recalculateCompetencyStudentProgress(courseId, competencyId).subscribe({
            next: (progress) => {
                if (progress && this.competencyId === competencyId && this.courseId() === courseId) {
                    this.publishProgress(progress);
                }
            },
            error: (error: HttpErrorResponse) => onError(this.alertService, error),
        });
    }

    private publishProgress(progress: UpdatedProgress): void {
        const updated: CompetencyProgress = {
            progress: progress.progress,
            confidence: progress.confidence,
            confidenceReason: progress.confidenceReason && ConfidenceReason[progress.confidenceReason],
        };
        this.competencyProgress.set(updated);
        this.competency.update((competency) => (competency ? hydrate(Object.create(Object.getPrototypeOf(competency)), competency, { userProgress: [updated] }) : competency));
        this.showFireworksIfMastered();
    }

    completeLectureUnit(event: LectureUnitCompletionEvent): void {
        if (!event.lectureUnit.lecture || !event.lectureUnit.visibleToStudents || event.lectureUnit.completed === event.completed) {
            return;
        }

        // Route through the shared helper so the completion request and the (zoneless) reactivity handling stay consistent.
        this.lectureUnitService.completeLectureUnit(
            event.lectureUnit.lecture,
            event,
            (progress) => {
                this.publishLectureUnitCompletion(event.lectureUnit.id!, event.completed);
                if (progress) {
                    this.videoRefresh?.unsubscribe();
                    this.publishProgress(progress);
                }
            },
            this.competencyId,
        );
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

    get softDueDatePassed(): boolean {
        return dayjs().isAfter(this.competency()?.softDueDate);
    }
}
