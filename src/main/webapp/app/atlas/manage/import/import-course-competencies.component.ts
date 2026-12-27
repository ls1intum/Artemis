import { ComponentCanDeactivate } from 'app/foundation/guard/can-deactivate.model';
import { CourseCompetencyFilter, PageableSearch, SearchResult, SortingOrder } from 'app/foundation/pagination/pageable-table';
import { CourseCompetency, CourseCompetencyType } from 'app/atlas/shared/entities/competency.model';
import { AlertService } from 'app/foundation/service/alert.service';
import { SortService } from 'app/foundation/service/sort.service';
import { onError } from 'app/foundation/util/global.utils';
import { Component, HostListener, OnInit, computed, inject, signal } from '@angular/core';
import { faBan } from '@fortawesome/free-solid-svg-icons/faBan';
import { faFileImport } from '@fortawesome/free-solid-svg-icons/faFileImport';
import { ActivatedRoute, Router } from '@angular/router';
import { CdkScrollable } from '@angular/cdk/scrolling';
import { FormsModule } from '@angular/forms';
import { FaIconComponent } from '@fortawesome/angular-fontawesome';
import { TumAetUiButtonComponent, TumAetUiButtonDirective } from '@tumaet/ui-angular/button';
import { TumAetUiCheckboxComponent } from '@tumaet/ui-angular/checkbox';
import { TumAetUiSelectButtonComponent } from '@tumaet/ui-angular/select-button';
import { CourseTitleBarTitleDirective } from 'app/course/shared/directives/course-title-bar-title.directive';
import { TranslateDirective } from 'app/foundation/language/translate.directive';
import { ArtemisTranslatePipe } from 'app/foundation/pipes/artemis-translate.pipe';
import { TranslateService } from '@ngx-translate/core';
import { HttpErrorResponse } from '@angular/common/http';
import { CompetencySearchComponent } from 'app/atlas/manage/import/competency-search.component';
import { CompetencySelectionChange, ImportCompetenciesTableComponent } from 'app/atlas/manage/import/import-competencies-table.component';
import { BaseApiHttpService } from 'app/foundation/service/base-api-http.service';
import { Subscription } from 'rxjs';
import { CourseCompetencyService } from 'app/atlas/shared/services/course-competency.service';
import { cloneWith, deepClone } from 'app/foundation/util/deep-clone.util';

/** What the common template (import-course-competencies.component.html) uses. */
export const IMPORT_COURSE_COMPETENCIES_IMPORTS = [
    ArtemisTranslatePipe,
    CdkScrollable,
    CompetencySearchComponent,
    FaIconComponent,
    FormsModule,
    ImportCompetenciesTableComponent,
    CourseTitleBarTitleDirective,
    TranslateDirective,
    TumAetUiButtonComponent,
    TumAetUiButtonDirective,
    TumAetUiCheckboxComponent,
    TumAetUiSelectButtonComponent,
];

/**
 * An abstract component used to import course competencies. Its concrete implementations are
 * {@link ImportCompetenciesComponent} and {@link ImportPrerequisitesComponent}
 */
@Component({
    template: '',
})
export abstract class ImportCourseCompetenciesComponent implements OnInit, ComponentCanDeactivate {
    protected readonly activatedRoute: ActivatedRoute = inject(ActivatedRoute);
    protected readonly router: Router = inject(Router);
    protected readonly courseCompetencyService: CourseCompetencyService = inject(CourseCompetencyService);
    protected readonly alertService: AlertService = inject(AlertService);
    private readonly translateService: TranslateService = inject(TranslateService);
    private readonly sortingService: SortService = inject(SortService);

    // this attribute has to be set when using the common template (import-course-competencies.component.html)
    abstract entityType: string;
    // set this attribute to hide the options to import relation
    allowRelationImport = false;

    courseId!: number; // set in ngOnInit() from the route paramMap
    readonly isLoading = signal(false);
    isSubmitted = false;
    importRelations = true;
    /** The competencies the course has already. */
    readonly disabledIds = signal<number[]>([]);
    readonly searchedCourseCompetencies = signal<SearchResult<CourseCompetency>>({ resultsOnPage: [], numberOfPages: 0 });
    readonly selectedCourseCompetencies = signal<CourseCompetency[]>([]);
    protected readonly selectedIds = computed(() => new Set(this.selectedCourseCompetencies().map((competency) => competency.id!)));
    protected readonly views = ['all', 'selected'];
    protected readonly view = signal('all');

    //filter and search objects for the course competency search.
    filter: CourseCompetencyFilter = {
        courseTitle: '',
        description: '',
        semester: '',
        title: '',
    };
    search: PageableSearch = {
        page: 1,
        pageSize: 10,
        sortingOrder: SortingOrder.DESCENDING,
        sortedColumn: 'ID',
    };

    //search object for the selected course competencies. As we don't want pagination page and pageSize are 0
    selectedCourseCompetenciesSearch: PageableSearch = {
        page: 0,
        pageSize: 0,
        sortingOrder: SortingOrder.DESCENDING,
        sortedColumn: 'ID',
    };

    //Icons
    protected readonly faBan = faBan;
    protected readonly faFileImport = faFileImport;
    //used for sorting of the selected course competencies
    protected readonly columnMapping: { [key: string]: string } = {
        ID: 'id',
        TITLE: 'title',
        COURSE_TITLE: 'course.title',
        SEMESTER: 'course.semester',
    };

    ngOnInit(): void {
        this.courseId = Number(this.activatedRoute.snapshot.paramMap.get('courseId'));
        // load competencies and prerequisites of this course to disable their checkboxes
        const courseCompetencySubscription = this.courseCompetencyService.getAllForCourse(this.courseId);
        courseCompetencySubscription.subscribe({
            next: (courseCompetenciesResponse) => {
                const courseCompetencies = courseCompetenciesResponse.body ?? [];
                this.disabledIds.set(
                    courseCompetencies
                        .flatMap((courseCompetency) => {
                            switch (courseCompetency.type) {
                                case CourseCompetencyType.COMPETENCY:
                                    return [courseCompetency.id];
                                case CourseCompetencyType.PREREQUISITE:
                                    return [courseCompetency.id, courseCompetency.linkedCourseCompetency?.id];
                            }
                            return undefined;
                        })
                        .filter((id): id is number => !!id),
                );
                this.performSearch();
            },
            error: (error: HttpErrorResponse) => onError(this.alertService, error),
        });
    }

    /**
     * Submits the course competencies to import and if successful, should navigate back
     */
    abstract onSubmit(): void;

    /**
     * Callback that updates the filter for the competency search and fetches new data from the server, once the user stops typing.
     *
     * @param filter the new filter
     */
    filterChange(filter: CourseCompetencyFilter) {
        this.filter = filter;
        //navigate back to the first page when the filter changes
        this.search = cloneWith(this.search, { page: 1 });
        this.view.set('all');
        this.debouncedSearch();
    }

    private readonly debouncedSearch = BaseApiHttpService.debounce(() => this.performSearch(), 300);
    private searchSubscription?: Subscription;

    /**
     * Callback that updates the pagination/sorting for the competency search and fetches new data from the server.
     *
     * @param search the new pagination/sorting
     */
    searchChange(search: PageableSearch) {
        this.search = search;
        this.performSearch();
    }

    /**
     * Fetches a page of course competencies matching a PageableSearch from the server. A newer search replaces an older one.
     */
    performSearch() {
        this.isLoading.set(true);
        this.searchSubscription?.unsubscribe();
        this.searchSubscription = this.courseCompetencyService.getForImport(cloneWith(this.filter, deepClone(this.search))).subscribe({
            next: (res) => {
                this.searchedCourseCompetencies.set(res);
                this.isLoading.set(false);
            },
            error: (error: HttpErrorResponse) => {
                this.isLoading.set(false);
                onError(this.alertService, error);
            },
        });
    }

    /**
     * Callback that sorts the selected course competencies
     *
     * @param search the PageableSearch object with the updated sorting data
     */
    sortSelected(search: PageableSearch) {
        this.selectedCourseCompetenciesSearch = search;
        this.selectedCourseCompetencies.update((competencies) =>
            this.sortingService.sortByProperty([...competencies], this.columnMapping[search.sortedColumn], search.sortingOrder === SortingOrder.ASCENDING),
        );
    }

    /**
     * Adds competencies to the selection or removes them. The selection stays while the user searches or changes the page.
     *
     * @param change the competencies and whether they are selected now
     */
    changeSelection({ competencies, selected }: CompetencySelectionChange) {
        const ids = competencies.map((competency) => competency.id);
        const others = this.selectedCourseCompetencies().filter((competency) => !ids.includes(competency.id));
        this.selectedCourseCompetencies.set(selected ? [...others, ...competencies] : others);
        this.sortSelected(this.selectedCourseCompetenciesSearch);
    }

    /**
     * Only allows submitting if at least one competency has been selected for import
     */
    isSubmitPossible() {
        return this.selectedCourseCompetencies().length > 0;
    }

    /**
     * Cancels the import and navigates back
     */
    onCancel() {
        void this.router.navigate(['../'], { relativeTo: this.activatedRoute });
    }

    /**
     * Only allow to leave page after submitting or if no pending changes exist
     */
    canDeactivate() {
        return this.isSubmitted || (!this.isLoading() && this.selectedCourseCompetencies().length === 0);
    }

    get canDeactivateWarning(): string {
        return this.translateService.instant('pendingChanges');
    }

    /**
     * Displays the alert for confirming refreshing or closing the page if there are unsaved changes
     * NOTE: while the beforeunload event might be deprecated in the future, it is currently the only way to display a confirmation dialog when the user tries to leave the page
     * @param event the beforeunload event
     */
    @HostListener('window:beforeunload', ['$event'])
    unloadNotification(event: BeforeUnloadEvent) {
        if (!this.canDeactivate()) {
            event.preventDefault();
            return this.canDeactivateWarning;
        }
        return true;
    }
}
