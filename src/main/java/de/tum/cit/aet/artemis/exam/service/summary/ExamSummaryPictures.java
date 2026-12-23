package de.tum.cit.aet.artemis.exam.service.summary;

import java.util.Map;

import org.jspecify.annotations.Nullable;

import de.tum.cit.aet.artemis.exercise.dto.TestFeedbackInputDTO;

/**
 * The pictures of one document. The markdown texts ask for the pictures they refer to while they are converted.
 */
public interface ExamSummaryPictures {

    /** A document without pictures: images are printed as their alternative text, and diagrams as their source. */
    ExamSummaryPictures NONE = new ExamSummaryPictures() {

        @Override
        public Map<String, String> images() {
            return Map.of();
        }

        @Override
        public @Nullable String markdownImage(String address) {
            return null;
        }

        @Override
        public @Nullable String plantUml(String source, @Nullable Map<Long, TestFeedbackInputDTO> testResults) {
            return null;
        }
    };

    /**
     * @return the pictures by key, as an SVG document or as {@code data:} address
     */
    Map<String, String> images();

    /**
     * @param address the address of an image as written in the text
     * @return the key of the picture, null if the document does not get it
     */
    @Nullable
    String markdownImage(String address);

    /**
     * @param source      the source of a PlantUML diagram with {@code @startuml} and {@code @enduml}
     * @param testResults the visible test results that color the diagram, null if there is no visible result
     * @return the key of the picture, null if the diagram cannot be drawn or the document has too many pictures
     */
    @Nullable
    String plantUml(String source, @Nullable Map<Long, TestFeedbackInputDTO> testResults);
}
