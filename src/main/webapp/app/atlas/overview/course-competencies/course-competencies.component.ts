import { TumAetUiTagComponent } from '@tumaet/ui-angular/tag';
import { TumAetUiProgressBarComponent } from '@tumaet/ui-angular/progress-bar';
import { TumAetUiSelectButtonComponent } from '@tumaet/ui-angular/select-button';
import { FormsModule } from '@angular/forms';
import { HelpIconComponent } from 'app/shared-ui/components/help-icon/help-icon.component';
import { Component, OnDestroy, OnInit, computed, inject, input, signal } from '@angular/core';
import { ActivatedRoute } from '@angular/router';
import { AlertService } from 'app/foundation/service/alert.service';
import { onError } from 'app/foundation/util/global.utils';
import { HttpErrorResponse } from '@angular/common/http';
import { Competency, CompetencyStatus, CourseCompetencyType, compareSoftDueDate, getCompetencyStatus } from 'app/atlas/shared/entities/competency.model';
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
    imports: [
        CompetencyCardComponent,
        TumAetUiTagComponent,
        TumAetUiProgressBarComponent,
        TumAetUiSelectButtonComponent,
        FormsModule,
        HelpIconComponent,
        FaIconComponent,
        TranslateDirective,
        ArtemisTranslatePipe,
    ],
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
    readonly prerequisites = signal<Competency[]>([]);
    parentParamSubscription?: Subscription;
    private tabReselectionSubscription?: Subscription;

    readonly statusFilter = signal<CompetencyStatus | 'all'>('all');
    readonly statusFilterOptions = computed(() =>
        (['all', CompetencyStatus.IN_PROGRESS, CompetencyStatus.NOT_STARTED, CompetencyStatus.MASTERED] as const).map((status) => ({
            value: status,
            labelKey: status === CompetencyStatus.MASTERED ? 'artemisApp.competency.mastered' : `artemisApp.competency.status.${status}`,
            count: this.filterByStatus(this.competencies(), status).length + this.filterByStatus(this.prerequisites(), status).length,
        })),
    );
    readonly filteredCompetencies = computed(() => this.filterByStatus(this.competencies(), this.statusFilter()));
    readonly filteredPrerequisites = computed(() => this.filterByStatus(this.prerequisites(), this.statusFilter()));

    isCollapsed = false;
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
        return this.filterByStatus(this.competencies(), CompetencyStatus.MASTERED).length;
    }

    get countPrerequisites() {
        return this.prerequisites().length;
    }

    /** Counted apart from the competencies, so the main count keeps showing the course's own learning goals */
    get countMasteredPrerequisites() {
        return this.filterByStatus(this.prerequisites(), CompetencyStatus.MASTERED).length;
    }

    /**
     * Loads all prerequisites and competencies for the course
     */
    loadData() {
        this.isLoading = true;

        this.courseCompetencyService.getAllForCourse(this.resolvedCourseId(), false).subscribe({
            next: (courseCompetencies) => {
                const courseCompetenciesResponse = courseCompetencies.body ?? [];
                this.competencies.set(courseCompetenciesResponse.filter((competency) => competency.type === CourseCompetencyType.COMPETENCY).sort(compareSoftDueDate));
                this.prerequisites.set(courseCompetenciesResponse.filter((competency) => competency.type === CourseCompetencyType.PREREQUISITE));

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

    private filterByStatus(courseCompetencies: Competency[], status: CompetencyStatus | 'all'): Competency[] {
        return courseCompetencies.filter((competency) => status === 'all' || getCompetencyStatus(competency.userProgress?.first(), competency.masteryThreshold) === status);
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
