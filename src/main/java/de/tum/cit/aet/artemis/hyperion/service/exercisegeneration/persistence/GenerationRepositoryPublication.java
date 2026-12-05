package de.tum.cit.aet.artemis.hyperion.service.exercisegeneration.persistence;

import org.eclipse.jgit.api.errors.GitAPIException;

import de.tum.cit.aet.artemis.localvc.service.GitService;
import de.tum.cit.aet.artemis.localvc.service.LocalVCRepositoryUri;
import de.tum.cit.aet.artemis.localvc.service.WorkingCopyCommit;
import de.tum.cit.aet.artemis.programming.domain.Repository;
import de.tum.cit.aet.artemis.programming.repository.ProgrammingExerciseRepository;
import de.tum.cit.aet.artemis.programming.service.ProgrammingRepositoryDeadline;

/** Publishes generated commits and explicit reverts while their exercise is open for authoring. */
final class GenerationRepositoryPublication {

    private final GitService gitService;

    private final ProgrammingExerciseRepository exercises;

    GenerationRepositoryPublication(GitService gitService, ProgrammingExerciseRepository exercises) {
        this.gitService = gitService;
        this.exercises = exercises;
    }

    void checkCourseOpen(long exerciseId) {
        ProgrammingRepositoryDeadline.checkCourseOpen(exercises.findCourseEndForAuthoring(exerciseId));
    }

    void pushGeneratedCommit(long exerciseId, LocalVCRepositoryUri uri, Repository checkout, String branch, String expectedHead, String commit, Runnable beforeFirstDurableMutation)
            throws GitAPIException {
        checkCourseOpen(exerciseId);
        publish(exerciseId, uri, checkout, () -> {
            beforeFirstDurableMutation.run();
            gitService.pushCommitWithLease(checkout, commit, branch, expectedHead);
            return commit;
        });
    }

    void restoreHead(long exerciseId, LocalVCRepositoryUri uri, Repository checkout, String branch, String expectedHead, String restoredHead) throws GitAPIException {
        publish(exerciseId, uri, checkout, () -> {
            gitService.resetToCommitAndForcePush(checkout, restoredHead, expectedHead, branch);
            return restoredHead;
        });
    }

    private void publish(long exerciseId, LocalVCRepositoryUri uri, Repository checkout, WorkingCopyCommit.Commit push) throws GitAPIException {
        WorkingCopyCommit.pushWithPublicationGuard(gitService, checkout, refs -> exercises.publishAuthoringRefs(exerciseId, uri.getProjectKey(), uri.toString(), refs), push);
    }
}
