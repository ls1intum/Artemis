import { Component, computed, input, model, output } from '@angular/core';
import { PageableSearch, SearchResult, SortingOrder } from 'app/foundation/pagination/pageable-table';
import { CourseCompetency } from 'app/atlas/shared/entities/competency.model';
import { TumAetUiCheckboxComponent } from '@tumaet/ui-angular/checkbox';
import { TumAetUiPaginatorComponent } from '@tumaet/ui-angular/paginator';
import { TumAetUiTableDirective, TumAetUiTableSortEvent, TumAetUiTableSortableColumnComponent } from '@tumaet/ui-angular/table-directive';
import { TumAetUiTableLayoutComponent } from '@tumaet/ui-angular/table-layout';
import { TranslateDirective } from 'app/foundation/language/translate.directive';
import { ArtemisTranslatePipe } from 'app/foundation/pipes/artemis-translate.pipe';
import { ImportRowDetailsComponent } from 'app/shared-ui/import/import-row-details.component';
import { MarkdownDirective } from 'app/foundation/directives/markdown.directive';
import { cloneWith } from 'app/foundation/util/deep-clone.util';

/** The competencies whose checkbox changed: one, or all of the page. */
export interface CompetencySelectionChange {
    competencies: CourseCompetency[];
    selected: boolean;
}

@Component({
    selector: 'jhi-import-competencies-table',
    templateUrl: './import-competencies-table.component.html',
    imports: [
        TumAetUiTableDirective,
        TumAetUiTableLayoutComponent,
        TumAetUiTableSortableColumnComponent,
        TumAetUiPaginatorComponent,
        TranslateDirective,
        TumAetUiCheckboxComponent,
        ArtemisTranslatePipe,
        ImportRowDetailsComponent,
        MarkdownDirective,
    ],
})
export class ImportCompetenciesTableComponent {
    content = input.required<SearchResult<CourseCompetency>>();
    search = model.required<PageableSearch>();
    displayPagination = input<boolean>(true);

    readonly loading = input(false);
    readonly emptyTitle = input.required<string>();
    readonly selectedIds = input.required<ReadonlySet<number>>();
    /** The competencies that cannot be selected, because the course has them already. */
    readonly disabledIds = input<number[]>([]);
    readonly selectionChange = output<CompetencySelectionChange>();

    protected readonly selectableOnPage = computed(() => this.content().resultsOnPage.filter((competency) => !this.disabledIds().includes(competency.id!)));
    protected readonly allOnPageSelected = computed(
        () => this.selectableOnPage().length > 0 && this.selectableOnPage().every((competency) => this.selectedIds().has(competency.id!)),
    );
    protected readonly someOnPageSelected = computed(() => !this.allOnPageSelected() && this.selectableOnPage().some((competency) => this.selectedIds().has(competency.id!)));

    protected readonly SortingOrder = SortingOrder;

    /**
     * Callback function for when the user navigates through the page results
     *
     * @param pageNumber The current page number
     */
    onPageChange(pageNumber: number) {
        this.search.update((search) => cloneWith(search, { page: pageNumber }));
    }

    /**
     * Callback function for when the user changes the sort
     * @param change an object containing the column to sort by and the order (1 ascending, -1 descending)
     */
    onSortChange(change: TumAetUiTableSortEvent) {
        this.search.update((search) => cloneWith(search, { sortedColumn: change.field, sortingOrder: change.order === 1 ? SortingOrder.ASCENDING : SortingOrder.DESCENDING }));
    }
}
