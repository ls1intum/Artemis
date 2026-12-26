package de.tum.cit.aet.artemis.programming.web;

import static de.tum.cit.aet.artemis.core.config.Constants.PROFILE_CORE;

import java.time.ZonedDateTime;
import java.util.HashMap;
import java.util.Map;

import jakarta.validation.Valid;

import org.jspecify.annotations.Nullable;
import org.springframework.context.annotation.Lazy;
import org.springframework.context.annotation.Profile;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import de.tum.cit.aet.artemis.core.security.annotations.enforceRoleInCourse.EnforceAtLeastInstructorInCourse;
import de.tum.cit.aet.artemis.core.security.annotations.enforceRoleInExercise.EnforceAtLeastEditorInExercise;
import de.tum.cit.aet.artemis.core.security.annotations.enforceRoleInExercise.EnforceAtLeastInstructorInExercise;
import de.tum.cit.aet.artemis.core.service.featureusage.FeatureUsage;
import de.tum.cit.aet.artemis.core.service.featureusage.UserFeature;
import de.tum.cit.aet.artemis.localvc.service.RepositoryReopenService;
import de.tum.cit.aet.artemis.programming.dto.ReopenDateChangeDTO;
import de.tum.cit.aet.artemis.programming.dto.ReopenIndividualDueDatesDTO;
import de.tum.cit.aet.artemis.programming.dto.ReopenResultDTO;

/**
 * Reopens archived repositories before a date is moved into the future. The client calls these endpoints before it saves the new date: first as a dry run to learn whether any
 * repository is affected and to warn the instructor, then to reopen them. The request returns when the repositories are live again.
 */
@Profile(PROFILE_CORE)
@Lazy
@RestController
@FeatureUsage(UserFeature.PROGRAMMING_AUTHORING)
@RequestMapping("api/programming/")
public class RepositoryReopenResource {

    private final RepositoryReopenService reopenService;

    public RepositoryReopenResource(RepositoryReopenService reopenService) {
        this.reopenService = reopenService;
    }

    /**
     * POST courses/:courseId/repository-archive/reopen : reopens the archived repositories that a new end date of the course leaves archived.
     *
     * @param courseId the course
     * @param change   the new end date of the course
     * @return the number of repositories that were or, for a dry run, would be reopened
     */
    @PostMapping("courses/{courseId}/repository-archive/reopen")
    @EnforceAtLeastInstructorInCourse
    public ResponseEntity<ReopenResultDTO> reopenForCourseEnd(@PathVariable long courseId, @Valid @RequestBody ReopenDateChangeDTO change) {
        return ResponseEntity.ok(new ReopenResultDTO(reopenService.reopenForCourseEnd(courseId, change.newDate(), change.dryRun())));
    }

    /**
     * POST programming-exercises/:exerciseId/repository-archive/reopen : reopens the archived repositories that a new due date of the exercise leaves archived.
     *
     * @param exerciseId the exercise
     * @param change     the new due date of the exercise
     * @return the number of repositories that were or, for a dry run, would be reopened
     */
    @PostMapping("programming-exercises/{exerciseId}/repository-archive/reopen")
    @EnforceAtLeastEditorInExercise(resourceIdFieldName = "exerciseId")
    public ResponseEntity<ReopenResultDTO> reopenForExerciseDueDate(@PathVariable long exerciseId, @Valid @RequestBody ReopenDateChangeDTO change) {
        return ResponseEntity.ok(new ReopenResultDTO(reopenService.reopenForExerciseDueDate(exerciseId, change.newDate(), change.dryRun())));
    }

    /**
     * POST programming-exercises/:exerciseId/repository-archive/reopen-individual : reopens the archived repositories of the participations of the exercise whose individual
     * due date is about to change.
     *
     * @param exerciseId the exercise
     * @param changes    the new individual due dates by participation
     * @return the number of repositories that were or, for a dry run, would be reopened
     */
    @PostMapping("programming-exercises/{exerciseId}/repository-archive/reopen-individual")
    @EnforceAtLeastInstructorInExercise(resourceIdFieldName = "exerciseId")
    public ResponseEntity<ReopenResultDTO> reopenForIndividualDueDates(@PathVariable long exerciseId, @Valid @RequestBody ReopenIndividualDueDatesDTO changes) {
        Map<Long, @Nullable ZonedDateTime> newDates = new HashMap<>();
        changes.changes().forEach(change -> newDates.put(change.participationId(), change.dueDate()));
        return ResponseEntity.ok(new ReopenResultDTO(reopenService.reopenForIndividualDueDates(exerciseId, newDates, changes.dryRun())));
    }
}
