package de.tum.cit.aet.artemis.hyperion.service;

import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.StringWriter;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;

import javax.imageio.ImageIO;

import org.apache.commons.codec.digest.DigestUtils;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.rendering.ImageType;
import org.apache.pdfbox.rendering.PDFRenderer;
import org.apache.pdfbox.text.PDFTextStripper;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Conditional;
import org.springframework.context.annotation.Lazy;
import org.springframework.stereotype.Service;

import de.tum.cit.aet.artemis.atlas.api.CompetencyRelationApi;
import de.tum.cit.aet.artemis.core.exception.ApiConditionNotPresentException;
import de.tum.cit.aet.artemis.core.util.FileSystemLocation;
import de.tum.cit.aet.artemis.hyperion.config.HyperionEnabled;
import de.tum.cit.aet.artemis.lecture.api.LectureRepositoryApi;
import de.tum.cit.aet.artemis.lecture.api.LectureTranscriptionsRepositoryApi;
import de.tum.cit.aet.artemis.lecture.api.LectureUnitApi;
import de.tum.cit.aet.artemis.lecture.domain.Attachment;
import de.tum.cit.aet.artemis.lecture.domain.AttachmentVideoUnit;
import de.tum.cit.aet.artemis.lecture.domain.Lecture;
import de.tum.cit.aet.artemis.lecture.domain.LectureTranscription;
import de.tum.cit.aet.artemis.lecture.domain.LectureTranscriptionSegment;
import de.tum.cit.aet.artemis.lecture.domain.LectureUnit;
import de.tum.cit.aet.artemis.lecture.domain.TextUnit;
import de.tum.cit.aet.artemis.lecture.domain.TranscriptionStatus;

/**
 * Supplies the lecture material that quiz question pool items are grounded in.
 * <p>
 * A lecture unit is groundable when it carries text this service can read: the content of a text unit, the text of an attachment
 * video unit's stored PDF, or that unit's transcript. {@link #numberedMaterial} returns that material with line IDs: the slides of a unit
 * with a readable PDF, otherwise its transcript; a PDF that cannot be read is logged. {@link #withTranscript} adds the transcript of a unit
 * with slides to the slide pages it explains, for courses that want it, and {@link #renderPage} renders a page of the slides as an image for
 * the model that describes its figure, for courses with visual analysis on. A prompt shows the lines within
 * {@code artemis.hyperion.quiz-pool.max-material-characters} ({@link #maxMaterialCharacters}). {@link #fingerprintOf} identifies the
 * material's version, mostly without reading the PDF, so a later build can tell whether it changed.
 */
@Service
@Lazy
@Conditional(HyperionEnabled.class)
public class HyperionQuizQuestionPoolMaterialService {

    private static final Logger log = LoggerFactory.getLogger(HyperionQuizQuestionPoolMaterialService.class);

    /** The fingerprint of a unit without material this service can read, and the attachment part of a unit without an attachment. */
    private static final String NO_MATERIAL = "none";

    /** The source part of the fingerprint of an attachment video unit without material. */
    private static final String NO_TRANSCRIPT = "none";

    /** The source part of the fingerprint of an attachment video unit whose stored PDF supplies the material. */
    private static final String OF_SLIDES = "slides";

    /** The source part of the fingerprint of an attachment video unit whose stored PDF no read could open yet, so its source is not known. */
    private static final String UNREAD = "unread";

    private static final String VIDEO_PREFIX = "video:";

    private final Optional<CompetencyRelationApi> competencyRelationApi;

    private final Optional<LectureUnitApi> lectureUnitApi;

    private final Optional<LectureTranscriptionsRepositoryApi> transcriptionsApi;

    private final Optional<LectureRepositoryApi> lectureRepositoryApi;

    private final int maxMaterialCharacters;

    /**
     * The resolution, in dots per inch, a slide page is rendered at for the model that describes its figure, the one its descriptions were
     * validated with: a PowerPoint slide of 13.3 by 7.5 inches becomes an image of about 1,330 by 750 pixels, a Beamer slide of 12.8 by 9.6
     * centimetres one of about 500 by 380 pixels.
     */
    static final float FIGURE_DPI = 100f;

    public HyperionQuizQuestionPoolMaterialService(Optional<CompetencyRelationApi> competencyRelationApi, Optional<LectureUnitApi> lectureUnitApi,
            Optional<LectureTranscriptionsRepositoryApi> transcriptionsApi, Optional<LectureRepositoryApi> lectureRepositoryApi,
            @Value("${artemis.hyperion.quiz-pool.max-material-characters:60000}") int maxMaterialCharacters) {
        this.competencyRelationApi = competencyRelationApi;
        this.lectureUnitApi = lectureUnitApi;
        this.transcriptionsApi = transcriptionsApi;
        this.lectureRepositoryApi = lectureRepositoryApi;
        if (maxMaterialCharacters < 1) {
            throw new IllegalArgumentException("artemis.hyperion.quiz-pool.max-material-characters must be at least 1, got " + maxMaterialCharacters);
        }
        this.maxMaterialCharacters = maxMaterialCharacters;
    }

    /**
     * Finds the groundable lecture units linked to each competency.
     *
     * @param competencyIds the competencies, in the order they appear in the result
     * @return the groundable units of each competency ordered by id; a competency without one is absent
     */
    public Map<Long, List<LectureUnit>> findGroundableUnits(Collection<Long> competencyIds) {
        Map<Long, Set<Long>> linkedUnitIds = findLinkedUnitIds(competencyIds);
        Map<Long, Set<Long>> unitIdsByCompetency = new LinkedHashMap<>();
        for (Long competencyId : competencyIds) {
            unitIdsByCompetency.put(competencyId, linkedUnitIds.getOrDefault(competencyId, Set.of()));
        }
        Map<Long, LectureUnit> units = findUnits(unitIdsByCompetency.values().stream().flatMap(Set::stream).collect(Collectors.toSet()));
        Map<Long, List<LectureUnit>> result = new LinkedHashMap<>();
        for (Map.Entry<Long, Set<Long>> entry : unitIdsByCompetency.entrySet()) {
            List<LectureUnit> groundable = entry.getValue().stream().sorted().map(units::get).filter(unit -> unit != null && isGroundable(unit)).toList();
            if (!groundable.isEmpty()) {
                result.put(entry.getKey(), groundable);
            }
        }
        return result;
    }

    /**
     * Lists the groundable lecture units of a course, whether a competency links them or not, in the order of the course: the lectures by their
     * start date, those without one last, then by id, and the units of a lecture in their order.
     *
     * @param courseId the course
     * @return the groundable units
     */
    public List<LectureUnit> findGroundableUnitsOfCourse(long courseId) {
        LectureRepositoryApi api = lectureRepositoryApi.orElseThrow(() -> new ApiConditionNotPresentException(LectureRepositoryApi.class, "artemis.lecture.enabled"));
        return api.findAllByCourseIdWithEagerLectureUnits(courseId).stream()
                .sorted(Comparator.comparing(Lecture::getStartDate, Comparator.nullsLast(Comparator.naturalOrder())).thenComparing(Lecture::getId))
                .flatMap(lecture -> lecture.getLectureUnits().stream()).filter(unit -> unit != null && isGroundable(unit)).toList();
    }

    /**
     * Finds the lecture units linked to each competency, groundable or not, without loading them.
     *
     * @param competencyIds the competencies
     * @return the ids of the units linked to each competency; a competency without links is absent
     */
    public Map<Long, Set<Long>> findLinkedUnitIds(Collection<Long> competencyIds) {
        if (competencyIds.isEmpty()) {
            return Map.of();
        }
        CompetencyRelationApi relationApi = competencyRelationApi.orElseThrow(() -> new ApiConditionNotPresentException(CompetencyRelationApi.class, "artemis.atlas.enabled"));
        return relationApi.findLectureUnitIdsPerCompetency(new HashSet<>(competencyIds));
    }

    /**
     * Loads lecture units with their lectures.
     *
     * @param ids the units to load
     * @return the units that exist, by id
     */
    public Map<Long, LectureUnit> findUnits(Collection<Long> ids) {
        if (ids.isEmpty()) {
            return Map.of();
        }
        LectureUnitApi api = lectureUnitApi.orElseThrow(() -> new ApiConditionNotPresentException(LectureUnitApi.class, "artemis.lecture.enabled"));
        Map<Long, LectureUnit> units = new HashMap<>();
        for (LectureUnit unit : api.findAllByIds(ids)) {
            units.put(unit.getId(), unit);
        }
        return units;
    }

    /**
     * Returns whether the unit carries material questions can be grounded in.
     *
     * @param unit the unit
     * @return {@code true} for a text unit with content and for an attachment video unit with a stored PDF or a transcript
     */
    public boolean isGroundable(LectureUnit unit) {
        if (unit instanceof TextUnit textUnit) {
            return textUnit.getContent() != null && !textUnit.getContent().isBlank();
        }
        if (unit instanceof AttachmentVideoUnit videoUnit) {
            return hasStoredPdf(videoUnit) || transcript(videoUnit).isPresent();
        }
        return false;
    }

    /**
     * The numbered material of a lecture unit as one read gave it, with the fingerprint of exactly the sources that read used, so that what a
     * build stores about the material can be fenced on the material it was made from.
     *
     * @param lines       the numbered lines, see {@link HyperionQuizQuestionPoolMaterial#numberSlides} and {@link HyperionQuizQuestionPoolMaterial#numberText}
     * @param fingerprint the fingerprint of the sources the lines were read from, in the form of {@link #fingerprintOf}
     */
    record NumberedMaterial(List<HyperionQuizQuestionPoolMaterial.MaterialLine> lines, String fingerprint) {
    }

    /**
     * Reads the unit's material once and numbers it: the content of a text unit; the slides of an attachment video unit, page by page, or its
     * transcript when it has no PDF or its PDF yields no text. The transcript is read once, for the lines and the fingerprint alike.
     *
     * @param unit the unit
     * @return the numbered lines, empty when the unit has no material this service can read, with the fingerprint of the sources read
     */
    public NumberedMaterial numberedMaterial(LectureUnit unit) {
        if (unit instanceof TextUnit textUnit) {
            return new NumberedMaterial(textUnit.getContent() == null ? List.of() : HyperionQuizQuestionPoolMaterial.numberText(textUnit.getContent()), textFingerprint(textUnit));
        }
        if (!(unit instanceof AttachmentVideoUnit videoUnit)) {
            return new NumberedMaterial(List.of(), NO_MATERIAL);
        }
        if (hasStoredPdf(videoUnit)) {
            List<HyperionQuizQuestionPoolMaterial.MaterialLine> slides = slideLines(videoUnit);
            if (!slides.isEmpty()) {
                return new NumberedMaterial(slides, videoFingerprint(videoUnit, OF_SLIDES));
            }
        }
        Optional<LectureTranscription> transcript = transcript(videoUnit);
        return new NumberedMaterial(transcript.map(transcription -> HyperionQuizQuestionPoolMaterial.numberText(transcriptText(transcription))).orElse(List.of()),
                videoFingerprint(videoUnit, transcript.map(HyperionQuizQuestionPoolMaterialService::transcriptHash).orElse(NO_TRANSCRIPT)));
    }

    /**
     * The slides of a unit's material as one read counted them, with the fingerprint of exactly the sources that read used, so that a count is
     * stored only for the material it was counted from.
     *
     * @param slides      the number of slides; 0 when the unit has no material this service can read
     * @param fingerprint the fingerprint of the sources the slides were counted from, in the form of {@link #fingerprintOf}
     */
    record SlideCount(int slides, String fingerprint) {
    }

    /**
     * Counts the slides the pool sizes a unit's questions by: the pages of its numbered material (see {@link #numberedMaterial}), that is the
     * slide pages of its PDF that hold text, the paragraphs of a text unit, or the paragraphs of the transcript of a unit without slides or whose
     * PDF cannot be read. Neither the lecturer's speech nor the descriptions of figures change the count.
     *
     * @param unit the unit
     * @return the number of slides with the fingerprint of the material they were counted from
     */
    public SlideCount slideCount(LectureUnit unit) {
        NumberedMaterial material = numberedMaterial(unit);
        return new SlideCount(HyperionQuizQuestionPoolMaterial.pageCount(material.lines()), material.fingerprint());
    }

    /**
     * Adds the lecturer's speech to the slides of an attachment video unit whose transcription is completed: about one line per minute of
     * speech, after the lines of the slide page it is most similar to, see {@link HyperionQuizQuestionPoolTranscript#attach}. A unit without
     * slides already has its transcript as its material and is left as it is. The fingerprint of the unit's material does not depend on it.
     *
     * @param unit          the unit
     * @param lines         the unit's numbered material, see {@link #numberedMaterial}
     * @param notAssessable why lines hold nothing to test, by line ID; only the other lines are compared with the speech
     * @return the lines with the speech attached, or the lines as they are when they are no slides or the unit has no completed transcription
     */
    public List<HyperionQuizQuestionPoolMaterial.MaterialLine> withTranscript(LectureUnit unit, List<HyperionQuizQuestionPoolMaterial.MaterialLine> lines,
            Map<String, String> notAssessable) {
        if (!(unit instanceof AttachmentVideoUnit videoUnit) || lines.isEmpty() || lines.getFirst().part() != HyperionQuizQuestionPoolMaterial.Part.SLIDES) {
            return lines;
        }
        return transcript(videoUnit).filter(transcription -> transcription.getTranscriptionStatus() == TranscriptionStatus.COMPLETED)
                .map(transcription -> HyperionQuizQuestionPoolTranscript.attach(lines, notAssessable, transcription.getSegments())).orElse(lines);
    }

    /**
     * Returns the most characters a prompt shows of a unit's numbered material.
     *
     * @return the budget of {@code artemis.hyperion.quiz-pool.max-material-characters}
     */
    public int maxMaterialCharacters() {
        return maxMaterialCharacters;
    }

    /**
     * Returns how many pages the stored PDF of an attachment video unit has.
     *
     * @param unit the unit
     * @return the number of pages
     * @throws IOException when the unit has no stored PDF or it cannot be read
     */
    public int pageCount(AttachmentVideoUnit unit) throws IOException {
        try (PDDocument document = Loader.loadPDF(storedPdf(unit).toFile())) {
            return document.getNumberOfPages();
        }
    }

    /**
     * Renders one page of the stored PDF of an attachment video unit as a JPEG image at {@link #FIGURE_DPI} dots per inch.
     *
     * @param unit the unit
     * @param page the page number, from 1
     * @return the image
     * @throws IOException when the unit has no stored PDF, it cannot be read or it has no such page
     */
    public byte[] renderPage(AttachmentVideoUnit unit, int page) throws IOException {
        return renderPdfPage(storedPdf(unit), page);
    }

    private static Path storedPdf(AttachmentVideoUnit unit) throws IOException {
        if (!hasStoredPdf(unit)) {
            throw new IOException("Lecture unit " + unit.getId() + " has no stored PDF");
        }
        Optional<Path> pdf = unit.getAttachment().fileLocation().map(FileSystemLocation::path);
        if (pdf.isEmpty()) {
            throw new IOException("The PDF of lecture unit " + unit.getId() + " has no file location");
        }
        return pdf.get();
    }

    /**
     * Renders one page of a PDF as a JPEG image at {@link #FIGURE_DPI} dots per inch.
     *
     * @param pdf  the PDF
     * @param page the page number, from 1
     * @return the image
     * @throws IOException when the PDF cannot be read or has no such page
     */
    static byte[] renderPdfPage(Path pdf, int page) throws IOException {
        try (PDDocument document = Loader.loadPDF(pdf.toFile())) {
            if (page < 1 || page > document.getNumberOfPages()) {
                throw new IOException(pdf.getFileName() + " has no page " + page);
            }
            BufferedImage image = new PDFRenderer(document).renderImageWithDPI(page - 1, FIGURE_DPI, ImageType.RGB);
            ByteArrayOutputStream jpeg = new ByteArrayOutputStream();
            if (!ImageIO.write(image, "jpeg", jpeg)) {
                throw new IOException("No JPEG writer is available");
            }
            return jpeg.toByteArray();
        }
    }

    private List<HyperionQuizQuestionPoolMaterial.MaterialLine> slideLines(AttachmentVideoUnit unit) {
        if (!hasStoredPdf(unit)) {
            return List.of();
        }
        return unit.getAttachment().fileLocation().map(location -> {
            try {
                return HyperionQuizQuestionPoolMaterial.numberSlides(readPdfPages(location.path()));
            }
            catch (IOException e) {
                log.warn("Cannot read the PDF of lecture unit [{}] for the quiz question pool", unit.getId(), e);
                return List.<HyperionQuizQuestionPoolMaterial.MaterialLine>of();
            }
        }).orElse(List.of());
    }

    private static boolean hasStoredPdf(AttachmentVideoUnit unit) {
        Attachment attachment = unit.getAttachment();
        return attachment != null && attachment.isStoredPdf();
    }

    private Optional<LectureTranscription> transcript(AttachmentVideoUnit unit) {
        if (unit.getId() == null) {
            return Optional.empty();
        }
        return transcriptionsApi.flatMap(api -> api.findByLectureUnit_Id(unit.getId()))
                .filter(transcription -> transcription.getSegments() != null && !transcription.getSegments().isEmpty());
    }

    private static String transcriptText(LectureTranscription transcription) {
        return transcription.getSegments().stream().map(LectureTranscriptionSegment::text).filter(text -> text != null && !text.isBlank()).collect(Collectors.joining("\n"));
    }

    /**
     * Fingerprints the unit's material: the hash of a text unit's content; for an attachment video unit the attachment's version, upload date
     * and link, and which source supplies the material: {@code slides} for a stored PDF that yields text, otherwise the hash of the transcript, or
     * {@code none} without one. Two builds that see the same fingerprint see the same material. Whether a PDF yields text is read from the PDF,
     * unless {@code recorded} says that the same attachment yielded text, which a PDF does not stop doing. While the PDF cannot be read, the
     * source recorded for the same attachment stays, so that a passing read failure does not count as a change of the material: a recorded
     * {@code slides} or {@code unread} fingerprint as it is, a recorded transcript fingerprint as the fingerprint of the current transcript, which
     * changes with it. An attachment for which no read confirmed a source yet gets {@code unread}; the first read that opens the PDF replaces it as
     * a change of the material.
     *
     * @param unit     the unit
     * @param recorded the fingerprint an earlier build recorded for the unit, or {@code null}
     * @return the fingerprint, at most 135 characters
     */
    public String fingerprintOf(LectureUnit unit, @Nullable String recorded) {
        if (!(unit instanceof AttachmentVideoUnit videoUnit)) {
            return unit instanceof TextUnit textUnit ? textFingerprint(textUnit) : NO_MATERIAL;
        }
        if (!hasStoredPdf(videoUnit)) {
            return videoFingerprint(videoUnit, transcriptPart(videoUnit));
        }
        String ofSlides = videoFingerprint(videoUnit, OF_SLIDES);
        if (ofSlides.equals(recorded)) {
            return ofSlides;
        }
        Optional<Boolean> yieldsText = yieldsText(videoUnit);
        if (yieldsText.isPresent()) {
            return Boolean.TRUE.equals(yieldsText.get()) ? ofSlides : videoFingerprint(videoUnit, transcriptPart(videoUnit));
        }
        String unread = videoFingerprint(videoUnit, UNREAD);
        if (recorded == null || recorded.equals(unread) || !recorded.startsWith(videoFingerprint(videoUnit, ""))) {
            // no read of this attachment confirmed its source; the transcript a build falls back to meanwhile has another fingerprint, so nothing
            // read from it is stored for the unit
            return unread;
        }
        // a recorded transcript fingerprint stays while the transcript does, and changes with it
        return videoFingerprint(videoUnit, transcriptPart(videoUnit));
    }

    /**
     * Returns whether a recorded fingerprint names the unit's current material in the form of an earlier version. Earlier versions hashed the
     * transcript, or wrote {@code none}, also for an attachment video unit whose PDF supplies the material, so a recorded fingerprint of the same
     * attachment describes unchanged material while that PDF yields text. A unit recorded so counts as unchanged and gets its fingerprint in the
     * current form. An {@code unread} fingerprint names no material, so it is no earlier form of any.
     *
     * @param recorded the recorded fingerprint
     * @param current  the fingerprint of the unit's current material, see {@link #fingerprintOf}
     * @return whether the recorded fingerprint names the current material in an earlier form
     */
    public boolean isEarlierFingerprint(String recorded, String current) {
        if (!current.startsWith(VIDEO_PREFIX) || !current.endsWith(":" + OF_SLIDES) || recorded.equals(current) || recorded.endsWith(":" + UNREAD)) {
            return false;
        }
        return recorded.startsWith(current.substring(0, current.length() - OF_SLIDES.length()));
    }

    private static String textFingerprint(TextUnit unit) {
        return "text:" + DigestUtils.sha256Hex(unit.getContent() == null ? "" : unit.getContent());
    }

    private static String videoFingerprint(AttachmentVideoUnit unit, String transcriptPart) {
        Attachment attachment = unit.getAttachment();
        String attachmentPart = attachment == null ? NO_MATERIAL
                : attachment.getVersion() + ":" + (attachment.getUploadDate() == null ? "" : attachment.getUploadDate().toInstant()) + ":" + attachment.getLink();
        return VIDEO_PREFIX + DigestUtils.sha256Hex(attachmentPart) + ":" + transcriptPart;
    }

    /** The hash of the unit's transcript, or {@link #NO_TRANSCRIPT} without one. */
    private String transcriptPart(AttachmentVideoUnit unit) {
        return transcript(unit).map(HyperionQuizQuestionPoolMaterialService::transcriptHash).orElse(NO_TRANSCRIPT);
    }

    private static String transcriptHash(LectureTranscription transcription) {
        return DigestUtils.sha256Hex(transcriptText(transcription));
    }

    /**
     * Reads whether the unit's stored PDF yields text.
     *
     * @return whether it yields a line of text, which a deck of scanned slides does not; empty when the PDF cannot be read
     */
    private Optional<Boolean> yieldsText(AttachmentVideoUnit unit) {
        try {
            Optional<Path> pdf = unit.getAttachment().fileLocation().map(FileSystemLocation::path);
            if (pdf.isEmpty()) {
                return Optional.empty();
            }
            return Optional.of(!HyperionQuizQuestionPoolMaterial.numberSlides(readPdfPages(pdf.get())).isEmpty());
        }
        catch (IOException | RuntimeException e) {
            log.warn("Cannot read the PDF of lecture unit [{}] to fingerprint its material for the quiz question pool: {}", unit.getId(), e.getMessage());
            return Optional.empty();
        }
    }

    /**
     * Reads the text of every page of a PDF in one pass over its pages: PDFBox walks all pages on every extraction, even of a single page, so
     * extracting page by page would walk them once per page. A page without content, which PDFBox skips, and a page without text keep their
     * places as an empty text, so that the pages of the lines are those of the PDF.
     *
     * @param file the PDF
     * @return the text of each page, in page order
     * @throws IOException when the file is no readable PDF
     */
    static List<String> readPdfPages(Path file) throws IOException {
        try (PDDocument document = Loader.loadPDF(file.toFile())) {
            PageTextStripper stripper = new PageTextStripper();
            stripper.writeText(document, stripper.text);
            stripper.keepPlacesUpTo(document.getNumberOfPages());
            return stripper.pages;
        }
    }

    /**
     * Extracts the text of a PDF page by page: PDFBox writes the text of each page with content into {@link #text} and then calls
     * {@link #endPage}, which takes it as the text of that page and empties the buffer for the next one.
     */
    private static final class PageTextStripper extends PDFTextStripper {

        private final List<String> pages = new ArrayList<>();

        private final StringWriter text = new StringWriter();

        @Override
        protected void endPage(PDPage page) throws IOException {
            super.endPage(page);
            keepPlacesUpTo(getCurrentPageNo() - 1);
            pages.add(text.toString());
            text.getBuffer().setLength(0);
        }

        /** Adds an empty text for every page up to the given one that PDFBox skipped since it has no content. */
        private void keepPlacesUpTo(int page) {
            while (pages.size() < page) {
                pages.add("");
            }
        }
    }
}
