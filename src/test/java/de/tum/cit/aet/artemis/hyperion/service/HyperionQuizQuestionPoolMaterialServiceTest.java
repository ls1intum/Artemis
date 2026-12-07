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
import java.nio.file.Path;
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
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;

import de.tum.cit.aet.artemis.atlas.api.CompetencyRelationApi;
import de.tum.cit.aet.artemis.hyperion.service.HyperionQuizQuestionPoolMaterial.MaterialLine;
import de.tum.cit.aet.artemis.lecture.api.LectureTranscriptionsRepositoryApi;
import de.tum.cit.aet.artemis.lecture.api.LectureUnitApi;
import de.tum.cit.aet.artemis.lecture.domain.Attachment;
import de.tum.cit.aet.artemis.lecture.domain.AttachmentType;
import de.tum.cit.aet.artemis.lecture.domain.AttachmentVideoUnit;
import de.tum.cit.aet.artemis.lecture.domain.LectureTranscription;
import de.tum.cit.aet.artemis.lecture.domain.LectureTranscriptionSegment;
import de.tum.cit.aet.artemis.lecture.domain.LectureUnit;
import de.tum.cit.aet.artemis.lecture.domain.OnlineUnit;
import de.tum.cit.aet.artemis.lecture.domain.TextUnit;
import de.tum.cit.aet.artemis.lecture.domain.TranscriptionStatus;

class HyperionQuizQuestionPoolMaterialServiceTest {

    @Mock
    private CompetencyRelationApi competencyRelationApi;

    @Mock
    private LectureUnitApi lectureUnitApi;

    @Mock
    private LectureTranscriptionsRepositoryApi transcriptionsApi;

    private HyperionQuizQuestionPoolMaterialService service;

    private AutoCloseable mocks;

    @BeforeEach
    void setup() {
        mocks = MockitoAnnotations.openMocks(this);
        service = new HyperionQuizQuestionPoolMaterialService(Optional.of(competencyRelationApi), Optional.of(lectureUnitApi), Optional.of(transcriptionsApi), 60000);
    }

    @AfterEach
    void tearDown() throws Exception {
        mocks.close();
    }

    @Test
    void constructor_rejectsAnEmptyMaterialBudget() {
        assertThatThrownBy(() -> new HyperionQuizQuestionPoolMaterialService(Optional.empty(), Optional.empty(), Optional.empty(), 0)).isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("max-material-characters");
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
    void findGroundableUnits_isEmptyWithoutCompetencies() {
        assertThat(service.findGroundableUnits(List.of())).isEmpty();
    }

    @Test
    void numberedLines_numbersATextUnitAndKeepsTheIndentationOfCode() {
        assertThat(service.numberedLines(textUnit(1L, "Loops repeat a block.\n\n    for (int i = 0; i < 3; i++) {\n"))).extracting(MaterialLine::id, MaterialLine::text)
                .containsExactly(tuple("l1", "Loops repeat a block."), tuple("l2", "    for (int i = 0; i < 3; i++) {"));
        assertThat(service.numberedLines(textUnit(2L, null))).isEmpty();
    }

    @Test
    void numberedLines_numbersTheTranscriptOfAVideoUnitWithoutPdf() {
        AttachmentVideoUnit unit = videoUnit(2L);
        Attachment attachment = new Attachment();
        attachment.setLink("https://example.org/slides.pdf");
        unit.setAttachment(attachment);
        when(transcriptionsApi.findByLectureUnit_Id(2L)).thenReturn(Optional.of(transcription(unit, "First sentence.", "Second sentence.")));

        assertThat(service.isGroundable(unit)).isTrue();
        assertThat(service.numberedLines(unit)).extracting(MaterialLine::id, MaterialLine::text).containsExactly(tuple("l1", "First sentence."), tuple("l2", "Second sentence."));
    }

    @Test
    void numberedLines_isEmptyForAVideoUnitWithoutPdfOrTranscript() {
        AttachmentVideoUnit unit = videoUnit(2L);
        when(transcriptionsApi.findByLectureUnit_Id(2L)).thenReturn(Optional.empty());

        assertThat(service.isGroundable(unit)).isFalse();
        assertThat(service.numberedLines(unit)).isEmpty();
        assertThat(service.numberedLines(new OnlineUnit())).isEmpty();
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
        assertThat(new HyperionQuizQuestionPoolMaterialService(Optional.empty(), Optional.empty(), Optional.empty(), 5).maxMaterialCharacters()).isEqualTo(5);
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
    void fingerprintOf_ignoresTheTranscriptOfAVideoUnitWithAStoredPdf() {
        AttachmentVideoUnit unit = storedPdfUnit(3L);
        when(transcriptionsApi.findByLectureUnit_Id(3L)).thenReturn(Optional.empty());
        String withoutTranscript = service.fingerprintOf(unit, null);

        when(transcriptionsApi.findByLectureUnit_Id(3L)).thenReturn(Optional.of(transcription(unit, "Welcome back.")));

        assertThat(unit.getAttachment().isStoredPdf()).isTrue();
        // a PDF that cannot be read counts as one that yields text, so a passing read failure changes nothing
        assertThat(service.fingerprintOf(unit, null)).isEqualTo(withoutTranscript);
        assertThat(service.fingerprintOf(unit, withoutTranscript)).isEqualTo(withoutTranscript);
    }

    @Test
    void fingerprintOfLines_hashesTheTranscriptOnlyWhenItSuppliesTheMaterial() {
        AttachmentVideoUnit unit = storedPdfUnit(3L);
        when(transcriptionsApi.findByLectureUnit_Id(3L)).thenReturn(Optional.of(transcription(unit, "Welcome back.")));
        List<MaterialLine> slides = HyperionQuizQuestionPoolMaterial.numberSlides(List.of("Weak duality bounds the primal."));
        List<MaterialLine> speech = HyperionQuizQuestionPoolMaterial.numberText("Welcome back.");

        String ofSlides = service.fingerprintOfLines(unit, slides);
        String ofSpeech = service.fingerprintOfLines(unit, speech);
        when(transcriptionsApi.findByLectureUnit_Id(3L)).thenReturn(Optional.of(transcription(unit, "Welcome back to the lecture.")));

        assertThat(ofSlides).isEqualTo(service.fingerprintOf(unit, null)).isNotEqualTo(ofSpeech);
        assertThat(service.fingerprintOfLines(unit, slides)).isEqualTo(ofSlides);
        assertThat(service.fingerprintOfLines(unit, speech)).isNotEqualTo(ofSpeech);
        assertThat(service.fingerprintOfLines(textUnit(1L, "Loops repeat a block."), List.of())).isEqualTo(service.fingerprintOf(textUnit(1L, "Loops repeat a block."), null));
    }

    @Test
    void isEarlierFingerprintOf_recognisesTheFingerprintTheEarlierVersionGaveUnchangedSources() {
        AttachmentVideoUnit unit = storedPdfUnit(3L);
        when(transcriptionsApi.findByLectureUnit_Id(3L)).thenReturn(Optional.of(transcription(unit, "Welcome back.")));
        // the form the earlier version stored: the attachment and the transcript, also for a unit whose PDF supplies the material
        Attachment attachment = unit.getAttachment();
        String earlier = "video:" + DigestUtils.sha256Hex(attachment.getVersion() + "::" + attachment.getLink()) + ":" + DigestUtils.sha256Hex("Welcome back.");

        assertThat(service.isEarlierFingerprintOf(unit, earlier)).isTrue();
        assertThat(service.fingerprintOf(unit, earlier)).isNotEqualTo(earlier);

        when(transcriptionsApi.findByLectureUnit_Id(3L)).thenReturn(Optional.of(transcription(unit, "Welcome back to the lecture.")));
        assertThat(service.isEarlierFingerprintOf(unit, earlier)).isFalse();
        attachment.setVersion(2);
        assertThat(service.isEarlierFingerprintOf(unit, earlier)).isFalse();
        assertThat(service.isEarlierFingerprintOf(textUnit(1L, "Loops repeat a block."), service.fingerprintOf(textUnit(1L, "Loops repeat a block."), null))).isFalse();
    }

    private static AttachmentVideoUnit storedPdfUnit(long id) {
        AttachmentVideoUnit unit = videoUnit(id);
        Attachment attachment = new Attachment();
        attachment.setAttachmentType(AttachmentType.FILE);
        attachment.setLink("slides.pdf");
        attachment.setVersion(1);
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
