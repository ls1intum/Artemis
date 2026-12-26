import { TumAetUiTableSortEvent } from '@tumaet/ui-angular/table-directive';
import { getIcon } from 'app/atlas/shared/entities/competency.model';
import { ButtonSize, ButtonType } from 'app/shared-ui/components/buttons/button/button.component';
import {
    KnowledgeAreaDTO,
    KnowledgeAreaForTree,
    Source,
    StandardizedCompetencyDTO,
    StandardizedCompetencyForTree,
    sourceToString,
} from 'app/atlas/shared/entities/standardized-competency.model';
import { faBan } from '@fortawesome/free-solid-svg-icons/faBan';
import { faDownLeftAndUpRightToCenter } from '@fortawesome/free-solid-svg-icons/faDownLeftAndUpRightToCenter';
import { faFileImport } from '@fortawesome/free-solid-svg-icons/faFileImport';
import { faTrash } from '@fortawesome/free-solid-svg-icons/faTrash';
import { faUpRightAndDownLeftFromCenter } from '@fortawesome/free-solid-svg-icons/faUpRightAndDownLeftFromCenter';
import { ActivatedRoute, Router } from '@angular/router';
import { Component, DestroyRef, HostListener, Injector, OnInit, computed, inject, runInInjectionContext, signal, viewChild } from '@angular/core';
import { onError } from 'app/foundation/util/global.utils';
import { KnowledgeAreaTreeComponent } from 'app/atlas/shared/standardized-competencies/knowledge-area-tree.component';
import { filter, finalize, forkJoin, map, take } from 'rxjs';
import { takeUntilDestroyed, toObservable } from '@angular/core/rxjs-interop';
import { getSourcesResource } from 'app/openapi/api/standardized-competency-resources';
import { knowledgeAreaForView, sourceForView } from 'app/atlas/shared/standardized-competencies/standardized-competency-api.mapper';
import { HttpErrorResponse } from '@angular/common/http';
import { AlertService } from 'app/foundation/service/alert.service';
import { ComponentCanDeactivate } from 'app/foundation/guard/can-deactivate.model';
import { TranslateService } from '@ngx-translate/core';
import { SortService } from 'app/foundation/service/sort.service';
import { CompetencyService } from 'app/atlas/manage/services/competency.service';
import { DocumentationType } from 'app/shared-ui/components/buttons/documentation-button/documentation-button.component';
import { PrerequisiteService } from 'app/atlas/manage/services/prerequisite.service';
import { StandardizedCompetencyFilterPageComponent } from 'app/atlas/shared/standardized-competencies/standardized-competency-filter-page.component';
import { StandardizedCompetencyService } from 'app/atlas/shared/standardized-competencies/standardized-competency.service';
import { cloneWith } from 'app/foundation/util/deep-clone.util';

interface StandardizedCompetencyForImport extends StandardizedCompetencyForTree {
    selected?: boolean;
    knowledgeAreaTitle?: string;
}

interface KnowledgeAreaForImport extends KnowledgeAreaForTree {
    children?: KnowledgeAreaForImport[];
    competencies?: StandardizedCompetencyForImport[];
}

@Component({
    template: '',
})
export abstract class CourseImportStandardizedCourseCompetenciesComponent extends StandardizedCompetencyFilterPageComponent implements OnInit, ComponentCanDeactivate {
    private readonly injector = inject(Injector);
    private readonly destroyRef = inject(DestroyRef);
    protected router = inject(Router);
    protected activatedRoute = inject(ActivatedRoute);
    protected standardizedCompetencyService = inject(StandardizedCompetencyService);
    protected alertService = inject(AlertService);
    protected translateService = inject(TranslateService);
    protected sortService = inject(SortService);

    private readonly knowledgeAreaTree = viewChild(KnowledgeAreaTreeComponent);

    protected override get knowledgeAreaTreeComponent(): KnowledgeAreaTreeComponent | undefined {
        return this.knowledgeAreaTree();
    }

    protected readonly importTitle: string = 'artemisApp.standardizedCompetency.courseImport.title';

    protected selectedCompetencies: StandardizedCompetencyForImport[] = [];
    protected selectedSortField: string | undefined = undefined;
    protected selectedSortAscending = true;
    protected selectedCompetency?: StandardizedCompetencyForImport;
    protected sourceString = '';
    protected courseId!: number; // set in ngOnInit() from the route paramMap
    protected sources: Source[] = [];
    protected readonly isLoading = signal(false);
    protected isSubmitted = false;

    // constants
    protected readonly getIcon = getIcon;
    protected readonly ButtonType = ButtonType;
    protected readonly ButtonSize = ButtonSize;
    readonly documentationType: DocumentationType = 'StandardizedCompetencies';
    // icons
    protected readonly faBan = faBan;
    protected readonly faFileImport = faFileImport;
    protected readonly faMinimize = faDownLeftAndUpRightToCenter;
    protected readonly faMaximize = faUpRightAndDownLeftFromCenter;
    protected readonly faTrash = faTrash;

    ngOnInit(): void {
        this.isLoading.set(true);
        const getKnowledgeAreasObservable = this.standardizedCompetencyService.getAllForTreeView();
        // This injection context owns both the HTTP resource and its signal bridge. A fresh
        // component gets a fresh read; the readiness barrier initializes mutable tree state once.
        const sourcesResource = runInInjectionContext(this.injector, () => getSourcesResource());
        const sourcesValue = computed(() => {
            const error = sourcesResource.error();
            if (error) {
                throw error;
            }
            return sourcesResource.value();
        });
        const getSourcesObservable = toObservable(sourcesValue, { injector: this.injector }).pipe(
            filter((sources) => sources !== undefined),
            take(1),
        );
        forkJoin([getKnowledgeAreasObservable, getSourcesObservable])
            .pipe(
                takeUntilDestroyed(this.destroyRef),
                finalize(() => {
                    sourcesResource.destroy();
                    this.isLoading.set(false);
                }),
            )
            .subscribe({
                next: ([knowledgeAreasResponse, sourcesResponse]) => {
                    const knowledgeAreas = knowledgeAreasResponse.map(knowledgeAreaForView);
                    const knowledgeAreasForImport = knowledgeAreas.map((knowledgeArea) => this.convertToKnowledgeAreaForImport(knowledgeArea));
                    this.dataSource.data = knowledgeAreasForImport;
                    knowledgeAreasForImport.forEach((knowledgeArea) => {
                        this.addSelfAndDescendantsToMap(knowledgeArea);
                        this.addSelfAndDescendantsToSelectArray(knowledgeArea);
                    });

                    this.sources = sourcesResponse.map(sourceForView);
                },
                error: (error: HttpErrorResponse) => {
                    if (!this.alertService.showsHttpErrorAlert(error)) {
                        onError(this.alertService, error);
                    }
                },
            });
        this.courseId = Number(this.activatedRoute.snapshot.paramMap.get('courseId'));
    }

    protected openCompetencyDetails(competency: StandardizedCompetencyForImport) {
        const source = this.sources.find((source) => source.id === competency.sourceId);
        this.sourceString = source ? sourceToString(source) : '';
        this.selectedCompetency = competency;
    }

    protected closeCompetencyDetails() {
        this.sourceString = '';
        this.selectedCompetency = undefined;
    }

    protected toggleSelect(selectedCompetency: StandardizedCompetencyForImport) {
        if (selectedCompetency.selected) {
            this.selectedCompetencies.push(selectedCompetency);
        } else {
            this.selectedCompetencies = this.selectedCompetencies.filter((competency) => competency.id !== selectedCompetency.id);
        }
    }

    protected deselectCompetency(selectedCompetency: StandardizedCompetencyForImport) {
        selectedCompetency.selected = false;
        if (!selectedCompetency.id) {
            return;
        }
        this.selectedCompetencies = this.selectedCompetencies.filter((competency) => competency.id !== selectedCompetency.id);
    }

    protected importCompetencies(service: CompetencyService | PrerequisiteService) {
        if (!this.selectedCompetencies.length) {
            return;
        }

        const idsToImport = this.selectedCompetencies.map((competency) => competency.id!);

        this.isLoading.set(true);
        service
            .importStandardizedCompetencies(idsToImport, this.courseId)
            .pipe(
                map((response) => response.body!.length),
                finalize(() => this.isLoading.set(false)),
            )
            .subscribe({
                next: (countImportedCompetencies) => {
                    this.isSubmitted = true;
                    this.alertService.success('artemisApp.standardizedCompetency.courseImport.success', { count: countImportedCompetencies });
                    void this.router.navigate(['../'], { relativeTo: this.activatedRoute });
                },
                error: (errorResponse: HttpErrorResponse) => onError(this.alertService, errorResponse),
            });
    }

    protected cancel() {
        void this.router.navigate(['../'], { relativeTo: this.activatedRoute });
    }

    /**
     * Callback that sorts the selected competencies
     *
     * @param sort the search object with the updated search predicate and sorting direction
     */
    protected onSelectedSortChange(event: TumAetUiTableSortEvent) {
        this.sortSelected({ predicate: event.field, ascending: event.order === 1 });
    }

    sortSelected(sort: { predicate: string; ascending: boolean }) {
        this.selectedSortField = sort.predicate;
        this.selectedSortAscending = sort.ascending;
        this.selectedCompetencies = this.sortService.sortByProperty(this.selectedCompetencies, sort.predicate, sort.ascending);
    }

    /**
     * Only allow to leave page after submitting or if no pending changes exist
     */
    canDeactivate() {
        return this.isSubmitted || (!this.isLoading() && this.selectedCompetencies.length === 0);
    }

    get canDeactivateWarning(): string {
        return this.translateService.instant('pendingChanges');
    }

    private convertToKnowledgeAreaForImport(knowledgeAreaDTO: KnowledgeAreaDTO, isVisible = true, level = 0, selected = false): KnowledgeAreaForImport {
        const children = knowledgeAreaDTO.children?.map((child) => this.convertToKnowledgeAreaForImport(child, isVisible, level + 1));
        const competencies = knowledgeAreaDTO.competencies?.map((competency) =>
            this.convertToStandardizedCompetencyForImport(competency, knowledgeAreaDTO.title, isVisible, selected),
        );
        return cloneWith(knowledgeAreaDTO, { children: children, competencies: competencies, level: level, isVisible: isVisible });
    }

    private convertToStandardizedCompetencyForImport(competencyDTO: StandardizedCompetencyDTO, knowledgeAreaTitle?: string, isVisible = true, selected = false) {
        const competencyForTree: StandardizedCompetencyForImport = cloneWith(competencyDTO, { isVisible: isVisible, knowledgeAreaTitle: knowledgeAreaTitle, selected: selected });
        return competencyForTree;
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
