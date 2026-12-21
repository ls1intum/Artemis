import { HttpResponse } from '@angular/common/http';
import { ActivatedRouteSnapshot } from '@angular/router';
import { Observable, filter, forkJoin, map, of } from 'rxjs';
import { findResolvedManagementCourse } from 'app/course/manage/services/course-management-resolve.service';
import { CourseManagementService } from 'app/course/manage/services/course-management.service';
import { ExerciseGroupService } from 'app/exam/manage/exercise-groups/exercise-group.service';
import { Exercise } from 'app/exercise/shared/entities/exercise/exercise.model';
import { isExerciseImportRoute } from 'app/exercise/util/exercise-detail-route-context';

/**
 * Resolve the source and its selected destination together so an import editor can never submit the source's course or exam group.
 * Services on the generated client return the exercise, services on handwritten transport its full response.
 */
export function resolveExerciseWithImportDestination<T extends Exercise>(
    route: ActivatedRouteSnapshot,
    sourceRequest: Observable<HttpResponse<T> | T>,
    courseService: CourseManagementService,
    exerciseGroupService: ExerciseGroupService,
): Observable<T> {
    const source = sourceRequest.pipe(
        map((response) => (response instanceof HttpResponse ? response.body : response)),
        filter((exercise): exercise is T => !!exercise),
    );
    if (!isExerciseImportRoute(route)) {
        return source;
    }

    const { courseId, examId, exerciseGroupId } = route.params;
    let destination: Observable<Pick<Exercise, 'course' | 'exerciseGroup'>>;
    if (exerciseGroupId) {
        destination = exerciseGroupService.find(courseId, examId, exerciseGroupId).pipe(map((response) => ({ exerciseGroup: response.body ?? undefined })));
    } else {
        const resolvedCourse = findResolvedManagementCourse(route, Number(courseId));
        const course = resolvedCourse ? of(resolvedCourse) : courseService.findForManagement(courseId).pipe(map((response) => response.body ?? undefined));
        destination = course.pipe(map((course) => ({ course })));
    }

    return forkJoin({ exercise: source, destination }).pipe(
        filter(({ destination }) => !!(destination.course || destination.exerciseGroup)),
        map(({ exercise, destination }) => {
            exercise.course = destination.course;
            exercise.exerciseGroup = destination.exerciseGroup;
            return exercise;
        }),
    );
}
