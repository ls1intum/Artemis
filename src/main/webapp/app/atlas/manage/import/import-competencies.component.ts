import { HttpErrorResponse } from '@angular/common/http';
import { Component, inject } from '@angular/core';
import { IMPORT_COURSE_COMPETENCIES_IMPORTS, ImportCourseCompetenciesComponent } from 'app/atlas/manage/import/import-course-competencies.component';
import { onError } from 'app/foundation/util/global.utils';
import { CompetencyService } from 'app/atlas/manage/services/competency.service';
import { CourseCompetencyType } from 'app/atlas/shared/entities/competency.model';

@Component({
    selector: 'jhi-import-competencies',
    templateUrl: './import-course-competencies.component.html',
    imports: IMPORT_COURSE_COMPETENCIES_IMPORTS,
})
export class ImportCompetenciesComponent extends ImportCourseCompetenciesComponent {
    private readonly competencyService = inject(CompetencyService);

    entityType = CourseCompetencyType.COMPETENCY;
    override allowRelationImport = true;

    onSubmit() {
        this.competencyService.importBulk(this.selectedCourseCompetencies(), this.courseId, this.importRelations).subscribe({
            next: (res) => {
                this.alertService.success('artemisApp.competency.import.success', { numCompetencies: res.body?.length ?? 0 });
                this.isSubmitted = true;
                void this.router.navigate(['../'], { relativeTo: this.activatedRoute });
            },
            error: (error: HttpErrorResponse) => onError(this.alertService, error),
        });
    }
}
