package de.tum.cit.aet.artemis.quiz.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;

import java.awt.Color;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import javax.imageio.ImageIO;

import org.apache.commons.io.FileUtils;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.api.parallel.Isolated;

import de.tum.cit.aet.artemis.core.util.FilePathConverter;
import de.tum.cit.aet.artemis.quiz.domain.DragAndDropMapping;
import de.tum.cit.aet.artemis.quiz.domain.DragAndDropQuestion;
import de.tum.cit.aet.artemis.quiz.domain.DragAndDropSubmittedAnswer;
import de.tum.cit.aet.artemis.quiz.domain.DragItem;
import de.tum.cit.aet.artemis.quiz.domain.DropLocation;
import de.tum.cit.aet.artemis.quiz.domain.QuizSubmission;

/**
 * Unit tests for the validation of the {@link DragAndDropQuizAnswerConversionService}.
 */
@Isolated("Repoints the process-wide upload root while other tests may read it")
class DragAndDropQuizAnswerConversionServiceTest {

    @TempDir
    Path outputDir;

    @TempDir
    Path uploadRoot;

    private Path originalFileUploadPath;

    @BeforeEach
    void setUpUploadPath() {
        // process-wide static, restore it so later integration tests keep resolving uploads against their own root
        originalFileUploadPath = FilePathConverter.getFileUploadPath();
        FilePathConverter.setFileUploadPath(uploadRoot);
    }

    @AfterEach
    void restoreUploadPath() {
        if (originalFileUploadPath != null) {
            FilePathConverter.setFileUploadPath(originalFileUploadPath);
        }
    }

    private static DropLocation dropLocation(long id, double posX, double posY) {
        var dropLocation = new DropLocation();
        dropLocation.setId(id);
        dropLocation.setPosX(posX);
        dropLocation.setPosY(posY);
        dropLocation.setWidth(60.0);
        dropLocation.setHeight(60.0);
        return dropLocation;
    }

    private static DragAndDropMapping mapping(DragItem dragItem, DropLocation dropLocation) {
        var mapping = new DragAndDropMapping();
        mapping.setDragItem(dragItem);
        mapping.setDropLocation(dropLocation);
        return mapping;
    }

    @Test
    void convertDragAndDropQuizAnswerAndStoreAsPdf_withPictureTextAndInvalidItems_writesPdf() throws IOException {
        Path backgrounds = FilePathConverter.getDragAndDropBackgroundFilePath();
        Path dragItems = FilePathConverter.getDragItemFilePath();
        Files.createDirectories(backgrounds);
        Files.createDirectories(dragItems);
        ImageIO.write(new BufferedImage(200, 200, BufferedImage.TYPE_INT_RGB), "png", backgrounds.resolve("background.png").toFile());
        ImageIO.write(new BufferedImage(40, 30, BufferedImage.TYPE_INT_RGB), "png", dragItems.resolve("item.png").toFile());

        var pictureItem = new DragItem();
        pictureItem.setId(1L);
        pictureItem.setPictureFilePath("item.png");
        // an invalid item on a valid drop location is crossed out
        pictureItem.setInvalid(true);
        var textItem = new DragItem();
        textItem.setId(2L);
        textItem.setText("text item");
        var invalidLocation = dropLocation(12L, 120.0, 120.0);
        invalidLocation.setInvalid(true);
        var pictureLocation = dropLocation(10L, 10.0, 10.0);
        var textLocation = dropLocation(11L, 10.0, 100.0);

        var question = new DragAndDropQuestion();
        question.setId(7L);
        question.setBackgroundFilePath("background.png");
        question.setDropLocations(List.of(pictureLocation, textLocation, invalidLocation));
        question.setDragItems(List.of(pictureItem, textItem));

        var submission = new QuizSubmission();
        submission.setId(9L);
        var answer = new DragAndDropSubmittedAnswer();
        answer.setQuizQuestion(question);
        answer.setSubmission(submission);
        answer.addMappings(mapping(pictureItem, pictureLocation));
        answer.addMappings(mapping(textItem, textLocation));

        new DragAndDropQuizAnswerConversionService().convertDragAndDropQuizAnswerAndStoreAsPdf(answer, outputDir, true);

        assertThat(outputDir.resolve("dragAndDropQuestion_7_submission_9.pdf")).isNotEmptyFile();
    }

    @Test
    void convertDragAndDropQuizAnswerAndStoreAsPdf_forAQuestionWithoutBackground_isRejected() {
        var question = new DragAndDropQuestion();
        question.setId(5L);
        var answer = new DragAndDropSubmittedAnswer();
        answer.setQuizQuestion(question);

        var service = new DragAndDropQuizAnswerConversionService();

        assertThatExceptionOfType(IOException.class).isThrownBy(() -> service.convertDragAndDropQuizAnswerAndStoreAsPdf(answer, outputDir, true)).withMessageContaining("5")
                .withMessageContaining("no background image");
    }

    private static DragAndDropQuestion questionWithBackground(int width, int height) throws IOException {
        Path backgrounds = FilePathConverter.getDragAndDropBackgroundFilePath();
        Files.createDirectories(backgrounds);
        ImageIO.write(new BufferedImage(width, height, BufferedImage.TYPE_INT_ARGB), "png", backgrounds.resolve("picture.png").toFile());
        var item = new DragItem();
        item.setId(1L);
        item.setText("item");
        var question = new DragAndDropQuestion();
        question.setId(7L);
        question.setBackgroundFilePath("picture.png");
        question.setDropLocations(List.of(dropLocation(10L, 10.0, 10.0)));
        question.setDragItems(List.of(item));
        return question;
    }

    @Test
    void drawAnswerAsPng_showsTheNumberOfTheLocationAndTheAnswerOnWhitePaper() throws IOException {
        var question = questionWithBackground(400, 300);
        var answer = new DragAndDropSubmittedAnswer();
        answer.setQuizQuestion(question);
        answer.addMappings(mapping(question.getDragItems().getFirst(), question.getDropLocations().getFirst()));
        var service = new DragAndDropQuizAnswerConversionService();

        byte[] unanswered = service.drawAnswerAsPng(question, null, false);
        byte[] answered = service.drawAnswerAsPng(question, answer, true);

        var picture = ImageIO.read(new ByteArrayInputStream(unanswered));
        assertThat(picture.getWidth()).isEqualTo(400);
        assertThat(picture.getHeight()).isEqualTo(300);
        assertThat(picture.getRGB(399, 299)).as("a transparent background is white").isEqualTo(Color.WHITE.getRGB());
        assertThat(answered).isNotEqualTo(unanswered);
    }

    @Test
    void drawAnswerAsPng_aLargeBackground_isReduced() throws IOException {
        byte[] png = new DragAndDropQuizAnswerConversionService().drawAnswerAsPng(questionWithBackground(3200, 1000), null, false);

        var picture = ImageIO.read(new ByteArrayInputStream(png));
        assertThat(picture.getWidth()).isEqualTo(1600);
        assertThat(picture.getHeight()).isEqualTo(500);
    }

    @Test
    void drawAnswerAsPng_rejectsAMissingBackground() {
        var question = new DragAndDropQuestion();
        question.setId(5L);
        var service = new DragAndDropQuizAnswerConversionService();

        assertThatExceptionOfType(IOException.class).isThrownBy(() -> service.drawAnswerAsPng(question, null, false)).withMessageContaining("5")
                .withMessageContaining("no background image");
    }

    @Test
    void drawAnswerAsPng_aFileThatIsNoPicture_isRejected() throws IOException {
        var question = questionWithBackground(10, 10);
        FileUtils.writeStringToFile(FilePathConverter.getDragAndDropBackgroundFilePath().resolve("picture.png").toFile(), "not a picture", StandardCharsets.UTF_8);

        assertThatExceptionOfType(IOException.class).isThrownBy(() -> new DragAndDropQuizAnswerConversionService().drawAnswerAsPng(question, null, false));
    }
}
