package de.tum.cit.aet.artemis.admin.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.time.ZonedDateTime;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.stream.LongStream;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import de.tum.cit.aet.artemis.admin.dto.BuildUsageDTO;
import de.tum.cit.aet.artemis.admin.dto.CommunicationUsageDTO;
import de.tum.cit.aet.artemis.admin.dto.LectureUsageDTO;
import de.tum.cit.aet.artemis.admin.dto.StaffUsageDTO;
import de.tum.cit.aet.artemis.admin.dto.StudentSubmissionCountDTO;
import de.tum.cit.aet.artemis.admin.dto.UsageCourseDTO;
import de.tum.cit.aet.artemis.admin.dto.UsageExerciseDTO;
import de.tum.cit.aet.artemis.admin.dto.UsageSemesterDTO;
import de.tum.cit.aet.artemis.admin.repository.PublicUsageStatisticsRepository;
import de.tum.cit.aet.artemis.atlas.api.CompetencyUsageStatisticsApi;
import de.tum.cit.aet.artemis.core.service.ProfileService;
import de.tum.cit.aet.artemis.exam.api.ExamUsageStatisticsApi;
import de.tum.cit.aet.artemis.exam.dto.ExamStatisticsDTO;
import de.tum.cit.aet.artemis.exercise.domain.ExerciseType;
import de.tum.cit.aet.artemis.iris.api.IrisUsageStatisticsApi;
import de.tum.cit.aet.artemis.tutorialgroup.api.TutorialGroupUsageStatisticsApi;

class PublicUsageStatisticsServiceTest {

    // One second into the winter semester in Berlin, while UTC is still in the summer semester.
    private static final Clock CLOCK = Clock.fixed(Instant.parse("2026-09-30T22:00:01Z"), ZoneId.of("Europe/Berlin"));

    /**
     * The default retention period of build jobs. The newest semester started at most about half a year ago, so its builds still exist.
     */
    private static final int BUILD_JOB_RETENTION_DAYS = 365;

    private static final Set<Long> THREE_COURSES = Set.of(10L, 11L, 12L);

    private static final List<Long> EXERCISES = List.of(100L, 101L, 102L);

    private PublicUsageStatisticsRepository repository;

    private ProfileService profileService;

    private PublicUsageStatisticsService service;

    @BeforeEach
    void setUp() {
        repository = mock(PublicUsageStatisticsRepository.class);
        profileService = mock(ProfileService.class);
        when(profileService.isLocalCIActive()).thenReturn(true);
        service = new PublicUsageStatisticsService(repository, profileService, Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(), BUILD_JOB_RETENTION_DAYS,
                CLOCK);
    }

    @Test
    void disabledModules_areOmittedInsteadOfShownAsZero() {
        givenOnlyTheNewestSemesterHasData();

        var semester = service.getUsageStatistics().semesters().getFirst();

        assertThat(semester.irisMessages()).isNull();
        assertThat(semester.tutorialGroups()).isNull();
        assertThat(semester.exams()).isNull();
        assertThat(semester.examRegistrations()).isNull();
        assertThat(semester.examParticipations()).isNull();
        assertThat(semester.competencies()).isNull();
    }

    @Test
    void staffAndLectureUnits_comeFromTheRepositoryForTheCoursesOfTheSemester() {
        givenOnlyTheNewestSemesterHasData();
        when(repository.summarizeStaff(THREE_COURSES)).thenReturn(new StaffUsageDTO(4, 11));
        when(repository.summarizeLectures(THREE_COURSES)).thenReturn(new LectureUsageDTO(5, 230));

        var semester = service.getUsageStatistics().semesters().getFirst();

        assertThat(semester.instructors()).isEqualTo(4);
        assertThat(semester.tutors()).isEqualTo(11);
        assertThat(semester.lectureUnits()).isEqualTo(230);
    }

    @Test
    void enrollments_areNotUniqueWhileStudentsAre() {
        givenOnlyTheNewestSemesterHasData();

        var semester = service.getUsageStatistics().semesters().getFirst();

        assertThat(semester.students()).isEqualTo(7);
        assertThat(semester.enrollments()).isEqualTo(19);
    }

    @Test
    void enabledModules_areCountedForTheCoursesOfTheSemester() {
        givenOnlyTheNewestSemesterHasData();
        var irisApi = mock(IrisUsageStatisticsApi.class);
        var tutorialGroupApi = mock(TutorialGroupUsageStatisticsApi.class);
        var examApi = mock(ExamUsageStatisticsApi.class);
        var competencyApi = mock(CompetencyUsageStatisticsApi.class);
        when(irisApi.countMessagesInCourses(THREE_COURSES)).thenReturn(120L);
        when(tutorialGroupApi.countTutorialGroups(THREE_COURSES)).thenReturn(9L);
        when(examApi.summarizeRealExams(THREE_COURSES)).thenReturn(new ExamStatisticsDTO(7, 640, 512));
        when(competencyApi.countCompetencies(THREE_COURSES)).thenReturn(21L);
        service = new PublicUsageStatisticsService(repository, profileService, Optional.of(irisApi), Optional.of(tutorialGroupApi), Optional.of(examApi),
                Optional.of(competencyApi), BUILD_JOB_RETENTION_DAYS, CLOCK);

        var semester = service.getUsageStatistics().semesters().getFirst();

        assertThat(semester.irisMessages()).isEqualTo(120);
        assertThat(semester.tutorialGroups()).isEqualTo(9);
        assertThat(semester.exams()).isEqualTo(7);
        assertThat(semester.examRegistrations()).isEqualTo(640);
        assertThat(semester.examParticipations()).isEqualTo(512);
        assertThat(semester.competencies()).isEqualTo(21);
    }

    @Test
    void eachModuleIsOmittedOnItsOwn_whileTheOtherOneIsStillPublished() {
        givenOnlyTheNewestSemesterHasData();
        var examApi = mock(ExamUsageStatisticsApi.class);
        var competencyApi = mock(CompetencyUsageStatisticsApi.class);
        when(examApi.summarizeRealExams(THREE_COURSES)).thenReturn(new ExamStatisticsDTO(0, 0, 0));
        when(competencyApi.countCompetencies(THREE_COURSES)).thenReturn(5L);

        service = new PublicUsageStatisticsService(repository, profileService, Optional.empty(), Optional.empty(), Optional.of(examApi), Optional.empty(), BUILD_JOB_RETENTION_DAYS,
                CLOCK);
        var onlyExams = service.getUsageStatistics().semesters().getFirst();
        // a module that is enabled without data publishes a real zero, not an absent value
        assertThat(onlyExams.exams()).isZero();
        assertThat(onlyExams.examRegistrations()).isZero();
        assertThat(onlyExams.examParticipations()).isZero();
        assertThat(onlyExams.competencies()).isNull();

        service = new PublicUsageStatisticsService(repository, profileService, Optional.empty(), Optional.empty(), Optional.empty(), Optional.of(competencyApi),
                BUILD_JOB_RETENTION_DAYS, CLOCK);
        var onlyCompetencies = service.getUsageStatistics().semesters().getFirst();
        assertThat(onlyCompetencies.exams()).isNull();
        assertThat(onlyCompetencies.examRegistrations()).isNull();
        assertThat(onlyCompetencies.competencies()).isEqualTo(5);
    }

    @Test
    void semesterBelowTheCourseThreshold_doesNotAskTheModulesForNumbers() {
        var examApi = mock(ExamUsageStatisticsApi.class);
        var competencyApi = mock(CompetencyUsageStatisticsApi.class);
        service = new PublicUsageStatisticsService(repository, profileService, Optional.empty(), Optional.empty(), Optional.of(examApi), Optional.of(competencyApi),
                BUILD_JOB_RETENTION_DAYS, CLOCK);

        assertThat(service.getUsageStatistics().semesters()).isEmpty();
        verifyNoInteractions(examApi, competencyApi);
    }

    @Test
    void communicationAndBuildNumbers_comeFromTheCoursesOfTheSemester() {
        givenOnlyTheNewestSemesterHasData();
        when(repository.summarizeCommunication(THREE_COURSES)).thenReturn(new CommunicationUsageDTO(10, 20, 12, 3));
        when(repository.summarizeFinishedBuildJobs(THREE_COURSES)).thenReturn(new BuildUsageDTO(100, 42.5));

        var semester = service.getUsageStatistics().semesters().getFirst();

        assertThat(semester.communication()).isEqualTo(new CommunicationUsageDTO(10, 20, 12, 3));
        assertThat(semester.builds()).isEqualTo(new BuildUsageDTO(100, 42.5));
    }

    @Test
    void withoutSuccessfulBuilds_theAverageDurationIsAbsent() {
        givenOnlyTheNewestSemesterHasData();
        when(repository.summarizeFinishedBuildJobs(THREE_COURSES)).thenReturn(new BuildUsageDTO(4, null));

        assertThat(service.getUsageStatistics().semesters().getFirst().builds().averageDurationSeconds()).isNull();
    }

    @Test
    void semesterThatStartedBeforeBuildJobsAreDeleted_hasNoBuildNumbers() {
        givenOnlyTheNewestSemesterHasData();
        when(repository.summarizeFinishedBuildJobs(THREE_COURSES)).thenReturn(new BuildUsageDTO(100, 42.5));
        // a retention period of zero days deletes every build job that is older than now, so no semester has all of its builds
        service = new PublicUsageStatisticsService(repository, profileService, Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(), 0, CLOCK);

        var semester = service.getUsageStatistics().semesters().getFirst();

        assertThat(semester.builds()).isNull();
        assertThat(semester.communication()).isNotNull();
        verify(repository, never()).summarizeFinishedBuildJobs(any());
    }

    @Test
    void withoutLocalCi_noBuildNumbersArePublishedBecauseOnlyLocalCiRecordsBuildJobs() {
        givenOnlyTheNewestSemesterHasData();
        when(repository.summarizeFinishedBuildJobs(THREE_COURSES)).thenReturn(new BuildUsageDTO(100, 42.5));
        when(profileService.isLocalCIActive()).thenReturn(false);

        var semester = service.getUsageStatistics().semesters().getFirst();

        assertThat(semester.builds()).isNull();
        assertThat(semester.communication()).isNotNull();
        verify(repository, never()).summarizeFinishedBuildJobs(any());
    }

    private void givenOnlyTheNewestSemesterHasData() {
        var now = ZonedDateTime.now(CLOCK);
        when(repository.findRealCourses(any(), any(), anyLong()))
                .thenReturn(List.of(new UsageCourseDTO(10, now, 5), new UsageCourseDTO(11, now, 7), new UsageCourseDTO(12, now, 7)));
        when(repository.findStudentIds(THREE_COURSES)).thenReturn(Set.of(1L, 3L, 4L, 5L, 6L, 7L, 8L));
        when(repository.findExercisesOfCourses(THREE_COURSES)).thenReturn(EXERCISES.stream().map(id -> new UsageExerciseDTO(id, ExerciseType.PROGRAMMING)).toList());
        when(repository.summarizeLectures(any())).thenReturn(new LectureUsageDTO(5, 0));
        when(repository.summarizeStaff(any())).thenReturn(new StaffUsageDTO(0, 0));
        when(repository.summarizeCommunication(any())).thenReturn(new CommunicationUsageDTO(0, 0, 0, 0));
    }

    @Test
    void separatesSemestersAtLocalMidnightAndSkipsSmallGroupsBeforeCounting() {
        givenOnlyTheNewestSemesterHasData();
        var zone = CLOCK.getZone();
        var current = UsageSemester.containing(LocalDate.now(CLOCK));
        var boundary = current.start(zone).withZoneSameInstant(ZoneOffset.UTC);
        var previous = boundary.minusSeconds(1);
        var older = current.previous().previous().start(zone);
        when(repository.findRealCourses(any(), any(), anyLong()))
                .thenReturn(List.of(new UsageCourseDTO(1, previous, 5), new UsageCourseDTO(2, previous, 6), new UsageCourseDTO(3, previous, 7), new UsageCourseDTO(10, boundary, 7),
                        new UsageCourseDTO(11, boundary, 7), new UsageCourseDTO(12, boundary, 7), new UsageCourseDTO(20, older, 8), new UsageCourseDTO(21, older, 9)));

        var semesters = service.getUsageStatistics().semesters();

        assertThat(semesters).extracting(UsageSemesterDTO::label).containsExactly(current.label(), current.previous().label());
        assertThat(semesters).extracting(UsageSemesterDTO::enrollments).containsExactly(21L, 18L);
        verify(repository, never()).findStudentIds(Set.of(20L, 21L));
        verify(repository, times(2)).findStudentIds(any());
        verify(repository).countSubmissionsByStudent(any());
    }

    @Test
    void withholdsOnlyTheAffectedSemesterWhenACourseDropsBelowFiveStudentsDuringAggregation() {
        givenOnlyTheNewestSemesterHasData();
        var current = UsageSemester.containing(LocalDate.now(CLOCK));
        var now = ZonedDateTime.now(CLOCK);
        var previous = current.start(CLOCK.getZone()).minusSeconds(1);
        var courses = List.of(new UsageCourseDTO(1, previous, 5), new UsageCourseDTO(2, previous, 6), new UsageCourseDTO(3, previous, 7), new UsageCourseDTO(10, now, 5),
                new UsageCourseDTO(11, now, 7), new UsageCourseDTO(12, now, 7));
        when(repository.findRealCourses(any(), any(), anyLong())).thenReturn(courses).thenReturn(courses.subList(1, courses.size()));

        var semesters = service.getUsageStatistics().semesters();

        assertThat(semesters).extracting(UsageSemesterDTO::label).containsExactly(current.label());
        verify(repository, times(2)).findRealCourses(any(), any(), anyLong());
        verify(repository).findStudentIds(Set.of(1L, 2L, 3L));
    }

    @Test
    void withholdsAMixedEnrollmentTotalEvenWhenEveryCourseStillQualifies() {
        givenOnlyTheNewestSemesterHasData();
        var now = ZonedDateTime.now(CLOCK);
        var second = new UsageCourseDTO(11, now, 7);
        var third = new UsageCourseDTO(12, now, 7);
        when(repository.findRealCourses(any(), any(), anyLong())).thenReturn(List.of(new UsageCourseDTO(10, now, 6), second, third))
                .thenReturn(List.of(new UsageCourseDTO(10, now, 5), second, third));

        assertThat(service.getUsageStatistics().semesters()).isEmpty();
    }

    @Test
    void semestersWithoutEnoughCourses_areNotPublished() {
        var statistics = service.getUsageStatistics();

        assertThat(statistics.semesters()).isEmpty();
        assertThat(statistics.generatedAt()).isEqualTo(CLOCK.instant());
    }

    @Test
    void semesterBelowTheCourseThreshold_doesNotRunTheExpensiveQueries() {
        assertThat(THREE_COURSES).hasSize(PublicUsageStatisticsService.MIN_COURSES_PER_SEMESTER);
        when(repository.findRealCourses(any(), any(), anyLong()))
                .thenReturn(List.of(new UsageCourseDTO(1, ZonedDateTime.now(CLOCK), 6), new UsageCourseDTO(2, ZonedDateTime.now(CLOCK), 5)));

        service.getUsageStatistics();

        verify(repository, never()).countSubmissionsByStudent(any());
        verify(repository, never()).findStudentIds(any());
    }

    @Test
    void onlySubmissionsOfCountedStudentsAndTeamsArePublished() {
        givenOnlyTheNewestSemesterHasData();
        // 2 is a test user or staff member: not among the students, so neither the person nor the 7 submissions count
        when(repository.countSubmissionsByStudent(EXERCISES)).thenReturn(List.of(new StudentSubmissionCountDTO(1L, 10), new StudentSubmissionCountDTO(2L, 7),
                new StudentSubmissionCountDTO(3L, 20), new StudentSubmissionCountDTO(null, 4)));

        var semester = service.getUsageStatistics().semesters().getFirst();

        assertThat(semester.courses()).isEqualTo(3);
        assertThat(semester.students()).isEqualTo(7);
        assertThat(semester.activeStudents()).isEqualTo(2);
        assertThat(semester.submissions()).isEqualTo(34);
        assertThat(semester.lectures()).isEqualTo(5);
    }

    @Test
    void publishedSemester_hasEveryExerciseType() {
        givenOnlyTheNewestSemesterHasData();

        UsageSemesterDTO semester = service.getUsageStatistics().semesters().getFirst();

        assertThat(semester.activeStudents()).isZero();
        assertThat(semester.exercisesByType()).containsOnlyKeys("text", "programming", "modeling", "file-upload", "quiz").containsEntry("programming", 3L).containsEntry("quiz",
                0L);
    }

    @Test
    void manyExercises_areQueriedInChunksAndTheCountsAreSummedPerStudent() {
        givenOnlyTheNewestSemesterHasData();
        var manyExercises = LongStream.rangeClosed(1, PublicUsageStatisticsService.EXERCISE_IDS_PER_QUERY + 1L).mapToObj(id -> new UsageExerciseDTO(id, ExerciseType.TEXT))
                .toList();
        when(repository.findExercisesOfCourses(THREE_COURSES)).thenReturn(manyExercises);
        when(repository.countSubmissionsByStudent(any())).thenReturn(List.of(new StudentSubmissionCountDTO(1L, 3), new StudentSubmissionCountDTO(null, 1)))
                .thenReturn(List.of(new StudentSubmissionCountDTO(1L, 4)));

        var semester = service.getUsageStatistics().semesters().getFirst();

        verify(repository, times(2)).countSubmissionsByStudent(any());
        assertThat(semester.activeStudents()).isEqualTo(1);
        assertThat(semester.submissions()).isEqualTo(8);
    }

    @Test
    void checksTheReportingWindowOnlyOnceWhenNothingQualifies() {
        service.getUsageStatistics();

        var semesters = UsageSemester.lastSemesters(LocalDate.now(CLOCK), PublicUsageStatisticsService.NUMBER_OF_SEMESTERS);
        var zone = CLOCK.getZone();
        verify(repository).findRealCourses(semesters.getLast().start(zone), semesters.getFirst().end(zone), PublicUsageStatisticsService.MIN_STUDENTS_PER_COURSE);
    }
}
