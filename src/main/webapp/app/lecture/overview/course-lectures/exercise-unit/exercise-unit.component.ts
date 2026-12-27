import { Component, ViewEncapsulation, input } from '@angular/core';
import { Course } from 'app/course/shared/entities/course.model';
import { ExerciseUnit } from 'app/lecture/shared/entities/lecture-unit/exerciseUnit.model';
import { CourseExerciseRowComponent, CourseExerciseRowVariant } from 'app/course/overview/course-exercises/course-exercise-row/course-exercise-row.component';
@Component({
    selector: 'jhi-exercise-unit',
    templateUrl: './exercise-unit.component.html',
    encapsulation: ViewEncapsulation.None,
    styleUrls: ['./exercise-unit.component.css'],
    imports: [CourseExerciseRowComponent],
    host: { class: 'exercise-unit' },
})
export class ExerciseUnitComponent {
    exerciseUnit = input.required<ExerciseUnit>();
    course = input.required<Course>();
    isPresentationMode = input<boolean>(false);
    variant = input<CourseExerciseRowVariant>('default');
    relevanceWeight = input<number | undefined>(undefined);
}
