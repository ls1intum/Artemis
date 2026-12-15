package de.tum.cit.aet.artemis.localci.service;

import static de.tum.cit.aet.artemis.core.config.Constants.PROFILE_LOCALCI;

import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Pattern;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Lazy;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Service;

import de.tum.cit.aet.artemis.buildagent.dto.BuildAgentInformation;
import de.tum.cit.aet.artemis.buildagent.dto.BuildAgentStatus;
import de.tum.cit.aet.artemis.core.dto.health.HealthMetricDTO;
import de.tum.cit.aet.artemis.core.service.connectors.ConnectorHealth;
import de.tum.cit.aet.artemis.core.service.connectors.HealthDetails;
import de.tum.cit.aet.artemis.localci.exception.LocalCIException;
import de.tum.cit.aet.artemis.localci.service.ci.ContinuousIntegrationService;
import de.tum.cit.aet.artemis.programming.domain.ProgrammingExercise;
import de.tum.cit.aet.artemis.programming.domain.ProgrammingExerciseBuildConfig;
import de.tum.cit.aet.artemis.programming.domain.ProgrammingExerciseParticipation;
import de.tum.cit.aet.artemis.programming.domain.VcsRepositoryUri;
import de.tum.cit.aet.artemis.programming.domain.build.BuildStatus;
import de.tum.cit.aet.artemis.programming.dto.BuildPhaseDTO;
import de.tum.cit.aet.artemis.programming.dto.BuildPlanPhasesDTO;
import de.tum.cit.aet.artemis.programming.repository.ProgrammingExerciseBuildConfigRepository;

/**
 * Implementation of ContinuousIntegrationService for local CI. Contains methods for communication with the local CI system.
 * Note: Because the ContinuousIntegrationSystem was designed with Jenkins integration in mind, some methods here are not
 * needed and thus contain an empty implementation.
 */
@Lazy
@Service
@Profile(PROFILE_LOCALCI)
public class LocalCIService implements ContinuousIntegrationService {

    private static final Logger log = LoggerFactory.getLogger(LocalCIService.class);

    /** Everything a build plan name may not contain. Compiled once rather than on every call to {@code String#replaceAll}. */
    private static final Pattern NON_PLAN_NAME_CHARACTER = Pattern.compile("[^A-Z0-9]");

    private final BuildPhasesTemplateService buildPhasesTemplateService;

    private final DistributedDataAccessService distributedDataAccessService;

    private final ProgrammingExerciseBuildConfigRepository programmingExerciseBuildConfigRepository;

    public LocalCIService(BuildPhasesTemplateService buildPhasesTemplateService, DistributedDataAccessService distributedDataAccessService,
            ProgrammingExerciseBuildConfigRepository programmingExerciseBuildConfigRepository) {
        this.buildPhasesTemplateService = buildPhasesTemplateService;
        this.distributedDataAccessService = distributedDataAccessService;
        this.programmingExerciseBuildConfigRepository = programmingExerciseBuildConfigRepository;
    }

    @Override
    public void createBuildPlanForExercise(ProgrammingExercise programmingExercise, String planKey, VcsRepositoryUri repositoryUri, VcsRepositoryUri testRepositoryUri,
            VcsRepositoryUri solutionRepositoryUri) {
        // Not implemented for local CI. no build plans must be created, because all the information for building
        // a submission and running tests is contained in the participation.
    }

    /**
     * Fetches the default build plan configuration for the given localci exercise
     *
     * @param exercise for which the build plans should be recreated
     */
    @Override
    public void recreateBuildPlansForExercise(ProgrammingExercise exercise) {
        if (exercise == null) {
            return;
        }
        log.debug("Recreating build plans for exercise {}", exercise.getTitle());
        ProgrammingExerciseBuildConfig buildConfig = programmingExerciseBuildConfigRepository.getProgrammingExerciseBuildConfigElseThrow(exercise.getId());
        List<BuildPhaseDTO> phases = buildPhasesTemplateService.getDefaultBuildPlanPhasesFor(exercise, buildConfig);
        String image = buildPhasesTemplateService.getDefaultDockerImageFor(exercise);
        buildConfig.setBuildScript(null);
        buildConfig.setBuildPlanConfiguration(new BuildPlanPhasesDTO(phases, image).toBuildPlanConfiguration());
        // recreating the build plans for the exercise means we need to store the updated build config in the database
        programmingExerciseBuildConfigRepository.save(buildConfig);
    }

    @Override
    public void configureBuildPlan(ProgrammingExerciseParticipation participation) {
        // Empty implementation. Not needed for local CI.
    }

    @Override
    public void createProjectForExercise(ProgrammingExercise programmingExercise) {
        // Not needed for local CI. Build plans are grouped into projects automatically.
    }

    @Override
    public void deleteBuildPlan(String projectKey, String buildPlanId) {
        // Not implemented for local CI. No build plans exist and thus no build plans can be deleted.
    }

    /**
     * Delete project with given identifier.
     *
     * @param projectKey unique identifier for the project on CI system
     */
    @Override
    public void deleteProject(String projectKey) {
        // Not implemented for local CI. No build plans exist and thus no projects exist that contain build plans.
    }

    /**
     * Get the current status of the build for the given participation, i.e. INACTIVE, QUEUED, or BUILDING.
     *
     * @param participation participation for which to get status
     * @return build status
     */
    @Override
    public BuildStatus getBuildStatus(ProgrammingExerciseParticipation participation) {
        if (!distributedDataAccessService.getQueuedJobsForParticipation(participation.getId()).isEmpty()) {
            return BuildStatus.QUEUED;
        }
        else if (!distributedDataAccessService.getProcessingJobsForParticipation(participation.getId()).isEmpty()) {
            return BuildStatus.BUILDING;
        }
        else {
            return BuildStatus.INACTIVE;
        }
    }

    @Override
    public String copyBuildPlan(ProgrammingExercise sourceExercise, String sourcePlanName, ProgrammingExercise targetExercise, String targetProjectName, String targetPlanName,
            boolean targetProjectExists) {
        // No build plans exist for local CI. Only return a plan name.
        final String cleanPlanName = getCleanPlanName(targetPlanName);
        return targetExercise.getProjectKey() + "-" + cleanPlanName;
    }

    @Override
    public void enablePlan(String projectKey, String planKey) throws LocalCIException {
        // Not implemented for local CI. No plans exist that must be enabled.
    }

    @Override
    public void updatePlanRepository(String buildProjectKey, String buildPlanKey, String ciRepoName, String repoProjectKey, String newRepoUri, String existingRepoUri,
            String newBranch) throws LocalCIException {
        // Not implemented for local CI. No build plans exist.
        // When a student pushes to a repository, a build is triggered using the information contained in the participation which includes the relevant repository.
    }

    /**
     * Extract the plan key from the requestBody.
     *
     * @param requestBody The request Body received from the CI-Server.
     * @return the plan key or null if it can't be found.
     * @throws LocalCIException is thrown on casting errors.
     */
    @Override
    public String getPlanKey(Object requestBody) throws LocalCIException {
        // This method is called in the processNewProgrammingExerciseResult method of the ResultResource.
        // It is thus never called for local CI as the local CI results directly go to the method processNewProgrammingExerciseResult in the ProgrammingExerciseGradingService.
        return null;
    }

    @Override
    public ConnectorHealth health() {
        // Return a simplified view of build agents for health check
        // This excludes sensitive/large data like build scripts, repository URIs, SSH keys
        var agents = distributedDataAccessService.getBuildAgentInformation();
        var buildAgentsSummary = agents.stream().map(agent -> {
            var buildAgent = agent.buildAgent();
            var name = buildAgent.name() != null ? buildAgent.name() : "Unknown";
            var displayName = buildAgent.displayName() != null ? buildAgent.displayName() : name;
            var memberAddress = buildAgent.memberAddress() != null ? buildAgent.memberAddress() : "";
            var status = agent.status() != null ? agent.status().name() : "UNKNOWN";
            var runningJobs = agent.runningBuildJobs().stream().map(job -> job.name() != null ? job.name() : job.id()).map(String::valueOf).toList();
            return Map.of("name", name, "displayName", displayName, "memberAddress", memberAddress, "status", status, "maxJobs", agent.maxNumberOfConcurrentBuildJobs(),
                    "currentJobs", agent.numberOfCurrentBuildJobs(), "runningJobs", runningJobs);
        }).toList();
        // Only agents that take new jobs are available. A paused agent is connected, but it does not help the queue. It still finishes the jobs that it has started, so these
        // count as running, while only the available agents add to the capacity.
        var availableAgents = agents.stream().filter(agent -> agent.status() == BuildAgentStatus.ACTIVE || agent.status() == BuildAgentStatus.IDLE).toList();
        int runningJobs = agents.stream().mapToInt(BuildAgentInformation::numberOfCurrentBuildJobs).sum();
        int jobCapacity = availableAgents.stream().mapToInt(BuildAgentInformation::maxNumberOfConcurrentBuildJobs).sum();
        var metrics = List.of(HealthMetricDTO.count("buildAgents", availableAgents.size(), buildAgentsSummary.size()), HealthMetricDTO.count("buildJobs", runningJobs, jobCapacity),
                HealthMetricDTO.count("queuedJobs", distributedDataAccessService.getQueuedJobsSize()));
        return new ConnectorHealth(true, Map.of("buildAgents", buildAgentsSummary, HealthDetails.PRODUCT, "Artemis Local CI", HealthDetails.METRICS, metrics));
    }

    @Override
    public String checkIfProjectExists(String projectKey, String projectName) {
        // For local CI, no projects exist. Therefore, we always return null.
        return null;
    }

    /**
     * Check if the given build plan is valid and accessible on the local CI system.
     *
     * @param buildPlanId unique identifier for build plan on CI system
     * @return true if the build plan exists.
     */
    @Override
    public boolean checkIfBuildPlanExists(String projectKey, String buildPlanId) {
        // TODO: we should check that the build script in the programming exercises exists, otherwise builds will fail
        // For local CI, no build plans exist. This method is always used in a context where build plans should exist and an error is thrown if they don't.
        // It is safe here to always return true.
        return true;
    }

    private String getCleanPlanName(String name) {
        return NON_PLAN_NAME_CHARACTER.matcher(name.toUpperCase(Locale.ROOT)).replaceAll("");
    }
}
