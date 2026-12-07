import { Course } from 'app/course/shared/entities/course.model';
import { CourseManagementService } from 'app/course/manage/services/course-management.service';
import { ActivatedRouteSnapshot, Resolve } from '@angular/router';
import { Service, inject } from '@angular/core';
import { Observable, filter, map, of } from 'rxjs';
import { HttpResponse } from '@angular/common/http';

@Service()
export class CourseManagementResolve implements Resolve<Course> {
    private courseManagementService = inject(CourseManagementService);

    /**
     * Resolves the route by extracting the courseId and returns the course with that Id if it exists
     * and creates a new course otherwise
     * @param route - contains the information about the route to be resolved
     */
    resolve(route: ActivatedRouteSnapshot): Observable<Course> {
        if (route.params['courseId']) {
            return this.courseManagementService.findForManagement(route.params['courseId']).pipe(
                filter((response: HttpResponse<Course>) => response.ok),
                map((course: HttpResponse<Course>) => course.body!),
            );
        }
        return of(new Course());
    }
}

/** Reuse the management projection when a parent route has already resolved this course. */
export function findResolvedManagementCourse(route: ActivatedRouteSnapshot | null, courseId: number): Course | undefined {
    for (let current = route; current; current = current.parent) {
        if (current.routeConfig?.resolve?.['course'] === CourseManagementResolve) {
            const course: Course | undefined = current.data['course'];
            if (course?.id === courseId) return course;
        }
    }
    return undefined;
}
