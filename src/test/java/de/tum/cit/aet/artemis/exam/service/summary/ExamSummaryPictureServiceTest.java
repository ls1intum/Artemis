package de.tum.cit.aet.artemis.exam.service.summary;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.web.client.ResourceAccessException;

import de.tum.cit.aet.artemis.exam.domain.StudentExam;
import de.tum.cit.aet.artemis.exercise.domain.Exercise;
import de.tum.cit.aet.artemis.exercise.domain.Submission;
import de.tum.cit.aet.artemis.exercise.domain.participation.StudentParticipation;
import de.tum.cit.aet.artemis.exercise.service.ProblemStatementRenderingService;
import de.tum.cit.aet.artemis.exercise.service.ProblemStatementRenderingService.MarkdownImage;
import de.tum.cit.aet.artemis.modeling.api.ModelingApollonApi;
import de.tum.cit.aet.artemis.modeling.domain.ModelingExercise;
import de.tum.cit.aet.artemis.modeling.domain.ModelingSubmission;
import de.tum.cit.aet.artemis.quiz.domain.QuizExercise;
import de.tum.cit.aet.artemis.quiz.domain.QuizSubmission;
import de.tum.cit.aet.artemis.quiz.service.DragAndDropQuizAnswerConversionService;
import de.tum.cit.aet.artemis.quiz.util.QuizExerciseFactory;
import de.tum.cit.aet.artemis.text.domain.TextExercise;

/**
 * The pictures are an addition to texts of the document, so a picture that cannot be drawn must never fail the export.
 */
class ExamSummaryPictureServiceTest {

    private ModelingApollonApi apollon;

    private ProblemStatementRenderingService rendering;

    private DragAndDropQuizAnswerConversionService dragAndDrop;

    private ExamSummaryPictureService service;

    @BeforeEach
    void setup() {
        apollon = mock(ModelingApollonApi.class);
        rendering = mock(ProblemStatementRenderingService.class);
        dragAndDrop = mock(DragAndDropQuizAnswerConversionService.class);
        service = new ExamSummaryPictureService(Optional.of(apollon), rendering, dragAndDrop);
    }

    private static <T extends Exercise> T withSubmission(T exercise, long id, Submission submission) {
        exercise.setId(id);
        var participation = new StudentParticipation() {

            @Override
            public String getType() {
                return "test";
            }
        };
        participation.addSubmission(submission);
        exercise.setStudentParticipations(Set.of(participation));
        return exercise;
    }

    private static ModelingExercise modelingExercise(long id, String model) {
        var submission = new ModelingSubmission();
        submission.setModel(model);
        submission.setSubmitted(true);
        return withSubmission(new ModelingExercise(), id, submission);
    }

    private static QuizExercise quizExercise(long id, boolean submitted) {
        var quiz = new QuizExercise();
        QuizExerciseFactory.addQuestionsToQuizExercise(quiz);
        var submission = new QuizSubmission();
        submission.setSubmitted(submitted);
        return withSubmission(quiz, id, submission);
    }

    private static StudentExam examOf(Exercise... exercises) {
        var studentExam = new StudentExam();
        studentExam.setExercises(new ArrayList<>(List.of(exercises)));
        return studentExam;
    }

    @Test
    void drawAnswers_aConverterThatFails_leavesTheDiagramOutAndKeepsTheRest() throws IOException {
        when(apollon.convertModelToSvg("broken")).thenThrow(new IOException("down"));
        when(apollon.convertModelToSvg("fine")).thenReturn("<svg/>");

        var images = service.drawAnswers(examOf(modelingExercise(1, "broken"), modelingExercise(2, "fine")), Set.of()).images();

        assertThat(images).containsOnlyKeys("e2.diagram").containsEntry("e2.diagram", "<svg/>");
    }

    @Test
    void drawAnswers_aConverterThatDoesNotAnswer_isNotAskedForTheNextDiagrams() throws IOException {
        when(apollon.convertModelToSvg(anyString())).thenThrow(new IOException("no answer", new ResourceAccessException("Read timed out")));

        var images = service.drawAnswers(examOf(modelingExercise(1, "first"), modelingExercise(2, "second")), Set.of()).images();

        assertThat(images).isEmpty();
        verify(apollon, times(1)).convertModelToSvg(anyString());
    }

    @Test
    void drawAnswers_aModelThatWasNotSubmitted_isNotDrawn() throws IOException {
        var exercise = modelingExercise(1, "{}");
        exercise.getStudentParticipations().iterator().next().findLatestSubmission().orElseThrow().setSubmitted(false);

        assertThat(service.drawAnswers(examOf(exercise), Set.of()).images()).isEmpty();
        verify(apollon, never()).convertModelToSvg(anyString());
    }

    @Test
    void drawAnswers_withoutTheApollonConverter_hasNoDiagram() {
        service = new ExamSummaryPictureService(Optional.empty(), rendering, dragAndDrop);

        assertThat(service.drawAnswers(examOf(modelingExercise(1, "{}")), Set.of()).images()).isEmpty();
    }

    @Test
    void drawAnswers_emptyModelsAndOtherExerciseTypes_areNotSentToTheConverter() throws IOException {
        var text = new TextExercise();
        text.setId(3L);

        assertThat(service.drawAnswers(examOf(modelingExercise(1, " "), modelingExercise(2, null), text), Set.of()).images()).isEmpty();
        verify(apollon, never()).convertModelToSvg(anyString());
    }

    @Test
    void drawAnswers_aDragAndDropAnswer_isDrawnWithTheCorrectnessOnlyIfTheResultsAreVisible() throws IOException {
        when(dragAndDrop.drawAnswerAsPng(any(), any(), eq(false))).thenReturn(new byte[] { 1, 2, 3 });
        var quiz = quizExercise(5, true);

        var images = service.drawAnswers(examOf(quiz), Set.of()).images();

        // the factory puts the drag and drop question second
        assertThat(images).containsOnlyKeys("e5.q1.picture").containsEntry("e5.q1.picture", "data:image/png;base64,AQID");
        verify(dragAndDrop, never()).drawAnswerAsPng(any(), any(), eq(true));
    }

    @Test
    void drawAnswers_onlyMarksTheAssessedQuizInTheSameExam() throws IOException {
        when(dragAndDrop.drawAnswerAsPng(any(), any(), eq(true))).thenReturn(new byte[] { 1 });
        when(dragAndDrop.drawAnswerAsPng(any(), any(), eq(false))).thenReturn(new byte[] { 2 });

        var images = service.drawAnswers(examOf(quizExercise(5, true), quizExercise(6, true)), Set.of(5L)).images();

        assertThat(images).containsEntry("e5.q1.picture", "data:image/png;base64,AQ==").containsEntry("e6.q1.picture", "data:image/png;base64,Ag==");
    }

    @Test
    void drawAnswers_aQuizThatWasNotSubmitted_isNotDrawn() throws IOException {
        assertThat(service.drawAnswers(examOf(quizExercise(5, false)), Set.of(5L)).images()).isEmpty();
        verify(dragAndDrop, never()).drawAnswerAsPng(any(), any(), eq(true));
    }

    @Test
    void drawAnswers_aMissingBackground_leavesThePictureOut() throws IOException {
        when(dragAndDrop.drawAnswerAsPng(any(), any(), eq(true))).thenThrow(new IOException("no background"));

        assertThat(service.drawAnswers(examOf(quizExercise(5, true)), Set.of(5L)).images()).isEmpty();
    }

    @Test
    void markdownImage_usedTwice_isReadOnceAndAMissingOneIsNotTriedAgain() {
        when(rendering.readMarkdownImage(eq("/own.png"), anyLong())).thenReturn(new MarkdownImage("image/png", new byte[] { 1, 2, 3 }));
        var pictures = service.drawAnswers(examOf(), Set.of());

        String key = pictures.markdownImage("/own.png");

        assertThat(key).isNotNull().isEqualTo(pictures.markdownImage("/own.png"));
        assertThat(pictures.markdownImage("https://example.org/a.png")).isNull();
        assertThat(pictures.markdownImage("https://example.org/a.png")).isNull();
        assertThat(pictures.images()).containsOnlyKeys(key).containsEntry(key, "data:image/png;base64,AQID");
        verify(rendering, times(1)).readMarkdownImage(eq("/own.png"), anyLong());
        verify(rendering, times(1)).readMarkdownImage(eq("https://example.org/a.png"), anyLong());
    }

    @Test
    void plantUml_thatCannotBeDrawn_hasNoKey() {
        when(rendering.renderPlantUml("good", Map.of(), false)).thenReturn("<svg/>");
        var pictures = service.drawAnswers(examOf(), Set.of());

        assertThat(pictures.plantUml("good", Map.of())).isNotNull();
        assertThat(pictures.plantUml("bad", Map.of())).isNull();
    }

    @Test
    void pictures_stopAtTheLimits() {
        when(rendering.readMarkdownImage(anyString(), anyLong())).thenReturn(new MarkdownImage("image/png", new byte[] { 1 }));
        when(rendering.renderPlantUml("huge", null, false)).thenReturn("x".repeat(ExamSummaryPictureService.MAX_TOTAL_LENGTH + 1));
        var pictures = service.drawAnswers(examOf(), Set.of());

        assertThat(pictures.plantUml("huge", null)).isNull();
        for (int i = 0; i < ExamSummaryPictureService.MAX_PICTURES + 5; i++) {
            pictures.markdownImage("/" + i + ".png");
        }

        assertThat(pictures.images()).hasSize(ExamSummaryPictureService.MAX_PICTURES);
    }
}
