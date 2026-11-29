package de.tum.cit.aet.artemis.programming.web;

import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.nullable;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

import java.time.ZonedDateTime;
import java.util.List;

import org.eclipse.jgit.api.errors.JGitInternalException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.security.test.context.support.WithMockUser;

import de.tum.cit.aet.artemis.core.exception.AccessForbiddenException;
import de.tum.cit.aet.artemis.localvc.service.LocalVCRepositoryUri;
import de.tum.cit.aet.artemis.programming.AbstractProgrammingIntegrationLocalCILocalVCTest;
import de.tum.cit.aet.artemis.programming.domain.ProgrammingExercise;
import de.tum.cit.aet.artemis.programming.dto.RepositoryStatusDTO;

class ProgrammingRepositoryClosedCourseResourceTest extends AbstractProgrammingIntegrationLocalCILocalVCTest {

    private static final String TEST_PREFIX = "closedrepository";

    private ProgrammingExercise exercise;

    @BeforeEach
    void setUpExercise() {
        userUtilService.addUsers(TEST_PREFIX, 1, 1, 1, 1);
        var course = courseUtilService.addEnrolledEmptyCourse(TEST_PREFIX);
        exercise = programmingExerciseUtilService.addProgrammingExerciseToCourse(course);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void refusesTestRepositoryWritesAfterCourseEnd() throws Exception {
        var course = exercise.getCourseViaExerciseGroupOrCourseMemberElseThrow();
        course.setEndDate(ZonedDateTime.now().minusDays(1));
        courseRepository.saveAndFlush(course);
        request.put(endpoint() + "/test-repository/files?commit=true", List.of(), HttpStatus.FORBIDDEN);
        verify(gitServiceSpy, never()).getOrCheckoutRepository(nullable(LocalVCRepositoryUri.class), eq(true), eq(true));
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void checksStatusReadPermissionBeforeOpeningGit() throws Exception {
        request.get(endpoint() + "/test-repository", HttpStatus.FORBIDDEN, RepositoryStatusDTO.class);
        verify(gitServiceSpy, never()).getOrCheckoutRepository(nullable(LocalVCRepositoryUri.class), eq(true), eq(false));
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void preservesDeadlineRejectionDuringOracleGenerationAndReportsOtherGitErrors() throws Exception {
        exercise.setPackageName("org.example");
        programmingExerciseRepository.saveAndFlush(exercise);
        doThrow(new AccessForbiddenException("The course has ended.")).doThrow(new JGitInternalException("Git read failed")).when(gitServiceSpy)
                .getOrCheckoutRepository(nullable(LocalVCRepositoryUri.class), eq(true), eq(true));
        request.put(endpoint() + "/generate-tests", exercise, HttpStatus.FORBIDDEN);
        request.put(endpoint() + "/generate-tests", exercise, HttpStatus.BAD_REQUEST);
    }

    private String endpoint() {
        return "/api/programming/programming-exercises/" + exercise.getId();
    }
}
