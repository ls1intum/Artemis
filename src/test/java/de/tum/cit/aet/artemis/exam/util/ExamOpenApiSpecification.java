package de.tum.cit.aet.artemis.exam.util;

import de.tum.cit.aet.artemis.core.util.OpenApiSpecification;

/**
 * The places of the exam schemas in the OpenAPI specification, for {@link OpenApiSpecification}.
 */
public final class ExamOpenApiSpecification {

    public static final String GET_EXAM_RESPONSE = "/paths/~1api~1exam~1courses~1{courseId}~1exams~1{examId}/get/responses/200/content/application~1json/schema";

    public static final String CONDUCTION_RESPONSE = "/paths/~1api~1exam~1courses~1{courseId}~1exams~1{examId}~1student-exams~1{studentExamId}~1conduction/post/responses/200/content/application~1json/schema";

    public static final String SUMMARY_RESPONSE = "/paths/~1api~1exam~1courses~1{courseId}~1exams~1{examId}~1student-exams~1{studentExamId}~1summary/get/responses/200/content/application~1json/schema";

    public static final String SUBMIT_REQUEST = "/paths/~1api~1exam~1courses~1{courseId}~1exams~1{examId}~1student-exams~1submit/post/requestBody/content/application~1json/schema";

    public static final String LIVE_EVENTS_RESPONSE = "/paths/~1api~1exam~1courses~1{courseId}~1exams~1{examId}~1student-exams~1live-events/get/responses/200/content/application~1json/schema";

    public static final String EXAM_ROOM_OVERVIEW_RESPONSE = "/paths/~1api~1exam~1rooms~1overview/get/responses/200/content/application~1json/schema";

    public static final String SUBMISSION = "/components/schemas/SubmitExamSubmission";

    public static final String QUIZ_QUESTION = "/components/schemas/QuizQuestionForExam";

    public static final String EXAM_WITH_EXERCISE_GROUPS = "/components/schemas/ExamWithExerciseGroups";

    public static final String QUIZ_QUESTION_WITH_SOLUTION = "/components/schemas/QuizQuestionWithSolution";

    public static final String QUIZ_QUESTION_WITHOUT_SOLUTION = "/components/schemas/QuizQuestionWithoutSolution";

    private ExamOpenApiSpecification() {
    }
}
