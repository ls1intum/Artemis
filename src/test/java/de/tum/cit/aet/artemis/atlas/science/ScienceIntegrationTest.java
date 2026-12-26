package de.tum.cit.aet.artemis.atlas.science;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.function.IntPredicate;
import java.util.stream.Collectors;
import java.util.stream.LongStream;
import java.util.stream.Stream;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.domain.PageRequest;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.util.LinkedMultiValueMap;

import de.tum.cit.aet.artemis.atlas.AbstractAtlasIntegrationTest;
import de.tum.cit.aet.artemis.atlas.domain.science.ScienceCourseConsent;
import de.tum.cit.aet.artemis.atlas.domain.science.ScienceEvent;
import de.tum.cit.aet.artemis.atlas.domain.science.ScienceEventType;
import de.tum.cit.aet.artemis.atlas.dto.ScienceConsentUpdateDTO;
import de.tum.cit.aet.artemis.atlas.dto.ScienceCourseConsentDTO;
import de.tum.cit.aet.artemis.atlas.dto.ScienceEnabledCourseDTO;
import de.tum.cit.aet.artemis.atlas.dto.ScienceEventDTO;
import de.tum.cit.aet.artemis.atlas.dto.ScienceResearchExportAuditDTO;
import de.tum.cit.aet.artemis.atlas.dto.ScienceResearchExportRequestDTO;
import de.tum.cit.aet.artemis.atlas.repository.ScienceCourseConsentRepository;
import de.tum.cit.aet.artemis.atlas.repository.ScienceEnabledCourseRepository;
import de.tum.cit.aet.artemis.atlas.repository.ScienceResearchExportAuditRepository;
import de.tum.cit.aet.artemis.atlas.service.ScienceCourseService;
import de.tum.cit.aet.artemis.core.domain.CourseRole;
import de.tum.cit.aet.artemis.core.exception.BadRequestAlertException;
import de.tum.cit.aet.artemis.core.service.feature.Feature;
import de.tum.cit.aet.artemis.core.test_repository.UserCourseRoleTestRepository;
import de.tum.cit.aet.artemis.course.domain.Course;
import de.tum.cit.aet.artemis.course.dto.CourseForRoleAssignmentDTO;
import de.tum.cit.aet.artemis.exercise.util.AsyncDeletionTestUtilService;

class ScienceIntegrationTest extends AbstractAtlasIntegrationTest {

    private static final String TEST_PREFIX = "scienceintegration";

    private Course course;

    @Autowired
    private UserCourseRoleTestRepository userCourseRoleRepository;

    @Autowired
    private ScienceCourseService scienceCourseService;

    @Autowired
    private ScienceResearchExportAuditRepository scienceResearchExportAuditRepository;

    @Autowired
    private ScienceCourseConsentRepository scienceCourseConsentRepository;

    @Autowired
    private ScienceEnabledCourseRepository scienceEnabledCourseRepository;

    @Autowired
    private AsyncDeletionTestUtilService asyncDeletionTestUtilService;

    @BeforeEach
    void enableFeatureToggle() {
        featureToggleService.enableFeature(Feature.Science);
        userUtilService.addUsers(TEST_PREFIX, 1, 0, 0, 0);
        course = courseUtilService.addEnrolledEmptyCourse(TEST_PREFIX);
    }

    @AfterEach
    void disableFeatureToggle() {
        featureToggleService.disableFeature(Feature.Science);
    }

    private void sendPutRequest(ScienceEventDTO event) throws Exception {
        request.put("/api/atlas/science", event, HttpStatus.OK);
    }

    @ParameterizedTest
    @EnumSource(value = ScienceEventType.class, names = { "SCIENCE__OPT_IN", "SCIENCE__OPT_OUT", "SCIENCE__DATA_DELETED" }, mode = EnumSource.Mode.EXCLUDE)
    @WithMockUser(username = TEST_PREFIX + "student1")
    void testLogEventOfType(ScienceEventType type) throws Exception {
        scienceCourseService.enableCourse(course.getId());
        scienceCourseService.saveConsentForCurrentUser(course.getId(), true);

        final var event = new ScienceEventDTO(type, 3L, course.getId());
        sendPutRequest(event);
        final var loggedEvents = scienceEventRepository.findAllByType(type).stream().filter(scienceEvent -> course.getId().equals(scienceEvent.getCourseId())).toList();
        assertThat(loggedEvents).hasSize(1);
        final var loggedEvent = loggedEvents.stream().findFirst().get();
        final var principal = SecurityContextHolder.getContext().getAuthentication().getName();
        assertThat(loggedEvent.getIdentity()).isEqualTo(principal);
        assertThat(loggedEvent.getType()).isEqualTo(type);
        assertThat(loggedEvent.getResourceId()).isEqualTo(event.resourceId());
        assertThat(loggedEvent.getCourseId()).isEqualTo(course.getId());
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1")
    void testDoesNotLogWithoutConsent() throws Exception {
        scienceCourseService.enableCourse(course.getId());

        final var event = new ScienceEventDTO(ScienceEventType.EXERCISE__OPEN, 3L, course.getId());
        sendPutRequest(event);
        assertThat(
                scienceEventRepository.findAllByType(ScienceEventType.EXERCISE__OPEN).stream().filter(scienceEvent -> course.getId().equals(scienceEvent.getCourseId())).toList())
                .isEmpty();
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1")
    void testDoesNotLogClientSuppliedAuditEvent() throws Exception {
        scienceCourseService.enableCourse(course.getId());
        // Consented first, so that the consent gate would let the event through: only the audit-type guard may stop it.
        scienceCourseService.saveConsentForCurrentUser(course.getId(), true);

        final var event = new ScienceEventDTO(ScienceEventType.SCIENCE__OPT_IN, course.getId(), course.getId());
        sendPutRequest(event);

        assertThat(markersOfType(ScienceEventType.SCIENCE__OPT_IN)).hasSize(1);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1")
    void testLogsInitialOptOutDecision() {
        scienceCourseService.enableCourse(course.getId());

        scienceCourseService.saveConsentForCurrentUser(course.getId(), false);

        final var loggedEvents = scienceEventRepository.findAllByType(ScienceEventType.SCIENCE__OPT_OUT).stream()
                .filter(scienceEvent -> course.getId().equals(scienceEvent.getCourseId())).toList();
        assertThat(loggedEvents).hasSize(1);
        final var loggedEvent = loggedEvents.stream().findFirst().get();
        assertThat(loggedEvent.getIdentity()).isEqualTo(TEST_PREFIX + "student1");
        assertThat(loggedEvent.getCourseId()).isEqualTo(course.getId());
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1")
    void testDeleteScienceDataOnlyLogsAuditEventWhenDataWasDeleted() {
        scienceCourseService.enableCourse(course.getId());
        scienceCourseService.saveConsentForCurrentUser(course.getId(), true);

        ScienceEvent scienceEvent = new ScienceEvent();
        scienceEvent.setIdentity(TEST_PREFIX + "student1");
        scienceEvent.setTimestamp(ZonedDateTime.now());
        scienceEvent.setType(ScienceEventType.EXERCISE__OPEN);
        scienceEvent.setResourceId(3L);
        scienceEvent.setCourseId(course.getId());
        scienceEvent = scienceEventRepository.save(scienceEvent);

        scienceCourseService.deleteScienceDataForCurrentUser(course.getId());
        scienceCourseService.deleteScienceDataForCurrentUser(course.getId());

        assertThat(scienceEventRepository.existsById(scienceEvent.getId())).isFalse();
        assertThat(scienceEventRepository.findAllByType(ScienceEventType.SCIENCE__DATA_DELETED).stream()
                .filter(scienceEventEntry -> course.getId().equals(scienceEventEntry.getCourseId())).toList()).hasSize(1);
        // The consent decision is part of the retained audit trail, not of the deleted interaction data.
        assertThat(markersOfType(ScienceEventType.SCIENCE__OPT_IN)).hasSize(1);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1")
    void testConcurrentIdenticalDecisionsStoreOneConsentAndOneMarker() throws Exception {
        // A double click sends the same first decision twice: without the course lock both requests found no consent and
        // inserted one each, and both recorded the decision on the timeline.
        scienceCourseService.enableCourse(course.getId());

        decideConcurrently(request -> true);

        assertThat(consentsOfStudent()).singleElement().satisfies(consent -> assertThat(consent.isActive()).isTrue());
        assertThat(markersOfType(ScienceEventType.SCIENCE__OPT_IN)).hasSize(1);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1")
    void testConcurrentOppositeDecisionsEndWithTheMarkerOfTheStoredDecision() throws Exception {
        // Without the course lock an opt-in and an opt-out could store the one and record the other last, leaving the
        // consent active while the timeline says the student withdrew.
        scienceCourseService.enableCourse(course.getId());

        decideConcurrently(request -> request % 2 == 0);

        var consent = assertThat(consentsOfStudent()).singleElement().actual();
        var latestDecision = scienceCourseConsentRepository
                .findLatestDecisionTypes(TEST_PREFIX + "student1", course.getId(), ScienceEventType.CONSENT_DECISION_EVENT_TYPES, PageRequest.ofSize(1)).getFirst();
        assertThat(latestDecision).isEqualTo(consent.isActive() ? ScienceEventType.SCIENCE__OPT_IN : ScienceEventType.SCIENCE__OPT_OUT);
    }

    /**
     * Sends eight decisions of the current student for the course at the same time.
     *
     * @param active whether the decision with the given index opts in
     */
    private void decideConcurrently(IntPredicate active) throws Exception {
        int requests = 8;
        SecurityContext securityContext = SecurityContextHolder.getContext();
        var executor = Executors.newFixedThreadPool(requests);
        var start = new CountDownLatch(1);
        try {
            var futures = new ArrayList<Future<?>>();
            for (int request = 0; request < requests; request++) {
                boolean decision = active.test(request);
                futures.add(executor.submit(() -> {
                    start.await();
                    // the service reads the student from the security context, which is per thread
                    SecurityContextHolder.setContext(securityContext);
                    try {
                        scienceCourseService.saveConsentForCurrentUser(course.getId(), decision);
                    }
                    finally {
                        SecurityContextHolder.clearContext();
                    }
                    return null;
                }));
            }
            start.countDown();
            for (var future : futures) {
                future.get(30, TimeUnit.SECONDS);
            }
        }
        finally {
            executor.shutdownNow();
        }
    }

    private List<ScienceCourseConsent> consentsOfStudent() {
        long studentId = userUtilService.getUserByLogin(TEST_PREFIX + "student1").getId();
        return scienceCourseConsentRepository.findAllByUserIdAndCourseIdIn(studentId, Set.of(course.getId()));
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1")
    void testRecordsOneMarkerPerConsentDecision() {
        scienceCourseService.enableCourse(course.getId());

        scienceCourseService.saveConsentForCurrentUser(course.getId(), true);
        scienceCourseService.saveConsentForCurrentUser(course.getId(), false);
        scienceCourseService.saveConsentForCurrentUser(course.getId(), true);

        assertThat(markersOfType(ScienceEventType.SCIENCE__OPT_IN)).hasSize(2);
        assertThat(markersOfType(ScienceEventType.SCIENCE__OPT_OUT)).hasSize(1);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1")
    void testSavingTheSameDecisionAgainRecordsNoSecondMarker() {
        // The decision is compared against the last recorded marker rather than against the consent row, so re-saving a
        // decision is a no-op for the timeline - and a marker lost to a failed write is repaired by the next save.
        scienceCourseService.enableCourse(course.getId());

        scienceCourseService.saveConsentForCurrentUser(course.getId(), true);
        scienceCourseService.saveConsentForCurrentUser(course.getId(), true);

        assertThat(markersOfType(ScienceEventType.SCIENCE__OPT_IN)).hasSize(1);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1")
    void testRepairsAMarkerThatWasNeverRecorded() {
        // Stands in for the write that failed after the consent row committed: the consent says opted out, the timeline
        // has never said so. Saving the same decision again has to record it rather than conclude nothing changed.
        scienceCourseService.enableCourse(course.getId());
        scienceCourseService.saveConsentForCurrentUser(course.getId(), false);
        scienceEventRepository.deleteAll(markersOfType(ScienceEventType.SCIENCE__OPT_OUT));
        assertThat(markersOfType(ScienceEventType.SCIENCE__OPT_OUT)).isEmpty();

        scienceCourseService.saveConsentForCurrentUser(course.getId(), false);

        assertThat(markersOfType(ScienceEventType.SCIENCE__OPT_OUT)).hasSize(1);
    }

    private List<ScienceEvent> markersOfType(ScienceEventType type) {
        return scienceEventRepository.findAllByType(type).stream().filter(scienceEvent -> course.getId().equals(scienceEvent.getCourseId())).toList();
    }

    @Test
    @WithMockUser(username = "admin", roles = "ADMIN")
    void testGetEnabledCourseHistoryLoadsCourseData() {
        scienceCourseService.enableCourse(course.getId());

        var enabledCourseHistory = scienceCourseService.getEnabledCourseHistory();

        assertThat(enabledCourseHistory).anySatisfy(enabledCourse -> {
            assertThat(enabledCourse.courseId()).isEqualTo(course.getId());
            assertThat(enabledCourse.courseTitle()).isEqualTo(course.getTitle());
            assertThat(enabledCourse.courseShortName()).isEqualTo(course.getShortName());
        });
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1")
    void testGetConsentsForCurrentUserLoadsCourseData() {
        scienceCourseService.enableCourse(course.getId());
        scienceCourseService.saveConsentForCurrentUser(course.getId(), true);

        var consents = scienceCourseService.getConsentsForCurrentUser();

        assertThat(consents).anySatisfy(consent -> {
            assertThat(consent.courseId()).isEqualTo(course.getId());
            assertThat(consent.courseTitle()).isEqualTo(course.getTitle());
            assertThat(consent.courseShortName()).isEqualTo(course.getShortName());
        });
    }

    @Test
    @WithMockUser(username = "admin", roles = "ADMIN")
    void testEnableAndDisableCourseReturnCourseData() {
        // Regression: save() on a detached entry merges, and the managed copy it returns carries an uninitialized
        // proxy for course. Reading the title off it threw outside the session, so the admin saw an error for a write
        // that had in fact succeeded.
        var enabled = scienceCourseService.enableCourse(course.getId());
        assertThat(enabled.active()).isTrue();
        assertThat(enabled.courseTitle()).isEqualTo(course.getTitle());
        assertThat(enabled.courseShortName()).isEqualTo(course.getShortName());

        var disabled = scienceCourseService.disableCourse(course.getId());
        assertThat(disabled.active()).isFalse();
        assertThat(disabled.courseTitle()).isEqualTo(course.getTitle());
        assertThat(disabled.courseShortName()).isEqualTo(course.getShortName());

        var reEnabled = scienceCourseService.enableCourse(course.getId());
        assertThat(reEnabled.active()).isTrue();
        assertThat(reEnabled.courseTitle()).isEqualTo(course.getTitle());
    }

    @Test
    @WithMockUser(username = "admin", roles = "ADMIN")
    void testCreateResearchExportWithoutDateRange() throws Exception {
        // Regression: the export filtered the optional date range with `(:from IS NULL OR ...)`. PostgreSQL cannot
        // infer a type for a parameter whose only use is `? IS NULL`, so every export failed with a 500 - most
        // obviously the one that leaves the range out entirely.
        persistEvent(ScienceEventType.SCIENCE__OPT_IN, ZonedDateTime.now().minusDays(2));
        ScienceEvent scienceEvent = persistEvent(ScienceEventType.EXERCISE__OPEN, ZonedDateTime.now().minusDays(1));

        var export = scienceCourseService.createResearchExport(new ScienceResearchExportRequestDTO(Set.of(course.getId()), null, null, null, "Regression study"));

        try {
            List<String> lines = Files.readAllLines(export.path(), StandardCharsets.UTF_8);
            assertThat(lines.getFirst()).isEqualTo("identity,timestamp,event_type,course_id,resource_id");
            // The opt-in marker is exported alongside the interaction: it is what tells the researcher when collection
            // was permitted, which is the difference between "did not interact" and "did not agree to be measured".
            assertThat(lines).hasSize(3);
            // The identity is pseudonymized per export, so the login must not appear in the file.
            assertThat(lines).noneMatch(line -> line.contains(scienceEvent.getIdentity()));
            assertThat(lines).anyMatch(line -> line.contains(ScienceEventType.EXERCISE__OPEN.name()) && line.contains(String.valueOf(course.getId())));
            assertThat(export.fileChecksum()).isNotBlank();
            assertThat(export.contentLength()).isEqualTo(Files.size(export.path()));
        }
        finally {
            Files.deleteIfExists(export.path());
        }

        assertThat(scienceResearchExportAuditRepository.findAllByOrderByCreatedDateDesc()).anySatisfy(audit -> {
            assertThat(audit.getPurpose()).isEqualTo("Regression study");
            assertThat(audit.getFilter().courseIds()).containsExactly(course.getId());
            assertThat(audit.getFileChecksum()).isEqualTo(export.fileChecksum());
        });
    }

    @Test
    @WithMockUser(username = "admin", roles = "ADMIN")
    void testCreateResearchExportPagesThroughEveryCourse() throws Exception {
        // More events than fit on one page, all at the same time so that only the id tie-breaker advances the keyset,
        // and a second course: the export pages one course at a time, and neither a page boundary nor a course switch
        // may drop or repeat a row. Distinct resource ids make every line unique.
        Course secondCourse = courseUtilService.addEnrolledEmptyCourse(TEST_PREFIX);
        ZonedDateTime eventTime = ZonedDateTime.now().minusDays(1);
        List<ScienceEvent> events = new ArrayList<>();
        events.add(newEvent(course.getId(), ScienceEventType.SCIENCE__OPT_IN, eventTime.minusHours(1), 0L));
        events.add(newEvent(secondCourse.getId(), ScienceEventType.SCIENCE__OPT_IN, eventTime.minusHours(1), 0L));
        for (long resourceId = 1; resourceId <= 1001; resourceId++) {
            events.add(newEvent(course.getId(), ScienceEventType.EXERCISE__OPEN, eventTime, resourceId));
        }
        events.add(newEvent(secondCourse.getId(), ScienceEventType.EXERCISE__OPEN, eventTime, 1L));
        scienceEventRepository.saveAll(events);

        var export = scienceCourseService.createResearchExport(new ScienceResearchExportRequestDTO(Set.of(course.getId(), secondCourse.getId()), null, null, null, "Paged study"));

        try {
            List<String> rows = Files.readAllLines(export.path(), StandardCharsets.UTF_8).stream().skip(1).toList();
            assertThat(rows).hasSize(events.size()).doesNotHaveDuplicates();
            // The CSV has no id column, so the order shows in the resource ids: the first course's marker, its events in
            // keyset order across the page boundary, then the second course.
            List<Long> expectedCourseIds = new ArrayList<>();
            List<Long> expectedResourceIds = new ArrayList<>();
            LongStream.rangeClosed(0, 1001).forEach(resourceId -> {
                expectedCourseIds.add(course.getId());
                expectedResourceIds.add(resourceId);
            });
            expectedCourseIds.addAll(List.of(secondCourse.getId(), secondCourse.getId()));
            expectedResourceIds.addAll(List.of(0L, 1L));
            assertThat(rows).extracting(row -> Long.parseLong(row.split(",")[3])).containsExactlyElementsOf(expectedCourseIds);
            assertThat(rows).extracting(row -> Long.parseLong(row.split(",")[4])).containsExactlyElementsOf(expectedResourceIds);
        }
        finally {
            Files.deleteIfExists(export.path());
        }
    }

    @Test
    @WithMockUser(username = "admin", roles = "ADMIN")
    void testCreateResearchExportAppliesDateRangeAndEventTypeFilters() throws Exception {
        persistEvent(ScienceEventType.SCIENCE__OPT_IN, ZonedDateTime.now().minusDays(20));
        persistEvent(ScienceEventType.EXERCISE__OPEN, ZonedDateTime.now().minusDays(10));
        persistEvent(ScienceEventType.EXERCISE__OPEN, ZonedDateTime.now().minusDays(1));
        persistEvent(ScienceEventType.LECTURE__OPEN, ZonedDateTime.now().minusDays(1));

        var exportRequest = new ScienceResearchExportRequestDTO(Set.of(course.getId()), ZonedDateTime.now().minusDays(2), ZonedDateTime.now(),
                Set.of(ScienceEventType.EXERCISE__OPEN), "Filtered study");
        var export = scienceCourseService.createResearchExport(exportRequest);

        try {
            List<String> lines = Files.readAllLines(export.path(), StandardCharsets.UTF_8);
            assertThat(lines).hasSize(2);
            assertThat(lines.get(1)).contains(ScienceEventType.EXERCISE__OPEN.name());
        }
        finally {
            Files.deleteIfExists(export.path());
        }
    }

    @Test
    @WithMockUser(username = "admin", roles = "ADMIN")
    void testCreateResearchExportWritesHeaderOnlyWhenNothingMatches() throws Exception {
        var export = scienceCourseService.createResearchExport(new ScienceResearchExportRequestDTO(Set.of(course.getId()), null, null, null, "Empty study"));

        try {
            assertThat(Files.readAllLines(export.path(), StandardCharsets.UTF_8)).containsExactly("identity,timestamp,event_type,course_id,resource_id");
        }
        finally {
            Files.deleteIfExists(export.path());
        }
    }

    @Test
    @WithMockUser(username = "admin", roles = "ADMIN")
    void testCreateResearchExportExcludesDataCollectedWithoutAConsentDecision() throws Exception {
        // The migration backfills course ids onto events recorded before course-level consent existed, so that a
        // student can delete them per course. Naming the course must not be enough to export them: the former global
        // setting was never consulted by the server, so nothing about those rows records an agreement to be measured.
        persistEvent(ScienceEventType.SCIENCE__OPT_IN, ZonedDateTime.now().minusDays(2));
        persistEvent(ScienceEventType.EXERCISE__OPEN, ZonedDateTime.now().minusDays(1));
        ScienceEvent legacyEvent = persistEventFor(TEST_PREFIX + "student2", ScienceEventType.EXERCISE__OPEN, ZonedDateTime.now().minusDays(1));

        var export = scienceCourseService.createResearchExport(new ScienceResearchExportRequestDTO(Set.of(course.getId()), null, null, null, "Consent-gated study"));

        try {
            // Two events for two students, only one of whom ever decided, plus that student's marker: one identity with
            // both of its rows, and none for the student without a decision.
            assertThat(eventTypesPerIdentity(export.path()).values()).singleElement()
                    .satisfies(types -> assertThat(types).containsExactlyInAnyOrder(ScienceEventType.SCIENCE__OPT_IN.name(), ScienceEventType.EXERCISE__OPEN.name()));
            assertThat(scienceEventRepository.existsById(legacyEvent.getId())).isTrue();
        }
        finally {
            Files.deleteIfExists(export.path());
        }
    }

    @Test
    @WithMockUser(username = "admin", roles = "ADMIN")
    void testCreateResearchExportExcludesDataCollectedBeforeTheDecision() throws Exception {
        // A decision has to predate the event it covers. Asking only whether a decision exists would let a student with
        // backfilled history admit all of it to the export by declining, which is the opposite of what declining means.
        persistEvent(ScienceEventType.EXERCISE__OPEN, ZonedDateTime.now().minusDays(10));
        persistEvent(ScienceEventType.SCIENCE__OPT_OUT, ZonedDateTime.now().minusDays(2));

        var export = scienceCourseService.createResearchExport(new ScienceResearchExportRequestDTO(Set.of(course.getId()), null, null, null, "Declined study"));

        try {
            // The refusal itself is exported - it is what distinguishes "did not interact" from "did not agree" - but
            // nothing collected before it is.
            assertThat(eventTypesPerIdentity(export.path()).values()).singleElement()
                    .satisfies(types -> assertThat(types).containsExactly(ScienceEventType.SCIENCE__OPT_OUT.name()));
        }
        finally {
            Files.deleteIfExists(export.path());
        }
    }

    @Test
    @WithMockUser(username = "admin", roles = "ADMIN")
    void testFindsCoursesForSelectionByShortName() throws Exception {
        var selectableCourses = request.getList("/api/atlas/admin/science/selectable-courses?searchTerm=" + course.getShortName(), HttpStatus.OK, CourseForRoleAssignmentDTO.class);

        assertThat(selectableCourses).anySatisfy(selectableCourse -> {
            assertThat(selectableCourse.id()).isEqualTo(course.getId());
            assertThat(selectableCourse.title()).isEqualTo(course.getTitle());
            assertThat(selectableCourse.shortName()).isEqualTo(course.getShortName());
        });
    }

    @Test
    @WithMockUser(username = "admin", roles = "ADMIN")
    void testFindsNoCourseForSelectionWithoutASearchTerm() throws Exception {
        // Bounded on purpose: offering every course at once is what the search replaced.
        var selectableCourses = request.getList("/api/atlas/admin/science/selectable-courses", HttpStatus.OK, CourseForRoleAssignmentDTO.class);

        assertThat(selectableCourses).isEmpty();
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1")
    void testRefusesTheCourseSelectionToNonAdmins() throws Exception {
        request.get("/api/atlas/admin/science/selectable-courses", HttpStatus.FORBIDDEN, List.class);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1")
    void testDoesNotLogAfterTheCourseIsDisabled() throws Exception {
        scienceCourseService.enableCourse(course.getId());
        scienceCourseService.saveConsentForCurrentUser(course.getId(), true);
        scienceCourseService.disableCourse(course.getId());

        sendPutRequest(new ScienceEventDTO(ScienceEventType.EXERCISE__OPEN, 3L, course.getId()));

        assertThat(markersOfType(ScienceEventType.EXERCISE__OPEN)).isEmpty();
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1")
    void testRejectsConsentForACourseTheStudentCannotAccess() throws Exception {
        Course foreignCourse = courseUtilService.addEmptyCourse();
        scienceCourseService.enableCourse(foreignCourse.getId());

        request.put("/api/atlas/science/courses/" + foreignCourse.getId() + "/consent", new ScienceConsentUpdateDTO(true), HttpStatus.FORBIDDEN);
        request.delete("/api/atlas/science/courses/" + foreignCourse.getId() + "/data", HttpStatus.FORBIDDEN);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1")
    void testRejectsConsentForACourseThatDoesNotCollectScienceData() throws Exception {
        request.put("/api/atlas/science/courses/" + course.getId() + "/consent", new ScienceConsentUpdateDTO(true), HttpStatus.BAD_REQUEST);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1")
    void testRefusesTheResearchExportToNonAdmins() throws Exception {
        request.postWithoutLocation("/api/atlas/admin/science/exports", new ScienceResearchExportRequestDTO(Set.of(course.getId()), null, null, null, "Not mine"),
                HttpStatus.FORBIDDEN, null);
        request.put("/api/atlas/admin/science/courses/" + course.getId(), null, HttpStatus.FORBIDDEN);
    }

    @Test
    @WithMockUser(username = "admin", roles = "ADMIN")
    void testRejectsAnExportWhoseDateRangeReadsBackwards() throws Exception {
        var exportRequest = new ScienceResearchExportRequestDTO(Set.of(course.getId()), ZonedDateTime.now(), ZonedDateTime.now().minusDays(1), null, "Backwards range");

        assertThatThrownBy(() -> scienceCourseService.createResearchExport(exportRequest)).isInstanceOf(BadRequestAlertException.class)
                .hasMessageContaining("start date must be before the end date");
    }

    @Test
    @WithMockUser(username = "admin", roles = "ADMIN")
    void testRejectsAnExportThatAsksForNoEventTypes() throws Exception {
        // Omitting the filter means every type, so an explicitly empty one must not quietly mean the same thing.
        var exportRequest = new ScienceResearchExportRequestDTO(Set.of(course.getId()), null, null, Set.of(), "No types");

        assertThatThrownBy(() -> scienceCourseService.createResearchExport(exportRequest)).isInstanceOf(BadRequestAlertException.class)
                .hasMessageContaining("at least one event type");
    }

    @Test
    @WithMockUser(username = "admin", roles = "ADMIN")
    void testRejectsAnExportWithoutAPurpose() throws Exception {
        // Validated at the boundary rather than at the audit insert: the CSV is generated before the audit is written,
        // so a request that cannot be audited must not get as far as producing one.
        request.postWithoutLocation("/api/atlas/admin/science/exports", new ScienceResearchExportRequestDTO(Set.of(course.getId()), null, null, null, " "), HttpStatus.BAD_REQUEST,
                null);
        request.postWithoutLocation("/api/atlas/admin/science/exports", new ScienceResearchExportRequestDTO(Set.of(), null, null, null, "No courses"), HttpStatus.BAD_REQUEST,
                null);
    }

    @Test
    @WithMockUser(username = "admin", roles = "ADMIN")
    void testRejectsAnExportWithANullCourse() throws Exception {
        // A null element used to pass validation, have the whole CSV generated and only then fail while the audit was
        // built, leaving an unaudited export behind.
        Set<Long> courseIds = new HashSet<>(Arrays.asList(course.getId(), null));
        request.postWithoutLocation("/api/atlas/admin/science/exports", new ScienceResearchExportRequestDTO(courseIds, null, null, null, "Null course"), HttpStatus.BAD_REQUEST,
                null);
    }

    private static ScienceEvent newEvent(long courseId, ScienceEventType type, ZonedDateTime timestamp, long resourceId) {
        ScienceEvent scienceEvent = new ScienceEvent();
        scienceEvent.setIdentity(TEST_PREFIX + "student1");
        scienceEvent.setTimestamp(timestamp);
        scienceEvent.setType(type);
        scienceEvent.setResourceId(resourceId);
        scienceEvent.setCourseId(courseId);
        return scienceEvent;
    }

    private ScienceEvent persistEvent(ScienceEventType type, ZonedDateTime timestamp) {
        return persistEventFor(TEST_PREFIX + "student1", type, timestamp);
    }

    private ScienceEvent persistEventFor(String identity, ScienceEventType type, ZonedDateTime timestamp) {
        ScienceEvent scienceEvent = new ScienceEvent();
        scienceEvent.setIdentity(identity);
        scienceEvent.setTimestamp(timestamp);
        scienceEvent.setType(type);
        scienceEvent.setResourceId(3L);
        scienceEvent.setCourseId(course.getId());
        return scienceEventRepository.save(scienceEvent);
    }

    @Test
    @WithMockUser(username = "admin", roles = "ADMIN")
    void testDeleteCourseDeletesScienceEvents() throws Exception {
        ScienceEvent scienceEvent = new ScienceEvent();
        scienceEvent.setIdentity(TEST_PREFIX + "student1");
        scienceEvent.setTimestamp(ZonedDateTime.now());
        scienceEvent.setType(ScienceEventType.EXERCISE__OPEN);
        scienceEvent.setResourceId(3L);
        scienceEvent.setCourseId(course.getId());
        scienceEvent = scienceEventRepository.save(scienceEvent);

        request.delete("/api/admin/courses/" + course.getId(), HttpStatus.ACCEPTED);
        asyncDeletionTestUtilService.awaitCourseDeletion(course.getId());

        assertThat(scienceEventRepository.existsById(scienceEvent.getId())).isFalse();
    }

    @Test
    @WithMockUser(username = "admin", roles = "ADMIN")
    void testDeleteCourseDeletesEnablementAndConsentButKeepsTheExportAudit() throws Exception {
        scienceCourseService.enableCourse(course.getId());
        userUtilService.changeUser(TEST_PREFIX + "student1");
        scienceCourseService.saveConsentForCurrentUser(course.getId(), true);
        userUtilService.changeUser("admin");
        var export = scienceCourseService.createResearchExport(new ScienceResearchExportRequestDTO(Set.of(course.getId()), null, null, null, "Deleted course study"));
        Files.deleteIfExists(export.path());
        var audit = scienceResearchExportAuditRepository.findAllByOrderByCreatedDateDesc().stream().filter(entry -> export.fileChecksum().equals(entry.getFileChecksum()))
                .findFirst().orElseThrow();
        assertThat(consentsOfStudent()).hasSize(1);

        request.delete("/api/admin/courses/" + course.getId(), HttpStatus.ACCEPTED);
        asyncDeletionTestUtilService.awaitCourseDeletion(course.getId());

        assertThat(scienceEnabledCourseRepository.findByCourseId(course.getId())).isEmpty();
        assertThat(consentsOfStudent()).isEmpty();
        // The audit records what was handed out, which stays true after the course is gone.
        assertThat(scienceResearchExportAuditRepository.findById(audit.getId())).isPresent();
    }

    // Admin endpoints over HTTP

    @Test
    @WithMockUser(username = "admin", roles = "ADMIN")
    void testEnableAndDisableCourseOverHttp() throws Exception {
        String path = "/api/atlas/admin/science/courses/" + course.getId();

        var enabled = request.putWithResponseBody(path, null, ScienceEnabledCourseDTO.class, HttpStatus.OK);
        assertThat(enabled.courseId()).isEqualTo(course.getId());
        assertThat(enabled.courseTitle()).isEqualTo(course.getTitle());
        assertThat(enabled.courseShortName()).isEqualTo(course.getShortName());
        assertThat(enabled.active()).isTrue();
        assertThat(enabled.createdBy()).isEqualTo("admin");
        assertThat(historyEntryOf(course.getId()).active()).isTrue();

        var disabled = request.delete(path, new LinkedMultiValueMap<>(), null, ScienceEnabledCourseDTO.class, HttpStatus.OK);
        assertThat(disabled.courseId()).isEqualTo(course.getId());
        assertThat(disabled.courseTitle()).isEqualTo(course.getTitle());
        assertThat(disabled.active()).isFalse();
        assertThat(disabled.lastModifiedBy()).isEqualTo("admin");
        // Disabling keeps the entry in the history, so the earlier activation stays visible.
        var history = historyEntryOf(course.getId());
        assertThat(history.active()).isFalse();
        assertThat(history.createdBy()).isEqualTo("admin");
    }

    @Test
    @WithMockUser(username = "admin", roles = "ADMIN")
    void testDisablingACourseThatWasNeverEnabledIsRejected() throws Exception {
        request.delete("/api/atlas/admin/science/courses/" + course.getId(), HttpStatus.BAD_REQUEST);
    }

    private ScienceEnabledCourseDTO historyEntryOf(long courseId) throws Exception {
        var entries = request.getList("/api/atlas/admin/science/courses", HttpStatus.OK, ScienceEnabledCourseDTO.class).stream().filter(entry -> entry.courseId() == courseId)
                .toList();
        assertThat(entries).hasSize(1);
        return entries.getFirst();
    }

    @Test
    @WithMockUser(username = "admin", roles = "ADMIN")
    void testCreateResearchExportOverHttpStreamsTheAuditedFile() throws Exception {
        persistEvent(ScienceEventType.SCIENCE__OPT_IN, ZonedDateTime.now().minusDays(2));
        persistEvent(ScienceEventType.EXERCISE__OPEN, ZonedDateTime.now().minusDays(1));
        persistEvent(ScienceEventType.LECTURE__OPEN, ZonedDateTime.now().minusDays(1));
        var exportRequest = new ScienceResearchExportRequestDTO(Set.of(course.getId()), null, null, Set.of(ScienceEventType.SCIENCE__OPT_IN, ScienceEventType.EXERCISE__OPEN),
                "HTTP study");
        Set<Path> exportFilesBefore = scienceExportFiles();

        MockHttpServletResponse response = request.postWithoutResponseBody("/api/atlas/admin/science/exports", exportRequest, HttpStatus.OK, null);

        assertThat(response.getContentType()).startsWith("text/csv");
        assertThat(response.getHeader(HttpHeaders.CONTENT_DISPOSITION)).matches("attachment; filename=\"science-research-export-\\d+\\.csv\"");
        byte[] body = response.getContentAsByteArray();
        List<String> lines = new String(body, StandardCharsets.UTF_8).lines().toList();
        assertThat(lines.getFirst()).isEqualTo("identity,timestamp,event_type,course_id,resource_id");
        List<String> rows = lines.subList(1, lines.size());
        assertThat(rows).extracting(line -> line.split(",")[2]).containsExactly(ScienceEventType.SCIENCE__OPT_IN.name(), ScienceEventType.EXERCISE__OPEN.name());
        assertThat(rows).allSatisfy(line -> assertThat(line).endsWith("," + course.getId() + ",3").doesNotContain(TEST_PREFIX));
        // The response stream was closed inside the request, which deletes the temporary file it was read from.
        assertThat(scienceExportFiles()).isEqualTo(exportFilesBefore);

        String checksum = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(body));
        var audits = request.getList("/api/atlas/admin/science/export-audits", HttpStatus.OK, ScienceResearchExportAuditDTO.class);
        assertThat(audits).filteredOn(audit -> checksum.equals(audit.fileChecksum())).singleElement().satisfies(audit -> {
            assertThat(audit.purpose()).isEqualTo("HTTP study");
            assertThat(audit.createdBy()).isEqualTo("admin");
            assertThat(audit.filter().courseIds()).containsExactly(course.getId());
            assertThat(audit.filter().eventTypes()).containsExactlyInAnyOrder(ScienceEventType.SCIENCE__OPT_IN, ScienceEventType.EXERCISE__OPEN);
        });
    }

    private Set<Path> scienceExportFiles() throws IOException {
        try (Stream<Path> files = Files.list(tempPath)) {
            return files.filter(file -> file.getFileName().toString().matches("science-research-export-.*\\.csv")).collect(Collectors.toSet());
        }
    }

    @Test
    @WithMockUser(username = "admin", roles = "ADMIN")
    void testRejectsAnExportWithAnOverlongPurpose() throws Exception {
        request.postWithoutLocation("/api/atlas/admin/science/exports", new ScienceResearchExportRequestDTO(Set.of(course.getId()), null, null, null, "a".repeat(1001)),
                HttpStatus.BAD_REQUEST, null);
    }

    // Student endpoints over HTTP

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1")
    void testGetConsentsListsAccessibleCoursesOnly() throws Exception {
        scienceCourseService.enableCourse(course.getId());
        Course foreignCourse = courseUtilService.addEmptyCourse();
        scienceCourseService.enableCourse(foreignCourse.getId());

        var consents = request.getList("/api/atlas/science/consents", HttpStatus.OK, ScienceCourseConsentDTO.class);

        assertThat(consents).filteredOn(consent -> course.getId().equals(consent.courseId())).singleElement().satisfies(consent -> {
            assertThat(consent.courseTitle()).isEqualTo(course.getTitle());
            assertThat(consent.active()).isNull();
            assertThat(consent.scienceEnabled()).isTrue();
        });
        assertThat(consents).noneMatch(consent -> foreignCourse.getId().equals(consent.courseId()));
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1")
    void testGetConsentForCourse() throws Exception {
        String path = "/api/atlas/science/courses/" + course.getId() + "/consent";
        var neverEnabled = request.get(path, HttpStatus.OK, ScienceCourseConsentDTO.class);
        assertThat(neverEnabled.courseId()).isEqualTo(course.getId());
        assertThat(neverEnabled.active()).isNull();
        assertThat(neverEnabled.scienceEnabled()).isFalse();

        scienceCourseService.enableCourse(course.getId());
        var undecided = request.get(path, HttpStatus.OK, ScienceCourseConsentDTO.class);
        assertThat(undecided.active()).isNull();
        assertThat(undecided.scienceEnabled()).isTrue();
        // Course entry only needs the decision, so the course itself is not loaded.
        assertThat(undecided.courseTitle()).isNull();

        scienceCourseService.saveConsentForCurrentUser(course.getId(), true);
        var active = request.get(path, HttpStatus.OK, ScienceCourseConsentDTO.class);
        assertThat(active.active()).isTrue();
        assertThat(active.scienceEnabled()).isTrue();

        scienceCourseService.disableCourse(course.getId());
        var disabled = request.get(path, HttpStatus.OK, ScienceCourseConsentDTO.class);
        assertThat(disabled.active()).isTrue();
        assertThat(disabled.scienceEnabled()).isFalse();
    }

    @ParameterizedTest
    @ValueSource(booleans = { true, false })
    @WithMockUser(username = TEST_PREFIX + "student1")
    void testReactivationRequiresANewDecision(boolean previousDecision) throws Exception {
        scienceCourseService.enableCourse(course.getId());
        scienceCourseService.saveConsentForCurrentUser(course.getId(), previousDecision);
        scienceCourseService.enableCourse(course.getId());
        assertThat(scienceCourseService.getConsentForCurrentUser(course.getId()).active()).isEqualTo(previousDecision);
        scienceCourseService.disableCourse(course.getId());
        scienceCourseService.enableCourse(course.getId());
        scienceCourseService.enableCourse(course.getId());

        assertThat(scienceCourseService.getConsentForCurrentUser(course.getId()).active()).isNull();
        assertThat(scienceCourseService.getConsentsForCurrentUser()).anySatisfy(consent -> {
            assertThat(consent.courseId()).isEqualTo(course.getId());
            assertThat(consent.active()).isNull();
        });
        sendPutRequest(new ScienceEventDTO(ScienceEventType.EXERCISE__OPEN, 3L, course.getId()));
        assertThat(markersOfType(ScienceEventType.EXERCISE__OPEN)).isEmpty();

        scienceCourseService.saveConsentForCurrentUser(course.getId(), previousDecision);
        scienceCourseService.saveConsentForCurrentUser(course.getId(), previousDecision);
        assertThat(markersOfType(previousDecision ? ScienceEventType.SCIENCE__OPT_IN : ScienceEventType.SCIENCE__OPT_OUT)).hasSize(2);
        scienceCourseService.saveConsentForCurrentUser(course.getId(), true);
        sendPutRequest(new ScienceEventDTO(ScienceEventType.EXERCISE__OPEN, 3L, course.getId()));
        assertThat(markersOfType(ScienceEventType.EXERCISE__OPEN)).hasSize(1);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1")
    void testHistoricalDataRemainsAccessibleAfterConsentReset() throws Exception {
        Course leftCourse = courseUtilService.addEnrolledEmptyCourse(TEST_PREFIX);
        scienceCourseService.enableCourse(leftCourse.getId());
        scienceCourseService.saveConsentForCurrentUser(leftCourse.getId(), true);
        userCourseRoleRepository.deleteByUser_IdAndCourse_IdAndRole(userUtilService.getUserByLogin(TEST_PREFIX + "student1").getId(), leftCourse.getId(), CourseRole.STUDENT);
        scienceEventRepository.save(ScienceEvent.of(TEST_PREFIX + "student1", ScienceEventType.EXERCISE__OPEN, null, leftCourse.getId(), ZonedDateTime.now()));
        scienceCourseService.disableCourse(leftCourse.getId());
        scienceCourseService.enableCourse(leftCourse.getId());

        assertThat(scienceCourseService.getConsentForCurrentUser(leftCourse.getId()).active()).isNull();
        long historicalCourseId = leftCourse.getId();
        assertThat(scienceCourseService.getConsentsForCurrentUser()).anyMatch(consent -> historicalCourseId == consent.courseId());
        scienceCourseService.deleteScienceDataForCurrentUser(leftCourse.getId());
        assertThat(scienceEventRepository.findAllForExportByIdentity(TEST_PREFIX + "student1"))
                .noneMatch(event -> Long.valueOf(historicalCourseId).equals(event.courseId()) && event.type() == ScienceEventType.EXERCISE__OPEN);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1")
    void testGetConsentForAForeignCourseIsForbidden() throws Exception {
        Course foreignCourse = courseUtilService.addEmptyCourse();
        scienceCourseService.enableCourse(foreignCourse.getId());

        request.get("/api/atlas/science/courses/" + foreignCourse.getId() + "/consent", HttpStatus.FORBIDDEN, ScienceCourseConsentDTO.class);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1")
    void testAStudentWhoLeftTheCourseCanStillSeeTheirConsent() throws Exception {
        // A decision made before leaving the course must stay visible, so that the student can still withdraw it.
        Course leftCourse = courseUtilService.addEmptyCourse();
        scienceCourseService.enableCourse(leftCourse.getId());
        var consent = new ScienceCourseConsent();
        consent.setUser(userUtilService.getUserByLogin(TEST_PREFIX + "student1"));
        consent.setCourse(leftCourse);
        consent.setActive(true);
        scienceCourseConsentRepository.save(consent);

        var courseConsent = request.get("/api/atlas/science/courses/" + leftCourse.getId() + "/consent", HttpStatus.OK, ScienceCourseConsentDTO.class);
        assertThat(courseConsent.active()).isTrue();
        var consents = request.getList("/api/atlas/science/consents", HttpStatus.OK, ScienceCourseConsentDTO.class);
        assertThat(consents).anyMatch(listed -> leftCourse.getId().equals(listed.courseId()) && Boolean.TRUE.equals(listed.active()));
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1")
    void testSaveConsentAndDeleteDataOverHttp() throws Exception {
        scienceCourseService.enableCourse(course.getId());

        var consent = request.putWithResponseBody("/api/atlas/science/courses/" + course.getId() + "/consent", new ScienceConsentUpdateDTO(true), ScienceCourseConsentDTO.class,
                HttpStatus.OK);
        assertThat(consent.courseId()).isEqualTo(course.getId());
        assertThat(consent.courseTitle()).isEqualTo(course.getTitle());
        assertThat(consent.active()).isTrue();
        assertThat(consent.scienceEnabled()).isTrue();
        assertThat(consentsOfStudent()).singleElement().satisfies(stored -> assertThat(stored.isActive()).isTrue());

        sendPutRequest(new ScienceEventDTO(ScienceEventType.EXERCISE__OPEN, 3L, course.getId()));
        assertThat(markersOfType(ScienceEventType.EXERCISE__OPEN)).hasSize(1);

        request.delete("/api/atlas/science/courses/" + course.getId() + "/data", HttpStatus.OK);
        assertThat(markersOfType(ScienceEventType.EXERCISE__OPEN)).isEmpty();
        assertThat(markersOfType(ScienceEventType.SCIENCE__DATA_DELETED)).hasSize(1);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1")
    void testLogEventWithoutCourseStoresNothing() throws Exception {
        sendPutRequest(new ScienceEventDTO(ScienceEventType.EXERCISE__OPEN, 3L, null));

        assertThat(scienceEventRepository.findAllByType(ScienceEventType.EXERCISE__OPEN))
                .noneMatch(event -> (TEST_PREFIX + "student1").equals(event.getIdentity()) && event.getCourseId() == null);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1")
    void testConsentForADisabledCourseCanOnlyBeWithdrawn() throws Exception {
        scienceCourseService.enableCourse(course.getId());
        scienceCourseService.saveConsentForCurrentUser(course.getId(), true);
        scienceCourseService.disableCourse(course.getId());
        String path = "/api/atlas/science/courses/" + course.getId() + "/consent";

        var optedOut = request.putWithResponseBody(path, new ScienceConsentUpdateDTO(false), ScienceCourseConsentDTO.class, HttpStatus.OK);
        assertThat(optedOut.active()).isFalse();
        assertThat(optedOut.scienceEnabled()).isFalse();

        request.put(path, new ScienceConsentUpdateDTO(true), HttpStatus.BAD_REQUEST);
        assertThat(consentsOfStudent()).singleElement().satisfies(stored -> assertThat(stored.isActive()).isFalse());
    }

    // Feature toggle off

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1")
    void testStudentEndpointsAreForbiddenWhileTheToggleIsOff() throws Exception {
        scienceCourseService.enableCourse(course.getId());
        featureToggleService.disableFeature(Feature.Science);
        String coursePath = "/api/atlas/science/courses/" + course.getId();

        request.put("/api/atlas/science", new ScienceEventDTO(ScienceEventType.EXERCISE__OPEN, 3L, course.getId()), HttpStatus.FORBIDDEN);
        request.getList("/api/atlas/science/consents", HttpStatus.FORBIDDEN, ScienceCourseConsentDTO.class);
        request.get(coursePath + "/consent", HttpStatus.FORBIDDEN, ScienceCourseConsentDTO.class);
        request.put(coursePath + "/consent", new ScienceConsentUpdateDTO(true), HttpStatus.FORBIDDEN);
        request.delete(coursePath + "/data", HttpStatus.FORBIDDEN);
        assertThat(consentsOfStudent()).isEmpty();
    }

    @Test
    @WithMockUser(username = "admin", roles = "ADMIN")
    void testAdminEndpointsAreForbiddenWhileTheToggleIsOff() throws Exception {
        featureToggleService.disableFeature(Feature.Science);

        request.getList("/api/atlas/admin/science/courses", HttpStatus.FORBIDDEN, ScienceEnabledCourseDTO.class);
        request.put("/api/atlas/admin/science/courses/" + course.getId(), null, HttpStatus.FORBIDDEN);
        assertThat(scienceEnabledCourseRepository.findByCourseId(course.getId())).isEmpty();
    }

    /**
     * Reads an export and groups its event types by the pseudonymized identity in the first column.
     */
    private static Map<String, ArrayList<String>> eventTypesPerIdentity(Path export) throws IOException {
        return Files.readAllLines(export, StandardCharsets.UTF_8).stream().skip(1).map(line -> line.split(","))
                .collect(Collectors.groupingBy(columns -> columns[0], Collectors.mapping(columns -> columns[2], Collectors.toCollection(ArrayList::new))));
    }
}
