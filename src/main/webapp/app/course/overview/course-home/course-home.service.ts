import { Service, inject } from '@angular/core';
import { HttpClient, HttpParams } from '@angular/common/http';
import { LectureExerciseSessionService } from 'app/lecture/shared/playback/lecture-exercise-session.service';
import { Observable } from 'rxjs';
import { CourseHome, CourseHomeGeneratedWelcome, CourseHomeTeachingTeam } from './course-home.model';

/** Stateless transport: bounded Home summaries never enter the full course/exercise cache. */
@Service()
export class CourseHomeService {
    private readonly http = inject(HttpClient);
    private readonly exerciseSession = inject(LectureExerciseSessionService);

    load(courseId: number, since?: string): Observable<CourseHome> {
        const unit = this.exerciseSession.current(courseId);
        const params = since ? new HttpParams().set('since', since) : new HttpParams();
        return this.http.get<CourseHome>(this.url(courseId), { params: unit ? params.set('exerciseUnitId', unit) : params });
    }
    acknowledgeVisit(courseId: number, snapshotAt: string, observedVariantCursor: number): Observable<void> {
        return this.http.post<void>(`${this.url(courseId)}/visits`, { snapshotAt, observedVariantCursor });
    }
    generateWelcome(courseId: number, contextFingerprint: string, locale: string): Observable<CourseHomeGeneratedWelcome> {
        return this.http.post<CourseHomeGeneratedWelcome>(`${this.url(courseId)}/welcome`, { contextFingerprint, locale });
    }
    teachingTeam(courseId: number, page: number): Observable<CourseHomeTeachingTeam> {
        return this.http.get<CourseHomeTeachingTeam>(`${this.url(courseId)}/teaching-team`, { params: { page } });
    }
    private url(courseId: number): string {
        return `api/course/courses/${courseId}/home`;
    }
}
