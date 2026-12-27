import { HttpErrorResponse } from '@angular/common/http';
import { Component, inject } from '@angular/core';
import { IMPORT_COURSE_COMPETENCIES_IMPORTS, ImportCourseCompetenciesComponent } from 'app/atlas/manage/import/import-course-competencies.component';
import { onError } from 'app/foundation/util/global.utils';
import { PrerequisiteService } from 'app/atlas/manage/services/prerequisite.service';
import { CourseCompetencyType } from 'app/atlas/shared/entities/competency.model';

@Component({
    selector: 'jhi-import-prerequisites',
    templateUrl: './import-course-competencies.component.html',
    imports: IMPORT_COURSE_COMPETENCIES_IMPORTS,
})
export class ImportPrerequisitesComponent extends ImportCourseCompetenciesComponent {
    private readonly prerequisiteService = inject(PrerequisiteService);

    entityType = CourseCompetencyType.PREREQUISITE;
    override allowRelationImport = false;

    onSubmit() {
        this.prerequisiteService.importBulk(this.selectedCourseCompetencies(), this.courseId, false).subscribe({
            next: (res) => {
                this.alertService.success('artemisApp.prerequisite.import.success', { numPrerequisites: res.body?.length ?? 0 });
                this.isSubmitted = true;
                void this.router.navigate(['../'], { relativeTo: this.activatedRoute });
            },
            error: (error: HttpErrorResponse) => onError(this.alertService, error),
        });
    }
}
