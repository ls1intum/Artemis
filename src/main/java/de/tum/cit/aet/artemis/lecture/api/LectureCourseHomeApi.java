package de.tum.cit.aet.artemis.lecture.api;

import java.time.Instant;
import java.time.ZoneOffset;
import java.time.ZonedDateTime;
import java.util.Objects;
import java.util.stream.Stream;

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
import de.tum.cit.aet.artemis.lecture.repository.LectureHomeRepository;

@Controller
@Lazy
@Conditional(LectureEnabled.class)
public class LectureCourseHomeApi extends AbstractLectureApi {

    private final LectureHomeRepository lectures;

    private final AuthorizationCheckService authorization;

    public LectureCourseHomeApi(LectureHomeRepository lectures, AuthorizationCheckService authorization) {
        this.lectures = lectures;
        this.authorization = authorization;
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
