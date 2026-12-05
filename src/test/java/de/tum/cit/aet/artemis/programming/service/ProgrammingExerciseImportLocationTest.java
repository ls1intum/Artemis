package de.tum.cit.aet.artemis.programming.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.util.Optional;
import java.util.concurrent.atomic.AtomicReference;

import org.junit.jupiter.api.Test;
import org.springframework.dao.DataAccessResourceFailureException;

import de.tum.cit.aet.artemis.course.domain.Course;
import de.tum.cit.aet.artemis.localvc.service.LocalVCRepositoryUri;
import de.tum.cit.aet.artemis.localvc.service.vcs.VersionControlService;
import de.tum.cit.aet.artemis.programming.domain.ProgrammingExercise;
import de.tum.cit.aet.artemis.programming.domain.ProgrammingExerciseBuildConfig;
import de.tum.cit.aet.artemis.programming.repository.ProgrammingExerciseBuildConfigRepository;
import de.tum.cit.aet.artemis.programming.test_repository.ProgrammingExerciseTestRepository;

class ProgrammingExerciseImportLocationTest {

    @Test
    void anInterruptedImportNeverPersistsTheSourceTestRepositoryAsADestinationOwner() {
        VersionControlService vcs = mock();
        ProgrammingExerciseTestRepository exercises = mock();
        ProgrammingExerciseBuildConfigRepository configs = mock();
        var service = new ProgrammingExerciseImportBasicService(Optional.of(vcs), null, null, null, exercises, null, null, null, null, null, null, null, null, configs, mock(),
                mock(), Optional.empty(), null, null);
        Course course = new Course();
        course.setShortName("new");
        var destination = new ProgrammingExercise();
        destination.setCourse(course);
        destination.setShortName("copy");
        destination.setTestRepositoryUri("https://old.example/git/SOURCE/source-tests.git");
        var target = new LocalVCRepositoryUri("https://current.example/git/NEWCOPY/newcopy-tests.git");
        when(vcs.getCloneRepositoryUri("NEWCOPY", "newcopy-tests")).thenReturn(target);
        AtomicReference<String> persistedAddress = new AtomicReference<>();
        when(exercises.save(destination)).thenAnswer(call -> {
            persistedAddress.set(destination.getTestRepositoryUri());
            return destination;
        });
        var failure = new DataAccessResourceFailureException("Configuration save interrupted");
        when(configs.saveForExercise(any(), any())).thenThrow(failure);

        assertThatThrownBy(() -> service.importProgrammingExerciseBasis(new ProgrammingExercise(), new ProgrammingExerciseBuildConfig(), destination, null)).isSameAs(failure);
        assertThat(persistedAddress).hasValue(target.toString());
    }
}
