import { AssessmentType } from 'app/assessment/shared/entities/assessment-type.model';
import { CourseInformationSharingConfiguration, Language } from 'app/course/shared/entities/course.model';
import { ExamMode } from 'app/exam/shared/entities/exam-mode.model';
import { DifficultyLevel, ExerciseMode, ExerciseType, IncludedInOverallScore } from 'app/exercise/shared/entities/exercise/exercise.model';
import { InitializationState } from 'app/exercise/shared/entities/participation/participation.model';
import { TutorParticipationStatus } from 'app/exercise/shared/entities/participation/tutor-participation.model';
import { SubmissionExerciseType } from 'app/exercise/shared/entities/submission/submission-exercise-type.model';
import { SubmissionType } from 'app/exercise/shared/entities/submission/submission-type.model';
import { AssessmentType as AssessmentTypeResponse } from 'app/openapi/model/assessment-type';
import { CourseInformationSharingConfiguration as CourseInformationSharingConfigurationResponse } from 'app/openapi/model/course-information-sharing-configuration';
import { DifficultyLevel as DifficultyLevelResponse } from 'app/openapi/model/difficulty-level';
import { ExamMode as ExamModeResponse } from 'app/openapi/model/exam-mode';
import { ExerciseMode as ExerciseModeResponse } from 'app/openapi/model/exercise-mode';
import { ExerciseType as ExerciseTypeResponse } from 'app/openapi/model/exercise-type';
import { IncludedInOverallScore as IncludedInOverallScoreResponse } from 'app/openapi/model/included-in-overall-score';
import { InitializationState as InitializationStateResponse } from 'app/openapi/model/initialization-state';
import { Language as LanguageResponse } from 'app/openapi/model/language';
import { OnlineIdeExperienceLevel as OnlineIdeExperienceLevelResponse } from 'app/openapi/model/online-ide-experience-level';
import { ProgrammingLanguage as ProgrammingLanguageResponse } from 'app/openapi/model/programming-language';
import { ProjectType as ProjectTypeResponse } from 'app/openapi/model/project-type';
import { QuizMode as QuizModeResponse } from 'app/openapi/model/quiz-mode';
import { SubmissionType as SubmissionTypeResponse } from 'app/openapi/model/submission-type';
import { TutorParticipationStatus as TutorParticipationStatusResponse } from 'app/openapi/model/tutor-participation-status';
import { OnlineIdeExperienceLevel } from 'app/programming/shared/entities/programming-exercise-build.config';
import { ProgrammingLanguage, ProjectType } from 'app/programming/shared/entities/programming-exercise.model';
import { QuizMode } from 'app/quiz/shared/entities/quiz-exercise.model';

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

export const difficultyLevelByValue: Record<DifficultyLevelResponse, DifficultyLevel> = {
    EASY: DifficultyLevel.EASY,
    MEDIUM: DifficultyLevel.MEDIUM,
    HARD: DifficultyLevel.HARD,
};

export const exerciseModeByValue: Record<ExerciseModeResponse, ExerciseMode> = {
    INDIVIDUAL: ExerciseMode.INDIVIDUAL,
    TEAM: ExerciseMode.TEAM,
};

export const includedInOverallScoreByValue: Record<IncludedInOverallScoreResponse, IncludedInOverallScore> = {
    INCLUDED_COMPLETELY: IncludedInOverallScore.INCLUDED_COMPLETELY,
    INCLUDED_AS_BONUS: IncludedInOverallScore.INCLUDED_AS_BONUS,
    NOT_INCLUDED: IncludedInOverallScore.NOT_INCLUDED,
};

export const tutorParticipationStatusByValue: Record<TutorParticipationStatusResponse, TutorParticipationStatus> = {
    NOT_PARTICIPATED: TutorParticipationStatus.NOT_PARTICIPATED,
    REVIEWED_INSTRUCTIONS: TutorParticipationStatus.REVIEWED_INSTRUCTIONS,
    TRAINED: TutorParticipationStatus.TRAINED,
    COMPLETED: TutorParticipationStatus.COMPLETED,
};

export const courseInformationSharingConfigurationByValue: Record<CourseInformationSharingConfigurationResponse, CourseInformationSharingConfiguration> = {
    DISABLED: CourseInformationSharingConfiguration.DISABLED,
    COMMUNICATION_AND_MESSAGING: CourseInformationSharingConfiguration.COMMUNICATION_AND_MESSAGING,
    COMMUNICATION_ONLY: CourseInformationSharingConfiguration.COMMUNICATION_ONLY,
};

export const examModeByValue: Record<ExamModeResponse, ExamMode> = {
    REAL: ExamMode.REAL,
    PRACTICE: ExamMode.PRACTICE,
    PRACTICE_WITH_SUPERVISED_SESSION: ExamMode.PRACTICE_WITH_SUPERVISED_SESSION,
};

export const quizModeByValue: Record<QuizModeResponse, QuizMode> = {
    SYNCHRONIZED: QuizMode.SYNCHRONIZED,
    BATCHED: QuizMode.BATCHED,
    INDIVIDUAL: QuizMode.INDIVIDUAL,
};

/** The server also knows languages that no exercise can use yet. They have no entry. */
export const programmingLanguageByValue: Partial<Record<ProgrammingLanguageResponse, ProgrammingLanguage>> = {
    EMPTY: ProgrammingLanguage.EMPTY,
    ASSEMBLER: ProgrammingLanguage.ASSEMBLER,
    BASH: ProgrammingLanguage.BASH,
    C: ProgrammingLanguage.C,
    C_PLUS_PLUS: ProgrammingLanguage.C_PLUS_PLUS,
    C_SHARP: ProgrammingLanguage.C_SHARP,
    DART: ProgrammingLanguage.DART,
    GO: ProgrammingLanguage.GO,
    HASKELL: ProgrammingLanguage.HASKELL,
    JAVA: ProgrammingLanguage.JAVA,
    JAVASCRIPT: ProgrammingLanguage.JAVASCRIPT,
    KOTLIN: ProgrammingLanguage.KOTLIN,
    MATLAB: ProgrammingLanguage.MATLAB,
    OCAML: ProgrammingLanguage.OCAML,
    PYTHON: ProgrammingLanguage.PYTHON,
    R: ProgrammingLanguage.R,
    RUBY: ProgrammingLanguage.RUBY,
    RUST: ProgrammingLanguage.RUST,
    SWIFT: ProgrammingLanguage.SWIFT,
    TYPESCRIPT: ProgrammingLanguage.TYPESCRIPT,
    VHDL: ProgrammingLanguage.VHDL,
};

export const projectTypeByValue: Record<ProjectTypeResponse, ProjectType> = {
    MAVEN_MAVEN: ProjectType.MAVEN_MAVEN,
    PLAIN_MAVEN: ProjectType.PLAIN_MAVEN,
    PLAIN: ProjectType.PLAIN,
    XCODE: ProjectType.XCODE,
    FACT: ProjectType.FACT,
    GCC: ProjectType.GCC,
    PLAIN_GRADLE: ProjectType.PLAIN_GRADLE,
    GRADLE_GRADLE: ProjectType.GRADLE_GRADLE,
    MAVEN_BLACKBOX: ProjectType.MAVEN_BLACKBOX,
};

export const onlineIdeExperienceLevelByValue: Record<OnlineIdeExperienceLevelResponse, OnlineIdeExperienceLevel> = {
    BEGINNER: OnlineIdeExperienceLevel.BEGINNER,
    ADVANCED: OnlineIdeExperienceLevel.ADVANCED,
    EXPERT: OnlineIdeExperienceLevel.EXPERT,
};
