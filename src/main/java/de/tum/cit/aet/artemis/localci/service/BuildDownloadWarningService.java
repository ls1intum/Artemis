package de.tum.cit.aet.artemis.localci.service;

import static de.tum.cit.aet.artemis.core.config.Constants.PROFILE_LOCALCI;

import java.time.Duration;
import java.time.ZonedDateTime;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Locale;
import java.util.stream.Collectors;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Lazy;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Service;

import de.tum.cit.aet.artemis.buildagent.dto.BuildDownloadsDTO;
import de.tum.cit.aet.artemis.buildagent.dto.BuildJobQueueItem;
import de.tum.cit.aet.artemis.buildagent.dto.DownloadGroupDTO;
import de.tum.cit.aet.artemis.buildagent.dto.DownloadKind;
import de.tum.cit.aet.artemis.buildagent.dto.JobTimingInfo;
import de.tum.cit.aet.artemis.core.service.distributed.api.DistributedDataProvider;
import de.tum.cit.aet.artemis.core.service.distributed.api.map.DistributedMap;
import de.tum.cit.aet.artemis.notification.service.notifications.GroupNotificationService;
import de.tum.cit.aet.artemis.programming.domain.BuildDownloadsWarning;
import de.tum.cit.aet.artemis.programming.domain.ProgrammingExercise;
import de.tum.cit.aet.artemis.programming.domain.RepositoryType;
import de.tum.cit.aet.artemis.programming.repository.ProgrammingExerciseRepository;
import de.tum.cit.aet.artemis.programming.repository.SolutionProgrammingExerciseParticipationRepository;
import de.tum.cit.aet.artemis.programming.repository.TemplateProgrammingExerciseParticipationRepository;

/**
 * Warns editors and instructors when the template or solution build of a programming exercise downloads data that the Docker image does not contain.
 * <p>
 * The build container only reaches the network for what the build script fetches itself, for example a Gradle distribution that differs from the one in the image,
 * or packages that the image lacks. Every student build then repeats that download, which slows the builds down and can fill the build queue, for example during an exam.
 * The build agent measures the received bytes and names the kinds of dependencies that were downloaded, and hands that over through a distributed map. This service decides if that
 * warrants a warning. The warning is stored with the participation of the repository, so that the instructor sees it next to the build result until a later build of the
 * repository downloads nothing anymore, and it is sent as a notification, once per exercise and image and day.
 */
@Lazy
@Service
@Profile(PROFILE_LOCALCI)
public class BuildDownloadWarningService {

    private static final Logger log = LoggerFactory.getLogger(BuildDownloadWarningService.class);

    private static final String WARNED_BUILDS_MAP = "build-download-warnings";

    private static final Duration WARNING_INTERVAL = Duration.ofHours(24);

    private static final long BYTES_PER_MEGABYTE = 1_000_000L;

    /** The notification card shows the details in one sentence, a long list of libraries makes it unreadable and is cut off. */
    private static final int MAX_DETAILS_LENGTH = 300;

    private final GroupNotificationService groupNotificationService;

    private final ProgrammingExerciseRepository programmingExerciseRepository;

    private final TemplateProgrammingExerciseParticipationRepository templateParticipationRepository;

    private final SolutionProgrammingExerciseParticipationRepository solutionParticipationRepository;

    private final DistributedMap<String, Long> warnedBuilds;

    private final DistributedMap<String, BuildDownloadsDTO> buildDownloads;

    private final long thresholdBytes;

    public BuildDownloadWarningService(GroupNotificationService groupNotificationService, ProgrammingExerciseRepository programmingExerciseRepository,
            TemplateProgrammingExerciseParticipationRepository templateParticipationRepository, SolutionProgrammingExerciseParticipationRepository solutionParticipationRepository,
            DistributedDataProvider distributedDataProvider, DistributedDataAccessService distributedDataAccessService,
            @Value("${artemis.continuous-integration.build-download-warning-threshold-mb:20}") long thresholdMegabytes) {
        this.groupNotificationService = groupNotificationService;
        this.programmingExerciseRepository = programmingExerciseRepository;
        this.templateParticipationRepository = templateParticipationRepository;
        this.solutionParticipationRepository = solutionParticipationRepository;
        this.warnedBuilds = distributedDataProvider.getExpiringMap(WARNED_BUILDS_MAP, WARNING_INTERVAL);
        this.buildDownloads = distributedDataAccessService.getDistributedBuildDownloads();
        this.thresholdBytes = thresholdMegabytes * BYTES_PER_MEGABYTE;
    }

    /**
     * Checks cheaply, without touching the database or the distributed data, whether the build is one that is measured at all. A student build is never reported, because
     * one notification per exercise is enough and the template and solution build show the same download.
     *
     * @param buildJob the finished build job
     * @return true if {@link #warnAboutBuildDownloads} should be called for this build
     */
    public boolean isMeasuredBuild(BuildJobQueueItem buildJob) {
        RepositoryType repositoryType = buildJob.repositoryInfo().repositoryType();
        return thresholdBytes > 0 && (repositoryType == RepositoryType.TEMPLATE || repositoryType == RepositoryType.SOLUTION);
    }

    /**
     * Records what the build, which {@link #isMeasuredBuild} accepts, downloaded, and notifies the editors and instructors of the exercise if it was at least the configured
     * amount.
     * <p>
     * The warning with the participation is replaced by every measured build, so that it disappears once a build downloads nothing anymore, and it stays as it is for a
     * build that was not measured. The same exercise and image are only reported by notification once per day, even if several template and solution builds finish, or
     * several nodes process results.
     *
     * @param buildJob the finished build job
     */
    public void warnAboutBuildDownloads(BuildJobQueueItem buildJob) {
        // Taking the entry also removes it, so that it does not wait for its expiry when the build agent measured something.
        BuildDownloadsDTO downloads = buildDownloads.remove(DistributedDataAccessService.buildDownloadsKey(buildJob));
        if (downloads == null) {
            return;
        }
        String dockerImage = buildJob.buildConfig().dockerImage();
        boolean aboveThreshold = downloads.receivedBytes() >= thresholdBytes;
        storeWarning(buildJob, aboveThreshold ? toWarning(dockerImage, downloads) : null);
        if (!aboveThreshold) {
            return;
        }
        String key = buildJob.exerciseId() + ":" + dockerImage;
        if (warnedBuilds.containsKey(key)) {
            return;
        }
        // Load first. A slow or failed lookup must neither hold a slot nor remove a newer claim.
        ProgrammingExercise exercise = programmingExerciseRepository.findWithEagerCourseAndExamById(buildJob.exerciseId()).orElse(null);
        if (exercise == null || warnedBuilds.putIfAbsent(key, System.currentTimeMillis()) != null) {
            return;
        }
        // From here on the notification may already be saved, and a retry would then notify twice. The warning stays with the participation either way.
        notifyAboutDownloads(buildJob, exercise, dockerImage, downloads);
    }

    private void storeWarning(BuildJobQueueItem buildJob, BuildDownloadsWarning warning) {
        // Siblings share the trigger time, down to the precision of the database column. Keep the first warning in the group
        // even if a container with no downloads finishes later. Notifications still cover each image independently.
        boolean grouped = buildJob.buildGroup() != null && buildJob.buildGroup().expectedContainerCount() > 1;
        ZonedDateTime buildDate = grouped ? buildJob.jobTimingInfo().submissionDate().truncatedTo(ChronoUnit.MILLIS) : finishedAt(buildJob);
        try {
            if (buildJob.repositoryInfo().repositoryType() == RepositoryType.TEMPLATE) {
                templateParticipationRepository.updateBuildDownloads(buildJob.participationId(), warning, buildDate, grouped);
            }
            else {
                solutionParticipationRepository.updateBuildDownloads(buildJob.participationId(), warning, buildDate, grouped);
            }
        }
        catch (RuntimeException e) {
            // The notification does not depend on it, and the next build of the repository stores it again.
            log.warn("Could not store the build downloads of participation {}", buildJob.participationId(), e);
        }
    }

    /** The follow-ups of builds run apart from each other, so the build date and not the arrival decides which warning is the newer one. */
    private static ZonedDateTime finishedAt(BuildJobQueueItem buildJob) {
        JobTimingInfo timing = buildJob.jobTimingInfo();
        if (timing.buildCompletionDate() != null) {
            return timing.buildCompletionDate();
        }
        return timing.buildStartDate() != null ? timing.buildStartDate() : timing.submissionDate();
    }

    private static BuildDownloadsWarning toWarning(String dockerImage, BuildDownloadsDTO downloads) {
        long megabytes = Math.round(downloads.receivedBytes() / (double) BYTES_PER_MEGABYTE);
        List<String> kinds = knownKinds(downloads);
        String described = describe(downloads);
        return new BuildDownloadsWarning(dockerImage, megabytes, kinds, described.isEmpty() ? megabytes + " MB" : shorten(described));
    }

    /** The agent names the kinds, an older or newer one may name kinds this node does not know, which cannot be given a recommendation. */
    private static List<String> knownKinds(BuildDownloadsDTO downloads) {
        return downloads.groups().stream().map(DownloadGroupDTO::kind).filter(kind -> DownloadKind.fromCode(kind).isPresent()).toList();
    }

    private void notifyAboutDownloads(BuildJobQueueItem buildJob, ProgrammingExercise exercise, String dockerImage, BuildDownloadsDTO downloads) {
        long downloadedMegabytes = Math.round(downloads.receivedBytes() / (double) BYTES_PER_MEGABYTE);
        String downloadKinds = String.join(",", knownKinds(downloads));
        // Without a classification the size is all that is known, and it reads as well as the names do in the text of the notification.
        String downloadDetails = toWarning(dockerImage, downloads).details();
        log.warn("The {} build of exercise {} downloaded {} MB in the image {}: {}", buildJob.repositoryInfo().repositoryType(), exercise.getId(), downloadedMegabytes, dockerImage,
                downloadDetails);
        groupNotificationService.notifyEditorAndInstructorGroupsAboutBuildDownloads(exercise, dockerImage, downloadedMegabytes, downloadKinds, downloadDetails);
    }

    private static String shorten(String details) {
        return details.length() <= MAX_DETAILS_LENGTH ? details : details.substring(0, MAX_DETAILS_LENGTH - 1) + "…";
    }

    /**
     * Names what a build downloaded the way an instructor knows it: the Gradle version, the libraries, the packages. A kind with more dependencies than the agent named
     * shows how many are left out. The names are technical identifiers, so the text needs no translation.
     *
     * @param downloads what the build downloaded
     * @return for example {@code Gradle 9.8.1; de.tum.cit.ase:ares:2.2.2, com.google.guava:guava:33.4.0 (+26)}, empty if the build agent did not classify the download
     */
    static String describe(BuildDownloadsDTO downloads) {
        return downloads.groups().stream().filter(group -> DownloadKind.fromCode(group.kind()).isPresent()).map(group -> {
            if (group.examples().isEmpty()) {
                // The agent could count the dependencies but not name them, for example npm packages
                return group.count() + " " + group.kind().toLowerCase(Locale.ROOT).replace('_', ' ') + (group.count() == 1 ? "" : "s");
            }
            int omitted = group.count() - group.examples().size();
            return String.join(", ", group.examples()) + (omitted > 0 ? " (+" + omitted + ")" : "");
        }).collect(Collectors.joining("; "));
    }
}
