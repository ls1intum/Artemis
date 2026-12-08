package de.tum.cit.aet.artemis.lecture;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.anonymous;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.time.ZonedDateTime;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import org.apache.commons.io.FileUtils;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.UserRequestPostProcessor;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import com.jayway.jsonpath.JsonPath;

import de.tum.cit.aet.artemis.core.util.FilePathConverter;
import de.tum.cit.aet.artemis.lecture.domain.AttachmentVideoUnit;
import de.tum.cit.aet.artemis.lecture.domain.InteractiveSlides;
import de.tum.cit.aet.artemis.lecture.domain.Lecture;
import de.tum.cit.aet.artemis.lecture.repository.InteractiveSlidesRepository;
import de.tum.cit.aet.artemis.lecture.service.InteractiveSlidesTokenService;
import de.tum.cit.aet.artemis.lecture.test_repository.AttachmentVideoUnitTestRepository;
import de.tum.cit.aet.artemis.lecture.util.LectureUtilService;
import de.tum.cit.aet.artemis.shared.base.AbstractSpringIntegrationIndependentTest;

/**
 * The delivery of interactive HTML slides, from the upload by an editor to the files a sandboxed frame loads with nothing but a token in the path. The mock user of a test is
 * the editor, and a student is added to a request where the test needs one.
 */
class InteractiveSlidesIntegrationTest extends AbstractSpringIntegrationIndependentTest {

    private static final String TEST_PREFIX = "interactiveslides";

    private static final String OTHER_PREFIX = TEST_PREFIX + "other";

    private static final String EDITOR = TEST_PREFIX + "editor1";

    private static final String ENTRY_PATH = "s/deck";

    private static final String PLACEHOLDER = "/__artemis_deck__/";

    private static final String SERVED_PREFIX = "/api/lecture/public/interactive-slides/";

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private LectureUtilService lectureUtilService;

    @Autowired
    private InteractiveSlidesRepository interactiveSlidesRepository;

    @Autowired
    private InteractiveSlidesTokenService tokenService;

    @Autowired
    private AttachmentVideoUnitTestRepository attachmentVideoUnitRepository;

    private AttachmentVideoUnit unit;

    private Lecture lecture;

    @BeforeEach
    void initTestCase() {
        userUtilService.addUsers(TEST_PREFIX, 2, 1, 1, 1);
        lecture = lectureUtilService.createEnrolledCourseWithLecture(TEST_PREFIX, true);
        // Created after the course, so the enrollment above does not include them
        userUtilService.createAndSaveUser(OTHER_PREFIX + "student42");
        unit = lectureUtilService.createAttachmentVideoUnitWithoutAttachment(lecture);
    }

    private static UserRequestPostProcessor asUser(String login) {
        return user(login).roles("USER");
    }

    private String slidesPath() {
        return slidesPath(lecture.getId(), unit.getId());
    }

    private static String slidesPath(long lectureId, long unitId) {
        return "/api/lecture/lectures/" + lectureId + "/attachment-video-units/" + unitId + "/interactive-slides";
    }

    private static MockMultipartFile upload(String filename, Map<String, String> files) throws IOException {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        try (ZipOutputStream zip = new ZipOutputStream(bytes)) {
            for (var file : files.entrySet()) {
                zip.putNextEntry(new ZipEntry(file.getKey()));
                zip.write(file.getValue().getBytes(StandardCharsets.UTF_8));
                zip.closeEntry();
            }
        }
        return new MockMultipartFile("file", filename, "application/zip", bytes.toByteArray());
    }

    private static MockMultipartFile upload(Map<String, String> files) throws IOException {
        return upload("deck.zip", files);
    }

    private static Map<String, String> sampleDeck() {
        Map<String, String> files = new LinkedHashMap<>();
        files.put("index.html", "<!doctype html><html><head><script type=\"module\" src=\"" + PLACEHOLDER + "assets/app.js\"></script></head><body>deck</body></html>");
        files.put("assets/app.js", "const base = \"" + PLACEHOLDER + "\"; export default base;");
        files.put("assets/logo.png", "not really a png");
        return files;
    }

    private void uploadAsEditor(Map<String, String> files) throws Exception {
        mockMvc.perform(multipart(slidesPath()).file(upload(files)).param("entryPath", ENTRY_PATH)).andExpect(status().isOk()).andExpect(jsonPath("$.entryPath").value(ENTRY_PATH));
    }

    /**
     * The address of the start page that the server gives a user.
     */
    private String addressFor(String login) throws Exception {
        MvcResult result = mockMvc.perform(get(slidesPath()).with(asUser(login))).andExpect(status().isOk()).andReturn();
        return JsonPath.read(result.getResponse().getContentAsString(), "$.url");
    }

    private static String rootOf(String address) {
        return address.substring(0, address.length() - ENTRY_PATH.length());
    }

    private InteractiveSlides storedSlides() {
        return interactiveSlidesRepository.findByAttachmentVideoUnitId(unit.getId()).orElseThrow();
    }

    @Test
    @WithMockUser(username = EDITOR, roles = "USER")
    void aStudentOfTheCourseSeesNothingBeforeAnUpload() throws Exception {
        mockMvc.perform(get(slidesPath()).with(asUser(TEST_PREFIX + "student1"))).andExpect(status().isNoContent());
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void aStudentCannotUpload() throws Exception {
        mockMvc.perform(multipart(slidesPath()).file(upload(sampleDeck()))).andExpect(status().isForbidden());

        assertThat(interactiveSlidesRepository.findByAttachmentVideoUnitId(unit.getId())).isEmpty();
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "tutor1", roles = "USER")
    void aTutorCannotUpload() throws Exception {
        mockMvc.perform(multipart(slidesPath()).file(upload(sampleDeck()))).andExpect(status().isForbidden());
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void aStudentCannotRemove() throws Exception {
        mockMvc.perform(delete(slidesPath())).andExpect(status().isForbidden());
    }

    @Test
    @WithMockUser(username = EDITOR, roles = "USER")
    void anEditorUploadsReplacesAndRemovesTheSlides() throws Exception {
        uploadAsEditor(sampleDeck());
        String firstVersion = storedSlides().getVersion();
        String firstAddress = addressFor(TEST_PREFIX + "student1");

        Map<String, String> second = sampleDeck();
        second.put("assets/extra.js", "export const extra = 1;");
        uploadAsEditor(second);
        InteractiveSlides stored = storedSlides();
        String secondAddress = addressFor(TEST_PREFIX + "student1");

        assertThat(stored.getVersion()).isNotEqualTo(firstVersion);
        assertThat(stored.getFileCount()).isEqualTo(4);
        assertThat(Files.isRegularFile(FilePathConverter.getInteractiveSlidesVersionFileSystemPath(unit.getId(), stored.getVersion()).resolve("assets/extra.js"))).isTrue();
        // The link of the replaced version is dead at once, though its files are only deleted after a grace period.
        mockMvc.perform(get(firstAddress).with(anonymous())).andExpect(status().isNotFound());
        mockMvc.perform(get(secondAddress).with(anonymous())).andExpect(status().isOk());

        mockMvc.perform(delete(slidesPath())).andExpect(status().isNoContent());

        assertThat(interactiveSlidesRepository.findByAttachmentVideoUnitId(unit.getId())).isEmpty();
        mockMvc.perform(get(secondAddress).with(anonymous())).andExpect(status().isNotFound());
        mockMvc.perform(get(slidesPath()).with(asUser(TEST_PREFIX + "student1"))).andExpect(status().isNoContent());
    }

    @Test
    @WithMockUser(username = EDITOR, roles = "USER")
    void servesTheFilesOfTheSlidesInTheSandboxWithTheBasePathOfTheirAddress() throws Exception {
        uploadAsEditor(sampleDeck());
        String address = addressFor(TEST_PREFIX + "student1");
        String root = rootOf(address);
        assertThat(root).startsWith(SERVED_PREFIX).endsWith("/");

        // The frame has an opaque origin and sends no cookie, so every request here is anonymous. The token in the path is all it has, and it is enough.
        MvcResult page = mockMvc.perform(get(address).with(anonymous())).andExpect(status().isOk()).andExpect(header().string("Content-Type", "text/html;charset=UTF-8"))
                .andExpect(header().string("Referrer-Policy", "no-referrer")).andReturn();
        String html = page.getResponse().getContentAsString();
        assertThat(html).doesNotContain(PLACEHOLDER).contains("src=\"" + root + "assets/app.js\"");
        assertThat(page.getResponse().getHeader("Content-Security-Policy")).startsWith("sandbox allow-scripts").doesNotContain("allow-same-origin");

        mockMvc.perform(get(root + "assets/app.js").header("Origin", "null").with(anonymous())).andExpect(status().isOk())
                .andExpect(header().string("Content-Type", "text/javascript;charset=UTF-8")).andExpect(header().string("Access-Control-Allow-Origin", "*"))
                .andExpect(content().string("const base = \"" + root + "\"; export default base;"));
        mockMvc.perform(get(root + "assets/logo.png").with(anonymous())).andExpect(status().isOk()).andExpect(header().string("Content-Type", "image/png"));
        // A route of the deck is answered by its start page, a missing file is a 404
        mockMvc.perform(get(root + "s/deck/presenter").with(anonymous())).andExpect(status().isOk());
        mockMvc.perform(get(root + "assets/missing.js").with(anonymous())).andExpect(status().isNotFound());
    }

    @Test
    @WithMockUser(username = EDITOR, roles = "USER")
    void theAddressOfAStudentCarriesATokenForThatUnitAndVersion() throws Exception {
        uploadAsEditor(sampleDeck());
        String address = addressFor(TEST_PREFIX + "student1");
        String token = address.substring(SERVED_PREFIX.length()).split("/")[0];

        var access = tokenService.verify(token, Instant.now()).orElseThrow();

        assertThat(access.attachmentVideoUnitId()).isEqualTo(unit.getId());
        assertThat(access.version()).isEqualTo(storedSlides().getVersion());
    }

    @Test
    @WithMockUser(username = EDITOR, roles = "USER")
    void refusesATokenThatDoesNotGrantTheFiles() throws Exception {
        uploadAsEditor(sampleDeck());
        String version = storedSlides().getVersion();

        mockMvc.perform(get(SERVED_PREFIX + "not-a-token/index.html").with(anonymous())).andExpect(status().isForbidden());
        // A genuine token for the unit that names a version that is not the current one
        String stale = tokenService.issue(unit.getId(), "00000000-0000-0000-0000-000000000000", Instant.now());
        mockMvc.perform(get(SERVED_PREFIX + stale + "/index.html").with(anonymous())).andExpect(status().isNotFound());
        // A genuine token for another unit does not open the files of this unit
        String foreign = tokenService.issue(unit.getId() + 1000, version, Instant.now());
        mockMvc.perform(get(SERVED_PREFIX + foreign + "/index.html").with(anonymous())).andExpect(status().isNotFound());
        // An expired token
        String expired = tokenService.issue(unit.getId(), version, Instant.now().minusSeconds(24 * 3600));
        mockMvc.perform(get(SERVED_PREFIX + expired + "/index.html").with(anonymous())).andExpect(status().isForbidden());
    }

    @Test
    @WithMockUser(username = EDITOR, roles = "USER")
    void doesNotServeFilesOutsideTheBundle() throws Exception {
        uploadAsEditor(sampleDeck());
        String root = rootOf(addressFor(TEST_PREFIX + "student1"));
        Path unitDirectory = FilePathConverter.getInteractiveSlidesUnitFileSystemPath(unit.getId());
        FileUtils.writeStringToFile(unitDirectory.resolve("secret.js").toFile(), "secret-content", StandardCharsets.UTF_8);

        for (String path : new String[] { "..%2fsecret.js", "%2e%2e/secret.js", "assets/..%5c..%5csecret.js", "assets/%2e%2e/%2e%2e/secret.js" }) {
            MvcResult result = mockMvc.perform(get(root + path).with(anonymous())).andReturn();
            assertThat(result.getResponse().getContentAsString()).as(path).doesNotContain("secret-content");
        }
    }

    @Test
    @WithMockUser(username = EDITOR, roles = "USER")
    void aUserOutsideTheCourseGetsNoAddress() throws Exception {
        mockMvc.perform(get(slidesPath()).with(asUser(OTHER_PREFIX + "student42"))).andExpect(status().isForbidden());
    }

    @Test
    @WithMockUser(username = EDITOR, roles = "USER")
    void aStudentDoesNotGetTheSlidesOfAnUnreleasedUnit() throws Exception {
        uploadAsEditor(sampleDeck());
        unit.setReleaseDate(ZonedDateTime.now().plusDays(1));
        attachmentVideoUnitRepository.save(unit);

        mockMvc.perform(get(slidesPath()).with(asUser(TEST_PREFIX + "student1"))).andExpect(status().isForbidden());
        // The editor still gets the address, to check the slides before the release
        mockMvc.perform(get(slidesPath())).andExpect(status().isOk());
    }

    @Test
    @WithMockUser(username = EDITOR, roles = "USER")
    void refusesAnArchiveThatIsNotAWellFormedBundle() throws Exception {
        Map<String, String> traversal = new LinkedHashMap<>(sampleDeck());
        traversal.put("../evil.js", "evil");
        mockMvc.perform(multipart(slidesPath()).file(upload(traversal))).andExpect(status().isBadRequest()).andExpect(jsonPath("$.errorKey").value("interactiveSlidesInvalidPath"));

        Map<String, String> executable = new LinkedHashMap<>(sampleDeck());
        executable.put("assets/run.exe", "MZ");
        mockMvc.perform(multipart(slidesPath()).file(upload(executable))).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errorKey").value("interactiveSlidesUnsupportedFileType"));

        mockMvc.perform(multipart(slidesPath()).file(upload(Map.of("index.html", "<script src=\"/assets/app.js\"></script>")))).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errorKey").value("interactiveSlidesRootAbsoluteUrls"));
        mockMvc.perform(multipart(slidesPath()).file(new MockMultipartFile("file", "deck.zip", "application/zip", "not a zip".getBytes(StandardCharsets.UTF_8))))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.errorKey").value("interactiveSlidesInvalidArchive"));
        mockMvc.perform(multipart(slidesPath()).file(upload("deck.pdf", sampleDeck()))).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errorKey").value("interactiveSlidesZipRequired"));
        mockMvc.perform(multipart(slidesPath()).file(upload(sampleDeck())).param("entryPath", "../index.html")).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errorKey").value("interactiveSlidesInvalidEntryPath"));
        mockMvc.perform(multipart(slidesPath()).file(upload(sampleDeck())).param("entryPath", "missing.html")).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errorKey").value("interactiveSlidesEntryPathMissing"));

        assertThat(interactiveSlidesRepository.findByAttachmentVideoUnitId(unit.getId())).isEmpty();
    }

    @Test
    @WithMockUser(username = EDITOR, roles = "USER")
    void aRefusedReplacementKeepsTheSlidesThatWereThere() throws Exception {
        uploadAsEditor(sampleDeck());
        String version = storedSlides().getVersion();

        mockMvc.perform(multipart(slidesPath()).file(upload(Map.of("assets/app.js", "x")))).andExpect(status().isBadRequest());

        assertThat(storedSlides().getVersion()).isEqualTo(version);
    }

    @Test
    @WithMockUser(username = EDITOR, roles = "USER")
    void aUnitThatDoesNotBelongToTheLectureIsRefused() throws Exception {
        Lecture otherLecture = lectureUtilService.createLecture(lecture.getCourse());

        mockMvc.perform(get(slidesPath(otherLecture.getId(), unit.getId()))).andExpect(status().isBadRequest());
        mockMvc.perform(multipart(slidesPath(otherLecture.getId(), unit.getId())).file(upload(sampleDeck()))).andExpect(status().isBadRequest());
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void deletingTheLectureUnitRemovesItsSlides() throws Exception {
        uploadAsEditor(sampleDeck());
        String address = addressFor(TEST_PREFIX + "student1");

        mockMvc.perform(delete("/api/lecture/lectures/" + lecture.getId() + "/lecture-units/" + unit.getId())).andExpect(status().isOk());

        assertThat(interactiveSlidesRepository.findByAttachmentVideoUnitId(unit.getId())).isEmpty();
        mockMvc.perform(get(address).with(anonymous())).andExpect(status().isNotFound());
    }

    @Test
    @WithMockUser(username = EDITOR, roles = "USER")
    void slidesUploadedWithoutAStartPageOpenAtTheStartPageOfTheBundle() throws Exception {
        mockMvc.perform(multipart(slidesPath()).file(upload(sampleDeck()))).andExpect(status().isOk()).andExpect(jsonPath("$.entryPath").doesNotExist())
                .andExpect(jsonPath("$.uploadedDate").exists());
        assertThat(storedSlides().getEntryPath()).isNull();

        MvcResult result = mockMvc.perform(get(slidesPath()).with(asUser(TEST_PREFIX + "student1"))).andExpect(status().isOk()).andReturn();
        String address = JsonPath.read(result.getResponse().getContentAsString(), "$.url");
        assertThat(address).startsWith(SERVED_PREFIX).endsWith("/");
        mockMvc.perform(get(address).with(anonymous())).andExpect(status().isOk());
    }

    @Test
    @WithMockUser(username = EDITOR, roles = "USER")
    void slidesRemovedAndUploadedAgainAreServedFromTheNewUpload() throws Exception {
        uploadAsEditor(sampleDeck());
        String firstVersion = storedSlides().getVersion();
        mockMvc.perform(delete(slidesPath())).andExpect(status().isNoContent());

        uploadAsEditor(sampleDeck());

        InteractiveSlides stored = storedSlides();
        assertThat(stored.getVersion()).isNotEqualTo(firstVersion);
        // The deletion of the removed upload is scheduled for its own directory, so the new upload next to it is not touched
        assertThat(FilePathConverter.getInteractiveSlidesVersionFileSystemPath(unit.getId(), stored.getVersion()).resolve("index.html")).exists();
        mockMvc.perform(get(addressFor(TEST_PREFIX + "student1")).with(anonymous())).andExpect(status().isOk());
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void deletingTheLectureRemovesTheSlidesOfItsUnits() throws Exception {
        uploadAsEditor(sampleDeck());
        String address = addressFor(TEST_PREFIX + "student1");

        mockMvc.perform(delete("/api/lecture/lectures/" + lecture.getId())).andExpect(status().isOk());

        assertThat(interactiveSlidesRepository.findByAttachmentVideoUnitId(unit.getId())).isEmpty();
        mockMvc.perform(get(address).with(anonymous())).andExpect(status().isNotFound());
    }
}
