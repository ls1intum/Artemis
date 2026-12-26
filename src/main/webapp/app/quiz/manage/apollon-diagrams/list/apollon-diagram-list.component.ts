import { Component, computed, effect, inject, input, output, signal } from '@angular/core';
import { HttpResponse } from '@angular/common/http';
import { ActivatedRoute } from '@angular/router';
import { TranslateService } from '@ngx-translate/core';
import { Subject } from 'rxjs';
import { AlertService } from 'app/foundation/service/alert.service';
import { ApollonDiagramCreateFormComponent } from 'app/quiz/manage/apollon-diagrams/create-form/apollon-diagram-create-form.component';
import { ApollonDiagramService } from 'app/quiz/manage/apollon-diagrams/services/apollon-diagram.service';
import { ApollonDiagram } from 'app/modeling/shared/entities/apollon-diagram.model';
import { SortService } from 'app/foundation/service/sort.service';
import { CourseManagementService } from 'app/course/manage/services/course-management.service';
import { Course } from 'app/course/shared/entities/course.model';
import { faPlus } from '@fortawesome/free-solid-svg-icons/faPlus';
import { faTrash } from '@fortawesome/free-solid-svg-icons/faTrash';
import { faXmark } from '@fortawesome/free-solid-svg-icons/faXmark';
import { TranslateDirective } from 'app/foundation/language/translate.directive';
import { FaIconComponent } from '@fortawesome/angular-fontawesome';
import { ArtemisTranslatePipe } from 'app/foundation/pipes/artemis-translate.pipe';
import { DeleteButtonDirective } from 'app/shared-ui/delete-dialog/directive/delete-button.directive';
import { TumAetUiButtonDirective } from '@tumaet/ui-angular/button';
import { TumAetUiDialogService } from '@tumaet/ui-angular/dialog';
import { TumAetUiTableDirective, TumAetUiTableSortEvent, TumAetUiTableSortableColumnComponent } from '@tumaet/ui-angular/table-directive';
import { TumAetUiTableLayoutComponent } from '@tumaet/ui-angular/table-layout';
import { ApollonDiagramApi } from 'app/openapi/api/apollon-diagram-api';
import { DiagramType } from 'app/openapi/model/diagram-type';

@Component({
    selector: 'jhi-apollon-diagram-list',
    templateUrl: './apollon-diagram-list.component.html',
    styleUrls: ['./apollon-diagram-list.component.css'],
    providers: [ApollonDiagramService],
    imports: [
        TranslateDirective,
        FaIconComponent,
        ArtemisTranslatePipe,
        DeleteButtonDirective,
        TumAetUiButtonDirective,
        TumAetUiTableDirective,
        TumAetUiTableSortableColumnComponent,
        TumAetUiTableLayoutComponent,
    ],
})
export class ApollonDiagramListComponent {
    private apollonDiagramsService = inject(ApollonDiagramService);
    private apollonDiagramApi = inject(ApollonDiagramApi);
    private alertService = inject(AlertService);
    private dialogService = inject(TumAetUiDialogService);
    private translateService = inject(TranslateService);
    private sortService = inject(SortService);
    private route = inject(ActivatedRoute);
    private courseService = inject(CourseManagementService);

    apollonDiagrams = signal<ApollonDiagram[]>([]);
    readonly isLoading = signal(true);
    readonly predicate = signal('id');
    readonly ascending = signal(true);

    courseId = input<number>();

    internalCourseId = computed(() => this.courseId() ?? Number(this.route.snapshot.paramMap.get('courseId')));

    openDiagram = output<number>();
    closeDialog = output<void>();

    course = signal<Course | null>(null);

    private dialogErrorSource = new Subject<string>();
    dialogError$ = this.dialogErrorSource.asObservable();

    // Icons
    faPlus = faPlus;
    faXmark = faXmark;
    faTrash = faTrash;

    constructor() {
        effect(() => {
            const id = this.internalCourseId();
            if (id) {
                this.courseService.findForManagement(id).subscribe((courseResponse: HttpResponse<Course>) => {
                    this.course.set(courseResponse.body);
                });
                this.loadDiagrams();
            }
        });
    }

    /**
     * Loads the Apollon diagrams of this course which will be shown
     */
    loadDiagrams() {
        this.apollonDiagramsService.getDiagramsByCourse(this.internalCourseId()).subscribe({
            next: (diagrams) => {
                // Sorted on arrival so the rows match the sort indicator the header already shows.
                this.apollonDiagrams.set(this.sorted(diagrams));
                this.isLoading.set(false);
            },
            error: () => {
                this.isLoading.set(false);
                this.alertService.error('artemisApp.apollonDiagram.home.error.loading');
            },
        });
    }

    /**
     * Deletes specified Apollon diagram
     * @param apollonDiagram
     */
    delete(apollonDiagram: ApollonDiagram) {
        this.apollonDiagramApi.deleteApollonDiagram(apollonDiagram.id!, this.internalCourseId()).subscribe({
            next: () => {
                this.alertService.success('artemisApp.apollonDiagram.delete.success', { title: apollonDiagram.title });
                this.apollonDiagrams.update((diagrams) => diagrams.filter((diagram) => diagram.id !== apollonDiagram.id));
                this.dialogErrorSource.next('');
            },
            error: () => {
                this.alertService.error('artemisApp.apollonDiagram.delete.error', { title: apollonDiagram.title });
            },
        });
    }

    /**
     * Returns the title for Apollon diagram
     * @param diagram
     */
    getTitleForApollonDiagram(diagram: ApollonDiagram): string {
        return diagram.title && diagram.title.trim().length ? diagram.title.trim() : `#${diagram.id}`;
    }

    /**
     * Opens dialog for creating a new diagram
     */
    openCreateDiagramDialog(courseId: number) {
        const ref = this.dialogService.open<ApollonDiagramCreateFormComponent, ApollonDiagram, { apollonDiagram: ApollonDiagram }>(ApollonDiagramCreateFormComponent, {
            size: 'medium',
            closeOnEscape: true,
            dismissableMask: false,
            showHeader: false,
            contentPadding: 'none',
            autoFocus: 'first-tabbable',
            ariaLabel: this.translateService.instant('artemisApp.apollonDiagram.home.createLabel'),
            // class diagram is the default value and can be changed by the user in the creation dialog
            data: { apollonDiagram: new ApollonDiagram(DiagramType.ClassDiagram, courseId) },
        });
        ref?.onClose.subscribe((diagram: ApollonDiagram | undefined) => {
            if (diagram) {
                this.handleOpenDialogClick(diagram.id!);
            }
        });
    }

    handleOpenDialogClick(apollonDiagramId: number) {
        this.openDiagram.emit(apollonDiagramId);
    }

    handleCloseDiagramClick() {
        this.closeDialog.emit();
    }

    sortRows(event: TumAetUiTableSortEvent) {
        this.predicate.set(event.field);
        this.ascending.set(event.order >= 0);
        this.apollonDiagrams.set(this.sorted(this.apollonDiagrams()));
    }

    /** Returns a new array so the signal notifies; sortByProperty sorts in place. */
    private sorted(diagrams: ApollonDiagram[]): ApollonDiagram[] {
        const copy = [...diagrams];
        this.sortService.sortByProperty(copy, this.predicate(), this.ascending());
        return copy;
    }
}
