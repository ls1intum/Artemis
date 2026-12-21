import { HttpClient } from '@angular/common/http';
import { Service, inject } from '@angular/core';
import { Observable } from 'rxjs';

/**
 * The Iris solution study of an exercise: export and removal of the group assignments.
 */
@Service()
export class IrisSolutionStudyService {
    private readonly http = inject(HttpClient);

    private studyUrl(exerciseId: number): string {
        return `api/iris/exercises/${exerciseId}/solution-study`;
    }

    /**
     * Downloads the groups and the Iris chats of the study as a ZIP file.
     *
     * @param exerciseId the id of the study exercise
     */
    export(exerciseId: number, until: string): Observable<Blob> {
        return this.http.post(`${this.studyUrl(exerciseId)}/export`, null, { params: { until }, responseType: 'blob' });
    }

    /**
     * Ends the study and removes its groups; the exercise is an ordinary exercise afterwards.
     *
     * @param exerciseId the id of the study exercise
     */
    end(exerciseId: number): Observable<void> {
        return this.http.delete<void>(this.studyUrl(exerciseId));
    }
}
