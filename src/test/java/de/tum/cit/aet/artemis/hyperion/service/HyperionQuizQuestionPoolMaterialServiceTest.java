package de.tum.cit.aet.artemis.hyperion.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.tuple;
import static org.assertj.core.api.Assertions.within;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.Mockito.when;

import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

import javax.imageio.ImageIO;

import org.apache.commons.codec.digest.DigestUtils;
import org.apache.commons.io.FileUtils;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDPageContentStream;
import org.apache.pdfbox.pdmodel.font.PDType1Font;
import org.apache.pdfbox.pdmodel.font.Standard14Fonts;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.api.parallel.Isolated;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;

import de.tum.cit.aet.artemis.atlas.api.CompetencyRelationApi;
import de.tum.cit.aet.artemis.core.util.FilePathConverter;
import de.tum.cit.aet.artemis.hyperion.service.HyperionQuizQuestionPoolMaterial.MaterialLine;
import de.tum.cit.aet.artemis.hyperion.service.HyperionQuizQuestionPoolMaterialService.NumberedMaterial;
import de.tum.cit.aet.artemis.hyperion.service.HyperionQuizQuestionPoolMaterialService.SlideCount;
import de.tum.cit.aet.artemis.lecture.api.LectureRepositoryApi;
import de.tum.cit.aet.artemis.lecture.api.LectureTranscriptionsRepositoryApi;
import de.tum.cit.aet.artemis.lecture.api.LectureUnitApi;
import de.tum.cit.aet.artemis.lecture.domain.Attachment;
import de.tum.cit.aet.artemis.lecture.domain.AttachmentType;
import de.tum.cit.aet.artemis.lecture.domain.AttachmentVideoUnit;
import de.tum.cit.aet.artemis.lecture.domain.Lecture;
import de.tum.cit.aet.artemis.lecture.domain.LectureTranscription;
import de.tum.cit.aet.artemis.lecture.domain.LectureTranscriptionSegment;
import de.tum.cit.aet.artemis.lecture.domain.LectureUnit;
import de.tum.cit.aet.artemis.lecture.domain.OnlineUnit;
import de.tum.cit.aet.artemis.lecture.domain.TextUnit;
import de.tum.cit.aet.artemis.lecture.domain.TranscriptionStatus;

@Isolated("Repoints the process-wide upload root while other tests may read it")
class HyperionQuizQuestionPoolMaterialServiceTest {

    @Mock
    private CompetencyRelationApi competencyRelationApi;

    @Mock
    private LectureUnitApi lectureUnitApi;

    @Mock
    private LectureTranscriptionsRepositoryApi transcriptionsApi;

    @Mock
    private LectureRepositoryApi lectureRepositoryApi;

    @TempDir
    private Path uploadRoot;

    @Nullable
    private Path originalFileUploadPath;

    private HyperionQuizQuestionPoolMaterialService service;

    private AutoCloseable mocks;

    @BeforeEach
    void setup() {
        mocks = MockitoAnnotations.openMocks(this);
        service = new HyperionQuizQuestionPoolMaterialService(Optional.of(competencyRelationApi), Optional.of(lectureUnitApi), Optional.of(transcriptionsApi),
                Optional.of(lectureRepositoryApi), 60000);
        // the upload root is process-wide, and the integration test base sets it once per JVM: swap it for this test's and put it back after
        originalFileUploadPath = FilePathConverter.getFileUploadPath();
        FilePathConverter.setFileUploadPath(uploadRoot);
    }

    @AfterEach
    void tearDown() throws Exception {
        if (originalFileUploadPath != null) {
            FilePathConverter.setFileUploadPath(originalFileUploadPath);
        }
        mocks.close();
    }

    @Test
    void constructor_rejectsAnEmptyMaterialBudget() {
        assertThatThrownBy(() -> new HyperionQuizQuestionPoolMaterialService(Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(), 0))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("max-material-characters");
    }

    @Test
    void findGroundableUnits_keepsOnlyUnitsWithMaterialInIdOrderPerCompetency() {
        TextUnit withContent = textUnit(3L, "Arrays hold elements of one type.");
        TextUnit blank = textUnit(4L, " ");
        OnlineUnit online = new OnlineUnit();
        online.setId(5L);
        AttachmentVideoUnit videoOnly = new AttachmentVideoUnit();
        videoOnly.setId(6L);
        AttachmentVideoUnit withTranscript = new AttachmentVideoUnit();
        withTranscript.setId(1L);
        when(competencyRelationApi.findLectureUnitIdsPerCompetency(Set.of(9L, 8L, 7L))).thenReturn(Map.of(9L, Set.of(3L, 4L, 5L, 6L, 1L), 8L, Set.of(4L)));
        when(lectureUnitApi.findAllByIds(anyCollection())).thenReturn(List.of(withContent, blank, online, videoOnly, withTranscript));
        when(transcriptionsApi.findByLectureUnit_Id(6L)).thenReturn(Optional.empty());
        when(transcriptionsApi.findByLectureUnit_Id(1L)).thenReturn(Optional.of(transcription(withTranscript, "Welcome back.")));

        Map<Long, List<LectureUnit>> units = service.findGroundableUnits(List.of(9L, 8L, 7L));

        assertThat(units.keySet()).containsExactly(9L);
        assertThat(units.get(9L)).extracting(LectureUnit::getId).containsExactly(1L, 3L);
    }

    @Test
    void findGroundableUnitsOfCourse_keepsTheUnitsWithMaterialOfEveryLectureInCourseOrder() {
        Lecture later = lecture(2L, ZonedDateTime.now().plusDays(7), textUnit(21L, "Loops repeat their body."), textUnit(22L, " "));
        Lecture earlier = lecture(3L, ZonedDateTime.now(), textUnit(31L, "Arrays hold elements of one type."));
        Lecture undated = lecture(1L, null, textUnit(11L, "Recursion calls itself."), new OnlineUnit());
        when(lectureRepositoryApi.findAllByCourseIdWithEagerLectureUnits(5L)).thenReturn(Set.of(later, undated, earlier));

        assertThat(service.findGroundableUnitsOfCourse(5L)).extracting(LectureUnit::getId).containsExactly(31L, 21L, 11L);
    }

    @Test
    void findGroundableUnits_isEmptyWithoutCompetencies() {
        assertThat(service.findGroundableUnits(List.of())).isEmpty();
    }

    @Test
    void numberedMaterial_numbersATextUnitAndKeepsTheIndentationOfCode() {
        TextUnit unit = textUnit(1L, "Loops repeat a block.\n\n    for (int i = 0; i < 3; i++) {\n");

        NumberedMaterial material = service.numberedMaterial(unit);

        assertThat(material.lines()).extracting(MaterialLine::id, MaterialLine::text).containsExactly(tuple("l1", "Loops repeat a block."),
                tuple("l2", "    for (int i = 0; i < 3; i++) {"));
        assertThat(material.fingerprint()).isEqualTo(service.fingerprintOf(unit, null));
        assertThat(service.numberedMaterial(textUnit(2L, null)).lines()).isEmpty();
    }

    @Test
    void numberedMaterial_numbersTheTranscriptOfAVideoUnitWithoutPdf() {
        AttachmentVideoUnit unit = videoUnit(2L);
        Attachment attachment = new Attachment();
        attachment.setLink("https://example.org/slides.pdf");
        unit.setAttachment(attachment);
        when(transcriptionsApi.findByLectureUnit_Id(2L)).thenReturn(Optional.of(transcription(unit, "First sentence.", "Second sentence.")));

        NumberedMaterial material = service.numberedMaterial(unit);

        assertThat(service.isGroundable(unit)).isTrue();
        assertThat(material.lines()).extracting(MaterialLine::id, MaterialLine::text).containsExactly(tuple("l1", "First sentence."), tuple("l2", "Second sentence."));
        assertThat(material.fingerprint()).isEqualTo(service.fingerprintOf(unit, null));
    }

    @Test
    void numberedMaterial_isEmptyForAVideoUnitWithoutPdfOrTranscript() {
        AttachmentVideoUnit unit = videoUnit(2L);
        when(transcriptionsApi.findByLectureUnit_Id(2L)).thenReturn(Optional.empty());

        assertThat(service.isGroundable(unit)).isFalse();
        assertThat(service.numberedMaterial(unit).lines()).isEmpty();
        assertThat(service.numberedMaterial(unit).fingerprint()).isEqualTo(service.fingerprintOf(unit, null)).endsWith(":none");
        assertThat(service.numberedMaterial(new OnlineUnit())).isEqualTo(new NumberedMaterial(List.of(), "none"));
    }

    @Test
    void numberedMaterial_numbersTheSlidesOfAStoredPdfWithTheFingerprintOfTheSlides() throws IOException {
        AttachmentVideoUnit unit = storedPdfUnit(3L, "Weak duality bounds the primal.", "Strong duality closes the gap.");
        when(transcriptionsApi.findByLectureUnit_Id(3L)).thenReturn(Optional.of(transcription(unit, "Welcome back.")));

        NumberedMaterial material = service.numberedMaterial(unit);
        when(transcriptionsApi.findByLectureUnit_Id(3L)).thenReturn(Optional.of(transcription(unit, "Welcome back to the lecture.")));

        assertThat(material.lines()).extracting(MaterialLine::id, MaterialLine::text).containsExactly(tuple("p1.1", "Weak duality bounds the primal."),
                tuple("p2.1", "Strong duality closes the gap."));
        // the slides supply the material, so a new transcript leaves the fingerprint as it is
        assertThat(material.fingerprint()).endsWith(":slides").isEqualTo(service.fingerprintOf(unit, null)).isEqualTo(service.numberedMaterial(unit).fingerprint());
    }

    @Test
    void numberedMaterial_numbersTheTranscriptOfAStoredPdfWithoutTextWithTheFingerprintOfTheTranscript() throws IOException {
        AttachmentVideoUnit unit = storedPdfUnit(3L, "", "");
        when(transcriptionsApi.findByLectureUnit_Id(3L)).thenReturn(Optional.empty());
        NumberedMaterial withoutTranscript = service.numberedMaterial(unit);
        when(transcriptionsApi.findByLectureUnit_Id(3L)).thenReturn(Optional.of(transcription(unit, "Welcome back.")));

        NumberedMaterial withTranscript = service.numberedMaterial(unit);

        assertThat(withoutTranscript.lines()).isEmpty();
        assertThat(withoutTranscript.fingerprint()).endsWith(":none");
        assertThat(withTranscript.lines()).extracting(MaterialLine::text).containsExactly("Welcome back.");
        // a deck of scanned slides that gains a transcript has new material
        assertThat(withTranscript.fingerprint()).isEqualTo(service.fingerprintOf(unit, withoutTranscript.fingerprint())).isNotEqualTo(withoutTranscript.fingerprint());
    }

    @Test
    void slideCount_countsTheParagraphsOfATextOrOfATranscriptAndNothingWithoutMaterial() {
        AttachmentVideoUnit transcribed = videoUnit(2L);
        when(transcriptionsApi.findByLectureUnit_Id(2L)).thenReturn(Optional.of(transcription(transcribed, "First sentence.", "Second sentence.")));
        AttachmentVideoUnit empty = videoUnit(3L);
        when(transcriptionsApi.findByLectureUnit_Id(3L)).thenReturn(Optional.empty());

        TextUnit text = textUnit(1L, "Loops repeat a block.\n\nA base case ends a recursion.\n\nA loop needs a condition.");
        assertThat(service.slideCount(text)).isEqualTo(new SlideCount(3, service.fingerprintOf(text, null)));
        assertThat(service.slideCount(transcribed).slides()).as("the speech of a unit without slides is one paragraph").isEqualTo(1);
        assertThat(service.slideCount(transcribed).fingerprint()).isEqualTo(service.fingerprintOf(transcribed, null));
        assertThat(service.slideCount(empty).slides()).isZero();
        assertThat(service.slideCount(new OnlineUnit())).isEqualTo(new SlideCount(0, "none"));
    }

    @Test
    void slideCount_givesTheFingerprintOfTheTranscriptItCountedWhenThePdfCannotBeRead() {
        AttachmentVideoUnit unit = unreadablePdfUnit(3L);
        when(transcriptionsApi.findByLectureUnit_Id(3L)).thenReturn(Optional.of(transcription(unit, "Welcome back.")));
        String ofSlides = "video:" + DigestUtils.sha256Hex(unit.getAttachment().getVersion() + "::" + unit.getAttachment().getLink()) + ":slides";

        SlideCount counted = service.slideCount(unit);

        // the count of the transcript the read fell back to is not that of the slides a record of the unit names
        assertThat(counted.slides()).isEqualTo(1);
        assertThat(counted.fingerprint()).isNotEqualTo(ofSlides).isEqualTo(service.numberedMaterial(unit).fingerprint());
    }

    @Test
    void withTranscript_attachesTheCompletedTranscriptOfAUnitWithSlidesToThePagesItExplains() {
        AttachmentVideoUnit unit = videoUnit(3L);
        List<MaterialLine> slides = HyperionQuizQuestionPoolMaterial.numberSlides(List.of("Stubs\nA stub returns canned answers", "Mocks\nA mock verifies interactions"));
        when(transcriptionsApi.findByLectureUnit_Id(3L)).thenReturn(
                Optional.of(completed(transcription(unit, List.of(new LectureTranscriptionSegment(0.0, 61.0, "A mock verifies the interactions of the code under test.", 1),
                        new LectureTranscriptionSegment(61.0, 125.0, "A stub only returns canned answers.", 1))))));

        assertThat(service.withTranscript(unit, slides, Map.of())).extracting(MaterialLine::id, MaterialLine::page, MaterialLine::text).containsExactly(tuple("p1.1", 1, "Stubs"),
                tuple("p1.2", 1, "A stub returns canned answers"), tuple("p1.t1", 1, "(spoken, minute 1) A stub only returns canned answers."), tuple("p2.1", 2, "Mocks"),
                tuple("p2.2", 2, "A mock verifies interactions"), tuple("p2.t1", 2, "(spoken, minute 0) A mock verifies the interactions of the code under test."));
    }

    @Test
    void withTranscript_leavesTheMaterialAsItIsWithoutACompletedTranscriptOrWithoutSlides() {
        AttachmentVideoUnit unit = videoUnit(3L);
        List<MaterialLine> slides = HyperionQuizQuestionPoolMaterial.numberSlides(List.of("Stubs\nA stub returns canned answers"));
        LectureTranscription pending = transcription(unit, "A stub only returns canned answers.");
        when(transcriptionsApi.findByLectureUnit_Id(3L)).thenReturn(Optional.of(pending));
        assertThat(service.withTranscript(unit, slides, Map.of())).isSameAs(slides);

        // a unit without slides already has its transcript as its material
        LectureTranscription done = completed(transcription(unit, "A stub only returns canned answers."));
        when(transcriptionsApi.findByLectureUnit_Id(3L)).thenReturn(Optional.of(done));
        List<MaterialLine> transcriptLines = HyperionQuizQuestionPoolMaterial.numberText("A stub only returns canned answers.");
        assertThat(service.withTranscript(unit, transcriptLines, Map.of())).isSameAs(transcriptLines);
        assertThat(service.withTranscript(unit, List.of(), Map.of())).isEmpty();

        when(transcriptionsApi.findByLectureUnit_Id(3L)).thenReturn(Optional.empty());
        assertThat(service.withTranscript(unit, slides, Map.of())).isSameAs(slides);
        assertThat(service.withTranscript(textUnit(4L, "Stubs return canned answers."), slides, Map.of())).isSameAs(slides);
    }

    @Test
    void maxMaterialCharacters_isTheConfiguredBudget() {
        assertThat(new HyperionQuizQuestionPoolMaterialService(Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(), 5).maxMaterialCharacters()).isEqualTo(5);
    }

    @Test
    void readPdfPages_readsTheTextOfEveryPageInOrder(@TempDir Path directory) throws IOException {
        Path file = twoPagePdf(directory);

        List<String> pages = HyperionQuizQuestionPoolMaterialService.readPdfPages(file);

        assertThat(pages).hasSize(2);
        assertThat(pages.getFirst()).contains("Weak duality bounds the primal.").doesNotContain("Strong duality");
        assertThat(pages.get(1)).contains("Strong duality closes the gap.");
    }

    @Test
    void readPdfPages_keepsThePlaceOfEveryPageWithoutContent(@TempDir Path directory) throws IOException {
        Path file = directory.resolve("slides.pdf");
        try (PDDocument document = new PDDocument()) {
            document.addPage(new PDPage());
            addPage(document, "Weak duality bounds the primal.");
            document.addPage(new PDPage());
            document.addPage(new PDPage());
            addPage(document, "Strong duality closes the gap.");
            document.addPage(new PDPage());
            document.save(file.toFile());
        }

        List<String> pages = HyperionQuizQuestionPoolMaterialService.readPdfPages(file);

        // pages without content before, between and after the pages with text keep their places, so the pages of the lines stay those of the PDF
        assertThat(pages).hasSize(6);
        assertThat(pages.get(1)).contains("Weak duality bounds the primal.");
        assertThat(pages.get(4)).contains("Strong duality closes the gap.");
        assertThat(List.of(pages.get(0), pages.get(2), pages.get(3), pages.get(5))).allMatch(String::isBlank);
    }

    @Test
    void readPdfPages_failsOnAFileThatIsNotAPdf(@TempDir Path directory) throws IOException {
        Path file = directory.resolve("slides.pdf");
        FileUtils.writeStringToFile(file.toFile(), "not a pdf", StandardCharsets.UTF_8);

        assertThatThrownBy(() -> HyperionQuizQuestionPoolMaterialService.readPdfPages(file)).isInstanceOf(IOException.class);
    }

    @Test
    void renderPdfPage_rendersOnePageAsAJpegAtTheFigureResolution(@TempDir Path directory) throws IOException {
        Path file = twoPagePdf(directory);

        byte[] jpeg = HyperionQuizQuestionPoolMaterialService.renderPdfPage(file, 2);

        BufferedImage image = ImageIO.read(new ByteArrayInputStream(jpeg));
        // a US letter page of 8.5 by 11 inches, give or take the pixel that rounding down the scaled size may cost
        assertThat(image.getWidth()).isCloseTo(Math.round(8.5f * HyperionQuizQuestionPoolMaterialService.FIGURE_DPI), within(1));
        assertThat(image.getHeight()).isCloseTo(Math.round(11f * HyperionQuizQuestionPoolMaterialService.FIGURE_DPI), within(1));
        assertThat(jpeg).startsWith((byte) 0xFF, (byte) 0xD8);
        assertThatThrownBy(() -> HyperionQuizQuestionPoolMaterialService.renderPdfPage(file, 3)).isInstanceOf(IOException.class).hasMessageContaining("no page 3");
        assertThatThrownBy(() -> HyperionQuizQuestionPoolMaterialService.renderPdfPage(file, 0)).isInstanceOf(IOException.class);
    }

    @Test
    void pageCountAndRenderPage_failForAUnitWithoutAStoredPdf() {
        AttachmentVideoUnit unit = videoUnit(2L);

        assertThatThrownBy(() -> service.pageCount(unit)).isInstanceOf(IOException.class).hasMessageContaining("no stored PDF");
        assertThatThrownBy(() -> service.renderPage(unit, 1)).isInstanceOf(IOException.class).hasMessageContaining("no stored PDF");
    }

    @Test
    void fingerprintOf_changesWithTheContentOfATextUnit() {
        assertThat(service.fingerprintOf(textUnit(1L, "Loops repeat a block."), null)).isEqualTo(service.fingerprintOf(textUnit(2L, "Loops repeat a block."), null));
        assertThat(service.fingerprintOf(textUnit(1L, "Loops repeat a block."), null)).isNotEqualTo(service.fingerprintOf(textUnit(1L, "Loops repeat a block!"), null));
        assertThat(service.fingerprintOf(textUnit(1L, null), null)).startsWith("text:").hasSize(69);
    }

    @Test
    void fingerprintOf_changesWithTheAttachmentVersionAndTheTranscriptOfAVideoUnit() {
        AttachmentVideoUnit unit = new AttachmentVideoUnit();
        unit.setId(2L);
        Attachment attachment = new Attachment();
        attachment.setLink("slides.pdf");
        attachment.setVersion(1);
        unit.setAttachment(attachment);
        when(transcriptionsApi.findByLectureUnit_Id(2L)).thenReturn(Optional.empty());
        String first = service.fingerprintOf(unit, null);

        attachment.setVersion(2);
        String afterNewVersion = service.fingerprintOf(unit, null);
        when(transcriptionsApi.findByLectureUnit_Id(2L)).thenReturn(Optional.of(transcription(unit, "Welcome back.")));
        String afterTranscript = service.fingerprintOf(unit, null);

        assertThat(first).startsWith("video:").isNotEqualTo(afterNewVersion);
        assertThat(afterTranscript).isNotEqualTo(afterNewVersion);
        assertThat(service.fingerprintOf(new OnlineUnit(), null)).isEqualTo("none");
    }

    @Test
    void fingerprintOf_ignoresTheTranscriptOfAVideoUnitWhoseStoredPdfYieldsText() throws IOException {
        AttachmentVideoUnit unit = storedPdfUnit(3L, "Weak duality bounds the primal.");
        when(transcriptionsApi.findByLectureUnit_Id(3L)).thenReturn(Optional.empty());
        String withoutTranscript = service.fingerprintOf(unit, null);

        when(transcriptionsApi.findByLectureUnit_Id(3L)).thenReturn(Optional.of(transcription(unit, "Welcome back.")));

        assertThat(unit.getAttachment().isStoredPdf()).isTrue();
        assertThat(withoutTranscript).endsWith(":slides");
        assertThat(service.fingerprintOf(unit, null)).isEqualTo(withoutTranscript);
        assertThat(service.fingerprintOf(unit, withoutTranscript)).isEqualTo(withoutTranscript);
    }

    @Test
    void fingerprintOf_keepsTheSourceRecordedForTheSameAttachmentWhileItsPdfCannotBeRead() {
        AttachmentVideoUnit unit = unreadablePdfUnit(3L);
        when(transcriptionsApi.findByLectureUnit_Id(3L)).thenReturn(Optional.of(transcription(unit, "Welcome back.")));
        String unread = service.fingerprintOf(unit, null);
        String attachmentPart = unread.substring(0, unread.lastIndexOf(':') + 1);
        String ofSlides = attachmentPart + "slides";
        String ofTranscript = service.numberedMaterial(unit).fingerprint();

        // no read confirmed the source of this attachment; the transcript a build falls back to meanwhile is other material, so nothing read from it is stored
        assertThat(unread).endsWith(":unread");
        assertThat(ofTranscript).isNotEqualTo(unread).startsWith(attachmentPart);
        assertThat(service.fingerprintOf(unit, unread)).isEqualTo(unread);
        assertThat(service.fingerprintOf(unit, ofSlides)).isEqualTo(ofSlides);
        assertThat(service.fingerprintOf(unit, ofTranscript)).isEqualTo(ofTranscript);
        assertThat(service.fingerprintOf(unit, attachmentPart + "none")).isEqualTo(ofTranscript);
        // a recorded transcript fingerprint follows the transcript, so a new transcript is new material also while the PDF cannot be read
        when(transcriptionsApi.findByLectureUnit_Id(3L)).thenReturn(Optional.of(transcription(unit, "Welcome back to the lecture.")));
        assertThat(service.fingerprintOf(unit, ofTranscript)).isNotEqualTo(ofTranscript).isEqualTo(service.numberedMaterial(unit).fingerprint());
        assertThat(service.fingerprintOf(unit, ofSlides)).isEqualTo(ofSlides);
        // a fingerprint recorded for an earlier version of the attachment does not stay
        unit.getAttachment().setVersion(2);
        assertThat(service.fingerprintOf(unit, ofSlides)).isNotEqualTo(ofSlides).isEqualTo(service.fingerprintOf(unit, null)).endsWith(":unread");
    }

    @Test
    void fingerprintOf_movesAnUnreadDeckToItsTranscriptOnceItReadsWithoutTextAndFollowsLaterTranscriptEdits() throws IOException {
        AttachmentVideoUnit unit = unreadablePdfUnit(3L);
        when(transcriptionsApi.findByLectureUnit_Id(3L)).thenReturn(Optional.of(transcription(unit, "Welcome back.")));
        String unread = service.fingerprintOf(unit, null);

        // the PDF can be read again and holds scanned slides without text
        writePdf(unit, "", "");
        String ofTranscript = service.fingerprintOf(unit, unread);

        assertThat(ofTranscript).isNotEqualTo(unread).isEqualTo(service.numberedMaterial(unit).fingerprint());
        // the unread fingerprint names no material, so the move counts as a change, which replaces what was generated from the fallback
        assertThat(service.isEarlierFingerprint(unread, ofTranscript)).isFalse();
        when(transcriptionsApi.findByLectureUnit_Id(3L)).thenReturn(Optional.of(transcription(unit, "Welcome back to the lecture.")));
        assertThat(service.fingerprintOf(unit, ofTranscript)).isNotEqualTo(ofTranscript).isEqualTo(service.numberedMaterial(unit).fingerprint());
    }

    @Test
    void fingerprintOf_movesAnUnreadDeckToItsSlidesOnceItReadsWithTextAsAChangeOfTheMaterial() throws IOException {
        AttachmentVideoUnit unit = unreadablePdfUnit(3L);
        when(transcriptionsApi.findByLectureUnit_Id(3L)).thenReturn(Optional.of(transcription(unit, "Welcome back.")));
        String unread = service.fingerprintOf(unit, null);

        writePdf(unit, "Weak duality bounds the primal.");
        String ofSlides = service.fingerprintOf(unit, unread);

        assertThat(ofSlides).endsWith(":slides").isEqualTo(service.numberedMaterial(unit).fingerprint());
        assertThat(service.isEarlierFingerprint(unread, ofSlides)).isFalse();
    }

    @Test
    void isEarlierFingerprint_recognisesTheFingerprintEarlierVersionsGaveTheSlidesOfAnUnchangedAttachment() throws IOException {
        AttachmentVideoUnit unit = storedPdfUnit(3L, "Weak duality bounds the primal.");
        when(transcriptionsApi.findByLectureUnit_Id(3L)).thenReturn(Optional.of(transcription(unit, "Welcome back.")));
        Attachment attachment = unit.getAttachment();
        // the forms earlier versions stored: the attachment and the transcript, or none, also for a unit whose PDF supplies the material
        String attachmentHash = DigestUtils.sha256Hex(attachment.getVersion() + "::" + attachment.getLink());
        String earlier = "video:" + attachmentHash + ":" + DigestUtils.sha256Hex("Welcome back.");
        String current = service.fingerprintOf(unit, earlier);

        assertThat(current).isEqualTo("video:" + attachmentHash + ":slides");
        assertThat(service.isEarlierFingerprint(earlier, current)).isTrue();
        assertThat(service.isEarlierFingerprint("video:" + attachmentHash + ":none", current)).isTrue();
        assertThat(service.isEarlierFingerprint(current, current)).isFalse();

        // only the attachment version differs: a fingerprint of the earlier version names other material
        attachment.setVersion(2);
        assertThat(service.isEarlierFingerprint(earlier, service.fingerprintOf(unit, earlier))).isFalse();
        // the material of a unit whose transcript supplies it is never in an earlier form
        assertThat(service.isEarlierFingerprint("video:" + attachmentHash + ":none", "video:" + attachmentHash + ":" + DigestUtils.sha256Hex("Welcome back."))).isFalse();
        String ofText = service.fingerprintOf(textUnit(1L, "Loops repeat a block."), null);
        assertThat(service.isEarlierFingerprint(ofText, ofText)).isFalse();
    }

    /** An attachment video unit whose PDF, stored under the test's upload root, has a page with each given text, none for an empty one. */
    private AttachmentVideoUnit storedPdfUnit(long id, String... pageTexts) throws IOException {
        AttachmentVideoUnit unit = unreadablePdfUnit(id);
        writePdf(unit, pageTexts);
        return unit;
    }

    /** Stores the PDF of the unit under the test's upload root, with a page with each given text, none for an empty one. */
    private static void writePdf(AttachmentVideoUnit unit, String... pageTexts) throws IOException {
        Path file = FilePathConverter.getAttachmentVideoUnitFileSystemPath().resolve(String.valueOf(unit.getId())).resolve("slides.pdf");
        Files.createDirectories(file.getParent());
        try (PDDocument document = new PDDocument()) {
            for (String text : pageTexts) {
                if (text.isEmpty()) {
                    document.addPage(new PDPage());
                }
                else {
                    addPage(document, text);
                }
            }
            document.save(file.toFile());
        }
    }

    /** An attachment video unit with a stored PDF that is missing under the test's upload root. */
    private static AttachmentVideoUnit unreadablePdfUnit(long id) {
        AttachmentVideoUnit unit = videoUnit(id);
        Attachment attachment = new Attachment();
        attachment.setAttachmentType(AttachmentType.FILE);
        attachment.setLink("slides.pdf");
        attachment.setVersion(1);
        attachment.setAttachmentVideoUnit(unit);
        unit.setAttachment(attachment);
        return unit;
    }

    /** A PDF of two pages, one on weak and one on strong duality. */
    private static Path twoPagePdf(Path directory) throws IOException {
        Path file = directory.resolve("slides.pdf");
        try (PDDocument document = new PDDocument()) {
            addPage(document, "Weak duality bounds the primal.");
            addPage(document, "Strong duality closes the gap.");
            document.save(file.toFile());
        }
        return file;
    }

    private static AttachmentVideoUnit videoUnit(long id) {
        AttachmentVideoUnit unit = new AttachmentVideoUnit();
        unit.setId(id);
        return unit;
    }

    private static void addPage(PDDocument document, String line) throws IOException {
        PDPage page = new PDPage();
        document.addPage(page);
        try (PDPageContentStream content = new PDPageContentStream(document, page)) {
            content.beginText();
            content.setFont(new PDType1Font(Standard14Fonts.FontName.HELVETICA), 12);
            content.newLineAtOffset(50, 700);
            content.showText(line);
            content.endText();
        }
    }

    /** A lecture with the given start date and units, in this order. */
    private static Lecture lecture(long id, @Nullable ZonedDateTime startDate, LectureUnit... units) {
        Lecture lecture = new Lecture();
        lecture.setId(id);
        lecture.setStartDate(startDate);
        lecture.setLectureUnits(new ArrayList<>(List.of(units)));
        return lecture;
    }

    private static TextUnit textUnit(long id, String content) {
        TextUnit unit = new TextUnit();
        unit.setId(id);
        unit.setName("Unit " + id);
        unit.setContent(content);
        return unit;
    }

    private static LectureTranscription transcription(LectureUnit unit, String... sentences) {
        List<LectureTranscriptionSegment> segments = new ArrayList<>();
        for (int index = 0; index < sentences.length; index++) {
            segments.add(new LectureTranscriptionSegment((double) index, index + 1.0, sentences[index], 1));
        }
        return transcription(unit, segments);
    }

    private static LectureTranscription transcription(LectureUnit unit, List<LectureTranscriptionSegment> segments) {
        return new LectureTranscription("en", segments, unit);
    }

    private static LectureTranscription completed(LectureTranscription transcription) {
        transcription.setTranscriptionStatus(TranscriptionStatus.COMPLETED);
        return transcription;
    }
}
