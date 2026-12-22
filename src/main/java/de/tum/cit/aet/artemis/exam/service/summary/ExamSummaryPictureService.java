package de.tum.cit.aet.artemis.exam.service.summary;

import java.io.IOException;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Conditional;
import org.springframework.context.annotation.Lazy;
import org.springframework.stereotype.Service;
import org.springframework.web.client.ResourceAccessException;

import de.tum.cit.aet.artemis.exam.config.ExamPdfEnabled;
import de.tum.cit.aet.artemis.exam.domain.StudentExam;
import de.tum.cit.aet.artemis.exercise.domain.Exercise;
import de.tum.cit.aet.artemis.exercise.domain.Submission;
import de.tum.cit.aet.artemis.exercise.dto.TestFeedbackInputDTO;
import de.tum.cit.aet.artemis.exercise.service.ProblemStatementRenderingService;
import de.tum.cit.aet.artemis.modeling.api.ModelingApollonApi;
import de.tum.cit.aet.artemis.modeling.domain.ModelingExercise;
import de.tum.cit.aet.artemis.modeling.domain.ModelingSubmission;
import de.tum.cit.aet.artemis.quiz.domain.DragAndDropQuestion;
import de.tum.cit.aet.artemis.quiz.domain.DragAndDropSubmittedAnswer;
import de.tum.cit.aet.artemis.quiz.domain.QuizExercise;
import de.tum.cit.aet.artemis.quiz.domain.QuizQuestion;
import de.tum.cit.aet.artemis.quiz.domain.QuizSubmission;
import de.tum.cit.aet.artemis.quiz.service.DragAndDropQuizAnswerConversionService;

/**
 * Supplies the pictures of a document: the models of modeling submissions, the drag and drop answers, and the images and PlantUML diagrams of the markdown texts.
 * <p>
 * The pictures are not part of the document model and its content hash: the hash identifies the stored data, and a drawing of it depends on the version of the converter.
 * <p>
 * Every picture is an addition to a text that is in the document in any case (the outline of a model, the table of the drop locations, the alternative text of an image, the
 * source of a PlantUML diagram). A picture that cannot be read or drawn is therefore left out, and never stops the export.
 * Only files that were uploaded to this server are read, never an address of another server.
 */
@Conditional(ExamPdfEnabled.class)
@Lazy
@Service
public class ExamSummaryPictureService {

    private static final Logger log = LoggerFactory.getLogger(ExamSummaryPictureService.class);

    /** The most pictures of one document. */
    static final int MAX_PICTURES = 60;

    /** The most characters of all pictures of one document together, so that it stays below the request limit of the renderer. */
    static final int MAX_TOTAL_LENGTH = 16_000_000;

    /** The largest uploaded image that is printed. */
    private static final long MAX_IMAGE_BYTES = 5_000_000;

    /** How long diagrams are left out after Apollon did not answer, so that an archive does not wait for the timeout for every student. */
    private static final Duration APOLLON_PAUSE = Duration.ofMinutes(1);

    private final Optional<ModelingApollonApi> modelingApollonApi;

    private volatile Instant apollonPausedUntil = Instant.MIN;

    private final ProblemStatementRenderingService problemStatementRenderingService;

    private final DragAndDropQuizAnswerConversionService dragAndDropConversionService;

    public ExamSummaryPictureService(Optional<ModelingApollonApi> modelingApollonApi, ProblemStatementRenderingService problemStatementRenderingService,
            DragAndDropQuizAnswerConversionService dragAndDropConversionService) {
        this.modelingApollonApi = modelingApollonApi;
        this.problemStatementRenderingService = problemStatementRenderingService;
        this.dragAndDropConversionService = dragAndDropConversionService;
    }

    /** The key of the drawing of the model of an exercise in the images of the render request. */
    static String diagramKey(long exerciseId) {
        return "e" + exerciseId + ".diagram";
    }

    /** The key of the drawing of the answer to a drag and drop question; the index counts the questions of the quiz from 0. */
    static String answerKey(long exerciseId, int questionIndex) {
        return "e" + exerciseId + ".q" + questionIndex + ".picture";
    }

    /**
     * Draws the answers of a student exam.
     *
     * @param studentExam      the student exam after the document was assembled, whose exercises carry the submissions
     * @param evaluatedQuizIds quizzes whose drawings may show what is correct
     * @return the pictures of the document, to which the markdown texts add theirs
     */
    public ExamSummaryPictures drawAnswers(StudentExam studentExam, Set<Long> evaluatedQuizIds) {
        var pictures = new CollectedPictures();
        for (Exercise exercise : studentExam.getExercises()) {
            if (exercise instanceof ModelingExercise) {
                drawModel(exercise, pictures);
            }
            else if (exercise instanceof QuizExercise quizExercise) {
                drawDragAndDropAnswers(quizExercise, evaluatedQuizIds.contains(quizExercise.getId()), pictures);
            }
        }
        return pictures;
    }

    private void drawModel(Exercise exercise, CollectedPictures pictures) {
        // an answer that was not submitted is not printed
        if (modelingApollonApi.isEmpty() || !(latestSubmissionOf(exercise) instanceof ModelingSubmission submission) || !Boolean.TRUE.equals(submission.isSubmitted())
                || submission.getModel() == null || submission.getModel().isBlank() || Instant.now().isBefore(apollonPausedUntil)) {
            return;
        }
        try {
            pictures.add(diagramKey(exercise.getId()), modelingApollonApi.get().convertModelToSvg(submission.getModel()));
        }
        catch (IOException | RuntimeException error) {
            if (error.getCause() instanceof ResourceAccessException) {
                apollonPausedUntil = Instant.now().plus(APOLLON_PAUSE);
            }
            log.warn("The diagram of exercise {} cannot be drawn for the summary PDF: {}", exercise.getId(), error.getMessage());
        }
    }

    private void drawDragAndDropAnswers(QuizExercise exercise, boolean resultsVisible, CollectedPictures pictures) {
        // a quiz without a submitted answer is printed as not submitted, without its questions
        if (!(latestSubmissionOf(exercise) instanceof QuizSubmission submission) || !Boolean.TRUE.equals(submission.isSubmitted())) {
            return;
        }
        List<QuizQuestion> questions = exercise.getQuizQuestions();
        for (int i = 0; i < questions.size(); i++) {
            if (!(questions.get(i) instanceof DragAndDropQuestion question)) {
                continue;
            }
            try {
                var answer = (DragAndDropSubmittedAnswer) submission.getSubmittedAnswerForQuestion(question);
                pictures.add(answerKey(exercise.getId(), i), dataUrl("image/png", dragAndDropConversionService.drawAnswerAsPng(question, answer, resultsVisible)));
            }
            catch (IOException | RuntimeException error) {
                log.warn("The answer to question {} of exercise {} cannot be drawn for the summary PDF: {}", question.getId(), exercise.getId(), error.getMessage());
            }
        }
    }

    @Nullable
    private static Submission latestSubmissionOf(Exercise exercise) {
        var participation = exercise.getStudentParticipations().stream().findFirst().orElse(null);
        return participation == null ? null : participation.<Submission>findLatestSubmission().orElse(null);
    }

    private static String dataUrl(String mime, byte[] content) {
        return "data:" + mime + ";base64," + Base64.getEncoder().encodeToString(content);
    }

    /** The pictures of one document. A picture that several texts use is in it once. */
    private final class CollectedPictures implements ExamSummaryPictures {

        private final Map<String, String> images = new LinkedHashMap<>();

        /** The keys by what they were made from; a source that gives no picture maps to null, so that it is not tried again. */
        private final Map<String, String> keysBySource = new HashMap<>();

        private int totalLength;

        private boolean add(String key, String picture) {
            if (images.size() >= MAX_PICTURES || totalLength + picture.length() > MAX_TOTAL_LENGTH) {
                log.warn("Skipping the picture {} in the summary PDF: the document has {} pictures with {} characters", key, images.size(), totalLength);
                return false;
            }
            totalLength += picture.length();
            images.put(key, picture);
            return true;
        }

        @Nullable
        private String addText(@Nullable String picture) {
            String key = "t" + images.size();
            return picture != null && add(key, picture) ? key : null;
        }

        @Override
        public Map<String, String> images() {
            return images;
        }

        @Override
        public @Nullable String markdownImage(String address) {
            if (!keysBySource.containsKey(address)) {
                var image = images.size() >= MAX_PICTURES ? null : problemStatementRenderingService.readMarkdownImage(address, MAX_IMAGE_BYTES);
                keysBySource.put(address, addText(image == null ? null : dataUrl(image.mime(), image.content())));
            }
            return keysBySource.get(address);
        }

        @Override
        public @Nullable String plantUml(String source, @Nullable Map<Long, TestFeedbackInputDTO> testResults) {
            // a diagram is a part of one problem statement, and with it of one set of test results
            if (!keysBySource.containsKey(source)) {
                keysBySource.put(source, addText(images.size() >= MAX_PICTURES ? null : problemStatementRenderingService.renderPlantUml(source, testResults, false)));
            }
            return keysBySource.get(source);
        }
    }
}
