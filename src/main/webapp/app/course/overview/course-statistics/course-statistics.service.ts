import { Service, inject } from '@angular/core';
import { HttpClient, HttpParams } from '@angular/common/http';
import { LectureApi } from 'app/openapi/api/lecture-api';
import { ExerciseType } from 'app/exercise/shared/entities/exercise/exercise.model';

export interface ExercisePeerScore {
    exerciseId: number;
    exerciseTitle?: string;
    exerciseType?: ExerciseType;
    deadline: string;
    ownScore?: number;
    peerAverage?: number;
    peerCount?: number;
}

export interface ExercisePeerComparison {
    exercises?: ExercisePeerScore[];
    hasMore: boolean;
    groupCount?: number;
    peerCount?: number;
}

export interface ExercisePeerCursor {
    before: string;
    beforeId: number;
}

export interface ExercisePeerFilter {
    search: string;
    type: ExerciseType | '';
    excludedIds: string;
    cursor?: ExercisePeerCursor;
}

/** Each call requests fresh aggregate statistics; this service retains no data. */
@Service()
export class CourseStatisticsService {
    private readonly http = inject(HttpClient);
    private readonly lectureApi = inject(LectureApi);

    /**
     * Request fresh totals and the current student's completions for released lecture content.
     * @param courseId the course whose content statistics are requested
     */
    getLearningStatistics(courseId: number) {
        return this.lectureApi.getLearningStatistics(courseId);
    }

    /** Fetch up to five eligible exercises, using a comparison group independent of the visible filters. */
    getPeerComparison(courseId: number, filter: ExercisePeerFilter) {
        let params = new HttpParams();
        if (filter.search) {
            params = params.set('search', filter.search);
        }
        if (filter.type) {
            params = params.set('type', filter.type);
        }
        if (filter.excludedIds) {
            params = params.set('excludedIds', filter.excludedIds);
        }
        if (filter.cursor) {
            params = params.set('before', filter.cursor.before).set('beforeId', filter.cursor.beforeId);
        }
        return this.http.get<ExercisePeerComparison>(`api/exercise/courses/${courseId}/charts/peer-comparison`, { params });
    }
}
