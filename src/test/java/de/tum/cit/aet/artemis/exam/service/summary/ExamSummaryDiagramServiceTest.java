package de.tum.cit.aet.artemis.exam.service.summary;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Set;

import org.junit.jupiter.api.Test;

import de.tum.cit.aet.artemis.exam.domain.StudentExam;
import de.tum.cit.aet.artemis.exercise.domain.participation.StudentParticipation;
import de.tum.cit.aet.artemis.modeling.api.ModelingApollonApi;
import de.tum.cit.aet.artemis.modeling.domain.ModelingExercise;
import de.tum.cit.aet.artemis.modeling.domain.ModelingSubmission;
import de.tum.cit.aet.artemis.text.domain.TextExercise;

/**
 * The diagrams are an addition to the outline, so a converter that fails must never fail the export.
 */
class ExamSummaryDiagramServiceTest {

    private static ModelingExercise modelingExercise(long id, String model) {
        var exercise = new ModelingExercise();
        exercise.setId(id);
        var submission = new ModelingSubmission();
        submission.setModel(model);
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

    private static StudentExam examOf(ModelingExercise... exercises) {
        var studentExam = new StudentExam();
        studentExam.setExercises(List.of(exercises));
        return studentExam;
    }

    @Test
    void drawDiagrams_drawsTheModelOfEveryModelingExercise() throws IOException {
        var api = mock(ModelingApollonApi.class);
        when(api.convertModelToSvg("{\"a\":1}")).thenReturn("<svg/>");
        var service = new ExamSummaryDiagramService(Optional.of(api));

        var images = service.drawDiagrams(examOf(modelingExercise(30, "{\"a\":1}")));

        assertThat(images).containsOnlyKeys("e30.diagram").containsEntry("e30.diagram", "<svg/>");
    }

    @Test
    void drawDiagrams_aConverterThatFails_leavesTheDiagramOutAndKeepsTheRest() throws IOException {
        var api = mock(ModelingApollonApi.class);
        when(api.convertModelToSvg("broken")).thenThrow(new IOException("down"));
        when(api.convertModelToSvg("fine")).thenReturn("<svg/>");
        var service = new ExamSummaryDiagramService(Optional.of(api));

        var images = service.drawDiagrams(examOf(modelingExercise(1, "broken"), modelingExercise(2, "fine")));

        assertThat(images).containsOnlyKeys("e2.diagram");
    }

    @Test
    void drawDiagrams_withoutTheConverter_isEmpty() {
        var service = new ExamSummaryDiagramService(Optional.empty());

        assertThat(service.drawDiagrams(examOf(modelingExercise(1, "{}")))).isEmpty();
    }

    @Test
    void drawDiagrams_emptyModelsAndOtherExerciseTypes_areNotSentToTheConverter() throws IOException {
        var api = mock(ModelingApollonApi.class);
        var service = new ExamSummaryDiagramService(Optional.of(api));
        var studentExam = examOf(modelingExercise(1, " "), modelingExercise(2, null));
        var all = new ArrayList<>(studentExam.getExercises());
        var text = new TextExercise();
        text.setId(3L);
        all.add(text);
        studentExam.setExercises(all);

        assertThat(service.drawDiagrams(studentExam)).isEmpty();
        verify(api, never()).convertModelToSvg(anyString());
    }

    @Test
    void drawDiagrams_stopsAtTheLimitOfDiagrams() throws IOException {
        var api = mock(ModelingApollonApi.class);
        when(api.convertModelToSvg(anyString())).thenReturn("<svg/>");
        var service = new ExamSummaryDiagramService(Optional.of(api));
        var exercises = new ModelingExercise[ExamSummaryDiagramService.MAX_DIAGRAMS + 5];
        for (int i = 0; i < exercises.length; i++) {
            exercises[i] = modelingExercise(i + 1L, "{}");
        }

        assertThat(service.drawDiagrams(examOf(exercises))).hasSize(ExamSummaryDiagramService.MAX_DIAGRAMS);
    }
}
