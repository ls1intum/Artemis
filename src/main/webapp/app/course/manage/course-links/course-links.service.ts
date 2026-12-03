import { HttpClient } from '@angular/common/http';
import { Service, inject } from '@angular/core';
import { Observable } from 'rxjs';
import { CourseLinks } from './course-links.model';

@Service()
export class CourseLinksService {
    private readonly http = inject(HttpClient);

    private readonly resourceUrl = 'api/course/courses';

    /**
     * Reads the links of a course to its series, its main course and its previous instance.
     *
     * @param courseId the course
     */
    getLinks(courseId: number): Observable<CourseLinks> {
        return this.http.get<CourseLinks>(`${this.resourceUrl}/${courseId}/links`);
    }

    /**
     * Makes a course an instance of the same recurring course as another one, or takes it out of its series.
     *
     * @param courseId         the course that continues the previous course
     * @param previousCourseId the earlier instance, null to remove the course from its series
     * @returns the links after the change
     */
    setPreviousCourse(courseId: number, previousCourseId: number | null): Observable<CourseLinks> {
        return this.http.put<CourseLinks>(`${this.resourceUrl}/${courseId}/previous-course`, { previousCourseId });
    }
}
