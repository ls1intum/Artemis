package de.tum.cit.aet.artemis.localci.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.time.Duration;
import java.time.ZonedDateTime;
import java.util.List;
import java.util.Optional;
import java.util.stream.IntStream;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.mockito.ArgumentCaptor;

import de.tum.cit.aet.artemis.buildagent.dto.BuildAgentDTO;
import de.tum.cit.aet.artemis.buildagent.dto.BuildConfig;
import de.tum.cit.aet.artemis.buildagent.dto.BuildDownloadsDTO;
import de.tum.cit.aet.artemis.buildagent.dto.BuildJobQueueItem;
import de.tum.cit.aet.artemis.buildagent.dto.DockerRunConfig;
import de.tum.cit.aet.artemis.buildagent.dto.DownloadGroupDTO;
import de.tum.cit.aet.artemis.buildagent.dto.JobTimingInfo;
import de.tum.cit.aet.artemis.buildagent.dto.RepositoryInfo;
import de.tum.cit.aet.artemis.core.service.distributed.local.LocalDataProviderService;
import de.tum.cit.aet.artemis.notification.service.notifications.GroupNotificationService;
import de.tum.cit.aet.artemis.programming.domain.BuildDownloadsWarning;
import de.tum.cit.aet.artemis.programming.domain.ProgrammingExercise;
import de.tum.cit.aet.artemis.programming.domain.ProgrammingLanguage;
import de.tum.cit.aet.artemis.programming.domain.RepositoryType;
import de.tum.cit.aet.artemis.programming.repository.SolutionProgrammingExerciseParticipationRepository;
import de.tum.cit.aet.artemis.programming.test_repository.ProgrammingExerciseTestRepository;
import de.tum.cit.aet.artemis.programming.test_repository.TemplateProgrammingExerciseParticipationTestRepository;

class BuildDownloadWarningServiceTest {

    private static final long EXERCISE_ID = 42L;

    private static final ZonedDateTime FINISHED = ZonedDateTime.parse("2026-12-15T10:00:00Z");

    private static final String IMAGE = "ls1tum/artemis-maven-template:java25-3";

    private final GroupNotificationService groupNotificationService = mock(GroupNotificationService.class);

    private final ProgrammingExerciseTestRepository programmingExerciseRepository = mock(ProgrammingExerciseTestRepository.class);

    private final TemplateProgrammingExerciseParticipationTestRepository templateParticipationRepository = mock(TemplateProgrammingExerciseParticipationTestRepository.class);

    private final SolutionProgrammingExerciseParticipationRepository solutionParticipationRepository = mock(SolutionProgrammingExerciseParticipationRepository.class);

    private final LocalDataProviderService dataProvider = new LocalDataProviderService();

    private final DistributedDataAccessService distributedDataAccessService = new DistributedDataAccessService(Optional.of(dataProvider));

    private BuildDownloadWarningService service;

    private final ProgrammingExercise exercise = new ProgrammingExercise();

    @BeforeEach
    void setUp() {
        service = serviceWithThreshold(20);
        exercise.setId(EXERCISE_ID);
        when(programmingExerciseRepository.findWithEagerCourseAndExamById(EXERCISE_ID)).thenReturn(Optional.of(exercise));
    }

    @ParameterizedTest
    @EnumSource(value = RepositoryType.class, names = { "TEMPLATE", "SOLUTION" })
    void warnsForTemplateAndSolutionBuildsAboveTheThreshold(RepositoryType repositoryType) {
        var job = buildJob("job", repositoryType, IMAGE);
        measured(job, 178_000_000L, gradleGroups());

        assertThat(service.isMeasuredBuild(job)).isTrue();
        service.warnAboutBuildDownloads(job);

        verify(groupNotificationService).notifyEditorAndInstructorGroupsAboutBuildDownloads(exercise, IMAGE, 178L, "GRADLE_DISTRIBUTION,GRADLE_DEPENDENCY",
                "Gradle 9.8.1; de.tum.cit.ase:ares:2.2.2, com.google.guava:guava:33.4.0 (+26)");
    }

    @Test
    void storesWhatTheTemplateBuildDownloadedWithItsParticipation() {
        var job = buildJob("job", RepositoryType.TEMPLATE, IMAGE);
        measured(job, 178_000_000L, gradleGroups());

        service.warnAboutBuildDownloads(job);

        verify(templateParticipationRepository).updateBuildDownloads(eq(1L), eq(new BuildDownloadsWarning(IMAGE, 178L, List.of("GRADLE_DISTRIBUTION", "GRADLE_DEPENDENCY"),
                "Gradle 9.8.1; de.tum.cit.ase:ares:2.2.2, com.google.guava:guava:33.4.0 (+26)")), eq(FINISHED), eq(false));
        verify(solutionParticipationRepository, never()).updateBuildDownloads(anyLong(), any(), any(), anyBoolean());
    }

    @Test
    void storesWhatTheSolutionBuildDownloadedEvenWhenTheNotificationWasSentAlready() {
        var template = buildJob("template", RepositoryType.TEMPLATE, IMAGE);
        var solution = buildJob("solution", RepositoryType.SOLUTION, IMAGE);
        measured(template, 178_000_000L, List.of());
        measured(solution, 178_000_000L, List.of());

        service.warnAboutBuildDownloads(template);
        service.warnAboutBuildDownloads(solution);

        verify(groupNotificationService, times(1)).notifyEditorAndInstructorGroupsAboutBuildDownloads(any(), anyString(), anyLong(), anyString(), anyString());
        verify(solutionParticipationRepository).updateBuildDownloads(eq(1L), eq(new BuildDownloadsWarning(IMAGE, 178L, List.of(), "178 MB")), eq(FINISHED), eq(false));
    }

    @Test
    void groupsSiblingMeasurementsByTheCommonTriggerTimeAtDatabasePrecision() {
        var job = buildJob("job", RepositoryType.TEMPLATE, IMAGE);
        var timing = new JobTimingInfo(FINISHED.minusMinutes(2).plusNanos(987654), FINISHED.minusMinutes(1), FINISHED, null, 60);
        var member = new BuildJobQueueItem(job.id(), job.name(), job.buildAgent(), job.participationId(), job.courseId(), job.exerciseId(), job.retryCount(), job.priority(),
                job.status(), job.repositoryInfo(), timing, job.buildConfig(), null, new BuildJobQueueItem.BuildGroupMembership("group", 2, "checks"), null);
        measured(member, 0, List.of());

        service.warnAboutBuildDownloads(member);

        verify(templateParticipationRepository).updateBuildDownloads(1L, null, FINISHED.minusMinutes(2), true);
    }

    @Test
    void removesTheWarningWhenTheBuildDownloadedNothingAnymore() {
        var job = buildJob("job", RepositoryType.TEMPLATE, IMAGE);
        measured(job, 19_999_999L, List.of());

        service.warnAboutBuildDownloads(job);

        verify(templateParticipationRepository).updateBuildDownloads(1L, null, FINISHED, false);
    }

    @Test
    void keepsTheWarningWhenTheBuildWasNotMeasured() {
        service.warnAboutBuildDownloads(buildJob("unmeasured", RepositoryType.TEMPLATE, IMAGE));

        verify(templateParticipationRepository, never()).updateBuildDownloads(anyLong(), any(), any(), anyBoolean());
    }

    @Test
    void stillNotifiesWhenTheWarningCannotBeStored() {
        var job = buildJob("job", RepositoryType.TEMPLATE, IMAGE);
        measured(job, 178_000_000L, List.of());
        doThrow(new IllegalStateException("database unavailable")).when(templateParticipationRepository).updateBuildDownloads(anyLong(), any(), any(), anyBoolean());

        service.warnAboutBuildDownloads(job);

        verify(groupNotificationService).notifyEditorAndInstructorGroupsAboutBuildDownloads(exercise, IMAGE, 178L, "", "178 MB");
    }

    @Test
    void takesTheMeasurementOutOfTheMap() {
        var job = buildJob("job", RepositoryType.TEMPLATE, IMAGE);
        measured(job, 178_000_000L, List.of());

        service.warnAboutBuildDownloads(job);

        assertThat(distributedDataAccessService.getDistributedBuildDownloads().get("job:0")).isNull();
    }

    @Test
    void namesTheSizeWhenTheBuildAgentCouldNotClassifyTheDownload() {
        var job = buildJob("job", RepositoryType.TEMPLATE, IMAGE);
        measured(job, 178_000_000L, List.of());

        service.warnAboutBuildDownloads(job);

        verify(groupNotificationService).notifyEditorAndInstructorGroupsAboutBuildDownloads(exercise, IMAGE, 178L, "", "178 MB");
    }

    @Test
    void leavesOutKindsThisVersionDoesNotKnow() {
        var job = buildJob("job", RepositoryType.TEMPLATE, IMAGE);
        measured(job, 178_000_000L, List.of(new DownloadGroupDTO("CARGO_CRATE", 3, List.of("serde 1.0")), new DownloadGroupDTO("PIP_PACKAGE", 1, List.of("requests 2.34.2"))));

        service.warnAboutBuildDownloads(job);

        verify(groupNotificationService).notifyEditorAndInstructorGroupsAboutBuildDownloads(exercise, IMAGE, 178L, "PIP_PACKAGE", "requests 2.34.2");
    }

    @Test
    void countsDependenciesThatTheBuildAgentCouldNotName() {
        var job = buildJob("job", RepositoryType.TEMPLATE, IMAGE);
        measured(job, 40_000_000L, List.of(new DownloadGroupDTO("GRADLE_DISTRIBUTION", 1, List.of("Gradle 9.8.1")), new DownloadGroupDTO("NPM_PACKAGE", 12, List.of())));

        service.warnAboutBuildDownloads(job);

        verify(groupNotificationService).notifyEditorAndInstructorGroupsAboutBuildDownloads(exercise, IMAGE, 40L, "GRADLE_DISTRIBUTION,NPM_PACKAGE",
                "Gradle 9.8.1; 12 npm packages");
    }

    @ParameterizedTest
    @EnumSource(value = RepositoryType.class, names = { "TESTS", "AUXILIARY", "USER" })
    void doesNotMeasureOtherBuilds(RepositoryType repositoryType) {
        assertThat(service.isMeasuredBuild(buildJob("job", repositoryType, IMAGE))).isFalse();
    }

    @Test
    void doesNotWarnBelowTheThresholdOrWithoutAMeasurement() {
        var below = buildJob("below", RepositoryType.SOLUTION, IMAGE);
        measured(below, 19_999_999L, List.of());
        service.warnAboutBuildDownloads(below);
        service.warnAboutBuildDownloads(buildJob("unmeasured", RepositoryType.SOLUTION, IMAGE));

        verify(groupNotificationService, never()).notifyEditorAndInstructorGroupsAboutBuildDownloads(any(), anyString(), anyLong(), anyString(), anyString());

        var atThreshold = buildJob("at", RepositoryType.SOLUTION, IMAGE);
        measured(atThreshold, 20_000_000L, List.of());
        service.warnAboutBuildDownloads(atThreshold);

        verify(groupNotificationService).notifyEditorAndInstructorGroupsAboutBuildDownloads(exercise, IMAGE, 20L, "", "20 MB");
    }

    @Test
    void aThresholdOfZeroTurnsTheWarningOff() {
        assertThat(serviceWithThreshold(0).isMeasuredBuild(buildJob("job", RepositoryType.TEMPLATE, IMAGE))).isFalse();
    }

    @Test
    void reportsAnExerciseAndImageOnlyOncePerInterval() {
        var template = buildJob("template", RepositoryType.TEMPLATE, IMAGE);
        var solution = buildJob("solution", RepositoryType.SOLUTION, IMAGE);
        var otherImage = buildJob("other", RepositoryType.SOLUTION, "other-image");
        measured(template, 178_000_000L, List.of());
        measured(solution, 178_000_000L, List.of());
        measured(otherImage, 178_000_000L, List.of());

        service.warnAboutBuildDownloads(template);
        service.warnAboutBuildDownloads(solution);
        service.warnAboutBuildDownloads(otherImage);

        verify(groupNotificationService).notifyEditorAndInstructorGroupsAboutBuildDownloads(exercise, IMAGE, 178L, "", "178 MB");
        verify(groupNotificationService).notifyEditorAndInstructorGroupsAboutBuildDownloads(exercise, "other-image", 178L, "", "178 MB");
    }

    @Test
    void anotherNodeCanClaimTheWarningWhileTheExerciseIsLoading() {
        var job = buildJob("job", RepositoryType.TEMPLATE, IMAGE);
        measured(job, 178_000_000L, List.of());
        var claims = dataProvider.<String, Long>getExpiringMap("build-download-warnings", Duration.ofHours(24));
        String key = EXERCISE_ID + ":" + IMAGE;
        when(programmingExerciseRepository.findWithEagerCourseAndExamById(EXERCISE_ID)).thenAnswer(invocation -> {
            claims.put(key, 42L);
            return Optional.of(exercise);
        });

        service.warnAboutBuildDownloads(job);

        assertThat(claims.get(key)).isEqualTo(42L);
        verify(groupNotificationService, never()).notifyEditorAndInstructorGroupsAboutBuildDownloads(any(), anyString(), anyLong(), anyString(), anyString());
    }

    @Test
    void warnsAgainWhenTheExerciseCouldNotBeLoaded() {
        var first = buildJob("first", RepositoryType.TEMPLATE, IMAGE);
        var second = buildJob("second", RepositoryType.SOLUTION, IMAGE);
        measured(first, 178_000_000L, List.of());
        measured(second, 178_000_000L, List.of());
        when(programmingExerciseRepository.findWithEagerCourseAndExamById(anyLong())).thenThrow(new IllegalStateException("database unavailable"))
                .thenReturn(Optional.of(exercise));

        assertThatThrownBy(() -> service.warnAboutBuildDownloads(first)).isInstanceOf(IllegalStateException.class);
        service.warnAboutBuildDownloads(second);

        verify(groupNotificationService).notifyEditorAndInstructorGroupsAboutBuildDownloads(exercise, IMAGE, 178L, "", "178 MB");
    }

    @Test
    void doesNotWarnTwiceWhenTheNotificationFailedAfterItWasSaved() {
        var first = buildJob("first", RepositoryType.TEMPLATE, IMAGE);
        var second = buildJob("second", RepositoryType.SOLUTION, IMAGE);
        measured(first, 178_000_000L, List.of());
        measured(second, 178_000_000L, List.of());
        doThrow(new IllegalStateException("settings unavailable")).when(groupNotificationService).notifyEditorAndInstructorGroupsAboutBuildDownloads(any(), anyString(), anyLong(),
                anyString(), anyString());

        assertThatThrownBy(() -> service.warnAboutBuildDownloads(first)).isInstanceOf(IllegalStateException.class);
        service.warnAboutBuildDownloads(second);

        verify(groupNotificationService, times(1)).notifyEditorAndInstructorGroupsAboutBuildDownloads(exercise, IMAGE, 178L, "", "178 MB");
    }

    @Test
    void doesNotUseTheMeasurementOfAnotherAttemptOfTheSameBuildJob() {
        var firstAttempt = buildJob("job", RepositoryType.TEMPLATE, IMAGE, 0);
        var retry = buildJob("job", RepositoryType.TEMPLATE, IMAGE, 1);
        measured(firstAttempt, 178_000_000L, List.of());

        service.warnAboutBuildDownloads(retry);

        verify(groupNotificationService, never()).notifyEditorAndInstructorGroupsAboutBuildDownloads(any(), anyString(), anyLong(), anyString(), anyString());
        assertThat(distributedDataAccessService.getDistributedBuildDownloads().get(DistributedDataAccessService.buildDownloadsKey(firstAttempt))).isNotNull();
    }

    @Test
    void cutsOffAVeryLongListOfDependencies() {
        var job = buildJob("job", RepositoryType.TEMPLATE, IMAGE);
        var examples = IntStream.range(0, 5).mapToObj(i -> "com.example.organization-" + i + ":some-rather-long-artifact-name-" + i + ":1.2." + i).toList();
        measured(job, 178_000_000L, List.of(new DownloadGroupDTO("GRADLE_DEPENDENCY", 60, examples), new DownloadGroupDTO("MAVEN_DEPENDENCY", 60, examples)));

        service.warnAboutBuildDownloads(job);

        var details = ArgumentCaptor.forClass(String.class);
        verify(groupNotificationService).notifyEditorAndInstructorGroupsAboutBuildDownloads(eq(exercise), eq(IMAGE), eq(178L), anyString(), details.capture());
        assertThat(details.getValue()).hasSize(300).endsWith("…").startsWith("com.example.organization-0");
    }

    @Test
    void doesNotNotifyForADeletedExercise() {
        when(programmingExerciseRepository.findWithEagerCourseAndExamById(EXERCISE_ID)).thenReturn(Optional.empty());
        var job = buildJob("job", RepositoryType.TEMPLATE, IMAGE);
        measured(job, 178_000_000L, List.of());

        service.warnAboutBuildDownloads(job);

        verify(groupNotificationService, never()).notifyEditorAndInstructorGroupsAboutBuildDownloads(any(), anyString(), anyLong(), anyString(), anyString());
    }

    private BuildDownloadWarningService serviceWithThreshold(long thresholdMegabytes) {
        return new BuildDownloadWarningService(groupNotificationService, programmingExerciseRepository, templateParticipationRepository, solutionParticipationRepository,
                dataProvider, distributedDataAccessService, thresholdMegabytes);
    }

    private void measured(BuildJobQueueItem job, long receivedBytes, List<DownloadGroupDTO> groups) {
        distributedDataAccessService.getDistributedBuildDownloads().put(DistributedDataAccessService.buildDownloadsKey(job), new BuildDownloadsDTO(receivedBytes, groups));
    }

    private static List<DownloadGroupDTO> gradleGroups() {
        return List.of(new DownloadGroupDTO("GRADLE_DISTRIBUTION", 1, List.of("Gradle 9.8.1")),
                new DownloadGroupDTO("GRADLE_DEPENDENCY", 28, List.of("de.tum.cit.ase:ares:2.2.2", "com.google.guava:guava:33.4.0")));
    }

    private static BuildJobQueueItem buildJob(String id, RepositoryType repositoryType, String dockerImage) {
        return buildJob(id, repositoryType, dockerImage, 0);
    }

    private static BuildJobQueueItem buildJob(String id, RepositoryType repositoryType, String dockerImage, int retryCount) {
        var repositories = new RepositoryInfo("repository", repositoryType, repositoryType, "assignment", "tests", "solution", new String[0], new String[0]);
        var config = new BuildConfig("echo test", dockerImage, "commit", null, null, "main", ProgrammingLanguage.JAVA, null, false, false, List.of("results/*.xml"), 60,
                "assignment", "tests", "solution", new DockerRunConfig(List.of(), null, 0, 0, 0));
        return new BuildJobQueueItem(id, id, new BuildAgentDTO(null, null, null), 1, 2, EXERCISE_ID, retryCount, 1, null, repositories,
                new JobTimingInfo(FINISHED.minusMinutes(2), FINISHED.minusMinutes(1), FINISHED, null, 60), config, null, null, "token");
    }
}
