package de.tum.cit.aet.artemis.programming.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import java.io.IOException;
import java.nio.file.Path;
import java.time.ZonedDateTime;
import java.util.List;
import java.util.Optional;

import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

import de.tum.cit.aet.artemis.account.domain.User;
import de.tum.cit.aet.artemis.account.test_repository.UserTestRepository;
import de.tum.cit.aet.artemis.core.exception.AccessForbiddenException;
import de.tum.cit.aet.artemis.core.service.AuthorizationCheckService;
import de.tum.cit.aet.artemis.course.domain.Course;
import de.tum.cit.aet.artemis.exercise.service.ExerciseVersionService;
import de.tum.cit.aet.artemis.localvc.service.GitService;
import de.tum.cit.aet.artemis.localvc.service.LocalVCRepositoryUri;
import de.tum.cit.aet.artemis.programming.domain.ProgrammingExercise;
import de.tum.cit.aet.artemis.programming.domain.ProgrammingExerciseBuildConfig;
import de.tum.cit.aet.artemis.programming.repository.ProgrammingExerciseBuildConfigRepository;
import de.tum.cit.aet.artemis.programming.service.ProgrammingExerciseCreationUpdateService;
import de.tum.cit.aet.artemis.programming.service.RepositoryAccessService;
import de.tum.cit.aet.artemis.programming.test_repository.ProgrammingExerciseTestRepository;
import de.tum.cit.aet.artemis.programming.web.repository.TestRepositoryResource;

class ProgrammingRepositoryClosedCourseResourceTest {

    private final ProgrammingExerciseTestRepository exercises = mock(ProgrammingExerciseTestRepository.class);

    private final UserTestRepository users = mock(UserTestRepository.class);

    @Test
    void refusesTestRepositoryWritesAfterCourseEndAndChecksStatusReadPermissionBeforeOpeningGit() {
        var course = new Course();
        course.setEndDate(ZonedDateTime.now().minusDays(1));
        var exercise = new ProgrammingExercise();
        exercise.setCourse(course);
        var editor = new User();
        when(exercises.findByIdWithTemplateAndSolutionParticipationElseThrow(5L)).thenReturn(exercise);
        when(users.getUserWithAuthorities("editor")).thenReturn(editor);
        when(users.getUserWithAuthorities()).thenReturn(new User());
        var authorization = mock(AuthorizationCheckService.class);
        when(authorization.isAtLeastEditorInCourse(course, editor)).thenReturn(true);
        var access = new RepositoryAccessService(Optional.empty(), authorization, null, null);
        var git = mock(GitService.class);
        var resource = new TestRepositoryResource(users, authorization, git, null, exercises, access, Optional.empty(), null);

        assertThatExceptionOfType(ResponseStatusException.class).isThrownBy(() -> resource.updateTestFiles(5L, List.of(), true, () -> "editor"))
                .satisfies(exception -> assertThat(exception.getStatusCode()).isEqualTo(HttpStatus.FORBIDDEN));
        assertThatExceptionOfType(AccessForbiddenException.class).isThrownBy(() -> resource.getStatus(5L));
        verifyNoInteractions(git);
    }

    @Test
    void structureOraclePreservesADeadlineRejectionDuringPublicationAndReportsOtherGenerationErrors() throws Exception {
        var exercise = mock(ProgrammingExercise.class);
        var course = new Course();
        course.setEndDate(ZonedDateTime.now().plusDays(1));
        when(exercise.getCourseViaExerciseGroupOrCourseMemberElseThrow()).thenReturn(course);
        when(exercise.getPackageName()).thenReturn("org.example");
        when(exercise.getPackageFolderName()).thenReturn("org/example");
        var testRepo = new LocalVCRepositoryUri("http://localhost:8080/git/ABC/abc-tests.git");
        when(exercise.getVcsTestRepositoryUri()).thenReturn(testRepo);
        when(exercises.findByIdWithTemplateAndSolutionParticipationCategoriesElseThrow(5L)).thenReturn(exercise);
        var editor = new User();
        when(users.getUserWithAuthorities()).thenReturn(editor);
        var configs = mock(ProgrammingExerciseBuildConfigRepository.class);
        when(configs.getProgrammingExerciseBuildConfigElseThrow(5L)).thenReturn(new ProgrammingExerciseBuildConfig());
        var generation = mock(ProgrammingExerciseCreationUpdateService.class);
        when(generation.generateStructureOracleFile(5L, null, null, testRepo, Path.of("test", "org/example").toString(), editor))
                .thenThrow(new AccessForbiddenException("The course has ended.")).thenThrow(new IOException("Git read failed"));
        var versions = mock(ExerciseVersionService.class);
        var resource = new ProgrammingExerciseCreationResource(null, null, null, generation, null, exercises, users, versions, null, configs);

        assertThatExceptionOfType(AccessForbiddenException.class).isThrownBy(() -> resource.generateStructureOracleForExercise(5L)).withMessageContaining("course has ended");
        assertThat(resource.generateStructureOracleForExercise(5L).getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        verifyNoInteractions(versions);
    }
}
