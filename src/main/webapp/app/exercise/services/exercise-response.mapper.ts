import { newExerciseModel } from 'app/course/shared/entities/course-content-response.dto';
import { Course } from 'app/course/shared/entities/course.model';
import { Exam } from 'app/exam/shared/entities/exam.model';
import { ExerciseGroup } from 'app/exam/shared/entities/exercise-group.model';
import type { ExerciseDetailsType } from 'app/exercise/services/exercise.service';
import { Exercise } from 'app/exercise/shared/entities/exercise/exercise.model';
import { SolutionProgrammingExerciseParticipation } from 'app/exercise/shared/entities/participation/solution-programming-exercise-participation.model';
import { TemplateProgrammingExerciseParticipation } from 'app/exercise/shared/entities/participation/template-programming-exercise-participation.model';
import { TutorParticipation } from 'app/exercise/shared/entities/participation/tutor-participation.model';
import { SubmissionPolicy, SubmissionPolicyType } from 'app/exercise/shared/entities/submission/submission-policy.model';
import {
    assessmentTypeByValue,
    courseInformationSharingConfigurationByValue,
    difficultyLevelByValue,
    examModeByValue,
    exerciseModeByValue,
    exerciseTypeByValue,
    includedInOverallScoreByValue,
    initializationStateByValue,
    languageByValue,
    programmingLanguageByValue,
    projectTypeByValue,
    quizModeByValue,
    tutorParticipationStatusByValue,
} from 'app/exercise/shared/util/enum-by-value.util';
import { participationWithSubmissionsFromDetails } from 'app/exercise/submission/submission-response.mapper';
import { GradingCriterion } from 'app/exercise/structured-grading-criterion/grading-criterion.model';
import { convertDateStringFromServer } from 'app/foundation/util/date.utils';
import { hydrate } from 'app/foundation/util/deep-clone.util';
import { ExamContext } from 'app/openapi/model/exam-context';
import { ExerciseCourse } from 'app/openapi/model/exercise-course';
import { ExerciseDetails } from 'app/openapi/model/exercise-details';
import { ExerciseDetailsExercise } from 'app/openapi/model/exercise-details-exercise';
import { ExerciseGroupContext } from 'app/openapi/model/exercise-group-context';
import { ExerciseResponse } from 'app/openapi/model/exercise-response';
import { ExerciseTutorParticipation } from 'app/openapi/model/exercise-tutor-participation';
import { SubmissionPolicy as SubmissionPolicyResponse, SubmissionPolicyTypeEnum } from 'app/openapi/model/submission-policy';
import { TemplateSolutionParticipation } from 'app/openapi/model/template-solution-participation';
import { UpcomingExercise } from 'app/openapi/model/upcoming-exercise';
import { UpdateProgrammingExerciseBuildConfig } from 'app/openapi/model/update-programming-exercise-build-config';
import { toPlagiarismCaseInfo } from 'app/plagiarism/shared/services/plagiarism-api.mapper';
import { ProgrammingExerciseBuildConfig } from 'app/programming/shared/entities/programming-exercise-build.config';
import { ProgrammingExercise } from 'app/programming/shared/entities/programming-exercise.model';
import { QuizExercise } from 'app/quiz/shared/entities/quiz-exercise.model';
import { toExerciseVariantGroupReference, toQuizBatch } from 'app/quiz/shared/util/generated-quiz-exercise.util';

const submissionPolicyTypeByValue: Record<SubmissionPolicyTypeEnum, SubmissionPolicyType> = {
    lock_repository: SubmissionPolicyType.LOCK_REPOSITORY,
    submission_penalty: SubmissionPolicyType.SUBMISSION_PENALTY,
};

/** Converts an exercise of any type into its model class. The categories stay out, because the exercise service parses them. */
export function exerciseFromResponse(dto: ExerciseResponse): Exercise {
    const {
        type,
        categories: _,
        releaseDate,
        startDate,
        dueDate,
        assessmentDueDate,
        exampleSolutionPublicationDate,
        latestExamEndDate,
        assessmentPossibleFrom,
        buildAndTestStudentSubmissionsAfterDueDate,
        assessmentType,
        difficulty,
        mode,
        includedInOverallScore,
        programmingLanguage,
        projectType,
        quizMode,
        course,
        exerciseGroup,
        exerciseVariantGroup,
        gradingCriteria,
        tutorParticipations,
        templateParticipation,
        solutionParticipation,
        ...fields
    } = dto;
    const unchanged: Partial<Exercise> = fields;
    const converted: Partial<Exercise> = {
        type: exerciseTypeByValue[type],
        releaseDate: convertDateStringFromServer(releaseDate),
        startDate: convertDateStringFromServer(startDate),
        dueDate: convertDateStringFromServer(dueDate),
        assessmentDueDate: convertDateStringFromServer(assessmentDueDate),
        exampleSolutionPublicationDate: convertDateStringFromServer(exampleSolutionPublicationDate),
        latestExamEndDate: convertDateStringFromServer(latestExamEndDate),
        assessmentPossibleFrom: convertDateStringFromServer(assessmentPossibleFrom),
        assessmentType: assessmentType && assessmentTypeByValue[assessmentType],
        difficulty: difficulty && difficultyLevelByValue[difficulty],
        mode: mode && exerciseModeByValue[mode],
        includedInOverallScore: includedInOverallScore && includedInOverallScoreByValue[includedInOverallScore],
        course: course && courseFromResponse(course),
        exerciseGroup: exerciseGroup && exerciseGroupFromResponse(exerciseGroup),
        exerciseVariantGroup: exerciseVariantGroup && toExerciseVariantGroupReference(exerciseVariantGroup),
        gradingCriteria: gradingCriteria?.map((criterion) => hydrate(new GradingCriterion(), criterion)),
        tutorParticipations: tutorParticipations?.map(tutorParticipationFromResponse),
    };
    const exercise = hydrate(withoutDefaults(newExerciseModel(exerciseTypeByValue[type])), unchanged, converted);
    if (exercise instanceof ProgrammingExercise) {
        exercise.programmingLanguage = programmingLanguage && programmingLanguageByValue[programmingLanguage];
        exercise.projectType = projectType && projectTypeByValue[projectType];
        exercise.buildAndTestStudentSubmissionsAfterDueDate = convertDateStringFromServer(buildAndTestStudentSubmissionsAfterDueDate);
        exercise.templateParticipation = templateParticipation && baseParticipationFromResponse(new TemplateProgrammingExerciseParticipation(), templateParticipation);
        exercise.solutionParticipation = solutionParticipation && baseParticipationFromResponse(new SolutionProgrammingExerciseParticipation(), solutionParticipation);
    } else if (exercise instanceof QuizExercise) {
        exercise.quizMode = quizMode && quizModeByValue[quizMode];
    }
    return exercise;
}

export function exerciseDetailsFromResponse(dto: ExerciseDetails): ExerciseDetailsType {
    return { exercise: detailedExerciseFromResponse(dto.exercise), plagiarismCaseInfo: dto.plagiarismCaseInfo && toPlagiarismCaseInfo(dto.plagiarismCaseInfo) };
}

export function exerciseFromUpcomingExercise(dto: UpcomingExercise): Exercise {
    const exercise = withoutDefaults(newExerciseModel(exerciseTypeByValue[dto.type]));
    exercise.id = dto.id;
    exercise.type = exerciseTypeByValue[dto.type];
    exercise.title = dto.title;
    exercise.releaseDate = convertDateStringFromServer(dto.releaseDate);
    exercise.dueDate = convertDateStringFromServer(dto.dueDate);
    exercise.course = dto.course && hydrate(withoutDefaults(new Course()), dto.course);
    return exercise;
}

function detailedExerciseFromResponse(dto: ExerciseDetailsExercise): Exercise {
    const { submissionPolicy, buildConfig, quizBatches, studentParticipations, ...fields } = dto;
    const exercise = exerciseFromResponse(fields);
    exercise.studentParticipations = studentParticipations?.map(participationWithSubmissionsFromDetails);
    if (exercise instanceof ProgrammingExercise) {
        exercise.submissionPolicy = submissionPolicy && submissionPolicyFromResponse(submissionPolicy);
        exercise.buildConfig = buildConfig && buildConfigFromResponse(buildConfig);
    } else if (exercise instanceof QuizExercise) {
        exercise.quizBatches = quizBatches?.map(toQuizBatch);
    }
    return exercise;
}

/** The model classes start with values for a new object. They must not stand in for a value that the server left out. */
function withoutDefaults<T extends object>(model: T): T {
    Object.keys(model).forEach((key) => Reflect.deleteProperty(model, key));
    return model;
}

function courseFromResponse(dto: ExerciseCourse): Course {
    const { language, defaultProgrammingLanguage, courseInformationSharingConfiguration, ...rest } = dto;
    const { startDate, endDate, enrollmentStartDate, enrollmentEndDate, unenrollmentEndDate, ...fields } = rest;
    const unchanged: Partial<Course> = fields;
    const converted: Partial<Course> = {
        language: language && languageByValue[language],
        defaultProgrammingLanguage: defaultProgrammingLanguage && programmingLanguageByValue[defaultProgrammingLanguage],
        courseInformationSharingConfiguration: courseInformationSharingConfiguration && courseInformationSharingConfigurationByValue[courseInformationSharingConfiguration],
        startDate: convertDateStringFromServer(startDate),
        endDate: convertDateStringFromServer(endDate),
        enrollmentStartDate: convertDateStringFromServer(enrollmentStartDate),
        enrollmentEndDate: convertDateStringFromServer(enrollmentEndDate),
        unenrollmentEndDate: convertDateStringFromServer(unenrollmentEndDate),
    };
    return hydrate(withoutDefaults(new Course()), unchanged, converted);
}

function exerciseGroupFromResponse(dto: ExerciseGroupContext): ExerciseGroup {
    const { exam, ...fields } = dto;
    return hydrate(new ExerciseGroup(), fields, { exam: exam && examFromResponse(exam) });
}

function examFromResponse(dto: ExamContext): Exam {
    const {
        examMode,
        visibleDate,
        startDate,
        endDate,
        publishResultsDate,
        examStudentReviewStart,
        examStudentReviewEnd,
        examSummaryPublicationDate,
        exampleSolutionPublicationDate,
        course,
        ...fields
    } = dto;
    const unchanged: Partial<Exam> = fields;
    const converted: Partial<Exam> = {
        examMode: examModeByValue[examMode],
        visibleDate: convertDateStringFromServer(visibleDate),
        startDate: convertDateStringFromServer(startDate),
        endDate: convertDateStringFromServer(endDate),
        publishResultsDate: convertDateStringFromServer(publishResultsDate),
        examStudentReviewStart: convertDateStringFromServer(examStudentReviewStart),
        examStudentReviewEnd: convertDateStringFromServer(examStudentReviewEnd),
        examSummaryPublicationDate: convertDateStringFromServer(examSummaryPublicationDate),
        exampleSolutionPublicationDate: convertDateStringFromServer(exampleSolutionPublicationDate),
        course: course && courseFromResponse(course),
    };
    return hydrate(withoutDefaults(new Exam()), unchanged, converted);
}

function tutorParticipationFromResponse(dto: ExerciseTutorParticipation): TutorParticipation {
    return { id: dto.id, status: dto.status && tutorParticipationStatusByValue[dto.status], trainedExampleSubmissions: dto.trainedExampleSubmissions };
}

/** The server does not load the submissions of these participations for any of the exercise endpoints. */
function baseParticipationFromResponse<T extends TemplateProgrammingExerciseParticipation>(participation: T, dto: TemplateSolutionParticipation): T {
    participation.id = dto.id;
    participation.repositoryUri = dto.repositoryUri;
    participation.buildPlanId = dto.buildPlanId;
    participation.initializationState = dto.initializationState && initializationStateByValue[dto.initializationState];
    return participation;
}

function submissionPolicyFromResponse(dto: SubmissionPolicyResponse): SubmissionPolicy {
    return { id: dto.id, type: submissionPolicyTypeByValue[dto.type], submissionLimit: dto.submissionLimit, exceedingPenalty: dto.exceedingPenalty, active: dto.active };
}

function buildConfigFromResponse(dto: UpdateProgrammingExerciseBuildConfig): ProgrammingExerciseBuildConfig {
    const { advancedSettings, ...fields } = dto;
    const buildTimeWindow = advancedSettings?.buildTimeWindow;
    return hydrate(withoutDefaults(new ProgrammingExerciseBuildConfig()), fields, {
        advancedSettings: buildTimeWindow && {
            buildTimeWindow: { start: convertDateStringFromServer(buildTimeWindow.start), end: convertDateStringFromServer(buildTimeWindow.end) },
        },
    });
}
