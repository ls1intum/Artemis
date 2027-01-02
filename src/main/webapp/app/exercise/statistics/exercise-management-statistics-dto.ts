import { ExerciseManagementStatistics } from 'app/openapi/model/exercise-management-statistics';

/** The statistics of an exercise with the numbers that the client computes from them. */
export interface ExerciseManagementStatisticsDto extends ExerciseManagementStatistics {
    absoluteAveragePoints?: number;
    participationsInPercent?: number;
    resolvedPostsInPercent?: number;
}
