package de.tum.cit.aet.artemis.localvc;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.domain.Pageable;

import de.tum.cit.aet.artemis.localci.domain.BuildJob;
import de.tum.cit.aet.artemis.localvc.dto.ArchiveCandidateDTO;
import de.tum.cit.aet.artemis.localvc.dto.ArchiveOwnerDTO;
import de.tum.cit.aet.artemis.localvc.repository.RepositoryArchiveCursorRepository;
import de.tum.cit.aet.artemis.programming.domain.AuxiliaryRepository;
import de.tum.cit.aet.artemis.programming.domain.build.BuildStatus;
import de.tum.cit.aet.artemis.programming.repository.AuxiliaryRepositoryRepository;
import de.tum.cit.aet.artemis.programming.util.ProgrammingExerciseUtilService;
import de.tum.cit.aet.artemis.shared.base.AbstractSpringIntegrationLocalCILocalVCTest;

class RepositoryArchiveInventoryIntegrationTest extends AbstractSpringIntegrationLocalCILocalVCTest {

    @Autowired
    private RepositoryArchiveCursorRepository inventory;

    @Autowired
    private ProgrammingExerciseUtilService exercises;

    @Autowired
    private AuxiliaryRepositoryRepository auxiliaries;

    @Test
    void resolvesMultiplePersistedOwnersOfTheSameUriAndPagesByStableId() {
        var course = exercises.addCourseWithOneProgrammingExercise();
        var exercise = programmingExerciseRepository.findAllWithCategoriesByCourseId(course.getId()).getFirst();
        String uri = "http://localhost/git/" + exercise.getProjectKey() + "/archive-inventory-" + exercise.getId() + ".git";
        exercise.setTestRepositoryUri(uri);
        programmingExerciseRepository.save(exercise);
        var auxiliary = new AuxiliaryRepository();
        auxiliary.setName("library");
        auxiliary.setCheckoutDirectory("library");
        auxiliary.setExercise(exercise);
        auxiliary.setRepositoryUri(uri);
        auxiliaries.saveAndFlush(auxiliary);

        assertThat(inventory.findTests(exercise.getId() - 1, Pageable.ofSize(1))).containsExactly(new ArchiveCandidateDTO(exercise.getId(), uri));
        assertThat(inventory.findAuxiliaries(auxiliary.getId() - 1, Pageable.ofSize(1))).containsExactly(new ArchiveCandidateDTO(auxiliary.getId(), uri));
        assertThat(inventory.findOwners(List.of(uri), Pageable.ofSize(10))).hasSize(2).allSatisfy(owner -> {
            assertThat(owner.courseId()).isEqualTo(course.getId());
            assertThat(owner.projectKey()).isEqualTo(exercise.getProjectKey());
            assertThat(owner.participationId()).isNull();
            assertThat(owner.activeBuild()).isFalse();
        }).extracting(ArchiveOwnerDTO::uri).containsOnly(uri);
        String physicalName = uri.substring(uri.lastIndexOf('/') + 1);
        assertThat(inventory.findPhysicalRepositoryUris(List.of(physicalName), Pageable.ofSize(20))).contains(uri);
        auxiliary.setRepositoryUri("https://old.example/git/" + exercise.getProjectKey() + "/" + physicalName.replace("-", "%2D"));
        auxiliaries.saveAndFlush(auxiliary);
        assertThat(inventory.findPhysicalRepositoryUris(List.of("?" + exercise.getProjectKey().toLowerCase(java.util.Locale.ROOT)), Pageable.ofSize(20)))
                .contains(auxiliary.getRepositoryUri());
        auxiliary.setRepositoryUri(uri);
        auxiliaries.saveAndFlush(auxiliary);
        var job = new BuildJob();
        job.setExerciseId(exercise.getId());
        job.setCourseId(course.getId());
        for (var status : List.of(BuildStatus.QUEUED, BuildStatus.BUILDING, BuildStatus.SUCCESSFUL)) {
            job.setBuildStatus(status);
            job = buildJobRepository.saveAndFlush(job);
            assertThat(inventory.findOwners(List.of(uri), Pageable.ofSize(10))).extracting(ArchiveOwnerDTO::activeBuild).containsOnly(status != BuildStatus.SUCCESSFUL);
        }

        assertThat(inventory.findAttemptTimes(-1, -1).complete()).isFalse();
        assertThat(inventory.findExamTimes(-1, false).complete()).isTrue();
    }
}
