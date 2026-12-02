package de.tum.cit.aet.artemis.course.service.home;

import static de.tum.cit.aet.artemis.core.config.Constants.PROFILE_CORE;
import static de.tum.cit.aet.artemis.core.config.Constants.QUIZ_GRACE_PERIOD_IN_SECONDS;

import java.sql.Timestamp;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.ZonedDateTime;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.stream.Stream;

import org.jspecify.annotations.Nullable;
import org.springframework.context.annotation.Lazy;
import org.springframework.context.annotation.Profile;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;

import de.tum.cit.aet.artemis.account.domain.User;
import de.tum.cit.aet.artemis.core.config.DatabaseConfiguration;
import de.tum.cit.aet.artemis.core.exception.AccessForbiddenException;
import de.tum.cit.aet.artemis.core.service.AuthorizationCheckService;
import de.tum.cit.aet.artemis.course.domain.CourseHomeTargetKind;
import de.tum.cit.aet.artemis.course.domain.CourseHomeWelcomeCase;
import de.tum.cit.aet.artemis.course.dto.home.CourseHomeDTO;
import de.tum.cit.aet.artemis.course.dto.home.CourseHomeLearningDTO;
import de.tum.cit.aet.artemis.course.dto.home.CourseHomeTargetDTO;
import de.tum.cit.aet.artemis.exercise.repository.ExerciseHomeH2Repository;
import de.tum.cit.aet.artemis.exercise.repository.ExerciseHomeRepository;

/** Loads constant-size scalar candidates, applying visibility in the database before paging. */
@Service
@Lazy
@Profile(PROFILE_CORE)
public class CourseHomeLearningService {

    private static final int DUE_SOON_HOURS = 72;

    private final ExerciseHomeRepository exercises;

    private final ExerciseHomeH2Repository h2Exercises;

    private final AuthorizationCheckService authorization;

    private final DatabaseConfiguration databaseConfiguration;

    public CourseHomeLearningService(ExerciseHomeRepository exercises, ExerciseHomeH2Repository h2Exercises, AuthorizationCheckService authorization,
            DatabaseConfiguration databaseConfiguration) {
        this.exercises = exercises;
        this.h2Exercises = h2Exercises;
        this.authorization = authorization;
        this.databaseConfiguration = databaseConfiguration;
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
        if (databaseConfiguration.dialect().isH2()) {
            return loadH2(courseId, user.getId(), asOf.atZone(ZoneOffset.UTC), dueSoon.atZone(ZoneOffset.UTC), since.atZone(ZoneOffset.UTC));
        }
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

    private CourseHomeLearningDTO loadH2(long courseId, long userId, ZonedDateTime now, ZonedDateTime dueSoon, ZonedDateTime baseline) {
        var counts = h2Exercises.countForHome(courseId, userId, now, dueSoon);
        var firstCandidate = PageRequest.of(0, 1);
        List<CourseHomeLearningDTO.CandidateDTO> candidates = new ArrayList<>();
        addCandidates(candidates, h2Exercises.findDeadline(courseId, userId, now, dueSoon, firstCandidate), CourseHomeWelcomeCase.DEADLINE_SOON);
        addCandidates(candidates, h2Exercises.findInProgress(courseId, userId, now, firstCandidate), CourseHomeWelcomeCase.IN_PROGRESS);
        addCandidates(candidates, h2Exercises.findFeedback(courseId, userId, now, baseline, firstCandidate), CourseHomeWelcomeCase.NEW_FEEDBACK);
        addCandidates(candidates, h2Exercises.findNewAction(courseId, userId, now, baseline, firstCandidate), CourseHomeWelcomeCase.NEW_EXERCISE);
        addCandidates(candidates, h2Exercises.findAvailableAction(courseId, userId, now, firstCandidate), CourseHomeWelcomeCase.CAUGHT_UP);
        var updates = h2Exercises.findUpdates(courseId, userId, now, baseline, PageRequest.of(0, 3)).stream()
                .map(row -> item(row.getTitle(), row.getId(), toInstant(row.getActivityAt()), toInstant(row.getDueDate()), CourseHomeWelcomeCase.NEW_EXERCISE)).toList();
        var changes = h2Exercises.findChanges(courseId, userId, now, dueSoon);
        var nextRefresh = nextRefresh(now.toInstant(), toInstant(changes.getDueOutsideWindow()), toInstant(changes.getReleaseDate()), toInstant(changes.getStartDate()),
                toInstant(changes.getDueDate()), toInstant(changes.getFeedbackDate()), toInstant(changes.getQuizFeedbackDate()),
                toInstant(h2Exercises.findNextQuizBatchStart(courseId, userId, now)), toInstant(h2Exercises.findNextQuizBatchEnd(courseId, userId, now)));
        return new CourseHomeLearningDTO(new CourseHomeDTO.ProgressDTO(counts.getReleased(), counts.getSubmitted(), counts.getDue(), counts.getDueSubmitted()), candidates, updates,
                nextRefresh);
    }

    private void addCandidates(List<CourseHomeLearningDTO.CandidateDTO> candidates, List<ExerciseHomeH2Repository.Item> rows, CourseHomeWelcomeCase reason) {
        rows.forEach(row -> candidates.add(candidate(row.getTitle(), row.getId(), toInstant(row.getActivityAt()), toInstant(row.getDueDate()), reason)));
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

    private @Nullable Instant toInstant(@Nullable ZonedDateTime date) {
        return date == null ? null : date.toInstant();
    }
}
