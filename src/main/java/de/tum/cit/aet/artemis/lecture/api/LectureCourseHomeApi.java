package de.tum.cit.aet.artemis.lecture.api;

import java.time.Instant;
import java.time.ZoneOffset;
import java.time.ZonedDateTime;
import java.util.BitSet;
import java.util.Objects;
import java.util.stream.Stream;

import org.jspecify.annotations.Nullable;
import org.springframework.context.annotation.Conditional;
import org.springframework.context.annotation.Lazy;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Controller;

import de.tum.cit.aet.artemis.account.domain.User;
import de.tum.cit.aet.artemis.core.exception.AccessForbiddenException;
import de.tum.cit.aet.artemis.core.service.AuthorizationCheckService;
import de.tum.cit.aet.artemis.course.domain.CourseHomeSectionStatus;
import de.tum.cit.aet.artemis.course.domain.CourseHomeTargetKind;
import de.tum.cit.aet.artemis.course.dto.home.CourseHomeDTO;
import de.tum.cit.aet.artemis.course.dto.home.CourseHomeTargetDTO;
import de.tum.cit.aet.artemis.lecture.config.LectureEnabled;
import de.tum.cit.aet.artemis.lecture.dto.LectureCourseHomeDTO;
import de.tum.cit.aet.artemis.lecture.dto.LectureUnitProgressRowDTO;
import de.tum.cit.aet.artemis.lecture.repository.LectureHomeRepository;
import de.tum.cit.aet.artemis.videosource.service.VideoSourceResolverService;

@Controller
@Lazy
@Conditional(LectureEnabled.class)
public class LectureCourseHomeApi extends AbstractLectureApi {

    private final LectureHomeRepository lectures;

    private final AuthorizationCheckService authorization;

    private final VideoSourceResolverService videos;

    public LectureCourseHomeApi(LectureHomeRepository lectures, AuthorizationCheckService authorization, VideoSourceResolverService videos) {
        this.lectures = lectures;
        this.authorization = authorization;
        this.videos = videos;
    }

    /**
     * @param courseId       course currently open
     * @param user           authenticated viewer
     * @param asOf           server time for this snapshot
     * @param exerciseUnitId last exercise opened from this lecture player, if any
     * @return the accessible exercise or the latest unfinished recording
     */
    public CourseHomeDTO.@Nullable ResumeDTO resume(long courseId, User user, Instant asOf, @Nullable Long exerciseUnitId) {
        if (!authorization.isAtLeastStudentInCourse(courseId)) {
            throw new AccessForbiddenException("course", courseId);
        }
        var now = asOf.atZone(ZoneOffset.UTC);
        if (exerciseUnitId != null) {
            var exercise = lectures.findExerciseToResume(courseId, user.getId(), now, exerciseUnitId);
            if (exercise.isPresent()) {
                var row = exercise.get();
                return new CourseHomeDTO.ResumeDTO(row.lectureId(), row.lectureTitle(), row.unitId(), row.title(), row.exerciseId(), null, null, null, null);
            }
        }
        // A replay can leave a cursor in a fully watched recording. Check coverage before selecting the first match.
        for (var row : lectures.findRecordingsToResume(courseId, user.getId(), now)) {
            double watched = LectureUnitProgressRowDTO.watchedSeconds(BitSet.valueOf(row.coverage()), row.duration());
            if (watched < row.duration() && row.revision().equals(videos.mediaRevision(row.source()))) {
                int percent = (int) Math.floor(watched * 100 / row.duration());
                return new CourseHomeDTO.ResumeDTO(row.lectureId(), row.lectureTitle(), row.unitId(), row.title(), null, videos.thumbnail(row.source()), row.position(),
                        row.duration(), percent);
            }
        }
        return null;
    }

    /**
     * Loads the authorized, bounded Home summary without resource graphs or read-state writes.
     *
     * @param courseId the authorized course identifier
     * @param user     the authenticated user
     * @param asOf     the single server timestamp for this snapshot
     * @param since    the preserved new-content baseline
     * @return published lecture candidates for this student
     */
    public LectureCourseHomeDTO load(long courseId, User user, Instant asOf, Instant since) {
        return load(courseId, user, asOf, since, true);
    }

    /**
     * Read only the current inputs to the welcome fingerprint.
     *
     * @param courseId course to check
     * @param user     authenticated viewer
     * @param asOf     snapshot time
     * @param since    publication baseline
     * @return the authorized section without page-only data
     */
    public LectureCourseHomeDTO loadForWelcome(long courseId, User user, Instant asOf, Instant since) {
        return load(courseId, user, asOf, since, false);
    }

    private LectureCourseHomeDTO load(long courseId, User user, Instant asOf, Instant since, boolean includePageData) {
        if (!authorization.isAtLeastStudentInCourse(courseId)) {
            throw new AccessForbiddenException("course", courseId);
        }
        var now = ZonedDateTime.ofInstant(asOf, ZoneOffset.UTC);
        // New lectures sort ahead of the review candidate. Keep just the first row when nothing is new.
        var recent = lectures.findMostRecent(courseId, user.getId(), now, PageRequest.of(0, 3));
        var updates = recent.stream().filter(row -> row.getPublicationDate() != null && row.getPublicationDate().toInstant().isAfter(since)).toList();
        boolean isNew = !updates.isEmpty();
        var rows = isNew ? updates : recent.stream().limit(1).toList();
        Instant nextRefresh = null;
        if (includePageData) {
            var changes = lectures.findChanges(courseId, user.getId(), now);
            nextRefresh = Stream.of(changes.getUnitRelease(), changes.getAttachmentRelease(), changes.getExerciseRelease()).filter(Objects::nonNull).map(ZonedDateTime::toInstant)
                    .filter(date -> date.isAfter(asOf)).min(Instant::compareTo).orElse(null);
        }
        return new LectureCourseHomeDTO(CourseHomeSectionStatus.AVAILABLE,
                rows.stream().map(row -> new CourseHomeDTO.ItemDTO(row.getTitle(), new CourseHomeTargetDTO(CourseHomeTargetKind.LECTURE, row.getId(), null, null),
                        row.getPublicationDate() == null ? null : row.getPublicationDate().toInstant(), null, isNew ? "NEW_LECTURE" : "REVIEW")).toList(),
                nextRefresh);
    }
}
