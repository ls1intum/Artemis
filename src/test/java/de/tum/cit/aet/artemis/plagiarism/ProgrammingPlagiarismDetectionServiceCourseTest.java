package de.tum.cit.aet.artemis.plagiarism;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import java.time.Duration;

import org.junit.jupiter.api.Test;

import de.tum.cit.aet.artemis.core.exception.BadRequestAlertException;
import de.tum.cit.aet.artemis.core.service.TempFileUtilService;
import de.tum.cit.aet.artemis.core.service.distributed.api.DistributedDataProvider;
import de.tum.cit.aet.artemis.core.service.distributed.api.lock.DistributedLock;
import de.tum.cit.aet.artemis.course.domain.Course;
import de.tum.cit.aet.artemis.exercise.repository.StudentParticipationRepository;
import de.tum.cit.aet.artemis.localvc.service.GitService;
import de.tum.cit.aet.artemis.plagiarism.service.JPlagService;
import de.tum.cit.aet.artemis.plagiarism.service.PlagiarismCheckLockService;
import de.tum.cit.aet.artemis.plagiarism.service.PlagiarismService;
import de.tum.cit.aet.artemis.plagiarism.service.PlagiarismWebsocketService;
import de.tum.cit.aet.artemis.plagiarism.service.ProgrammingPlagiarismDetectionService;
import de.tum.cit.aet.artemis.programming.domain.ProgrammingExercise;
import de.tum.cit.aet.artemis.programming.test_repository.ProgrammingExerciseTestRepository;

class ProgrammingPlagiarismDetectionServiceCourseTest {

    private final ProgrammingExerciseTestRepository programmingExerciseRepository = mock();

    private final DistributedDataProvider provider = mock();

    private final PlagiarismService plagiarismService = mock();

    private final ProgrammingPlagiarismDetectionService service = new ProgrammingPlagiarismDetectionService(mock(TempFileUtilService.class), programmingExerciseRepository,
            plagiarismService, mock(GitService.class), mock(StudentParticipationRepository.class), mock(JPlagService.class), mock(PlagiarismWebsocketService.class),
            new PlagiarismCheckLockService(provider));

    @Test
    void nativeReportRespectsTheExistingCheckAndReleasesOnlyItsOwnClaim() {
        var course = new Course();
        course.setId(8L);
        var exercise = new ProgrammingExercise();
        exercise.setId(5L);
        exercise.setCourse(course);
        when(programmingExerciseRepository.findByIdWithTemplateAndSolutionParticipationElseThrow(5L)).thenReturn(exercise);
        var lock = mock(DistributedLock.class);
        when(provider.getLock("plagiarism-check-course-8")).thenReturn(lock);
        when(lock.tryLock(Duration.ZERO)).thenReturn(false, true);
        when(plagiarismService.filterForStudents()).thenReturn(student -> true);

        assertThatThrownBy(() -> service.checkPlagiarismWithJPlagReport(5L, 50f, 0, 0)).isInstanceOf(BadRequestAlertException.class).hasMessageContaining("Only one active");
        verify(lock, never()).unlock();

        assertThatThrownBy(() -> service.checkPlagiarismWithJPlagReport(5L, 50f, 0, 0)).isInstanceOf(BadRequestAlertException.class).hasMessageContaining("Insufficient");
        verify(lock).unlock();
    }

    @Test
    void checkPlagiarism_withExerciseWithoutCourse_isRejectedBeforeClaimingTheCheck() {
        var exercise = new ProgrammingExercise();
        exercise.setId(5L);
        when(programmingExerciseRepository.findByIdWithTemplateAndSolutionParticipationElseThrow(5L)).thenReturn(exercise);

        assertThatThrownBy(() -> service.checkPlagiarism(5L, 50f, 0, 0)).isInstanceOf(IllegalStateException.class).hasMessageContaining("5");
        verifyNoInteractions(provider);
    }
}
