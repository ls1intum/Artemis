package de.tum.cit.aet.artemis.localci.service;

import static de.tum.cit.aet.artemis.core.config.Constants.PROFILE_LOCALCI;

import java.time.Duration;
import java.time.Instant;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.PriorityQueue;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;
import java.util.function.Function;
import java.util.stream.Collectors;

import jakarta.annotation.PostConstruct;

import org.apache.commons.lang3.StringUtils;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Lazy;
import org.springframework.context.annotation.Profile;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Slice;
import org.springframework.data.domain.SliceImpl;
import org.springframework.data.domain.Sort;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

import de.tum.cit.aet.artemis.buildagent.dto.BuildAgentDTO;
import de.tum.cit.aet.artemis.buildagent.dto.BuildAgentInformation;
import de.tum.cit.aet.artemis.buildagent.dto.BuildAgentStatus;
import de.tum.cit.aet.artemis.buildagent.dto.BuildJobQueueItem;
import de.tum.cit.aet.artemis.buildagent.dto.DockerImageBuild;
import de.tum.cit.aet.artemis.buildagent.dto.FinishedBuildJobDTO;
import de.tum.cit.aet.artemis.core.dto.SortingOrder;
import de.tum.cit.aet.artemis.core.dto.pageablesearch.FinishedBuildJobPageableSearchDTO;
import de.tum.cit.aet.artemis.core.exception.BadRequestAlertException;
import de.tum.cit.aet.artemis.core.service.ProfileService;
import de.tum.cit.aet.artemis.core.service.distributed.api.map.listener.MapEntryAddedEvent;
import de.tum.cit.aet.artemis.core.service.distributed.api.map.listener.MapEntryListener;
import de.tum.cit.aet.artemis.core.service.distributed.api.map.listener.MapEntryRemovedEvent;
import de.tum.cit.aet.artemis.core.service.distributed.api.map.listener.MapEntryUpdatedEvent;
import de.tum.cit.aet.artemis.core.util.TimeLogUtil;
import de.tum.cit.aet.artemis.localci.repository.BuildJobRepository;
import de.tum.cit.aet.artemis.localci.repository.BuildJobRepository.FinishedJobRow;
import de.tum.cit.aet.artemis.localci.repository.BuildJobRepository.GradleBuildTime;
import de.tum.cit.aet.artemis.localci.repository.BuildJobRepository.GradleImageDemand;
import de.tum.cit.aet.artemis.programming.domain.build.BuildStatus;

/**
 * Includes methods for managing and retrieving the shared build job queue and build agent information. Also contains methods for cancelling build jobs.
 */
@Lazy
@Service
@Profile(PROFILE_LOCALCI)
public class SharedQueueManagementService {

    private static final Logger log = LoggerFactory.getLogger(SharedQueueManagementService.class);

    /**
     * The properties of a build job the finished build jobs can be sorted by.
     */
    private static final Set<String> SORTABLE_FINISHED_BUILD_JOB_PROPERTIES = Set.of("id", "buildJobId", "name", "participationId", "exerciseId", "courseId", "buildAgentAddress",
            "buildSubmissionDate", "buildStartDate", "buildCompletionDate", "repositoryType", "repositoryName", "commitHash", "retryCount", "priority", "triggeredByPushTo",
            "buildStatus");

    private static final int INDEXED_IMAGE_LIMIT = 1024;

    private final BuildJobRepository buildJobRepository;

    private final DistributedDataAccessService distributedDataAccessService;

    private final ProfileService profileService;

    private final Optional<LocalCIQueueWebsocketService> localCIQueueWebsocketService;

    @Value("${artemis.continuous-integration.gradle-prewarm.image:}")
    private List<String> prewarmImages = List.of();

    private final Map<String, GradlePoolSnapshot> gradlePools = new ConcurrentHashMap<>();

    private int buildAgentsCapacity;

    private int runningBuildJobCount;

    public SharedQueueManagementService(BuildJobRepository buildJobRepository, ProfileService profileService, DistributedDataAccessService distributedDataAccessService,
            Optional<LocalCIQueueWebsocketService> localCIQueueWebsocketService) {
        this.buildJobRepository = buildJobRepository;
        this.profileService = profileService;
        this.distributedDataAccessService = distributedDataAccessService;
        this.localCIQueueWebsocketService = localCIQueueWebsocketService;
    }

    /**
     * Initialize relevant data from the distributed store
     * EventListener cannot be used here, as the bean is lazy
     * <a href="https://docs.spring.io/spring-framework/reference/core/beans/context-introduction.html#context-functionality-events-annotation">Spring Docs</a>
     */
    @PostConstruct
    public void init() {
        this.distributedDataAccessService.getDistributedBuildAgentInformation().addEntryListener(new BuildAgentListener());
        this.updateBuildAgentCapacity();

        if (!prewarmImages.isEmpty()) {
            distributedDataAccessService.getGradleImageRankingTopic().addMessageListener(message -> {
                var snapshot = GradlePoolSnapshot.parse(message, Instant.now());
                if (snapshot != null) {
                    gradlePools.put(snapshot.agent(), snapshot);
                }
            });
        }

        // Register a listener for client (build agent) disconnections.
        // When a build agent disconnects, we remove its entry from the map which triggers
        // the MapEntryRemovedEvent and subsequently the orphan job handling.
        var listenerId = this.distributedDataAccessService.addClientDisconnectionListener(this::handleClientDisconnection);
        if (listenerId != null) {
            log.info("Registered client disconnection listener for build agent cleanup");
        }
    }

    /**
     * Handles the disconnection of a client (build agent) from the cluster.
     * Removes the build agent's entry from the distributed map, which triggers
     * the MapEntryRemovedEvent and the orphan job handling.
     *
     * @param clientIdentifier the identifier of the disconnected client, as reported by the distributed data provider
     */
    // package-private so the cleanup logic can be verified directly
    void handleClientDisconnection(String clientIdentifier) {
        if (StringUtils.isBlank(clientIdentifier)) {
            log.warn("Build agent client disconnected with blank name. Skipping map removal.");
            return;
        }
        var registrations = distributedDataAccessService.getDistributedBuildAgentInformation();
        for (var entry : registrations.entrySet()) {
            if (entry.getValue().buildAgent() != null && clientIdentifier.equals(entry.getValue().buildAgent().memberAddress())) {
                distributedDataAccessService.removeBuildAgentRegistration(entry.getKey(), clientIdentifier, true);
            }
        }
    }

    /** Only the scheduling core ranks demand across the fleet. A missed update expires on the agents and never delays a job. */
    @Scheduled(fixedRate = 300, initialDelay = 30, timeUnit = TimeUnit.SECONDS)
    public void publishGradleImageRanking() {
        if (prewarmImages.isEmpty() || !profileService.isSchedulingActive()) {
            return;
        }
        var now = ZonedDateTime.now();
        var ranking = buildJobRepository.findPopularGradleImages(now.minusHours(24), now.minusMinutes(5), prewarmImages, PageRequest.ofSize(3));
        var activeImages = ranking.stream().filter(image -> image.recentBuilds() > 0).map(GradleImageDemand::image).toList();
        var agents = distributedDataAccessService.getBuildAgentInformationMap();
        var times = activeImages.isEmpty() || agents.size() < 2 ? List.<GradleBuildTime>of() : buildJobRepository.findGradleBuildTimes(now.minusHours(1), activeImages);
        gradlePools.values().removeIf(pool -> !pool.expires().isAfter(now.toInstant()));
        distributedDataAccessService.getGradleImageRankingTopic().publish(gradlePlan(ranking, agents, times, Map.copyOf(gradlePools)));
    }

    // The first three fields remain readable by older agents. Each optional assignment names an image index and a base64url agent name.
    static String gradlePlan(List<GradleImageDemand> ranking, Map<String, BuildAgentInformation> agents, List<GradleBuildTime> times, Map<String, GradlePoolSnapshot> pools) {
        var durations = times.stream().collect(Collectors.groupingBy(GradleBuildTime::image, Collectors.toMap(GradleBuildTime::memberAddress, GradleBuildTime::averageNanos)));
        var images = new String[] { "", "", "" };
        var remaining = new long[ranking.size()];
        for (int i = 0; i < ranking.size(); i++) {
            images[i] = ranking.get(i).image();
            // One spare for each ten seconds of average demand over the last five minutes.
            remaining[i] = Math.ceilDiv(ranking.get(i).recentBuilds(), 30L);
        }
        var plan = new StringBuilder(String.join(",", images)).append(",v1");
        var available = new ArrayList<GradleCandidate>();
        agents.forEach((name, info) -> {
            String encoded = GradlePoolSnapshot.encodedName(name);
            var pool = pools.get(encoded);
            if (pool != null && (info.status() == BuildAgentStatus.IDLE || info.status() == BuildAgentStatus.ACTIVE)
                    && (info.buildAgentDetails() == null || "Docker".equalsIgnoreCase(info.buildAgentDetails().buildRunner()))) {
                available.add(
                        new GradleCandidate(encoded, info.buildAgent().memberAddress(), pool, Math.min(pool.capacity(), info.maxNumberOfConcurrentBuildJobs()), new ArrayList<>()));
            }
        });

        // Cover active images before assigning extra copies. Look ahead only for the first copy of each of the top three.
        boolean first = true;
        while (Arrays.stream(remaining).anyMatch(count -> count > 0)) {
            for (int i = 0; i < remaining.length; i++) {
                if (remaining[i] == 0) {
                    continue;
                }
                String image = images[i];
                var byAgent = durations.getOrDefault(image, Map.of());
                var later = new ArrayList<String>(2);
                for (int j = i + 1; first && j < remaining.length; j++) {
                    if (remaining[j] > 0) {
                        later.add(images[j]);
                    }
                }
                var best = available.stream().filter(agent -> agent.accepts(image))
                        .min(Comparator.comparingInt((GradleCandidate agent) -> remainingCoverage(agent, available, later)).reversed()
                                .thenComparing(agent -> !agent.hasUnusedSpare(image)).thenComparingInt(agent -> agent.assigned().size())
                                .thenComparingDouble(agent -> byAgent.getOrDefault(agent.member(), Double.MAX_VALUE)).thenComparing(GradleCandidate::name))
                        .orElse(null);
                if (best == null) {
                    remaining[i] = 0;
                    continue;
                }
                plan.append(' ').append(i).append(':').append(best.name());
                best.assigned().add(image);
                remaining[i]--;
            }
            first = false;
        }
        return plan.toString();
    }

    private record GradleCandidate(String name, String member, GradlePoolSnapshot pool, int capacity, List<String> assigned) {

        boolean accepts(String image) {
            return assigned.size() < capacity && pool.images().contains(image);
        }

        boolean hasUnusedSpare(String image) {
            return pool.readyCopies(image) > Collections.frequency(assigned, image);
        }
    }

    // At most two images remain from the top three. Both fit exactly when both are supported and their combined set of eligible slots has at least two entries.
    private static int remainingCoverage(GradleCandidate selected, List<GradleCandidate> agents, List<String> later) {
        if (later.isEmpty()) {
            return 0;
        }
        var supported = new HashSet<String>();
        int slots = 0;
        for (var agent : agents) {
            int free = agent.capacity() - agent.assigned().size() - (agent.equals(selected) ? 1 : 0);
            if (free > 0 && !Collections.disjoint(agent.pool().images(), later)) {
                slots += free;
                later.stream().filter(agent.pool().images()::contains).forEach(supported::add);
            }
        }
        return Math.min(slots, supported.size());
    }

    /**
     * Pushes the last build dates for all docker images to the distributed map dockerImageCleanupInfo, only executed on the main node (with active scheduling)
     * This method is scheduled to run every 5 minutes with an initial delay of 30 seconds. Both can be changed with
     * {@code artemis.continuous-integration.image-cleanup.info-push-interval-seconds} and
     * {@code artemis.continuous-integration.image-cleanup.info-push-delay-seconds}.
     */
    @Scheduled(fixedRateString = "${artemis.continuous-integration.image-cleanup.info-push-interval-seconds:300}", initialDelayString = "${artemis.continuous-integration.image-cleanup.info-push-delay-seconds:30}", timeUnit = TimeUnit.SECONDS)
    public void pushDockerImageCleanupInfo() {
        if (profileService.isSchedulingActive()) {
            var startDate = System.currentTimeMillis();
            distributedDataAccessService.getDistributedDockerImageCleanupInfo().clear();
            Set<DockerImageBuild> lastBuildDatesForDockerImages = findLastBuildDatesForDockerImages();
            for (DockerImageBuild dockerImageBuild : lastBuildDatesForDockerImages) {
                // Distributed maps do not allow null keys or values, so skip entries with null values
                if (dockerImageBuild.dockerImage() != null && dockerImageBuild.lastBuildCompletionDate() != null) {
                    distributedDataAccessService.getDistributedDockerImageCleanupInfo().put(dockerImageBuild.dockerImage(), dockerImageBuild.lastBuildCompletionDate());
                }
            }
            log.debug("pushDockerImageCleanupInfo took {}ms", System.currentTimeMillis() - startDate);
        }
    }

    /**
     * Finds the last build start date of every named docker image by probing the image index once per image, so the cost depends on the number of images rather than
     * on the number of build jobs. More images than {@link #INDEXED_IMAGE_LIMIT} fall back to one grouped query, which reads every build job.
     * Build jobs without an image are left out, because nothing could be cleaned up for them.
     *
     * @return the last build start date per image, which is null for an image whose build jobs never started
     */
    Set<DockerImageBuild> findLastBuildDatesForDockerImages() {
        Set<DockerImageBuild> lastBuildDates = new HashSet<>();
        String dockerImage = buildJobRepository.findFirstDockerImage();
        while (dockerImage != null) {
            if (lastBuildDates.size() == INDEXED_IMAGE_LIMIT) {
                return buildJobRepository.findAllLastBuildDatesForDockerImages();
            }
            lastBuildDates.add(new DockerImageBuild(dockerImage, buildJobRepository.findLastBuildStartDate(dockerImage)));
            dockerImage = buildJobRepository.findNextDockerImage(dockerImage);
        }
        return lastBuildDates;
    }

    public void pauseBuildAgent(String agent) {
        distributedDataAccessService.getPauseBuildAgentTopic().publish(agent);
    }

    public void pauseAllBuildAgents() {
        distributedDataAccessService.getBuildAgentInformation().forEach(agent -> pauseBuildAgent(agent.buildAgent().name()));
    }

    public void resumeBuildAgent(String agent) {
        distributedDataAccessService.getResumeBuildAgentTopic().publish(agent);
    }

    public void resumeAllBuildAgents() {
        distributedDataAccessService.getBuildAgentInformation().forEach(agent -> resumeBuildAgent(agent.buildAgent().name()));
    }

    /**
     * Cancel a build job by removing it from the queue or stopping the build process.
     *
     * @param buildJobId id of the build job to cancel
     */
    public void cancelBuildJob(String buildJobId) {
        // Remove build job if it is queued
        List<BuildJobQueueItem> queuedJobs = distributedDataAccessService.getQueuedJobs();
        if (queuedJobs.stream().anyMatch(job -> Objects.equals(job.id(), buildJobId))) {
            List<BuildJobQueueItem> toRemove = new ArrayList<>();
            for (BuildJobQueueItem job : queuedJobs) {
                if (Objects.equals(job.id(), buildJobId)) {
                    toRemove.add(job);
                }
            }
            distributedDataAccessService.getDistributedBuildJobQueue().removeAll(toRemove);
            updateCancelledQueuedBuildJobsStatus(toRemove);
        }
        else {
            // Cancel build job if it is currently being processed
            BuildJobQueueItem buildJob = distributedDataAccessService.getDistributedProcessingJobs().remove(buildJobId);
            if (buildJob != null) {
                triggerBuildJobCancellation(buildJobId);
            }
        }
    }

    /**
     * Cancel a build job of the given course by removing it from the queue or stopping the build process.
     * <p>
     * The course is compared with the job that is actually cancelled, not with an earlier look at the queue: a job that is handed over from the queue to an agent is in neither
     * of them for a moment, and a job of another course is never cancelled here.
     *
     * @param buildJobId id of the build job to cancel
     * @param courseId   id of the course the job has to belong to
     */
    public void cancelBuildJobOfCourse(String buildJobId, long courseId) {
        List<BuildJobQueueItem> toRemove = distributedDataAccessService.getQueuedJobs().stream().filter(job -> Objects.equals(job.id(), buildJobId) && job.courseId() == courseId)
                .toList();
        if (!toRemove.isEmpty()) {
            distributedDataAccessService.getDistributedBuildJobQueue().removeAll(toRemove);
            // A job that an agent took from the queue before its removal is in the processing jobs now. It is stopped below and finishes through the agent, so its status is
            // not changed here.
            List<BuildJobQueueItem> removed = toRemove.stream().filter(job -> distributedDataAccessService.getDistributedProcessingJobs().get(job.id()) == null).toList();
            if (!removed.isEmpty()) {
                updateCancelledQueuedBuildJobsStatus(removed);
            }
        }
        // An agent may have taken the job from the queue between the look at the queue and its removal, so the processing jobs are checked after the removal as well.
        // The id of a job always belongs to the same course, so the job that is removed here is the one that has been compared
        BuildJobQueueItem processingJob = distributedDataAccessService.getDistributedProcessingJobs().get(buildJobId);
        if (processingJob != null && processingJob.courseId() == courseId && distributedDataAccessService.getDistributedProcessingJobs().remove(buildJobId) != null) {
            triggerBuildJobCancellation(buildJobId);
        }
    }

    private void updateCancelledQueuedBuildJobsStatus(List<BuildJobQueueItem> queuedJobs) {
        for (BuildJobQueueItem queuedJob : queuedJobs) {
            buildJobRepository.updateBuildJobStatus(queuedJob.id(), BuildStatus.CANCELLED);
            // Send WebSocket notification for the cancelled job (only on scheduling node)
            localCIQueueWebsocketService.ifPresent(websocketService -> buildJobRepository.findByBuildJobId(queuedJob.id()).ifPresent(buildJob -> {
                FinishedBuildJobDTO finishedBuildJobDTO = FinishedBuildJobMapper.of(buildJob);
                websocketService.sendFinishedBuildJobOverWebsocket(finishedBuildJobDTO);
            }));
        }
    }

    /**
     * Trigger the cancellation of the build job for the given buildJobId.
     * The listener for the canceledBuildJobsTopic will then cancel the build job.
     *
     * @param buildJobId The id of the build job that should be cancelled.
     */
    private void triggerBuildJobCancellation(String buildJobId) {
        // Publish a message to the topic indicating that the specific build job should be canceled
        distributedDataAccessService.getCanceledBuildJobsTopic().publish(buildJobId);
    }

    /**
     * Cancel all queued build jobs.
     */
    public void cancelAllQueuedBuildJobs() {
        log.debug("Cancelling all queued build jobs");
        List<BuildJobQueueItem> queuedJobs = distributedDataAccessService.getQueuedJobs();
        distributedDataAccessService.getDistributedBuildJobQueue().clear();
        updateCancelledQueuedBuildJobsStatus(queuedJobs);
    }

    /**
     * Cancel all running build jobs.
     */
    public void cancelAllRunningBuildJobs() {
        List<BuildJobQueueItem> runningJobs = distributedDataAccessService.getProcessingJobs();
        for (BuildJobQueueItem buildJob : runningJobs) {
            cancelBuildJob(buildJob.id());
        }
    }

    /**
     * Cancel all running build jobs for an agent.
     *
     * @param agentName name of the agent
     */
    public void cancelAllRunningBuildJobsForAgent(String agentName) {
        distributedDataAccessService.getProcessingJobs().stream().filter(job -> Objects.equals(job.buildAgent().name(), agentName)).forEach(job -> cancelBuildJob(job.id()));
    }

    /**
     * Cancel all queued build jobs for a course.
     *
     * @param courseId id of the course
     */
    public void cancelAllQueuedBuildJobsForCourse(long courseId) {
        List<BuildJobQueueItem> queuedJobs = distributedDataAccessService.getQueuedJobs();
        List<BuildJobQueueItem> toRemove = new ArrayList<>();
        for (BuildJobQueueItem job : queuedJobs) {
            if (job.courseId() == courseId) {
                toRemove.add(job);
            }
        }
        distributedDataAccessService.getDistributedBuildJobQueue().removeAll(toRemove);
        updateCancelledQueuedBuildJobsStatus(toRemove);
    }

    /**
     * Cancel all running build jobs for a course.
     *
     * @param courseId id of the course
     */
    public void cancelAllRunningBuildJobsForCourse(long courseId) {
        List<BuildJobQueueItem> runningJobs = distributedDataAccessService.getProcessingJobs();
        for (BuildJobQueueItem buildJob : runningJobs) {
            if (buildJob.courseId() == courseId) {
                cancelBuildJob(buildJob.id());
            }
        }
    }

    /**
     * Remove all queued build jobs for a participation from the shared build job queue.
     *
     * @param participationId id of the participation
     */
    public void cancelAllJobsForParticipation(long participationId) {
        List<BuildJobQueueItem> toRemove = new ArrayList<>();
        List<BuildJobQueueItem> queuedJobs = distributedDataAccessService.getQueuedJobs();
        for (BuildJobQueueItem queuedJob : queuedJobs) {
            if (queuedJob.participationId() == participationId) {
                toRemove.add(queuedJob);
            }
        }
        distributedDataAccessService.getDistributedBuildJobQueue().removeAll(toRemove);
        updateCancelledQueuedBuildJobsStatus(toRemove);

        List<BuildJobQueueItem> runningJobs = distributedDataAccessService.getProcessingJobs();
        for (BuildJobQueueItem runningJob : runningJobs) {
            if (runningJob.participationId() == participationId) {
                cancelBuildJob(runningJob.id());
            }
        }
    }

    /**
     * Cancel all queued and running build jobs of an exercise, i.e. of its template, solution and student participations.
     * <p>
     * Used when the exercise is deleted: a job that is still waiting is removed from the queue, a running one is cancelled on its build agent.
     * A job that has already finished and whose result is waiting to be processed is not affected, so the result processing has to drop such a result itself.
     *
     * @param exerciseId id of the exercise
     */
    public void cancelAllJobsForExercise(long exerciseId) {
        List<BuildJobQueueItem> toRemove = distributedDataAccessService.getQueuedJobs().stream().filter(queuedJob -> queuedJob.exerciseId() == exerciseId).toList();
        distributedDataAccessService.getDistributedBuildJobQueue().removeAll(toRemove);
        updateCancelledQueuedBuildJobsStatus(toRemove);

        distributedDataAccessService.getProcessingJobs().stream().filter(runningJob -> runningJob.exerciseId() == exerciseId)
                .forEach(runningJob -> cancelBuildJob(runningJob.id()));
    }

    /**
     * Clear all build related data from the distributed data structures.
     * This method should only be called by an admin user.
     */
    public void clearDistributedData() {
        distributedDataAccessService.getDistributedBuildJobQueue().clear();
        distributedDataAccessService.getDistributedProcessingJobs().clear();
        distributedDataAccessService.getDistributedDockerImageCleanupInfo().clear();
        distributedDataAccessService.getDistributedBuildResultQueue().clear();
        distributedDataAccessService.getDistributedDeferredBuildResultQueue().clear();
        distributedDataAccessService.getDistributedBuildAgentInformation().clear();
    }

    /**
     * Get all finished build jobs that match the search criteria.
     *
     * @param search   the search criteria
     * @param courseId the id of the course
     * @return the page of build jobs
     */
    public Slice<FinishedBuildJobDTO> getFilteredFinishedBuildJobs(FinishedBuildJobPageableSearchDTO search, Long courseId) {
        Duration buildDurationLower = search.buildDurationLower() == null ? null : Duration.ofSeconds(search.buildDurationLower());
        Duration buildDurationUpper = search.buildDurationUpper() == null ? null : Duration.ofSeconds(search.buildDurationUpper());

        if (search.pageable() == null) {
            throw new BadRequestAlertException("The paging and sorting parameters are missing", "BuildJob", "invalidSortedColumn");
        }
        String sortedColumn = search.pageable().getSortedColumn();
        // The address of the build agent is only shown in the administration, so a course cannot sort by it
        boolean allowed = sortedColumn != null && SORTABLE_FINISHED_BUILD_JOB_PROPERTIES.contains(sortedColumn) && !(courseId != null && "buildAgentAddress".equals(sortedColumn));
        if (!allowed) {
            throw new BadRequestAlertException("Finished build jobs cannot be sorted by this column", "BuildJob", "invalidSortedColumn");
        }
        var sortOptions = Sort.by(sortedColumn);
        sortOptions = search.pageable().getSortingOrder() == SortingOrder.ASCENDING ? sortOptions.ascending() : sortOptions.descending();
        var pageRequest = PageRequest.of(search.pageable().getPage() - 1, search.pageable().getPageSize(), sortOptions);
        long start = System.nanoTime();
        // Absent filters contribute no SQL, so the previous special case for "all filters null" is no longer needed.
        Slice<Long> buildJobIdsSlice = buildJobRepository.findFinishedIdsByFilterCriteria(search.buildStatus(), search.buildAgentAddress(), search.startDate(), search.endDate(),
                search.pageable().getSearchTerm(), courseId, buildDurationLower, buildDurationUpper, pageRequest);

        log.info("findFinishedIds took {} for course {} (status {}, from {}, to {}, duration {}-{}, agent filter {}, search term {}, page {})",
                TimeLogUtil.formatDurationFrom(start), courseId, search.buildStatus(), search.startDate(), search.endDate(), buildDurationLower, buildDurationUpper,
                search.buildAgentAddress() != null, search.pageable().getSearchTerm() != null && !search.pageable().getSearchTerm().isBlank(), search.pageable().getPage());

        // The IN query has no guaranteed order. Preserve the sort and paging metadata of the id slice.
        if (!buildJobIdsSlice.hasContent()) {
            return new SliceImpl<>(List.of(), buildJobIdsSlice.getPageable(), buildJobIdsSlice.hasNext());
        }
        var jobs = buildJobRepository.findWithDataByIdIn(buildJobIdsSlice.getContent()).stream().collect(Collectors.toMap(FinishedJobRow::jobId, FinishedBuildJobMapper::fromRow));
        return buildJobIdsSlice.map(jobs::get);
    }

    /**
     * Estimates the start time of a queued build job for a given participation ID.
     * <p>
     * The estimation is based on the number of jobs queued before the given job, the availability of build agents,
     * and the remaining duration of currently running jobs. If the queue is empty or there is available capacity,
     * the estimated start time is the current time. Otherwise, the method calculates when the job is expected to
     * start by considering the completion times of preceding jobs and the processing capacity of build agents.
     *
     * @param participationId the ID of the participation for which the queue release date is estimated
     * @return the estimated queue release date as a {@link ZonedDateTime}
     */
    public ZonedDateTime getBuildJobEstimatedStartDate(long participationId) {
        if (distributedDataAccessService.getDistributedBuildJobQueue().isEmpty()
                || this.buildAgentsCapacity > this.runningBuildJobCount + distributedDataAccessService.getQueuedJobsSize()) {
            return ZonedDateTime.now();
        }

        String buildJobId = getIdOfQueuedJobFromParticipation(participationId);

        if (buildJobId == null) {
            return ZonedDateTime.now();
        }

        // Get the jobs queued before the job for the participation
        List<BuildJobQueueItem> jobsQueuedBefore = distributedDataAccessService.getQueuedJobs().stream().sorted(new LocalCIPriorityQueueComparator())
                .takeWhile(job -> !job.id().equals(buildJobId)).toList();

        ZonedDateTime now = ZonedDateTime.now();

        // Get the remaining duration of the build jobs currently being processed
        List<Long> agentsAvailabilities = new ArrayList<>(
                distributedDataAccessService.getProcessingJobs().stream().map(job -> getBuildJobRemainingDuration(job, now)).sorted().toList());

        if (agentsAvailabilities.size() < this.buildAgentsCapacity) {
            int agentsToAdd = this.buildAgentsCapacity - agentsAvailabilities.size();
            agentsAvailabilities.addAll(Collections.nCopies(agentsToAdd, 0L));
        }
        else {
            agentsAvailabilities = agentsAvailabilities.subList(0, this.buildAgentsCapacity);
            log.warn("There are more processing jobs than the build agents' capacity. This should not happen. Processing jobs: {}, Build agents: {}",
                    distributedDataAccessService.getProcessingJobs(), distributedDataAccessService.getBuildAgentInformation());
        }

        if (jobsQueuedBefore.size() < agentsAvailabilities.size()) {
            return now.plusSeconds(agentsAvailabilities.get(jobsQueuedBefore.size()));
        }
        else {
            return now.plusSeconds(calculateNextJobQueueDuration(agentsAvailabilities, jobsQueuedBefore));
        }
    }

    private String getIdOfQueuedJobFromParticipation(long participationId) {
        var participationBuildJobIds = distributedDataAccessService.getQueuedJobs().stream().filter(job -> job.participationId() == participationId).map(BuildJobQueueItem::id)
                .toList();
        if (participationBuildJobIds.isEmpty()) {
            return null;
        }
        return participationBuildJobIds.getLast();
    }

    private Long calculateNextJobQueueDuration(List<Long> agentsAvailabilities, List<BuildJobQueueItem> jobsQueuedBefore) {
        PriorityQueue<Long> agentAvailabilitiesQueue = new PriorityQueue<>(agentsAvailabilities);
        for (BuildJobQueueItem job : jobsQueuedBefore) {
            Long agentRemainingTimeObj = agentAvailabilitiesQueue.poll();
            long agentRemainingTime = agentRemainingTimeObj == null ? 0 : agentRemainingTimeObj;
            agentRemainingTime = Math.max(0, agentRemainingTime);
            agentAvailabilitiesQueue.add(agentRemainingTime + job.jobTimingInfo().estimatedDuration());
        }
        Long agentRemainingTimeObj = agentAvailabilitiesQueue.poll();
        return agentRemainingTimeObj == null ? 0 : agentRemainingTimeObj;
    }

    private long getBuildJobRemainingDuration(BuildJobQueueItem buildJob, ZonedDateTime now) {
        ZonedDateTime estimatedCompletionDate = buildJob.jobTimingInfo().estimatedCompletionDate();
        if (estimatedCompletionDate == null) {
            return 0;
        }
        if (estimatedCompletionDate.isBefore(now)) {
            return 0;
        }
        return Duration.between(now, estimatedCompletionDate).toSeconds();
    }

    class BuildAgentListener implements MapEntryListener<String, BuildAgentInformation> {

        @Override
        public void entryAdded(MapEntryAddedEvent<String, BuildAgentInformation> event) {
            log.debug("Build agent added: {}", event.value());
            updateBuildAgentCapacity();
        }

        @Override
        public void entryRemoved(MapEntryRemovedEvent<String, BuildAgentInformation> event) {
            log.debug("Build agent removed: {}", event.oldValue());
            updateBuildAgentCapacity();

            // When a build agent is removed (e.g., due to crash or disconnection), clean up
            // any orphaned jobs that were assigned to it. These jobs remain in the processingJobs
            // map but will never complete since the agent is gone.
            if (event.oldValue() != null) {
                requeueOrphanedJobsOf(event.oldValue());
            }
        }

        @Override
        public void entryUpdated(MapEntryUpdatedEvent<String, BuildAgentInformation> event) {
            log.debug("Build agent updated: {}", event.value());
            updateBuildAgentCapacity();
        }
    }

    /**
     * Maximum number of retry attempts for orphaned build jobs.
     * After this many retries, the job will be marked as FAILED instead of being re-queued.
     */
    private static final int MAX_ORPHANED_JOB_RETRIES = 5;

    /**
     * Handles orphaned jobs when a build agent is removed from the cluster.
     * This can happen when:
     * <ul>
     * <li>A build agent crashes</li>
     * <li>A build agent disconnects from the cluster</li>
     * <li>Network issues cause the agent to be evicted</li>
     * </ul>
     *
     * <p>
     * Jobs assigned to the removed agent are immediately re-queued for execution
     * on another available build agent (up to {@value MAX_ORPHANED_JOB_RETRIES} retries).
     * This provides faster recovery compared to waiting for the scheduled
     * {@code LocalCIMissingJobService} check.
     *
     * @param removedAgent the build agent information that was removed
     */
    private void requeueOrphanedJobsOf(BuildAgentInformation removedAgent) {
        BuildAgentDTO removed = removedAgent.buildAgent();
        var jobs = distributedDataAccessService.getProcessingJobs();
        var current = distributedDataAccessService.getDistributedBuildAgentInformation().get(removed.name());
        if (current != null && sameProcess(removed, current.buildAgent())) {
            return;
        }
        jobs.stream().filter(job -> sameProcess(removed, job.buildAgent())).forEach(this::requeueOrphanedJob);
    }

    private static boolean sameProcess(BuildAgentDTO first, @Nullable BuildAgentDTO second) {
        return second != null && Objects.equals(first.name(), second.name()) && Objects.equals(first.memberAddress(), second.memberAddress());
    }

    /** Claims the observed attempt, allowing another core node or a newly assigned attempt to win the race. */
    private void requeueOrphanedJob(BuildJobQueueItem job) {
        try {
            if (!distributedDataAccessService.removeProcessingAttempt(job)) {
                return;
            }
            if (job.retryCount() >= MAX_ORPHANED_JOB_RETRIES) {
                // Max retries exceeded - mark as failed
                log.error("Orphaned job {} exceeded max retries ({}). Marking as FAILED.", job.id(), MAX_ORPHANED_JOB_RETRIES);
                buildJobRepository.updateBuildJobStatus(job.id(), BuildStatus.FAILED);
            }
            else {
                // Re-queue with incremented retry count for immediate retry on another agent
                // Using empty BuildAgentDTO so any available agent can pick it up
                BuildJobQueueItem retryJob = new BuildJobQueueItem(job, new BuildAgentDTO("", "", ""), job.retryCount() + 1);
                distributedDataAccessService.getDistributedBuildJobQueue().add(retryJob);
                log.info("Re-queued orphaned job {} (participation {}) with retry count {}. Will be processed by next available agent.", job.id(), job.participationId(),
                        retryJob.retryCount());
            }
        }
        catch (Exception e) {
            log.error("Failed to handle orphaned job {} from agent {}: {}", job.id(), job.buildAgent().name(), e.getMessage(), e);
        }
    }

    /**
     * How long a job may sit in the processing map with a vanished agent before the sweep below takes it over. Long
     * enough that a job assigned in the moment the sweep runs is never mistaken for an orphan, short enough that a
     * student is not left waiting for the {@code LocalCIMissingJobService} window.
     */
    private static final Duration ORPHANED_JOB_GRACE_PERIOD = Duration.ofMinutes(1);

    /**
     * Re-queues processing jobs whose build agent is gone but whose removal never reached this node.
     *
     * <p>
     * Removing the agent entry normally raises a map removal event and {@link #requeueOrphanedJobsOf(BuildAgentInformation)} runs from
     * the listener. That event is best effort: the Redis provider publishes it on a non-durable topic after the removal
     * and cannot resend it, so a publish failure or a moment without a subscriber loses it. The jobs then stay in the
     * processing map forever, and because {@code LocalCIMissingJobService} reads that same map to decide whether a job
     * is still building, its retry never fires either - the build silently never comes back.
     *
     * <p>
     * This sweep closes that hole from the other side: it compares the processing map against the agents that actually
     * exist and hands over whatever is left behind. It shares the atomic-remove path with the listener, so the two
     * cannot re-queue the same job twice.
     */
    @Scheduled(fixedRateString = "${artemis.continuous-integration.requeue-orphaned-jobs-interval-seconds:120}", initialDelayString = "${artemis.continuous-integration.requeue-orphaned-jobs-delay-seconds:120}", timeUnit = TimeUnit.SECONDS)
    public void requeueJobsOfVanishedAgents() {
        if (!distributedDataAccessService.isConnectedToCluster()) {
            return;
        }
        ZonedDateTime assignedBefore = ZonedDateTime.now().minus(ORPHANED_JOB_GRACE_PERIOD);
        var candidates = distributedDataAccessService.getProcessingJobs().stream().filter(job -> startedBefore(job, assignedBefore))
                .filter(job -> job.buildAgent() != null && StringUtils.isNotBlank(job.buildAgent().name())).toList();
        if (candidates.isEmpty()) {
            return;
        }
        var knownAgents = distributedDataAccessService.getBuildAgentInformation().stream().map(BuildAgentInformation::buildAgent).filter(Objects::nonNull)
                .collect(Collectors.toMap(BuildAgentDTO::name, Function.identity()));
        candidates.stream().filter(job -> !sameProcess(job.buildAgent(), knownAgents.get(job.buildAgent().name()))).forEach(this::requeueOrphanedJob);
    }

    /**
     * @param job      a job currently in the processing map
     * @param deadline the moment a job has to have started before to be considered for take-over
     * @return whether the job started early enough that a missing agent means the agent is gone rather than not yet registered
     */
    private static boolean startedBefore(BuildJobQueueItem job, ZonedDateTime deadline) {
        ZonedDateTime buildStartDate = job.jobTimingInfo().buildStartDate();
        return buildStartDate == null || buildStartDate.isBefore(deadline);
    }

    private void updateBuildAgentCapacity() {
        // Read the agents once: this runs on every build agent map event, and each read costs two distributed map
        // reads plus a CLIENT LIST round trip. Asking twice for two sums over the same list doubled all of it.
        List<BuildAgentInformation> buildAgents = distributedDataAccessService.getBuildAgentInformation();
        buildAgentsCapacity = buildAgents.stream().mapToInt(BuildAgentInformation::maxNumberOfConcurrentBuildJobs).sum();
        runningBuildJobCount = buildAgents.stream().mapToInt(BuildAgentInformation::numberOfCurrentBuildJobs).sum();
    }

    /**
     * Check if a submission is currently being processed.
     *
     * @param participationId the id of the participation
     * @param commitHash      the commit hash
     * @return the build start date and estimated completion date of the submission if it is currently being processed, null otherwise
     */
    public BuildTimingInfo isSubmissionProcessing(long participationId, String commitHash) {
        var buildJob = distributedDataAccessService.getProcessingJobs().stream()
                .filter(job -> job.participationId() == participationId && Objects.equals(commitHash, job.buildConfig().assignmentCommitHash())).findFirst();
        return buildJob
                .map(buildJobQueueItem -> new BuildTimingInfo(buildJobQueueItem.jobTimingInfo().buildStartDate(), buildJobQueueItem.jobTimingInfo().estimatedCompletionDate()))
                .orElse(null);
    }

    public record BuildTimingInfo(ZonedDateTime buildStartDate, ZonedDateTime estimatedCompletionDate) {
    }
}
