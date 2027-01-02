package de.tum.cit.aet.artemis.lecture.web;

import jakarta.validation.Valid;

import org.springframework.context.annotation.Conditional;
import org.springframework.context.annotation.Lazy;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import de.tum.cit.aet.artemis.account.repository.UserRepository;
import de.tum.cit.aet.artemis.core.domain.FeatureInteraction;
import de.tum.cit.aet.artemis.core.exception.EntityNotFoundException;
import de.tum.cit.aet.artemis.core.security.annotations.enforceRoleInLecture.EnforceAtLeastEditorInLecture;
import de.tum.cit.aet.artemis.core.security.annotations.enforceRoleInLecture.EnforceAtLeastStudentInLecture;
import de.tum.cit.aet.artemis.core.service.featureusage.FeatureUsage;
import de.tum.cit.aet.artemis.core.service.featureusage.UsageInteraction;
import de.tum.cit.aet.artemis.core.service.featureusage.UserFeature;
import de.tum.cit.aet.artemis.lecture.config.LectureEnabled;
import de.tum.cit.aet.artemis.lecture.dto.LecturePlaybackDTO;
import de.tum.cit.aet.artemis.lecture.dto.LectureUnitProgressDTO;
import de.tum.cit.aet.artemis.lecture.dto.LectureUnitProgressUpdateDTO;
import de.tum.cit.aet.artemis.lecture.repository.LecturePlaybackRepository;
import de.tum.cit.aet.artemis.lecture.service.LecturePlaybackService;
import io.swagger.v3.oas.annotations.responses.ApiResponse;

/** Private lecture playback and explicit publication of upcoming release dates. */
@Conditional(LectureEnabled.class)
@Lazy
@FeatureUsage(UserFeature.LECTURE_VIDEO)
@RestController
@RequestMapping("api/lecture/")
public class LecturePlaybackResource {

    private final LecturePlaybackService playbackService;

    private final LecturePlaybackRepository playbackRepository;

    private final UserRepository userRepository;

    public LecturePlaybackResource(LecturePlaybackService playbackService, LecturePlaybackRepository playbackRepository, UserRepository userRepository) {
        this.playbackService = playbackService;
        this.playbackRepository = playbackRepository;
        this.userRepository = userRepository;
    }

    /**
     * @param lectureId the lecture the learner opened
     * @return the released sequence and the signed-in user's recording progress
     */
    @GetMapping("lectures/{lectureId}/playback")
    @EnforceAtLeastStudentInLecture
    @UsageInteraction(FeatureInteraction.AUTOMATIC)
    public ResponseEntity<LecturePlaybackDTO> getLecturePlayback(@PathVariable long lectureId) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(playbackService.getPlayback(lectureId, userRepository.getUserIdElseThrow()));
    }

    /**
     * @param lectureId     the lecture the learner opened
     * @param lectureUnitId the unit playing the recording
     * @param checkpoint    the observed position and played intervals
     * @return the saved resume position and merged watch coverage
     */
    @PutMapping("lectures/{lectureId}/lecture-units/{lectureUnitId}/progress")
    @EnforceAtLeastStudentInLecture
    @UsageInteraction(FeatureInteraction.AUTOMATIC)
    public ResponseEntity<LectureUnitProgressDTO> saveLectureUnitProgress(@PathVariable long lectureId, @PathVariable long lectureUnitId,
            @RequestBody @Valid LectureUnitProgressUpdateDTO checkpoint) {
        return ResponseEntity.ok(playbackService.saveProgress(lectureId, lectureUnitId, userRepository.getUserIdElseThrow(), checkpoint));
    }

    /**
     * @param lectureId     the lecture the learner opened
     * @param lectureUnitId the recording whose history to clear
     * @param mediaRevision the recording the student selected
     * @return 204 after clearing only the signed-in user's recording history
     */
    @DeleteMapping("lectures/{lectureId}/lecture-units/{lectureUnitId}/progress")
    @EnforceAtLeastStudentInLecture
    @ApiResponse(responseCode = "204", description = "Watch history cleared")
    public ResponseEntity<Void> clearLectureUnitProgress(@PathVariable long lectureId, @PathVariable long lectureUnitId, @RequestParam String mediaRevision) {
        playbackService.clearProgress(lectureId, lectureUnitId, userRepository.getUserIdElseThrow(), mediaRevision);
        return ResponseEntity.noContent().build();
    }

    /**
     * @param lectureId     the lecture the editor manages
     * @param lectureUnitId the unit whose release date to announce or hide
     * @param announce      whether students may see this date before release
     * @return 204 after saving the preference
     */
    @PutMapping("lectures/{lectureId}/lecture-units/{lectureUnitId}/announce-release")
    @EnforceAtLeastEditorInLecture
    @FeatureUsage(UserFeature.LECTURE_AUTHORING)
    @ApiResponse(responseCode = "204", description = "Release announcement preference saved")
    public ResponseEntity<Void> setLectureUnitReleaseAnnouncement(@PathVariable long lectureId, @PathVariable long lectureUnitId, @RequestParam boolean announce) {
        if (playbackRepository.updateReleaseAnnouncement(lectureId, lectureUnitId, announce) == 0) {
            throw new EntityNotFoundException("LectureUnit", lectureUnitId);
        }
        return ResponseEntity.noContent().build();
    }
}
