import { HttpClient } from '@angular/common/http';
import { Service, inject } from '@angular/core';
import { Observable } from 'rxjs';

export interface StudyStudent {
    id: number;
    /** The login for a student without a name. */
    name: string;
}

@Service()
export class IrisSolutionStudyService {
    private readonly http = inject(HttpClient);

    private studyUrl(exerciseId: number): string {
        return `api/iris/exercises/${exerciseId}/solution-study`;
    }

    startExerciseForStudent(exerciseId: number, studentId: number): Observable<void> {
        return this.http.post<void>(`api/exercise/exercises/${exerciseId}/students/${studentId}/participations`, null);
    }

    /** Includes partially completed starts that a tutor can retry. */
    studentsAwaitingStart(exerciseId: number): Observable<StudyStudent[]> {
        return this.http.get<StudyStudent[]>(`api/exercise/exercises/${exerciseId}/students-without-participation`);
    }

    /** Whether group assignments exist; they stay after the end until they are deleted. */
    hasData(exerciseId: number): Observable<boolean> {
        return this.http.get<boolean>(this.studyUrl(exerciseId));
    }

    end(exerciseId: number): Observable<void> {
        return this.http.post<void>(`${this.studyUrl(exerciseId)}/end`, null);
    }

    export(exerciseId: number, until: string): Observable<Blob> {
        return this.http.post(`${this.studyUrl(exerciseId)}/export`, null, { params: { until }, responseType: 'blob' });
    }

    deleteData(exerciseId: number): Observable<void> {
        return this.http.delete<void>(this.studyUrl(exerciseId));
    }
}
