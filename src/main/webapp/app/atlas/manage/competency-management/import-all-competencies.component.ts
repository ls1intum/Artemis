import { Component, OnInit, inject } from '@angular/core';
import { Course, CourseForImportDTO } from 'app/course/shared/entities/course.model';
import { Column, ImportComponent } from 'app/shared-ui/import/import.component';

export interface ImportAllCompetenciesDialogData {
    disabledIds?: number[];
    /** The course the competencies are imported into, so that the courses related to it are listed first. */
    courseId?: number;
}
import { SearchHighlightComponent } from 'app/admin/shared/search-highlight.component';
import { TumAetUiButtonDirective } from '@tumaet/ui-angular/button';
import { TumAetUiCheckboxComponent } from '@tumaet/ui-angular/checkbox';
import { TumAetUiPaginatorComponent } from '@tumaet/ui-angular/paginator';
import { TumAetUiSearchFieldComponent } from '@tumaet/ui-angular/search-field';
import { TumAetUiTableDirective, TumAetUiTableSortableColumnComponent } from '@tumaet/ui-angular/table-directive';
import { TumAetUiTableLayoutComponent } from '@tumaet/ui-angular/table-layout';
import { ImportRowDetailsComponent } from 'app/shared-ui/import/import-row-details.component';
import { TranslateDirective } from 'app/foundation/language/translate.directive';
import { ArtemisTranslatePipe } from 'app/foundation/pipes/artemis-translate.pipe';
import { CourseForImportDTOPagingService } from 'app/course/shared/services/course-for-import-dto-paging-service';

const tableColumns: Column<Course>[] = [
    {
        name: 'TITLE',
        getProperty(entity: Course) {
            return entity.title;
        },
    },
    {
        name: 'SHORT_NAME',
        getProperty(entity: Course) {
            return entity.shortName;
        },
    },
    {
        name: 'SEMESTER',
        getProperty(entity: Course) {
            return entity.semester;
        },
    },
];

export type ImportAllFromCourseResult = {
    courseForImportDTO: CourseForImportDTO;
    importRelations: boolean;
};

@Component({
    selector: 'jhi-import-all-competencies',
    templateUrl: './import-all-competencies.component.html',
    imports: [
        TumAetUiPaginatorComponent,
        TumAetUiTableDirective,
        TumAetUiTableLayoutComponent,
        TumAetUiTableSortableColumnComponent,
        TumAetUiSearchFieldComponent,
        TumAetUiButtonDirective,
        TumAetUiCheckboxComponent,
        ImportRowDetailsComponent,
        TranslateDirective,
        ArtemisTranslatePipe,
        SearchHighlightComponent,
    ],
})
export class ImportAllCompetenciesComponent extends ImportComponent<CourseForImportDTO> implements OnInit {
    //import relations by default
    protected importRelations = true;

    private targetCourseId?: number;

    constructor() {
        const pagingService = inject(CourseForImportDTOPagingService);
        super(pagingService);
        this.columns = tableColumns;
    }

    override ngOnInit(): void {
        const dialogData = this.dialogConfig?.data as ImportAllCompetenciesDialogData | undefined;
        if (dialogData) {
            if (dialogData.disabledIds) {
                this.disabledIds = dialogData.disabledIds;
            }
            this.targetCourseId = dialogData.courseId;
        }
        super.ngOnInit();
    }

    protected override createOptions(): object | undefined {
        return this.targetCourseId !== undefined ? { courseId: this.targetCourseId } : undefined;
    }

    /**
     * Closes the modal in which the import component is opened. Returns the selected item **and if relations should be imported**
     *
     * @param item The item which was selected by the user for the import.
     */
    override selectImport(item: CourseForImportDTO) {
        this.dialogRef?.close({ courseForImportDTO: item, importRelations: this.importRelations });
    }
}
