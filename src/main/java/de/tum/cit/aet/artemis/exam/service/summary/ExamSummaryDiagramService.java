package de.tum.cit.aet.artemis.exam.service.summary;

import java.io.IOException;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Conditional;
import org.springframework.context.annotation.Lazy;
import org.springframework.stereotype.Service;

import de.tum.cit.aet.artemis.exam.config.ExamPdfEnabled;
import de.tum.cit.aet.artemis.exam.domain.StudentExam;
import de.tum.cit.aet.artemis.exercise.domain.Exercise;
import de.tum.cit.aet.artemis.modeling.api.ModelingApollonApi;
import de.tum.cit.aet.artemis.modeling.domain.ModelingExercise;
import de.tum.cit.aet.artemis.modeling.domain.ModelingSubmission;

/**
 * Draws the diagrams of the modeling submissions of a student exam as SVG, with the Apollon converter. The drawings are not part of the document model and its content hash:
 * the hash identifies the stored model, and a drawing of it depends on the version of the converter.
 * <p>
 * The diagram is an addition to the outline in the document, so that a converter that is not enabled, not reachable or that does not know the model never stops the export.
 * Such a diagram is left out and the document says so.
 */
@Conditional(ExamPdfEnabled.class)
@Lazy
@Service
public class ExamSummaryDiagramService {

    private static final Logger log = LoggerFactory.getLogger(ExamSummaryDiagramService.class);

    /** The key of the drawing of the model of an exercise in the images of the render request. */
    static String imageKey(long exerciseId) {
        return "e" + exerciseId + ".diagram";
    }

    /** The most diagrams of one document, and the most characters of all of them together, so that an exam of many models cannot exceed the request limit of the renderer. */
    static final int MAX_DIAGRAMS = 20;

    static final int MAX_TOTAL_SVG_LENGTH = 8_000_000;

    private final Optional<ModelingApollonApi> modelingApollonApi;

    public ExamSummaryDiagramService(Optional<ModelingApollonApi> modelingApollonApi) {
        this.modelingApollonApi = modelingApollonApi;
    }

    /**
     * Draws the models of a student exam.
     *
     * @param studentExam the student exam after the document was assembled, whose exercises carry the submissions
     * @return the SVG documents by image key; exercises without a model or without a drawing are not in it
     */
    public Map<String, String> drawDiagrams(StudentExam studentExam) {
        var images = new LinkedHashMap<String, String>();
        if (modelingApollonApi.isEmpty()) {
            return images;
        }
        int total = 0;
        for (Exercise exercise : studentExam.getExercises()) {
            if (!(exercise instanceof ModelingExercise) || images.size() >= MAX_DIAGRAMS) {
                continue;
            }
            String model = modelOf(exercise);
            if (model == null || model.isBlank()) {
                continue;
            }
            try {
                String svg = modelingApollonApi.get().convertModelToSvg(model);
                if (total + svg.length() > MAX_TOTAL_SVG_LENGTH) {
                    log.warn("Skipping the diagram of exercise {} in the summary PDF: the drawings are larger than {} characters together", exercise.getId(), MAX_TOTAL_SVG_LENGTH);
                    continue;
                }
                total += svg.length();
                images.put(imageKey(exercise.getId()), svg);
            }
            catch (IOException | RuntimeException error) {
                // The outline is in the document in any case, so a diagram that cannot be drawn is not a reason to refuse the export.
                log.warn("The diagram of exercise {} cannot be drawn for the summary PDF: {}", exercise.getId(), error.getMessage());
            }
        }
        return images;
    }

    private static String modelOf(Exercise exercise) {
        return exercise.getStudentParticipations().stream().findFirst().flatMap(participation -> participation.findLatestSubmission()).filter(ModelingSubmission.class::isInstance)
                .map(submission -> ((ModelingSubmission) submission).getModel()).orElse(null);
    }
}
