package de.tum.cit.aet.artemis.course.service.home;

import static de.tum.cit.aet.artemis.core.config.Constants.PROFILE_CORE;
import static de.tum.cit.aet.artemis.core.config.Constants.QUIZ_GRACE_PERIOD_IN_SECONDS;

import java.sql.Timestamp;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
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
        var dueSoon = asOf.plus(DUE_SOON_HOURS, ChronoUnit.HOURS);
        var rows = exercises.findHomeSummary(courseId, user.getId(), Timestamp.from(asOf), Timestamp.from(dueSoon), Timestamp.from(since), QUIZ_GRACE_PERIOD_IN_SECONDS);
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
                updates.add(item(row.getTitle(), exerciseId, toInstant(row.getActivityAt()), toInstant(row.getEffectiveDueDate()), CourseHomeWelcomeCase.NEW_EXERCISE));
            }
            else {
                candidates.add(candidate(row.getTitle(), exerciseId, toInstant(row.getActivityAt()), toInstant(row.getEffectiveDueDate()), CourseHomeWelcomeCase.valueOf(kind)));
            }
        }
        var nextRefresh = nextRefresh(asOf, toInstant(summary.getDueOutsideWindow()), toInstant(summary.getReleaseDate()), toInstant(summary.getStartDate()),
                toInstant(summary.getDueDate()), toInstant(summary.getFeedbackDate()), toInstant(summary.getQuizFeedbackDate()), toInstant(summary.getNextBatchStart()),
                toInstant(summary.getNextBatchClose()));
        return new CourseHomeLearningDTO(new CourseHomeDTO.ProgressDTO(summary.getReleased(), summary.getSubmitted(), summary.getDue(), summary.getDueSubmitted()), candidates,
                List.copyOf(updates), nextRefresh);
    }

    private CourseHomeLearningDTO.CandidateDTO candidate(@Nullable String title, long exerciseId, @Nullable Instant activityAt, @Nullable Instant dueAt,
            CourseHomeWelcomeCase reason) {
        return new CourseHomeLearningDTO.CandidateDTO(reason, item(title, exerciseId, activityAt, dueAt, reason), true);
    }

    private CourseHomeDTO.ItemDTO item(@Nullable String title, long exerciseId, @Nullable Instant activityAt, @Nullable Instant dueAt, CourseHomeWelcomeCase reason) {
        return new CourseHomeDTO.ItemDTO(title, new CourseHomeTargetDTO(CourseHomeTargetKind.EXERCISE, exerciseId, null, null), activityAt, dueAt, reason.name());
    }

    private @Nullable Instant nextRefresh(Instant asOf, @Nullable Instant dueOutsideWindow, @Nullable Instant... boundaries) {
        var untilDueSoon = dueOutsideWindow == null ? null : dueOutsideWindow.minus(DUE_SOON_HOURS, ChronoUnit.HOURS);
        return Stream.concat(Stream.of(untilDueSoon), Stream.of(boundaries)).filter(Objects::nonNull).filter(date -> date.isAfter(asOf)).min(Instant::compareTo).orElse(null);
    }

    private @Nullable Instant toInstant(@Nullable Timestamp date) {
        return date == null ? null : date.toInstant();
    }
}
