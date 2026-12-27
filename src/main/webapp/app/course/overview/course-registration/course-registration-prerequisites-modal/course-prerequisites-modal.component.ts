import { Component, effect, inject, input, model, signal, untracked } from '@angular/core';
import { HttpErrorResponse } from '@angular/common/http';
import { AlertService } from 'app/foundation/service/alert.service';
import { onError } from 'app/foundation/util/global.utils';
import { finalize } from 'rxjs/operators';
import { PrerequisiteService } from 'app/atlas/manage/services/prerequisite.service';
import { Prerequisite } from 'app/atlas/shared/entities/prerequisite.model';
import { CompetencyCardComponent } from 'app/atlas/overview/competency-card/competency-card.component';
import { TumAetUiDialogComponent } from '@tumaet/ui-angular/dialog';
import { TumAetUiProgressSpinnerComponent } from '@tumaet/ui-angular/progress-spinner';
import { ArtemisTranslatePipe } from 'app/foundation/pipes/artemis-translate.pipe';

@Component({
    selector: 'jhi-course-prerequisites-modal',
    templateUrl: './course-prerequisites-modal.component.html',
    imports: [CompetencyCardComponent, TumAetUiDialogComponent, TumAetUiProgressSpinnerComponent, ArtemisTranslatePipe],
})
export class CoursePrerequisitesModalComponent {
    private alertService = inject(AlertService);
    private prerequisiteService = inject(PrerequisiteService);

    readonly visible = model<boolean>(false);
    readonly courseId = input.required<number>();

    readonly isLoading = signal(false);
    readonly prerequisites = signal<Prerequisite[]>([]);

    constructor() {
        effect(() => {
            if (this.visible()) {
                untracked(() => this.loadData());
            }
        });
    }

    /**
     * Loads the prerequisites for the specified course id
     * Displays an error alert if it fails
     */
    loadData() {
        this.isLoading.set(true);
        this.prerequisiteService
            .getAllForCourse(this.courseId())
            .pipe(
                finalize(() => {
                    this.isLoading.set(false);
                }),
            )
            .subscribe({
                next: (prerequisites) => {
                    this.prerequisites.set(prerequisites.body ?? []);
                },
                error: (error: HttpErrorResponse) => onError(this.alertService, error),
            });
    }

    /**
     * Closes the dialog
     */
    clear() {
        this.visible.set(false);
    }
}
