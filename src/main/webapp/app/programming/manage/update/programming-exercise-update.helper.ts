import { MAX_PACKAGE_NAME_LENGTH, PACKAGE_NAME_PATTERN_FOR_JAVA_KOTLIN, PACKAGE_NAME_PATTERN_FOR_KOTLIN } from 'app/foundation/constants/input.constants';
import { getCourseFromExercise } from 'app/exercise/shared/entities/exercise/exercise.model';
import { deriveProposedPackageName } from 'app/hyperion/problem-statement/problem-statement.utils';
import { ProgrammingExercise, ProgrammingLanguage, ProjectType } from 'app/programming/shared/entities/programming-exercise.model';

export enum ProgrammingExerciseInputField {
    // General section
    TITLE = 'title',
    CHANNEL_NAME = 'channelName',
    SHORT_NAME = 'shortName',
    CATEGORIES = 'categories',
    DIFFICULTY = 'difficulty',

    // Participation section
    PARTICIPATION_MODE = 'participationMode',
    ALLOW_OFFLINE_IDE = 'allowOfflineIde',
    ALLOW_ONLINE_CODE_EDITOR = 'allowOnlineCodeEditor',
    ALLOW_ONLINE_IDE = 'allowOnlineIde',
    ALLOW_BRANCHING = 'allowBranching',

    // Language section
    PROGRAMMING_LANGUAGE = 'programmingLanguage',
    PROJECT_TYPE = 'projectType',
    WITH_EXEMPLARY_DEPENDENCY = 'withExemplaryDependency',
    PACKAGE_NAME = 'packageName',

    // Build section
    ENABLE_STATIC_CODE_ANALYSIS = 'enableStaticCodeAnalysis',
    SEQUENTIAL_TEST_RUNS = 'sequentialTestRuns',
    EDIT_REPOSITORIES_CHECKOUT_PATH = 'editRepositoriesCheckoutPath',
    ADD_AUXILIARY_REPOSITORY = 'addAuxiliaryRepository',
    BUILD_TIME_WINDOW = 'buildTimeWindow',
    TIMEOUT = 'timeout',

    // Problem section
    PROBLEM_STATEMENT = 'problemStatement',
    LINKED_COMPETENCIES = 'linkedCompetencies',

    // Schedule section, in exams part of the Grading section
    TIMELINE = 'timeline',
    RELEASE_DATE = 'releaseDate',
    START_DATE = 'startDate',
    DUE_DATE = 'dueDate',
    RUN_TESTS_AFTER_DUE_DATE = 'runTestsAfterDueDate',
    ASSESSMENT_DUE_DATE = 'assessmentDueDate',
    EXAMPLE_SOLUTION_PUBLICATION_DATE = 'exampleSolutionPublicationDate',
    INCLUDE_TESTS_INTO_EXAMPLE_SOLUTION = 'includeTestsIntoExampleSolution',

    // Grading section
    INCLUDE_EXERCISE_IN_COURSE_SCORE_CALCULATION = 'includeExerciseInCourseScoreCalculation',
    POINTS = 'points',
    BONUS_POINTS = 'bonusPoints',
    MAX_STATIC_CODE_ANALYSIS_PENALTY = 'maxStaticCodeAnalysisPenalty',
    SUBMISSION_POLICY = 'submissionPolicy',
    COMPLAINT_ON_AUTOMATIC_ASSESSMENT = 'complaintOnAutomaticAssessment',
    SHOW_TEST_NAMES_TO_STUDENTS = 'showTestNamesToStudents',
    ASSESSMENT_INSTRUCTIONS = 'assessmentInstructions',
    PRESENTATION_SCORE = 'presentationScore',
    PLAGIARISM_CONTROL = 'plagiarismControl',

    // Comprehension check section (Metis)
    METIS_CHECK = 'metisCheck',
}

export const IS_DISPLAYED_IN_SIMPLE_MODE: Record<ProgrammingExerciseInputField, boolean> = {
    // General section
    title: true,
    channelName: false,
    shortName: false,
    categories: true,
    difficulty: true,
    // Participation section
    participationMode: false,
    allowOfflineIde: false,
    allowOnlineCodeEditor: false,
    allowOnlineIde: false, // refers to theia
    allowBranching: false,
    // Language section
    programmingLanguage: true,
    projectType: false,
    withExemplaryDependency: false,
    packageName: true,
    // Build section
    enableStaticCodeAnalysis: false,
    sequentialTestRuns: false,
    editRepositoriesCheckoutPath: false,
    addAuxiliaryRepository: false,
    buildTimeWindow: false,
    timeout: false,
    // Problem section
    problemStatement: true,
    linkedCompetencies: false,
    // Schedule section, in exams part of the Grading section
    timeline: true,
    releaseDate: true,
    startDate: false,
    dueDate: true,
    runTestsAfterDueDate: false,
    assessmentDueDate: true,
    exampleSolutionPublicationDate: false,
    includeTestsIntoExampleSolution: false,
    // Grading section
    includeExerciseInCourseScoreCalculation: true,
    points: true,
    bonusPoints: true,
    maxStaticCodeAnalysisPenalty: false,
    submissionPolicy: false,
    complaintOnAutomaticAssessment: false,
    showTestNamesToStudents: false,
    assessmentInstructions: true,
    presentationScore: false,
    plagiarismControl: false,
    // Comprehension check section (Metis)
    metisCheck: false,
};

/**
 * Derives the package name of a new exercise, so instructors do not have to pick one. Java and Kotlin get
 * "<prefix>.<course short name>.<exercise short name>" with the prefix that the server configures (`info.packageNamePrefix`); other languages, and short names that are Java keywords, fall back to a name derived from the title.
 * Kotlin keywords that Java allows get a suffix, because the Kotlin templates would not compile with them.
 */
export function deriveDefaultPackageName(exercise: ProgrammingExercise, packagePrefix: string | undefined): string | undefined {
    const language = exercise.programmingLanguage;
    if (!language || !exercise.shortName) {
        return undefined;
    }
    if ((language === ProgrammingLanguage.JAVA || language === ProgrammingLanguage.KOTLIN) && exercise.projectType !== ProjectType.MAVEN_BLACKBOX) {
        const courseShortName = getCourseFromExercise(exercise)?.shortName;
        const packageName = escapeKotlinKeywords(language, [packagePrefix, courseShortName, exercise.shortName].filter(Boolean).join('.').toLowerCase());
        if (
            packageName.length <= MAX_PACKAGE_NAME_LENGTH &&
            new RegExp(language === ProgrammingLanguage.KOTLIN ? PACKAGE_NAME_PATTERN_FOR_KOTLIN : PACKAGE_NAME_PATTERN_FOR_JAVA_KOTLIN).test(packageName)
        ) {
            return packageName;
        }
    }
    return deriveProposedPackageName(exercise.title || exercise.shortName, language, exercise.projectType, packagePrefix);
}

// Hard keywords of Kotlin that are valid in Java; PACKAGE_NAME_PATTERN_FOR_KOTLIN refuses them, so a segment like the course short name gets a suffix instead
const KOTLIN_ONLY_HARD_KEYWORDS = new Set(['as', 'fun', 'in', 'is', 'object', 'typealias', 'typeof', 'val', 'var', 'when']);

function escapeKotlinKeywords(language: ProgrammingLanguage, packageName: string): string {
    if (language !== ProgrammingLanguage.KOTLIN) {
        return packageName;
    }
    return packageName
        .split('.')
        .map((segment) => (KOTLIN_ONLY_HARD_KEYWORDS.has(segment) ? `${segment}exercise` : segment))
        .join('.');
}
