package de.tum.cit.aet.artemis.atlas.service.competency;

import static de.tum.cit.aet.artemis.core.config.Constants.MIN_SCORE_GREEN;
import static de.tum.cit.aet.artemis.core.util.TimeUtil.toRelativeTime;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.stream.Collectors;
import java.util.stream.DoubleStream;

import org.hibernate.exception.ConstraintViolationException;
import org.jspecify.annotations.NonNull;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Conditional;
import org.springframework.context.annotation.Lazy;
import org.springframework.dao.ConcurrencyFailureException;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Service;

import de.tum.cit.aet.artemis.account.domain.User;
import de.tum.cit.aet.artemis.assessment.repository.ResultRepository;
import de.tum.cit.aet.artemis.atlas.config.AtlasEnabled;
import de.tum.cit.aet.artemis.atlas.domain.CompetencyProgressConfidenceReason;
import de.tum.cit.aet.artemis.atlas.domain.LearningObject;
import de.tum.cit.aet.artemis.atlas.domain.competency.CompetencyLearningObjectLink;
import de.tum.cit.aet.artemis.atlas.domain.competency.CompetencyProgress;
import de.tum.cit.aet.artemis.atlas.domain.competency.CourseCompetency;
import de.tum.cit.aet.artemis.atlas.dto.CompetencyLearningObjectsDTO;
import de.tum.cit.aet.artemis.atlas.dto.CourseCompetencyProgressDTO;
import de.tum.cit.aet.artemis.atlas.dto.metrics.CompetencyExerciseMasteryCalculationDTO;
import de.tum.cit.aet.artemis.atlas.dto.metrics.CompetencyLectureUnitMasteryCalculationDTO;
import de.tum.cit.aet.artemis.atlas.dto.metrics.ExerciseProgressSnapshotDTO;
import de.tum.cit.aet.artemis.atlas.dto.metrics.MasteryExerciseDTO;
import de.tum.cit.aet.artemis.atlas.dto.metrics.MasteryProgressDTO;
import de.tum.cit.aet.artemis.atlas.repository.CompetencyProgressRepository;
import de.tum.cit.aet.artemis.atlas.repository.CourseCompetencyRepository;
import de.tum.cit.aet.artemis.atlas.repository.LearningPathRepository;
import de.tum.cit.aet.artemis.core.security.SecurityUtils;
import de.tum.cit.aet.artemis.core.util.RoundingUtil;
import de.tum.cit.aet.artemis.course.domain.Course;
import de.tum.cit.aet.artemis.exercise.domain.DifficultyLevel;
import de.tum.cit.aet.artemis.exercise.domain.Exercise;
import de.tum.cit.aet.artemis.lecture.api.LectureUnitRepositoryApi;
import de.tum.cit.aet.artemis.lecture.config.LectureApiNotPresentException;
import de.tum.cit.aet.artemis.lecture.domain.AttachmentVideoUnit;
import de.tum.cit.aet.artemis.lecture.domain.LectureUnit;

/**
 * Service for calculating the progress of a student in a competency.
 */
@Conditional(AtlasEnabled.class)
@Lazy
@Service
public class CompetencyProgressService {

    private static final Logger log = LoggerFactory.getLogger(CompetencyProgressService.class);

    private final CompetencyProgressRepository competencyProgressRepository;

    private final LearningPathRepository learningPathRepository;

    private final ResultRepository resultRepository;

    private final Optional<LectureUnitRepositoryApi> lectureUnitRepositoryApi;

    private final CourseCompetencyRepository courseCompetencyRepository;

    private static final int REFRESH_BATCH_SIZE = 256;

    private static final int MIN_EXERCISES_RECENCY_CONFIDENCE = 3;

    private static final int MAX_SUBMISSIONS_FOR_QUICK_SOLVE_HEURISTIC = 3;

    private static final double DEFAULT_CONFIDENCE = 1;

    private static final double MAX_CONFIDENCE = 2;

    private static final double MAX_CONFIDENCE_HEURISTIC = 0.25;

    private static final double CONFIDENCE_REASON_DEADZONE = 0.05;

    public CompetencyProgressService(CompetencyProgressRepository competencyProgressRepository, LearningPathRepository learningPathRepository,
            Optional<LectureUnitRepositoryApi> lectureUnitRepositoryApi, CourseCompetencyRepository courseCompetencyRepository, ResultRepository resultRepository) {
        this.resultRepository = resultRepository;
        this.competencyProgressRepository = competencyProgressRepository;
        this.learningPathRepository = learningPathRepository;
        this.lectureUnitRepositoryApi = lectureUnitRepositoryApi;
        this.courseCompetencyRepository = courseCompetencyRepository;
    }

    /**
     * Refresh all other linked competencies after completion or undo.
     *
     * @param lectureUnitId the unit whose completion changed
     * @param userId        the learner whose progress changed
     * @param refreshedId   competency already refreshed for the response, or null to update all of them
     */
    @Async
    public void updateProgressForLectureUnitAsync(long lectureUnitId, long userId, @Nullable Long refreshedId) {
        SecurityUtils.setAuthorizationObject();
        var ids = courseCompetencyRepository.findAllIdsByLectureUnitId(lectureUnitId);
        refreshForUserIds(ids.stream().filter(id -> !id.equals(refreshedId)).collect(Collectors.toSet()), Set.of(userId));
    }

    /**
     * Asynchronously update the progress for competencies linked to the given learning object (for the specified learners)
     *
     * @param learningObject The learning object for which to fetch the competencies
     * @param users          The learners affected by the change
     */
    @Async
    public void updateProgressByLearningObjectForUsersAsync(LearningObject learningObject, Set<User> users) {
        SecurityUtils.setAuthorizationObject(); // Stands in only if no caller context reached this thread; a real user's identity is kept.
        updateProgressByLearningObjectSync(learningObject, users);
    }

    /**
     * Asynchronously update existing progress for the competencies linked to the given learning object.
     *
     * @param learningObject The learning object for which to fetch the competencies
     */
    @Async
    public void updateProgressByLearningObjectAsync(LearningObject learningObject) {
        SecurityUtils.setAuthorizationObject(); // Stands in only if no caller context reached this thread; a real user's identity is kept.
        Set<Long> competencyIds = courseCompetencyRepository.findAllIdsByLearningObject(learningObject);

        // The competency assigner can add a link after students have watched a recording.
        Set<Long> viewers = learningObject instanceof AttachmentVideoUnit && !competencyIds.isEmpty()
                ? lectureUnitRepositoryApi.map(api -> api.findViewers(learningObject.getId())).orElse(Set.of())
                : Set.of();
        refreshExistingProgress(competencyIds.stream().collect(Collectors.toMap(Function.identity(), ignored -> viewers)));
    }

    /**
     * Asynchronously update the existing progress for a specific competency.
     * <p>
     * Because this runs on a different thread, the competency may have been deleted between the caller's
     * scheduling and the async execution (common during course/competency cleanup in tests and on cascade
     * delete in production). Touching {@code competency.getId()} can then throw
     * {@link org.hibernate.ObjectNotFoundException} when the lazy proxy is initialized. Treat the
     * missing entity as "nothing to do" rather than letting the async exception handler log a stack trace.
     *
     * @param competency The competency for which to update all existing student progress
     */
    @Async
    public void updateProgressByCompetencyAsync(CourseCompetency competency) {
        SecurityUtils.setAuthorizationObject(); // Stands in only if no caller context reached this thread; a real user's identity is kept.
        Long competencyId;
        try {
            competencyId = competency.getId();
        }
        catch (org.hibernate.ObjectNotFoundException e) {
            log.debug("Competency was deleted before async progress update could run, skipping.");
            return;
        }
        refreshExistingProgress(Map.of(competencyId, Set.of()));
    }

    /**
     * Asynchronously update the existing progress for all changed competencies linked to the given learning object.
     * New links also include learners who have completed the lecture unit or have eligible exercise results.
     *
     * @param originalLearningObject The original learning object before the update
     * @param updatedLearningObject  The updated learning object after the update (empty if the learning object was deleted)
     */
    @Async
    public void updateProgressForUpdatedLearningObjectAsync(LearningObject originalLearningObject, Optional<LearningObject> updatedLearningObject) {
        Set<Long> originalCompetencyIds = originalLearningObject.getCompetencyLinks().stream().map(CompetencyLearningObjectLink::getCompetency).map(CourseCompetency::getId)
                .collect(Collectors.toSet());
        refreshChangedLinks(originalCompetencyIds, updatedLearningObject.orElse(null), Set.of());
    }

    /**
     * Refresh retained links only if their contribution to progress changed.
     *
     * @param original mastery inputs before the edit
     * @param updated  saved exercise
     */
    @Async
    public void updateProgressForUpdatedExerciseAsync(ExerciseProgressSnapshotDTO original, Exercise updated) {
        refreshChangedLinks(original.weights().keySet(), updated, original.changedLinks(updated));
    }

    /**
     * Asynchronously update the existing progress for all changed competencies linked to the given learning object.
     * New links also include learners who have completed the lecture unit or have eligible exercise results.
     *
     * @param originalCompetencyIds The original competency ids before the update
     * @param updatedLearningObject The updated learning object after the update
     */
    @Async
    public void updateProgressForUpdatedLearningObjectAsyncWithOriginalCompetencyIds(Set<Long> originalCompetencyIds, @Nullable LearningObject updatedLearningObject) {
        refreshChangedLinks(originalCompetencyIds, updatedLearningObject, Set.of());
    }

    private void refreshChangedLinks(Set<Long> originalCompetencyIds, @Nullable LearningObject updatedLearningObject, Set<Long> changedLinks) {
        SecurityUtils.setAuthorizationObject(); // Stands in only if no caller context reached this thread; a real user's identity is kept.

        Set<CourseCompetency> updatedCompetencies = updatedLearningObject != null
                ? updatedLearningObject.getCompetencyLinks().stream().map(CompetencyLearningObjectLink::getCompetency).collect(Collectors.toSet())
                : Set.of();
        Set<Long> updatedCompetencyIds = updatedCompetencies.stream().map(CourseCompetency::getId).collect(Collectors.toSet());

        Set<Long> removedCompetencyIds = originalCompetencyIds.stream().filter(id -> !updatedCompetencyIds.contains(id)).collect(Collectors.toSet());
        Set<Long> addedCompetencyIds = updatedCompetencyIds.stream().filter(id -> !originalCompetencyIds.contains(id)).collect(Collectors.toSet());

        Set<Long> participantIds = updatedLearningObject != null && !addedCompetencyIds.isEmpty() ? findParticipantIds(updatedLearningObject) : Set.of();
        Map<Long, Set<Long>> targets = new HashMap<>();
        changedLinks.forEach(id -> targets.put(id, Set.of()));
        removedCompetencyIds.forEach(id -> targets.put(id, Set.of()));
        addedCompetencyIds.forEach(id -> targets.put(id, participantIds));
        refreshExistingProgress(targets);
    }

    /**
     * Refresh a student's linked competencies without counting staff previews.
     *
     * @param unitId recorded lecture unit
     * @param userId viewer
     */
    @Async
    public void refreshPlaybackAsync(long unitId, long userId) {
        SecurityUtils.setAuthorizationObject();
        refreshForUserIds(courseCompetencyRepository.findStudentVideoCompetencies(unitId, userId), Set.of(userId));
    }

    private Set<Long> findParticipantIds(LearningObject learningObject) {
        // A newly linked learning object contributes the same users to every affected competency.
        return switch (learningObject) {
            case Exercise exercise -> resultRepository.findStudentIdsWithEligibleResults(exercise.getId());
            case LectureUnit lectureUnit -> {
                var lectures = lectureUnitRepositoryApi.orElseThrow(() -> new LectureApiNotPresentException(LectureUnitRepositoryApi.class));
                var students = new HashSet<>(lectures.findViewers(lectureUnit.getId()));
                lectures.findCompletedUsersForLectureUnit(lectureUnit).forEach(user -> students.add(user.getId()));
                yield students;
            }
            default -> throw new IllegalStateException("Unexpected value: " + learningObject);
        };
    }

    private void refreshExistingProgress(Map<Long, Set<Long>> targets) {
        refreshCompetencies(targets, true);
    }

    /**
     * Update all competencies linked to the learning object synchronously, including every member of a team.
     *
     * @param learningObject exercise or lecture unit whose progress changed
     * @param users          affected learners, including current members of a team
     */
    public void updateProgressByLearningObjectSync(LearningObject learningObject, Set<User> users) {
        refreshForUsers(courseCompetencyRepository.findAllIdsByLearningObject(learningObject), users);
    }

    /** Refresh exactly the specified learners, including those with no previous progress. */
    void refreshForUsers(Set<Long> competencyIds, Collection<User> users) {
        refreshForUserIds(competencyIds, users.stream().map(User::getId).collect(Collectors.toSet()));
    }

    /**
     * Refresh the specified learners, including those without existing progress.
     *
     * @param competencyIds competencies to update
     * @param userIds       learners to update
     */
    public void refreshForUserIds(Set<Long> competencyIds, Set<Long> userIds) {
        if (competencyIds.isEmpty() || userIds.isEmpty()) {
            return;
        }
        refreshCompetencies(competencyIds.stream().collect(Collectors.toMap(Function.identity(), ignored -> userIds)), false);
    }

    void refreshCompetencies(Map<Long, Set<Long>> targets, boolean includeExisting) {
        int conflicts = withPathUpdates(paths -> targets.forEach((competencyId, userIds) -> {
            // Link changes also affect students who have lost their last eligible result.
            Set<Long> existing = includeExisting ? competencyProgressRepository.findUserIdsWithProgressByCompetencyId(competencyId) : Set.of();
            if (userIds.isEmpty() && existing.isEmpty()) {
                return;
            }
            // The async trigger can outlive the competency. Only its course id is needed for path propagation.
            courseCompetencyRepository.findCourseIdById(competencyId).ifPresent(courseId -> {
                Set<Long> targetsForCompetency = new HashSet<>(existing);
                targetsForCompetency.addAll(userIds);
                List<Long> users = targetsForCompetency.stream().sorted().toList();
                var affected = paths.computeIfAbsent(courseId, ignored -> new PathUpdates());
                for (int i = 0; i < users.size(); i += REFRESH_BATCH_SIZE) {
                    var batch = new HashSet<>(users.subList(i, Math.min(i + REFRESH_BATCH_SIZE, users.size())));
                    refreshBatch(competencyId, batch, existing, affected);
                }
            });
        }));
        if (conflicts > 0) {
            throw new ConcurrencyFailureException("Progress inputs kept changing for " + conflicts + " learner-course pairs");
        }
    }

    private static final class PathUpdates {

        private final Set<Long> committed = new HashSet<>();

        private final Set<Long> unresolved = new HashSet<>();
    }

    // Only completed transactions contribute learners. Flush them even when a subsequent batch fails.
    private int withPathUpdates(Consumer<Map<Long, PathUpdates>> refresh) {
        Map<Long, PathUpdates> paths = new HashMap<>();
        RuntimeException failure = null;
        try {
            refresh.accept(paths);
        }
        catch (RuntimeException ex) {
            failure = ex;
        }
        int conflicts = 0;
        for (var entry : paths.entrySet()) {
            var updates = entry.getValue();
            // The path includes every competency in the course. A later success must not re-add a learner with an unresolved row.
            updates.committed.removeAll(updates.unresolved);
            conflicts += updates.unresolved.size();
            if (updates.committed.isEmpty()) {
                continue;
            }
            try {
                learningPathRepository.refreshProgress(entry.getKey(), updates.committed);
            }
            catch (RuntimeException ex) {
                if (failure == null) {
                    failure = ex;
                }
                else if (failure != ex) {
                    failure.addSuppressed(ex);
                }
            }
        }
        if (failure != null) {
            throw failure;
        }
        return conflicts;
    }

    private record ExerciseLink(long exerciseId, double weight) {
    }

    private void verifyInsertedExerciseLinks(Set<Long> changed, Map<Long, Set<ExerciseLink>> exerciseOnlyInserts, Map<Long, ProgressBatch> batches, long userId) {
        // Check the links in one read. Only a mismatch needs another result and submission lookup.
        var links = courseCompetencyRepository.findMasteryExercises(changed).stream()
                .collect(Collectors.groupingBy(MasteryExerciseDTO::competencyId, Collectors.mapping(e -> new ExerciseLink(e.exerciseId(), e.weight()), Collectors.toSet())));
        for (var id : changed) {
            if (!exerciseOnlyInserts.get(id).equals(links.getOrDefault(id, Set.of()))) {
                batches.get(id).conflicts().add(userId);
            }
        }
    }

    /**
     * Return the requested progress and propagate changes to the learner's path once per course.
     *
     * @param competencies competencies and prerequisites on the path
     * @param user         owner of the learning path
     * @return the current progress keyed by competency id
     */
    public Map<Long, CompetencyProgress> updateProgressForLearningPath(Set<CourseCompetency> competencies, User user) {
        return calculateProgress(competencies, user, Instant.now().minusSeconds(1));
    }

    private Map<Long, CompetencyProgress> calculateProgress(Set<CourseCompetency> competencies, User user, Instant cutoff) {
        if (competencies.isEmpty()) {
            return Map.of();
        }
        var ids = competencies.stream().map(CourseCompetency::getId).collect(Collectors.toSet());
        var learners = Set.of(user.getId());
        Map<Long, CompetencyProgress> results = new HashMap<>();
        Map<Long, Set<ExerciseLink>> exerciseOnlyInserts = new HashMap<>();
        var batches = competencyProgressRepository.withProgressSnapshot(ids, learners, rows -> {
            var previous = rows.stream().collect(Collectors.toMap(MasteryProgressDTO::competencyId, Function.identity()));
            Map<Long, ProgressBatch> pending = new TreeMap<>();
            for (var row : rows) {
                if (row.modified() != null && row.modified().isAfter(cutoff)) {
                    results.put(row.competencyId(), fromSnapshot(row));
                }
            }
            var stale = ids.stream().filter(id -> !results.containsKey(id)).collect(Collectors.toSet());
            if (stale.isEmpty()) {
                return pending;
            }
            var inputs = CompetencyMasteryInputs.load(courseCompetencyRepository, lectureUnitRepositoryApi, stale, learners);
            stale.forEach(id -> results.put(id, calculateMastery(inputs.get(id).get(user.getId()))));
            var confirmed = confirmUnchangedProgress(stale, user.getId(), previous, results);
            for (var id : stale.stream().sorted().toList()) {
                var value = new HashMap<>(Map.of(user.getId(), results.get(id)));
                if (confirmed.contains(id)) {
                    pending.put(id, new ProgressBatch(value, Map.of(), Set.of(), learners, Set.of()));
                }
                else {
                    var before = previous.get(id);
                    var input = inputs.get(id).get(user.getId());
                    if (before == null && input.lectureUnits().isEmpty()) {
                        exerciseOnlyInserts.put(id, input.exercises().stream().map(e -> new ExerciseLink(e.exerciseId(), e.competencyLinkWeight())).collect(Collectors.toSet()));
                    }
                    Map<Long, MasteryProgressDTO> snapshot = before == null ? Map.of() : Map.of(user.getId(), before);
                    pending.put(id, saveExisting(id, snapshot, value));
                }
            }
            return pending;
        });
        withPathUpdates(paths -> {
            var failures = new ArrayList<RuntimeException>();
            // An editor can remove a link while there is no progress row for the edit to refresh.
            // Include successful first inserts in the post-commit check.
            for (var competency : competencies) {
                var id = competency.getId();
                var batch = batches.get(id);
                if (batch == null) {
                    continue;
                }
                var updates = paths.computeIfAbsent(competency.getCourse().getId(), ignored -> new PathUpdates());
                updates.committed.addAll(batch.committed());
                if (!batch.inserts().isEmpty()) {
                    try {
                        Set<Long> conflicts = new HashSet<>();
                        insertBatch(id, batch.inserts(), updates.committed, conflicts);
                        Set<Long> changed = conflicts.isEmpty() ? learners : Set.of();
                        batches.put(id, new ProgressBatch(batch.values(), Map.of(), conflicts, Set.of(), changed));
                    }
                    catch (RuntimeException ex) {
                        updates.unresolved.add(user.getId());
                        failures.add(ex);
                        batches.remove(id);
                    }
                }
            }
            // Repair known stale writes even if an independent insert or correction failed.
            var changed = batches.entrySet().stream().filter(entry -> !entry.getValue().changed().isEmpty()).map(Map.Entry::getKey).collect(Collectors.toSet());
            if (!changed.isEmpty()) {
                try {
                    if (exerciseOnlyInserts.keySet().containsAll(changed)) {
                        verifyInsertedExerciseLinks(changed, exerciseOnlyInserts, batches, user.getId());
                    }
                    else {
                        var current = CompetencyMasteryInputs.load(courseCompetencyRepository, lectureUnitRepositoryApi, changed, learners);
                        changed.forEach(id -> batches.get(id).checkPublishedValue(user.getId(), calculateMastery(current.get(id).get(user.getId()))));
                    }
                }
                catch (RuntimeException ex) {
                    failures.add(ex);
                    paths.values().forEach(updates -> updates.unresolved.add(user.getId()));
                }
            }
            for (var competency : competencies) {
                var id = competency.getId();
                var batch = batches.get(id);
                if (batch != null && !batch.conflicts().isEmpty()) {
                    var updates = paths.get(competency.getCourse().getId());
                    try {
                        finishBatch(id, batch, updates);
                        results.put(id, batch.values().get(user.getId()));
                    }
                    catch (RuntimeException ex) {
                        updates.unresolved.add(user.getId());
                        failures.add(ex);
                    }
                }
            }
            if (!failures.isEmpty()) {
                var first = failures.getFirst();
                failures.stream().skip(1).filter(ex -> ex != first).forEach(first::addSuppressed);
                throw first;
            }
        });
        for (var competency : competencies) {
            var progress = results.get(competency.getId());
            progress.setUser(user);
            progress.setCompetency(competency);
        }
        return results;
    }

    /** Recheck unchanged rows together. A concurrent completion or undo must still take the conflict path. */
    private Set<Long> confirmUnchangedProgress(Set<Long> stale, long userId, Map<Long, MasteryProgressDTO> previous, Map<Long, CompetencyProgress> results) {
        var unchanged = stale.stream().filter(id -> previous.containsKey(id) && previous.get(id).matches(results.get(id))).collect(Collectors.toSet());
        if (unchanged.isEmpty()) {
            return Set.of();
        }
        return competencyProgressRepository.findProgressForRefresh(unchanged, Set.of(userId)).stream().filter(row -> row.equals(previous.get(row.competencyId())))
                .map(MasteryProgressDTO::competencyId).collect(Collectors.toSet());
    }

    /**
     * Recalculate a single learner's competency on request.
     *
     * @param competency competency being refreshed
     * @param user       learner whose progress is requested
     * @return the current progress, or null if the competency or learner is missing
     */
    public CompetencyProgress updateCompetencyProgress(CourseCompetency competency, User user) {
        if (user == null) {
            return null;
        }
        // An explicit recalculation can follow another checkpoint or a history deletion within one second.
        return calculateProgress(Set.of(competency), user, Instant.MAX).get(competency.getId());
    }

    private record ProgressBatch(Map<Long, CompetencyProgress> values, Map<Long, CompetencyProgress> inserts, Set<Long> conflicts, Set<Long> committed, Set<Long> changed) {

        private static ProgressBatch readOnly(Map<Long, CompetencyProgress> values) {
            return new ProgressBatch(values, Map.of(), Set.of(), Set.of(), Set.of());
        }

        // An undo can finish while the old value is still visible and therefore write nothing.
        // Check changed rows after commit so that even this case enters the bounded retry.
        private void checkPublishedValue(long userId, CompetencyProgress current) {
            var published = values.get(userId);
            if (!published.getProgress().equals(current.getProgress()) || !published.getConfidence().equals(current.getConfidence())
                    || published.getConfidenceReason() != current.getConfidenceReason()) {
                conflicts.add(userId);
            }
        }
    }

    private void refreshBatch(long competencyId, Set<Long> userIds, Set<Long> existing, PathUpdates affected) {
        var batch = competencyProgressRepository.withProgressSnapshot(Set.of(competencyId), userIds, rows -> {
            var previous = rows.stream().collect(Collectors.toMap(MasteryProgressDTO::userId, Function.identity()));
            var learners = new HashSet<>(userIds);
            // Do not recreate rows removed between the ID lookup and this batch.
            learners.removeIf(id -> existing.contains(id) && !previous.containsKey(id));
            if (learners.isEmpty()) {
                return ProgressBatch.readOnly(Map.of());
            }
            return saveExisting(competencyId, previous, calculateBatch(competencyId, learners));
        });
        affected.committed.addAll(batch.committed());
        if (!batch.changed().isEmpty()) {
            calculateBatch(competencyId, batch.changed()).forEach(batch::checkPublishedValue);
        }
        finishBatch(competencyId, batch, affected);
    }

    private ProgressBatch saveExisting(long competencyId, Map<Long, MasteryProgressDTO> previous, Map<Long, CompetencyProgress> calculated) {
        if (previous.isEmpty()) {
            return new ProgressBatch(calculated, calculated, Set.of(), Set.of(), Set.of());
        }
        var inserts = new TreeMap<Long, CompetencyProgress>();
        var updates = new TreeMap<Long, CompetencyProgress>();
        calculated.forEach((id, progress) -> (previous.containsKey(id) ? updates : inserts).put(id, progress));
        var conflicts = updates.isEmpty() ? Set.<Long>of() : competencyProgressRepository.saveProgressBatch(competencyId, previous, updates);
        var committed = new HashSet<>(updates.keySet());
        committed.removeAll(conflicts);
        var changed = new HashSet<>(committed);
        changed.removeIf(id -> previous.get(id).matches(updates.get(id)));
        return new ProgressBatch(calculated, inserts, new HashSet<>(conflicts), committed, changed);
    }

    private void finishBatch(long competencyId, ProgressBatch batch, PathUpdates affected) {
        var conflicts = new HashSet<>(batch.conflicts());
        if (!batch.inserts().isEmpty()) {
            // Keep duplicate insert recovery outside the existing rows' transaction.
            insertBatch(competencyId, batch.inserts(), affected.committed, conflicts);
        }
        // A retry can itself race with an undo that did not have to change the stored row.
        // Allow one correction of a successful but stale retry. Never loop on a lost conditional write.
        for (int pass = 0; pass < 2 && !conflicts.isEmpty(); pass++) {
            var retry = retryExisting(competencyId, conflicts);
            affected.committed.addAll(retry.committed());
            batch.values().putAll(retry.values());
            if (!retry.conflicts().isEmpty()) {
                // Another writer won. Use its values without trying to overwrite them.
                competencyProgressRepository.findProgressForRefresh(Set.of(competencyId), retry.conflicts()).forEach(row -> batch.values().put(row.userId(), fromSnapshot(row)));
            }
            if (retry.changed().isEmpty()) {
                return;
            }
            var current = calculateBatch(competencyId, retry.changed());
            current.forEach(retry::checkPublishedValue);
            conflicts = new HashSet<>(retry.conflicts());
            conflicts.retainAll(retry.changed());
            if (pass == 1 && !conflicts.isEmpty()) {
                // Reads can still return the latest calculation. Bulk refreshes report conflicts after all independent work finishes.
                affected.unresolved.addAll(conflicts);
                conflicts.forEach(id -> batch.values().put(id, current.get(id)));
            }
        }
    }

    private ProgressBatch retryExisting(long competencyId, Set<Long> conflicts) {
        return competencyProgressRepository.withProgressSnapshot(Set.of(competencyId), conflicts, rows -> {
            var latest = rows.stream().collect(Collectors.toMap(MasteryProgressDTO::userId, Function.identity()));
            // Never insert again after a conflict because cleanup may have removed the row.
            if (latest.isEmpty()) {
                return ProgressBatch.readOnly(Map.of());
            }
            return saveExisting(competencyId, latest, calculateBatch(competencyId, latest.keySet()));
        });
    }

    private static CompetencyProgress fromSnapshot(MasteryProgressDTO row) {
        var progress = new CompetencyProgress();
        progress.setProgress(row.progress());
        progress.setConfidence(row.confidence());
        progress.setConfidenceReason(row.confidenceReason());
        return progress;
    }

    private void insertBatch(long competencyId, Map<Long, CompetencyProgress> inserts, Set<Long> affected, Set<Long> conflicts) {
        try {
            var skipped = competencyProgressRepository.saveProgressBatch(competencyId, Map.of(), inserts);
            inserts.keySet().stream().filter(id -> !skipped.contains(id)).forEach(affected::add);
            conflicts.addAll(skipped);
        }
        catch (DataIntegrityViolationException ex) {
            if (!isDuplicateInsert(ex)) {
                throw ex;
            }
            // A simultaneous insert can race NOT EXISTS. Split a rolled-back batch to isolate the conflicting keys.
            if (inserts.size() == 1) {
                conflicts.addAll(inserts.keySet());
                return;
            }
            inserts.forEach((id, progress) -> insertBatch(competencyId, Map.of(id, progress), affected, conflicts));
        }
    }

    private static boolean isDuplicateInsert(DataIntegrityViolationException exception) {
        for (Throwable cause = exception; cause != null; cause = cause.getCause()) {
            if (cause instanceof DuplicateKeyException
                    || cause instanceof ConstraintViolationException violation && violation.getKind() == ConstraintViolationException.ConstraintKind.UNIQUE) {
                return true;
            }
        }
        return false;
    }

    private Map<Long, CompetencyProgress> calculateBatch(long competencyId, Set<Long> userIds) {
        Map<Long, CompetencyProgress> calculated = new TreeMap<>();
        var inputs = CompetencyMasteryInputs.load(courseCompetencyRepository, lectureUnitRepositoryApi, Set.of(competencyId), userIds);
        inputs.get(competencyId).forEach((userId, input) -> calculated.put(userId, calculateMastery(input)));
        return calculated;
    }

    private CompetencyProgress calculateMastery(CompetencyMasteryInputs input) {
        var value = new CompetencyProgress();
        calculateProgress(input.exercises(), input.lectureUnits(), value);
        calculateConfidence(input.exercises(), input.lectureUnits(), value);
        return value;
    }

    /**
     * Calculate the progress for the given user in a competency.
     * The progress for exercises is the percentage of points achieved in all exercises linked to the competency.
     * Each lecture unit contributes up to one unit, including partial video coverage.
     * The final progress is a weighted average of the progress in exercises and lecture units.
     *
     * @param exerciseInfos      The information about the exercises linked to the competency
     * @param lectureUnitInfos   The information about the lecture units linked to the competency
     * @param competencyProgress The progress entity to update
     */
    private void calculateProgress(Set<CompetencyExerciseMasteryCalculationDTO> exerciseInfos, Set<CompetencyLectureUnitMasteryCalculationDTO> lectureUnitInfos,
            CompetencyProgress competencyProgress) {
        double numberOfLearningObjects = (double) lectureUnitInfos.size() + exerciseInfos.size();
        if (numberOfLearningObjects == 0) {
            // If nothing is linked to the competency, the competency is considered completed
            competencyProgress.setProgress(100.0);
            return;
        }

        double achievedPoints = exerciseInfos.stream().mapToDouble(info -> info.lastPoints() != null ? info.lastPoints() : 0).sum();
        double maxPoints = exerciseInfos.stream().mapToDouble(CompetencyExerciseMasteryCalculationDTO::maxPoints).sum();
        double exerciseProgress = maxPoints > 0 ? achievedPoints / maxPoints * 100 : 0;

        double completedUnits = lectureUnitInfos.stream().mapToDouble(CompetencyLectureUnitMasteryCalculationDTO::fraction).sum();
        double lectureProgress = !lectureUnitInfos.isEmpty() ? 100.0 * completedUnits / lectureUnitInfos.size() : 0.0;

        double weightedExerciseProgress = ((double) exerciseInfos.size()) / numberOfLearningObjects * exerciseProgress;
        double weightedLectureProgress = ((double) lectureUnitInfos.size()) / numberOfLearningObjects * lectureProgress;

        double progress = weightedExerciseProgress + weightedLectureProgress;
        // Bonus points can lead to a progress > 100%
        competencyProgress.setProgress((double) Math.clamp(roundPercentage(progress), 0, 100));
    }

    // Neutralize summation-order noise on exact half points, e.g. 49.49999999999999.
    private static long roundPercentage(double value) {
        double half = Math.floor(value) + 0.5;
        return Math.round(Math.abs(value - half) < 1e-10 ? half : value);
    }

    /**
     * Calculate the confidence score for the given user in a competency based on the exercises linked to the competency.
     *
     * @param exerciseInfos      The information about the exercises linked to the competency
     * @param lectureUnitInfos   The information about the lecture units linked to the competency
     * @param competencyProgress The progress entity to update
     */
    private void calculateConfidence(Set<CompetencyExerciseMasteryCalculationDTO> exerciseInfos, Set<CompetencyLectureUnitMasteryCalculationDTO> lectureUnitInfos,
            CompetencyProgress competencyProgress) {
        Set<CompetencyExerciseMasteryCalculationDTO> scoredExercises = exerciseInfos.stream()
                .filter(info -> info.lastScore() != null && info.lastPoints() != null && info.lastModifiedDate() != null).collect(Collectors.toSet());

        double recencyConfidenceHeuristic = calculateRecencyConfidenceHeuristic(scoredExercises);
        double difficultyConfidenceHeuristic = calculateDifficultyConfidenceHeuristic(scoredExercises, exerciseInfos);
        double quickSolveConfidenceHeuristic = calculateQuickSolveConfidenceHeuristic(scoredExercises);
        double linkWeightedProgress = calculateLinkWeightedProgress(exerciseInfos, lectureUnitInfos);
        double rounded = Math.clamp(roundPercentage(linkWeightedProgress), 0, 100);
        double competencyLinkWeightConfidenceHeuristic = Math.clamp(rounded - competencyProgress.getProgress(), -MAX_CONFIDENCE_HEURISTIC, MAX_CONFIDENCE_HEURISTIC);

        // Standard factor of 1 (no change to mastery compared to progress) plus the confidence heuristics
        double confidence = DEFAULT_CONFIDENCE + recencyConfidenceHeuristic + difficultyConfidenceHeuristic + quickSolveConfidenceHeuristic
                + competencyLinkWeightConfidenceHeuristic;
        // Prevent extreme confidence values
        confidence = Math.clamp(confidence, 0, MAX_CONFIDENCE);

        competencyProgress.setConfidence(confidence);
        setConfidenceReason(competencyProgress, recencyConfidenceHeuristic, difficultyConfidenceHeuristic, quickSolveConfidenceHeuristic, competencyLinkWeightConfidenceHeuristic);
    }

    /**
     * Calculate the recency confidence heuristic for the given user in a competency based on the exercises linked to the competency.
     * If the recent scores are higher than the average scores, the confidence should also be higher and vice versa.
     *
     * @param scoredExercises the scores for the exercises linked to the competency
     * @return The recency confidence heuristic
     */
    private double calculateRecencyConfidenceHeuristic(@NonNull Set<CompetencyExerciseMasteryCalculationDTO> scoredExercises) {
        if (scoredExercises.size() < MIN_EXERCISES_RECENCY_CONFIDENCE) {
            return 0;
        }

        Instant earliestScoreDate = scoredExercises.stream().map(CompetencyExerciseMasteryCalculationDTO::lastModifiedDate).min(Instant::compareTo).get();
        Instant latestScoreDate = scoredExercises.stream().map(CompetencyExerciseMasteryCalculationDTO::lastModifiedDate).max(Instant::compareTo).get();

        double doubleWeightedScoreSum = scoredExercises.stream().mapToDouble(info -> info.lastScore() * toRelativeTime(earliestScoreDate, latestScoreDate, info.lastModifiedDate()))
                .sum();
        double weightSum = scoredExercises.stream().mapToDouble(info -> toRelativeTime(earliestScoreDate, latestScoreDate, info.lastModifiedDate())).sum();
        double weightedAverageScore = doubleWeightedScoreSum / weightSum;

        double averageScore = scoredExercises.stream().mapToDouble(CompetencyExerciseMasteryCalculationDTO::lastScore).average().orElse(0.0);

        double recencyConfidence = weightedAverageScore - averageScore;

        return Math.clamp(recencyConfidence, -MAX_CONFIDENCE_HEURISTIC, MAX_CONFIDENCE_HEURISTIC);
    }

    /**
     * Calculate the difficulty confidence heuristic for the given user in a competency based on the exercises linked to the competency.
     * If the proportion of achieved points in hard exercises is higher than the proportion of hard points in the competency, the confidence should be higher and vice versa.
     * If the proportion of achieved points in easy exercises is higher than the proportion of easy points in the competency, the confidence should be lower and vice versa.
     *
     * @param scoredExercises the scores for the exercises linked to the competency
     * @param exerciseInfos   The information about the exercises linked to the competency
     * @return The difficulty confidence heuristic
     */
    private double calculateDifficultyConfidenceHeuristic(@NonNull Set<CompetencyExerciseMasteryCalculationDTO> scoredExercises,
            @NonNull Set<CompetencyExerciseMasteryCalculationDTO> exerciseInfos) {
        if (scoredExercises.isEmpty()) {
            return 0;
        }

        double achievedPoints = scoredExercises.stream().mapToDouble(CompetencyExerciseMasteryCalculationDTO::lastPoints).sum();
        double pointsInCompetency = exerciseInfos.stream().mapToDouble(CompetencyExerciseMasteryCalculationDTO::maxPoints).sum();

        if (achievedPoints == 0 || pointsInCompetency == 0) {
            return 0;
        }

        double easyConfidence = calculateDifficultyConfidenceHeuristicForDifficulty(scoredExercises, exerciseInfos, achievedPoints, pointsInCompetency, DifficultyLevel.EASY);
        double hardConfidence = calculateDifficultyConfidenceHeuristicForDifficulty(scoredExercises, exerciseInfos, achievedPoints, pointsInCompetency, DifficultyLevel.HARD);

        double difficultyConfidence = hardConfidence - easyConfidence;

        return Math.clamp(difficultyConfidence, -MAX_CONFIDENCE_HEURISTIC, MAX_CONFIDENCE_HEURISTIC);
    }

    /**
     * Calculate the difficulty confidence heuristic for the given user and difficulty in a competency based on the exercises linked to the competency.
     * If the proportion of achieved points in the given difficulty is higher than the proportion of points in the competency, the confidence should be higher.
     *
     * @param scoredExercises    the scores for the exercises linked to the competency
     * @param exerciseInfos      the information about the exercises linked to the competency
     * @param achievedPoints     the total points achieved by the user in the competency
     * @param pointsInCompetency the total points in the competency
     * @param difficultyLevel    the difficulty level to calculate the confidence for
     * @return the difficulty confidence heuristic for the given difficulty
     */
    private double calculateDifficultyConfidenceHeuristicForDifficulty(@NonNull Set<CompetencyExerciseMasteryCalculationDTO> scoredExercises,
            @NonNull Set<CompetencyExerciseMasteryCalculationDTO> exerciseInfos, double achievedPoints, double pointsInCompetency, DifficultyLevel difficultyLevel) {

        double achievedPointsInDifficulty = scoredExercises.stream().filter(info -> info.difficulty() == difficultyLevel)
                .mapToDouble(CompetencyExerciseMasteryCalculationDTO::lastPoints).sum();
        double pointsInCompetencyInDifficulty = exerciseInfos.stream().filter(info -> info.difficulty() == difficultyLevel)
                .mapToDouble(CompetencyExerciseMasteryCalculationDTO::maxPoints).sum();

        double proportionOfAchievedPointsInDifficulty = achievedPointsInDifficulty / achievedPoints;
        double proportionOfPointsInCompetencyInDifficulty = pointsInCompetencyInDifficulty / pointsInCompetency;

        return proportionOfAchievedPointsInDifficulty - proportionOfPointsInCompetencyInDifficulty;
    }

    /**
     * Calculate the quick solve confidence heuristic for the given user in a competency based on the exercises linked to the competency.
     * If the user has solved a high proportion of programming exercises with a high score in a short amount of time, the confidence should be higher.
     *
     * @param scoredExercises the scores for the exercises linked to the competency
     * @return The quick solve confidence heuristic
     */
    private double calculateQuickSolveConfidenceHeuristic(@NonNull Set<CompetencyExerciseMasteryCalculationDTO> scoredExercises) {
        Set<CompetencyExerciseMasteryCalculationDTO> programmingParticipationScores = scoredExercises.stream()
                .filter(CompetencyExerciseMasteryCalculationDTO::isProgrammingExercise).collect(Collectors.toSet());

        if (programmingParticipationScores.isEmpty()) {
            return 0;
        }

        double numberOfQuicklySolvedProgrammingExercises = programmingParticipationScores.stream()
                .filter(info -> info.lastScore() >= MIN_SCORE_GREEN && info.submissionCount() <= MAX_SUBMISSIONS_FOR_QUICK_SOLVE_HEURISTIC).count();

        double quickSolveConfidence = numberOfQuicklySolvedProgrammingExercises / programmingParticipationScores.size();

        return Math.clamp(quickSolveConfidence, -MAX_CONFIDENCE_HEURISTIC, MAX_CONFIDENCE_HEURISTIC);
    }

    /**
     * Calculate the unrounded percentage for the confidence heuristic, using the weight of each learning object.
     *
     * @param exerciseInfos    the exercises linked to the competency
     * @param lectureUnitInfos the lecture units linked to the competency
     * @return progress weighted by the competency links
     */
    private double calculateLinkWeightedProgress(Set<CompetencyExerciseMasteryCalculationDTO> exerciseInfos, Set<CompetencyLectureUnitMasteryCalculationDTO> lectureUnitInfos) {
        double numberOfLearningObjects = (double) lectureUnitInfos.size() + exerciseInfos.size();
        if (numberOfLearningObjects == 0) {
            // With no learning objects both versions of progress are 100%, so the weight adjustment is zero.
            return 100;
        }

        double linkWeightedAchievedPoints = exerciseInfos.stream().mapToDouble(info -> info.lastPoints() != null ? info.lastPoints() * info.competencyLinkWeight() : 0).sum();
        double linkWeightedMaxPoints = exerciseInfos.stream().mapToDouble(info -> info.maxPoints() * info.competencyLinkWeight()).sum();
        double linkWeightedExerciseProgress = linkWeightedMaxPoints > 0 ? linkWeightedAchievedPoints / linkWeightedMaxPoints * 100 : 0;

        double linkWeightedCompletedLectureUnits = lectureUnitInfos.stream().mapToDouble(info -> info.fraction() * info.competencyLinkWeight()).sum();
        double linkWeightedLectureUnits = lectureUnitInfos.stream().mapToDouble(CompetencyLectureUnitMasteryCalculationDTO::competencyLinkWeight).sum();
        double linkWeightedLectureProgress = linkWeightedLectureUnits > 0 ? linkWeightedCompletedLectureUnits / linkWeightedLectureUnits * 100 : 0;

        double weightedExerciseProgress = exerciseInfos.size() / numberOfLearningObjects * linkWeightedExerciseProgress;
        double weightedLectureProgress = lectureUnitInfos.size() / numberOfLearningObjects * linkWeightedLectureProgress;

        return weightedExerciseProgress + weightedLectureProgress;
    }

    /**
     * Find most important heuristic that influences the confidence score and set the confidence reason accordingly.
     * If the confidence does not deviate significantly from 1, the reason is set to NO_REASON.
     *
     * @param competencyProgress                      the progress entity add the confidence reason to
     * @param recencyConfidence                       the recency confidence heuristic
     * @param difficultyConfidence                    the difficulty confidence heuristic
     * @param quickSolveConfidence                    the quick solve confidence heuristic
     * @param competencyLinkWeightConfidenceHeuristic the competency link weight confidence heuristic
     */
    private void setConfidenceReason(CompetencyProgress competencyProgress, double recencyConfidence, double difficultyConfidence, double quickSolveConfidence,
            double competencyLinkWeightConfidenceHeuristic) {
        if (competencyProgress.getConfidence() < DEFAULT_CONFIDENCE - CONFIDENCE_REASON_DEADZONE) {
            setConfidenceReasonLow(competencyProgress, recencyConfidence, difficultyConfidence, competencyLinkWeightConfidenceHeuristic);
        }
        else if (competencyProgress.getConfidence() > DEFAULT_CONFIDENCE + CONFIDENCE_REASON_DEADZONE) {
            setConfidenceReasonHigh(competencyProgress, recencyConfidence, difficultyConfidence, quickSolveConfidence, competencyLinkWeightConfidenceHeuristic);
        }
        else {
            competencyProgress.setConfidenceReason(CompetencyProgressConfidenceReason.NO_REASON);
        }
    }

    private void setConfidenceReasonLow(CompetencyProgress competencyProgress, double recencyConfidence, double difficultyConfidence,
            double competencyLinkWeightConfidenceHeuristic) {
        double minConfidenceHeuristic = DoubleStream.of(recencyConfidence, difficultyConfidence, competencyLinkWeightConfidenceHeuristic).min().orElseThrow();
        if (recencyConfidence == minConfidenceHeuristic) {
            competencyProgress.setConfidenceReason(CompetencyProgressConfidenceReason.RECENT_SCORES_LOWER);
        }
        else if (difficultyConfidence == minConfidenceHeuristic) {
            competencyProgress.setConfidenceReason(CompetencyProgressConfidenceReason.MORE_EASY_POINTS);
        }
        else {
            competencyProgress.setConfidenceReason(CompetencyProgressConfidenceReason.MORE_LOW_WEIGHTED_EXERCISES);
        }
    }

    private void setConfidenceReasonHigh(CompetencyProgress competencyProgress, double recencyConfidence, double difficultyConfidence, double quickSolveConfidence,
            double competencyLinkWeightConfidenceHeuristic) {
        double maxConfidenceHeuristic = DoubleStream.of(recencyConfidence, difficultyConfidence, quickSolveConfidence, competencyLinkWeightConfidenceHeuristic).max().orElseThrow();
        if (recencyConfidence == maxConfidenceHeuristic) {
            competencyProgress.setConfidenceReason(CompetencyProgressConfidenceReason.RECENT_SCORES_HIGHER);
        }
        else if (difficultyConfidence == maxConfidenceHeuristic) {
            competencyProgress.setConfidenceReason(CompetencyProgressConfidenceReason.MORE_HARD_POINTS);
        }
        else if (quickSolveConfidence == maxConfidenceHeuristic) {
            competencyProgress.setConfidenceReason(CompetencyProgressConfidenceReason.QUICKLY_SOLVED_EXERCISES);
        }
        else {
            competencyProgress.setConfidenceReason(CompetencyProgressConfidenceReason.MORE_HIGH_WEIGHTED_EXERCISES);
        }
    }

    /**
     * Calculates a user's mastery level for competency given the progress.
     *
     * @param competencyProgress The user's progress
     * @return The mastery level
     */
    public static double getMastery(@NonNull CompetencyProgress competencyProgress) {
        return calculateMastery(competencyProgress.getProgress(), competencyProgress.getConfidence());
    }

    /**
     * Computes mastery from the values stored on a progress row or selected by a projection.
     *
     * @param progress   progress percentage, absent when there is no progress row
     * @param confidence confidence multiplier for the progress
     * @return mastery between zero and 100, or zero when progress is missing
     */
    public static double calculateMastery(@Nullable Double progress, @Nullable Double confidence) {
        return progress == null || confidence == null ? 0.0 : Math.clamp(progress * confidence, 0, 100);
    }

    /**
     * Scales capped mastery to the competency threshold for both graph nodes and recommendations.
     *
     * @param progress         progress percentage, absent when there is no progress row
     * @param confidence       confidence multiplier for the progress
     * @param masteryThreshold mastery required to complete the competency
     * @return fraction of the threshold reached, or zero when progress is missing
     */
    public static double calculateMasteryProgress(@Nullable Double progress, @Nullable Double confidence, int masteryThreshold) {
        // An unstarted competency contributes zero even if its threshold has not been configured yet.
        if (progress == null) {
            return 0.0;
        }
        return Math.clamp(calculateMastery(progress, confidence) / masteryThreshold, 0, 1);
    }

    /**
     * Checks if the user associated to this {@code CompetencyProgress} has mastered the associated {@code Competency}.
     *
     * @param competencyProgress The user's progress
     * @return True if the user mastered the competency, false otherwise
     */
    public static boolean isMastered(@NonNull CompetencyProgress competencyProgress) {
        final double mastery = getMastery(competencyProgress);
        return mastery >= competencyProgress.getCompetency().getMasteryThreshold();
    }

    /**
     * Checks if the competency can be mastered without completing any exercises.
     *
     * @param competency the competency to check
     * @return true if the competency can be mastered without completing any exercises, false otherwise
     */
    public static boolean canBeMasteredWithoutExercises(@NonNull CompetencyLearningObjectsDTO competency) {
        double numberOfLectureUnits = competency.lectureUnits().size();
        double numberOfLearningObjects = numberOfLectureUnits + competency.exercises().size();
        if (numberOfLearningObjects == 0) {
            return true;
        }

        double achievableProgressScore = numberOfLectureUnits / numberOfLearningObjects * 100;
        // Without exercises, the confidence score is 1 and the mastery is equal to the progress
        return achievableProgressScore >= competency.competency().masteryThreshold();
    }

    /**
     * Deletes all progress for the given competency.
     *
     * @param competencyId The id of the competency for which to delete the progress
     */
    public void deleteProgressForCompetency(long competencyId) {
        competencyProgressRepository.deleteAllByCompetencyId(competencyId);
    }

    /**
     * Gets the progress for the whole course.
     *
     * @param competencyId     The id of the competency for which to get the progress
     * @param masteryThreshold The progress from which on a student has mastered the competency
     * @param course           The course for which to get the progress
     * @return The progress for the course
     */
    public CourseCompetencyProgressDTO getCompetencyCourseProgress(long competencyId, int masteryThreshold, @NonNull Course course) {
        var numberOfStudents = competencyProgressRepository.countByCompetency(competencyId);
        var numberOfMasteredStudents = competencyProgressRepository.countByCompetencyAndMastered(competencyId, masteryThreshold);
        var exercises = courseCompetencyRepository.findExerciseIdsByCompetencyId(competencyId);
        var averageStudentScore = RoundingUtil
                .roundScoreSpecifiedByCourseSettings(exerciseAverages(exercises).values().stream().mapToDouble(Double::doubleValue).average().orElse(0.0), course);
        return new CourseCompetencyProgressDTO(competencyId, numberOfStudents, numberOfMasteredStudents, averageStudentScore);
    }

    /** Each exercise contributes equally, regardless of the number of attempts. */
    Map<Long, Double> exerciseAverages(Set<Long> exerciseIds) {
        if (exerciseIds.isEmpty()) {
            return Map.of();
        }
        return resultRepository.findExerciseScoreSummaries(exerciseIds, false).stream().collect(Collectors.toMap(row -> row.exerciseId(), row -> row.averageScoreAchieved()));
    }
}
