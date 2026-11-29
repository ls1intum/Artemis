package de.tum.cit.aet.artemis.programming.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import java.time.ZonedDateTime;
import java.util.List;
import java.util.Optional;
import java.util.Set;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import de.tum.cit.aet.artemis.assessment.domain.Visibility;
import de.tum.cit.aet.artemis.core.exception.AccessForbiddenException;
import de.tum.cit.aet.artemis.core.exception.BadRequestAlertException;
import de.tum.cit.aet.artemis.course.domain.Course;
import de.tum.cit.aet.artemis.localci.service.AutomaticAfterDueDateService;
import de.tum.cit.aet.artemis.programming.domain.ProgrammingExercise;
import de.tum.cit.aet.artemis.programming.domain.ProgrammingExerciseBuildConfig;
import de.tum.cit.aet.artemis.programming.domain.ProgrammingExerciseTestCase;
import de.tum.cit.aet.artemis.programming.repository.ProgrammingExerciseBuildConfigRepository;
import de.tum.cit.aet.artemis.programming.test_repository.ProgrammingExerciseTestCaseTestRepository;
import de.tum.cit.aet.artemis.programming.test_repository.ProgrammingExerciseTestRepository;

/** Preparation must be separable from remote work so authoring can reserve the destination before exposing it. */
@ExtendWith(MockitoExtension.class)
class ProgrammingExerciseImportServiceTest {

    @Mock
    private ProgrammingExerciseValidationService validation;

    @Mock
    private ProgrammingExerciseBuildPlanService plans;

    @Mock
    private ProgrammingExerciseCreationScheduleService scheduling;

    @Mock
    private ProgrammingExerciseTaskService tasks;

    @Mock
    private ProgrammingExerciseImportBasicService basic;

    @Mock
    private ProgrammingExerciseTestRepository exercises;

    private ProgrammingExerciseImportService service;

    @Mock
    private ProgrammingExerciseBuildConfigRepository buildConfigs;

    private ProgrammingExercise source;

    private ProgrammingExercise destination;

    @BeforeEach
    void setUp() {
        service = new ProgrammingExerciseImportService(Optional.empty(), Optional.empty(), validation, plans, scheduling, tasks, basic, null, exercises, Optional.empty(),
                buildConfigs, Optional.empty(), null);
        source = new ProgrammingExercise();
        source.setId(1L);
        destination = new ProgrammingExercise();
        Course course = new Course();
        course.setShortName("course");
        destination.setCourse(course);
        destination.setShortName("Variant-One");
    }

    @Test
    void preparationCreatesOnlyMetadataAndChecksIdentityBeforeSaving() {
        when(basic.importProgrammingExerciseBasis(any(), any(), any(), isNull())).thenAnswer(invocation -> {
            destination.setId(2L);
            return destination;
        });

        ProgrammingExercise prepared = service.prepareImport(source, new ProgrammingExerciseBuildConfig(), destination, null);

        assertThat(prepared).isSameAs(destination);
        assertThat(destination.getShortName()).isEqualTo("VariantOne");
        var order = inOrder(validation, basic);
        order.verify(validation).checkIfProjectExists(destination);
        order.verify(basic).importProgrammingExerciseBasis(any(), any(), any(), isNull());
        order.verifyNoMoreInteractions();
        verifyNoInteractions(plans, scheduling, tasks);
    }

    @Test
    void aClosedDestinationRejectsImportBeforePersistingOrCopyingRepositories() {
        destination.getCourseViaExerciseGroupOrCourseMemberElseThrow().setEndDate(ZonedDateTime.now().minusDays(1));
        assertThatExceptionOfType(AccessForbiddenException.class).isThrownBy(() -> service.prepareImport(source, new ProgrammingExerciseBuildConfig(), destination, null));
        verifyNoInteractions(validation, plans, basic, scheduling, exercises);
    }

    @Test
    void aReopenedDestinationRecomputesItsBuildDateAndAppliesAfterDueDateVisibilityToCopiedTests() {
        var dates = mock(AutomaticAfterDueDateService.class);
        var configs = mock(ProgrammingExerciseBuildConfigRepository.class);
        var tests = mock(ProgrammingExerciseTestCaseTestRepository.class);
        service = new ProgrammingExerciseImportService(Optional.empty(), Optional.empty(), validation, plans, scheduling, tasks, basic, tests, exercises, Optional.of(dates),
                configs, Optional.empty(), null);
        var future = ZonedDateTime.now().plusMonths(1);
        destination.getCourseViaExerciseGroupOrCourseMemberElseThrow().setEndDate(future);
        destination.setId(2L);
        destination.setDueDate(future.minusDays(1));
        var config = new ProgrammingExerciseBuildConfig();
        when(basic.importProgrammingExerciseBasis(source, config, destination, null)).thenReturn(destination);
        when(configs.getProgrammingExerciseBuildConfigElseThrow(2L)).thenReturn(config);
        when(dates.computeBuildAndTestDate(destination, config)).thenReturn(future);
        var testcase = new ProgrammingExerciseTestCase();
        testcase.setVisibility(Visibility.ALWAYS);
        when(tests.findByExerciseId(2L)).thenReturn(Set.of(testcase));
        when(tests.saveAll(Set.of(testcase))).thenReturn(List.of(testcase));

        assertThat(service.importProgrammingExercise(source, config, destination, null, true, true)).isSameAs(destination);
        assertThat(destination.getBuildAndTestStudentSubmissionsAfterDueDate()).isEqualTo(future);
        assertThat(destination.getTestCases()).containsExactly(testcase);
        assertThat(testcase.getVisibility()).isEqualTo(Visibility.AFTER_DUE_DATE);
        verify(exercises).save(destination);
    }

    @Test
    void completionCopiesRepositoriesBeforeBuildPlansAndScheduling() {
        destination.setId(2L);

        assertThat(service.completeImport(source, destination, true, false)).isSameAs(destination);

        var order = inOrder(basic, plans, scheduling, tasks);
        order.verify(basic).importRepositories(source, destination);
        order.verify(plans).setupBuildPlansForNewExercise(destination);
        order.verify(scheduling).scheduleOperations(2L);
        order.verify(tasks).replaceTestIdsWithNames(destination);
        order.verifyNoMoreInteractions();
        verifyNoInteractions(validation);
    }

    @Test
    void bulkImportChecksDestinationPrecisionBeforeSavingOrCopyingRepositories() {
        destination.getCourseViaExerciseGroupOrCourseMemberElseThrow().setAccuracyOfScores(2);
        destination.setMaxPoints(10.125);
        destination.setBonusPoints(0.5);
        when(buildConfigs.getProgrammingExerciseBuildConfigElseThrow(source.getId())).thenReturn(new ProgrammingExerciseBuildConfig());

        assertThatThrownBy(() -> service.importProgrammingExercise(source, destination, false, false)).isInstanceOf(BadRequestAlertException.class)
                .hasMessageContaining("course score precision");

        destination.setMaxPoints(10.25);
        destination.setBonusPoints(0.125);
        assertThatThrownBy(() -> service.importProgrammingExercise(source, destination, false, false)).isInstanceOf(BadRequestAlertException.class)
                .hasMessageContaining("course score precision");
        verifyNoInteractions(basic, plans, scheduling);
    }

    @Test
    void ordinaryImportStillRunsBothPhasesInOrder() {
        when(basic.importProgrammingExerciseBasis(any(), any(), any(), isNull())).thenAnswer(invocation -> {
            destination.setId(2L);
            return destination;
        });

        assertThat(service.importProgrammingExercise(source, new ProgrammingExerciseBuildConfig(), destination, null, true, false)).isSameAs(destination);

        var order = inOrder(basic, plans, scheduling, tasks);
        order.verify(basic).importProgrammingExerciseBasis(any(), any(), any(), isNull());
        order.verify(basic).importRepositories(source, destination);
        order.verify(plans).setupBuildPlansForNewExercise(destination);
        order.verify(scheduling).scheduleOperations(2L);
        order.verify(tasks).replaceTestIdsWithNames(destination);
        order.verifyNoMoreInteractions();
    }
}
