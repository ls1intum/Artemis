import { Component, inject } from '@angular/core';
import { onError } from 'app/foundation/util/global.utils';
import { Competency } from 'app/atlas/shared/entities/competency.model';
import { CompetencyService } from 'app/atlas/manage/services/competency.service';
import { finalize } from 'rxjs/operators';
import { HttpErrorResponse } from '@angular/common/http';
import { CompetencyFormComponent } from 'app/atlas/manage/forms/competency/competency-form.component';

import { CreateCourseCompetencyComponent } from 'app/atlas/manage/create/create-course-competency.component';
import { CourseCompetencyFormData } from 'app/atlas/manage/forms/course-competency-form.component';
import { DocumentationButtonComponent } from 'app/shared-ui/components/buttons/documentation-button/documentation-button.component';
import { TranslateDirective } from 'app/foundation/language/translate.directive';
import { CourseTitleBarTitleDirective } from 'app/course/shared/directives/course-title-bar-title.directive';

@Component({
    selector: 'jhi-create-competency',
    templateUrl: './create-competency.component.html',
    imports: [CompetencyFormComponent, CourseTitleBarTitleDirective, DocumentationButtonComponent, TranslateDirective],
})
export class CreateCompetencyComponent extends CreateCourseCompetencyComponent {
    private competencyService = inject(CompetencyService);

    competencyToCreate: Competency = new Competency();

    createCompetency(formData: CourseCompetencyFormData) {
        if (!formData?.title) {
            return;
        }

        const { title, description, softDueDate, taxonomy, masteryThreshold, optional } = formData;

        this.competencyToCreate.title = title;
        this.competencyToCreate.description = description;
        this.competencyToCreate.softDueDate = softDueDate;
        this.competencyToCreate.taxonomy = taxonomy;
        this.competencyToCreate.masteryThreshold = masteryThreshold;
        this.competencyToCreate.optional = optional;

        this.isSaving.set(true);

        this.competencyService
            .create(this.competencyToCreate, this.courseId)
            .pipe(
                finalize(() => {
                    this.isSaving.set(false);
                }),
            )
            .subscribe({
                next: () => this.navigateBack(),
                error: (res: HttpErrorResponse) => onError(this.alertService, res),
            });
    }
}
