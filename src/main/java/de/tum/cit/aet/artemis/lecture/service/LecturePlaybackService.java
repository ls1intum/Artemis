package de.tum.cit.aet.artemis.lecture.service;

import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;

import org.apache.commons.codec.digest.DigestUtils;
import org.jspecify.annotations.Nullable;
import org.springframework.context.annotation.Conditional;
import org.springframework.context.annotation.Lazy;
import org.springframework.stereotype.Service;

import de.tum.cit.aet.artemis.atlas.api.CompetencyProgressApi;
import de.tum.cit.aet.artemis.core.exception.AccessForbiddenException;
import de.tum.cit.aet.artemis.core.exception.ConflictException;
import de.tum.cit.aet.artemis.core.exception.EntityNotFoundException;
import de.tum.cit.aet.artemis.core.service.AuthorizationCheckService;
import de.tum.cit.aet.artemis.lecture.config.LectureEnabled;
import de.tum.cit.aet.artemis.lecture.dto.LecturePlaybackContextDTO;
import de.tum.cit.aet.artemis.lecture.dto.LecturePlaybackDTO;
import de.tum.cit.aet.artemis.lecture.dto.LecturePlaybackDTO.LecturePlaybackUnitDTO;
import de.tum.cit.aet.artemis.lecture.dto.LecturePlaybackDTO.NextLectureDTO;
import de.tum.cit.aet.artemis.lecture.dto.LecturePlaybackRowDTO;
import de.tum.cit.aet.artemis.lecture.dto.LectureUnitProgressDTO;
import de.tum.cit.aet.artemis.lecture.dto.LectureUnitProgressRowDTO;
import de.tum.cit.aet.artemis.lecture.dto.LectureUnitProgressUpdateDTO;
import de.tum.cit.aet.artemis.lecture.repository.LecturePlaybackRepository;
import de.tum.cit.aet.artemis.lecture.repository.LectureUnitProgressRepository;
import de.tum.cit.aet.artemis.lti.api.LtiApi;
import de.tum.cit.aet.artemis.videosource.service.VideoSourceResolverService;
import de.tum.cit.aet.artemis.videosource.service.YouTubeUrlService;

/** Playback contributes to competency progress independently of manual completion and grades. */
@Conditional(LectureEnabled.class)
@Lazy
@Service
public class LecturePlaybackService {

    private final LecturePlaybackRepository playbackRepository;

    private final LectureUnitProgressRepository progressRepository;

    private final AuthorizationCheckService authorization;

    private final Optional<LtiApi> ltiApi;

    private final YouTubeUrlService youTubeUrlService;

    private final VideoSourceResolverService videoSourceResolver;

    private final Optional<CompetencyProgressApi> competencyProgressApi;

    public LecturePlaybackService(LecturePlaybackRepository playbackRepository, LectureUnitProgressRepository progressRepository, AuthorizationCheckService authorization,
            Optional<LtiApi> ltiApi, YouTubeUrlService youTubeUrlService, VideoSourceResolverService videoSourceResolver, Optional<CompetencyProgressApi> competencyProgressApi) {
        this.playbackRepository = playbackRepository;
        this.progressRepository = progressRepository;
        this.authorization = authorization;
        this.ltiApi = ltiApi;
        this.youTubeUrlService = youTubeUrlService;
        this.videoSourceResolver = videoSourceResolver;
        this.competencyProgressApi = competencyProgressApi;
    }

    /**
     * @param lectureId the lecture the learner opened
     * @param userId    the signed-in learner
     * @return the authorized destinations, with the learner's recording summaries read in one batch
     */
    public LecturePlaybackDTO getPlayback(long lectureId, long userId) {
        var context = playbackRepository.findPlaybackContext(lectureId).orElseThrow(() -> new EntityNotFoundException("Lecture", lectureId));
        var ids = context.nextLectureId() == null ? List.of(lectureId) : List.of(lectureId, context.nextLectureId());
        var rows = playbackRepository.findPlaybackRows(context.courseId(), ids);
        var announced = authorization.isAtLeastEditorInCourse(context.courseId())
                ? rows.stream().filter(row -> row.lectureId() == lectureId && row.announced()).map(LecturePlaybackRowDTO::unitId).toList()
                : null;
        var available = filterLaunchedExercises(rows, userId, context.onlineCourse());
        var history = progressRepository.findForUser(userId, lectureId).stream().collect(Collectors.toMap(LectureUnitProgressRowDTO::unitId, Function.identity()));
        return new LecturePlaybackDTO(context.courseId(), releasedUnits(lectureId, available, history), nextLecture(context, available), announced);
    }

    private List<LecturePlaybackRowDTO> filterLaunchedExercises(List<LecturePlaybackRowDTO> rows, long userId, boolean onlineCourse) {
        if (!onlineCourse) {
            return rows;
        }
        var exercises = rows.stream().map(LecturePlaybackRowDTO::exerciseId).filter(Objects::nonNull).collect(Collectors.toSet());
        if (exercises.isEmpty()) {
            return rows;
        }
        Set<Long> launched = ltiApi.map(api -> api.findLaunchedExerciseIds(userId, exercises)).orElse(Set.of());
        return rows.stream().filter(row -> row.exerciseId() == null || launched.contains(row.exerciseId())).toList();
    }

    private List<LecturePlaybackUnitDTO> releasedUnits(long lectureId, List<LecturePlaybackRowDTO> rows, Map<Long, LectureUnitProgressRowDTO> history) {
        List<LecturePlaybackUnitDTO> units = new ArrayList<>();
        for (var row : rows) {
            if (row.lectureId() != lectureId) {
                continue;
            }
            if (!row.released()) {
                // A completely hidden unit has no effect, even on the count. Only the first announced gap needs to stop the player.
                if (row.announced() && !units.isEmpty() && units.getLast().nextReleaseDate() == null) {
                    var previous = units.removeLast();
                    units.add(new LecturePlaybackUnitDTO(previous.unitId(), previous.mediaRevision(), previous.progress(), row.releaseDate()));
                }
            }
            else {
                var revision = mediaRevision(row.videoSource());
                var saved = history.get(row.unitId());
                var progress = saved != null && saved.mediaRevision().equals(revision) ? saved.summary() : null;
                units.add(new LecturePlaybackUnitDTO(row.unitId(), revision, progress, null));
            }
        }
        return units;
    }

    private static @Nullable NextLectureDTO nextLecture(LecturePlaybackContextDTO context, List<LecturePlaybackRowDTO> rows) {
        if (context.nextLectureId() == null) {
            return null;
        }
        ZonedDateTime announced = null;
        for (var row : rows) {
            if (row.lectureId() == context.nextLectureId()) {
                if (row.released()) {
                    return new NextLectureDTO(row.lectureId(), context.nextTitle(), row.unitId(), null);
                }
                if (announced == null && row.announced()) {
                    announced = row.releaseDate();
                }
            }
        }
        return announced == null ? null : new NextLectureDTO(null, null, null, announced);
    }

    /**
     * @param lectureId  the lecture the learner opened
     * @param unitId     the unit playing the recording
     * @param userId     the signed-in learner
     * @param checkpoint the observed position and played intervals
     * @return the cursor and distinct watched time after merging this checkpoint
     */
    public LectureUnitProgressDTO saveProgress(long lectureId, long unitId, long userId, LectureUnitProgressUpdateDTO checkpoint) {
        String source = releasedSource(lectureId, unitId, checkpoint.mediaRevision());
        var result = progressRepository.recordCheckpoint(userId, lectureId, unitId, source, checkpoint, checkpoint.playedIntervals());
        if (result.refresh()) {
            competencyProgressApi.ifPresent(api -> api.refreshPlayback(unitId, userId));
        }
        return result.progress();
    }

    /**
     * Clearing watch history leaves the unit's completion untouched.
     *
     * @param lectureId the lecture the learner opened
     * @param unitId    the unit whose recording history to clear
     * @param userId    the signed-in learner
     * @param revision  the recording the student selected
     */
    public void clearProgress(long lectureId, long unitId, long userId, String revision) {
        releasedSource(lectureId, unitId, revision);
        if (progressRepository.clearProgress(userId, unitId, revision) > 0) {
            competencyProgressApi.ifPresent(api -> api.refreshPlayback(unitId, userId));
        }
    }

    private String releasedSource(long lectureId, long unitId, String revision) {
        var unit = playbackRepository.findRecording(lectureId, unitId).orElseThrow(() -> new EntityNotFoundException("AttachmentVideoUnit", unitId));
        if (!unit.released()) {
            throw new AccessForbiddenException("AttachmentVideoUnit", unitId);
        }
        if (unit.videoSource() == null || unit.videoSource().isBlank()) {
            throw new EntityNotFoundException("Recording", unitId);
        }
        if (!revision.equals(mediaRevision(unit.videoSource()))) {
            throw new ConflictException("The recording changed", "lectureUnit", "playbackChanged");
        }
        return unit.videoSource();
    }

    /**
     * @param videoSource stored recording URL
     * @return the stable identity of a supported recording, independent of signed playlists, slides and YouTube start times
     */
    @Nullable
    public String mediaRevision(@Nullable String videoSource) {
        if (!videoSourceResolver.isSupportedSource(videoSource)) {
            return null;
        }
        String identity = youTubeUrlService.extractYouTubeVideoId(videoSource).map(id -> "youtube:" + id).orElseGet(() -> videoSource.split("[?#]", 2)[0]);
        return DigestUtils.sha256Hex(identity);
    }
}
