package de.tum.cit.aet.artemis.lecture;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.io.ByteArrayInputStream;
import java.io.InputStream;
import java.time.Duration;
import java.time.ZonedDateTime;
import java.util.List;
import java.util.Optional;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.web.servlet.MockMvc;

import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ObjectNode;

import de.tum.cit.aet.artemis.core.service.distributed.local.LocalDataProviderService;
import de.tum.cit.aet.artemis.lecture.domain.AttachmentUpdateIntent;
import de.tum.cit.aet.artemis.lecture.domain.AttachmentVideoUnit;
import de.tum.cit.aet.artemis.lecture.domain.Lecture;
import de.tum.cit.aet.artemis.lecture.domain.TumLiveRecordingCleanup;
import de.tum.cit.aet.artemis.lecture.repository.TumLiveRecordingCleanupRepository;
import de.tum.cit.aet.artemis.lecture.repository.TumLiveUnitUploadRepository;
import de.tum.cit.aet.artemis.lecture.service.LectureImportService;
import de.tum.cit.aet.artemis.lecture.service.TumLiveUploadService;
import de.tum.cit.aet.artemis.lecture.test_repository.AttachmentVideoUnitTestRepository;
import de.tum.cit.aet.artemis.lecture.test_repository.LectureTestRepository;
import de.tum.cit.aet.artemis.lecture.util.LectureUtilService;
import de.tum.cit.aet.artemis.shared.base.AbstractSpringIntegrationIndependentTest;
import de.tum.cit.aet.artemis.videosource.api.GocastBindingApi;
import de.tum.cit.aet.artemis.videosource.dto.GocastRecordingDTO;
import de.tum.cit.aet.artemis.videosource.dto.GocastUploadConnectionDTO;
import de.tum.cit.aet.artemis.videosource.dto.GocastUploadTargetDTO;

class TumLiveUploadIntegrationTest extends AbstractSpringIntegrationIndependentTest {

    private static final String TEST_PREFIX = "tumliveupload";

    private static final String WATCH_PAGE = "https://tum.live/w/algo/55";

    private static final String YOUTUBE = "https://www.youtube.com/watch?v=dQw4w9WgXcQ";

    @Autowired
    private Optional<GocastBindingApi> gocastBindingApi;

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private LectureUtilService lectureUtilService;

    @Autowired
    private AttachmentVideoUnitTestRepository attachmentVideoUnitRepository;

    @Autowired
    private TumLiveUnitUploadRepository uploadRepository;

    @Autowired
    private TumLiveRecordingCleanupRepository cleanupRepository;

    @Autowired
    private JsonMapper mapper;

    @Autowired
    private LectureTestRepository lectureRepository;

    @Autowired
    private LectureImportService lectureImportService;

    private Lecture lecture;

    private AttachmentVideoUnit unit;

    @BeforeEach
    void initTestCase() {
        userUtilService.addUsers(TEST_PREFIX, 1, 0, 1, 1);
        lecture = lectureUtilService.createEnrolledCourseWithLecture(TEST_PREFIX, true);
        unit = lectureUtilService.createAttachmentVideoUnitWithoutAttachment(lecture);
        unit.setVideoSource(null);
        unit = attachmentVideoUnitRepository.saveWithVideoSource(unit);
    }

    private String videoSource() {
        return attachmentVideoUnitRepository.findById(unit.getId()).orElseThrow().getVideoSource();
    }

    private boolean queued(String ref) {
        return cleanupRepository.findAll().stream().map(TumLiveRecordingCleanup::getExternalRef).anyMatch(ref::equals);
    }

    private String ref(String name) {
        return name + "-" + unit.getId() + "-reference";
    }

    @Test
    void firstUploadIsAttachedToAUnitWithoutVideo() {
        var now = ZonedDateTime.now();
        var started = uploadRepository.startPending(unit.getId(), 17, 23, "algo", ref("first"), now);
        var repeated = uploadRepository.startPending(unit.getId(), 17, 23, "algo", ref("other"), now);
        assertThat(repeated.getPendingRef()).as("one pending upload per unit").isEqualTo(started.getPendingRef());
        uploadRepository.recordPendingStream(unit.getId(), ref("first"), 55);

        assertThat(uploadRepository.attachPending(unit.getId(), ref("first"), WATCH_PAGE, now)).isTrue();

        assertThat(videoSource()).isEqualTo(WATCH_PAGE);
        var upload = uploadRepository.findByLectureUnitId(unit.getId()).orElseThrow();
        assertThat(upload.getCurrentRef()).isEqualTo(ref("first"));
        assertThat(upload.getCurrentStreamId()).isEqualTo(55);
        assertThat(upload.getPendingRef()).isNull();
        assertThat(queued(ref("first"))).isFalse();
    }

    @Test
    void onlyTheFirstTransferOfAReferenceCanRecordItsStream() {
        var now = ZonedDateTime.now();
        uploadRepository.startPending(unit.getId(), 17, 23, "algo", ref("first"), now);

        assertThat(uploadRepository.recordPendingStream(unit.getId(), ref("first"), 55)).isTrue();
        assertThat(uploadRepository.recordPendingStream(unit.getId(), ref("first"), 56)).isFalse();
        assertThat(uploadRepository.findByLectureUnitId(unit.getId()).orElseThrow().getPendingStreamId()).isEqualTo(55);
    }

    @Test
    void replacementQueuesTheOldLectureWhenTheNewOneIsAttached() {
        var now = ZonedDateTime.now();
        uploadRepository.startPending(unit.getId(), 17, 23, "algo", ref("first"), now);
        uploadRepository.attachPending(unit.getId(), ref("first"), WATCH_PAGE, now);
        uploadRepository.startPending(unit.getId(), 17, 23, "algo", ref("second"), now);
        assertThat(queued(ref("first"))).as("the old video stays until the new one is ready").isFalse();

        assertThat(uploadRepository.attachPending(unit.getId(), ref("second"), "https://tum.live/w/algo/56", now)).isTrue();

        assertThat(videoSource()).isEqualTo("https://tum.live/w/algo/56");
        assertThat(queued(ref("first"))).isTrue();
        assertThat(cleanupRepository.findAll()).filteredOn(cleanup -> ref("first").equals(cleanup.getExternalRef())).singleElement()
                .satisfies(cleanup -> assertThat(cleanup.getCourseId()).as("for a later grant of the course").isEqualTo(courseId()));
    }

    @Test
    void anUploadStartedOnABlankLinkIsAttachedAfterAnOlderSaveRemovedIt() {
        // An older save stored a removed link as "", and a later one as null.
        unit.setVideoSource("");
        unit = attachmentVideoUnitRepository.saveWithVideoSource(unit);
        var now = ZonedDateTime.now();
        uploadRepository.startPending(unit.getId(), 17, 23, "algo", ref("first"), now);
        attachmentVideoUnitRepository.overwriteVideoSource(unit.getId(), null);

        assertThat(uploadRepository.attachPending(unit.getId(), ref("first"), WATCH_PAGE, now)).isTrue();

        assertThat(videoSource()).isEqualTo(WATCH_PAGE);
        assertThat(queued(ref("first"))).isFalse();
    }

    @Test
    void anUploadPendingThroughAnEarlierGrantIsReplacedByANewOne() {
        var now = ZonedDateTime.now();
        uploadRepository.startPending(unit.getId(), 17, 23, "algo", ref("first"), now);

        // The course was disconnected from TUM.Live and connected again.
        var started = uploadRepository.startPending(unit.getId(), 17, 24, "algo", ref("second"), now);

        assertThat(started.getPendingRef()).isEqualTo(ref("second"));
        assertThat(started.getPendingGrantId()).isEqualTo(24);
        assertThat(queued(ref("first"))).isTrue();
        assertThat(cleanupRepository.findAll()).filteredOn(cleanup -> ref("first").equals(cleanup.getExternalRef())).singleElement()
                .satisfies(cleanup -> assertThat(cleanup.getNextAttemptAt()).as("no unit showed it, so it is deleted right away").isBefore(now.plusMinutes(1)));
    }

    @Test
    void aLongReasonIsCutToItsColumn() {
        var now = ZonedDateTime.now();
        uploadRepository.startPending(unit.getId(), 17, 23, "algo", ref("first"), now);

        uploadRepository.discardPending(unit.getId(), ref("first"), "TUM.Live could not convert the video: " + "x".repeat(255), now);

        assertThat(uploadRepository.findByLectureUnitId(unit.getId()).orElseThrow().getLastError()).hasSize(255).startsWith("TUM.Live could not convert the video: ");
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "editor1", roles = "USER")
    void anEditFormOpenedBeforeTheUploadDoesNotTakeTheUploadedVideoAway() throws Exception {
        var now = ZonedDateTime.now();
        uploadRepository.startPending(unit.getId(), 17, 23, "algo", ref("first"), now);
        uploadRepository.attachPending(unit.getId(), ref("first"), WATCH_PAGE, now);

        // The form was loaded before the upload, without a video.
        updateUnit("Renamed", null, null);
        assertThat(videoSource()).isEqualTo(WATCH_PAGE);

        // A form that shows the uploaded video changes and removes it as usual.
        updateUnit("Renamed", YOUTUBE, WATCH_PAGE);
        assertThat(videoSource()).isEqualTo(YOUTUBE);
        updateUnit("Renamed", null, YOUTUBE);
        assertThat(videoSource()).isNull();
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "editor1", roles = "USER")
    void anUpdateWithoutTheLoadedLinkEditsAgainstTheCurrentOne() throws Exception {
        unit.setVideoSource(WATCH_PAGE);
        unit = attachmentVideoUnitRepository.saveWithVideoSource(unit);

        // A client from before loadedVideoSource does not send it.
        sendUpdate(mapper.createObjectNode().put("name", "Renamed").put("videoSource", YOUTUBE).put("attachmentUpdateIntent", AttachmentUpdateIntent.NO_FILE_CHANGE.name()));

        assertThat(videoSource()).isEqualTo(YOUTUBE);
    }

    @Test
    void anUploadIsForgottenOnlyWhenTheLinkShowsAnotherVideo() {
        var now = ZonedDateTime.now();
        uploadRepository.startPending(unit.getId(), 17, 23, "algo", ref("first"), now);
        uploadRepository.recordPendingStream(unit.getId(), ref("first"), 55);
        uploadRepository.attachPending(unit.getId(), ref("first"), WATCH_PAGE, now);

        uploadRepository.forgetCurrentUnlessShown(unit.getId(), WATCH_PAGE, 55L);
        assertThat(uploadRepository.findUploadedUnitsByCourseId(courseId())).as("the link still shows the upload").hasSize(1);

        // An edit to another link that a later edit already undid: the unit shows the upload again, so it stays.
        uploadRepository.forgetCurrentUnlessShown(unit.getId(), YOUTUBE, null);
        assertThat(uploadRepository.findUploadedUnitsByCourseId(courseId())).hasSize(1);

        unit.setVideoSource(YOUTUBE);
        unit = attachmentVideoUnitRepository.saveWithVideoSource(unit);
        uploadRepository.forgetCurrentUnlessShown(unit.getId(), YOUTUBE, null);
        assertThat(uploadRepository.findUploadedUnitsByCourseId(courseId())).isEmpty();
        assertThat(uploadRepository.findByLectureUnitId(unit.getId()).orElseThrow().getCurrentRef()).isNull();
        assertThat(queued(ref("first"))).as("the recording stays in TUM.Live").isFalse();
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "editor1", roles = "USER")
    void anEditFromALinkThatDiffersOnlyInLetterCaseIsRejected() throws Exception {
        // MySQL compares strings without letter case; paths and video ids are case-sensitive.
        unit.setVideoSource("https://example.com/videos/abc");
        unit = attachmentVideoUnitRepository.saveWithVideoSource(unit);

        // The form was loaded before another editor changed the link from ".../Abc" to ".../abc".
        updateUnit("Renamed", YOUTUBE, "https://example.com/videos/Abc");

        assertThat(videoSource()).isEqualTo("https://example.com/videos/abc");
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void replacingAnUploadKeepsTheLectureAnImportedUnitStillShows() {
        var now = ZonedDateTime.now();
        // An id of this test only, as other tests leave links to lecture 55 behind.
        long oldLecture = 500_000 + unit.getId();
        String oldWatchPage = "https://tum.live/w/algo/" + oldLecture + "?video_only=1";
        uploadRepository.startPending(unit.getId(), 17, 23, "algo", ref("first"), now);
        uploadRepository.recordPendingStream(unit.getId(), ref("first"), oldLecture);
        uploadRepository.attachPending(unit.getId(), ref("first"), oldWatchPage, now);
        lectureImportService.importLecture(lectureRepository.findByIdWithLectureUnitsElseThrow(lecture.getId()), lecture.getCourse(), true);

        uploadRepository.startPending(unit.getId(), 17, 23, "algo", ref("second"), now);
        uploadRepository.recordPendingStream(unit.getId(), ref("second"), 56);
        uploadRepository.attachPending(unit.getId(), ref("second"), "https://tum.live/w/algo/56", now);

        // The old lecture is queued with its TUM.Live id, after a delay for imports still running, and the cleanup finds the imported unit that still shows it.
        assertThat(cleanupRepository.findAll()).filteredOn(cleanup -> ref("first").equals(cleanup.getExternalRef())).singleElement().satisfies(cleanup -> {
            assertThat(cleanup.getStreamId()).isEqualTo(oldLecture);
            assertThat(cleanup.getNextAttemptAt()).isAfter(now.plusMinutes(59));
        });
        assertThat(attachmentVideoUnitRepository.findAllLectureUnitSources()).as("the imported unit").contains(oldWatchPage);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void anImportCopiesTheLinkTheUnitHasWhenTheCopyIsSaved() {
        unit.setVideoSource(WATCH_PAGE);
        unit = attachmentVideoUnitRepository.saveWithVideoSource(unit);
        Lecture loaded = lectureRepository.findByIdWithLectureUnitsElseThrow(lecture.getId());
        String replacement = "https://tum.live/w/algo/" + (600_000 + unit.getId());

        // A TUM.Live upload replaces the video after the import loaded the lecture.
        attachmentVideoUnitRepository.overwriteVideoSource(unit.getId(), replacement);
        Lecture imported = lectureImportService.importLecture(loaded, lecture.getCourse(), true);

        var copies = lectureRepository.findByIdWithLectureUnitsElseThrow(imported.getId()).getLectureUnits();
        assertThat(copies).singleElement()
                .satisfies(copy -> assertThat(attachmentVideoUnitRepository.findById(copy.getId()).orElseThrow().getVideoSource()).isEqualTo(replacement));
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void anImportCopiesNoLinkOfAUnitDeletedMeanwhile() {
        unit.setVideoSource(WATCH_PAGE);
        unit = attachmentVideoUnitRepository.saveWithVideoSource(unit);
        Lecture loaded = lectureRepository.findByIdWithLectureUnitsElseThrow(lecture.getId());

        // The unit is deleted after the import loaded the lecture, and its deletion may have deleted the video in TUM.Live.
        attachmentVideoUnitRepository.deleteById(unit.getId());
        Lecture imported = lectureImportService.importLecture(loaded, lecture.getCourse(), true);

        var copies = lectureRepository.findByIdWithLectureUnitsElseThrow(imported.getId()).getLectureUnits();
        assertThat(copies).singleElement().satisfies(copy -> assertThat(attachmentVideoUnitRepository.findById(copy.getId()).orElseThrow().getVideoSource()).isNull());
    }

    @Test
    void theLinksOfAllUnitsAreReadInEverySpelling() {
        // MySQL treats links that differ only in letter case as equal; only the lowercase path is a TUM.Live watch page.
        String path = "/algo/" + (700_000 + unit.getId()) + "?video_only=1";
        unit.setVideoSource("https://tum.live/W" + path);
        unit = attachmentVideoUnitRepository.saveWithVideoSource(unit);
        AttachmentVideoUnit other = lectureUtilService.createAttachmentVideoUnitWithoutAttachment(lecture);
        other.setVideoSource("https://tum.live/w" + path);
        attachmentVideoUnitRepository.saveWithVideoSource(other);

        assertThat(attachmentVideoUnitRepository.findAllLectureUnitSources()).contains("https://tum.live/W" + path, "https://tum.live/w" + path);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "editor1", roles = "USER")
    void aRemovedVideoLinkCanBeReplacedLater() throws Exception {
        updateUnit("Renamed", YOUTUBE, null);
        assertThat(videoSource()).isEqualTo(YOUTUBE);

        // The form sends an emptied link field as an empty string.
        updateUnit("Renamed", "", YOUTUBE);
        assertThat(videoSource()).isNull();

        updateUnit("Renamed", WATCH_PAGE, null);
        assertThat(videoSource()).isEqualTo(WATCH_PAGE);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "editor1", roles = "USER")
    void aBlankLinkStoredByAnOlderSaveCountsAsNone() throws Exception {
        unit.setVideoSource("");
        unit = attachmentVideoUnitRepository.saveWithVideoSource(unit);

        updateUnit("Renamed", YOUTUBE, null);

        assertThat(videoSource()).isEqualTo(YOUTUBE);
    }

    @Test
    void savingALectureWithItsUnitsWritesNoVideoUrl() {
        var now = ZonedDateTime.now();
        Lecture loadedLecture = lectureRepository.findByIdWithLectureUnitsElseThrow(lecture.getId());
        uploadRepository.startPending(unit.getId(), 17, 23, "algo", ref("first"), now);
        uploadRepository.attachPending(unit.getId(), ref("first"), WATCH_PAGE, now);

        // As reordering the units does.
        lectureRepository.save(loadedLecture);

        assertThat(videoSource()).isEqualTo(WATCH_PAGE);
    }

    /** An update from a form loaded with {@code loadedVideoSource}; the client sends an empty one as "". */
    private void updateUnit(String name, String videoSource, String loadedVideoSource) throws Exception {
        ObjectNode body = mapper.createObjectNode().put("name", name).put("videoSource", videoSource).put("loadedVideoSource", loadedVideoSource == null ? "" : loadedVideoSource)
                .put("attachmentUpdateIntent", AttachmentUpdateIntent.NO_FILE_CHANGE.name());
        sendUpdate(body);
    }

    private void sendUpdate(ObjectNode body) throws Exception {
        var part = new MockMultipartFile("attachmentVideoUnit", "", MediaType.APPLICATION_JSON_VALUE, mapper.writeValueAsBytes(body));
        mockMvc.perform(multipart(HttpMethod.PUT, "/api/lecture/lectures/" + lecture.getId() + "/attachment-video-units/" + unit.getId()).file(part)
                .contentType(MediaType.MULTIPART_FORM_DATA_VALUE)).andExpect(status().isOk());
    }

    private long courseId() {
        return lecture.getCourse().getId();
    }

    @Test
    void manualEditWinsOverAConvertingUpload() {
        var now = ZonedDateTime.now();
        uploadRepository.startPending(unit.getId(), 17, 23, "algo", ref("first"), now);
        unit.setVideoSource("https://www.youtube.com/watch?v=dQw4w9WgXcQ");
        attachmentVideoUnitRepository.saveWithVideoSource(unit);

        assertThat(uploadRepository.attachPending(unit.getId(), ref("first"), WATCH_PAGE, now)).isFalse();

        assertThat(videoSource()).isEqualTo("https://www.youtube.com/watch?v=dQw4w9WgXcQ");
        assertThat(queued(ref("first"))).isTrue();
        var upload = uploadRepository.findByLectureUnitId(unit.getId()).orElseThrow();
        assertThat(upload.getPendingRef()).isNull();
        assertThat(upload.getLastError()).isEqualTo(TumLiveUnitUploadRepository.REPLACED_BY_EDIT);
    }

    @Test
    void discardTakesExactlyThePendingReference() {
        var now = ZonedDateTime.now();
        uploadRepository.startPending(unit.getId(), 17, 23, "algo", ref("first"), now);
        uploadRepository.attachPending(unit.getId(), ref("first"), WATCH_PAGE, now);
        uploadRepository.startPending(unit.getId(), 17, 23, "algo", ref("second"), now);

        assertThat(uploadRepository.discardPending(unit.getId(), ref("first"), null, now)).as("not pending").isFalse();
        assertThat(uploadRepository.discardPending(unit.getId(), ref("second"), null, now)).isTrue();
        assertThat(uploadRepository.discardPending(unit.getId(), ref("second"), null, now)).as("repeated").isFalse();

        assertThat(queued(ref("second"))).isTrue();
        assertThat(queued(ref("first"))).as("the attached video is never discarded").isFalse();
        assertThat(videoSource()).isEqualTo(WATCH_PAGE);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void deletingAUnitQueuesItsUploadsAsChosen() throws Exception {
        var now = ZonedDateTime.now();
        uploadRepository.startPending(unit.getId(), 17, 23, "algo", ref("first"), now);
        uploadRepository.attachPending(unit.getId(), ref("first"), WATCH_PAGE, now);
        uploadRepository.startPending(unit.getId(), 17, 23, "algo", ref("second"), now);

        mockMvc.perform(delete("/api/lecture/lectures/" + lecture.getId() + "/lecture-units/" + unit.getId()).param("deleteTumLiveRecordings", "true")).andExpect(status().isOk());

        var deletedAt = ZonedDateTime.now();
        assertThat(cleanupRepository.findAll()).filteredOn(cleanup -> !cleanup.getNextAttemptAt().isAfter(deletedAt)).extracting(TumLiveRecordingCleanup::getExternalRef)
                .contains(ref("first"), ref("second"));
        assertThat(uploadRepository.findByLectureUnitId(unit.getId())).isEmpty();
    }

    @ParameterizedTest
    @ValueSource(booleans = { false, true })
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void deletingALectureMakesTheRecordingEligibleForCleanupAndProtectsImportedCopies(boolean importedCopy) throws Exception {
        var now = ZonedDateTime.now();
        long streamId = 800_000 + unit.getId();
        String watchPage = "https://tum.live/w/algo/" + streamId;
        uploadRepository.startPending(unit.getId(), 17, 23, "algo", ref("first"), now);
        uploadRepository.recordPendingStream(unit.getId(), ref("first"), streamId);
        uploadRepository.attachPending(unit.getId(), ref("first"), watchPage, now);
        if (importedCopy) {
            lectureImportService.importLecture(lectureRepository.findByIdWithLectureUnitsElseThrow(lecture.getId()), lecture.getCourse(), true);
        }

        mockMvc.perform(delete("/api/lecture/lectures/" + lecture.getId()).param("deleteTumLiveRecordings", "true")).andExpect(status().isOk());

        var cleanup = cleanupRepository.findAll().stream().filter(entry -> ref("first").equals(entry.getExternalRef())).findFirst().orElseThrow();
        assertThat(cleanup.getNextAttemptAt()).isBeforeOrEqualTo(ZonedDateTime.now());

        // Process this test's entry while retaining the real lecture-unit links read by the cleanup job.
        var batch = mock(TumLiveRecordingCleanupRepository.class);
        when(batch.findTop50ByNextAttemptAtLessThanEqualOrderByNextAttemptAtAsc(any())).thenReturn(List.of(cleanup));
        var goCast = mock(GocastBindingApi.class);
        when(goCast.findStreamId(watchPage)).thenReturn(Optional.of(streamId));
        var uploadService = new TumLiveUploadService(mock(TumLiveUnitUploadRepository.class), batch, attachmentVideoUnitRepository, Optional.of(goCast), Optional.empty(),
                Optional.empty(), new LocalDataProviderService(), Duration.ofHours(6));

        uploadService.processCleanups();

        if (importedCopy) {
            verify(goCast, never()).deleteUpload(23, ref("first"));
            verify(batch).postpone(eq(cleanup.getId()), any(), eq("A lecture unit still shows this video."));
        }
        else {
            verify(goCast).deleteUpload(23, ref("first"));
            verify(batch).deleteConfirmed(cleanup.getId());
        }
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void deletingALectureKeepsAttachedRecordingsByDefault() throws Exception {
        var now = ZonedDateTime.now();
        uploadRepository.startPending(unit.getId(), 17, 23, "algo", ref("first"), now);
        uploadRepository.attachPending(unit.getId(), ref("first"), WATCH_PAGE, now);
        uploadRepository.startPending(unit.getId(), 17, 23, "algo", ref("second"), now);

        mockMvc.perform(delete("/api/lecture/lectures/" + lecture.getId())).andExpect(status().isOk());

        assertThat(queued(ref("first"))).as("kept in TUM.Live").isFalse();
        assertThat(queued(ref("second"))).as("a pending upload is never kept").isTrue();
    }

    @Test
    void aReplacementGivenUpBetweenTheUnitsDeletionAndItsReleaseKeepsTheChoiceForTheAttachedRecording() {
        var now = ZonedDateTime.now();
        uploadRepository.startPending(unit.getId(), 17, 23, "algo", ref("first"), now);
        uploadRepository.attachPending(unit.getId(), ref("first"), WATCH_PAGE, now);
        uploadRepository.startPending(unit.getId(), 17, 23, "algo", ref("second"), now);
        attachmentVideoUnitRepository.deleteById(unit.getId());

        // The background job finds the converted replacement of a unit that is gone, before the deletion released the unit's uploads.
        assertThat(uploadRepository.attachPending(unit.getId(), ref("second"), "https://tum.live/w/algo/56", now)).isFalse();
        uploadRepository.releaseForDeletion(unit.getId(), true, now);

        assertThat(queued(ref("second"))).isTrue();
        assertThat(queued(ref("first"))).as("deleted in TUM.Live as the instructor chose").isTrue();
        assertThat(uploadRepository.findByLectureUnitId(unit.getId())).isEmpty();
    }

    @Test
    void rowsOfUnitsDeletedWithoutAskingArePurged() {
        var now = ZonedDateTime.now();
        uploadRepository.startPending(unit.getId(), 17, 23, "algo", ref("first"), now);
        uploadRepository.attachPending(unit.getId(), ref("first"), WATCH_PAGE, now);
        attachmentVideoUnitRepository.deleteById(unit.getId());

        var found = uploadRepository.findIdsWithoutUnitAndPendingUpload();
        assertThat(found).contains(uploadRepository.findByLectureUnitId(unit.getId()).orElseThrow().getId());
        uploadRepository.deleteWithoutUnitAndPendingUploadByIdIn(found);

        assertThat(uploadRepository.findByLectureUnitId(unit.getId())).isEmpty();
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "editor1", roles = "USER")
    void editorsSeeTheStateAndCannotUploadWithoutConnection() throws Exception {
        mockMvc.perform(get("/api/lecture/lecture-units/" + unit.getId() + "/tumlive-upload")).andExpect(status().isOk()).andExpect(jsonPath("$.connected").value(false));
        mockMvc.perform(post("/api/lecture/lecture-units/" + unit.getId() + "/tumlive-upload")).andExpect(status().isConflict());
        mockMvc.perform(post("/api/lecture/lecture-units/" + unit.getId() + "/tumlive-upload/file").param("ref", ref("test")).contentType(MediaType.APPLICATION_OCTET_STREAM)
                .content(new byte[] { 1 })).andExpect(status().isConflict());
        mockMvc.perform(post("/api/lecture/lecture-units/" + unit.getId() + "/tumlive-upload/file").param("ref", ref("test")).contentType("video/mp4").content(new byte[] { 1 }))
                .andExpect(status().isConflict());
        mockMvc.perform(delete("/api/lecture/lecture-units/" + unit.getId() + "/tumlive-upload").param("ref", ref("none"))).andExpect(status().isNoContent());
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "editor1", roles = "USER")
    void courseEditorCanCheckAvailabilityWhenTheIntegrationIsDisabled() throws Exception {
        assertThat(gocastBindingApi).isEmpty();
        mockMvc.perform(get("/api/lecture/courses/" + courseId() + "/tumlive-upload-availability")).andExpect(status().isOk()).andExpect(jsonPath("$.available").value(false));
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void studentsCannotCheckUploadAvailability() throws Exception {
        mockMvc.perform(get("/api/lecture/courses/" + courseId() + "/tumlive-upload-availability")).andExpect(status().isForbidden());
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "othereditor1", roles = "USER")
    void editorsCannotCheckAvailabilityForAnotherCourse() throws Exception {
        userUtilService.addUsers(TEST_PREFIX + "other", 0, 0, 1, 0);
        mockMvc.perform(get("/api/lecture/courses/" + courseId() + "/tumlive-upload-availability")).andExpect(status().isForbidden());
    }

    @Test
    void reservesAnUploadAndForwardsItsBytes() {
        var goCast = mock(GocastBindingApi.class);
        when(goCast.findUploadConnection(lecture.getCourse().getId())).thenReturn(Optional.of(new GocastUploadConnectionDTO(17, 23, "algo")));
        var uploadService = new TumLiveUploadService(uploadRepository, cleanupRepository, attachmentVideoUnitRepository, Optional.of(goCast), Optional.empty(), Optional.empty(),
                new LocalDataProviderService(), Duration.ofHours(6));
        assertThat(uploadService.isUploadAvailable(courseId())).isTrue();
        String ref = uploadService.start(unit);
        assertThat(ref).isNotBlank();

        var target = new GocastUploadTargetDTO(55, "https://tum.live/upload");
        byte[] video = { 0, 1, 2, -1 };
        when(goCast.createUpload(eq(23L), eq(ref), anyString())).thenReturn(target);
        when(goCast.getRecording(23, 55)).thenReturn(new GocastRecordingDTO(null, true, 0, false, null)).thenReturn(new GocastRecordingDTO(null, false, 0, false, null));
        doAnswer(invocation -> {
            var state = uploadService.getState(unit);
            assertThat(state.transferAccepted()).isFalse();
            assertThat(state.converting()).isFalse();
            InputStream body = invocation.getArgument(1);
            assertThat(body.readAllBytes()).containsExactly(video);
            return null;
        }).when(goCast).transferUpload(eq(target), any());

        uploadService.transfer(unit, ref, new ByteArrayInputStream(video));

        verify(goCast).transferUpload(eq(target), any(InputStream.class));
        var pending = uploadRepository.findByLectureUnitId(unit.getId()).orElseThrow();
        assertThat(pending.getPendingRef()).isEqualTo(ref);
        assertThat(pending.getPendingStreamId()).isEqualTo(target.streamId());
        var state = uploadService.getState(unit);
        assertThat(state.transferAccepted()).isTrue();
        assertThat(state.converting()).isFalse();

        uploadRepository.discardPending(unit.getId(), ref, null, ZonedDateTime.now());
        String nextRef = uploadService.start(unit);
        uploadRepository.markTransferAccepted(unit.getId(), ref);

        var replacement = uploadService.getState(unit);
        assertThat(replacement.pendingRef()).isEqualTo(nextRef);
        assertThat(replacement.transferAccepted()).isFalse();
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "editor1", roles = "USER")
    void editorsSeeWhichUnitsHaveAnUploadedVideo() throws Exception {
        var now = ZonedDateTime.now();
        long courseId = lecture.getCourse().getId();
        mockMvc.perform(get("/api/lecture/courses/" + courseId + "/tumlive-uploads")).andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(0));

        // Also while it converts: it may be attached before the unit is deleted.
        uploadRepository.startPending(unit.getId(), 17, 23, "algo", ref("first"), now);
        mockMvc.perform(get("/api/lecture/courses/" + courseId + "/tumlive-uploads")).andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(1));

        uploadRepository.attachPending(unit.getId(), ref("first"), WATCH_PAGE, now);

        mockMvc.perform(get("/api/lecture/courses/" + courseId + "/tumlive-uploads")).andExpect(status().isOk()).andExpect(jsonPath("$[0].lectureId").value(lecture.getId()))
                .andExpect(jsonPath("$[0].lectureUnitId").value(unit.getId()));
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void studentsCannotUpload() throws Exception {
        mockMvc.perform(get("/api/lecture/lecture-units/" + unit.getId() + "/tumlive-upload")).andExpect(status().isForbidden());
        mockMvc.perform(post("/api/lecture/lecture-units/" + unit.getId() + "/tumlive-upload")).andExpect(status().isForbidden());
        mockMvc.perform(post("/api/lecture/lecture-units/" + unit.getId() + "/tumlive-upload/file").param("ref", ref("test")).contentType(MediaType.APPLICATION_OCTET_STREAM)
                .content(new byte[] { 1 })).andExpect(status().isForbidden());
        mockMvc.perform(delete("/api/lecture/lecture-units/" + unit.getId() + "/tumlive-upload").param("ref", ref("none"))).andExpect(status().isForbidden());
        mockMvc.perform(get("/api/lecture/courses/" + lecture.getCourse().getId() + "/tumlive-uploads")).andExpect(status().isForbidden());
    }
}
