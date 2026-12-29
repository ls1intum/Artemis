import { Component, input } from '@angular/core';
import { CourseCompetencyFormComponent, CourseCompetencyFormData } from 'app/atlas/manage/forms/course-competency-form.component';

import { CommonCourseCompetencyFormComponent } from 'app/atlas/manage/forms/common-course-competency-form.component';
import { DEFAULT_MASTERY_THRESHOLD } from 'app/atlas/shared/entities/competency.model';
import { Prerequisite } from 'app/atlas/shared/entities/prerequisite.model';
import { deepClone } from 'app/foundation/util/deep-clone.util';

@Component({
    selector: 'jhi-prerequisite-form',
    templateUrl: './prerequisite-form.component.html',
    imports: [CommonCourseCompetencyFormComponent],
})
export class PrerequisiteFormComponent extends CourseCompetencyFormComponent {
    formData = input<CourseCompetencyFormData>({
        id: undefined,
        title: undefined,
        description: undefined,
        softDueDate: undefined,
        taxonomy: undefined,
        masteryThreshold: DEFAULT_MASTERY_THRESHOLD,
        optional: false,
    });
    prerequisite = input.required<Prerequisite>();

    submitForm() {
        const competencyFormData: CourseCompetencyFormData = deepClone(this.form.value);
        this.formSubmitted.emit(competencyFormData);
    }
}
