package de.tum.cit.aet.artemis.localvc.service;

import java.time.Duration;
import java.time.ZonedDateTime;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import org.jspecify.annotations.Nullable;

import de.tum.cit.aet.artemis.programming.dto.ArchiveExerciseDTO;
import de.tum.cit.aet.artemis.programming.dto.ArchiveParticipationDTO;

/**
 * Decides when a repository is archived: once its deadline plus a margin has passed. The deadline is the date after which nobody can write to the repository anymore,
 * because the permissions close it:
 * <ul>
 * <li>a graded repository of a course exercise: the individual due date, otherwise the due date of the exercise, otherwise the end of the course</li>
 * <li>a graded repository of a real exam: the end of the exam, the margin covers extended working times and the grace period</li>
 * <li>everything else, that is practice repositories, test runs, repositories of test and practice exams, and the template, solution, tests and auxiliary
 * repositories: the end of the course</li>
 * </ul>
 * A repository without a deadline is never archived.
 */
final class RepositoryArchivePolicy {

    private RepositoryArchivePolicy() {
    }

    /**
     * The deadline of a repository.
     *
     * @param exercise the exercise the repository belongs to
     * @param student  the student participation that owns the repository, or null for the template, solution, tests and auxiliary repositories
     * @return the deadline, or null if the repository has none
     */
    @Nullable
    static ZonedDateTime deadline(ArchiveExerciseDTO exercise, @Nullable ArchiveParticipationDTO student) {
        if (student == null || student.practice()) {
            return exercise.courseEndDate();
        }
        if (exercise.examMode() != null) {
            // Only the real exam closes the repositories of its students at its end, the other exam modes work until the course ends
            return exercise.examMode().isReal() ? exercise.examEndDate() : exercise.courseEndDate();
        }
        if (student.individualDueDate() != null) {
            return student.individualDueDate();
        }
        return exercise.dueDate() != null ? exercise.dueDate() : exercise.courseEndDate();
    }

    /**
     * Whether a repository with the given deadline is archived at the given time.
     *
     * @param deadline the deadline of the repository, null if it has none
     * @param now      the current time
     * @param margin   how long after the deadline the repository stays live
     * @return true if the deadline and the margin have passed
     */
    static boolean isEligible(@Nullable ZonedDateTime deadline, ZonedDateTime now, Duration margin) {
        return deadline != null && now.isAfter(deadline.plus(margin));
    }

    /**
     * The student participations of an exercise by the name of the folder that holds their repository.
     * <p>
     * The name is the last part of the address as it is stored. {@link LocalVCRepositoryUri} is not used to read it, because it drops every ".git" of the name, also the
     * one inside a login such as "alice.gitlab". The name it returns would then not be the one on disk, and the repository would be treated as one without a student.
     *
     * @param participations the student participations of one exercise
     * @return the participations by folder name, such as {@code key-student.git}
     */
    static Map<String, ArchiveParticipationDTO> studentsByRepositoryFolder(List<ArchiveParticipationDTO> participations) {
        var students = new HashMap<String, ArchiveParticipationDTO>();
        for (ArchiveParticipationDTO participation : participations) {
            String uri = participation.repositoryUri();
            students.put(uri.substring(uri.lastIndexOf('/') + 1), participation);
        }
        return students;
    }
}
