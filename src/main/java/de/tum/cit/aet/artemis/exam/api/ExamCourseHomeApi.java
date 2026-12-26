package de.tum.cit.aet.artemis.exam.api;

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
import de.tum.cit.aet.artemis.exam.config.ExamEnabled;
import de.tum.cit.aet.artemis.exam.dto.ExamCourseHomeDTO;
import de.tum.cit.aet.artemis.exam.repository.ExamHomeRepository;

@Controller
@Lazy
@Conditional(ExamEnabled.class)
public class ExamCourseHomeApi extends AbstractExamApi {

    private final ExamHomeRepository exams;

    private final AuthorizationCheckService authorization;

    public ExamCourseHomeApi(ExamHomeRepository exams, AuthorizationCheckService authorization) {
        this.exams = exams;
        this.authorization = authorization;
    }

    /**
     * Loads the authorized, bounded Home summary without resource graphs or read-state writes.
     *
     * @param courseId the authorized course identifier
     * @param user     the authenticated user
     * @param asOf     the single server timestamp for this snapshot
     * @param since    the preserved new-content baseline
     * @return the next eligible registered exam, when one exists
     */
    public ExamCourseHomeDTO load(long courseId, User user, Instant asOf, Instant since) {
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
    public ExamCourseHomeDTO loadForWelcome(long courseId, User user, Instant asOf, Instant since) {
        return load(courseId, user, asOf, since, false);
    }

    private ExamCourseHomeDTO load(long courseId, User user, Instant asOf, Instant since, boolean includePageData) {
        if (!authorization.isAtLeastStudentInCourse(courseId)) {
            throw new AccessForbiddenException("course", courseId);
        }
        var now = ZonedDateTime.ofInstant(asOf, ZoneOffset.UTC);
        Instant nextRefresh = null;
        if (includePageData) {
            var changes = exams.findChanges(courseId, user.getId(), now, now.plusHours(24));
            nextRefresh = Stream.of(changes.getVisibleAt(), changes.getFutureStart() == null ? null : changes.getFutureStart().minusHours(24)).filter(Objects::nonNull)
                    .map(ZonedDateTime::toInstant).filter(date -> date.isAfter(asOf)).min(Instant::compareTo).orElse(null);
        }
        return new ExamCourseHomeDTO(CourseHomeSectionStatus.AVAILABLE,
                exams.findUpcoming(courseId, user.getId(), now, now.plusHours(24), PageRequest.of(0, 1)).stream().map(row -> new CourseHomeDTO.ItemDTO(row.getTitle(),
                        new CourseHomeTargetDTO(CourseHomeTargetKind.EXAM, row.getId(), null, null), null, row.getStartDate().toInstant(), "EXAM_SOON")).toList(),
                nextRefresh);
    }
}
