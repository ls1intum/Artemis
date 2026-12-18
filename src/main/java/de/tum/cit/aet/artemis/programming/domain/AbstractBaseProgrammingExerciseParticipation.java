package de.tum.cit.aet.artemis.programming.domain;

import java.time.ZonedDateTime;

import jakarta.persistence.Column;
import jakarta.persistence.Convert;
import jakarta.persistence.MappedSuperclass;
import jakarta.validation.constraints.Size;

import org.jspecify.annotations.Nullable;

import com.fasterxml.jackson.annotation.JsonIgnore;
import com.fasterxml.jackson.annotation.JsonInclude;

import de.tum.cit.aet.artemis.exercise.domain.Exercise;
import de.tum.cit.aet.artemis.exercise.domain.participation.Participation;

@MappedSuperclass
@JsonInclude(JsonInclude.Include.NON_EMPTY)
public abstract class AbstractBaseProgrammingExerciseParticipation extends Participation implements ProgrammingExerciseParticipation {

    @Size(max = 255)
    @Column(name = "repository_url")
    private String repositoryUri;

    @Column(name = "build_plan_id")
    private String buildPlanId;

    /**
     * What the latest build of a template or solution repository downloaded although the Docker image does not contain it, null if it downloaded nothing or was not measured.
     * It is only written by {@code BuildDownloadWarningService}, with a query that does not touch the rest of the participation, and never by saving the entity, so that
     * a save of a participation that was loaded earlier cannot bring back an older value.
     */
    @Nullable
    @Convert(converter = BuildDownloadsWarningConverter.class)
    @Column(name = "build_downloads", length = 2000, updatable = false)
    private BuildDownloadsWarning buildDownloads;

    /** The date of the build that wrote {@link #buildDownloads}, which stays when the warning is removed. Only the update query of the warning compares and writes it. */
    @Nullable
    @Column(name = "build_downloads_build_date", updatable = false)
    private ZonedDateTime buildDownloadsBuildDate;

    @Override
    public String getRepositoryUri() {
        return repositoryUri;
    }

    @Override
    public void setRepositoryUri(String repositoryUri) {
        this.repositoryUri = repositoryUri;
    }

    @Nullable
    public BuildDownloadsWarning getBuildDownloads() {
        return buildDownloads;
    }

    public void setBuildDownloads(@Nullable BuildDownloadsWarning buildDownloads) {
        this.buildDownloads = buildDownloads;
    }

    @Override
    public String getBuildPlanId() {
        return buildPlanId;
    }

    @Override
    public void setBuildPlanId(String buildPlanId) {
        this.buildPlanId = buildPlanId;
    }

    @Override
    @JsonIgnore
    public Exercise getExercise() {
        return getProgrammingExercise();
    }

    @Override
    public void setExercise(Exercise exercise) {
        if (exercise == null) {
            setProgrammingExercise(null);
        }
        else if (exercise instanceof ProgrammingExercise) {
            setProgrammingExercise((ProgrammingExercise) exercise);
        }
    }

    @Override
    public void filterSensitiveInformation() {
        // nothing to filter here
    }

    @Override
    public String toString() {
        return getClass().getSimpleName() + "{" + "id=" + getId() + ", repositoryUri='" + getRepositoryUri() + "'" + ", buildPlanId='" + getBuildPlanId() + "}";
    }
}
