import { Component, effect, inject, signal, viewChild } from '@angular/core';
import { toCompetencyRelationDTO } from 'app/atlas/shared/dto/course-competency-response.dto';
import { CourseCompetencyApi } from 'app/openapi/api/course-competency-api';
import { CompetencyRelationDTO, CourseCompetency } from 'app/atlas/shared/entities/competency.model';
import { AlertService } from 'app/foundation/service/alert.service';
import { onError } from 'app/foundation/util/global.utils';
import { TumAetUiButtonDirective } from '@tumaet/ui-angular/button';
import { TumAetUiDialogConfig, TumAetUiDialogRef } from '@tumaet/ui-angular/dialog';
import { TumAetUiProgressSpinnerComponent } from '@tumaet/ui-angular/progress-spinner';
import { FaIconComponent } from '@fortawesome/angular-fontawesome';
import { faXmark } from '@fortawesome/free-solid-svg-icons/faXmark';
import { lastValueFrom } from 'rxjs';
import { ArtemisTranslatePipe } from 'app/foundation/pipes/artemis-translate.pipe';
import { CourseCompetencyRelationFormComponent } from 'app/atlas/manage/course-competency-relation-form/course-competency-relation-form.component';
import { CourseCompetenciesRelationGraphComponent } from '../course-competencies-relation-graph/course-competencies-relation-graph.component';
import { TranslateDirective } from 'app/foundation/language/translate.directive';

export interface CourseCompetenciesRelationModalData {
    courseId: number;
    courseCompetencies: CourseCompetency[];
}

@Component({
    selector: 'jhi-course-competencies-relation-modal',
    imports: [
        CourseCompetenciesRelationGraphComponent,
        CourseCompetencyRelationFormComponent,
        TranslateDirective,
        ArtemisTranslatePipe,
        FaIconComponent,
        TumAetUiButtonDirective,
        TumAetUiProgressSpinnerComponent,
    ],
    templateUrl: './course-competencies-relation-modal.component.html',
})
export class CourseCompetenciesRelationModalComponent {
    private readonly courseCompetencyApi = inject(CourseCompetencyApi);
    private readonly alertService = inject(AlertService);
    private readonly dialogRef = inject(TumAetUiDialogRef);
    private readonly dialogConfig = inject<TumAetUiDialogConfig<CourseCompetenciesRelationModalData>>(TumAetUiDialogConfig, { optional: true });

    private readonly courseCompetencyRelationFormComponent = viewChild.required(CourseCompetencyRelationFormComponent);

    protected readonly closeIcon = faXmark;

    readonly courseId = signal<number>(0);
    readonly courseCompetencies = signal<CourseCompetency[]>([]);

    readonly selectedRelationId = signal<number | undefined>(undefined);

    readonly isLoading = signal<boolean>(false);
    readonly relations = signal<CompetencyRelationDTO[]>([]);

    constructor() {
        const data = this.dialogConfig?.data;
        if (!data) {
            // Fail closed: without a payload we have no course context, so keep safe defaults and skip loading relations.
            return;
        }

        this.courseId.set(data.courseId);
        this.courseCompetencies.set(data.courseCompetencies ?? []);

        effect(() => this.loadRelations(this.courseId()));
    }

    private async loadRelations(courseId: number): Promise<void> {
        try {
            this.isLoading.set(true);
            const relations = await lastValueFrom(this.courseCompetencyApi.getCompetencyRelations(courseId));
            this.relations.set(relations.map(toCompetencyRelationDTO));
        } catch (error) {
            onError(this.alertService, error);
        } finally {
            this.isLoading.set(false);
        }
    }

    protected selectCourseCompetency(courseCompetencyId: number) {
        this.courseCompetencyRelationFormComponent().selectCourseCompetency(courseCompetencyId);
    }

    protected closeModal(): void {
        this.dialogRef.close();
    }
}
