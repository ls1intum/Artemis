package de.tum.cit.aet.artemis.localci.service;

import static de.tum.cit.aet.artemis.core.config.Constants.PROFILE_LOCALCI;

import java.time.Duration;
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
import de.tum.cit.aet.artemis.core.service.distributed.api.DistributedDataProvider;
import de.tum.cit.aet.artemis.core.service.distributed.api.map.DistributedMap;
import de.tum.cit.aet.artemis.notification.service.notifications.GroupNotificationService;
import de.tum.cit.aet.artemis.programming.domain.RepositoryType;
import de.tum.cit.aet.artemis.programming.repository.ProgrammingExerciseRepository;

/**
 * Warns editors and instructors when the template or solution build of a programming exercise downloads data that the Docker image does not contain.
 * <p>
 * The build container only reaches the network for what the build script fetches itself, for example a Gradle distribution that differs from the one in the image,
 * or packages that the image lacks. Every student build then repeats that download, which slows the builds down and can fill the build queue, for example during an exam.
 * The build agent measures the received bytes and names the kinds of dependencies that were downloaded, and hands that over through a distributed map. This service decides if that
 * warrants a notification.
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

    private final DistributedMap<String, Long> warnedBuilds;

    private final DistributedMap<String, BuildDownloadsDTO> buildDownloads;

    private final long thresholdBytes;

    public BuildDownloadWarningService(GroupNotificationService groupNotificationService, ProgrammingExerciseRepository programmingExerciseRepository,
            DistributedDataProvider distributedDataProvider, DistributedDataAccessService distributedDataAccessService,
            @Value("${artemis.continuous-integration.build-download-warning-threshold-mb:20}") long thresholdMegabytes) {
        this.groupNotificationService = groupNotificationService;
        this.programmingExerciseRepository = programmingExerciseRepository;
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
     * Notifies the editors and instructors of the exercise if the build, which {@link #isMeasuredBuild} accepts, downloaded at least the configured amount.
     * <p>
     * The same exercise and image are only reported once per day, even if several template and solution builds finish, or several nodes process results.
     *
     * @param buildJob the finished build job
     */
    public void warnAboutBuildDownloads(BuildJobQueueItem buildJob) {
        // Taking the entry also removes it, so that it does not wait for its expiry when the build agent measured something.
        BuildDownloadsDTO downloads = buildDownloads.remove(DistributedDataAccessService.buildDownloadsKey(buildJob));
        if (downloads == null || downloads.receivedBytes() < thresholdBytes) {
            return;
        }
        String dockerImage = buildJob.buildConfig().dockerImage();
        String key = buildJob.exerciseId() + ":" + dockerImage;
        if (warnedBuilds.putIfAbsent(key, System.currentTimeMillis()) != null) {
            return;
        }
        try {
            notifyAboutDownloads(buildJob, dockerImage, downloads);
        }
        catch (RuntimeException e) {
            // The warning did not reach anyone, so the next build may try again instead of waiting for the interval to pass.
            warnedBuilds.remove(key);
            throw e;
        }
    }

    private void notifyAboutDownloads(BuildJobQueueItem buildJob, String dockerImage, BuildDownloadsDTO downloads) {
        long downloadedMegabytes = Math.round(downloads.receivedBytes() / (double) BYTES_PER_MEGABYTE);
        // The agent names the kinds, an older or newer one may name kinds this node does not know, which cannot be given a recommendation.
        String downloadKinds = downloads.groups().stream().map(DownloadGroupDTO::kind).filter(kind -> DownloadKind.fromCode(kind).isPresent()).collect(Collectors.joining(","));
        // Without a classification the size is all that is known, and it reads as well as the names do in the text of the notification.
        String described = describe(downloads);
        String downloadDetails = described.isEmpty() ? downloadedMegabytes + " MB" : shorten(described);
        programmingExerciseRepository.findWithEagerCourseAndExamById(buildJob.exerciseId()).ifPresent(exercise -> {
            log.warn("The {} build of exercise {} downloaded {} MB in the image {}: {}", buildJob.repositoryInfo().repositoryType(), exercise.getId(), downloadedMegabytes,
                    dockerImage, downloadDetails);
            groupNotificationService.notifyEditorAndInstructorGroupsAboutBuildDownloads(exercise, dockerImage, downloadedMegabytes, downloadKinds, downloadDetails);
        });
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
