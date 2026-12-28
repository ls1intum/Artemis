package de.tum.cit.aet.artemis.lecture;

import static de.tum.cit.aet.artemis.core.config.Constants.ARTEMIS_FILE_PATH_PREFIX;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;
import static org.awaitility.Awaitility.await;
import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.hasSize;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.timeout;
import static org.mockito.Mockito.verify;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.time.temporal.ChronoUnit;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.stream.Collectors;

import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDPageContentStream;
import org.apache.pdfbox.pdmodel.font.PDType1Font;
import org.apache.pdfbox.pdmodel.font.Standard14Fonts;
import org.jspecify.annotations.NonNull;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.parallel.Isolated;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.context.event.ApplicationEvents;
import org.springframework.test.context.event.RecordApplicationEvents;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.test.web.client.ExpectedCount;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockMultipartHttpServletRequestBuilder;
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders;

import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ObjectNode;

import de.tum.cit.aet.artemis.atlas.competency.util.CompetencyUtilService;
import de.tum.cit.aet.artemis.atlas.domain.competency.Competency;
import de.tum.cit.aet.artemis.atlas.domain.competency.CompetencyLectureUnitLink;
import de.tum.cit.aet.artemis.core.connector.IrisRequestMockProvider;
import de.tum.cit.aet.artemis.core.security.SecurityUtils;
import de.tum.cit.aet.artemis.core.util.FileSystemLocation;
import de.tum.cit.aet.artemis.lecture.domain.Attachment;
import de.tum.cit.aet.artemis.lecture.domain.AttachmentUpdateIntent;
import de.tum.cit.aet.artemis.lecture.domain.AttachmentVideoUnit;
import de.tum.cit.aet.artemis.lecture.domain.IrisLectureUnitSyncState;
import de.tum.cit.aet.artemis.lecture.domain.Lecture;
import de.tum.cit.aet.artemis.lecture.domain.LectureUnit;
import de.tum.cit.aet.artemis.lecture.domain.Slide;
import de.tum.cit.aet.artemis.lecture.domain.event.LectureUnitContentChangedEvent;
import de.tum.cit.aet.artemis.lecture.dto.AttachmentDTO;
import de.tum.cit.aet.artemis.lecture.dto.AttachmentVideoUnitDTO;
import de.tum.cit.aet.artemis.lecture.repository.AttachmentRepository;
import de.tum.cit.aet.artemis.lecture.repository.IrisLectureUnitSyncStateRepository;
import de.tum.cit.aet.artemis.lecture.service.IrisLectureUnitSyncService;
import de.tum.cit.aet.artemis.lecture.service.LectureContentUpdateSnapshot;
import de.tum.cit.aet.artemis.lecture.test_repository.AttachmentVideoUnitTestRepository;
import de.tum.cit.aet.artemis.lecture.test_repository.LectureTestRepository;
import de.tum.cit.aet.artemis.lecture.test_repository.SlideTestRepository;
import de.tum.cit.aet.artemis.lecture.util.LectureFactory;
import de.tum.cit.aet.artemis.lecture.util.LectureUtilService;
import de.tum.cit.aet.artemis.shared.base.AbstractSpringIntegrationIndependentBatchTest;

@RecordApplicationEvents
@Isolated("Independent test databases can allocate the same unit ID while this suite checks the contents of its upload directory")
class AttachmentVideoUnitIntegrationTest extends AbstractSpringIntegrationIndependentBatchTest {

    private static final String TEST_PREFIX = "attachmentunit"; // only lower case is supported

    private static final String OTHER_PREFIX = TEST_PREFIX + "other";

    private static final int SLIDE_COUNT = 3;

    /** The attachment changed notifications in a page of course notifications, as a JSON path filter. */
    private static final String ATTACHMENT_CHANGED_NOTIFICATIONS = "$.content[?(@.notificationType == 'attachmentChangedNotification')]";

    @Autowired
    private ApplicationEvents applicationEvents;

    @Autowired
    private AttachmentRepository attachmentRepository;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private AttachmentVideoUnitTestRepository attachmentVideoUnitRepository;

    @Autowired
    private IrisLectureUnitSyncStateRepository irisLectureUnitSyncStateRepository;

    @Autowired
    private LectureTestRepository lectureRepository;

    @Autowired
    private SlideTestRepository slideRepository;

    @Autowired
    private LectureUtilService lectureUtilService;

    @Autowired
    private CompetencyUtilService competencyUtilService;

    @Autowired
    private IrisRequestMockProvider irisRequestMockProvider;

    private Lecture lecture1;

    private Attachment attachment;

    private AttachmentVideoUnit attachmentVideoUnit;

    private Competency competency;

    @Autowired
    private JsonMapper mapper;

    @BeforeEach
    void initTestCase() {
        irisRequestMockProvider.enableMockingOfRequests();
        irisRequestMockProvider.mockDeletionWebhookRunResponse(dto -> {
        }, ExpectedCount.manyTimes());
        irisRequestMockProvider.mockLectureUnitMetadataWebhookRunResponse(dto -> {
        }, ExpectedCount.manyTimes());
        irisRequestMockProvider.mockLectureUnitVisibilityWebhookRunResponse(dto -> {
        }, ExpectedCount.manyTimes());

        userUtilService.addUsers(TEST_PREFIX, 1, 1, 0, 1);
        this.attachment = LectureFactory.generateAttachment(null);
        this.attachment.setName("          LoremIpsum              ");
        this.attachment.setLink("temp/example.txt");
        this.lecture1 = lectureUtilService.createEnrolledCourseWithLecture(TEST_PREFIX, true);
        this.attachmentVideoUnit = new AttachmentVideoUnit();
        this.attachmentVideoUnit.setDescription("Lorem Ipsum");
        this.attachmentVideoUnit.setVideoSource("google.com");

        // Add users that are not in the course
        userUtilService.createAndSaveUser(OTHER_PREFIX + "student42");
        userUtilService.createAndSaveUser(OTHER_PREFIX + "tutor42");
        userUtilService.createAndSaveUser(OTHER_PREFIX + "instructor42");

        competency = competencyUtilService.createCompetency(lecture1.getCourse());
    }

    /**
     * A basic upload retires the slides of the file it replaced, but only while the unit still holds the revision of that upload. Here a newer upload has already saved its
     * revision, so the older upload must leave the deck alone; the newer one may retire it.
     */
    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void retiringSlidesOfReplacedFileRequiresTheRevisionOfThatUpload() {
        AttachmentVideoUnit unit = lectureUtilService.createAttachmentVideoUnitWithSlidesAndFile(lecture1, 3, true);
        Attachment storedAttachment = attachmentRepository.findById(unit.getAttachment().getId()).orElseThrow();
        String olderHash = "a".repeat(64);
        String newerHash = "b".repeat(64);
        storedAttachment.setVersion(2);
        storedAttachment.setSha256Hash(newerHash);
        attachmentRepository.saveAndFlush(storedAttachment);

        int retiredByOlderUpload = slideRepository.supersedeCurrentSlidesIfAttachmentRevisionMatches(unit.getId(), storedAttachment.getId(), 1, olderHash);

        assertThat(retiredByOlderUpload).isZero();
        assertThat(slideRepository.findAllByAttachmentVideoUnitId(unit.getId())).hasSize(3);

        int retiredByNewerUpload = slideRepository.supersedeCurrentSlidesIfAttachmentRevisionMatches(unit.getId(), storedAttachment.getId(), 2, newerHash);

        assertThat(retiredByNewerUpload).isEqualTo(3);
        assertThat(slideRepository.findAllByAttachmentVideoUnitId(unit.getId())).isEmpty();
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void retiringSlidesOfReplacedFileMatchesARevisionWithoutHash() {
        AttachmentVideoUnit unit = lectureUtilService.createAttachmentVideoUnitWithSlidesAndFile(lecture1, 2, true);
        Attachment storedAttachment = attachmentRepository.findById(unit.getAttachment().getId()).orElseThrow();
        storedAttachment.setVersion(1);
        storedAttachment.setSha256Hash(null);
        attachmentRepository.saveAndFlush(storedAttachment);

        assertThat(slideRepository.supersedeCurrentSlidesIfAttachmentRevisionMatches(unit.getId(), storedAttachment.getId(), 1, null)).isEqualTo(2);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void clearingStudentVersionOnlyMatchesTheExpectedFile() {
        AttachmentVideoUnit unit = lectureUtilService.createAttachmentVideoUnitWithSlidesAndFile(lecture1, 1, true);
        long attachmentId = unit.getAttachment().getId();
        Attachment storedAttachment = attachmentRepository.findById(attachmentId).orElseThrow();
        // Another file stored under the same version number, by a save that started from the same version
        assertThat(attachmentRepository.updateStudentVersionIfUnchangedSince(attachmentId, "other-file.pdf", storedAttachment.getVersion(), "another-hash", null)).isZero();
        assertThat(attachmentRepository.updateStudentVersionIfUnchangedSince(attachmentId, "current.pdf", storedAttachment.getVersion(), storedAttachment.getSha256Hash(), null))
                .isEqualTo(1);
        // A submitted student version from a request that started before current.pdf was published
        assertThat(attachmentRepository.updateStudentVersionIfUnchangedSince(attachmentId, "submitted.pdf", storedAttachment.getVersion(), storedAttachment.getSha256Hash(), null))
                .isZero();

        assertThat(attachmentRepository.clearStudentVersionIfUnchanged(attachmentId, "older.pdf")).isZero();
        assertThat(attachmentRepository.findById(attachmentId).orElseThrow().getStudentVersion()).endsWith("current.pdf");

        assertThat(attachmentRepository.clearStudentVersionIfUnchanged(attachmentId, "current.pdf")).isEqualTo(1);
        assertThat(attachmentRepository.findById(attachmentId).orElseThrow().getStudentVersion()).isNull();
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void retryClaimAllowsOnlyOneConcurrentOwner() throws Exception {
        AttachmentVideoUnit unit = lectureUtilService.createAttachmentVideoUnit(lecture1, true);
        IrisLectureUnitSyncState state = new IrisLectureUnitSyncState();
        state.setLectureUnitId(unit.getId());
        state.setStatus(IrisLectureUnitSyncState.STATUS_DIRTY);
        ZonedDateTime claimTime = ZonedDateTime.now();
        state.setNextRetryAt(claimTime.minusMinutes(1));
        irisLectureUnitSyncStateRepository.saveAndFlush(state);

        CountDownLatch start = new CountDownLatch(1);
        try (var executor = Executors.newFixedThreadPool(2)) {
            var first = executor.submit(() -> {
                start.await();
                return irisLectureUnitSyncStateRepository.claimRetry(unit.getId(), claimTime, claimTime.plusMinutes(10));
            });
            var second = executor.submit(() -> {
                start.await();
                return irisLectureUnitSyncStateRepository.claimRetry(unit.getId(), claimTime, claimTime.plusMinutes(10));
            });
            start.countDown();

            assertThat(List.of(first.get(), second.get())).filteredOn(Optional::isPresent).hasSize(1);
        }
    }

    @AfterEach
    void tearDown() throws Exception {
        irisRequestMockProvider.reset();
    }

    private void testAllPreAuthorize() throws Exception {
        request.performMvcRequest(buildUpdateAttachmentVideoUnit(attachmentVideoUnit, attachment)).andExpect(status().isForbidden());
        request.performMvcRequest(buildCreateAttachmentVideoUnit(attachmentVideoUnit, attachment)).andExpect(status().isForbidden());
        request.get("/api/lecture/lectures/" + lecture1.getId() + "/attachment-video-units/42", HttpStatus.FORBIDDEN, AttachmentVideoUnitDTO.class);
    }

    private MockMultipartHttpServletRequestBuilder buildUpdateAttachmentVideoUnit(@NonNull AttachmentVideoUnit attachmentVideoUnit, @NonNull Attachment attachment)
            throws Exception {
        return buildUpdateAttachmentVideoUnit(attachmentVideoUnit, attachment, null, true, AttachmentUpdateIntent.NO_FILE_CHANGE);
    }

    private MockMultipartHttpServletRequestBuilder buildUpdateAttachmentVideoUnit(@NonNull AttachmentVideoUnit attachmentVideoUnit, @NonNull Attachment attachment,
            String fileContent, boolean contentType) throws Exception {
        AttachmentUpdateIntent intent = fileContent == null ? AttachmentUpdateIntent.NO_FILE_CHANGE : AttachmentUpdateIntent.FILE_UPLOAD;
        MockMultipartHttpServletRequestBuilder builder = buildUpdateAttachmentVideoUnit(attachmentVideoUnit, attachment, fileContent, intent);
        if (contentType) {
            builder.contentType(MediaType.MULTIPART_FORM_DATA_VALUE);
        }
        return builder;
    }

    private MockMultipartHttpServletRequestBuilder buildUpdateAttachmentVideoUnit(@NonNull AttachmentVideoUnit attachmentVideoUnit, @NonNull Attachment attachment,
            String fileContent, boolean contentType, AttachmentUpdateIntent intent) throws Exception {
        MockMultipartHttpServletRequestBuilder builder = buildUpdateAttachmentVideoUnit(attachmentVideoUnit, attachment, fileContent, intent);
        if (contentType) {
            builder.contentType(MediaType.MULTIPART_FORM_DATA_VALUE);
        }
        return builder;
    }

    private MockMultipartHttpServletRequestBuilder buildUpdateAttachmentVideoUnit(@NonNull AttachmentVideoUnit attachmentVideoUnit, @NonNull Attachment attachment,
            String fileContent) throws Exception {
        AttachmentUpdateIntent intent = fileContent == null ? AttachmentUpdateIntent.NO_FILE_CHANGE : AttachmentUpdateIntent.FILE_UPLOAD;
        return buildUpdateAttachmentVideoUnit(attachmentVideoUnit, attachment, fileContent, intent);
    }

    private MockMultipartHttpServletRequestBuilder buildUpdateAttachmentVideoUnit(@NonNull AttachmentVideoUnit attachmentVideoUnit, @NonNull Attachment attachment,
            String fileContent, AttachmentUpdateIntent intent) throws Exception {
        var attachmentVideoUnitPart = createAttachmentVideoUnitPart(attachmentVideoUnit, intent);
        var attachmentPart = new MockMultipartFile("attachment", "", MediaType.APPLICATION_JSON_VALUE,
                mapper.writeValueAsString(attachment == null ? null : AttachmentDTO.of(attachment)).getBytes());

        var builder = MockMvcRequestBuilders.multipart(HttpMethod.PUT, "/api/lecture/lectures/" + lecture1.getId() + "/attachment-video-units/" + attachmentVideoUnit.getId());
        if (fileContent != null) {
            // Render the provided text into the PDF so that distinct fileContent values produce PDFs with genuinely different content (and identical values produce identical
            // content)
            var filePart = createAttachmentVideoUnitPdf(fileContent);
            builder.file(filePart);
        }

        return builder.file(attachmentVideoUnitPart).file(attachmentPart);
    }

    private MockMultipartFile createAttachmentVideoUnitPart(AttachmentVideoUnit attachmentVideoUnit, AttachmentUpdateIntent intent) throws IOException {
        return createAttachmentVideoUnitPart(AttachmentVideoUnitDTO.from(attachmentVideoUnit, intent), intent);
    }

    /** The part an edit form sends: it was loaded with the video URL the unit has now. */
    private MockMultipartFile createAttachmentVideoUnitPart(AttachmentVideoUnitDTO attachmentVideoUnitDTO, AttachmentUpdateIntent intent) throws IOException {
        ObjectNode requestBody = mapper.valueToTree(attachmentVideoUnitDTO);
        requestBody.put("attachmentUpdateIntent", intent.name());
        if (attachmentVideoUnitDTO.id() != null) {
            attachmentVideoUnitRepository.findById(attachmentVideoUnitDTO.id()).map(AttachmentVideoUnit::getVideoSource)
                    .ifPresent(loaded -> requestBody.put("loadedVideoSource", loaded));
        }
        return new MockMultipartFile("attachmentVideoUnit", "", MediaType.APPLICATION_JSON_VALUE, mapper.writeValueAsBytes(requestBody));
    }

    private MockMultipartHttpServletRequestBuilder buildCreateAttachmentVideoUnit(@NonNull AttachmentVideoUnit attachmentVideoUnit, @NonNull Attachment attachment)
            throws Exception {
        var attachmentVideoUnitPart = new MockMultipartFile("attachmentVideoUnit", "", MediaType.APPLICATION_JSON_VALUE,
                mapper.writeValueAsString(AttachmentVideoUnitDTO.of(attachmentVideoUnit)).getBytes());
        var attachmentPart = new MockMultipartFile("attachment", "", MediaType.APPLICATION_JSON_VALUE, mapper.writeValueAsString(AttachmentDTO.of(attachment)).getBytes());
        var filePart = createAttachmentVideoUnitPdf();

        return MockMvcRequestBuilders.multipart(HttpMethod.POST, "/api/lecture/lectures/" + lecture1.getId() + "/attachment-video-units").file(attachmentVideoUnitPart)
                .file(attachmentPart).file(filePart).contentType(MediaType.MULTIPART_FORM_DATA_VALUE);
    }

    /**
     * Generates an attachment video unit pdf file with 5 pages
     *
     * @return MockMultipartFile attachment video unit pdf file
     */
    private MockMultipartFile createAttachmentVideoUnitPdf() throws IOException {
        return createAttachmentVideoUnitPdf("This is the sample document");
    }

    /**
     * Generates an attachment video unit pdf file using the given body text on its content pages.
     *
     * @param bodyText the text rendered on the content pages
     * @return MockMultipartFile attachment video unit pdf file
     */
    private MockMultipartFile createAttachmentVideoUnitPdf(String bodyText) throws IOException {

        var font = new PDType1Font(Standard14Fonts.FontName.TIMES_ROMAN);

        try (ByteArrayOutputStream outputStream = new ByteArrayOutputStream(); PDDocument document = new PDDocument()) {

            for (int i = 1; i <= SLIDE_COUNT; i++) {
                document.addPage(new PDPage());
                PDPageContentStream contentStream = new PDPageContentStream(document, document.getPage(i - 1));

                if (i == 2) {
                    contentStream.beginText();
                    contentStream.setFont(font, 12);
                    contentStream.newLineAtOffset(25, -15);
                    contentStream.showText("itp20..");
                    contentStream.newLineAtOffset(25, 500);
                    contentStream.showText("Outline");
                    contentStream.newLineAtOffset(0, -15);
                    contentStream.showText("First Unit");
                    contentStream.close();
                    continue;
                }
                contentStream.beginText();
                contentStream.setFont(font, 12);
                contentStream.newLineAtOffset(25, 500);
                contentStream.showText(bodyText);
                contentStream.endText();
                contentStream.close();
            }
            document.save(outputStream);
            document.close();
            return new MockMultipartFile("file", "lectureFile.pdf", "application/json", outputStream.toByteArray());
        }
    }

    private AttachmentVideoUnit updateAttachmentVideoUnitWithFile(AttachmentVideoUnit attachmentVideoUnit, Attachment attachment, MockMultipartFile file) throws Exception {
        var builder = buildUpdateAttachmentVideoUnit(attachmentVideoUnit, attachment, null, AttachmentUpdateIntent.FILE_UPLOAD);
        builder.file(file).contentType(MediaType.MULTIPART_FORM_DATA_VALUE).param("keepFilename", "true");
        var result = request.performMvcRequest(builder).andExpect(status().isOk()).andReturn();
        return mapper.readValue(result.getResponse().getContentAsString(), AttachmentVideoUnit.class);
    }

    private MockMultipartFile createAttachmentVideoUnitPdfFromStoredAttachment(AttachmentVideoUnit attachmentVideoUnit, Attachment attachment) throws IOException {
        Path storedFilePath = new FileSystemLocation.AttachmentVideoUnitFile(attachmentVideoUnit.getId(), attachment.getLink()).path();
        return new MockMultipartFile("file", storedFilePath.getFileName().toString(), "application/pdf", Files.readAllBytes(storedFilePath));
    }

    private List<Path> listRootAttachmentFiles(Long attachmentVideoUnitId) throws IOException {
        Path attachmentDirectory = new FileSystemLocation.AttachmentVideoUnitFile(attachmentVideoUnitId, "unused.pdf").path().getParent();
        if (!Files.exists(attachmentDirectory)) {
            return List.of();
        }

        try (var files = Files.list(attachmentDirectory)) {
            return files.filter(Files::isRegularFile).sorted().toList();
        }
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "tutor1", roles = "USER")
    void testAll_asTutor() throws Exception {
        this.attachmentVideoUnit.setId(42L);
        this.testAllPreAuthorize();
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void testAll_asStudent() throws Exception {
        this.attachmentVideoUnit.setId(42L);
        this.testAllPreAuthorize();
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void updateLectureAttachmentVideoUnitWithSameFileName() throws Exception {
        AttachmentVideoUnit attachmentVideoUnit = lectureUtilService.createAttachmentVideoUnit(lecture1, true);
        lectureUtilService.addLectureUnitsToLecture(lecture1, List.of(attachmentVideoUnit));

        String fileName = Path.of(attachmentVideoUnit.getAttachment().getLink()).getFileName().toString();
        MockMultipartHttpServletRequestBuilder attachmentVideoUnitBuilder = buildUpdateAttachmentVideoUnit(attachmentVideoUnit, attachmentVideoUnit.getAttachment(), null,
                AttachmentUpdateIntent.FILE_UPLOAD);
        MockMultipartFile file = new MockMultipartFile("file", fileName, "application/json", "test".getBytes());
        attachmentVideoUnitBuilder.file(file).contentType(MediaType.MULTIPART_FORM_DATA_VALUE).param("keepFilename", "true");
        var updateResult = request.performMvcRequest(attachmentVideoUnitBuilder).andExpect(status().isOk()).andReturn();
        request.restoreSecurityContext();
        AttachmentVideoUnitDTO updatedAttachmentVideoUnit = request.getObjectMapper().readValue(updateResult.getResponse().getContentAsString(), AttachmentVideoUnitDTO.class);
        Path updatedAttachmentPath = new FileSystemLocation.AttachmentVideoUnitFile(attachmentVideoUnit.getId(), updatedAttachmentVideoUnit.attachment().link()).path();
        assertThat(updatedAttachmentPath).as("updated attachment file should exist at %s", updatedAttachmentPath).exists();
        String requestUrl = "%s%s".formatted(ARTEMIS_FILE_PATH_PREFIX, updatedAttachmentVideoUnit.attachment().link());
        request.performMvcRequest(MockMvcRequestBuilders.get(new URI(requestUrl)).with(user(TEST_PREFIX + "instructor1").roles("USER"))).andExpect(status().isOk());
        request.restoreSecurityContext();
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void createAttachmentVideoUnit_asInstructor_shouldCreateAttachmentVideoUnit() throws Exception {
        attachmentVideoUnit.setCompetencyLinks(Set.of(new CompetencyLectureUnitLink(competency, attachmentVideoUnit, 1)));
        var result = request.performMvcRequest(buildCreateAttachmentVideoUnit(attachmentVideoUnit, attachment)).andExpect(status().isCreated()).andReturn();
        var persistedAttachmentVideoUnit = mapper.readValue(result.getResponse().getContentAsString(), AttachmentVideoUnitDTO.class);
        assertThat(persistedAttachmentVideoUnit.id()).isNotNull();
        var persistedAttachment = persistedAttachmentVideoUnit.attachment();
        assertThat(persistedAttachment.id()).isNotNull();
        var updatedAttachmentVideoUnit = attachmentVideoUnitRepository.findOneWithCompetencyLinksById(persistedAttachmentVideoUnit.id());
        // Wait for async operation to complete (after attachment video unit is saved, the file gets split into slides)
        await().untilAsserted(() -> assertThat(slideRepository.findAllByAttachmentVideoUnitId(persistedAttachmentVideoUnit.id())).hasSize(SLIDE_COUNT));
        List<Slide> committedSlides = slideRepository.findAllByAttachmentVideoUnitId(persistedAttachmentVideoUnit.id());
        Map<Integer, ZonedDateTime> committedVisibility = new LinkedHashMap<>();
        committedSlides.stream().sorted(Comparator.comparingInt(Slide::getSlideNumber)).forEach(slide -> committedVisibility.put(slide.getSlideNumber(), slide.getHidden()));
        var committedSnapshot = new LectureContentUpdateSnapshot(persistedAttachmentVideoUnit.id(), null, null, null, null, null, null, null,
                updatedAttachmentVideoUnit.resolveReleaseDate(), committedVisibility);
        String expectedVisibilityHash = ReflectionTestUtils.invokeMethod(IrisLectureUnitSyncService.class, "visibilityHash", committedSnapshot);
        await().untilAsserted(() -> {
            IrisLectureUnitSyncState syncState = irisLectureUnitSyncStateRepository.findByLectureUnitId(persistedAttachmentVideoUnit.id()).orElseThrow();
            assertThat(syncState.getVisibilityHash()).isEqualTo(expectedVisibilityHash);
            assertThat(syncState.getLastSyncedVisibilityHash()).isEqualTo(expectedVisibilityHash);
            assertThat(syncState.getStatus()).isEqualTo(IrisLectureUnitSyncState.STATUS_CLEAN);
        });
        assertThat(updatedAttachmentVideoUnit.getAttachment().getId()).isEqualTo(persistedAttachment.id());
        assertThat(attachmentRepository.findById(persistedAttachment.id()).orElseThrow().getSha256Hash()).hasSize(64);
        assertThat(updatedAttachmentVideoUnit.getAttachment().getName()).isEqualTo("LoremIpsum");
        assertThat(updatedAttachmentVideoUnit.getCompetencyLinks()).anyMatch(link -> link.getCompetency().getId().equals(competency.getId()));
        verify(competencyProgressApi).updateProgressByLearningObjectAsync(eq(updatedAttachmentVideoUnit));
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void updateAttachmentVideoUnitCreatedViaEndpoint_withNotification_shouldNotNpe() throws Exception {
        // Create through the REST endpoint, so the attachment is persisted the same way a user creates it (without a lecture back-reference on the attachment).
        var createResult = request.performMvcRequest(buildCreateAttachmentVideoUnit(attachmentVideoUnit, attachment)).andExpect(status().isCreated()).andReturn();
        var persisted = request.getObjectMapper().readValue(createResult.getResponse().getContentAsString(), AttachmentVideoUnitDTO.class);

        // Update that unit and request a student notification. The attachment-change notification resolves the course via the attachment's lecture, which a unit attachment
        // does not carry, so this must not throw a NullPointerException.
        attachmentVideoUnit.setId(persisted.id());
        attachment.setId(persisted.attachment().id());
        MockMultipartHttpServletRequestBuilder updateBuilder = buildUpdateAttachmentVideoUnit(attachmentVideoUnit, attachment, null);
        updateBuilder.contentType(MediaType.MULTIPART_FORM_DATA_VALUE).param("notificationText", "The attachment was updated");
        request.performMvcRequest(updateBuilder).andExpect(status().isOk());
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void updateAttachmentVideoUnit_withNotificationText_deliversTheTextToStudents() throws Exception {
        updateAttachmentVideoUnitWithNotificationText("  Please re-download, slide 4 was corrected  ");

        // What a student's client reads: the stored notification, rebuilt from its parameter rows. The editor's text is
        // trimmed, and it is in the flat parameters too, which is what the released iOS app reads.
        performGetAttachmentChangedNotificationsAsStudent().andExpect(jsonPath(ATTACHMENT_CHANGED_NOTIFICATIONS, hasSize(1)))
                .andExpect(jsonPath(ATTACHMENT_CHANGED_NOTIFICATIONS + ".payload.notificationText", contains("Please re-download, slide 4 was corrected")))
                .andExpect(jsonPath(ATTACHMENT_CHANGED_NOTIFICATIONS + ".parameters.notificationText", contains("Please re-download, slide 4 was corrected"))).andExpect(
                        jsonPath(ATTACHMENT_CHANGED_NOTIFICATIONS + ".relativeWebAppUrl", contains("/courses/" + lecture1.getCourse().getId() + "/lectures/" + lecture1.getId())));
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void updateAttachmentVideoUnit_withEmptyNotificationText_notifiesStudentsWithoutText() throws Exception {
        // The in-place lecture editor asks for a notification without a text by sending an empty one: students are
        // notified, and the notification carries no text, so the client shows its generic message.
        updateAttachmentVideoUnitWithNotificationText("");

        performGetAttachmentChangedNotificationsAsStudent().andExpect(jsonPath(ATTACHMENT_CHANGED_NOTIFICATIONS, hasSize(1)))
                .andExpect(jsonPath(ATTACHMENT_CHANGED_NOTIFICATIONS + ".payload.notificationText").doesNotExist())
                .andExpect(jsonPath(ATTACHMENT_CHANGED_NOTIFICATIONS + ".parameters.notificationText").doesNotExist());
    }

    /**
     * Updates the attachment of a released attachment video unit with the given notification text.
     * <p>
     * The unit is stored directly rather than created through the REST endpoint: creating one splits its file into slides
     * in the background, and that work would outlive the test and reach the Iris mock of the next one.
     */
    private void updateAttachmentVideoUnitWithNotificationText(String notificationText) throws Exception {
        AttachmentVideoUnit unit = lectureUtilService.createAttachmentVideoUnit(lecture1, true);
        lectureUtilService.addLectureUnitsToLecture(lecture1, List.of(unit));
        MockMultipartHttpServletRequestBuilder updateBuilder = buildUpdateAttachmentVideoUnit(unit, unit.getAttachment(), null);
        updateBuilder.contentType(MediaType.MULTIPART_FORM_DATA_VALUE).param("notificationText", notificationText);
        request.performMvcRequest(updateBuilder).andExpect(status().isOk());
    }

    private ResultActions performGetAttachmentChangedNotificationsAsStudent() throws Exception {
        var result = request.performMvcRequest(
                MockMvcRequestBuilders.get("/api/notification/courses/" + lecture1.getCourse().getId() + "?page=0&size=20").with(user(TEST_PREFIX + "student1").roles("USER")))
                .andExpect(status().isOk());
        request.restoreSecurityContext();
        return result;
    }

    @Test
    @WithMockUser(username = OTHER_PREFIX + "instructor42", roles = "USER")
    void createAttachmentVideoUnit_InstructorNotInCourse_shouldReturnForbidden() throws Exception {
        request.performMvcRequest(buildCreateAttachmentVideoUnit(attachmentVideoUnit, attachment)).andExpect(status().isForbidden());
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void createAttachmentVideoUnit_withDescription_publishesContentChangedEvent() throws Exception {
        // The unit carries a non-blank description ("Lorem Ipsum" from setUp), so a content-changed event must fire.
        request.performMvcRequest(buildCreateAttachmentVideoUnit(attachmentVideoUnit, attachment)).andExpect(status().isCreated());
        assertThat(applicationEvents.stream(LectureUnitContentChangedEvent.class)).hasSize(1);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void updateAttachmentVideoUnit_changedDescription_publishesContentChangedEvent() throws Exception {
        AttachmentVideoUnit unit = lectureUtilService.createAttachmentVideoUnit(lecture1, true);
        lectureUtilService.addLectureUnitsToLecture(lecture1, List.of(unit));
        unit.setDescription("Genuinely changed description");
        request.performMvcRequest(buildUpdateAttachmentVideoUnit(unit, unit.getAttachment(), null)).andExpect(status().isOk());
        // The resource snapshots the pre-update description before the service applies the DTO, so a real edit publishes exactly once.
        assertThat(applicationEvents.stream(LectureUnitContentChangedEvent.class)).hasSize(1);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void updateAttachmentVideoUnit_unchangedDescription_doesNotPublishEvent() throws Exception {
        AttachmentVideoUnit unit = lectureUtilService.createAttachmentVideoUnit(lecture1, true);
        lectureUtilService.addLectureUnitsToLecture(lecture1, List.of(unit));
        // PUT the unit back with its description unchanged — no content-bearing field changed, so no event fires.
        request.performMvcRequest(buildUpdateAttachmentVideoUnit(unit, unit.getAttachment(), null)).andExpect(status().isOk());
        assertThat(applicationEvents.stream(LectureUnitContentChangedEvent.class)).isEmpty();
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void createAttachmentVideoUnit_withUnitId_shouldReturnBadRequest() throws Exception {
        attachmentVideoUnit.setId(99L);
        request.performMvcRequest(buildCreateAttachmentVideoUnit(attachmentVideoUnit, attachment)).andExpect(status().isBadRequest());
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void createAttachmentVideoUnit_withAttachmentId_shouldReturnBadRequest() throws Exception {
        attachment.setId(99L);
        request.performMvcRequest(buildCreateAttachmentVideoUnit(attachmentVideoUnit, attachment)).andExpect(status().isBadRequest());
    }

    @ParameterizedTest
    @ValueSource(strings = { "This is plain text, not a PDF document", "" })
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void createAttachmentVideoUnit_withCorruptedOrEmptyPdf_shouldReturnBadRequestAndCreateNoUnit(String content) throws Exception {
        long unitCountBefore = attachmentVideoUnitRepository.count();
        var corruptedPdf = new MockMultipartFile("file", "slides.pdf", MediaType.APPLICATION_PDF_VALUE, content.getBytes());
        var attachmentVideoUnitPart = new MockMultipartFile("attachmentVideoUnit", "", MediaType.APPLICATION_JSON_VALUE,
                mapper.writeValueAsString(AttachmentVideoUnitDTO.of(attachmentVideoUnit)).getBytes());
        var attachmentPart = new MockMultipartFile("attachment", "", MediaType.APPLICATION_JSON_VALUE, mapper.writeValueAsString(AttachmentDTO.of(attachment)).getBytes());
        var builder = MockMvcRequestBuilders.multipart(HttpMethod.POST, "/api/lecture/lectures/" + lecture1.getId() + "/attachment-video-units").file(attachmentVideoUnitPart)
                .file(attachmentPart).file(corruptedPdf).contentType(MediaType.MULTIPART_FORM_DATA_VALUE);

        request.performMvcRequest(builder).andExpect(status().isBadRequest()).andExpect(jsonPath("$.errorKey").value("invalidPdf"));

        assertThat(attachmentVideoUnitRepository.count()).isEqualTo(unitCountBefore);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void createAttachmentVideoUnit_descriptionAtMaxLength_shouldCreateAttachmentVideoUnit() throws Exception {
        attachmentVideoUnit.setDescription("a".repeat(1000));
        var result = request.performMvcRequest(buildCreateAttachmentVideoUnit(attachmentVideoUnit, attachment)).andExpect(status().isCreated()).andReturn();
        var persistedAttachmentVideoUnit = mapper.readValue(result.getResponse().getContentAsString(), AttachmentVideoUnitDTO.class);
        assertThat(persistedAttachmentVideoUnit.description()).hasSize(1000);
        await().untilAsserted(() -> assertThat(slideRepository.findAllByAttachmentVideoUnitId(persistedAttachmentVideoUnit.id())).hasSize(SLIDE_COUNT));
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void createAttachmentVideoUnit_descriptionTooLong_shouldReturnBadRequest() throws Exception {
        attachmentVideoUnit.setDescription("a".repeat(1001));
        request.performMvcRequest(buildCreateAttachmentVideoUnit(attachmentVideoUnit, attachment)).andExpect(status().isBadRequest());
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void updateAttachmentVideoUnit_asInstructor_shouldUpdateAttachmentVideoUnit() throws Exception {
        attachmentVideoUnit.setCompetencyLinks(Set.of(new CompetencyLectureUnitLink(competency, attachmentVideoUnit, 1)));
        var createResult = request.performMvcRequest(buildCreateAttachmentVideoUnit(attachmentVideoUnit, attachment)).andExpect(status().isCreated()).andReturn();
        var createdAttachmentVideoUnit = mapper.readValue(createResult.getResponse().getContentAsString(), AttachmentVideoUnitDTO.class);
        var createdAttachment = createdAttachmentVideoUnit.attachment();

        // Build fresh transient entities for the update request parts (DTOs are immutable)
        var attachmentVideoUnit = new AttachmentVideoUnit();
        attachmentVideoUnit.setId(createdAttachmentVideoUnit.id());
        attachmentVideoUnit.setDescription("Changed");
        attachmentVideoUnit.setVideoSource(createdAttachmentVideoUnit.videoSource());
        var attachment = new Attachment();
        attachment.setId(createdAttachment.id());
        attachment.setLink(createdAttachment.link());
        attachment.setName(createdAttachment.name());
        attachment.setVersion(createdAttachment.version());
        int originalAttachmentVersion = createdAttachment.version();

        // Wait for async operation to complete (after attachment video unit is saved, the file gets split into slides)
        await().untilAsserted(() -> assertThat(slideRepository.findAllByAttachmentVideoUnitId(attachmentVideoUnit.getId())).hasSize(SLIDE_COUNT));
        Set<Long> originalSlideIds = slideRepository.findAllByAttachmentVideoUnitId(attachmentVideoUnit.getId()).stream().map(Slide::getId).collect(Collectors.toSet());

        // Store the original attachment filename to check it changes
        String originalAttachmentLink = createdAttachment.link();

        // Update the attachment video unit
        var updateResult = request.performMvcRequest(buildUpdateAttachmentVideoUnit(attachmentVideoUnit, attachment, "new File", true)).andExpect(status().isOk()).andReturn();
        AttachmentVideoUnitDTO attachmentVideoUnit1 = mapper.readValue(updateResult.getResponse().getContentAsString(), AttachmentVideoUnitDTO.class);
        // Verify description was updated
        assertThat(attachmentVideoUnit1.description()).isEqualTo("Changed");
        // Verify attachment file was updated (this should pass)
        assertThat(attachmentVideoUnit1.attachment().link()).isNotEqualTo(originalAttachmentLink);
        assertThat(attachmentVideoUnit1.attachment().version()).isEqualTo(originalAttachmentVersion + 1);
        await().untilAsserted(() -> {
            List<Slide> replacementSlides = slideRepository.findAllByAttachmentVideoUnitId(attachmentVideoUnit1.id());
            assertThat(replacementSlides).hasSize(SLIDE_COUNT);
            assertThat(replacementSlides).extracting(Slide::getId).doesNotContainAnyElementsOf(originalSlideIds);
        });
        List<Slide> replacementSlides = slideRepository.findAllByAttachmentVideoUnitId(attachmentVideoUnit1.id());
        // Verify the newly generated slide paths are correctly formatted.
        for (Slide slide : replacementSlides) {
            // A slide image is a pure storage key: only the filename is stored, and the directory it lives in follows from the unit and the slide number. The absence of a
            // separator is the assertion that says so; the pattern alone would still hold for the URL-shaped value the previous release stored.
            assertThat(slide.getSlideImagePath()).isNotNull().doesNotContain("/").containsPattern("^.*_Slide_\\d+\\.png$");
        }
        // testing if bidirectional relationship is kept
        AttachmentVideoUnit attachmentVideoUnit2 = attachmentVideoUnitRepository.findById(attachmentVideoUnit1.id()).orElseThrow();
        Attachment persistedAttachment = attachmentRepository.findById(attachment.getId()).orElseThrow();
        assertThat(attachmentVideoUnit2.getAttachment()).isEqualTo(persistedAttachment);
        assertThat(persistedAttachment.getAttachmentVideoUnit()).isEqualTo(attachmentVideoUnit2);
        assertThat(attachmentVideoUnit1.competencyLinks()).anyMatch(link -> Objects.equals(link.competency().id(), competency.getId()));
        verify(competencyProgressApi, timeout(1000).times(1)).updateProgressForUpdatedLearningObjectAsyncWithOriginalCompetencyIds(eq(Set.of(competency.getId())), any());
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void updateAttachmentVideoUnit_descriptionAtMaxLength_shouldUpdateAttachmentVideoUnit() throws Exception {
        var createResult = request.performMvcRequest(buildCreateAttachmentVideoUnit(attachmentVideoUnit, attachment)).andExpect(status().isCreated()).andReturn();
        var created = mapper.readValue(createResult.getResponse().getContentAsString(), AttachmentVideoUnitDTO.class);

        var details = new AttachmentVideoUnit();
        details.setId(created.id());
        details.setDescription("a".repeat(1000));
        details.setVideoSource(created.videoSource());
        var builder = MockMvcRequestBuilders.multipart(HttpMethod.PUT, "/api/lecture/lectures/" + lecture1.getId() + "/attachment-video-units/" + created.id())
                .file(createAttachmentVideoUnitPart(details, AttachmentUpdateIntent.NO_FILE_CHANGE)).contentType(MediaType.MULTIPART_FORM_DATA_VALUE);
        var result = request.performMvcRequest(builder).andExpect(status().isOk()).andReturn();
        var updated = mapper.readValue(result.getResponse().getContentAsString(), AttachmentVideoUnitDTO.class);
        assertThat(updated.description()).hasSize(1000);

        // Wait for the background slide splitting triggered by the create to finish, so it does not outlive the test and reach the next test's Iris mock
        await().untilAsserted(() -> assertThat(slideRepository.findAllByAttachmentVideoUnitId(created.id())).hasSize(SLIDE_COUNT));
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void updateAttachmentVideoUnit_emptyCompetencyLinks_shouldRemoveTheLastCompetency() throws Exception {
        attachmentVideoUnit.setCompetencyLinks(Set.of(new CompetencyLectureUnitLink(competency, attachmentVideoUnit, 1)));
        var createResult = request.performMvcRequest(buildCreateAttachmentVideoUnit(attachmentVideoUnit, attachment)).andExpect(status().isCreated()).andReturn();
        var created = mapper.readValue(createResult.getResponse().getContentAsString(), AttachmentVideoUnitDTO.class);
        assertThat(created.competencyLinks()).hasSize(1);

        // Written by hand, because the DTO leaves out empty lists
        String requestBody = """
                {"id": %d, "type": "attachment", "name": "Lecture recording", "competencyLinks": [], "attachmentUpdateIntent": "NO_FILE_CHANGE"}""".formatted(created.id());
        var builder = MockMvcRequestBuilders.multipart(HttpMethod.PUT, "/api/lecture/lectures/" + lecture1.getId() + "/attachment-video-units/" + created.id())
                .file(new MockMultipartFile("attachmentVideoUnit", "", MediaType.APPLICATION_JSON_VALUE, requestBody.getBytes(StandardCharsets.UTF_8)))
                .contentType(MediaType.MULTIPART_FORM_DATA_VALUE);
        request.performMvcRequest(builder).andExpect(status().isOk());

        assertThat(attachmentVideoUnitRepository.findOneWithCompetencyLinksById(created.id()).getCompetencyLinks()).isEmpty();

        // Wait for the background slide splitting triggered by the create to finish, so it does not outlive the test and reach the next test's Iris mock
        await().untilAsserted(() -> assertThat(slideRepository.findAllByAttachmentVideoUnitId(created.id())).hasSize(SLIDE_COUNT));
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void updateAttachmentVideoUnit_descriptionTooLong_shouldReturnBadRequest() throws Exception {
        var createResult = request.performMvcRequest(buildCreateAttachmentVideoUnit(attachmentVideoUnit, attachment)).andExpect(status().isCreated()).andReturn();
        var created = mapper.readValue(createResult.getResponse().getContentAsString(), AttachmentVideoUnitDTO.class);

        var details = new AttachmentVideoUnit();
        details.setId(created.id());
        details.setDescription("a".repeat(1001));
        details.setVideoSource(created.videoSource());
        var builder = MockMvcRequestBuilders.multipart(HttpMethod.PUT, "/api/lecture/lectures/" + lecture1.getId() + "/attachment-video-units/" + created.id())
                .file(createAttachmentVideoUnitPart(details, AttachmentUpdateIntent.NO_FILE_CHANGE)).contentType(MediaType.MULTIPART_FORM_DATA_VALUE);
        request.performMvcRequest(builder).andExpect(status().isBadRequest());

        var unchanged = request.get("/api/lecture/lectures/" + lecture1.getId() + "/attachment-video-units/" + created.id(), HttpStatus.OK, AttachmentVideoUnitDTO.class);
        assertThat(unchanged.description()).isEqualTo("Lorem Ipsum");

        // Wait for the background slide splitting triggered by the create to finish, so it does not outlive the test and reach the next test's Iris mock
        await().untilAsserted(() -> assertThat(slideRepository.findAllByAttachmentVideoUnitId(created.id())).hasSize(SLIDE_COUNT));
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void updateAttachmentVideoUnitWithoutAttachmentPart_shouldKeepTheAttachmentInStepWithTheUnit() throws Exception {
        ZonedDateTime nextWeek = ZonedDateTime.now().plusWeeks(1);
        // A unit whose slides are already split: creating one through the endpoint starts an asynchronous split, and the student version regeneration after it would race
        // the student version set below
        AttachmentVideoUnit splitUnit = lectureUtilService.createAttachmentVideoUnitWithSlidesAndFile(lecture1, 1, true);
        splitUnit.setReleaseDate(nextWeek);
        attachmentVideoUnitRepository.save(splitUnit);
        // The student version leaves out the hidden slides, so a change of the details must keep it.
        Attachment storedAttachment = attachmentRepository.findById(splitUnit.getAttachment().getId()).orElseThrow();
        storedAttachment.setReleaseDate(nextWeek);
        attachmentRepository.save(storedAttachment);
        assertThat(attachmentRepository.updateStudentVersionIfUnchangedSince(storedAttachment.getId(), "student-version.pdf", storedAttachment.getVersion(),
                storedAttachment.getSha256Hash(), null)).isEqualTo(1);
        var created = request.get("/api/lecture/lectures/" + lecture1.getId() + "/attachment-video-units/" + splitUnit.getId(), HttpStatus.OK, AttachmentVideoUnitDTO.class);
        String studentVersion = attachmentRepository.findById(created.attachment().id()).orElseThrow().getStudentVersion();
        assertThat(studentVersion).endsWith("student-version.pdf");

        // The automatic save of an item edited in place sends the details of the unit only: renamed, and visible at once.
        var details = new AttachmentVideoUnit();
        details.setId(created.id());
        details.setName("Renamed slides");
        details.setDescription(created.description());
        details.setVideoSource(created.videoSource());
        details.setReleaseDate(null);
        var builder = MockMvcRequestBuilders.multipart(HttpMethod.PUT, "/api/lecture/lectures/" + lecture1.getId() + "/attachment-video-units/" + created.id())
                .file(createAttachmentVideoUnitPart(details, AttachmentUpdateIntent.NO_FILE_CHANGE)).contentType(MediaType.MULTIPART_FORM_DATA_VALUE);
        request.performMvcRequest(builder).andExpect(status().isOk());

        Attachment updatedAttachment = attachmentRepository.findById(created.attachment().id()).orElseThrow();
        assertThat(updatedAttachment.getName()).isEqualTo("Renamed slides");
        assertThat(updatedAttachment.getReleaseDate()).isNull();
        assertThat(updatedAttachment.isVisibleToStudents()).isTrue();
        assertThat(updatedAttachment.getStudentVersion()).isEqualTo(studentVersion);
        assertThat(updatedAttachment.getLink()).isEqualTo(created.attachment().link());
        assertThat(updatedAttachment.getVersion()).isEqualTo(created.attachment().version());
        assertThat(attachmentVideoUnitRepository.findById(created.id()).orElseThrow().resolveReleaseDate()).isNull();
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void updateAttachmentVideoUnitWithoutIntentReturnsBadRequest() throws Exception {
        var createResult = request.performMvcRequest(buildCreateAttachmentVideoUnit(attachmentVideoUnit, attachment)).andExpect(status().isCreated()).andReturn();
        var persistedAttachmentVideoUnit = mapper.readValue(createResult.getResponse().getContentAsString(), AttachmentVideoUnit.class);
        var persistedAttachment = persistedAttachmentVideoUnit.getAttachment();

        var attachmentVideoUnitPart = new MockMultipartFile("attachmentVideoUnit", "", MediaType.APPLICATION_JSON_VALUE,
                mapper.writeValueAsString(AttachmentVideoUnitDTO.of(persistedAttachmentVideoUnit)).getBytes());
        var attachmentPart = new MockMultipartFile("attachment", "", MediaType.APPLICATION_JSON_VALUE, mapper.writeValueAsString(AttachmentDTO.of(persistedAttachment)).getBytes());

        var builder = MockMvcRequestBuilders
                .multipart(HttpMethod.PUT, "/api/lecture/lectures/" + lecture1.getId() + "/attachment-video-units/" + persistedAttachmentVideoUnit.getId())
                .file(attachmentVideoUnitPart).file(attachmentPart).contentType(MediaType.MULTIPART_FORM_DATA_VALUE);

        request.performMvcRequest(builder).andExpect(status().isBadRequest()).andExpect(jsonPath("$.errorKey").value("attachmentUpdateIntentRequired"));
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void updateAttachmentVideoUnitNoFileChangeWithFileReturnsBadRequest() throws Exception {
        var createResult = request.performMvcRequest(buildCreateAttachmentVideoUnit(attachmentVideoUnit, attachment)).andExpect(status().isCreated()).andReturn();
        var persistedAttachmentVideoUnit = mapper.readValue(createResult.getResponse().getContentAsString(), AttachmentVideoUnit.class);
        var persistedAttachment = persistedAttachmentVideoUnit.getAttachment();

        ObjectNode attachmentVideoUnitJson = mapper.valueToTree(AttachmentVideoUnitDTO.of(persistedAttachmentVideoUnit));
        attachmentVideoUnitJson.put("attachmentUpdateIntent", "NO_FILE_CHANGE");
        var attachmentVideoUnitPart = new MockMultipartFile("attachmentVideoUnit", "", MediaType.APPLICATION_JSON_VALUE,
                mapper.writeValueAsString(attachmentVideoUnitJson).getBytes());
        var attachmentPart = new MockMultipartFile("attachment", "", MediaType.APPLICATION_JSON_VALUE, mapper.writeValueAsString(AttachmentDTO.of(persistedAttachment)).getBytes());

        var builder = MockMvcRequestBuilders
                .multipart(HttpMethod.PUT, "/api/lecture/lectures/" + lecture1.getId() + "/attachment-video-units/" + persistedAttachmentVideoUnit.getId())
                .file(attachmentVideoUnitPart).file(attachmentPart).file(createAttachmentVideoUnitPdf()).contentType(MediaType.MULTIPART_FORM_DATA_VALUE);

        request.performMvcRequest(builder).andExpect(status().isBadRequest()).andExpect(jsonPath("$.errorKey").value("fileNotAllowedForNoFileChange"));
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void updateAttachmentVideoUnitNoFileChangeWithEmptyFileReturnsBadRequest() throws Exception {
        var createResult = request.performMvcRequest(buildCreateAttachmentVideoUnit(attachmentVideoUnit, attachment)).andExpect(status().isCreated()).andReturn();
        var persistedAttachmentVideoUnit = mapper.readValue(createResult.getResponse().getContentAsString(), AttachmentVideoUnit.class);
        var persistedAttachment = persistedAttachmentVideoUnit.getAttachment();

        var attachmentVideoUnitPart = createAttachmentVideoUnitPart(persistedAttachmentVideoUnit, AttachmentUpdateIntent.NO_FILE_CHANGE);
        var attachmentPart = new MockMultipartFile("attachment", "", MediaType.APPLICATION_JSON_VALUE, mapper.writeValueAsBytes(AttachmentDTO.of(persistedAttachment)));
        var emptyFilePart = new MockMultipartFile("file", "empty.pdf", MediaType.APPLICATION_PDF_VALUE, new byte[0]);
        var builder = MockMvcRequestBuilders
                .multipart(HttpMethod.PUT, "/api/lecture/lectures/" + lecture1.getId() + "/attachment-video-units/" + persistedAttachmentVideoUnit.getId())
                .file(attachmentVideoUnitPart).file(attachmentPart).file(emptyFilePart).contentType(MediaType.MULTIPART_FORM_DATA_VALUE);

        request.performMvcRequest(builder).andExpect(status().isBadRequest()).andExpect(jsonPath("$.errorKey").value("fileNotAllowedForNoFileChange"));
    }

    @ParameterizedTest
    @EnumSource(value = AttachmentUpdateIntent.class, names = { "FILE_UPLOAD", "EDITOR_PDF_CONTENT_CHANGED" })
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void updateAttachmentVideoUnitFileChangeWithoutFileReturnsBadRequest(AttachmentUpdateIntent intent) throws Exception {
        var createResult = request.performMvcRequest(buildCreateAttachmentVideoUnit(attachmentVideoUnit, attachment)).andExpect(status().isCreated()).andReturn();
        var persistedAttachmentVideoUnit = mapper.readValue(createResult.getResponse().getContentAsString(), AttachmentVideoUnit.class);
        var persistedAttachment = persistedAttachmentVideoUnit.getAttachment();

        var builder = buildUpdateAttachmentVideoUnit(persistedAttachmentVideoUnit, persistedAttachment, null, true, intent);

        request.performMvcRequest(builder).andExpect(status().isBadRequest()).andExpect(jsonPath("$.errorKey").value("fileRequiredForFileChange"));
    }

    @ParameterizedTest
    @EnumSource(value = AttachmentUpdateIntent.class, names = { "FILE_UPLOAD", "EDITOR_PDF_CONTENT_CHANGED" })
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void updateAttachmentVideoUnitFileChangeWithoutAttachmentReturnsBadRequest(AttachmentUpdateIntent intent) throws Exception {
        var createResult = request.performMvcRequest(buildCreateAttachmentVideoUnit(attachmentVideoUnit, attachment)).andExpect(status().isCreated()).andReturn();
        var persistedAttachmentVideoUnit = mapper.readValue(createResult.getResponse().getContentAsString(), AttachmentVideoUnit.class);
        var attachmentVideoUnitPart = createAttachmentVideoUnitPart(persistedAttachmentVideoUnit, intent);
        var builder = MockMvcRequestBuilders
                .multipart(HttpMethod.PUT, "/api/lecture/lectures/" + lecture1.getId() + "/attachment-video-units/" + persistedAttachmentVideoUnit.getId())
                .file(attachmentVideoUnitPart).file(createAttachmentVideoUnitPdf()).contentType(MediaType.MULTIPART_FORM_DATA_VALUE);

        request.performMvcRequest(builder).andExpect(status().isBadRequest()).andExpect(jsonPath("$.errorKey").value("attachmentRequiredForFileChange"));
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void updateAttachmentVideoUnitWithIdenticalUploadDoesNotBumpVersion() throws Exception {
        var createResult = request.performMvcRequest(buildCreateAttachmentVideoUnit(attachmentVideoUnit, attachment)).andExpect(status().isCreated()).andReturn();
        var persistedAttachmentVideoUnit = mapper.readValue(createResult.getResponse().getContentAsString(), AttachmentVideoUnit.class);
        var persistedAttachment = persistedAttachmentVideoUnit.getAttachment();
        int originalVersion = persistedAttachment.getVersion();
        String originalLink = persistedAttachment.getLink();

        // Wait for the initial slide splitting to finish before re-uploading
        await().untilAsserted(() -> assertThat(slideRepository.findAllByAttachmentVideoUnitId(persistedAttachmentVideoUnit.getId())).hasSize(SLIDE_COUNT));

        var identicalStoredFile = createAttachmentVideoUnitPdfFromStoredAttachment(persistedAttachmentVideoUnit, persistedAttachment);
        var updatedAttachmentVideoUnit = updateAttachmentVideoUnitWithFile(persistedAttachmentVideoUnit, persistedAttachment, identicalStoredFile);

        assertThat(updatedAttachmentVideoUnit.getAttachment().getVersion()).isEqualTo(originalVersion);
        assertThat(updatedAttachmentVideoUnit.getAttachment().getLink()).isEqualTo(originalLink);
        assertThat(attachmentRepository.findById(persistedAttachment.getId()).orElseThrow().getSha256Hash()).hasSize(64);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void createAttachmentVideoUnitWithExternalAttachmentLinkPersistsAttachment() throws Exception {
        attachment.setLink("https://example.org/lecture-notes.pdf");
        var attachmentVideoUnitPart = new MockMultipartFile("attachmentVideoUnit", "", MediaType.APPLICATION_JSON_VALUE,
                mapper.writeValueAsBytes(AttachmentVideoUnitDTO.of(attachmentVideoUnit)));
        var attachmentPart = new MockMultipartFile("attachment", "", MediaType.APPLICATION_JSON_VALUE, mapper.writeValueAsBytes(AttachmentDTO.of(attachment)));
        var builder = MockMvcRequestBuilders.multipart(HttpMethod.POST, "/api/lecture/lectures/" + lecture1.getId() + "/attachment-video-units").file(attachmentVideoUnitPart)
                .file(attachmentPart).contentType(MediaType.MULTIPART_FORM_DATA_VALUE);

        var result = request.performMvcRequest(builder).andExpect(status().isCreated()).andReturn();
        var persistedUnit = mapper.readValue(result.getResponse().getContentAsString(), AttachmentVideoUnitDTO.class);

        assertThat(persistedUnit.attachment()).isNotNull();
        assertThat(persistedUnit.attachment().link()).isEqualTo("https://example.org/lecture-notes.pdf");
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void createAttachmentVideoUnitWithFilelessEmptyAttachmentReturnsBadRequest() throws Exception {
        long unitsBefore = attachmentVideoUnitRepository.count();
        attachment.setLink(" ");
        var attachmentVideoUnitPart = new MockMultipartFile("attachmentVideoUnit", "", MediaType.APPLICATION_JSON_VALUE,
                mapper.writeValueAsBytes(AttachmentVideoUnitDTO.of(attachmentVideoUnit)));
        var attachmentPart = new MockMultipartFile("attachment", "", MediaType.APPLICATION_JSON_VALUE, mapper.writeValueAsBytes(AttachmentDTO.of(attachment)));
        var builder = MockMvcRequestBuilders.multipart(HttpMethod.POST, "/api/lecture/lectures/" + lecture1.getId() + "/attachment-video-units").file(attachmentVideoUnitPart)
                .file(attachmentPart).contentType(MediaType.MULTIPART_FORM_DATA_VALUE);

        request.performMvcRequest(builder).andExpect(status().isBadRequest()).andExpect(jsonPath("$.errorKey").value("attachmentLinkRequired"));
        assertThat(attachmentVideoUnitRepository.count()).isEqualTo(unitsBefore);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void createAttachmentVideoUnitWithoutAttachmentAndVideoSource_shouldCreateEmptyUnit() throws Exception {
        attachmentVideoUnit.setVideoSource(null);
        var attachmentVideoUnitPart = new MockMultipartFile("attachmentVideoUnit", "", MediaType.APPLICATION_JSON_VALUE,
                mapper.writeValueAsBytes(AttachmentVideoUnitDTO.of(attachmentVideoUnit)));
        var builder = MockMvcRequestBuilders.multipart(HttpMethod.POST, "/api/lecture/lectures/" + lecture1.getId() + "/attachment-video-units").file(attachmentVideoUnitPart)
                .contentType(MediaType.MULTIPART_FORM_DATA_VALUE);

        var result = request.performMvcRequest(builder).andExpect(status().isCreated()).andReturn();
        var persisted = mapper.readValue(result.getResponse().getContentAsString(), AttachmentVideoUnitDTO.class);

        var stored = attachmentVideoUnitRepository.findById(persisted.id()).orElseThrow();
        assertThat(stored.getAttachment()).isNull();
        assertThat(stored.getVideoSource()).isNull();
        assertThat(stored.getLecture().getId()).isEqualTo(lecture1.getId());
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void updateAttachmentVideoUnitWithIdenticalUploadBackfillsMissingHashWithoutBumpingVersion() throws Exception {
        var createResult = request.performMvcRequest(buildCreateAttachmentVideoUnit(attachmentVideoUnit, attachment)).andExpect(status().isCreated()).andReturn();
        var persistedAttachmentVideoUnit = mapper.readValue(createResult.getResponse().getContentAsString(), AttachmentVideoUnit.class);
        var persistedAttachment = persistedAttachmentVideoUnit.getAttachment();
        int originalVersion = persistedAttachment.getVersion();
        String originalLink = persistedAttachment.getLink();

        await().untilAsserted(() -> assertThat(slideRepository.findAllByAttachmentVideoUnitId(persistedAttachmentVideoUnit.getId())).hasSize(SLIDE_COUNT));

        // An attachment from before hashes were recorded, with slides split from it then
        jdbcTemplate.update("UPDATE attachment SET sha256_hash = NULL WHERE id = ?", persistedAttachment.getId());
        jdbcTemplate.update("UPDATE slide SET attachment_sha256_hash = NULL WHERE attachment_unit_id = ?", persistedAttachmentVideoUnit.getId());
        persistedAttachment.setSha256Hash(null);
        Set<Long> slideIdsBefore = slideRepository.findAllByAttachmentVideoUnitId(persistedAttachmentVideoUnit.getId()).stream().map(Slide::getId).collect(Collectors.toSet());

        var identicalStoredFile = createAttachmentVideoUnitPdfFromStoredAttachment(persistedAttachmentVideoUnit, persistedAttachment);
        var updatedAttachmentVideoUnit = updateAttachmentVideoUnitWithFile(persistedAttachmentVideoUnit, persistedAttachment, identicalStoredFile);

        assertThat(updatedAttachmentVideoUnit.getAttachment().getVersion()).isEqualTo(originalVersion);
        assertThat(updatedAttachmentVideoUnit.getAttachment().getLink()).isEqualTo(originalLink);
        String filledInHash = attachmentRepository.findById(persistedAttachment.getId()).orElseThrow().getSha256Hash();
        assertThat(filledInHash).hasSize(64);
        // The slides keep belonging to the file: they get the filled-in hash, and nothing is split again
        List<Slide> slidesAfter = slideRepository.findAllByAttachmentVideoUnitId(persistedAttachmentVideoUnit.getId());
        assertThat(slidesAfter).extracting(Slide::getId).containsExactlyInAnyOrderElementsOf(slideIdsBefore);
        assertThat(slidesAfter).extracting(Slide::getAttachmentVersion, Slide::getAttachmentSha256Hash).containsOnly(tuple(originalVersion, filledInHash));
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void updateAttachmentVideoUnitWithDifferentUploadBumpsVersionAndStoresHash() throws Exception {
        var createResult = request.performMvcRequest(buildCreateAttachmentVideoUnit(attachmentVideoUnit, attachment)).andExpect(status().isCreated()).andReturn();
        var persistedAttachmentVideoUnit = mapper.readValue(createResult.getResponse().getContentAsString(), AttachmentVideoUnit.class);
        var persistedAttachment = persistedAttachmentVideoUnit.getAttachment();
        int originalVersion = persistedAttachment.getVersion();
        String originalHash = attachmentRepository.findById(persistedAttachment.getId()).orElseThrow().getSha256Hash();

        await().untilAsserted(() -> assertThat(slideRepository.findAllByAttachmentVideoUnitId(persistedAttachmentVideoUnit.getId())).hasSize(SLIDE_COUNT));

        var changedFile = createAttachmentVideoUnitPdf("a completely different lecture body");
        var updatedAttachmentVideoUnit = updateAttachmentVideoUnitWithFile(persistedAttachmentVideoUnit, persistedAttachment, changedFile);

        assertThat(updatedAttachmentVideoUnit.getAttachment().getVersion()).isEqualTo(originalVersion + 1);
        String updatedHash = attachmentRepository.findById(persistedAttachment.getId()).orElseThrow().getSha256Hash();
        assertThat(updatedHash).hasSize(64);
        assertThat(updatedHash).isNotEqualTo(originalHash);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void updateAttachmentVideoUnitWithFileUploadWithoutHiddenPagesClearsStudentVersion() throws Exception {
        var createResult = request.performMvcRequest(buildCreateAttachmentVideoUnit(attachmentVideoUnit, attachment)).andExpect(status().isCreated()).andReturn();
        var persistedAttachmentVideoUnit = mapper.readValue(createResult.getResponse().getContentAsString(), AttachmentVideoUnit.class);
        var persistedAttachment = persistedAttachmentVideoUnit.getAttachment();
        int originalVersion = persistedAttachment.getVersion();
        Long attachmentVideoUnitId = persistedAttachmentVideoUnit.getId();

        await().untilAsserted(() -> assertThat(slideRepository.findAllByAttachmentVideoUnitId(attachmentVideoUnitId)).hasSize(SLIDE_COUNT));
        List<Slide> originalSlides = slideRepository.findAllByAttachmentVideoUnitId(attachmentVideoUnitId);
        Set<Long> originalSlideIds = originalSlides.stream().map(Slide::getId).collect(Collectors.toSet());
        originalSlides.getFirst().setHidden(ZonedDateTime.now().plusDays(1));
        slideRepository.saveAndFlush(originalSlides.getFirst());

        MockMultipartFile studentVersionFile = new MockMultipartFile("studentVersion", "stale_student_version.pdf", "application/pdf",
                createAttachmentVideoUnitPdf("stale student version").getBytes());
        MockMultipartHttpServletRequestBuilder studentVersionBuilder = MockMvcRequestBuilders
                .multipart(HttpMethod.PUT, "/api/lecture/lectures/" + lecture1.getId() + "/attachment-video-units/" + attachmentVideoUnitId + "/student-version")
                .file(studentVersionFile).contentType(MediaType.MULTIPART_FORM_DATA_VALUE);
        request.performMvcRequest(studentVersionBuilder).andExpect(status().isOk());

        persistedAttachmentVideoUnit = request.get("/api/lecture/lectures/" + lecture1.getId() + "/attachment-video-units/" + attachmentVideoUnitId, HttpStatus.OK,
                AttachmentVideoUnit.class);
        persistedAttachment = persistedAttachmentVideoUnit.getAttachment();
        assertThat(persistedAttachment.getStudentVersion()).isNotBlank();
        Path oldStudentVersionPath = new FileSystemLocation.StudentVersionSlides(attachmentVideoUnitId, persistedAttachment.getStudentVersion()).path();
        assertThat(oldStudentVersionPath).exists();

        persistedAttachmentVideoUnit = attachmentVideoUnitRepository.findWithSlidesAndCompetenciesByIdElseThrow(attachmentVideoUnitId);
        var changedFile = createAttachmentVideoUnitPdf("new lecture content without hidden pages metadata");
        var updatedAttachmentVideoUnit = updateAttachmentVideoUnitWithFile(persistedAttachmentVideoUnit, persistedAttachment, changedFile);
        Attachment reloadedAttachment = attachmentRepository.findById(persistedAttachment.getId()).orElseThrow();

        assertThat(updatedAttachmentVideoUnit.getAttachment().getVersion()).isEqualTo(originalVersion + 1);
        assertThat(updatedAttachmentVideoUnit.getAttachment().getStudentVersion()).isNull();
        assertThat(reloadedAttachment.getVersion()).isEqualTo(originalVersion + 1);
        assertThat(reloadedAttachment.getStudentVersion()).isNull();
        // A partially written replacement deck deliberately blocks student downloads until the split stamps its file revision.
        await().untilAsserted(() -> {
            List<Slide> replacementSlides = slideRepository.findAllByAttachmentVideoUnitId(attachmentVideoUnitId);
            assertThat(replacementSlides).hasSize(SLIDE_COUNT).allMatch(slide -> slide.getHidden() == null)
                    .allMatch(slide -> slide.belongsToRevision(reloadedAttachment.getVersion(), reloadedAttachment.getSha256Hash()));
            assertThat(replacementSlides).extracting(Slide::getId).doesNotContainAnyElementsOf(originalSlideIds);
        });
        assertThat(request.get("/api/core/files/attachments/attachment-video-units/" + attachmentVideoUnitId + "/student/dummy.pdf", HttpStatus.OK, byte[].class)).isNotEmpty();
        await().untilAsserted(() -> assertThat(oldStudentVersionPath).doesNotExist());
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void updateAttachmentVideoUnitWithVisuallyIdenticalButByteDifferentUploadBumpsVersion() throws Exception {
        var createResult = request.performMvcRequest(buildCreateAttachmentVideoUnit(attachmentVideoUnit, attachment)).andExpect(status().isCreated()).andReturn();
        var persistedAttachmentVideoUnit = mapper.readValue(createResult.getResponse().getContentAsString(), AttachmentVideoUnit.class);
        var persistedAttachment = persistedAttachmentVideoUnit.getAttachment();
        int originalVersion = persistedAttachment.getVersion();

        await().untilAsserted(() -> assertThat(slideRepository.findAllByAttachmentVideoUnitId(persistedAttachmentVideoUnit.getId())).hasSize(SLIDE_COUNT));

        var byteDifferentFileWithSameVisualContent = createAttachmentVideoUnitPdf();
        var updatedAttachmentVideoUnit = updateAttachmentVideoUnitWithFile(persistedAttachmentVideoUnit, persistedAttachment, byteDifferentFileWithSameVisualContent);

        assertThat(updatedAttachmentVideoUnit.getAttachment().getVersion()).isEqualTo(originalVersion + 1);
        assertThat(attachmentRepository.findById(persistedAttachment.getId()).orElseThrow().getSha256Hash()).hasSize(64);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void updateAttachmentVideoUnit_withByteDifferentFileAndChangedHiddenPages_shouldApplyHiddenAndBumpVersion() throws Exception {
        var createResult = request.performMvcRequest(buildCreateAttachmentVideoUnit(attachmentVideoUnit, attachment)).andExpect(status().isCreated()).andReturn();
        var persistedAttachmentVideoUnit = mapper.readValue(createResult.getResponse().getContentAsString(), AttachmentVideoUnit.class);
        var persistedAttachment = persistedAttachmentVideoUnit.getAttachment();
        int originalVersion = persistedAttachment.getVersion();

        await().untilAsserted(() -> assertThat(slideRepository.findAllByAttachmentVideoUnitId(persistedAttachmentVideoUnit.getId())).hasSize(SLIDE_COUNT));

        // Initially no slide is hidden
        List<Slide> slides = slideRepository.findAllByAttachmentVideoUnitId(persistedAttachmentVideoUnit.getId()).stream().sorted(Comparator.comparing(Slide::getSlideNumber))
                .toList();
        assertThat(slides).allMatch(slide -> slide.getHidden() == null);
        Long hiddenSlideId = slides.getFirst().getId();

        // SHA-256 file identity treats a re-serialized PDF with different bytes as a content change. Task 4 will add a metadata-only path; Task 3 still bumps the version.
        var reSerializedFile = createAttachmentVideoUnitPdf();
        String futureDate = ZonedDateTime.now().plusDays(1).format(DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ss.SSSXXX"));
        String hiddenPagesJson = "[{\"slideId\": \"" + hiddenSlideId + "\", \"date\": \"" + futureDate + "\"}]";
        String pageOrderJson = slides.stream().map(slide -> "{\"slideId\": \"" + slide.getId() + "\", \"order\": " + slide.getSlideNumber() + "}")
                .collect(Collectors.joining(",", "[", "]"));

        var attachmentUnitPart = createAttachmentVideoUnitPart(persistedAttachmentVideoUnit, AttachmentUpdateIntent.FILE_UPLOAD);
        var attachmentPart = new MockMultipartFile("attachment", "", MediaType.APPLICATION_JSON_VALUE, mapper.writeValueAsString(AttachmentDTO.of(persistedAttachment)).getBytes());
        var hiddenPagesPart = new MockMultipartFile("hiddenPages", "", MediaType.APPLICATION_JSON_VALUE, hiddenPagesJson.getBytes());
        var pageOrderPart = new MockMultipartFile("pageOrder", "", MediaType.APPLICATION_JSON_VALUE, pageOrderJson.getBytes());

        var missingStudentVersionBuilder = MockMvcRequestBuilders
                .multipart(HttpMethod.PUT, "/api/lecture/lectures/" + lecture1.getId() + "/attachment-video-units/" + persistedAttachmentVideoUnit.getId()).file(attachmentUnitPart)
                .file(attachmentPart).file(reSerializedFile).file(hiddenPagesPart).file(pageOrderPart).contentType(MediaType.MULTIPART_FORM_DATA_VALUE)
                .param("keepFilename", "true");
        request.performMvcRequest(missingStudentVersionBuilder).andExpect(status().isBadRequest());
        assertThat(attachmentRepository.findById(persistedAttachment.getId()).orElseThrow().getVersion()).isEqualTo(originalVersion);

        var changedInstructorFile = createAttachmentVideoUnitPdf();
        var studentPdfSource = createAttachmentVideoUnitPdf("student-visible lecture body");
        var studentVersionPart = new MockMultipartFile("studentVersion", "student_version.pdf", MediaType.APPLICATION_PDF_VALUE, studentPdfSource.getBytes());
        var builder = MockMvcRequestBuilders
                .multipart(HttpMethod.PUT, "/api/lecture/lectures/" + lecture1.getId() + "/attachment-video-units/" + persistedAttachmentVideoUnit.getId()).file(attachmentUnitPart)
                .file(attachmentPart).file(changedInstructorFile).file(studentVersionPart).file(hiddenPagesPart).file(pageOrderPart)
                .contentType(MediaType.MULTIPART_FORM_DATA_VALUE).param("keepFilename", "true");
        request.performMvcRequest(builder).andExpect(status().isOk());

        // The hidden-slide metadata must still be applied while the byte-different upload bumps the attachment version.
        await().untilAsserted(() -> assertThat(slideRepository.findById(hiddenSlideId).orElseThrow().getHidden()).isNotNull());

        // The version changes because Task 3 compares file bytes, not rendered PDF content.
        Attachment reloadedAttachment = attachmentRepository.findById(persistedAttachment.getId()).orElseThrow();
        assertThat(reloadedAttachment.getVersion()).isEqualTo(originalVersion + 1);
        assertThat(reloadedAttachment.getSha256Hash()).hasSize(64);
        assertThat(reloadedAttachment.getStudentVersion()).isNotBlank();
    }

    @ParameterizedTest
    @EnumSource(value = AttachmentUpdateIntent.class, names = { "FILE_UPLOAD", "EDITOR_PDF_CONTENT_CHANGED" })
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void updateAttachmentVideoUnitFileChangeWithAllSlidesHiddenReturnsBadRequest(AttachmentUpdateIntent intent) throws Exception {
        var createResult = request.performMvcRequest(buildCreateAttachmentVideoUnit(attachmentVideoUnit, attachment)).andExpect(status().isCreated()).andReturn();
        var persistedAttachmentVideoUnit = mapper.readValue(createResult.getResponse().getContentAsString(), AttachmentVideoUnit.class);
        var persistedAttachment = persistedAttachmentVideoUnit.getAttachment();
        int originalVersion = persistedAttachment.getVersion();

        await().untilAsserted(() -> assertThat(slideRepository.findAllByAttachmentVideoUnitId(persistedAttachmentVideoUnit.getId())).hasSize(SLIDE_COUNT));
        List<Slide> slides = slideRepository.findAllByAttachmentVideoUnitId(persistedAttachmentVideoUnit.getId()).stream().sorted(Comparator.comparing(Slide::getSlideNumber))
                .toList();
        String futureDate = ZonedDateTime.now().plusDays(1).format(DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ss.SSSXXX"));
        String hiddenPagesJson = slides.stream().map(slide -> "{\"slideId\": \"" + slide.getId() + "\", \"date\": \"" + futureDate + "\"}")
                .collect(Collectors.joining(",", "[", "]"));
        String pageOrderJson = slides.stream().map(slide -> "{\"slideId\": \"" + slide.getId() + "\", \"order\": " + slide.getSlideNumber() + "}")
                .collect(Collectors.joining(",", "[", "]"));
        var attachmentUnitPart = createAttachmentVideoUnitPart(persistedAttachmentVideoUnit, intent);
        var attachmentPart = new MockMultipartFile("attachment", "", MediaType.APPLICATION_JSON_VALUE, mapper.writeValueAsBytes(AttachmentDTO.of(persistedAttachment)));
        var hiddenPagesPart = new MockMultipartFile("hiddenPages", "", MediaType.APPLICATION_JSON_VALUE, hiddenPagesJson.getBytes());
        var pageOrderPart = new MockMultipartFile("pageOrder", "", MediaType.APPLICATION_JSON_VALUE, pageOrderJson.getBytes());
        var studentVersionPart = new MockMultipartFile("studentVersion", "student-version.pdf", MediaType.APPLICATION_PDF_VALUE,
                createAttachmentVideoUnitPdf("student version").getBytes());
        var builder = MockMvcRequestBuilders
                .multipart(HttpMethod.PUT, "/api/lecture/lectures/" + lecture1.getId() + "/attachment-video-units/" + persistedAttachmentVideoUnit.getId()).file(attachmentUnitPart)
                .file(attachmentPart).file(createAttachmentVideoUnitPdf("changed instructor version")).file(studentVersionPart).file(hiddenPagesPart).file(pageOrderPart)
                .contentType(MediaType.MULTIPART_FORM_DATA_VALUE).param("keepFilename", "true");

        request.performMvcRequest(builder).andExpect(status().isBadRequest()).andExpect(jsonPath("$.errorKey").value("noVisiblePages"));
        Attachment reloadedAttachment = attachmentRepository.findById(persistedAttachment.getId()).orElseThrow();
        assertThat(reloadedAttachment.getVersion()).isEqualTo(originalVersion);
        assertThat(reloadedAttachment.getStudentVersion()).isNull();
        assertThat(slideRepository.findAllByAttachmentVideoUnitId(persistedAttachmentVideoUnit.getId())).allMatch(slide -> slide.getHidden() == null);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void updateAttachmentVideoUnitFileChangeWithoutPageOrderAndAllSlidesHiddenReturnsBadRequest() throws Exception {
        var createResult = request.performMvcRequest(buildCreateAttachmentVideoUnit(attachmentVideoUnit, attachment)).andExpect(status().isCreated()).andReturn();
        var persistedAttachmentVideoUnit = mapper.readValue(createResult.getResponse().getContentAsString(), AttachmentVideoUnit.class);
        var persistedAttachment = persistedAttachmentVideoUnit.getAttachment();

        await().untilAsserted(() -> assertThat(slideRepository.findAllByAttachmentVideoUnitId(persistedAttachmentVideoUnit.getId())).hasSize(SLIDE_COUNT));
        List<Slide> slides = slideRepository.findAllByAttachmentVideoUnitId(persistedAttachmentVideoUnit.getId());
        String futureDate = ZonedDateTime.now().plusDays(1).format(DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ss.SSSXXX"));
        String hiddenPagesJson = slides.stream().map(slide -> "{\"slideId\": \"" + slide.getId() + "\", \"date\": \"" + futureDate + "\"}")
                .collect(Collectors.joining(",", "[", "]"));
        var attachmentUnitPart = createAttachmentVideoUnitPart(persistedAttachmentVideoUnit, AttachmentUpdateIntent.FILE_UPLOAD);
        var attachmentPart = new MockMultipartFile("attachment", "", MediaType.APPLICATION_JSON_VALUE, mapper.writeValueAsBytes(AttachmentDTO.of(persistedAttachment)));
        var hiddenPagesPart = new MockMultipartFile("hiddenPages", "", MediaType.APPLICATION_JSON_VALUE, hiddenPagesJson.getBytes());
        var studentVersionPart = new MockMultipartFile("studentVersion", "student-version.pdf", MediaType.APPLICATION_PDF_VALUE,
                createAttachmentVideoUnitPdf("student version").getBytes());
        var builder = MockMvcRequestBuilders
                .multipart(HttpMethod.PUT, "/api/lecture/lectures/" + lecture1.getId() + "/attachment-video-units/" + persistedAttachmentVideoUnit.getId()).file(attachmentUnitPart)
                .file(attachmentPart).file(createAttachmentVideoUnitPdf("changed instructor version")).file(studentVersionPart).file(hiddenPagesPart)
                .contentType(MediaType.MULTIPART_FORM_DATA_VALUE).param("keepFilename", "true");

        request.performMvcRequest(builder).andExpect(status().isBadRequest()).andExpect(jsonPath("$.errorKey").value("noVisiblePages"));
        assertThat(slideRepository.findAllByAttachmentVideoUnitId(persistedAttachmentVideoUnit.getId())).allMatch(slide -> slide.getHidden() == null);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void updateAttachmentVideoUnitWithFileUploadAndLegacyUnhideEntryDoesNotRequireStudentVersion() throws Exception {
        var createResult = request.performMvcRequest(buildCreateAttachmentVideoUnit(attachmentVideoUnit, attachment)).andExpect(status().isCreated()).andReturn();
        var persistedAttachmentVideoUnit = mapper.readValue(createResult.getResponse().getContentAsString(), AttachmentVideoUnit.class);
        var persistedAttachment = persistedAttachmentVideoUnit.getAttachment();
        int originalVersion = persistedAttachment.getVersion();

        await().untilAsserted(() -> assertThat(slideRepository.findAllByAttachmentVideoUnitId(persistedAttachmentVideoUnit.getId())).hasSize(SLIDE_COUNT));
        List<Slide> slides = slideRepository.findAllByAttachmentVideoUnitId(persistedAttachmentVideoUnit.getId()).stream().sorted(Comparator.comparing(Slide::getSlideNumber))
                .toList();

        String hiddenPagesJson = "[{\"slideId\": \"" + slides.getFirst().getId() + "\", \"date\": null}]";
        String pageOrderJson = slides.stream().map(slide -> "{\"slideId\": \"" + slide.getId() + "\", \"order\": " + slide.getSlideNumber() + "}")
                .collect(Collectors.joining(",", "[", "]"));
        var attachmentUnitPart = createAttachmentVideoUnitPart(persistedAttachmentVideoUnit, AttachmentUpdateIntent.FILE_UPLOAD);
        var attachmentPart = new MockMultipartFile("attachment", "", MediaType.APPLICATION_JSON_VALUE, mapper.writeValueAsString(AttachmentDTO.of(persistedAttachment)).getBytes());
        var hiddenPagesPart = new MockMultipartFile("hiddenPages", "", MediaType.APPLICATION_JSON_VALUE, hiddenPagesJson.getBytes());
        var pageOrderPart = new MockMultipartFile("pageOrder", "", MediaType.APPLICATION_JSON_VALUE, pageOrderJson.getBytes());
        var changedInstructorFile = createAttachmentVideoUnitPdf("legacy unhide entry");

        var builder = MockMvcRequestBuilders
                .multipart(HttpMethod.PUT, "/api/lecture/lectures/" + lecture1.getId() + "/attachment-video-units/" + persistedAttachmentVideoUnit.getId()).file(attachmentUnitPart)
                .file(attachmentPart).file(changedInstructorFile).file(hiddenPagesPart).file(pageOrderPart).contentType(MediaType.MULTIPART_FORM_DATA_VALUE)
                .param("keepFilename", "true");
        request.performMvcRequest(builder).andExpect(status().isOk());

        Attachment reloadedAttachment = attachmentRepository.findById(persistedAttachment.getId()).orElseThrow();
        assertThat(reloadedAttachment.getVersion()).isEqualTo(originalVersion + 1);
        assertThat(reloadedAttachment.getStudentVersion()).isNull();
        assertThat(slideRepository.findAllByAttachmentVideoUnitId(persistedAttachmentVideoUnit.getId())).allMatch(slide -> slide.getHidden() == null);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void hiddenPageOnlyUpdateDoesNotUploadOrBumpVersionAndRegeneratesStudentVersion() throws Exception {
        var createResult = request.performMvcRequest(buildCreateAttachmentVideoUnit(attachmentVideoUnit, attachment)).andExpect(status().isCreated()).andReturn();
        var persistedAttachmentVideoUnit = mapper.readValue(createResult.getResponse().getContentAsString(), AttachmentVideoUnit.class);
        var persistedAttachment = persistedAttachmentVideoUnit.getAttachment();

        await().untilAsserted(() -> assertThat(slideRepository.findAllByAttachmentVideoUnitId(persistedAttachmentVideoUnit.getId())).hasSize(SLIDE_COUNT));

        int originalVersion = persistedAttachment.getVersion();
        String originalLink = persistedAttachment.getLink();
        List<Path> originalRootAttachmentFiles = listRootAttachmentFiles(persistedAttachmentVideoUnit.getId());
        Slide selectedSlide = slideRepository.findAllByAttachmentVideoUnitId(persistedAttachmentVideoUnit.getId()).stream().sorted(Comparator.comparing(Slide::getSlideNumber))
                .findFirst().orElseThrow();
        ZonedDateTime hiddenDate = ZonedDateTime.now().plusDays(1);
        String hiddenPagesJson = "[{\"slideId\": \"" + selectedSlide.getId() + "\", \"date\": \"" + hiddenDate.format(DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ss.SSSXXX"))
                + "\"}]";

        var attachmentUnitPart = createAttachmentVideoUnitPart(persistedAttachmentVideoUnit, AttachmentUpdateIntent.NO_FILE_CHANGE);
        var attachmentPart = new MockMultipartFile("attachment", "", MediaType.APPLICATION_JSON_VALUE, mapper.writeValueAsString(AttachmentDTO.of(persistedAttachment)).getBytes());
        var hiddenPagesPart = new MockMultipartFile("hiddenPages", "", MediaType.APPLICATION_JSON_VALUE, hiddenPagesJson.getBytes());

        var builder = MockMvcRequestBuilders
                .multipart(HttpMethod.PUT, "/api/lecture/lectures/" + lecture1.getId() + "/attachment-video-units/" + persistedAttachmentVideoUnit.getId()).file(attachmentUnitPart)
                .file(attachmentPart).file(hiddenPagesPart).contentType(MediaType.MULTIPART_FORM_DATA_VALUE);

        var updateResult = request.performMvcRequest(builder).andExpect(status().isOk()).andReturn();
        var updatedAttachmentVideoUnit = mapper.readValue(updateResult.getResponse().getContentAsString(), AttachmentVideoUnit.class);
        Attachment reloadedAttachment = attachmentRepository.findById(persistedAttachment.getId()).orElseThrow();
        Slide reloadedSelectedSlide = slideRepository.findById(selectedSlide.getId()).orElseThrow();

        assertThat(updatedAttachmentVideoUnit.getAttachment().getVersion()).isEqualTo(originalVersion);
        assertThat(FileSystemLocation.storedFilename(updatedAttachmentVideoUnit.getAttachment().getLink())).isEqualTo(FileSystemLocation.storedFilename(originalLink));
        assertThat(updatedAttachmentVideoUnit.getAttachment().getStudentVersion()).isNotBlank();
        assertThat(reloadedAttachment.getVersion()).isEqualTo(originalVersion);
        assertThat(FileSystemLocation.storedFilename(reloadedAttachment.getLink())).isEqualTo(FileSystemLocation.storedFilename(originalLink));
        assertThat(reloadedAttachment.getStudentVersion()).isNotBlank();
        assertThat(reloadedSelectedSlide.getHidden()).isNotNull();
        assertThat(reloadedSelectedSlide.getHidden().toInstant().truncatedTo(ChronoUnit.SECONDS)).isEqualTo(hiddenDate.toInstant().truncatedTo(ChronoUnit.SECONDS));
        assertThat(listRootAttachmentFiles(persistedAttachmentVideoUnit.getId())).containsExactlyElementsOf(originalRootAttachmentFiles);
        await().untilAsserted(() -> {
            IrisLectureUnitSyncState syncState = irisLectureUnitSyncStateRepository.findByLectureUnitId(persistedAttachmentVideoUnit.getId()).orElseThrow();
            assertThat(syncState.getStatus()).isEqualTo(IrisLectureUnitSyncState.STATUS_CLEAN);
            assertThat(syncState.getLastSyncedVisibilityHash()).isEqualTo(syncState.getVisibilityHash());
        });
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void allHiddenMetadataUpdateIsRejectedBeforeMutatingUnitAttachmentOrCompetencies() throws Exception {
        attachmentVideoUnit.setCompetencyLinks(Set.of(new CompetencyLectureUnitLink(competency, attachmentVideoUnit, 1)));
        var createResult = request.performMvcRequest(buildCreateAttachmentVideoUnit(attachmentVideoUnit, attachment)).andExpect(status().isCreated()).andReturn();
        var persistedAttachmentVideoUnitDTO = mapper.readValue(createResult.getResponse().getContentAsString(), AttachmentVideoUnitDTO.class);
        var persistedAttachmentVideoUnit = attachmentVideoUnitRepository.findWithSlidesAndCompetenciesByIdElseThrow(persistedAttachmentVideoUnitDTO.id());
        var persistedAttachment = attachmentRepository.findById(persistedAttachmentVideoUnitDTO.attachment().id()).orElseThrow();

        await().untilAsserted(() -> assertThat(slideRepository.findAllByAttachmentVideoUnitId(persistedAttachmentVideoUnit.getId())).hasSize(SLIDE_COUNT));

        String originalDescription = persistedAttachmentVideoUnit.getDescription();
        String originalAttachmentName = persistedAttachment.getName();
        Set<Long> originalCompetencyIds = attachmentVideoUnitRepository.findOneWithCompetencyLinksById(persistedAttachmentVideoUnit.getId()).getCompetencyLinks().stream()
                .map(link -> link.getCompetency().getId()).collect(Collectors.toSet());
        List<Slide> slides = slideRepository.findAllByAttachmentVideoUnitId(persistedAttachmentVideoUnit.getId());
        String futureDate = ZonedDateTime.now().plusDays(1).format(DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ss.SSSXXX"));
        String hiddenPagesJson = slides.stream().map(slide -> "{\"slideId\": \"" + slide.getId() + "\", \"date\": \"" + futureDate + "\"}")
                .collect(Collectors.joining(",", "[", "]"));

        persistedAttachmentVideoUnit.setDescription("Rejected description");
        persistedAttachmentVideoUnit.setCompetencyLinks(Set.of());
        persistedAttachment.setName("Rejected attachment name");
        var attachmentUnitPart = createAttachmentVideoUnitPart(persistedAttachmentVideoUnit, AttachmentUpdateIntent.NO_FILE_CHANGE);
        var attachmentPart = new MockMultipartFile("attachment", "", MediaType.APPLICATION_JSON_VALUE, mapper.writeValueAsString(AttachmentDTO.of(persistedAttachment)).getBytes());
        var hiddenPagesPart = new MockMultipartFile("hiddenPages", "", MediaType.APPLICATION_JSON_VALUE, hiddenPagesJson.getBytes());
        var builder = MockMvcRequestBuilders
                .multipart(HttpMethod.PUT, "/api/lecture/lectures/" + lecture1.getId() + "/attachment-video-units/" + persistedAttachmentVideoUnit.getId()).file(attachmentUnitPart)
                .file(attachmentPart).file(hiddenPagesPart).contentType(MediaType.MULTIPART_FORM_DATA_VALUE);

        request.performMvcRequest(builder).andExpect(status().isBadRequest()).andExpect(jsonPath("$.errorKey").value("noVisiblePages"));

        AttachmentVideoUnit reloadedUnit = attachmentVideoUnitRepository.findOneWithCompetencyLinksById(persistedAttachmentVideoUnit.getId());
        Attachment reloadedAttachment = attachmentRepository.findById(persistedAttachment.getId()).orElseThrow();
        assertThat(reloadedUnit.getDescription()).isEqualTo(originalDescription);
        assertThat(reloadedAttachment.getName()).isEqualTo(originalAttachmentName);
        assertThat(reloadedUnit.getCompetencyLinks()).extracting(link -> link.getCompetency().getId()).containsExactlyInAnyOrderElementsOf(originalCompetencyIds);
        assertThat(slideRepository.findAllByAttachmentVideoUnitId(persistedAttachmentVideoUnit.getId())).allMatch(slide -> slide.getHidden() == null);
    }

    /**
     * A superseded slide belongs to an earlier file. It is not visible to students, so it must not count as the visible page that makes hiding every current slide valid.
     */
    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void hidingEveryCurrentSlideIsRejectedEvenWithAVisibleSupersededSlide() throws Exception {
        var createResult = request.performMvcRequest(buildCreateAttachmentVideoUnit(attachmentVideoUnit, attachment)).andExpect(status().isCreated()).andReturn();
        var persistedAttachmentVideoUnitDTO = mapper.readValue(createResult.getResponse().getContentAsString(), AttachmentVideoUnitDTO.class);
        long unitId = persistedAttachmentVideoUnitDTO.id();
        await().untilAsserted(() -> assertThat(slideRepository.findAllByAttachmentVideoUnitId(unitId)).hasSize(SLIDE_COUNT));
        List<Slide> currentSlides = slideRepository.findAllByAttachmentVideoUnitId(unitId);

        var supersededSlide = new Slide();
        supersededSlide.setAttachmentVideoUnit(attachmentVideoUnitRepository.findById(unitId).orElseThrow());
        supersededSlide.setSlideNumber(1);
        supersededSlide.setSlideImagePath("superseded_Slide_1.png");
        supersededSlide.setSuperseded(true);
        slideRepository.save(supersededSlide);

        var persistedAttachmentVideoUnit = attachmentVideoUnitRepository.findWithSlidesAndCompetenciesByIdElseThrow(unitId);
        var persistedAttachment = attachmentRepository.findById(persistedAttachmentVideoUnitDTO.attachment().id()).orElseThrow();
        String futureDate = ZonedDateTime.now().plusDays(1).format(DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ss.SSSXXX"));
        String hiddenPagesJson = currentSlides.stream().map(slide -> "{\"slideId\": \"" + slide.getId() + "\", \"date\": \"" + futureDate + "\"}")
                .collect(Collectors.joining(",", "[", "]"));
        var attachmentUnitPart = createAttachmentVideoUnitPart(persistedAttachmentVideoUnit, AttachmentUpdateIntent.NO_FILE_CHANGE);
        var attachmentPart = new MockMultipartFile("attachment", "", MediaType.APPLICATION_JSON_VALUE, mapper.writeValueAsString(AttachmentDTO.of(persistedAttachment)).getBytes());
        var hiddenPagesPart = new MockMultipartFile("hiddenPages", "", MediaType.APPLICATION_JSON_VALUE, hiddenPagesJson.getBytes());
        var builder = MockMvcRequestBuilders.multipart(HttpMethod.PUT, "/api/lecture/lectures/" + lecture1.getId() + "/attachment-video-units/" + unitId).file(attachmentUnitPart)
                .file(attachmentPart).file(hiddenPagesPart).contentType(MediaType.MULTIPART_FORM_DATA_VALUE);

        request.performMvcRequest(builder).andExpect(status().isBadRequest()).andExpect(jsonPath("$.errorKey").value("noVisiblePages"));

        assertThat(slideRepository.findAllByAttachmentVideoUnitId(unitId)).allMatch(slide -> slide.getHidden() == null);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void nullHiddenDatesAreTreatedAsVisible() throws Exception {
        var createResult = request.performMvcRequest(buildCreateAttachmentVideoUnit(attachmentVideoUnit, attachment)).andExpect(status().isCreated()).andReturn();
        var persistedAttachmentVideoUnit = mapper.readValue(createResult.getResponse().getContentAsString(), AttachmentVideoUnit.class);
        var persistedAttachment = persistedAttachmentVideoUnit.getAttachment();

        await().untilAsserted(() -> assertThat(slideRepository.findAllByAttachmentVideoUnitId(persistedAttachmentVideoUnit.getId())).hasSize(SLIDE_COUNT));
        String hiddenPagesJson = slideRepository.findAllByAttachmentVideoUnitId(persistedAttachmentVideoUnit.getId()).stream()
                .map(slide -> "{\"slideId\": \"" + slide.getId() + "\", \"date\": null}").collect(Collectors.joining(",", "[", "]"));
        var attachmentUnitPart = createAttachmentVideoUnitPart(persistedAttachmentVideoUnit, AttachmentUpdateIntent.NO_FILE_CHANGE);
        var attachmentPart = new MockMultipartFile("attachment", "", MediaType.APPLICATION_JSON_VALUE, mapper.writeValueAsString(AttachmentDTO.of(persistedAttachment)).getBytes());
        var hiddenPagesPart = new MockMultipartFile("hiddenPages", "", MediaType.APPLICATION_JSON_VALUE, hiddenPagesJson.getBytes());
        var builder = MockMvcRequestBuilders
                .multipart(HttpMethod.PUT, "/api/lecture/lectures/" + lecture1.getId() + "/attachment-video-units/" + persistedAttachmentVideoUnit.getId()).file(attachmentUnitPart)
                .file(attachmentPart).file(hiddenPagesPart).contentType(MediaType.MULTIPART_FORM_DATA_VALUE);

        request.performMvcRequest(builder).andExpect(status().isOk());
        assertThat(slideRepository.findAllByAttachmentVideoUnitId(persistedAttachmentVideoUnit.getId())).allMatch(slide -> slide.getHidden() == null);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void updateAttachmentVideoUnit_asInstructor_shouldKeepOrdering() throws Exception {
        persistAttachmentVideoUnitWithLecture();

        // Add a second lecture unit
        AttachmentVideoUnit attachmentVideoUnit = lectureUtilService.createAttachmentVideoUnit(lecture1, true);
        lecture1.addLectureUnit(attachmentVideoUnit);
        lecture1 = lectureRepository.save(lecture1);

        List<LectureUnit> orderedUnits = lecture1.getLectureUnits();
        int originalAttachmentVersion = attachmentVideoUnit.getAttachment().getVersion();

        // Updating the lecture unit should not influence order
        request.performMvcRequest(buildUpdateAttachmentVideoUnit(attachmentVideoUnit, attachmentVideoUnit.getAttachment())).andExpect(status().isOk());

        SecurityUtils.setAuthorizationObject();
        List<LectureUnit> updatedOrderedUnits = lectureRepository.findByIdWithLectureUnits(lecture1.getId()).orElseThrow().getLectureUnits();
        assertThat(updatedOrderedUnits).containsExactlyElementsOf(orderedUnits);
        AttachmentVideoUnit updatedAttachmentVideoUnit = attachmentVideoUnitRepository.findByIdElseThrow(attachmentVideoUnit.getId());
        assertThat(updatedAttachmentVideoUnit.getAttachment().getVersion()).isEqualTo(originalAttachmentVersion);
    }

    private void persistAttachmentVideoUnitWithLecture() {
        lecture1 = lectureRepository.findByIdWithLectureUnits(lecture1.getId()).orElseThrow();
        lecture1.addLectureUnit(this.attachmentVideoUnit);
        lecture1 = lectureRepository.saveAndFlush(lecture1);
        this.attachmentVideoUnit = (AttachmentVideoUnit) lectureRepository.findByIdWithLectureUnits(lecture1.getId()).orElseThrow().getLectureUnits().stream().findFirst()
                .orElseThrow();
    }

    @Test
    @WithMockUser(username = OTHER_PREFIX + "instructor42", roles = "USER")
    void updateAttachmentVideoUnit_notInstructorInCourse_shouldReturnForbidden() throws Exception {
        persistAttachmentVideoUnitWithLecture();
        request.performMvcRequest(buildUpdateAttachmentVideoUnit(attachmentVideoUnit, attachment)).andExpect(status().isForbidden());
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void updateAttachmentVideoUnit_withoutAttachment_shouldUpdateAttachmentVideoUnit() throws Exception {
        persistAttachmentVideoUnitWithLecture();
        request.performMvcRequest(buildUpdateAttachmentVideoUnit(attachmentVideoUnit, null)).andExpect(status().isOk());
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void updateAttachmentVideoUnitWithoutExistingAttachmentRequiresFileWhenAttachmentPartIsProvided() throws Exception {
        persistAttachmentVideoUnitWithLecture();

        request.performMvcRequest(buildUpdateAttachmentVideoUnit(attachmentVideoUnit, attachment)).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errorKey").value("fileRequiredForNewAttachment"));
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void getAttachmentVideoUnit_correctId_shouldReturnAttachmentVideoUnit() throws Exception {
        persistAttachmentVideoUnitWithLecture();

        this.attachmentVideoUnit.setAttachment(this.attachment);
        this.attachment.setAttachmentVideoUnit(this.attachmentVideoUnit);
        this.attachment = attachmentRepository.save(attachment);
        this.attachmentVideoUnit = this.attachmentVideoUnitRepository.save(this.attachmentVideoUnit);
        competencyUtilService.linkLectureUnitToCompetency(competency, attachmentVideoUnit);

        // 1. check the database call directly
        this.attachmentVideoUnit = this.attachmentVideoUnitRepository.findByIdElseThrow(this.attachmentVideoUnit.getId());
        assertThat(this.attachmentVideoUnit.getAttachment()).isEqualTo(this.attachment);

        // 2. check the REST call
        var attachmentVideoUnitDTO = request.get("/api/lecture/lectures/" + lecture1.getId() + "/attachment-video-units/" + this.attachmentVideoUnit.getId(), HttpStatus.OK,
                AttachmentVideoUnitDTO.class);
        assertThat(attachmentVideoUnitDTO.attachment().id()).isEqualTo(this.attachment.getId());
        assertThat(attachmentVideoUnitDTO.competencyLinks()).anyMatch(link -> Objects.equals(link.competency().id(), competency.getId()));
        // The PDF preview relies on the lightweight lecture reference when saving; the response must keep it
        assertThat(attachmentVideoUnitDTO.lecture()).isNotNull();
        assertThat(attachmentVideoUnitDTO.lecture().id()).isEqualTo(lecture1.getId());
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void deleteAttachmentVideoUnit_withAttachment_shouldDeleteAttachment() throws Exception {
        attachmentVideoUnit.setCompetencyLinks(Set.of(new CompetencyLectureUnitLink(competency, attachmentVideoUnit, 1)));
        var result = request.performMvcRequest(buildCreateAttachmentVideoUnit(attachmentVideoUnit, attachment)).andExpect(status().isCreated()).andReturn();
        var persistedAttachmentVideoUnit = mapper.readValue(result.getResponse().getContentAsString(), AttachmentVideoUnitDTO.class);
        assertThat(persistedAttachmentVideoUnit.id()).isNotNull();
        assertThat(slideRepository.findAllByAttachmentVideoUnitId(persistedAttachmentVideoUnit.id())).hasSize(0);
        var persistedEntity = attachmentVideoUnitRepository.findByIdElseThrow(persistedAttachmentVideoUnit.id());
        request.delete("/api/lecture/lectures/" + lecture1.getId() + "/lecture-units/" + persistedAttachmentVideoUnit.id(), HttpStatus.OK);
        request.get("/api/lecture/lectures/" + lecture1.getId() + "/attachment-video-units/" + persistedAttachmentVideoUnit.id(), HttpStatus.FORBIDDEN,
                AttachmentVideoUnitDTO.class);
        verify(competencyProgressApi, timeout(1000).times(1)).updateProgressForUpdatedLearningObjectAsync(eq(persistedEntity), eq(Optional.empty()));
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void handleStudentVersionFile_shouldUpdateAttachmentStudentVersion() throws Exception {
        // A unit whose slides are already split: creating one through the endpoint starts an asynchronous split, and the student version regeneration after it would race
        // the uploads below
        AttachmentVideoUnit splitUnit = lectureUtilService.createAttachmentVideoUnitWithSlidesAndFile(lecture1, 1, true);
        var persistedAttachmentVideoUnit = request.get("/api/lecture/lectures/" + lecture1.getId() + "/attachment-video-units/" + splitUnit.getId(), HttpStatus.OK,
                AttachmentVideoUnitDTO.class);
        assertThat(persistedAttachmentVideoUnit.id()).isNotNull();
        var persistedAttachment = persistedAttachmentVideoUnit.attachment();
        assertThat(persistedAttachment.id()).isNotNull();

        // Initial state - no student version
        assertThat(persistedAttachment.studentVersion()).isNull();

        // Create a student version file
        MockMultipartFile studentVersionFile = new MockMultipartFile("studentVersion", "student_version.pdf", "application/pdf",
                createAttachmentVideoUnitPdf("student version").getBytes());

        // Build request for adding student version
        MockMultipartHttpServletRequestBuilder builder = MockMvcRequestBuilders
                .multipart(HttpMethod.PUT, "/api/lecture/lectures/" + lecture1.getId() + "/attachment-video-units/" + persistedAttachmentVideoUnit.id() + "/student-version")
                .file(studentVersionFile).contentType(MediaType.MULTIPART_FORM_DATA_VALUE);

        // Perform request
        request.performMvcRequest(builder).andExpect(status().isOk());

        // Verify the student version was added
        var updatedAttachmentVideoUnit = request.get("/api/lecture/lectures/" + lecture1.getId() + "/attachment-video-units/" + persistedAttachmentVideoUnit.id(), HttpStatus.OK,
                AttachmentVideoUnitDTO.class);
        assertThat(updatedAttachmentVideoUnit.attachment().studentVersion()).isNotNull();
        assertThat(updatedAttachmentVideoUnit.attachment().studentVersion()).startsWith("attachments/attachment-video-units/" + persistedAttachmentVideoUnit.id() + "/student/");

        // Now update with a new student version to test replacement
        MockMultipartFile newStudentVersionFile = new MockMultipartFile("studentVersion", "updated_student_version.pdf", "application/pdf",
                createAttachmentVideoUnitPdf("updated student version").getBytes());

        // Build a new request to update the student version
        MockMultipartHttpServletRequestBuilder updateBuilder = MockMvcRequestBuilders
                .multipart(HttpMethod.PUT, "/api/lecture/lectures/" + lecture1.getId() + "/attachment-video-units/" + persistedAttachmentVideoUnit.id() + "/student-version")
                .file(newStudentVersionFile).contentType(MediaType.MULTIPART_FORM_DATA_VALUE);

        // Perform request again
        request.performMvcRequest(updateBuilder).andExpect(status().isOk());

        // Get the latest version
        var finalAttachmentVideoUnit = request.get("/api/lecture/lectures/" + lecture1.getId() + "/attachment-video-units/" + persistedAttachmentVideoUnit.id(), HttpStatus.OK,
                AttachmentVideoUnitDTO.class);

        // Verify the student version was updated
        assertThat(finalAttachmentVideoUnit.attachment().studentVersion()).isNotNull();
        // The path should still have the same base structure
        assertThat(finalAttachmentVideoUnit.attachment().studentVersion()).startsWith("attachments/attachment-video-units/" + persistedAttachmentVideoUnit.id() + "/student/");

        // Verify the file can be accessed
        String requestUrl = "%s%s".formatted(ARTEMIS_FILE_PATH_PREFIX, finalAttachmentVideoUnit.attachment().studentVersion());
        request.getFile(requestUrl, HttpStatus.OK);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void updateAttachmentUnit_withInvalidHiddenSlideDates_shouldReturnBadRequest() throws Exception {
        // First create an attachment video unit
        attachmentVideoUnit.setCompetencyLinks(Set.of(new CompetencyLectureUnitLink(competency, attachmentVideoUnit, 1)));
        var createResult = request.performMvcRequest(buildCreateAttachmentVideoUnit(attachmentVideoUnit, attachment)).andExpect(status().isCreated()).andReturn();
        var persistedAttachmentUnit = mapper.readValue(createResult.getResponse().getContentAsString(), AttachmentVideoUnitDTO.class);
        var persistedAttachment = persistedAttachmentUnit.attachment();

        // Wait for async operation to complete
        await().untilAsserted(() -> assertThat(slideRepository.findAllByAttachmentVideoUnitId(persistedAttachmentUnit.id())).hasSize(SLIDE_COUNT));

        // Create a hiddenPages JSON with past dates
        // @JsonFormat(pattern = "yyyy-MM-dd'T'HH:mm:ss.SSSXXX")
        ZonedDateTime pastDateTime = ZonedDateTime.now().minusDays(1);
        java.time.format.DateTimeFormatter formatter = java.time.format.DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ss.SSSXXX");
        String pastDate = pastDateTime.format(formatter);

        // The HiddenPageInfoDTO expects slideId as a String
        String hiddenPagesJson = "[{\"slideId\": \"1\", \"date\": \"" + pastDate + "\"}]";

        // Create multipart request parts
        var attachmentUnitPart = createAttachmentVideoUnitPart(persistedAttachmentUnit, AttachmentUpdateIntent.NO_FILE_CHANGE);
        var attachmentPart = new MockMultipartFile("attachment", "", MediaType.APPLICATION_JSON_VALUE, mapper.writeValueAsString(persistedAttachment).getBytes());
        var hiddenPagesPart = new MockMultipartFile("hiddenPages", "", MediaType.APPLICATION_JSON_VALUE, hiddenPagesJson.getBytes());

        // Build request with multipart
        var builder = MockMvcRequestBuilders.multipart(HttpMethod.PUT, "/api/lecture/lectures/" + lecture1.getId() + "/attachment-video-units/" + persistedAttachmentUnit.id())
                .file(attachmentUnitPart).file(attachmentPart).file(hiddenPagesPart).contentType(MediaType.MULTIPART_FORM_DATA_VALUE);

        // Should get a bad request due to invalid dates
        request.performMvcRequest(builder).andExpect(status().isBadRequest());

        // Now create a valid future date
        ZonedDateTime futureDateTime = ZonedDateTime.now().plusDays(1);
        String futureDate = futureDateTime.format(formatter);

        String validHiddenPagesJson = "[{\"slideId\": \"1\", \"date\": \"" + futureDate + "\"}]";

        // Create new multipart request parts with valid dates
        var validHiddenPagesPart = new MockMultipartFile("hiddenPages", "", MediaType.APPLICATION_JSON_VALUE, validHiddenPagesJson.getBytes());

        // Build valid request
        var validBuilder = MockMvcRequestBuilders.multipart(HttpMethod.PUT, "/api/lecture/lectures/" + lecture1.getId() + "/attachment-video-units/" + persistedAttachmentUnit.id())
                .file(attachmentUnitPart).file(attachmentPart).file(validHiddenPagesPart).contentType(MediaType.MULTIPART_FORM_DATA_VALUE);

        // Should succeed with valid dates
        request.performMvcRequest(validBuilder).andExpect(status().isOk());
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void updateAttachmentUnit_withForeverHiddenSlideDates_shouldSucceed() throws Exception {
        // First create an attachment video unit
        attachmentVideoUnit.setCompetencyLinks(Set.of(new CompetencyLectureUnitLink(competency, attachmentVideoUnit, 1)));
        var createResult = request.performMvcRequest(buildCreateAttachmentVideoUnit(attachmentVideoUnit, attachment)).andExpect(status().isCreated()).andReturn();
        var persistedAttachmentUnit = mapper.readValue(createResult.getResponse().getContentAsString(), AttachmentVideoUnitDTO.class);
        var persistedAttachment = persistedAttachmentUnit.attachment();

        // Wait for async operation to complete
        await().untilAsserted(() -> assertThat(slideRepository.findAllByAttachmentVideoUnitId(persistedAttachmentUnit.id())).hasSize(SLIDE_COUNT));

        String foreverDate = "9999-12-31T23:59:59.999+02:00";

        // Also, looking at HiddenPageInfoDTO, the field is called "slideId", not "page"
        String hiddenPagesJson = "[{\"slideId\": \"1\", \"date\": \"" + foreverDate + "\"}]";

        // Create multipart request parts
        var attachmentUnitPart = createAttachmentVideoUnitPart(persistedAttachmentUnit, AttachmentUpdateIntent.NO_FILE_CHANGE);
        var attachmentPart = new MockMultipartFile("attachment", "", MediaType.APPLICATION_JSON_VALUE, mapper.writeValueAsString(persistedAttachment).getBytes());
        var hiddenPagesPart = new MockMultipartFile("hiddenPages", "", MediaType.APPLICATION_JSON_VALUE, hiddenPagesJson.getBytes());

        // Build request with multipart
        var builder = MockMvcRequestBuilders.multipart(HttpMethod.PUT, "/api/lecture/lectures/" + lecture1.getId() + "/attachment-video-units/" + persistedAttachmentUnit.id())
                .file(attachmentUnitPart).file(attachmentPart).file(hiddenPagesPart).contentType(MediaType.MULTIPART_FORM_DATA_VALUE);

        // Should succeed with "forever" dates
        request.performMvcRequest(builder).andExpect(status().isOk());
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void updateAttachmentUnit_withInvalidHiddenSlidesDatesFormat_shouldReturnBadRequest() throws Exception {
        // First create an attachment video unit
        attachmentVideoUnit.setCompetencyLinks(Set.of(new CompetencyLectureUnitLink(competency, attachmentVideoUnit, 1)));
        var createResult = request.performMvcRequest(buildCreateAttachmentVideoUnit(attachmentVideoUnit, attachment)).andExpect(status().isCreated()).andReturn();
        var persistedAttachmentVideoUnit = mapper.readValue(createResult.getResponse().getContentAsString(), AttachmentVideoUnitDTO.class);
        var persistedAttachment = persistedAttachmentVideoUnit.attachment();

        // Wait for async operation to complete
        await().untilAsserted(() -> assertThat(slideRepository.findAllByAttachmentVideoUnitId(persistedAttachmentVideoUnit.id())).hasSize(SLIDE_COUNT));

        // Create a hiddenPages JSON with past dates using the correct format
        // The format should be exactly "yyyy-MM-dd'T'HH:mm:ss.SSSXXX" (without the timezone ID in brackets)
        DateTimeFormatter formatter = DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ss.SSSXXX");
        ZonedDateTime pastDateTime = ZonedDateTime.now().minusDays(1);
        String pastDate = pastDateTime.format(formatter);

        // Use the correct property name 'slideId' instead of 'page'
        String hiddenPagesJson = "[{\"slideId\": \"1\", \"date\": \"" + pastDate + "\"}]";

        // Create multipart request parts
        var attachmentUnitPart = createAttachmentVideoUnitPart(persistedAttachmentVideoUnit, AttachmentUpdateIntent.NO_FILE_CHANGE);
        var attachmentPart = new MockMultipartFile("attachment", "", MediaType.APPLICATION_JSON_VALUE, mapper.writeValueAsString(persistedAttachment).getBytes());
        var hiddenPagesPart = new MockMultipartFile("hiddenPages", "", MediaType.APPLICATION_JSON_VALUE, hiddenPagesJson.getBytes());

        // Build request with multipart
        var builder = MockMvcRequestBuilders.multipart(HttpMethod.PUT, "/api/lecture/lectures/" + lecture1.getId() + "/attachment-video-units/" + persistedAttachmentVideoUnit.id())
                .file(attachmentUnitPart).file(attachmentPart).file(hiddenPagesPart).contentType(MediaType.MULTIPART_FORM_DATA_VALUE);

        // Should get a bad request due to invalid dates (dates in the past)
        request.performMvcRequest(builder).andExpect(status().isBadRequest());

        // Now create a valid future date
        ZonedDateTime futureDateTime = ZonedDateTime.now().plusDays(1);
        String futureDate = futureDateTime.format(formatter);
        String validHiddenPagesJson = "[{\"slideId\": \"1\", \"date\": \"" + futureDate + "\"}]";

        // Create new multipart request parts with valid dates
        var validHiddenPagesPart = new MockMultipartFile("hiddenPages", "", MediaType.APPLICATION_JSON_VALUE, validHiddenPagesJson.getBytes());

        // Build valid request
        var validBuilder = MockMvcRequestBuilders
                .multipart(HttpMethod.PUT, "/api/lecture/lectures/" + lecture1.getId() + "/attachment-video-units/" + persistedAttachmentVideoUnit.id()).file(attachmentUnitPart)
                .file(attachmentPart).file(validHiddenPagesPart).contentType(MediaType.MULTIPART_FORM_DATA_VALUE);

        // Should succeed with valid dates
        request.performMvcRequest(validBuilder).andExpect(status().isOk());
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void createAttachmentVideoUnit_malformedYouTubeUrl_shouldReturnInvalidYouTubeUrl() throws Exception {
        attachmentVideoUnit.setVideoSource("https://youtube.com/watch?v=shortid");
        request.performMvcRequest(buildCreateAttachmentVideoUnit(attachmentVideoUnit, attachment)).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errorKey").value("invalidYouTubeUrl"));
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void createAttachmentVideoUnit_wellFormedYouTubeUrl_shouldCreate() throws Exception {
        attachmentVideoUnit.setVideoSource("https://www.youtube.com/watch?v=dQw4w9WgXcQ");
        request.performMvcRequest(buildCreateAttachmentVideoUnit(attachmentVideoUnit, attachment)).andExpect(status().isCreated());
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void createAttachmentVideoUnit_nonYouTubeUrl_shouldCreate() throws Exception {
        attachmentVideoUnit.setVideoSource("https://vimeo.com/123456789");
        request.performMvcRequest(buildCreateAttachmentVideoUnit(attachmentVideoUnit, attachment)).andExpect(status().isCreated());
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void updateAttachmentVideoUnit_malformedYouTubeUrl_shouldReturnInvalidYouTubeUrl() throws Exception {
        persistAttachmentVideoUnitWithLecture();
        attachmentVideoUnit.setVideoSource("https://youtube.com/watch?v=shortid");
        request.performMvcRequest(buildUpdateAttachmentVideoUnit(attachmentVideoUnit, attachment)).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errorKey").value("invalidYouTubeUrl"));
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void updateAttachmentVideoUnit_wellFormedYouTubeUrl_shouldUpdate() throws Exception {
        persistAttachmentVideoUnitWithLecture();
        attachmentVideoUnit.setVideoSource("https://www.youtube.com/watch?v=dQw4w9WgXcQ");
        request.performMvcRequest(buildUpdateAttachmentVideoUnit(attachmentVideoUnit, null)).andExpect(status().isOk());
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void updateAttachmentVideoUnit_nonYouTubeUrl_shouldUpdate() throws Exception {
        persistAttachmentVideoUnitWithLecture();
        attachmentVideoUnit.setVideoSource("https://vimeo.com/123456789");
        request.performMvcRequest(buildUpdateAttachmentVideoUnit(attachmentVideoUnit, null)).andExpect(status().isOk());
    }

    // The videoSource is rendered into an <iframe src> for every viewer of the lecture, so a scheme that would execute
    // there is refused on the way in. Without this the client would be the only thing standing between an editor and
    // stored script execution in a student's session.
    @ParameterizedTest
    @ValueSource(strings = { "javascript:alert(1)", "JavaScript:alert(1)", "data:text/html;base64,PHNjcmlwdD5hbGVydCgxKTwvc2NyaXB0Pg==", "vbscript:msgbox(1)",
            "file:///etc/passwd" })
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void createAttachmentVideoUnit_nonEmbeddableScheme_shouldReturnBadRequest(String videoSource) throws Exception {
        attachmentVideoUnit.setVideoSource(videoSource);
        request.performMvcRequest(buildCreateAttachmentVideoUnit(attachmentVideoUnit, attachment)).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errorKey").value("invalidVideoSourceScheme"));
    }

    @ParameterizedTest
    @ValueSource(strings = { "javascript:alert(1)", "data:text/html,<script>alert(1)</script>" })
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void updateAttachmentVideoUnit_nonEmbeddableScheme_shouldReturnBadRequest(String videoSource) throws Exception {
        persistAttachmentVideoUnitWithLecture();
        attachmentVideoUnit.setVideoSource(videoSource);
        request.performMvcRequest(buildUpdateAttachmentVideoUnit(attachmentVideoUnit, null)).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errorKey").value("invalidVideoSourceScheme"));
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void createAttachmentVideoUnit_httpUrl_shouldCreate() throws Exception {
        attachmentVideoUnit.setVideoSource("http://live.rbg.tum.de/w/course/1");
        request.performMvcRequest(buildCreateAttachmentVideoUnit(attachmentVideoUnit, attachment)).andExpect(status().isCreated());
    }

    // A browser strips tabs and line breaks out of a URL before parsing it, so a scheme split across one of them
    // reaches the page whole. The scheme check has to see what the browser will see.
    @ParameterizedTest
    @ValueSource(strings = { "java\nscript:alert(1)", "java\tscript:alert(1)", "java\rscript:alert(1)", " javascript:alert(1)" })
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void createAttachmentVideoUnit_schemeHiddenByControlCharacters_shouldReturnBadRequest(String videoSource) throws Exception {
        attachmentVideoUnit.setVideoSource(videoSource);
        request.performMvcRequest(buildCreateAttachmentVideoUnit(attachmentVideoUnit, attachment)).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errorKey").value("invalidVideoSourceScheme"));
    }

    // Validating the scheme must not turn into validating the whole URL. A recording link with a space or an umlaut in
    // its path is ordinary, was always accepted, and has nothing to do with the scheme.
    @ParameterizedTest
    @ValueSource(strings = { "https://live.rbg.tum.de/w/Einführung in die Informatik/1", "https://live.rbg.tum.de/w/Übung/1", "https://example.org/a b c.mp4",
            "https://example.org/video.mp4 " })
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void createAttachmentVideoUnit_urlNeedingEncoding_shouldCreate(String videoSource) throws Exception {
        attachmentVideoUnit.setVideoSource(videoSource);
        request.performMvcRequest(buildCreateAttachmentVideoUnit(attachmentVideoUnit, attachment)).andExpect(status().isCreated());
    }

}
