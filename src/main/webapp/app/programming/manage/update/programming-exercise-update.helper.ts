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
