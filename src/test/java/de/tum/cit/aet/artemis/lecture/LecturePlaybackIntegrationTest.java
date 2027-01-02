package de.tum.cit.aet.artemis.lecture;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.ZonedDateTime;
import java.time.temporal.ChronoUnit;
import java.util.Collections;
import java.util.List;
import java.util.Set;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.security.test.context.support.WithMockUser;

import de.tum.cit.aet.artemis.admin.service.export.DataExportLectureProgressService;
import de.tum.cit.aet.artemis.atlas.domain.competency.Competency;
import de.tum.cit.aet.artemis.atlas.domain.competency.CompetencyLectureUnitLink;
import de.tum.cit.aet.artemis.atlas.dto.CompetencyProgressDTO;
import de.tum.cit.aet.artemis.atlas.repository.CourseCompetencyRepository;
import de.tum.cit.aet.artemis.atlas.test_repository.CompetencyLectureUnitLinkTestRepository;
import de.tum.cit.aet.artemis.atlas.test_repository.CompetencyProgressTestRepository;
import de.tum.cit.aet.artemis.course.domain.Course;
import de.tum.cit.aet.artemis.course.dto.home.CourseHomeDTO;
import de.tum.cit.aet.artemis.course.service.CourseResetService;
import de.tum.cit.aet.artemis.lecture.api.LectureUnitRepositoryApi;
import de.tum.cit.aet.artemis.lecture.domain.AttachmentVideoUnit;
import de.tum.cit.aet.artemis.lecture.domain.Lecture;
import de.tum.cit.aet.artemis.lecture.dto.LecturePlaybackDTO;
import de.tum.cit.aet.artemis.lecture.dto.LecturePlaybackDTO.LecturePlaybackUnitDTO;
import de.tum.cit.aet.artemis.lecture.dto.LectureUnitProgressDTO;
import de.tum.cit.aet.artemis.lecture.dto.LectureUnitProgressUpdateDTO;
import de.tum.cit.aet.artemis.lecture.dto.LectureUnitProgressUpdateDTO.LecturePlaybackRangeDTO;
import de.tum.cit.aet.artemis.lecture.repository.AttachmentRepository;
import de.tum.cit.aet.artemis.lecture.repository.LectureUnitProgressRepository;
import de.tum.cit.aet.artemis.lecture.service.LecturePlaybackService;
import de.tum.cit.aet.artemis.lecture.service.LectureUnitService;
import de.tum.cit.aet.artemis.lecture.test_repository.AttachmentVideoUnitTestRepository;
import de.tum.cit.aet.artemis.lecture.test_repository.LectureTestRepository;
import de.tum.cit.aet.artemis.lecture.test_repository.LectureUnitCompletionTestRepository;
import de.tum.cit.aet.artemis.lecture.util.LectureFactory;
import de.tum.cit.aet.artemis.lecture.util.LectureUtilService;
import de.tum.cit.aet.artemis.lti.domain.LtiResourceLaunch;
import de.tum.cit.aet.artemis.lti.dto.Lti13LaunchRequest;
import de.tum.cit.aet.artemis.lti.repository.Lti13ResourceLaunchRepository;
import de.tum.cit.aet.artemis.shared.base.AbstractSpringIntegrationIndependentTest;
import de.tum.cit.aet.artemis.text.util.TextExerciseUtilService;

@WithMockUser(username = "lectureplaybackstudent1", roles = "USER")
class LecturePlaybackIntegrationTest extends AbstractSpringIntegrationIndependentTest {

    private static final String PREFIX = "lectureplayback";

    private static final String LECTURES = "/api/lecture/lectures/";

    private static final String VIDEO = "https://youtu.be/abcd1234XYZ";

    private final ZonedDateTime now = ZonedDateTime.now().truncatedTo(ChronoUnit.SECONDS);

    @Autowired
    private LectureTestRepository lectures;

    @Autowired
    private AttachmentVideoUnitTestRepository videos;

    @Autowired
    private AttachmentRepository attachments;

    @Autowired
    private LectureUtilService lectureUtilService;

    @Autowired
    private TextExerciseUtilService textExerciseUtilService;

    @Autowired
    private Lti13ResourceLaunchRepository launches;

    @Autowired
    private LectureUnitCompletionTestRepository completions;

    @Autowired
    private LectureUnitProgressRepository progress;

    @Autowired
    private LecturePlaybackService playbackService;

    @Autowired
    private DataExportLectureProgressService export;

    @Autowired
    private CourseCompetencyRepository competencies;

    @Autowired
    private CompetencyLectureUnitLinkTestRepository links;

    @Autowired
    private CompetencyProgressTestRepository atlasProgress;

    @Autowired
    private LectureUnitRepositoryApi unitApi;

    @Autowired
    private LectureUnitService unitService;

    @Autowired
    private CourseResetService courseResetService;

    private Course course;

    private Lecture lecture;

    private AttachmentVideoUnit video;

    private long userId;

    @BeforeEach
    void prepareLecture() {
        userUtilService.addUsers(PREFIX, 2, 1, 1, 0);
        course = courseUtilService.addEnrolledEmptyCourse(PREFIX);
        userId = userUtilService.getUserByLogin(PREFIX + "student1").getId();
        lecture = LectureFactory.generateLecture("Sequence", null, now, null, course);
        video = new AttachmentVideoUnit();
        video.setVideoSource(VIDEO);
        lecture.addLectureUnit(video);
        lectures.save(lecture);
    }

    private LecturePlaybackDTO playback() throws Exception {
        return request.get(LECTURES + lecture.getId() + "/playback", HttpStatus.OK, LecturePlaybackDTO.class);
    }

    private String progressPath() {
        return LECTURES + lecture.getId() + "/lecture-units/" + video.getId() + "/progress";
    }

    private static String announcement(Lecture parent, long unitId) {
        return LECTURES + parent.getId() + "/lecture-units/" + unitId + "/announce-release?announce=";
    }

    private static LectureUnitProgressUpdateDTO checkpoint(String revision, long version, double position, double start, double end) {
        return new LectureUnitProgressUpdateDTO(revision, position, 120.0, version, List.of(new LecturePlaybackRangeDTO(start, end)), null);
    }

    private LectureUnitProgressDTO save(LectureUnitProgressUpdateDTO update) throws Exception {
        return request.putWithResponseBody(progressPath(), update, LectureUnitProgressDTO.class, HttpStatus.OK);
    }

    private CourseHomeDTO home(String query) throws Exception {
        return request.get("/api/course/courses/" + course.getId() + "/home" + query, HttpStatus.OK, CourseHomeDTO.class);
    }

    @Test
    void homeShowsOnlyTheViewersUnfinishedRecordingAndDistinguishesWatchedTimeFromTheCursor() throws Exception {
        assertThat(home("").resume()).isNull();
        String revision = playback().units().getFirst().mediaRevision();
        var saved = save(checkpoint(revision, 0, 85, 0, 30));
        var card = home("").resume();
        assertThat(card.unitId()).isEqualTo(video.getId());
        assertThat(card.lectureId()).isEqualTo(lecture.getId());
        assertThat(card.position()).isEqualTo(85);
        assertThat(card.duration()).isEqualTo(120);
        assertThat(card.watchedSeconds()).isEqualTo(30);
        assertThat(card.thumbnail()).isEqualTo("https://i.ytimg.com/vi/abcd1234XYZ/mqdefault.jpg");
        userUtilService.changeUser(PREFIX + "student2");
        assertThat(home("").resume()).isNull();
        userUtilService.changeUser(PREFIX + "student1");
        unitService.setLectureUnitCompletion(video.getId(), userId, true);
        assertThat(home("").resume()).isNull();
        unitService.setLectureUnitCompletion(video.getId(), userId, false);
        assertThat(home("").resume()).isEqualTo(card);
        save(checkpoint(revision, saved.version(), 25, 30, 120));
        assertThat(home("").resume()).isNull();
    }

    @Test
    void fullyWatchedReplayDoesNotDisplaceAnUnfinishedRecording() throws Exception {
        String revision = playback().units().getFirst().mediaRevision();
        save(checkpoint(revision, 0, 30, 0, 30));
        var replay = new AttachmentVideoUnit();
        replay.setVideoSource(VIDEO);
        replay.setLecture(lecture);
        videos.save(replay);
        playbackService.saveProgress(lecture.getId(), replay.getId(), userId, checkpoint(revision, 0, 116, 0, 116));
        assertThat(home("").resume().unitId()).isEqualTo(video.getId());
    }

    @Test
    void homeChecksExerciseHintsAndFallsBackToTheSavedVideo() throws Exception {
        save(checkpoint(playback().units().getFirst().mediaRevision(), 0, 15, 0, 15));
        var exercise = textExerciseUtilService.createIndividualTextExercise(course, now.minusDays(1), now.plusDays(1), now.plusDays(2));
        var unit = lectureUtilService.createExerciseUnit(exercise, lecture);
        var hidden = textExerciseUtilService.createIndividualTextExercise(course, now.plusDays(2), now.plusDays(3), now.plusDays(4));
        var later = lectureUtilService.createExerciseUnit(hidden, lecture);
        var card = home("?exerciseUnitId=" + unit.getId()).resume();
        assertThat(card.exerciseId()).isEqualTo(exercise.getId());
        assertThat(card.title()).isEqualTo(exercise.getTitle());
        assertThat(card.thumbnail()).isNull();
        assertThat(home("?exerciseUnitId=" + later.getId()).resume().unitId()).isEqualTo(video.getId());
        course.setOnlineCourse(true);
        courseRepository.save(course);
        assertThat(home("?exerciseUnitId=" + unit.getId()).resume().unitId()).isEqualTo(video.getId());
    }

    @Test
    void replayAndSeekCountOnlyDistinctIntervalsAndAnOlderTabCannotMoveTheCursor() throws Exception {
        String revision = playback().units().getFirst().mediaRevision();
        var first = save(checkpoint(revision, 0, 40, 0, 40));
        assertThat(first.version()).isPositive();
        assertThat(first.watchedSeconds()).isEqualTo(40);
        var second = save(checkpoint(revision, first.version(), 25.25, 10, 25.25));
        assertThat(second.version()).isGreaterThan(first.version());
        assertThat(second.watchedSeconds()).isEqualTo(40);
        var stale = save(checkpoint(revision, first.version(), 96, 80, 96));
        assertThat(stale.version()).isEqualTo(second.version());
        assertThat(stale.position()).isEqualTo(25.25);
        assertThat(stale.watchedSeconds()).isEqualTo(60);

        var stored = playback().units().getFirst().progress();
        assertThat(stored.position()).isEqualTo(stale.position());
        assertThat(stored.watchedSeconds()).isEqualTo(60);
        assertThat(stored.updatedAt()).isNotNull();
        assertThat(progress.findForUser(userId, lecture.getId()).getFirst().playedRanges()).isEqualTo("0-40, 80-100");
        assertThat(completions.existsByLectureUnit_IdAndUser_Id(video.getId(), userId)).isFalse();
    }

    private long linkVideo(String name) {
        var competency = new Competency();
        competency.setTitle(name);
        competency.setCourse(course);
        competency.setMasteryThreshold(80);
        competency = competencies.save(competency);
        links.save(new CompetencyLectureUnitLink(competency, video, 1));
        return competency.getId();
    }

    private void expectProgress(long competencyId, double percent) {
        await().atMost(10, TimeUnit.SECONDS).untilAsserted(() -> {
            var saved = atlasProgress.findStudentProgress(competencyId, userId).orElse(null);
            assertThat(saved).isNotNull();
            assertThat(saved.progress()).isEqualTo(percent);
            assertThat(saved.confidence()).isEqualTo(1);
        });
    }

    @Test
    void distinctPlaybackRefreshesEveryLinkAndManualCompletionTakesPrecedence() throws Exception {
        long first = linkVideo("Functions");
        long second = linkVideo("Abstraction");
        var revision = playback().units().getFirst().mediaRevision();
        var checkpoint = save(checkpoint(revision, 0, 60, 0, 60));
        expectProgress(first, 50);
        expectProgress(second, 50);
        assertThat(unitApi.findViewers(video.getId())).containsExactly(userId);
        assertThat(unitApi.findWatchedUnits(userId, Set.of(video.getId()))).isEmpty();
        assertThat(atlasProgress.findStudentProgress(first, userUtilService.getUserByLogin(PREFIX + "student2").getId())).isEmpty();

        unitService.setCompletedForAllLectureUnits(List.of(video), userUtilService.getUserByLogin(PREFIX + "student1"));
        assertThat(completions.existsByLectureUnit_IdAndUser_Id(video.getId(), userId)).isFalse();
        var path = LECTURES + lecture.getId() + "/lecture-units/" + video.getId() + "/completion?competencyId=" + first + "&completed=";
        assertThat(request.postWithResponseBody(path + "true", null, CompetencyProgressDTO.class, HttpStatus.OK, null).progress()).isEqualTo(100);
        assertThat(request.postWithResponseBody(path + "false", null, CompetencyProgressDTO.class, HttpStatus.OK, null).progress()).isEqualTo(50);

        save(checkpoint(revision, checkpoint.version(), 120, 55, 120));
        expectProgress(first, 100);
        assertThat(unitApi.findWatchedUnits(userId, Set.of(video.getId()))).containsExactly(video.getId());
        request.delete(progressPath() + "?mediaRevision=" + revision, HttpStatus.NO_CONTENT);
        expectProgress(first, 0);
        expectProgress(second, 0);
        assertThat(unitApi.findViewers(video.getId())).isEmpty();
    }

    @Test
    void partialVideoAndCompletedReadingUseTheSameFractionForProgressAndConfidence() throws Exception {
        long equal = linkVideo("Equal weights");
        long weighted = linkVideo("Emphasize the recording");
        var reading = lectureUtilService.createTextUnit(lecture);
        links.save(new CompetencyLectureUnitLink(competencies.findById(equal).orElseThrow(), reading, 1));
        links.save(new CompetencyLectureUnitLink(competencies.findById(weighted).orElseThrow(), reading, 0.5));
        completions.completeIfAbsent(reading.getId(), userId, now);

        save(checkpoint(playback().units().getFirst().mediaRevision(), 0, 60, 0, 60));
        expectProgress(equal, 75);
        await().atMost(10, TimeUnit.SECONDS).untilAsserted(() -> {
            var progressWithWeights = atlasProgress.findStudentProgress(weighted, userId).orElse(null);
            assertThat(progressWithWeights).isNotNull();
            assertThat(progressWithWeights.progress()).isEqualTo(75);
            // The weighted average is 2/3, so the existing confidence reduction reaches its cap.
            assertThat(progressWithWeights.confidence()).isEqualTo(0.75);
        });
    }

    @Test
    void firstIntervalAndFinalCheckpointRefreshEvenWithinAFivePercentBand() throws Exception {
        long competency = linkVideo("Recursion");
        var revision = playback().units().getFirst().mediaRevision();
        var saved = save(new LectureUnitProgressUpdateDTO(revision, 10.0, 1000.0, 0L, List.of(new LecturePlaybackRangeDTO(0.0, 10.0)), false));
        expectProgress(competency, 1);
        var periodic = save(new LectureUnitProgressUpdateDTO(revision, 20.0, 1000.0, saved.version(), List.of(new LecturePlaybackRangeDTO(10.0, 20.0)), false));
        assertThat(atlasProgress.findStudentProgress(competency, userId).orElseThrow().progress()).isEqualTo(1);
        save(new LectureUnitProgressUpdateDTO(revision, 20.0, 1000.0, periodic.version(), List.of(), true));
        expectProgress(competency, 2);
        courseResetService.resetStudentData(course.getId());
        assertThat(atlasProgress.findStudentProgress(competency, userId)).isEmpty();
        assertThat(progress.findForUser(userId, lecture.getId())).isEmpty();
    }

    @Test
    void finalCheckpointPublishesAnAlreadyCommittedIntervalAfterItsResponseWasLost() throws Exception {
        long competency = linkVideo("Recursion");
        var revision = playback().units().getFirst().mediaRevision();
        var first = save(new LectureUnitProgressUpdateDTO(revision, 10.0, 1000.0, 0L, List.of(new LecturePlaybackRangeDTO(0.0, 10.0)), false));
        expectProgress(competency, 1);
        var ranges = List.of(new LecturePlaybackRangeDTO(10.0, 30.0));
        save(new LectureUnitProgressUpdateDTO(revision, 30.0, 1000.0, first.version(), ranges, false));
        save(new LectureUnitProgressUpdateDTO(revision, 30.0, 1000.0, first.version(), ranges, true));
        expectProgress(competency, 3);
    }

    @Test
    void simultaneousFirstCheckpointsShareOneCursorAndKeepBothRanges() throws Exception {
        String revision = playback().units().getFirst().mediaRevision();
        var barrier = new CyclicBarrier(2);
        try (var executor = Executors.newVirtualThreadPerTaskExecutor()) {
            var a = executor.submit(() -> {
                barrier.await(10, TimeUnit.SECONDS);
                return playbackService.saveProgress(lecture.getId(), video.getId(), userId, checkpoint(revision, 0, 30, 0, 30));
            });
            var b = executor.submit(() -> {
                barrier.await(10, TimeUnit.SECONDS);
                return playbackService.saveProgress(lecture.getId(), video.getId(), userId, checkpoint(revision, 0, 60, 25, 60));
            });
            assertThat(a.get(15, TimeUnit.SECONDS).position()).isEqualTo(b.get(15, TimeUnit.SECONDS).position());
        }
        var result = playback().units().getFirst().progress();
        assertThat(result.version()).isPositive();
        assertThat(result.position()).isIn(30.0, 60.0);
        assertThat(result.watchedSeconds()).isEqualTo(60);
    }

    @Test
    void historyIsPrivateAndClearingDoesNotChangeCompletion() throws Exception {
        String revision = playback().units().getFirst().mediaRevision();
        completions.completeIfAbsent(video.getId(), userId, now);
        var saved = save(checkpoint(revision, 0, 12, 0, 12));
        userUtilService.changeUser(PREFIX + "student2");
        assertThat(playback().units().getFirst().progress()).isNull();
        request.delete(progressPath() + "?mediaRevision=" + revision, HttpStatus.NO_CONTENT);
        userUtilService.changeUser(PREFIX + "editor1");
        assertThat(playback().units().getFirst().progress()).isNull();
        userUtilService.changeUser(PREFIX + "student1");
        assertThat(playback().units().getFirst().progress().position()).isEqualTo(12);
        request.delete(progressPath() + "?mediaRevision=" + revision, HttpStatus.NO_CONTENT);
        request.put(progressPath(), checkpoint(revision, saved.version(), 14, 12, 14), HttpStatus.CONFLICT);
        assertThat(playback().units().getFirst().progress()).isNull();
        var resumed = save(checkpoint(revision, 0, 60, 51, 60));
        request.put(progressPath(), checkpoint(revision, saved.version(), 14, 12, 14), HttpStatus.CONFLICT);
        var stored = playback().units().getFirst().progress();
        assertThat(stored.position()).isEqualTo(60);
        assertThat(stored.version()).isEqualTo(resumed.version());
        assertThat(stored.watchedSeconds()).isEqualTo(10);
        assertThat(progress.findForUser(userId, lecture.getId()).getFirst().playedRanges()).isEqualTo("50-60");
        assertThat(completions.existsByLectureUnit_IdAndUser_Id(video.getId(), userId)).isTrue();
    }

    @Test
    void exportContainsOnlyPersonalCoverageAndRemovingTheUnitRemovesHistory(@TempDir Path directory) throws Exception {
        var update = checkpoint(playback().units().getFirst().mediaRevision(), 0, 23, 3, 23);
        save(update);
        export.createLectureProgressExport(userUtilService.getUserByLogin(PREFIX + "student2").getId(), directory);
        Path file = directory.resolve("lecture_unit_progress.csv");
        assertThat(file).doesNotExist();
        export.createLectureProgressExport(userId, directory);
        assertThat(Files.readString(file)).contains(update.mediaRevision(), "0-20").doesNotContain(VIDEO, "3-23");
        videos.deleteById(video.getId());
        assertThat(progress.findForUser(userId, lecture.getId())).isEmpty();
    }

    @Test
    void removeHistoryOnlyWhenTheRecordingIsActuallyReplaced() throws Exception {
        String revision = playback().units().getFirst().mediaRevision();
        save(checkpoint(revision, 0, 25, 0, 25));
        assertThat(videos.updateVideoSourceIfUnchanged(video.getId(), "stale", null, true)).isFalse();
        assertThat(videos.updateVideoSourceIfUnchanged(video.getId(), VIDEO, VIDEO + "?t=12", false)).isTrue();
        assertThat(playback().units().getFirst().progress().position()).isEqualTo(25);

        assertThat(videos.updateVideoSourceIfUnchanged(video.getId(), VIDEO + "?t=12", "https://example.org/iframe", true)).isTrue();
        assertThat(progress.findForUser(userId, lecture.getId())).isEmpty();
    }

    @Test
    void replacingTheRecordingHidesThePriorProgressAndRejectsLateWrites() throws Exception {
        String revision = playback().units().getFirst().mediaRevision();
        var saved = save(checkpoint(revision, 0, 25, 0, 25));
        videos.overwriteVideoSource(video.getId(), "https://www.youtube.com/watch?v=abcd1234XYZ&t=12");
        assertThat(playback().units().getFirst().progress().position()).isEqualTo(25);
        videos.overwriteVideoSource(video.getId(), "https://youtu.be/abcd1234XYY");
        var replacement = playback().units().getFirst();
        assertThat(replacement.progress()).isNull();
        assertThat(replacement.mediaRevision()).isNotEqualTo(revision);
        request.put(progressPath(), checkpoint(revision, saved.version(), 50, 25, 50), HttpStatus.CONFLICT);
        assertThat(save(checkpoint(replacement.mediaRevision(), 0, 3, 0, 3)).watchedSeconds()).isZero();
        request.delete(progressPath() + "?mediaRevision=" + revision, HttpStatus.CONFLICT);
        assertThat(playback().units().getFirst().progress().position()).isEqualTo(3);
    }

    @Test
    void tumLiveIdentityDoesNotResolveOrDependOnSignedUrlsAndIframesHaveNoHistory() throws Exception {
        String page = "https://live.rbg.tum.de/w/algo/42";
        when(tumLiveService.isTumLiveUrl(page)).thenReturn(true);
        when(tumLiveService.isTumLiveUrl(page + "?t=30")).thenReturn(true);
        videos.overwriteVideoSource(video.getId(), page);
        String revision = playback().units().getFirst().mediaRevision();
        var saved = save(checkpoint(revision, 0, 25, 0, 25));
        videos.overwriteVideoSource(video.getId(), page + "?t=30");
        assertThat(playback().units().getFirst().progress().position()).isEqualTo(25);
        verify(tumLiveService, never()).lookUpPlaylist(anyString());

        videos.overwriteVideoSource(video.getId(), "https://example.org/iframe");
        var iframe = playback().units().getFirst();
        assertThat(iframe.mediaRevision()).isNull();
        assertThat(iframe.progress()).isNull();
        request.put(progressPath(), checkpoint(revision, saved.version(), 50, 25, 50), HttpStatus.CONFLICT);
    }

    @Test
    void splitsPlaybackAtCheckpointsWithoutRoundingTheResumePosition() throws Exception {
        String revision = playback().units().getFirst().mediaRevision();
        var first = save(checkpoint(revision, 0, 14.75, 0, 14.75));
        assertThat(first.watchedSeconds()).isEqualTo(10);
        var second = save(checkpoint(revision, first.version(), 23.625, 14.75, 23.625));
        assertThat(second.watchedSeconds()).isEqualTo(20);
        assertThat(playback().units().getFirst().progress().position()).isEqualTo(23.625);
        var replay = save(checkpoint(revision, second.version(), 17, 12, 17));
        assertThat(replay.watchedSeconds()).isEqualTo(20);
        assertThat(progress.findForUser(userId, lecture.getId()).getFirst().playedRanges()).isEqualTo("0-20");
    }

    @Test
    void ninetyMinuteRecordingUsesOneBitPerTenSeconds() throws Exception {
        String revision = playback().units().getFirst().mediaRevision();
        var saved = save(new LectureUnitProgressUpdateDTO(revision, 5400.0, 5400.0, 0L, List.of(new LecturePlaybackRangeDTO(0.0, 5400.0)), null));
        assertThat(saved.watchedSeconds()).isEqualTo(5400);
        var row = progress.findForUser(userId, lecture.getId()).getFirst();
        assertThat(row.coverage().cardinality()).isEqualTo(540);
        assertThat(row.coverage().toByteArray()).hasSize(68);
    }

    @Test
    void storesTheLastIntervalOfTheLongestRecordingWithoutCountingTheSeek() throws Exception {
        String revision = playback().units().getFirst().mediaRevision();
        var ranges = List.of(new LecturePlaybackRangeDTO(0.0, 10.0), new LecturePlaybackRangeDTO(86_390.0, 86_400.0));
        save(new LectureUnitProgressUpdateDTO(revision, 86_400.0, 86_400.0, 0L, ranges, null));
        assertThat(playback().units().getFirst().progress().watchedSeconds()).isEqualTo(20);
        var row = progress.findForUser(userId, lecture.getId()).getFirst();
        assertThat(row.coverage().toByteArray()).hasSize(1080);
        assertThat(row.playedRanges()).isEqualTo("0-10, 86390-86400");
    }

    @Test
    void countsThePartialLastIntervalOnlyOnce() throws Exception {
        String revision = playback().units().getFirst().mediaRevision();
        var saved = save(new LectureUnitProgressUpdateDTO(revision, 0.0, 12.25, 0L, List.of(new LecturePlaybackRangeDTO(10.0, 12.25)), null));
        assertThat(saved.watchedSeconds()).isEqualTo(2.25);
        assertThat(progress.findForUser(userId, lecture.getId()).getFirst().playedRanges()).isEqualTo("10-12.25");
        var completed = save(new LectureUnitProgressUpdateDTO(revision, 12.25, 12.25, saved.version(), List.of(new LecturePlaybackRangeDTO(0.0, 12.25)), null));
        assertThat(completed.watchedSeconds()).isEqualTo(completed.duration());
        assertThat(progress.findForUser(userId, lecture.getId()).getFirst().playedRanges()).isEqualTo("0-12.25");
    }

    @Test
    void aRecordingShorterThanOneIntervalRetainsItsRealDurationAndCursor() throws Exception {
        String revision = playback().units().getFirst().mediaRevision();
        var first = save(new LectureUnitProgressUpdateDTO(revision, 1.0, 3.75, 0L, List.of(new LecturePlaybackRangeDTO(0.0, 1.0)), null));
        assertThat(first.watchedSeconds()).isZero();
        var second = save(new LectureUnitProgressUpdateDTO(revision, 2.5, 3.75, first.version(), List.of(new LecturePlaybackRangeDTO(1.0, 2.5)), null));
        assertThat(second.watchedSeconds()).isEqualTo(3.75);
        assertThat(second.position()).isEqualTo(2.5);
        assertThat(progress.findForUser(userId, lecture.getId()).getFirst().playedRanges()).isEqualTo("0-3.75");
    }

    @Test
    void rejectsMalformedPositionsDurationsAndIntervals() throws Exception {
        String revision = playback().units().getFirst().mediaRevision();
        request.put(progressPath(), checkpoint(revision, 0, 121, 10, 20), HttpStatus.BAD_REQUEST);
        request.put(progressPath(), checkpoint(revision, 0, 10, 10, 9), HttpStatus.BAD_REQUEST);
        request.put(progressPath(), checkpoint(revision, 0, 10, -1, 9), HttpStatus.BAD_REQUEST);
        request.put(progressPath(), checkpoint(revision, 0, 10, 80, 125), HttpStatus.BAD_REQUEST);
        request.put(progressPath(), new LectureUnitProgressUpdateDTO(revision, 0.0, 86401.0, 0L, List.of(), null), HttpStatus.BAD_REQUEST);
        request.put(progressPath(), new LectureUnitProgressUpdateDTO(revision, 0.0, 20.0, 0L, Collections.nCopies(257, new LecturePlaybackRangeDTO(0.0, 1.0)), null),
                HttpStatus.BAD_REQUEST);
        assertThat(playback().units().getFirst().progress()).isNull();
    }

    @Test
    void checksCourseAndUnitAssociationBeforeEachOperation() throws Exception {
        String revision = playback().units().getFirst().mediaRevision();
        var other = lectureUtilService.createLecture(course);
        var wrongPath = LECTURES + other.getId() + "/lecture-units/" + video.getId() + "/progress";
        request.put(wrongPath, checkpoint(revision, 0, 22, 1, 22), HttpStatus.NOT_FOUND);
        request.delete(wrongPath + "?mediaRevision=" + revision, HttpStatus.NOT_FOUND);
        request.put(announcement(lecture, video.getId()) + true, null, HttpStatus.FORBIDDEN);
        userUtilService.changeUser(PREFIX + "editor1");
        request.put(announcement(other, video.getId()) + true, null, HttpStatus.NOT_FOUND);

        userUtilService.createAndSaveUser(PREFIX + "outsider");
        userUtilService.changeUser(PREFIX + "outsider");
        request.get(LECTURES + lecture.getId() + "/playback", HttpStatus.FORBIDDEN, String.class);
        request.put(progressPath(), checkpoint(revision, 0, 22, 1, 22), HttpStatus.FORBIDDEN);
        request.delete(progressPath() + "?mediaRevision=" + revision, HttpStatus.FORBIDDEN);
    }

    @Test
    void attachmentReleaseAppliesToBothPlaybackAndProgressWhenUnitHasNoDate() throws Exception {
        String revision = playback().units().getFirst().mediaRevision();
        save(checkpoint(revision, 0, 60, 0, 60));
        assertThat(unitApi.findVideoFractions(Set.of(userId), Set.of(video.getId())).get(userId)).containsEntry(video.getId(), 0.5);
        var attachment = LectureFactory.generateAttachment(now.plusMinutes(30));
        attachment.setAttachmentVideoUnit(video);
        attachments.save(attachment);
        assertThat(unitApi.findVideoFractions(Set.of(userId), Set.of(video.getId()))).isEmpty();
        assertThat(playback().units()).isEmpty();
        request.put(progressPath(), checkpoint(revision, 0, 22, 1, 22), HttpStatus.FORBIDDEN);
        request.delete(progressPath() + "?mediaRevision=" + revision, HttpStatus.FORBIDDEN);
    }

    @Test
    void instructorOrderAndFirstAnnouncedGapSurviveHiddenUnits() throws Exception {
        var hidden = LectureFactory.generateTextUnit("Private draft", "Secret");
        hidden.setReleaseDate(now.plusDays(2));
        var announced = LectureFactory.generateTextUnit("Unpublished", "Secret");
        announced.setReleaseDate(now.plusDays(1));
        var after = LectureFactory.generateTextUnit("Released notes", "Available");
        var before = LectureFactory.generateTextUnit("Introduction", "Read first");
        lecture.addLectureUnit(hidden);
        lecture.addLectureUnit(announced);
        lecture.addLectureUnit(after);
        lecture.addLectureUnit(before);
        lecture = lectures.save(lecture);
        var ids = lecture.getLectureUnits().stream().map(unit -> unit.getId()).toList();
        lecture.reorderLectureUnits(List.of(ids.get(4), video.getId(), ids.get(1), ids.get(2), ids.get(3)));
        lectures.save(lecture);
        assertThat(playback().units()).extracting(LecturePlaybackUnitDTO::nextReleaseDate).containsOnlyNulls();

        userUtilService.changeUser(PREFIX + "editor1");
        String path = announcement(lecture, ids.get(2));
        request.put(path + true, null, HttpStatus.NO_CONTENT);
        assertThat(playback().announcedUnitIds()).containsExactly(ids.get(2));
        userUtilService.changeUser(PREFIX + "student1");
        queryInterceptor.startQueryCount();
        var result = playback();
        assertThat(result.announcedUnitIds()).isNull();
        assertThat(result.units()).extracting(LecturePlaybackUnitDTO::unitId).containsExactly(ids.get(4), video.getId(), ids.get(3));
        assertThat(result.units().get(1).nextReleaseDate().toInstant()).isEqualTo(announced.getReleaseDate().toInstant());
        assertThat(queryInterceptor.getStatements()).filteredOn(statement -> statement.contains(" from lecture_unit_progress ")).hasSize(1);
        assertThat(queryInterceptor.getStatements()).noneMatch(statement -> statement.contains(" from lecture_unit_user "));

        userUtilService.changeUser(PREFIX + "editor1");
        request.put(path + false, null, HttpStatus.NO_CONTENT);
        assertThat(playback().units()).extracting(LecturePlaybackUnitDTO::nextReleaseDate).containsOnlyNulls();
    }

    @Test
    void onlyDatedRegularLecturesCanBeDestinationsAndOnlyReleasedOnesHaveIdentifiers() throws Exception {
        var tutorial = LectureFactory.generateLecture("Tutorial", null, now.plusDays(1), null, course);
        tutorial.setIsTutorialLecture(true);
        lectures.save(tutorial);
        var undated = lectureUtilService.createLecture(course);
        var next = LectureFactory.generateLecture("Next lecture", null, null, now.plusDays(2), course);
        var future = LectureFactory.generateTextUnit("Private name", "Hidden");
        future.setReleaseDate(now.plusDays(4));
        next.addLectureUnit(future);
        lectures.save(next);
        var tied = lectureUtilService.createLecture(course, now.plusDays(2), null);
        lectureUtilService.createTextUnit(tied);
        assertThat(playback().nextLecture()).isNull();

        userUtilService.changeUser(PREFIX + "editor1");
        request.put(announcement(next, future.getId()) + true, null, HttpStatus.NO_CONTENT);
        userUtilService.changeUser(PREFIX + "student1");
        var announced = playback().nextLecture();
        assertThat(announced.releaseDate().toInstant()).isEqualTo(future.getReleaseDate().toInstant());
        assertThat(announced.lectureId()).isNull();
        assertThat(announced.title()).isNull();
        assertThat(announced.unitId()).isNull();

        var notes = lectureUtilService.createTextUnit(next);
        var destination = playback().nextLecture();
        assertThat(destination.lectureId()).isEqualTo(next.getId());
        assertThat(destination.title()).isEqualTo(next.getTitle());
        assertThat(destination.unitId()).isEqualTo(notes.getId());
        assertThat(destination.releaseDate()).isNull();
        assertThat(request.get(LECTURES + tutorial.getId() + "/playback", HttpStatus.OK, LecturePlaybackDTO.class).nextLecture()).isNull();
        assertThat(request.get(LECTURES + undated.getId() + "/playback", HttpStatus.OK, LecturePlaybackDTO.class).nextLecture()).isNull();
        assertThat(request.get(LECTURES + next.getId() + "/playback", HttpStatus.OK, LecturePlaybackDTO.class).nextLecture().lectureId()).isEqualTo(tied.getId());
        assertThat(request.get(LECTURES + tied.getId() + "/playback", HttpStatus.OK, LecturePlaybackDTO.class).nextLecture()).isNull();
    }

    @Test
    void exerciseNeedsTheCorrectCourseReleaseAndPersonalLtiLaunch() throws Exception {
        var exercise = textExerciseUtilService.createIndividualTextExercise(course, now.minusDays(1), now.plusDays(1), now.plusDays(2));
        var unit = lectureUtilService.createExerciseUnit(exercise, lecture);
        var foreign = textExerciseUtilService.createIndividualTextExercise(courseUtilService.addEmptyCourse(), now.minusDays(1), now.plusDays(1), now.plusDays(2));
        lectureUtilService.createExerciseUnit(foreign, lecture);
        var hidden = textExerciseUtilService.createIndividualTextExercise(course, now.plusDays(2), now.plusDays(3), now.plusDays(4));
        lectureUtilService.createExerciseUnit(hidden, lecture);
        assertThat(playback().units()).extracting(LecturePlaybackUnitDTO::unitId).containsExactly(video.getId(), unit.getId());

        course.setOnlineCourse(true);
        courseRepository.save(course);
        assertThat(playback().units()).extracting(LecturePlaybackUnitDTO::unitId).containsExactly(video.getId());
        var launch = LtiResourceLaunch.from(new Lti13LaunchRequest("issuer", "student", "deployment", "resource-" + exercise.getId(), "target", null, "client"));
        launch.setExercise(exercise);
        launch.setUser(userUtilService.getUserByLogin(PREFIX + "student1"));
        launches.save(launch);
        assertThat(playback().units()).extracting(LecturePlaybackUnitDTO::unitId).containsExactly(video.getId(), unit.getId());
        userUtilService.changeUser(PREFIX + "student2");
        assertThat(playback().units()).extracting(LecturePlaybackUnitDTO::unitId).containsExactly(video.getId());
    }
}
