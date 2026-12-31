import { AssessmentType } from 'app/assessment/shared/entities/assessment-type.model';
import { Language } from 'app/course/shared/entities/course.model';
import { ExerciseType } from 'app/exercise/shared/entities/exercise/exercise.model';
import { InitializationState } from 'app/exercise/shared/entities/participation/participation.model';
import { SubmissionExerciseType } from 'app/exercise/shared/entities/submission/submission-exercise-type.model';
import { SubmissionType } from 'app/exercise/shared/entities/submission/submission-type.model';
import { AssessmentType as AssessmentTypeResponse } from 'app/openapi/model/assessment-type';
import { ExerciseType as ExerciseTypeResponse } from 'app/openapi/model/exercise-type';
import { InitializationState as InitializationStateResponse } from 'app/openapi/model/initialization-state';
import { Language as LanguageResponse } from 'app/openapi/model/language';
import { SubmissionType as SubmissionTypeResponse } from 'app/openapi/model/submission-type';

/** The generated client types an enum as its string values. These tables lead from a value to the enum of the client. */

export const exerciseTypeByValue: Record<ExerciseTypeResponse, ExerciseType> = {
    programming: ExerciseType.PROGRAMMING,
    modeling: ExerciseType.MODELING,
    text: ExerciseType.TEXT,
    'file-upload': ExerciseType.FILE_UPLOAD,
    quiz: ExerciseType.QUIZ,
};

export const submissionExerciseTypeByValue: Record<ExerciseTypeResponse, SubmissionExerciseType> = {
    programming: SubmissionExerciseType.PROGRAMMING,
    modeling: SubmissionExerciseType.MODELING,
    text: SubmissionExerciseType.TEXT,
    'file-upload': SubmissionExerciseType.FILE_UPLOAD,
    quiz: SubmissionExerciseType.QUIZ,
};

export const submissionTypeByValue: Record<SubmissionTypeResponse, SubmissionType> = {
    MANUAL: SubmissionType.MANUAL,
    TIMEOUT: SubmissionType.TIMEOUT,
    TEST: SubmissionType.TEST,
    OTHER: SubmissionType.OTHER,
    INSTRUCTOR: SubmissionType.INSTRUCTOR,
    EXTERNAL: SubmissionType.EXTERNAL,
};

export const assessmentTypeByValue: Record<AssessmentTypeResponse, AssessmentType> = {
    AUTOMATIC: AssessmentType.AUTOMATIC,
    SEMI_AUTOMATIC: AssessmentType.SEMI_AUTOMATIC,
    MANUAL: AssessmentType.MANUAL,
    AUTOMATIC_ATHENA: AssessmentType.AUTOMATIC_ATHENA,
};

export const initializationStateByValue: Record<InitializationStateResponse, InitializationState> = {
    UNINITIALIZED: InitializationState.UNINITIALIZED,
    REPO_COPIED: InitializationState.REPO_COPIED,
    REPO_CONFIGURED: InitializationState.REPO_CONFIGURED,
    INACTIVE: InitializationState.INACTIVE,
    BUILD_PLAN_COPIED: InitializationState.BUILD_PLAN_COPIED,
    BUILD_PLAN_CONFIGURED: InitializationState.BUILD_PLAN_CONFIGURED,
    INITIALIZED: InitializationState.INITIALIZED,
    FINISHED: InitializationState.FINISHED,
};

export const languageByValue: Record<LanguageResponse, Language> = {
    ENGLISH: Language.ENGLISH,
    GERMAN: Language.GERMAN,
};
