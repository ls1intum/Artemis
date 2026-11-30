package de.tum.cit.aet.artemis.course.service.home;

import static de.tum.cit.aet.artemis.core.config.Constants.PROFILE_CORE;
import static de.tum.cit.aet.artemis.core.config.Constants.QUIZ_GRACE_PERIOD_IN_SECONDS;

import java.time.Instant;
import java.time.ZoneOffset;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.stream.Stream;

import org.jspecify.annotations.Nullable;
import org.springframework.context.annotation.Lazy;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Service;

import de.tum.cit.aet.artemis.account.domain.User;
import de.tum.cit.aet.artemis.core.exception.AccessForbiddenException;
import de.tum.cit.aet.artemis.core.service.AuthorizationCheckService;
import de.tum.cit.aet.artemis.course.domain.CourseHomeTargetKind;
import de.tum.cit.aet.artemis.course.domain.CourseHomeWelcomeCase;
import de.tum.cit.aet.artemis.course.dto.home.CourseHomeDTO;
import de.tum.cit.aet.artemis.course.dto.home.CourseHomeLearningDTO;
import de.tum.cit.aet.artemis.course.dto.home.CourseHomeTargetDTO;
import de.tum.cit.aet.artemis.exercise.repository.ExerciseHomeRepository;

/** Loads constant-size scalar candidates, applying visibility in the database before paging. */
@Service
@Lazy
@Profile(PROFILE_CORE)
public class CourseHomeLearningService {

    private static final int DUE_SOON_HOURS = 72;

    private final ExerciseHomeRepository exercises;

    private final AuthorizationCheckService authorization;

    public CourseHomeLearningService(ExerciseHomeRepository exercises, AuthorizationCheckService authorization) {
        this.exercises = exercises;
        this.authorization = authorization;
    }

    /**
     * Loads the authorized, bounded Home summary without resource graphs or read-state writes.
     *
     * @param courseId the authorized course identifier
     * @param user     the authenticated user
     * @param asOf     the single server timestamp for this snapshot
     * @param since    the preserved new-content baseline
     * @return submission counts and bounded, currently eligible exercise candidates
     */
    public CourseHomeLearningDTO load(long courseId, User user, Instant asOf, Instant since) {
        if (!authorization.isAtLeastStudentInCourse(courseId)) {
            throw new AccessForbiddenException("course", courseId);
        }
        var now = ZonedDateTime.ofInstant(asOf, ZoneOffset.UTC);
        var baseline = ZonedDateTime.ofInstant(since, ZoneOffset.UTC);
        var rows = exercises.findHomeSummary(courseId, user.getId(), now, now.plusHours(DUE_SOON_HOURS), baseline, QUIZ_GRACE_PERIOD_IN_SECONDS);
        var summary = rows.getFirst();
        List<CourseHomeLearningDTO.CandidateDTO> candidates = new ArrayList<>();
        List<CourseHomeDTO.ItemDTO> updates = new ArrayList<>();
        for (var row : rows) {
            var kind = row.getCandidateKind();
            var exerciseId = row.getExerciseId();
            if (kind == null || exerciseId == null) {
                continue;
            }
            if ("UPDATE".equals(kind)) {
                updates.add(item(row, exerciseId, CourseHomeWelcomeCase.NEW_EXERCISE));
            }
            else {
                var reason = CourseHomeWelcomeCase.valueOf(kind);
                candidates.add(new CourseHomeLearningDTO.CandidateDTO(reason, item(row, exerciseId, reason), true));
            }
        }
        var dueOutsideWindow = summary.getDueOutsideWindow();
        var nextRefresh = Stream
                .of(summary.getReleaseDate(), summary.getStartDate(), summary.getDueDate(), dueOutsideWindow == null ? null : dueOutsideWindow.minusHours(DUE_SOON_HOURS),
                        summary.getFeedbackDate(), summary.getQuizFeedbackDate(), summary.getNextBatchStart(), summary.getNextBatchClose())
                .filter(Objects::nonNull).map(ZonedDateTime::toInstant).filter(date -> date.isAfter(asOf)).min(Instant::compareTo).orElse(null);
        return new CourseHomeLearningDTO(new CourseHomeDTO.ProgressDTO(summary.getReleased(), summary.getSubmitted(), summary.getDue(), summary.getDueSubmitted()), candidates,
                List.copyOf(updates), nextRefresh);
    }

    private CourseHomeDTO.ItemDTO item(ExerciseHomeRepository.Row row, long exerciseId, CourseHomeWelcomeCase reason) {
        return new CourseHomeDTO.ItemDTO(row.getTitle(), new CourseHomeTargetDTO(CourseHomeTargetKind.EXERCISE, exerciseId, null, null), toInstant(row.getActivityAt()),
                toInstant(row.getEffectiveDueDate()), reason.name());
    }

    private @Nullable Instant toInstant(@Nullable ZonedDateTime date) {
        return date == null ? null : date.toInstant();
    }
}
