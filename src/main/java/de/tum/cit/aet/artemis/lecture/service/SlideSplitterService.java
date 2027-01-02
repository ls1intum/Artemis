package de.tum.cit.aet.artemis.lecture.service;

import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.stream.Collectors;

import javax.imageio.ImageIO;

import org.apache.commons.io.FilenameUtils;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.rendering.ImageType;
import org.apache.pdfbox.rendering.PDFRenderer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Conditional;
import org.springframework.context.annotation.Lazy;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;

import de.tum.cit.aet.artemis.core.exception.InternalServerErrorException;
import de.tum.cit.aet.artemis.core.util.FilePathConverter;
import de.tum.cit.aet.artemis.core.util.FileSystemLocation;
import de.tum.cit.aet.artemis.core.util.FileUtil;
import de.tum.cit.aet.artemis.exercise.domain.Exercise;
import de.tum.cit.aet.artemis.exercise.repository.ExerciseRepository;
import de.tum.cit.aet.artemis.lecture.config.LectureEnabled;
import de.tum.cit.aet.artemis.lecture.domain.AttachmentVideoUnit;
import de.tum.cit.aet.artemis.lecture.domain.Slide;
import de.tum.cit.aet.artemis.lecture.dto.HiddenPageInfoDTO;
import de.tum.cit.aet.artemis.lecture.dto.SlideOrderDTO;
import de.tum.cit.aet.artemis.lecture.repository.AttachmentVideoUnitRepository;
import de.tum.cit.aet.artemis.lecture.repository.SlideRepository;

/**
 * Service Implementation for managing the split of AttachmentVideoUnit into single slides and save them as PNG.
 */
@Conditional(LectureEnabled.class)
@Lazy
@Service
public class SlideSplitterService {

    private static final Logger log = LoggerFactory.getLogger(SlideSplitterService.class);

    private final SlideRepository slideRepository;

    private final AttachmentVideoUnitRepository attachmentVideoUnitRepository;

    private final SlideUnhideService slideUnhideService;

    private final ExerciseRepository exerciseRepository;

    private final LectureUnitVisibilitySyncService lectureUnitVisibilitySyncService;

    private final AttachmentService attachmentService;

    public SlideSplitterService(SlideRepository slideRepository, AttachmentVideoUnitRepository attachmentVideoUnitRepository, SlideUnhideService slideUnhideService,
            ExerciseRepository exerciseRepository, LectureUnitVisibilitySyncService lectureUnitVisibilitySyncService, AttachmentService attachmentService) {
        this.slideRepository = slideRepository;
        this.attachmentVideoUnitRepository = attachmentVideoUnitRepository;
        this.slideUnhideService = slideUnhideService;
        this.exerciseRepository = exerciseRepository;
        this.lectureUnitVisibilitySyncService = lectureUnitVisibilitySyncService;
        this.attachmentService = attachmentService;
    }

    /**
     * Splits an AttachmentVideoUnit file into single slides and saves them as PNG files asynchronously.
     *
     * @param job the immutable attachment revision and slide configuration to process
     * @return a future that completes after slide splitting finishes
     */
    @Async("longRunningJobExecutor")
    public CompletableFuture<Void> splitAttachmentVideoUnitIntoSingleSlides(AttachmentVideoUnitSlideSplitJob job) {
        AttachmentVideoUnit attachmentVideoUnit = attachmentVideoUnitRepository.findWithAttachmentById(job.attachmentVideoUnitId()).orElse(null);
        if (attachmentVideoUnit == null) {
            log.debug("Skipping slide split job for deleted AttachmentVideoUnit {}", job.attachmentVideoUnitId());
            return CompletableFuture.completedFuture(null);
        }
        boolean split = false;
        try {
            split = splitIfStillCurrent(job, attachmentVideoUnit);
        }
        finally {
            // The update request that scheduled this job left telling Iris about the new visibility to it. Whether the split succeeded, was undone after a failure, or was
            // skipped, tell Iris the visibility of the slides that are saved now.
            lectureUnitVisibilitySyncService.markVisibilityDirty(attachmentVideoUnit.getId());
        }
        if (split) {
            // Now the saved slides belong to the stored file. A student version regenerated while the split ran used the page numbers of the previous slides, so build it
            // again from the new ones.
            attachmentService.regenerateStudentVersionOrRemoveOutdated(attachmentVideoUnit.getAttachment());
        }
        return CompletableFuture.completedFuture(null);
    }

    /**
     * @return whether the file was split into slides
     */
    private boolean splitIfStillCurrent(AttachmentVideoUnitSlideSplitJob job, AttachmentVideoUnit attachmentVideoUnit) {
        if (!job.matches(attachmentVideoUnit.getAttachment())) {
            log.debug("Skipping obsolete slide split job for AttachmentVideoUnit {} and attachment revision {}/{}/{}", job.attachmentVideoUnitId(), job.attachmentId(),
                    job.attachmentVersion(), job.attachmentSha256Hash());
            return false;
        }

        Optional<FileSystemLocation> fileLocation = attachmentVideoUnit.getAttachment().fileLocation();
        if (fileLocation.isEmpty()) {
            // An attachment that links to a document hosted elsewhere has no PDF here to split, and the filename its link ends in may belong to an unrelated attachment.
            log.debug("Skipping slide split job for AttachmentVideoUnit {}, whose attachment links to a document this application does not store", job.attachmentVideoUnitId());
            return false;
        }

        File file = fileLocation.get().path().toFile();
        try (PDDocument document = Loader.loadPDF(file)) {
            String pdfFilename = file.getName();
            if (job.pageOrder() == null) {
                splitIntoSingleSlides(document, attachmentVideoUnit, pdfFilename);
            }
            else {
                splitIntoSingleSlides(document, attachmentVideoUnit, pdfFilename, job.hiddenPages(), job.pageOrder());
            }
            return true;
        }
        catch (IOException e) {
            log.error("Error while splitting AttachmentVideoUnit {} into single slides", attachmentVideoUnit.getId(), e);
            throw new InternalServerErrorException("Could not split AttachmentVideoUnit into single slides: " + e.getMessage());
        }
    }

    /**
     * Updates slide visibility without rebuilding slide images or changing the attachment file.
     *
     * @param attachmentVideoUnit the attachment video unit whose slide visibility changed
     * @param hiddenPages         the complete set of hidden slides; omitted slides are made visible
     */
    public void updateSlideVisibility(AttachmentVideoUnit attachmentVideoUnit, List<HiddenPageInfoDTO> hiddenPages) {
        SlideOperation operation = new SlideOperation();
        Map<String, HiddenPageInfoDTO> hiddenPagesMap = hiddenPages.stream().collect(Collectors.toMap(HiddenPageInfoDTO::slideId, dto -> dto));
        // No file is written here, but rows are: a hidden date is written per slide, and a save part-way through the
        // list would otherwise leave the deck half hidden with none of the unhide scheduling done, so the slides that
        // were written would stay hidden past their date. Take a restore point and undo on failure, exactly as the
        // splitting paths do.
        operation.recordRestorePoint(slideRepository.findAllByAttachmentVideoUnitId(attachmentVideoUnit.getId()));
        try {
            slideRepository.findAllByAttachmentVideoUnitId(attachmentVideoUnit.getId()).forEach(slide -> {
                ZonedDateTime previousHiddenValue = updateSlideHiddenStatus(slide, hiddenPagesMap, String.valueOf(slide.getId()));
                Slide savedSlide = operation.save(slide);
                scheduleUnhideIfNeeded(operation, savedSlide, previousHiddenValue, savedSlide.getHidden());
            });
        }
        catch (Throwable t) {
            operation.compensate();
            throw t;
        }
        // Outside the guarded region, for the reason given on the splitting overloads.
        operation.succeed();
    }

    /**
     * Splits an AttachmentVideoUnit file into single slides and saves them as PNG files.
     * Only creates new slides; never updates existing ones to keep slide referencing.
     *
     * @param attachmentVideoUnit The attachmentVideoUnit to which the slides belong.
     * @param document            The PDF document that is already loaded.
     * @param pdfFilename         The name of the PDF file.
     */
    public void splitAttachmentVideoUnitIntoSingleSlides(PDDocument document, AttachmentVideoUnit attachmentVideoUnit, String pdfFilename) {
        splitIntoSingleSlides(document, attachmentVideoUnit, pdfFilename);
    }

    /**
     * Writes one slide image and row per page of the document.
     *
     * @param attachmentVideoUnit The attachmentVideoUnit to which the slides belong.
     * @param document            The PDF document that is already loaded.
     * @param pdfFilename         The name of the PDF file.
     */
    private void splitIntoSingleSlides(PDDocument document, AttachmentVideoUnit attachmentVideoUnit, String pdfFilename) {
        log.debug("Splitting AttachmentVideoUnit file {} into single slides", attachmentVideoUnit.getAttachment().getName());
        SlideOperation operation = new SlideOperation();
        operation.recordRestorePoint(slideRepository.findAllByAttachmentVideoUnitId(attachmentVideoUnit.getId()));
        // Read a second time, and before anything is written: this loop creates a slide per page unconditionally, so
        // the slides of the previous version of the file have to be collected now and marked at the end, or the unit
        // ends up carrying both sets. A separate read because the restore point above must not alias what is mutated.
        List<Slide> supersededSlides = slideRepository.findAllByAttachmentVideoUnitId(attachmentVideoUnit.getId());
        try {
            String fileNameWithOutExt = FilenameUtils.removeExtension(pdfFilename);
            int numPages = document.getNumberOfPages();
            PDFRenderer pdfRenderer = new PDFRenderer(document);

            for (int page = 0; page < numPages; page++) {
                BufferedImage bufferedImage = pdfRenderer.renderImageWithDPI(page, 72, ImageType.RGB);
                byte[] imageInByte = bufferedImageToByteArray(bufferedImage, "png");
                int slideNumber = page + 1;
                String filename = uniqueSlideFilename(fileNameWithOutExt, attachmentVideoUnit.getId(), slideNumber);
                MultipartFile slideFile = FileUtil.convertByteArrayToMultipart(filename, ".png", imageInByte);
                var path = FilePathConverter.getAttachmentVideoUnitFileSystemPath().resolve(attachmentVideoUnit.getId().toString()).resolve("slide")
                        .resolve(String.valueOf(slideNumber)).resolve(filename);
                Path savePath = FileUtil.saveFile(slideFile, path);
                operation.recordCreatedFile(savePath);

                Slide slideEntity = new Slide();
                slideEntity.setSlideImagePath(savePath.getFileName().toString());
                slideEntity.setSlideNumber(slideNumber);
                slideEntity.setAttachmentVideoUnit(attachmentVideoUnit);
                operation.save(slideEntity);
            }

            markSupersededSlides(operation, supersededSlides);
            stampRevisionOnCompletedDeck(attachmentVideoUnit, operation.savedCurrentSlideIds);
        }
        catch (IOException e) {
            operation.compensate();
            log.error("Error while splitting AttachmentVideoUnit {} into single slides", attachmentVideoUnit.getId(), e);
            throw new InternalServerErrorException("Could not split AttachmentVideoUnit into single slides: " + e.getMessage());
        }
        catch (Throwable t) {
            operation.compensate();
            throw t;
        }
        // Outside the guarded region on purpose. succeed() discards the images this operation replaced, so a throw
        // from inside it must not reach compensate(): that would delete the replacements too and restore rows pointing
        // at originals which are already gone, losing both copies of every slide.
        operation.succeed();
    }

    /**
     * Splits an AttachmentVideoUnit file into single slides and saves them as PNG files or updates existing slides.
     *
     * @param attachmentVideoUnit The attachmentVideoUnit to which the slides belong.
     * @param document            The PDF document that is already loaded.
     * @param pdfFilename         The name of the PDF file.
     * @param hiddenPages         The hidden pages information.
     * @param pageOrder           The order of pages in the PDF.
     */
    public void splitAttachmentVideoUnitIntoSingleSlides(PDDocument document, AttachmentVideoUnit attachmentVideoUnit, String pdfFilename, List<HiddenPageInfoDTO> hiddenPages,
            List<SlideOrderDTO> pageOrder) {
        splitIntoSingleSlides(document, attachmentVideoUnit, pdfFilename, hiddenPages, pageOrder);
    }

    /**
     * Writes the slide images and rows for the given page order.
     *
     * @param attachmentVideoUnit The attachmentVideoUnit to which the slides belong.
     * @param document            The PDF document that is already loaded.
     * @param pdfFilename         The name of the PDF file.
     * @param hiddenPages         The hidden pages information.
     * @param pageOrder           The order of pages in the PDF.
     */
    private void splitIntoSingleSlides(PDDocument document, AttachmentVideoUnit attachmentVideoUnit, String pdfFilename, List<HiddenPageInfoDTO> hiddenPages,
            List<SlideOrderDTO> pageOrder) {
        log.debug("Processing slides for Attachment Video Unit with hidden pages {}", attachmentVideoUnit.getAttachment().getName());
        SlideOperation operation = new SlideOperation();
        try {
            // Create a map of hiddenPages for easier lookup
            Map<String, HiddenPageInfoDTO> hiddenPagesMap = hiddenPages != null ? hiddenPages.stream().collect(Collectors.toMap(HiddenPageInfoDTO::slideId, dto -> dto)) : Map.of();

            // Retrieve existing slides. The second read is the restore point: the instances below are mutated in
            // place, so the undo log needs copies of its own rather than the same objects.
            List<Slide> existingSlides = slideRepository.findAllByAttachmentVideoUnitId(attachmentVideoUnit.getId());
            operation.recordRestorePoint(slideRepository.findAllByAttachmentVideoUnitId(attachmentVideoUnit.getId()));
            Map<String, Slide> existingSlidesMap = existingSlides.stream().collect(Collectors.toMap(slide -> String.valueOf(slide.getId()), slide -> slide));

            // Initialize PDF renderer and filename
            PDFRenderer pdfRenderer = new PDFRenderer(document);
            String fileNameWithOutExt = FilenameUtils.removeExtension(pdfFilename);

            // Process each slide in the page order
            if (pageOrder != null) {
                for (SlideOrderDTO page : pageOrder) {
                    processSlide(operation, page, attachmentVideoUnit, existingSlidesMap, hiddenPagesMap, pdfRenderer, fileNameWithOutExt, document.getNumberOfPages());
                }
            }

            // Clean up slides that are no longer in the page order
            cleanupRemovedSlides(operation, pageOrder, existingSlides);
            stampRevisionOnCompletedDeck(attachmentVideoUnit, operation.savedCurrentSlideIds);
        }
        catch (IOException e) {
            operation.compensate();
            log.error("Error while splitting AttachmentVideoUnit {} into single slides", attachmentVideoUnit.getId(), e);
            throw new InternalServerErrorException("Could not split AttachmentVideoUnit into single slides: " + e.getMessage());
        }
        catch (Throwable t) {
            operation.compensate();
            throw t;
        }
        // Outside the guarded region: see the note on the overload above.
        operation.succeed();
    }

    /**
     * Records on the current slides this split saved that the deck now belongs to the attachment's stored file. Slides the split did not save keep their previous revision,
     * so a slide left over from an earlier deck never counts as part of this one. It runs as the last step of a split, inside the guarded region: while the
     * split is still saving slides, some of them carry the previous revision or none, so regeneration and the student downloads treat the deck as not matching the file and
     * stay closed, instead of seeing a deck in which a hidden page is not saved yet. A split job only runs while the attachment still has the file revision it was scheduled
     * for, so this is the revision the slides were made from. If the split fails, compensation restores the previous slides with their previous revision.
     */
    private void stampRevisionOnCompletedDeck(AttachmentVideoUnit attachmentVideoUnit, Set<Long> savedCurrentSlideIds) {
        if (savedCurrentSlideIds.isEmpty()) {
            return;
        }
        var attachment = attachmentVideoUnit.getAttachment();
        slideRepository.stampRevisionOnCurrentSlides(attachmentVideoUnit.getId(), savedCurrentSlideIds, attachment.getVersion(), attachment.getSha256Hash());
    }

    /**
     * Process a single slide in the page order.
     */
    private void processSlide(SlideOperation operation, SlideOrderDTO page, AttachmentVideoUnit attachmentVideoUnit, Map<String, Slide> existingSlidesMap,
            Map<String, HiddenPageInfoDTO> hiddenPagesMap, PDFRenderer pdfRenderer, String fileNameWithOutExt, int totalPages) throws IOException {
        String slideId = page.slideId();
        int order = page.order();

        Slide slideEntity;
        boolean isNewSlide = false;

        // Determine if this is a new slide or an existing one
        if (slideId.startsWith("temp_") || !existingSlidesMap.containsKey(slideId)) {
            isNewSlide = true;
            slideEntity = new Slide();
            slideEntity.setAttachmentVideoUnit(attachmentVideoUnit);
        }
        else {
            slideEntity = existingSlidesMap.get(slideId);
        }

        // The slide image is stored in a directory named by the slide's number, so the number the slide had while that image was written is needed to find it again. Read it
        // before the new order overwrites it.
        int numberTheImageWasWrittenUnder = slideEntity.getSlideNumber();
        slideEntity.setSlideNumber(order);
        ZonedDateTime previousHiddenValue = updateSlideHiddenStatus(slideEntity, hiddenPagesMap, slideId);

        if (isNewSlide) {
            createNewSlideImage(operation, slideEntity, pdfRenderer, fileNameWithOutExt, attachmentVideoUnit, order, totalPages);
        }
        else {
            updateExistingSlideImage(operation, slideEntity, fileNameWithOutExt, attachmentVideoUnit, order, numberTheImageWasWrittenUnder);
        }

        // Save slide and schedule unhiding if needed
        Slide savedSlide = operation.save(slideEntity);
        scheduleUnhideIfNeeded(operation, savedSlide, previousHiddenValue, slideEntity.getHidden());
    }

    /**
     * Update the hidden status and associated exercise for a slide.
     *
     * @return The previous hidden value
     */
    private ZonedDateTime updateSlideHiddenStatus(Slide slideEntity, Map<String, HiddenPageInfoDTO> hiddenPagesMap, String slideId) {
        ZonedDateTime previousHiddenValue = slideEntity.getHidden();
        HiddenPageInfoDTO hiddenPageInfo = hiddenPagesMap.get(slideId);

        if (hiddenPageInfo != null) {
            slideEntity.setHidden(hiddenPageInfo.date());

            if (hiddenPageInfo.hasExercise()) {
                Optional<Exercise> exercise = exerciseRepository.findById(hiddenPageInfo.exerciseId());
                exercise.ifPresent(slideEntity::setExercise);
            }
            else {
                slideEntity.setExercise(null);
            }
        }
        else {
            slideEntity.setHidden(null);
            slideEntity.setExercise(null);
        }

        return previousHiddenValue;
    }

    /**
     * Create image for a new slide.
     */
    private void createNewSlideImage(SlideOperation operation, Slide slideEntity, PDFRenderer pdfRenderer, String fileNameWithOutExt, AttachmentVideoUnit attachmentVideoUnit,
            int order, int totalPages) throws IOException {
        int pdfPageIndex = order - 1;
        if (pdfPageIndex >= 0 && pdfPageIndex < totalPages) {
            BufferedImage bufferedImage = pdfRenderer.renderImageWithDPI(pdfPageIndex, 72, ImageType.RGB);
            byte[] imageInByte = bufferedImageToByteArray(bufferedImage, "png");
            String filename = uniqueSlideFilename(fileNameWithOutExt, attachmentVideoUnit.getId(), order);
            MultipartFile slideFile = FileUtil.convertByteArrayToMultipart(filename, ".png", imageInByte);
            Path savePath = FileUtil.saveFile(slideFile, FilePathConverter.getAttachmentVideoUnitFileSystemPath().resolve(attachmentVideoUnit.getId().toString()).resolve("slide")
                    .resolve(String.valueOf(order)).resolve(filename));
            operation.recordCreatedFile(savePath);

            slideEntity.setSlideImagePath(savePath.getFileName().toString());
        }
    }

    /**
     * Update image for an existing slide.
     *
     * @param operation                     the running operation, which records the file written and the one it supersedes so a failure can be undone
     * @param slideEntity                   the slide being renumbered
     * @param fileNameWithOutExt            the name of the document the slide belongs to, without its extension
     * @param attachmentVideoUnit           the attachment video unit the slide belongs to
     * @param order                         the number the slide is being given
     * @param numberTheImageWasWrittenUnder the number the slide had while its current image was written, which names the directory that image is in
     */
    private void updateExistingSlideImage(SlideOperation operation, Slide slideEntity, String fileNameWithOutExt, AttachmentVideoUnit attachmentVideoUnit, int order,
            int numberTheImageWasWrittenUnder) {
        String oldPath = slideEntity.getSlideImagePath();
        if (oldPath != null && !oldPath.isEmpty()) {
            Path originalPath = new FileSystemLocation.Slide(attachmentVideoUnit.getId(), numberTheImageWasWrittenUnder, oldPath).path();
            String newFilename = uniqueSlideFilename(fileNameWithOutExt, attachmentVideoUnit.getId(), order);

            try {
                File existingFile = originalPath.toFile();
                if (existingFile.exists()) {
                    BufferedImage image = ImageIO.read(existingFile);
                    byte[] imageInByte = bufferedImageToByteArray(image, "png");

                    MultipartFile slideFile = FileUtil.convertByteArrayToMultipart(newFilename, ".png", imageInByte);
                    Path savePath = FileUtil.saveFile(slideFile, FilePathConverter.getAttachmentVideoUnitFileSystemPath().resolve(attachmentVideoUnit.getId().toString())
                            .resolve("slide").resolve(String.valueOf(order)).resolve(newFilename));
                    // The new image is removed again if this operation fails; the original is removed only once it
                    // has succeeded, so a failure leaves the slide pointing at a file that still exists.
                    operation.recordCreatedFile(savePath);
                    operation.recordSupersededFile(originalPath);

                    slideEntity.setSlideImagePath(savePath.getFileName().toString());
                }
                else {
                    log.warn("Could not find existing slide file at path: {}", originalPath);
                    throw new InternalServerErrorException("Could not find existing slide file at path: " + originalPath);
                }
            }
            catch (IOException e) {
                log.error("Failed to update slide image for reordering", e);
                throw new InternalServerErrorException("Failed to update slide image for reordering: " + e.getMessage());
            }
        }
    }

    /**
     * Schedule unhiding for a slide if the hidden date has changed.
     */
    private void scheduleUnhideIfNeeded(SlideOperation operation, Slide savedSlide, ZonedDateTime previousHiddenValue, ZonedDateTime newHiddenValue) {
        if (!Objects.equals(previousHiddenValue, newHiddenValue)) {
            operation.afterSuccess(() -> {
                slideUnhideService.handleSlideHiddenUpdate(savedSlide);
                log.debug("Scheduled unhiding for slide ID {} at time {}", savedSlide.getId(), newHiddenValue);
            });
        }
    }

    /**
     * Mark the slides that belonged to the previous version of the file, so that a re-upload replaces the deck
     * rather than adding a second copy of it.
     * <p>
     * Marked rather than deleted: the row may still be wanted, and the image files are left alone because these rows
     * still point at them. The slides keep their unit, so they stay inside its lifetime and go when it goes; every
     * query that lists a unit's slides leaves the superseded ones out.
     *
     * @param operation        the undo log of the operation writing the new slides
     * @param supersededSlides the slides the unit carried before this operation, read before anything was written
     */
    private void markSupersededSlides(SlideOperation operation, List<Slide> supersededSlides) {
        if (supersededSlides.isEmpty()) {
            return;
        }
        for (Slide slide : supersededSlides) {
            slide.setSuperseded(true);
            operation.save(slide);
        }
        log.debug("Marked {} slides belonging to the previous version of the file as superseded", supersededSlides.size());
    }

    /**
     * Marks the slides an instructor dropped from the page order, instead of deleting them. They keep their unit, so
     * they remain part of it and are left out of every query that lists it.
     */
    private void cleanupRemovedSlides(SlideOperation operation, List<SlideOrderDTO> pageOrderList, List<Slide> existingSlides) {
        if (pageOrderList == null || pageOrderList.isEmpty()) {
            return;
        }

        // Also when the page order holds only new pages: then every existing slide was removed from the deck, for example after the instructor replaced all pages.
        Set<String> slideIdsInPageOrder = pageOrderList.stream().map(SlideOrderDTO::slideId).filter(id -> !id.startsWith("temp_")).collect(Collectors.toSet());
        List<Slide> slidesToSupersede = existingSlides.stream().filter(slide -> !slideIdsInPageOrder.contains(String.valueOf(slide.getId()))).toList();

        if (!slidesToSupersede.isEmpty()) {
            for (Slide slide : slidesToSupersede) {
                slide.setSuperseded(true);
                // Through the operation like every other write here. These rows already exist, so nothing is
                // recorded as created and the restore point already covers them; routing it here keeps that true
                // if this ever starts writing a row of its own.
                operation.save(slide);
            }
            log.debug("Marked {} slides that are no longer in the page order as superseded", slidesToSupersede.size());
        }
    }

    /**
     * Converts BufferedImage to byte[]
     *
     * @param bufferedImage the image to convert
     * @param format        the format of the image (e.g. png)
     */
    private byte[] bufferedImageToByteArray(BufferedImage bufferedImage, String format) throws IOException {
        try (ByteArrayOutputStream outputStream = new ByteArrayOutputStream()) {
            ImageIO.write(bufferedImage, format, outputStream);
            return outputStream.toByteArray();
        }
    }

    /**
     * Undo log for one slide operation, replacing the transaction that used to cover it.
     * <p>
     * Slide images live on disk and slide rows live in the database, so no single transaction ever covered both: the
     * previous code registered transaction synchronizations to delete files on rollback and after commit. With the
     * boundary gone those callbacks would silently do nothing, which is the worst possible failure here — orphaned
     * image files and half-written slide sets, with nothing logged.
     * <p>
     * So the compensation is explicit instead. Callers record what they create as they go; on success the superseded
     * originals are removed, and on failure everything this operation created is removed again, rows included.
     */
    private final class SlideOperation {

        private final List<Path> createdFiles = new ArrayList<>();

        private final List<Path> supersededFiles = new ArrayList<>();

        private final List<Long> createdSlideIds = new ArrayList<>();

        /** The current slides this operation saved: the deck it produces. */
        private final Set<Long> savedCurrentSlideIds = new LinkedHashSet<>();

        private final List<Slide> restorePoint = new ArrayList<>();

        private final List<Runnable> onSuccess = new ArrayList<>();

        /** A file this operation wrote, to be removed again if the operation fails. */
        private void recordCreatedFile(Path path) {
            createdFiles.add(path);
        }

        /** A file this operation replaced, to be removed once the operation has succeeded. */
        private void recordSupersededFile(Path path) {
            supersededFiles.add(path);
        }

        /**
         * Persist a slide, remembering a newly created one so a later failure can remove it again. Without this the
         * rows written before a failure would survive, and re-running the split would duplicate them.
         */
        private Slide save(Slide slide) {
            boolean isNew = slide.getId() == null;
            Slide saved = slideRepository.save(slide);
            if (isNew) {
                createdSlideIds.add(saved.getId());
            }
            if (saved.isSuperseded()) {
                savedCurrentSlideIds.remove(saved.getId());
            }
            else {
                savedCurrentSlideIds.add(saved.getId());
            }
            return saved;
        }

        /**
         * Remember the state of the slides that already exist, so a failure can put them back.
         * <p>
         * Deleting the rows this operation created is not enough on its own: the operation also rewrites existing
         * slides, and a failure part-way through would otherwise leave the earlier ones pointing at a replacement
         * image while the later ones still point at the original. The caller must pass instances that it does not
         * then mutate, i.e. a separate read.
         *
         * @param existingSlides the untouched slides as they are in the database
         */
        private void recordRestorePoint(List<Slide> existingSlides) {
            restorePoint.addAll(existingSlides);
        }

        /** An action to run once the operation has succeeded, e.g. scheduling a slide to be unhidden. */
        private void afterSuccess(Runnable action) {
            onSuccess.add(action);
        }

        /**
         * Complete the operation: drop the images that were replaced, then run the deferred actions. Every repository
         * call has already committed by the time this runs, so this is the point the old afterCommit hook stood for.
         */
        private void succeed() {
            // Deferred actions first, each isolated. They reach the cluster messaging layer and the database, so one of
            // them failing during a rolling deploy is expected; it must not cost the others their turn, and it must not
            // abort the file cleanup below. Nothing here can be undone at this point anyway — the rows are committed.
            for (Runnable action : onSuccess) {
                try {
                    action.run();
                }
                catch (RuntimeException e) {
                    log.error("A deferred slide action failed after the slides were written; the slides themselves are intact", e);
                }
            }
            supersededFiles.forEach(SlideSplitterService.this::deleteFile);
        }

        /**
         * Roll the operation back as far as it can be rolled back. Failures here are logged and not rethrown: the
         * caller is already failing, and losing the original cause to a cleanup error would make the incident harder
         * to diagnose than the leftovers it is trying to remove.
         */
        private void compensate() {
            // Rows before files. If the row work fails once the files are already gone, the rows survive pointing at
            // nothing, which is the one leftover shape that is invisible in the database; the other way round leaves an
            // orphaned file, which is inert.
            boolean rowsUndone = true;
            try {
                if (!createdSlideIds.isEmpty()) {
                    slideRepository.deleteAllByIdInBatch(createdSlideIds);
                }
                if (!restorePoint.isEmpty()) {
                    slideRepository.saveAll(restorePoint);
                }
            }
            catch (RuntimeException e) {
                rowsUndone = false;
                log.error("Could not undo the slide rows written before the failure; {} created and {} pre-existing slides may now be inconsistent", createdSlideIds.size(),
                        restorePoint.size(), e);
            }
            if (rowsUndone) {
                createdFiles.forEach(SlideSplitterService.this::deleteFile);
            }
            else {
                // The rows are still there, so their images are still referenced. Deleting them anyway would produce
                // exactly the rows-pointing-at-nothing state the ordering above exists to avoid, and it is the shape
                // that is invisible in the database. Leaving the files costs disk and nothing else.
                log.error("Keeping the {} slide images written before the failure, because the rows referencing them could not be removed", createdFiles.size());
            }
        }
    }

    private void deleteFile(Path path) {
        try {
            Files.deleteIfExists(path);
        }
        catch (IOException e) {
            log.error("Could not delete slide image {}", path, e);
        }
    }

    private static String uniqueSlideFilename(String filenameWithoutExtension, long attachmentVideoUnitId, int slideNumber) {
        return filenameWithoutExtension + "_" + attachmentVideoUnitId + "_" + UUID.randomUUID().toString().substring(0, 8) + "_Slide_" + slideNumber + ".png";
    }
}
