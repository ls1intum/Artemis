package de.tum.cit.aet.artemis.quiz.service;

import static de.tum.cit.aet.artemis.core.config.Constants.PROFILE_CORE;

import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Dimension;
import java.awt.Font;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.Shape;
import java.awt.geom.Line2D;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.file.Path;
import java.util.Collections;
import java.util.Iterator;
import java.util.List;
import java.util.Set;

import javax.imageio.ImageIO;
import javax.imageio.ImageReader;
import javax.imageio.stream.ImageInputStream;

import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDPageContentStream;
import org.apache.pdfbox.pdmodel.common.PDRectangle;
import org.apache.pdfbox.pdmodel.graphics.image.LosslessFactory;
import org.apache.pdfbox.pdmodel.graphics.image.PDImageXObject;
import org.jspecify.annotations.Nullable;
import org.springframework.context.annotation.Lazy;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Service;

import de.tum.cit.aet.artemis.core.util.FileSystemLocation;
import de.tum.cit.aet.artemis.quiz.domain.DragAndDropMapping;
import de.tum.cit.aet.artemis.quiz.domain.DragAndDropQuestion;
import de.tum.cit.aet.artemis.quiz.domain.DragAndDropSubmittedAnswer;
import de.tum.cit.aet.artemis.quiz.domain.DropLocation;

/**
 * Service for drawing a DragAndDropSubmittedAnswer onto the background of its question, as a picture or as a PDF file.
 */
@Profile(PROFILE_CORE)
@Lazy
@Service
public class DragAndDropQuizAnswerConversionService {

    // Drop locations in quiz exercises are relatively positioned and sized using integers in the interval [0, 200]
    // this value needs to be consistent with MAX_SIZE_UNIT in quiz-exercise-generator.ts
    private static final int MAX_SIZE_UNIT = 200;

    /** The largest background that is decoded for a picture. A small file can declare an image of many gigabytes. */
    private static final long MAX_PICTURE_PIXELS = 40_000_000L;

    /** The width a picture is reduced to, so that a photo as background does not make a document needlessly large. */
    private static final int MAX_PICTURE_WIDTH = 1600;

    private static final int BADGE_SIZE = 22;

    /**
     * Generates a pdf file of the submitted answer for a drag and drop quiz question.
     *
     * @param dragAndDropSubmittedAnswer the submitted answer
     * @param outputDir                  the directory where the pdf file will be stored
     * @param showResult                 whether the result of the quiz question submission should be shown
     */
    public void convertDragAndDropQuizAnswerAndStoreAsPdf(DragAndDropSubmittedAnswer dragAndDropSubmittedAnswer, Path outputDir, boolean showResult) throws IOException {
        DragAndDropQuestion question = (DragAndDropQuestion) dragAndDropSubmittedAnswer.getQuizQuestion();
        String backgroundFilePath = question.getBackgroundFilePath();
        if (backgroundFilePath == null) {
            throw new IOException("The drag and drop question " + question.getId() + " has no background image");
        }
        BufferedImage backgroundImage = ImageIO.read(new FileSystemLocation.DragAndDropBackground(backgroundFilePath).path().toFile());

        generateDragAndDropSubmittedAnswerImage(backgroundImage, dragAndDropSubmittedAnswer, showResult);
        Path dndSubmissionPathPdf = outputDir.resolve(
                "dragAndDropQuestion_" + dragAndDropSubmittedAnswer.getQuizQuestion().getId() + "_submission_" + dragAndDropSubmittedAnswer.getSubmission().getId() + ".pdf");
        storeSubmissionAsPdf(backgroundImage, dndSubmissionPathPdf);
    }

    /**
     * Draws the answer to a drag and drop question as a picture for a printed document. Every drop location carries its number (from 1, in the order of the question), so that
     * a text next to the picture can refer to it.
     *
     * @param question   the question
     * @param answer     the submitted answer, null draws the question without an answer
     * @param showResult whether the correctness of the answer is shown
     * @return the picture as PNG
     * @throws IOException if the question has no background or one of its files cannot be read
     */
    public byte[] drawAnswerAsPng(DragAndDropQuestion question, @Nullable DragAndDropSubmittedAnswer answer, boolean showResult) throws IOException {
        if (question.getBackgroundFilePath() == null) {
            throw new IOException("The drag and drop question " + question.getId() + " has no background image");
        }
        DragAndDropSubmittedAnswer drawnAnswer = answer;
        if (drawnAnswer == null) {
            drawnAnswer = new DragAndDropSubmittedAnswer();
            drawnAnswer.setQuizQuestion(question);
        }
        BufferedImage picture = readForPicture(new FileSystemLocation.DragAndDropBackground(question.getBackgroundFilePath()).path());
        generateDragAndDropSubmittedAnswerImage(picture, drawnAnswer, showResult);
        drawNumbers(picture, question.getDropLocations());
        var png = new ByteArrayOutputStream();
        ImageIO.write(picture, "png", png);
        return png.toByteArray();
    }

    /** Reads an image without decoding one that declares too many pixels, and copies it into the RGB canvas that is drawn on. */
    private static BufferedImage readForPicture(Path file) throws IOException {
        try (ImageInputStream input = ImageIO.createImageInputStream(file.toFile())) {
            Iterator<ImageReader> readers = input == null ? Collections.emptyIterator() : ImageIO.getImageReaders(input);
            if (!readers.hasNext()) {
                throw new IOException("The background is not an image that can be read");
            }
            ImageReader reader = readers.next();
            try {
                reader.setInput(input);
                int width = reader.getWidth(0);
                int height = reader.getHeight(0);
                if ((long) width * height > MAX_PICTURE_PIXELS) {
                    throw new IOException("The background has too many pixels: " + width + " x " + height);
                }
                BufferedImage image = reader.read(0);
                int targetWidth = Math.min(width, MAX_PICTURE_WIDTH);
                int targetHeight = Math.max(1, (int) ((long) height * targetWidth / width));
                BufferedImage canvas = new BufferedImage(targetWidth, targetHeight, BufferedImage.TYPE_INT_RGB);
                Graphics2D graphics = canvas.createGraphics();
                graphics.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
                // a transparent background is printed on white paper
                graphics.setColor(Color.WHITE);
                graphics.fillRect(0, 0, targetWidth, targetHeight);
                graphics.drawImage(image, 0, 0, targetWidth, targetHeight, null);
                graphics.dispose();
                return canvas;
            }
            finally {
                reader.dispose();
            }
        }
    }

    private static void drawNumbers(BufferedImage picture, List<DropLocation> dropLocations) {
        Graphics2D graphics = picture.createGraphics();
        graphics.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
        graphics.setFont(new Font("Arial", Font.BOLD, 14));
        for (int i = 0; i < dropLocations.size(); i++) {
            var coordinates = getDropLocationCoordinates(dropLocations.get(i), picture.getWidth(), picture.getHeight());
            // the badge sits above the upper right corner, so that it covers as little as possible of an item, which starts on the left
            int x = Math.max(0, Math.min(picture.getWidth() - BADGE_SIZE, coordinates.x + coordinates.width - BADGE_SIZE / 2));
            int y = Math.max(0, coordinates.y - BADGE_SIZE / 2);
            graphics.setColor(Color.DARK_GRAY);
            graphics.fillOval(x, y, BADGE_SIZE, BADGE_SIZE);
            graphics.setColor(Color.WHITE);
            String number = String.valueOf(i + 1);
            var metrics = graphics.getFontMetrics();
            graphics.drawString(number, x + (BADGE_SIZE - metrics.stringWidth(number)) / 2, y + (BADGE_SIZE - metrics.getHeight()) / 2 + metrics.getAscent());
        }
        graphics.dispose();
    }

    private void storeSubmissionAsPdf(BufferedImage backgroundImage, Path dndSubmissionPathPdf) throws IOException {
        // Both resources were previously closed only on the happy path, so a failure in createFromImage, drawImage or
        // save leaked them. A PDDocument holds the whole rendered page in memory, and this runs once per drag and drop
        // submission when a course is exported.
        try (PDDocument doc = new PDDocument()) {
            // creates a page in landscape mode, makes the image fit better
            PDPage page = new PDPage(new PDRectangle(PDRectangle.A4.getHeight(), PDRectangle.A4.getWidth()));
            doc.addPage(page);
            // The content stream is closed before the document is saved, because PDFBox only writes the page content
            // when the stream is closed.
            try (PDPageContentStream contentStream = new PDPageContentStream(doc, page, PDPageContentStream.AppendMode.OVERWRITE, false)) {
                Dimension scaledDim = getScaledDimension(new Dimension(backgroundImage.getWidth(), backgroundImage.getHeight()),
                        new Dimension((int) page.getMediaBox().getWidth(), (int) page.getMediaBox().getHeight()));
                PDImageXObject imageForPdf = LosslessFactory.createFromImage(doc, backgroundImage);
                contentStream.drawImage(imageForPdf, PDRectangle.A4.getLowerLeftX(), PDRectangle.A4.getLowerLeftY(), scaledDim.width, scaledDim.height);
            }
            doc.save(dndSubmissionPathPdf.toFile());
        }
    }

    private void generateDragAndDropSubmittedAnswerImage(BufferedImage backgroundImage, DragAndDropSubmittedAnswer dragAndDropSubmittedAnswer, boolean showResult)
            throws IOException {
        int backgroundImageWidth = backgroundImage.getWidth();
        int backgroundImageHeight = backgroundImage.getHeight();
        DragAndDropQuestion question = (DragAndDropQuestion) dragAndDropSubmittedAnswer.getQuizQuestion();
        Graphics2D graphics = (Graphics2D) backgroundImage.getGraphics();
        graphics.setStroke(new BasicStroke(3));
        List<DropLocation> dropLocations = question.getDropLocations();
        for (var dropLocation : dropLocations) {
            final var dropLocationCoordinates = getDropLocationCoordinates(dropLocation, backgroundImageWidth, backgroundImageHeight);
            drawDropLocation(dragAndDropSubmittedAnswer, graphics, dropLocation, dropLocationCoordinates, showResult);
            drawDragItem(dragAndDropSubmittedAnswer, graphics, dropLocation, dropLocationCoordinates);
        }
        graphics.drawImage(backgroundImage, 0, 0, null);

    }

    private static DropLocationCoordinates getDropLocationCoordinates(DropLocation dropLocation, int backgroundImageWidth, int backgroundImageHeight) {
        int dropLocationX = (int) (dropLocation.getPosX() / MAX_SIZE_UNIT * backgroundImageWidth);
        int dropLocationY = (int) (dropLocation.getPosY() / MAX_SIZE_UNIT * backgroundImageHeight);
        int dropLocationWidth = (int) (dropLocation.getWidth() / MAX_SIZE_UNIT * backgroundImageWidth);
        int dropLocationHeight = (int) (dropLocation.getHeight() / MAX_SIZE_UNIT * backgroundImageHeight);
        return new DropLocationCoordinates(dropLocationX, dropLocationY, dropLocationWidth, dropLocationHeight);
    }

    private void drawDragItem(DragAndDropSubmittedAnswer dragAndDropSubmittedAnswer, Graphics2D graphics, DropLocation dropLocation,
            DropLocationCoordinates dropLocationCoordinates) throws IOException {
        graphics.setColor(Color.BLACK);
        int dropLocationMidY = dropLocationCoordinates.y + dropLocationCoordinates.height / 2;
        Set<DragAndDropMapping> mappings = dragAndDropSubmittedAnswer.getMappings();
        for (var mapping : mappings) {
            if (dropLocation.equals(mapping.getDropLocation())) {
                String pictureFilePath = mapping.getDragItem().getPictureFilePath();
                if (pictureFilePath == null) {
                    drawTextDragItem(graphics, dropLocationCoordinates, dropLocationMidY, mapping);
                }
                else {
                    drawPictureDragItem(graphics, dropLocationCoordinates, pictureFilePath);
                }
                // if the drop location is invalid, we already marked the spot as invalid, no need to mark it twice
                if (mapping.getDragItem().isInvalid() && !mapping.getDropLocation().isInvalid()) {
                    markItemAsInvalid(graphics, dropLocationCoordinates);
                }
            }
        }
    }

    private void drawTextDragItem(Graphics2D graphics, DropLocationCoordinates dropLocationCoordinates, int dropLocationMidY, DragAndDropMapping mapping) {
        graphics.setFont(new Font("Arial", Font.PLAIN, 20));
        graphics.drawString(mapping.getDragItem().getText(), dropLocationCoordinates.x + 5, dropLocationMidY);
    }

    private void drawPictureDragItem(Graphics2D graphics, DropLocationCoordinates dropLocationCoordinates, String pictureFilePath) throws IOException {
        BufferedImage dragItem = ImageIO.read(new FileSystemLocation.DragItem(pictureFilePath).path().toFile());
        Dimension scaledDimForDragItem = getScaledDimension(new Dimension(dragItem.getWidth(), dragItem.getHeight()),
                new Dimension(dropLocationCoordinates.width, dropLocationCoordinates.height));
        graphics.drawImage(dragItem, dropLocationCoordinates.x, dropLocationCoordinates.y, (int) scaledDimForDragItem.getWidth(), (int) scaledDimForDragItem.getHeight(), null);
    }

    private void drawDropLocation(DragAndDropSubmittedAnswer dragAndDropSubmittedAnswer, Graphics2D graphics, DropLocation dropLocation,
            DropLocationCoordinates dropLocationCoordinates, boolean showResult) {
        graphics.setColor(Color.WHITE);
        graphics.fillRect(dropLocationCoordinates.x, dropLocationCoordinates.y, dropLocationCoordinates.width, dropLocationCoordinates.height);

        if (dragAndDropSubmittedAnswer.getQuizQuestion() instanceof DragAndDropQuestion dndQuestion
                && dndQuestion.isDropLocationCorrect(dropLocation, dragAndDropSubmittedAnswer)) {
            graphics.setColor(Color.GREEN);
        }
        else if (dropLocation.isInvalid()) {
            markItemAsInvalid(graphics, dropLocationCoordinates);
        }
        // incorrect solution placed on drop location
        else {
            graphics.setColor(Color.RED);
        }

        if (!showResult) {
            graphics.setColor(Color.BLACK);
        }
        graphics.setStroke(new BasicStroke(3));
        graphics.drawRect(dropLocationCoordinates.x, dropLocationCoordinates.y, dropLocationCoordinates.width, dropLocationCoordinates.height);
    }

    private Dimension getScaledDimension(Dimension oldDimension, Dimension newDimension) {
        int oldWith = oldDimension.width;
        int oldHeight = oldDimension.height;
        int newWidth = newDimension.width;
        int newHeight = newDimension.height;
        int tempWidth = oldWith;
        int tempHeight = oldHeight;

        // first check if we need to scale width
        if (oldWith > newWidth) {
            // scale width to fit
            tempWidth = newWidth;
            // scale height to maintain aspect ratio
            tempHeight = (tempWidth * oldHeight) / oldWith;
        }
        // then check if we need to scale even with the new height
        if (tempHeight > newHeight) {
            // scale height to fit instead
            tempHeight = newHeight;
            // scale width to maintain aspect ratio
            tempWidth = (tempHeight * oldWith) / oldHeight;
        }

        return new Dimension(tempWidth, tempHeight);
    }

    private void markItemAsInvalid(Graphics2D graphics, DropLocationCoordinates dropLocationCoordinates) {
        graphics.setColor(Color.DARK_GRAY);
        // create a cross to signal that the drop location is invalid
        Shape diagonalFromBottomToTop = new Line2D.Float(dropLocationCoordinates.x, (float) dropLocationCoordinates.y + dropLocationCoordinates.height,
                (float) dropLocationCoordinates.x + dropLocationCoordinates.width, dropLocationCoordinates.y);
        Shape diagonalFromTopToBottom = new Line2D.Float(dropLocationCoordinates.x, dropLocationCoordinates.y, (float) dropLocationCoordinates.x + dropLocationCoordinates.width,
                (float) dropLocationCoordinates.y + dropLocationCoordinates.height);
        graphics.draw(diagonalFromBottomToTop);
        graphics.draw(diagonalFromTopToBottom);
    }

    // record to pass the values more conveniently to methods
    private record DropLocationCoordinates(int x, int y, int width, int height) {
    }
}
