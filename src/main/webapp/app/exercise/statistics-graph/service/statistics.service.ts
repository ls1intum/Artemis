import { Service, inject } from '@angular/core';
import { HttpClient, HttpParams } from '@angular/common/http';
import { Observable } from 'rxjs';
import { Graphs, SpanType } from 'app/exercise/shared/entities/statistics.model';
import { CourseManagementStatisticsDTO } from 'app/course/shared/entities/course-management-statistics-dto';
import { ExerciseManagementStatisticsDto } from 'app/exercise/statistics/exercise-management-statistics-dto';
import { map } from 'rxjs/operators';
import { round } from 'app/foundation/util/utils';
import { convertDateStringFromServer } from 'app/foundation/util/date.utils';
import { cloneWith } from 'app/foundation/util/deep-clone.util';
import { ExerciseService } from 'app/exercise/services/exercise.service';
import { exerciseTypeByValue } from 'app/exercise/shared/util/enum-by-value.util';
import { StatisticsApi } from 'app/openapi/api/statistics-api';
import { CourseManagementStatistics } from 'app/openapi/model/course-management-statistics';
import { ExerciseManagementStatistics } from 'app/openapi/model/exercise-management-statistics';

@Service()
export class StatisticsService {
    private http = inject(HttpClient);
    private readonly statisticsApi = inject(StatisticsApi);
    private readonly exerciseService = inject(ExerciseService);

    private readonly adminResourceUrl = 'api/admin/management/statistics/';

    /**
     * Sends a GET request to retrieve the data for a graph based on the graphType in the last *span* days and the given period
     */
    getChartData(span: SpanType, periodIndex: number, graphType: Graphs): Observable<number[]> {
        const params = new HttpParams()
            .set('span', '' + span)
            .set('periodIndex', '' + periodIndex)
            .set('graphType', '' + graphType);
        return this.http.get<number[]>(`${this.adminResourceUrl}data`, { params });
    }

    /**
     * Loads the average scores of a course and its exercises
     */
    getCourseStatistics(courseId: number): Observable<CourseManagementStatisticsDTO> {
        return this.statisticsApi.getCourseStatistics(courseId).pipe(map((statistics) => this.convertCourseStatisticsFromServer(statistics)));
    }

    /**
     * Loads the statistics of an exercise and adds the numbers that the pages show in percent and in points
     */
    getExerciseStatistics(exerciseId: number): Observable<ExerciseManagementStatisticsDto> {
        return this.statisticsApi.getExerciseStatistics(exerciseId).pipe(map((statistics) => StatisticsService.calculatePercentagesForExerciseStatistics(statistics)));
    }

    private static calculatePercentagesForExerciseStatistics(stats: ExerciseManagementStatistics): ExerciseManagementStatisticsDto {
        return cloneWith(stats, {
            participationsInPercent: stats.numberOfStudentsOrTeamsInCourse > 0 ? round((stats.numberOfParticipations / stats.numberOfStudentsOrTeamsInCourse) * 100, 1) : 0,
            resolvedPostsInPercent: stats.numberOfPosts > 0 ? round((stats.numberOfResolvedPosts / stats.numberOfPosts) * 100, 1) : 0,
            absoluteAveragePoints: round((stats.averageScoreOfExercise * stats.maxPointsOfExercise) / 100, 1),
        });
    }

    private convertCourseStatisticsFromServer(statistics: CourseManagementStatistics): CourseManagementStatisticsDTO {
        return {
            averageScoreOfCourse: statistics.averageScoreOfCourse,
            // The server leaves the list out while no exercise of the course has an average score yet.
            averageScoresOfExercises: (statistics.averageScoresOfExercises ?? []).map((exercise) => ({
                exerciseId: exercise.exerciseId,
                exerciseName: exercise.exerciseName ?? '',
                releaseDate: convertDateStringFromServer(exercise.releaseDate),
                averageScore: exercise.averageScore,
                exerciseType: exerciseTypeByValue[exercise.exerciseType],
                // The server sends the categories of an exercise as JSON strings, the way they are stored, not as objects.
                categories: exercise.categories && this.exerciseService.convertExerciseCategoriesAsStringFromServer(exercise.categories),
            })),
        };
    }
}
