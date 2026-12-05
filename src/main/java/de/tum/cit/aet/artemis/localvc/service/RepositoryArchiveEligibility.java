package de.tum.cit.aet.artemis.localvc.service;

import java.time.ZonedDateTime;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import org.jspecify.annotations.Nullable;

import de.tum.cit.aet.artemis.exam.domain.Exam;
import de.tum.cit.aet.artemis.exam.domain.ExamMode;
import de.tum.cit.aet.artemis.exam.domain.StudentExam;
import de.tum.cit.aet.artemis.localvc.config.RepositoryArchiveScheduleProperties;
import de.tum.cit.aet.artemis.localvc.dto.ArchiveExamTimesDTO;
import de.tum.cit.aet.artemis.localvc.dto.ArchiveOwnerDTO;
import de.tum.cit.aet.artemis.localvc.repository.RepositoryArchiveCursorRepository;
import de.tum.cit.aet.artemis.programming.service.ProgrammingRepositoryDeadline;

/** Re-evaluates every persisted owner of a physical repository, without opening the repository. */
final class RepositoryArchiveEligibility {

    private final RepositoryArchiveCursorRepository inventory;

    private final RepositoryArchiveScheduleProperties settings;

    RepositoryArchiveEligibility(RepositoryArchiveCursorRepository inventory, RepositoryArchiveScheduleProperties settings) {
        this.inventory = inventory;
        this.settings = settings;
    }

    boolean eligible(List<ArchiveOwnerDTO> owners, String projectKey, ZonedDateTime now) {
        return eligible(owners, projectKey, now, new HashMap<>());
    }

    boolean eligible(List<ArchiveOwnerDTO> owners, String projectKey, ZonedDateTime now, Map<Long, ArchiveExamTimesDTO> examTimes) {
        return !owners.isEmpty() && owners.stream().allMatch(owner -> eligible(owner, projectKey, now, examTimes));
    }

    private boolean eligible(ArchiveOwnerDTO owner, String projectKey, ZonedDateTime now, Map<Long, ArchiveExamTimesDTO> examTimes) {
        if (!projectKey.equals(owner.projectKey()) || owner.courseId() == null || !settings.courseIds().isEmpty() && !settings.courseIds().contains(owner.courseId())
                || owner.activeBuild() || owner.scheduledBuild() != null && !owner.scheduledBuild().isBefore(now)) {
            return false;
        }
        ZonedDateTime deadline = owner.examId() == null
                ? ProgrammingRepositoryDeadline.courseDeadline(Boolean.TRUE.equals(owner.practiceOrTestRun()), owner.individualDueDate(), owner.dueDate(), owner.courseEnd())
                : examDeadline(owner, examTimes);
        return ProgrammingRepositoryDeadline.hasPassed(deadline, now) && !deadline.toInstant().plus(settings.delay()).isAfter(now.toInstant());
    }

    private @Nullable ZonedDateTime examDeadline(ArchiveOwnerDTO owner, Map<Long, ArchiveExamTimesDTO> examTimes) {
        if (owner.examMode() == null || owner.examStart() == null || owner.examEnd() == null || owner.examWorkingTime() == null) {
            return null;
        }
        boolean staff = owner.participationId() == null || Boolean.TRUE.equals(owner.practiceOrTestRun());
        boolean specificAttempt = !staff && owner.examMode() != ExamMode.REAL;
        var times = specificAttempt ? inventory.findAttemptTimes(owner.examId(), owner.participationId())
                : examTimes.computeIfAbsent(owner.examId(), id -> inventory.findExamTimes(id, owner.examMode() != ExamMode.REAL));
        if (!times.complete()) {
            return null;
        }

        ZonedDateTime end = owner.examEnd().plusSeconds(owner.gracePeriod() == null ? 0 : owner.gracePeriod());
        if (times.maxWorkingTime() != null) {
            // For shared test-exam repositories, the latest start plus the longest allowance is a conservative upper bound.
            var supervisedEnd = Exam.supervisedSessionEndDate(owner.examStart(), owner.examWorkingTime());
            var individualEnd = StudentExam.individualEndDateWithGracePeriod(owner.examMode(), supervisedEnd, owner.examStart(), owner.gracePeriod(), times.lastStart(),
                    times.maxWorkingTime());
            if (specificAttempt) {
                return individualEnd;
            }
            if (individualEnd != null && individualEnd.isAfter(end)) {
                end = individualEnd;
            }
        }
        if (staff && owner.courseEnd() == null) {
            return null;
        }
        return staff && owner.courseEnd().isAfter(end) ? owner.courseEnd() : end;
    }
}
