import { HttpClient } from '@angular/common/http';
import { Service, inject } from '@angular/core';
import { MODULE_FEATURE_IRIS } from 'app/app.constants';
import { ProfileService } from 'app/core/layouts/profiles/shared/profile.service';
import { Observable, of } from 'rxjs';

/**
 * The Iris solution study of an exercise: whether it takes part, adding it when it is created or imported, and the export and end of the study.
 */
@Service()
export class IrisSolutionStudyService {
    private readonly http = inject(HttpClient);
    private readonly profileService = inject(ProfileService);

    private studyUrl(exerciseId: number): string {
        return `api/iris/exercises/${exerciseId}/solution-study`;
    }

    /**
     * Whether an exercise is part of the Iris solution study. False without the Iris module.
     *
     * @param exerciseId the id of the exercise
     */
    isStudyExercise(exerciseId: number): Observable<boolean> {
        if (!this.profileService.isModuleFeatureActive(MODULE_FEATURE_IRIS)) {
            return of(false);
        }
        return this.http.get<boolean>(this.studyUrl(exerciseId));
    }

    /**
     * Adds an exercise just created or imported to the study.
     *
     * @param exerciseId the id of the exercise
     */
    addExercise(exerciseId: number): Observable<void> {
        return this.http.put<void>(this.studyUrl(exerciseId), undefined);
    }

    /**
     * Downloads the groups and the Iris chats of the study as a ZIP file.
     *
     * @param exerciseId the id of the study exercise
     */
    export(exerciseId: number): Observable<Blob> {
        return this.http.get(`${this.studyUrl(exerciseId)}/export`, { responseType: 'blob' });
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
