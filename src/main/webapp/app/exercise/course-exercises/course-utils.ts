import { onError } from 'app/foundation/util/global.utils';
import { HttpErrorResponse } from '@angular/common/http';
import { AlertService } from 'app/foundation/service/alert.service';
import { CourseManagementService } from 'app/course/manage/services/course-management.service';
import { ExerciseService } from 'app/exercise/services/exercise.service';
import { EMPTY, Observable, catchError, map } from 'rxjs';
import { ExerciseCategory } from 'app/exercise/shared/entities/exercise/exercise-category.model';

export function loadCourseExerciseCategories(
    courseId: number | undefined,
    courseService: CourseManagementService,
    exerciseService: ExerciseService,
    alertService: AlertService,
): Observable<ExerciseCategory[]> {
    if (courseId === undefined) {
        return EMPTY;
    }

    return courseService.findAllCategoriesOfCourse(courseId).pipe(
        map((response) => exerciseService.convertExerciseCategoriesAsStringFromServer(response.body ?? [])),
        catchError((error: HttpErrorResponse) => {
            onError(alertService, error);
            return EMPTY;
        }),
    );
}
