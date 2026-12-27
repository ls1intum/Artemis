import { TumAetUiButtonDirective } from '@tumaet/ui-angular/button';
import { TumAetUiDialogService } from '@tumaet/ui-angular/dialog';
import { TumAetUiInputDirective } from '@tumaet/ui-angular/input';
import { TumAetUiMenuComponent, TumAetUiMenuItemDirective, TumAetUiMenuTriggerDirective } from '@tumaet/ui-angular/menu';
import { TumAetUiTableDirective, TumAetUiTableSortEvent, TumAetUiTableSortableColumnComponent } from '@tumaet/ui-angular/table-directive';
import { TumAetUiTableEmptyLayoutActionsDirective, TumAetUiTableLayoutComponent } from '@tumaet/ui-angular/table-layout';
import dayjs from 'dayjs/esm';
import { Component, DestroyRef, computed, effect, inject, input, output, signal } from '@angular/core';
import { CompetencyService } from 'app/atlas/manage/services/competency.service';
import { AlertService } from 'app/foundation/service/alert.service';
import { CompetencyWithTailRelationDTO, CourseCompetency, CourseCompetencyType, getIcon } from 'app/atlas/shared/entities/competency.model';
import { HttpErrorResponse, HttpResponse } from '@angular/common/http';
import { filter, map } from 'rxjs/operators';
import { onError } from 'app/foundation/util/global.utils';
import { Subject } from 'rxjs';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { faFileImport } from '@fortawesome/free-solid-svg-icons/faFileImport';
import { faPencilAlt } from '@fortawesome/free-solid-svg-icons/faPencilAlt';
import { faPlus } from '@fortawesome/free-solid-svg-icons/faPlus';
import { faTrash } from '@fortawesome/free-solid-svg-icons/faTrash';
import {
    ImportAllCompetenciesComponent,
    ImportAllCompetenciesDialogData,
    ImportAllFromCourseResult,
} from 'app/atlas/manage/competency-management/import-all-competencies.component';
import { TranslateService } from '@ngx-translate/core';
import { PrerequisiteService } from 'app/atlas/manage/services/prerequisite.service';
import { MarkdownDirective } from 'app/foundation/directives/markdown.directive';
import { TranslateDirective } from 'app/foundation/language/translate.directive';
import { FontAwesomeModule } from '@fortawesome/angular-fontawesome';
import { DeleteButtonDirective } from 'app/shared-ui/delete-dialog/directive/delete-button.directive';
import { ArtemisTranslatePipe } from 'app/foundation/pipes/artemis-translate.pipe';
import { RouterModule } from '@angular/router';
import { ArtemisDatePipe } from 'app/foundation/pipes/artemis-date.pipe';

@Component({
    selector: 'jhi-competency-management-table',
    templateUrl: './competency-management-table.component.html',
    imports: [
        TumAetUiButtonDirective,
        TumAetUiMenuComponent,
        TumAetUiMenuItemDirective,
        TumAetUiMenuTriggerDirective,
        MarkdownDirective,
        TranslateDirective,
        FontAwesomeModule,
        DeleteButtonDirective,
        ArtemisTranslatePipe,
        RouterModule,
        ArtemisDatePipe,
        TumAetUiInputDirective,
        TumAetUiTableDirective,
        TumAetUiTableEmptyLayoutActionsDirective,
        TumAetUiTableLayoutComponent,
        TumAetUiTableSortableColumnComponent,
    ],
})
export class CompetencyManagementTableComponent {
    private readonly competencyService: CompetencyService = inject(CompetencyService);
    private readonly prerequisiteService: PrerequisiteService = inject(PrerequisiteService);
    private readonly alertService: AlertService = inject(AlertService);
    private readonly dialogService = inject(TumAetUiDialogService);
    private readonly translateService = inject(TranslateService);

    courseId = input.required<number>();
    courseCompetencies = input<CourseCompetency[]>([]);
    competencyType = input.required<CourseCompetencyType>();
    standardizedCompetenciesEnabled = input<boolean>();

    competencyDeleted = output<number>();
    competenciesAdded = output<CourseCompetency[]>();

    service!: CompetencyService | PrerequisiteService; // set by the constructor effect (runs on first CD) before any event handler reads it
    private dialogErrorSource = new Subject<string>();
    dialogError = this.dialogErrorSource.asObservable();

    readonly faFileImport = faFileImport;
    readonly faPlus = faPlus;
    readonly faPencilAlt = faPencilAlt;
    readonly faTrash = faTrash;

    readonly getIcon = getIcon;

    readonly filterText = signal<string>('');
    readonly searchPlaceholder = signal<string>('');
    private readonly _sortPredicate = signal<string>('title');
    private readonly _sortAscending = signal<boolean>(true);

    // Getter and setter pairs backed by signals
    get sortPredicate(): string {
        return this._sortPredicate();
    }
    set sortPredicate(val: string) {
        this._sortPredicate.set(val);
    }

    get sortAscending(): boolean {
        return this._sortAscending();
    }
    set sortAscending(val: boolean) {
        this._sortAscending.set(val);
    }

    readonly filteredAndSortedCompetencies = computed(() => {
        const text = this.filterText().trim().toLowerCase();
        const predicate = this._sortPredicate();
        const ascending = this._sortAscending();

        let result = this.courseCompetencies();

        if (text) {
            result = result.filter((c) => (c.title ?? '').toLowerCase().includes(text));
        }

        result = [...result].sort((a, b) => {
            let valA: number | string;
            let valB: number | string;

            switch (predicate) {
                case 'taxonomy':
                    valA = a.taxonomy ?? '';
                    valB = b.taxonomy ?? '';
                    break;
                case 'softDueDate':
                    valA = a.softDueDate ? dayjs(a.softDueDate).valueOf() : 0;
                    valB = b.softDueDate ? dayjs(b.softDueDate).valueOf() : 0;
                    break;
                case 'masteredStudents': {
                    const totalA = a.courseProgress?.numberOfStudents ?? 0;
                    const totalB = b.courseProgress?.numberOfStudents ?? 0;
                    valA = totalA > 0 ? (a.courseProgress?.numberOfMasteredStudents ?? 0) / totalA : 0;
                    valB = totalB > 0 ? (b.courseProgress?.numberOfMasteredStudents ?? 0) / totalB : 0;
                    break;
                }
                default:
                    valA = a.title ?? '';
                    valB = b.title ?? '';
            }

            if (valA < valB) return ascending ? -1 : 1;
            if (valA > valB) return ascending ? 1 : -1;
            return 0;
        });

        return result;
    });

    constructor() {
        // Keep service in sync with competency type
        effect(() => {
            const type = this.competencyType();
            this.service = type === CourseCompetencyType.COMPETENCY ? this.competencyService : this.prerequisiteService;
            this.searchPlaceholder.set(this.translateService.instant(`artemisApp.${type}.manage.search`));
        });

        this.translateService.onLangChange.pipe(takeUntilDestroyed()).subscribe(() => {
            this.searchPlaceholder.set(this.translateService.instant(`artemisApp.${this.competencyType()}.manage.search`));
        });

        inject(DestroyRef).onDestroy(() => {
            this.dialogErrorSource.complete();
        });
    }

    onSortChange(event: TumAetUiTableSortEvent): void {
        this._sortPredicate.set(event.field);
        this._sortAscending.set(event.order === 1);
    }

    /**
     * Opens a modal for selecting a course to import all competencies from.
     */
    openImportAllModal() {
        const dialogData: ImportAllCompetenciesDialogData = {
            //unary operator is necessary as otherwise courseId is seen as a string and will not match.
            disabledIds: [this.courseId()],
            courseId: this.courseId(),
        };
        const dialogRef = this.dialogService.open<ImportAllCompetenciesComponent, ImportAllFromCourseResult, ImportAllCompetenciesDialogData>(ImportAllCompetenciesComponent, {
            header: this.translateService.instant(`artemisApp.${this.competencyType()}.importAll.title`),
            size: 'large',
            closable: true,
            closeOnEscape: true,
            dismissableMask: false,
            data: dialogData,
        });

        dialogRef.onClose.subscribe((result: ImportAllFromCourseResult | undefined) => {
            if (result) {
                const courseTitle = result.courseForImportDTO.title ?? '';

                this.service
                    .importAll(this.courseId(), result.courseForImportDTO.id!, result.importRelations)
                    .pipe(
                        filter((res: HttpResponse<Array<CompetencyWithTailRelationDTO>>) => res.ok),
                        map((res: HttpResponse<Array<CompetencyWithTailRelationDTO>>) => res.body ?? []),
                    )
                    .subscribe({
                        next: (res: Array<CompetencyWithTailRelationDTO>) => {
                            if (res.length > 0) {
                                this.alertService.success(`artemisApp.${this.competencyType()}.importAll.success`, { noOfCompetencies: res.length, courseTitle: courseTitle });
                                this.updateDataAfterImportAll(res);
                            } else {
                                this.alertService.warning(`artemisApp.${this.competencyType()}.importAll.warning`, { courseTitle: courseTitle });
                            }
                        },
                        error: (res: HttpErrorResponse) => onError(this.alertService, res),
                    });
            }
        });
    }

    /**
     * Updates the component and its relation chart with the new data from the importAll modal
     * @param res Array of DTOs containing the new competencies and relations
     * @private
     */
    updateDataAfterImportAll(res: Array<CompetencyWithTailRelationDTO>) {
        const importedCompetencies = res.map((dto) => dto.competency).filter((element): element is CourseCompetency => !!element);
        const currentList = this.courseCompetencies();
        const newOnes = importedCompetencies.filter((c) => !currentList.some((e) => e?.id === c?.id));
        if (newOnes.length) {
            this.competenciesAdded.emit(newOnes);
        }
    }

    /**
     * Delete a competency (and its relations)
     *
     * @param competencyId the id of the competency
     */
    deleteCompetency(competencyId: number) {
        this.service.delete(competencyId, this.courseId()).subscribe({
            next: () => {
                this.dialogErrorSource.next('');
                this.competencyDeleted.emit(competencyId);
            },
            error: (error: HttpErrorResponse) => this.dialogErrorSource.next(error.message),
        });
    }
}
