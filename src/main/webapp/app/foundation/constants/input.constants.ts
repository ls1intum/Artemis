export const DATE_FORMAT = 'YYYY-MM-DD';
export const DATE_TIME_FORMAT = 'YYYY-MM-DDTHH:mm';
export const DEFAULT_JPA_STRING_COLUMN_LENGTH = 255;

// Note: The values in Constants.java (server) need to be the same

/** Maximum file size: 20 MB (Spring-Boot interprets MB as 1024^2 bytes) **/
export const MAX_FILE_SIZE = 20 * 1024 * 1024;
/** Maximum file size for communication: 5 MB **/
export const MAX_FILE_SIZE_COMMUNICATION = 5 * 1024 * 1024;
/** Maximum submission file size: 4 MB **/
export const MAX_SUBMISSION_FILE_SIZE = 8 * 1024 * 1024;
/** Maximum text exercise submission character length: 30.000 **/
export const MAX_SUBMISSION_TEXT_LENGTH = 30 * 1000;
/** Maximum length of the exam start/end/confirmation texts shown to students. Must be consistent with Constants.EXAM_TEXT_MAX_LENGTH. **/
export const EXAM_TEXT_MAX_LENGTH = 10 * 1000;
/** Maximum quiz exercise short answer character length: 255 **/
export const MAX_QUIZ_SHORT_ANSWER_TEXT_LENGTH = 255; // Must be consistent with database column definition
/** Maximum quiz exercise text drag-item character length. Keep in sync with Constants.MAX_QUIZ_DRAG_ITEM_TEXT_LENGTH. **/
export const MAX_QUIZ_DRAG_ITEM_TEXT_LENGTH = 255;
/** Maximum length of the question and of the answer of an FAQ. Keep in sync with Faq.MAX_TEXT_LENGTH in Java. **/
export const FAQ_TEXT_MAX_LENGTH = 2000;
/** Maximum exam title character length: 255 **/
export const EXAM_TITLE_MAX_LENGTH = 255; // Must be consistent with Constants.EXAM_TITLE_MAX_LENGTH and the exam.title database column
/** Maximum configurable max-points value in a course or exam grading configuration (int database columns). Keep in sync with MAX_GRADING_POINTS in Constants.java. **/
export const MAX_GRADING_POINTS = 9999;
/** Maximum course presentation score. Must stay <= 127 because course.presentation_score is a tinyint column. Keep in sync with MAX_PRESENTATION_SCORE in Constants.java. **/
export const MAX_PRESENTATION_SCORE = 100;
/** Maximum number of graded presentations in a course (a domain limit, not a database constraint). Keep in sync with MAX_PRESENTATION_COUNT in Constants.java. **/
export const MAX_PRESENTATION_COUNT = 100;
/** Short names must start with a letter and cannot contain special characters **/
export const SHORT_NAME_PATTERN = /^[a-zA-Z][a-zA-Z0-9]{2,}$/;
/**
 * Maximum length for course short names. Bounds the length of the student repository slug
 * `{courseShortName + exerciseShortName}-{login}.git` so it fits in NAME_MAX (255 bytes) and
 * the participation.repository_url column. Keep in sync with COURSE_SHORT_NAME_MAX_LENGTH in Constants.java.
 */
export const COURSE_SHORT_NAME_MAX_LENGTH = 24;
/**
 * Maximum length for programming exercise short names.
 * Keep in sync with PROGRAMMING_EXERCISE_SHORT_NAME_MAX_LENGTH in Constants.java.
 */
export const PROGRAMMING_EXERCISE_SHORT_NAME_MAX_LENGTH = 36;
export const PROGRAMMING_EXERCISE_NAME_MAX_LENGTH = DEFAULT_JPA_STRING_COLUMN_LENGTH;
/**
 * Programming exercise titles may only contain letters, combining marks, digits, whitespace, '_' and '-', across the whole title.
 * Keep in sync with TITLE_NAME_PATTERN in Constants.java, whose \s matches only ASCII whitespace.
 **/
export const EXERCISE_TITLE_NAME_REGEX = /^[\p{L}\p{M}\p{N}_\- \t\n\v\f\r]*$/u;
/** Prefixes must follow the login pattern **/
export const LOGIN_PATTERN = /^[_'.@A-Za-z0-9-]*$/;
/** Maximum length of the user prefix of an online course. Keep in sync with OnlineCourseConfiguration.MAX_USER_PREFIX_LENGTH in Java. **/
export const LTI_USER_PREFIX_MAX_LENGTH = 30;
/** Maximum length of the registration id, client id and URIs of an LTI platform. Keep in sync with LtiPlatformConfiguration.MAX_FIELD_LENGTH in Java. **/
export const LTI_PLATFORM_FIELD_MAX_LENGTH = 255;
/** Maximum length of the custom name of an LTI platform. Keep in sync with LtiPlatformConfiguration.MAX_CUSTOM_NAME_LENGTH in Java. **/
export const LTI_PLATFORM_CUSTOM_NAME_MAX_LENGTH = 50;
export const MAX_QUIZ_QUESTION_POINTS = 9999;
export const MAX_QUIZ_QUESTION_LENGTH_THRESHOLD = 250;
/** Maximum length of the explanation of a quiz question and of an answer option. Keep in sync with Constants.MAX_QUIZ_EXPLANATION_LENGTH in Java. **/
export const MAX_QUIZ_QUESTION_EXPLANATION_LENGTH_THRESHOLD = 2000;
export const MAX_QUIZ_QUESTION_HINT_LENGTH_THRESHOLD = 255;
export const ASSIGNMENT_REPO_NAME = 'assignment';
export const TEST_REPO_NAME = 'tests';

export const MAX_PENALTY_PATTERN = '^([0-9]|([1-9][0-9])|100)$';
// No dots allowed for the blackbox project type, because the folder naming works slightly different here.
export const PACKAGE_NAME_PATTERN_FOR_JAVA_BLACKBOX =
    '^(?!.*(?:\\.|^)(?:abstract|continue|for|new|switch|assert|default|if|package|synchronized|boolean|do|goto|private|this|break|double|implements|protected|throw|byte|else|import|public|throws|case|enum|instanceof|return|transient|catch|extends|int|short|try|char|final|interface|static|void|class|finally|long|strictfp|volatile|const|float|native|super|while|_|true|false|null)(?:\\.|$))[A-Z_a-z][0-9A-Z_a-z]*$';
// Auxiliary Repository names must only include words or '-' characters.
export const INVALID_REPOSITORY_NAME_PATTERN = RegExp('^(?!(solution|exercise|tests|auxiliary)\\b)\\b(\\w|-)+$');
// Auxiliary Repository checkout directories must be valid directory paths. Those must only include words,
// '-' or '/' characters.
export const INVALID_DIRECTORY_NAME_PATTERN = RegExp('^[\\w-]+(/[\\w-]+)*$');
// length of < 3 is also accepted in order to provide more accurate validation error messages
export const PROGRAMMING_EXERCISE_SHORT_NAME_PATTERN = RegExp('(^(?![\\s\\S]))|^[a-zA-Z][a-zA-Z0-9]*$|' + SHORT_NAME_PATTERN); // must start with a letter and cannot contain special characters

// Packages that no Java or Kotlin exercise may use, and everything below them. Student classes in these packages would shadow the JDK, Ares 2 or one of the libraries that
// Ares and the tests bring along, so the build guards of the test templates reject them. The Kotlin template additionally reserves "kotlin" and "org.jetbrains", which is
// applied to Java as well to keep one rule. Keep this list in sync with RESERVED_PACKAGE_SUBTREES_FOR_JAVA_KOTLIN in ProgrammingExerciseValidationService.
const RESERVED_PACKAGE_SUBTREES_FOR_JAVA_KOTLIN = [
    'anonymous.toolclasses',
    'ch.qos.logback',
    'com.fasterxml',
    'com.github.javaparser',
    'com.google',
    'com.ibm.wala',
    'com.intellij',
    'com.opencsv',
    'com.sun',
    'com.tngtech.archunit',
    'de.tum.cit.ase.ares',
    'java',
    'javassist',
    'javax',
    'jdk',
    'junit',
    'kotlin',
    'metatest',
    'net.bytebuddy',
    'net.jqwik',
    'org.apache',
    'org.apfloat',
    'org.apiguardian',
    'org.aspectj',
    'org.assertj',
    'org.checkerframework',
    'org.eclipse',
    'org.gradle',
    'org.hamcrest',
    'org.jacoco',
    'org.jetbrains',
    'org.jgrapht',
    'org.jheaps',
    'org.json',
    'org.jspecify',
    'org.junit',
    'org.mockito',
    'org.objenesis',
    'org.opentest4j',
    'org.slf4j',
    'org.yaml',
    'sun',
    'worker.org.gradle',
];
// Packages that contain a package Ares 2 reserves. Ares refuses to run any test when a compiled class lies in one of them, because it cannot tell the allowed code from the
// reserved package below it. Derived from WalaPathClassification.RESERVED_PACKAGE_PREFIXES in Ares. Keep it in sync with RESERVED_PACKAGE_ANCESTORS_FOR_JAVA_KOTLIN in
// ProgrammingExerciseValidationService.
const RESERVED_PACKAGE_ANCESTORS_FOR_JAVA_KOTLIN = ['de', 'de.tum', 'de.tum.cit', 'de.tum.cit.ase', 'com', 'org', 'net', 'com.ibm', 'com.tngtech'];
const escapeDots = (packages: string[]) => packages.map((name) => name.replaceAll('.', String.raw`\.`)).join('|');

// Java package name Regex according to Java 14 JLS (https://docs.oracle.com/javase/specs/jls/se14/html/jls-7.html#jls-7.4.1),
// with the restriction to a-z,A-Z,_ as "Java letter" and 0-9 as digits due to JavaScript/Browser Unicode character class limitations.
// The first two lookaheads refuse the reserved packages above and everything below the ones in the first list.
export const PACKAGE_NAME_PATTERN_FOR_JAVA_KOTLIN = String.raw`^(?!(?:${escapeDots(RESERVED_PACKAGE_ANCESTORS_FOR_JAVA_KOTLIN)})$)(?!(?:${escapeDots(RESERVED_PACKAGE_SUBTREES_FOR_JAVA_KOTLIN)})(?:\.|$))(?!.*(?:\.|^)(?:abstract|continue|for|new|switch|assert|default|if|package|synchronized|boolean|do|goto|private|this|break|double|implements|protected|throw|byte|else|import|public|throws|case|enum|instanceof|return|transient|catch|extends|int|short|try|char|final|interface|static|void|class|finally|long|strictfp|volatile|const|float|native|super|while|_|true|false|null)(?:\.|$))[A-Z_a-z][0-9A-Z_a-z]*(?:\.[A-Z_a-z][0-9A-Z_a-z]*)*$`;
// Kotlin additionally refuses its own hard keywords that Java allows, because the package declaration of the Kotlin templates would not compile with them.
// Keep in sync with PACKAGE_NAME_PATTERN_FOR_KOTLIN in ProgrammingExerciseValidationService.
export const PACKAGE_NAME_PATTERN_FOR_KOTLIN =
    String.raw`^(?!.*(?:\.|^)(?:as|fun|in|is|object|typealias|typeof|val|var|when)(?:\.|$))` + PACKAGE_NAME_PATTERN_FOR_JAVA_KOTLIN.substring(1);
// Swift package name Regex derived from (https://docs.swift.org/swift-book/ReferenceManual/LexicalStructure.html#ID412),
// with the restriction to a-z,A-Z as "Swift letter" and 0-9 as digits where no separators are allowed
export const APP_NAME_PATTERN_FOR_SWIFT =
    '^(?!(?:associatedtype|class|deinit|enum|extension|fileprivate|func|import|init|inout|internal|let|open|operator|private|protocol|public|rethrows|static|struct|subscript|typealias|var|break|case|continue|default|defer|do|else|fallthrough|for|guard|if|in|repeat|return|switch|where|while|as|Any|catch|false|is|nil|super|self|Self|throw|throws|true|try|_|[sS]wift)$)[A-Za-z][0-9A-Za-z]*$';
// Go package name Regex derived from (https://go.dev/ref/spec#Package_clause) limited to ASCII. Package names are identifiers.
// They allow letters, digits and underscore. They cannot start with a digit. The package name cannot be a keyword or "_".
export const PACKAGE_NAME_PATTERN_FOR_GO =
    '^(?!(?:break|default|func|interface|select|case|defer|go|map|struct|chan|else|goto|package|switch|const|fallthrough|if|range|type|continue|for|import|return|var|_)$)[A-Za-z_][A-Za-z0-9_]*$';
// Dart package name Regex derived from the pubspec file reference (https://dart.dev/tools/pub/pubspec#name).
// The reserved words not usable as identifiers are derived from the Dart Programming Language Specification (https://spec.dart.dev/DartLangSpecDraft.pdf).
// Package names are lowercase identifiers which are usable for variables. This excludes reserved words, await and yield. test and artemis_test are also disallowed.
export const PACKAGE_NAME_PATTERN_FOR_DART =
    '^(?!(?:assert|await|break|case|catch|class|const|continue|default|do|else|enum|extends|false|final|finally|for|if|in|is|new|null|rethrow|return|super|switch|this|throw|true|try|var|void|while|with|yield|test|artemis_test)$)[a-z_][a-z0-9_]*$';
/**
 * Maximum programming exercise problem statement character length.
 * Keep in sync with MAX_PROBLEM_STATEMENT_LENGTH in ProgrammingExerciseCreationUpdateService.
 */
export const MAX_PROGRAMMING_EXERCISE_PROBLEM_STATEMENT_LENGTH = 100 * 1000;
/** Maximum package name character length. Keep in sync with MAX_PACKAGE_NAME_LENGTH in Constants.java **/
export const MAX_PACKAGE_NAME_LENGTH = 100;
