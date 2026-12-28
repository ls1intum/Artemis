import { TumAetUiTagComponent } from '@tumaet/ui-angular/tag';
import { Component, OnDestroy, OnInit, computed, inject, input, signal } from '@angular/core';
import { ActivatedRoute } from '@angular/router';
import { AlertService } from 'app/foundation/service/alert.service';
import { onError } from 'app/foundation/util/global.utils';
import { HttpErrorResponse } from '@angular/common/http';
import { Competency, CourseCompetencyType, compareSoftDueDate, getMastery } from 'app/atlas/shared/entities/competency.model';
import { Prerequisite } from 'app/atlas/shared/entities/prerequisite.model';
import { Subscription } from 'rxjs';
import { CourseTabRefreshService } from 'app/course/overview/services/course-tab-refresh.service';
import { Course } from 'app/course/shared/entities/course.model';
import { faAngleDown } from '@fortawesome/free-solid-svg-icons/faAngleDown';
import { faAngleUp } from '@fortawesome/free-solid-svg-icons/faAngleUp';
import { CourseStorageService } from 'app/course/manage/services/course-storage.service';
import { CourseCompetencyService } from 'app/atlas/shared/services/course-competency.service';
import { CompetencyCardComponent } from 'app/atlas/overview/competency-card/competency-card.component';
import { FaIconComponent } from '@fortawesome/angular-fontawesome';
import { TranslateDirective } from 'app/foundation/language/translate.directive';
import { ArtemisTranslatePipe } from 'app/foundation/pipes/artemis-translate.pipe';
import { ScienceEventType } from 'app/foundation/science/science.model';
import { ScienceService } from 'app/foundation/science/science.service';

@Component({
    selector: 'jhi-course-competencies',
    templateUrl: './course-competencies.component.html',
    imports: [CompetencyCardComponent, TumAetUiTagComponent, FaIconComponent, TranslateDirective, ArtemisTranslatePipe],
})
export class CourseCompetenciesComponent implements OnInit, OnDestroy {
    private activatedRoute = inject(ActivatedRoute);
    private alertService = inject(AlertService);
    private courseStorageService = inject(CourseStorageService);
    private courseCompetencyService = inject(CourseCompetencyService);
    private readonly scienceService = inject(ScienceService);
    private courseTabRefreshService = inject(CourseTabRefreshService);

    courseId = input<number>();
    private _resolvedCourseId?: number;
    resolvedCourseId = computed(() => this.courseId() ?? this._resolvedCourseId!);

    isLoading = false;
    course?: Course;
    readonly competencies = signal<Competency[]>([]);
    readonly prerequisites = signal<Prerequisite[]>([]);
    parentParamSubscription?: Subscription;
    private tabReselectionSubscription?: Subscription;

    isCollapsed = true;
    faAngleDown = faAngleDown;
    faAngleUp = faAngleUp;

    ngOnInit(): void {
        const courseIdParams$ = this.activatedRoute.parent?.parent?.params;
        if (courseIdParams$) {
            this.parentParamSubscription = courseIdParams$.subscribe((params) => {
                this.scienceService.logEvent(ScienceEventType.COMPETENCY__OPEN_OVERVIEW, Number(params.courseId), Number(params.courseId));
            });
        }

        // Resolve courseId from input or route params
        this._resolvedCourseId = this.courseId() ?? Number(this.activatedRoute.parent?.parent?.snapshot.paramMap.get('courseId'));
        if (!this._resolvedCourseId || isNaN(this._resolvedCourseId)) {
            this.alertService.error('artemisApp.error.invalidCourseId');
            return;
        }
        this.course = this.courseStorageService.getCourse(this.resolvedCourseId());

        this.loadData();
        // Selecting this tab while already on it acts as a refresh
        this.tabReselectionSubscription = this.courseTabRefreshService.reselections(this.activatedRoute).subscribe(() => this.loadData());
    }

    ngOnDestroy(): void {
        this.tabReselectionSubscription?.unsubscribe();
        this.parentParamSubscription?.unsubscribe();
    }

    get countCompetencies() {
        return this.competencies().length;
    }

    get countMasteredCompetencies() {
        return this.competencies().filter((competency) => getMastery(competency.userProgress?.first()) >= (competency.masteryThreshold ?? 100)).length;
    }

    get countPrerequisites() {
        return this.prerequisites().length;
    }

    /**
     * Loads all prerequisites and competencies for the course
     */
    loadData() {
        this.isLoading = true;

        this.courseCompetencyService.getAllForCourse(this.resolvedCourseId(), false).subscribe({
            next: (courseCompetencies) => {
                const courseCompetenciesResponse = courseCompetencies.body ?? [];
                this.competencies.set(
                    courseCompetenciesResponse.filter((competency): competency is Competency => competency.type === CourseCompetencyType.COMPETENCY).sort(compareSoftDueDate),
                );
                this.prerequisites.set(courseCompetenciesResponse.filter((competency): competency is Prerequisite => competency.type === CourseCompetencyType.PREREQUISITE));

                // Also update the course, so we do not need to fetch again next time
                if (this.course) {
                    this.course.competencies = this.competencies();
                    this.course.prerequisites = this.prerequisites();
                }
                this.isLoading = false;
            },
            error: (errorResponse: HttpErrorResponse) => onError(this.alertService, errorResponse),
        });
    }

    /**
     * Calculates a unique identity for each competency card shown in the component
     * @param index The index in the list
     * @param competency The competency of the current iteration
     */
    identify(index: number, competency: Competency) {
        return `${index}-${competency.id}`;
    }
}
