package de.tum.cit.aet.artemis.programming.domain;

import java.net.URI;
import java.net.URISyntaxException;

import org.jspecify.annotations.NonNull;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import de.tum.cit.aet.artemis.exercise.domain.participation.ParticipationInterface;
import de.tum.cit.aet.artemis.localvc.exception.LocalVCInternalException;
import de.tum.cit.aet.artemis.localvc.service.LocalVCRepositoryUri;

public interface ProgrammingExerciseParticipation extends ParticipationInterface {

    Logger log = LoggerFactory.getLogger(ProgrammingExerciseParticipation.class);

    String getRepositoryUri();

    void setRepositoryUri(String repositoryUri);

    /**
     * Stores the canonical URI representation for each programming participation kind.
     *
     * @param repositoryUri repository location to store
     */
    default void setRepositoryUri(@NonNull LocalVCRepositoryUri repositoryUri) {
        setRepositoryUri(repositoryUri.getURI().toString());
    }

    String getBuildPlanId();

    void setBuildPlanId(String buildPlanId);

    @Nullable
    ProgrammingExercise getProgrammingExercise();

    /**
     * Resolves the exercise for operations that require a fully loaded programming participation.
     *
     * @return the programming exercise
     * @throws IllegalStateException if the participation has no programming exercise
     */
    default ProgrammingExercise getProgrammingExerciseElseThrow() {
        ProgrammingExercise exercise = getProgrammingExercise();
        if (exercise == null) {
            throw new IllegalStateException("The programming exercise of the participation cannot be resolved");
        }
        return exercise;
    }

    void setProgrammingExercise(ProgrammingExercise programmingExercise);

    /**
     * @return a user independent url without the username
     */
    @Nullable
    default String getUserIndependentRepositoryUri() {
        return userIndependentRepositoryUri(getRepositoryUri());
    }

    /**
     * Removes the user name from a repository uri.
     *
     * @param repositoryUri the stored repository uri
     * @return the uri without the user name, or null if there is no valid uri
     */
    @Nullable
    static String userIndependentRepositoryUri(@Nullable String repositoryUri) {
        if (repositoryUri == null) {
            return null;
        }
        try {
            URI repoUri = new URI(repositoryUri);
            // Note: the following line reconstructs the URL without using the authority, it removes ’username@' before the host
            return new URI(repoUri.getScheme(), null, repoUri.getHost(), repoUri.getPort(), repoUri.getPath(), null, null).toString();
        }
        catch (URISyntaxException e) {
            log.debug("Cannot create user independent repository uri from {} due to malformed URL exception", repositoryUri, e);
            return null;
        }
    }

    /**
     * @return the repository uri of the programming exercise participation wrapped in an object
     */
    @Nullable
    default LocalVCRepositoryUri getVcsRepositoryUri() {
        return parseRepositoryUri(getRepositoryUri());
    }

    /**
     * @param repoUri the stored location of a repository, may be null
     * @return the location wrapped in an object, or null if there is none or it is malformed
     */
    @Nullable
    static LocalVCRepositoryUri parseRepositoryUri(@Nullable String repoUri) {
        if (repoUri == null) {
            return null;
        }

        try {
            return new LocalVCRepositoryUri(repoUri);
        }
        catch (LocalVCInternalException e) {
            log.warn("Cannot create URI for repositoryUri: {} due to the following error: {}", repoUri, e.getMessage());
        }
        return null;
    }
}
