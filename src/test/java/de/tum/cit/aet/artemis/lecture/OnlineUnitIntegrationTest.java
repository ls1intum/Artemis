package de.tum.cit.aet.artemis.lecture;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.timeout;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.net.URI;
import java.util.List;
import java.util.Optional;
import java.util.Set;

import org.jsoup.nodes.Document;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.MockedStatic;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.context.event.ApplicationEvents;
import org.springframework.test.context.event.RecordApplicationEvents;
import org.springframework.test.util.AopTestUtils;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.util.LinkedMultiValueMap;

import de.tum.cit.aet.artemis.admin.service.RateLimitConfigurationService;
import de.tum.cit.aet.artemis.admin.service.RateLimitService;
import de.tum.cit.aet.artemis.atlas.competency.util.CompetencyUtilService;
import de.tum.cit.aet.artemis.atlas.domain.competency.Competency;
import de.tum.cit.aet.artemis.atlas.domain.competency.CompetencyLectureUnitLink;
import de.tum.cit.aet.artemis.communication.service.linkpreview.LinkPreviewDocumentFetcher;
import de.tum.cit.aet.artemis.core.config.RateLimitConfig;
import de.tum.cit.aet.artemis.core.config.RateLimitingProperties;
import de.tum.cit.aet.artemis.core.security.annotations.LimitRequestsPerMinuteAspect;
import de.tum.cit.aet.artemis.core.service.feature.Feature;
import de.tum.cit.aet.artemis.core.service.feature.FeatureToggleService;
import de.tum.cit.aet.artemis.course.dto.OnlineResourceDTO;
import de.tum.cit.aet.artemis.lecture.domain.Lecture;
import de.tum.cit.aet.artemis.lecture.domain.LectureUnit;
import de.tum.cit.aet.artemis.lecture.domain.OnlineUnit;
import de.tum.cit.aet.artemis.lecture.domain.event.LectureUnitContentChangedEvent;
import de.tum.cit.aet.artemis.lecture.dto.OnlineUnitDTO;
import de.tum.cit.aet.artemis.lecture.repository.OnlineUnitRepository;
import de.tum.cit.aet.artemis.lecture.test_repository.LectureTestRepository;
import de.tum.cit.aet.artemis.lecture.util.LectureUtilService;
import de.tum.cit.aet.artemis.shared.base.AbstractSpringIntegrationIndependentBatchTest;

@RecordApplicationEvents
class OnlineUnitIntegrationTest extends AbstractSpringIntegrationIndependentBatchTest {

    private static final String TEST_PREFIX = "onlineunitintegration";

    private static final String OTHER_PREFIX = TEST_PREFIX + "other";

    @Autowired
    private ApplicationEvents applicationEvents;

    @Autowired
    private OnlineUnitRepository onlineUnitRepository;

    @Autowired
    private LectureTestRepository lectureRepository;

    @Autowired
    private LectureUtilService lectureUtilService;

    @Autowired
    private CompetencyUtilService competencyUtilService;

    @Autowired
    private LimitRequestsPerMinuteAspect requestLimitAspect;

    private Lecture lecture1;

    private OnlineUnit onlineUnit;

    private Competency competency;

    private MockedStatic<LinkPreviewDocumentFetcher> documentFetcherMock;

    @BeforeEach
    void initTestCase() {
        userUtilService.addUsers(TEST_PREFIX, 1, 1, 1, 1);
        this.lecture1 = lectureUtilService.createEnrolledCourseWithLecture(TEST_PREFIX, true);
        this.onlineUnit = new OnlineUnit();
        this.onlineUnit.setDescription("LoremIpsum");
        this.onlineUnit.setName("LoremIpsum");
        this.onlineUnit.setSource("oHg5SJYRHA0");
        this.onlineUnit.setLecture(this.lecture1);

        // Add users that are not in the course
        userUtilService.createAndSaveUser(OTHER_PREFIX + "student42");
        userUtilService.createAndSaveUser(OTHER_PREFIX + "tutor42");
        userUtilService.createAndSaveUser(OTHER_PREFIX + "instructor42");

        competency = competencyUtilService.createCompetency(lecture1.getCourse());

        documentFetcherMock = mockStatic(LinkPreviewDocumentFetcher.class);
    }

    private void testAllPreAuthorize() throws Exception {
        request.put("/api/lecture/lectures/" + lecture1.getId() + "/online-units", OnlineUnitDTO.of(onlineUnit), HttpStatus.FORBIDDEN);
        request.post("/api/lecture/lectures/" + lecture1.getId() + "/online-units", OnlineUnitDTO.of(onlineUnit), HttpStatus.FORBIDDEN);
        request.get("/api/lecture/lectures/" + lecture1.getId() + "/online-units/0", HttpStatus.FORBIDDEN, OnlineUnitDTO.class);
    }

    @AfterEach
    void tearDown() {
        documentFetcherMock.close();
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "tutor1", roles = "USER")
    void testAll_asTutor() throws Exception {
        this.testAllPreAuthorize();
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void testAll_asStudent() throws Exception {
        this.testAllPreAuthorize();
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void createOnlineUnit_asInstructor_shouldCreateOnlineUnit() throws Exception {
        onlineUnit.setCompetencyLinks(Set.of(new CompetencyLectureUnitLink(competency, onlineUnit, 1)));
        onlineUnit.setSource("https://www.youtube.com/embed/8iU8LPEa4o0");
        var persistedOnlineUnit = request.postWithResponseBody("/api/lecture/lectures/" + this.lecture1.getId() + "/online-units", OnlineUnitDTO.of(onlineUnit),
                OnlineUnitDTO.class, HttpStatus.CREATED);
        assertThat(persistedOnlineUnit.id()).isNotNull();
        assertThat(persistedOnlineUnit.type()).isEqualTo("online");
        assertThat(persistedOnlineUnit.name()).isEqualTo(onlineUnit.getName());
        assertThat(persistedOnlineUnit.description()).isEqualTo(onlineUnit.getDescription());
        assertThat(persistedOnlineUnit.source()).isEqualTo(onlineUnit.getSource());
        assertThat(persistedOnlineUnit.competencyLinks()).hasSize(1);
        var competencyLink = persistedOnlineUnit.competencyLinks().stream().findFirst().orElseThrow();
        assertThat(competencyLink.competency().id()).isEqualTo(competency.getId());
        assertThat(competencyLink.weight()).isEqualTo(1);
        verify(competencyProgressApi)
                .updateProgressByLearningObjectAsync(argThat(unit -> unit instanceof OnlineUnit onlineUnit && onlineUnit.getId().equals(persistedOnlineUnit.id())));
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void createOnlineUnit_invalidUrl_shouldReturnBadRequest() throws Exception {
        onlineUnit.setSource("abc123");
        request.postWithResponseBody("/api/lecture/lectures/" + this.lecture1.getId() + "/online-units", OnlineUnitDTO.of(onlineUnit), OnlineUnitDTO.class, HttpStatus.BAD_REQUEST);
    }

    @ParameterizedTest
    @ValueSource(strings = { "ftp://example.com/a", "mailto:a@b.de", "file:///tmp/a" })
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void createOnlineUnit_sourceWithoutWebScheme_shouldReturnBadRequest(String source) throws Exception {
        onlineUnit.setSource(source);
        request.postWithResponseBody("/api/lecture/lectures/" + this.lecture1.getId() + "/online-units", OnlineUnitDTO.of(onlineUnit), OnlineUnitDTO.class, HttpStatus.BAD_REQUEST);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void createOnlineUnit_missingSource_shouldReturnBadRequest() throws Exception {
        OnlineUnitDTO onlineUnitWithoutSource = new OnlineUnitDTO(null, onlineUnit.getName(), onlineUnit.getReleaseDate(), onlineUnit.getDescription(), null, null, null);
        request.postWithResponseBody("/api/lecture/lectures/" + this.lecture1.getId() + "/online-units", onlineUnitWithoutSource, OnlineUnitDTO.class, HttpStatus.BAD_REQUEST);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void createOnlineUnit_sourceAtMaxLength_shouldCreateOnlineUnit() throws Exception {
        onlineUnit.setSource(sourceWithLength(2048));
        var created = request.postWithResponseBody("/api/lecture/lectures/" + lecture1.getId() + "/online-units", OnlineUnitDTO.of(onlineUnit), OnlineUnitDTO.class,
                HttpStatus.CREATED);

        assertThat(created.source()).hasSize(2048).isEqualTo(onlineUnit.getSource());
        assertThat(onlineUnitRepository.findById(created.id()).orElseThrow().getSource()).isEqualTo(onlineUnit.getSource());
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void createOnlineUnit_sourceTooLong_shouldReturnBadRequest() throws Exception {
        long countBefore = onlineUnitRepository.count();
        onlineUnit.setSource(sourceWithLength(2049));
        request.post("/api/lecture/lectures/" + lecture1.getId() + "/online-units", OnlineUnitDTO.of(onlineUnit), HttpStatus.BAD_REQUEST);

        assertThat(onlineUnitRepository.count()).isEqualTo(countBefore);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void createOnlineUnit_descriptionAtMaxLength_shouldCreateOnlineUnit() throws Exception {
        OnlineUnitDTO onlineUnitAtMaxLength = new OnlineUnitDTO(null, onlineUnit.getName(), onlineUnit.getReleaseDate(), "a".repeat(1000),
                "https://www.youtube.com/embed/8iU8LPEa4o0", null, null);
        var persistedOnlineUnit = request.postWithResponseBody("/api/lecture/lectures/" + this.lecture1.getId() + "/online-units", onlineUnitAtMaxLength, OnlineUnitDTO.class,
                HttpStatus.CREATED);
        assertThat(persistedOnlineUnit.description()).hasSize(1000);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void createOnlineUnit_descriptionTooLong_shouldReturnBadRequest() throws Exception {
        OnlineUnitDTO onlineUnitTooLong = new OnlineUnitDTO(null, onlineUnit.getName(), onlineUnit.getReleaseDate(), "a".repeat(1001), "https://www.youtube.com/embed/8iU8LPEa4o0",
                null, null);
        request.postWithResponseBody("/api/lecture/lectures/" + this.lecture1.getId() + "/online-units", onlineUnitTooLong, OnlineUnitDTO.class, HttpStatus.BAD_REQUEST);
    }

    @Test
    @WithMockUser(username = OTHER_PREFIX + "instructor42", roles = "USER")
    void createOnlineUnit_InstructorNotInCourse_shouldReturnForbidden() throws Exception {
        onlineUnit.setSource("https://www.youtube.com/embed/8iU8LPEa4o0");
        request.postWithResponseBody("/api/lecture/lectures/" + this.lecture1.getId() + "/online-units", OnlineUnitDTO.of(onlineUnit), OnlineUnitDTO.class, HttpStatus.FORBIDDEN);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void createOnlineUnit_withId_shouldReturnBadRequest() throws Exception {
        onlineUnit.setId(999L);
        request.postWithResponseBody("/api/lecture/lectures/" + lecture1.getId() + "/online-units", OnlineUnitDTO.of(this.onlineUnit), OnlineUnitDTO.class, HttpStatus.BAD_REQUEST);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void updateOnlineUnit_asInstructor_shouldUpdateOnlineUnit() throws Exception {
        onlineUnit.setCompetencyLinks(Set.of(new CompetencyLectureUnitLink(competency, onlineUnit, 1)));
        persistOnlineUnitWithLecture();

        this.onlineUnit = (OnlineUnit) lectureRepository.findByIdWithLectureUnitsElseThrow(lecture1.getId()).getLectureUnits().stream().findFirst().orElseThrow();
        this.onlineUnit.setSource("https://www.youtube.com/embed/8iU8LPEa4o0");
        this.onlineUnit.setDescription("Changed");
        var updatedOnlineUnit = request.putWithResponseBody("/api/lecture/lectures/" + lecture1.getId() + "/online-units", onlineUnitDtoForRequest(this.onlineUnit),
                OnlineUnitDTO.class, HttpStatus.OK);
        assertThat(updatedOnlineUnit.type()).isEqualTo("online");
        assertThat(updatedOnlineUnit.name()).isEqualTo(this.onlineUnit.getName());
        assertThat(updatedOnlineUnit.source()).isEqualTo(this.onlineUnit.getSource());
        assertThat(updatedOnlineUnit.description()).isEqualTo("Changed");
        verify(competencyProgressApi, timeout(1000).times(1)).updateProgressForUpdatedLearningObjectAsyncWithOriginalCompetencyIds(eq(Set.of(competency.getId())), eq(onlineUnit));
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void updateOnlineUnit_sourceAtMaxLength_shouldUpdateOnlineUnit() throws Exception {
        persistOnlineUnitWithLecture();
        onlineUnit.setSource(sourceWithLength(2048));
        var updated = request.putWithResponseBody("/api/lecture/lectures/" + lecture1.getId() + "/online-units", onlineUnitDtoForRequest(onlineUnit), OnlineUnitDTO.class,
                HttpStatus.OK);

        assertThat(updated.source()).hasSize(2048).isEqualTo(onlineUnit.getSource());
        assertThat(onlineUnitRepository.findById(onlineUnit.getId()).orElseThrow().getSource()).isEqualTo(onlineUnit.getSource());
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void updateOnlineUnit_sourceTooLong_shouldReturnBadRequest() throws Exception {
        String originalSource = "https://example.com/original";
        onlineUnit.setSource(originalSource);
        persistOnlineUnitWithLecture();
        onlineUnit.setSource(sourceWithLength(2049));
        request.put("/api/lecture/lectures/" + lecture1.getId() + "/online-units", onlineUnitDtoForRequest(onlineUnit), HttpStatus.BAD_REQUEST);

        var unchanged = request.get("/api/lecture/lectures/" + lecture1.getId() + "/online-units/" + onlineUnit.getId(), HttpStatus.OK, OnlineUnitDTO.class);
        assertThat(unchanged.source()).isEqualTo(originalSource);
    }

    private static String sourceWithLength(int length) {
        String prefix = "https://example.com/";
        return prefix + "a".repeat(length - prefix.length());
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void updateOnlineUnit_descriptionAtMaxLength_shouldUpdateOnlineUnit() throws Exception {
        persistOnlineUnitWithLecture();

        this.onlineUnit = (OnlineUnit) lectureRepository.findByIdWithLectureUnitsElseThrow(lecture1.getId()).getLectureUnits().stream().findFirst().orElseThrow();
        this.onlineUnit.setSource("https://www.youtube.com/embed/8iU8LPEa4o0");
        this.onlineUnit.setDescription("a".repeat(1000));
        var updatedOnlineUnit = request.putWithResponseBody("/api/lecture/lectures/" + lecture1.getId() + "/online-units", onlineUnitDtoForRequest(this.onlineUnit),
                OnlineUnitDTO.class, HttpStatus.OK);
        assertThat(updatedOnlineUnit.description()).hasSize(1000);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void updateOnlineUnit_descriptionTooLong_shouldReturnBadRequest() throws Exception {
        persistOnlineUnitWithLecture();

        this.onlineUnit = (OnlineUnit) lectureRepository.findByIdWithLectureUnitsElseThrow(lecture1.getId()).getLectureUnits().stream().findFirst().orElseThrow();
        this.onlineUnit.setSource("https://www.youtube.com/embed/8iU8LPEa4o0");
        this.onlineUnit.setDescription("a".repeat(1001));
        request.putWithResponseBody("/api/lecture/lectures/" + lecture1.getId() + "/online-units", onlineUnitDtoForRequest(this.onlineUnit), OnlineUnitDTO.class,
                HttpStatus.BAD_REQUEST);

        var unchanged = request.get("/api/lecture/lectures/" + lecture1.getId() + "/online-units/" + this.onlineUnit.getId(), HttpStatus.OK, OnlineUnitDTO.class);
        assertThat(unchanged.description()).isEqualTo("LoremIpsum");
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void updateOnlineUnit_asInstructor_shouldKeepOrdering() throws Exception {
        persistOnlineUnitWithLecture();

        // Add a second lecture unit
        OnlineUnit onlineUnit = lectureUtilService.createOnlineUnit(lecture1);
        lecture1.addLectureUnit(onlineUnit);
        lectureRepository.save(lecture1);

        List<LectureUnit> orderedUnits = lecture1.getLectureUnits();

        // Updating the lecture unit should not change order attribute
        request.putWithResponseBody("/api/lecture/lectures/" + lecture1.getId() + "/online-units", onlineUnitDtoForRequest(onlineUnit), OnlineUnitDTO.class, HttpStatus.OK);

        List<LectureUnit> updatedOrderedUnits = lectureRepository.findByIdWithLectureUnits(lecture1.getId()).orElseThrow().getLectureUnits();
        assertThat(updatedOrderedUnits).containsExactlyElementsOf(orderedUnits);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void createOnlineUnit_publishesContentChangedEvent() throws Exception {
        onlineUnit.setSource("https://www.youtube.com/embed/8iU8LPEa4o0");
        request.postWithResponseBody("/api/lecture/lectures/" + this.lecture1.getId() + "/online-units", OnlineUnitDTO.of(onlineUnit), OnlineUnitDTO.class, HttpStatus.CREATED);
        assertThat(applicationEvents.stream(LectureUnitContentChangedEvent.class)).hasSize(1);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void updateOnlineUnit_changedDescription_publishesContentChangedEvent() throws Exception {
        // A valid source URL is required by the resource's source validation.
        this.onlineUnit.setSource("https://www.youtube.com/embed/8iU8LPEa4o0");
        persistOnlineUnitWithLecture();
        this.onlineUnit = (OnlineUnit) lectureRepository.findByIdWithLectureUnits(lecture1.getId()).orElseThrow().getLectureUnits().stream().findFirst().orElseThrow();
        this.onlineUnit.setDescription("Genuinely changed description");
        request.putWithResponseBody("/api/lecture/lectures/" + lecture1.getId() + "/online-units", onlineUnitDtoForRequest(this.onlineUnit), OnlineUnitDTO.class, HttpStatus.OK);
        assertThat(applicationEvents.stream(LectureUnitContentChangedEvent.class)).hasSize(1);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void updateOnlineUnit_unchangedContent_doesNotPublishContentChangedEvent() throws Exception {
        // Persist with a valid source so the PUT passes source validation without changing description or source.
        this.onlineUnit.setSource("https://www.youtube.com/embed/8iU8LPEa4o0");
        persistOnlineUnitWithLecture();
        this.onlineUnit = (OnlineUnit) lectureRepository.findByIdWithLectureUnits(lecture1.getId()).orElseThrow().getLectureUnits().stream().findFirst().orElseThrow();
        // Change only the name; description and source are unchanged, so no content-bearing field changed.
        this.onlineUnit.setName("Renamed but same content");
        request.putWithResponseBody("/api/lecture/lectures/" + lecture1.getId() + "/online-units", onlineUnitDtoForRequest(this.onlineUnit), OnlineUnitDTO.class, HttpStatus.OK);
        assertThat(applicationEvents.stream(LectureUnitContentChangedEvent.class)).isEmpty();
    }

    private static OnlineUnitDTO onlineUnitDtoForRequest(OnlineUnit onlineUnit) {
        return new OnlineUnitDTO(onlineUnit.getId(), onlineUnit.getName(), onlineUnit.getReleaseDate(), onlineUnit.getDescription(), onlineUnit.getSource(), null, null);
    }

    private void persistOnlineUnitWithLecture() {
        Set<CompetencyLectureUnitLink> links = onlineUnit.getCompetencyLinks();
        onlineUnit.setCompetencyLinks(null);

        onlineUnit = onlineUnitRepository.save(onlineUnit);
        onlineUnit.setCompetencyLinks(links);
        lecture1.addLectureUnit(onlineUnit);
        lecture1 = lectureRepository.save(lecture1);
        onlineUnit = (OnlineUnit) lectureRepository.findByIdWithLectureUnitsElseThrow(lecture1.getId()).getLectureUnits().stream().findFirst().orElseThrow();
    }

    @Test
    @WithMockUser(username = OTHER_PREFIX + "instructor42", roles = "USER")
    void updateOnlineUnit_InstructorNotInCourse_shouldReturnForbidden() throws Exception {
        persistOnlineUnitWithLecture();

        this.onlineUnit = (OnlineUnit) lectureRepository.findByIdWithLectureUnitsElseThrow(lecture1.getId()).getLectureUnits().stream().findFirst().orElseThrow();
        this.onlineUnit.setDescription("Changed");
        this.onlineUnit.setSource("https://www.youtube.com/embed/8iU8LPEa4o0");
        request.putWithResponseBody("/api/lecture/lectures/" + lecture1.getId() + "/online-units", onlineUnitDtoForRequest(this.onlineUnit), OnlineUnitDTO.class,
                HttpStatus.FORBIDDEN);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void updateOnlineUnit_noId_shouldReturnBadRequest() throws Exception {
        persistOnlineUnitWithLecture();

        this.onlineUnit = (OnlineUnit) lectureRepository.findByIdWithLectureUnitsElseThrow(lecture1.getId()).getLectureUnits().stream().findFirst().orElseThrow();
        OnlineUnitDTO onlineUnitWithoutId = new OnlineUnitDTO(null, this.onlineUnit.getName(), this.onlineUnit.getReleaseDate(), this.onlineUnit.getDescription(),
                this.onlineUnit.getSource(), null, null);
        request.putWithResponseBody("/api/lecture/lectures/" + lecture1.getId() + "/online-units", onlineUnitWithoutId, OnlineUnitDTO.class, HttpStatus.BAD_REQUEST);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void updateOnlineUnit_incorrectLectureId_shouldReturnBadRequest() throws Exception {
        persistOnlineUnitWithLecture();

        this.onlineUnit = (OnlineUnit) lectureRepository.findByIdWithLectureUnitsElseThrow(lecture1.getId()).getLectureUnits().stream().findFirst().orElseThrow();
        Lecture otherLecture = lectureUtilService.createLecture(lecture1.getCourse());
        request.putWithResponseBody("/api/lecture/lectures/" + otherLecture.getId() + "/online-units", onlineUnitDtoForRequest(this.onlineUnit), OnlineUnitDTO.class,
                HttpStatus.BAD_REQUEST);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void getOnlineUnit_correctId_shouldReturnOnlineUnit() throws Exception {
        persistOnlineUnitWithLecture();

        this.onlineUnit = (OnlineUnit) lectureRepository.findByIdWithLectureUnitsElseThrow(lecture1.getId()).getLectureUnits().stream().findFirst().orElseThrow();
        OnlineUnitDTO onlineUnitFromRequest = request.get("/api/lecture/lectures/" + lecture1.getId() + "/online-units/" + this.onlineUnit.getId(), HttpStatus.OK,
                OnlineUnitDTO.class);
        assertThat(onlineUnitFromRequest.id()).isEqualTo(this.onlineUnit.getId());
        assertThat(onlineUnitFromRequest.type()).isEqualTo("online");
        assertThat(onlineUnitFromRequest.name()).isEqualTo(this.onlineUnit.getName());
        assertThat(onlineUnitFromRequest.description()).isEqualTo(this.onlineUnit.getDescription());
        assertThat(onlineUnitFromRequest.source()).isEqualTo(this.onlineUnit.getSource());
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void getOnlineUnit_incorrectId_shouldReturnBadRequest() throws Exception {
        persistOnlineUnitWithLecture();

        this.onlineUnit = (OnlineUnit) lectureRepository.findByIdWithLectureUnitsElseThrow(lecture1.getId()).getLectureUnits().stream().findFirst().orElseThrow();
        request.get("/api/lecture/lectures/999/online-units/" + this.onlineUnit.getId(), HttpStatus.BAD_REQUEST, OnlineUnitDTO.class);
    }

    @ParameterizedTest(name = "{displayName} [{index}] {argumentsWithNames}")
    @ValueSource(strings = { "https://www.google.de", "HTTP://example.com:80?query=1" })
    @WithMockUser(username = TEST_PREFIX + "editor1", roles = "USER")
    void getOnlineResource(String link) throws Exception {
        var url = new URI(link).toURL().toString();
        documentFetcherMock.when(() -> LinkPreviewDocumentFetcher.fetch(url)).thenReturn(new Document(url));

        LinkedMultiValueMap<String, String> params = new LinkedMultiValueMap<>();
        params.add("link", link);
        params.add("courseId", String.valueOf(lecture1.getCourse().getId()));
        OnlineResourceDTO onlineResourceDTO = request.get("/api/lecture/lectures/online-units/fetch-online-resource", HttpStatus.OK, OnlineResourceDTO.class, params);
        assertThat(onlineResourceDTO.url()).isEqualTo(url);
        documentFetcherMock.verify(() -> LinkPreviewDocumentFetcher.fetch(url), times(1));
        assertThat(onlineResourceDTO.title()).isNull();
        assertThat(onlineResourceDTO.description()).isNull();
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "editor1", roles = "USER")
    void getOnlineResource_excessRequestsAreRejectedBeforeAnotherFetch() throws Exception {
        persistOnlineUnitWithLecture();
        long unitsBefore = onlineUnitRepository.count();
        String link = "https://example.com";
        documentFetcherMock.when(() -> LinkPreviewDocumentFetcher.fetch(link)).thenReturn(new Document(link));

        var properties = new RateLimitingProperties();
        properties.setEnabled(true);
        properties.setOnlineResourceFetchRequestsPerMinute(1);
        var features = mock(FeatureToggleService.class);
        when(features.isFeatureEnabled(Feature.RateLimit)).thenReturn(true);
        var limiter = new RateLimitService(new RateLimitConfig().localRateLimitProxyManager(), new RateLimitConfigurationService(properties), features);
        Object aspectTarget = AopTestUtils.getUltimateTargetObject(requestLimitAspect);
        Object originalLimiter = ReflectionTestUtils.getField(aspectTarget, "rateLimitService");
        try {
            ReflectionTestUtils.setField(aspectTarget, "rateLimitService", limiter);
            request.performMvcRequest(
                    get("/api/lecture/lectures/online-units/fetch-online-resource").param("link", link).param("courseId", lecture1.getCourse().getId().toString()))
                    .andExpect(status().isOk());
            request.performMvcRequest(
                    get("/api/lecture/lectures/online-units/fetch-online-resource").param("link", link).param("courseId", lecture1.getCourse().getId().toString()))
                    .andExpect(status().isTooManyRequests()).andExpect(header().exists("Retry-After"));
            documentFetcherMock.verify(() -> LinkPreviewDocumentFetcher.fetch(link), times(1));
            assertThat(onlineUnitRepository.count()).isEqualTo(unitsBefore);
            assertThat(onlineUnitRepository.findById(onlineUnit.getId()).orElseThrow().getSource()).isEqualTo(onlineUnit.getSource());
        }
        finally {
            ReflectionTestUtils.setField(aspectTarget, "rateLimitService", originalLimiter);
        }
        assertThat(ReflectionTestUtils.getField(aspectTarget, "rateLimitService")).isSameAs(originalLimiter);
    }

    @ParameterizedTest(name = "{displayName} [{index}] {argumentsWithNames}")
    @ValueSource(strings = { "abc", "123", "file://", "ftp://", "http://127.0.0.1", "http://localhost:80", "http://example..com", "http://intranet", "http://-bad.example.com",
            "http://bad_label.example.com", "http://bad-.example.com", "http://example.c0m", "http://example.c", "ftp://example.com", "https://example.com:8443/page",
            "http://example.com:8080" })
    @WithMockUser(username = TEST_PREFIX + "editor1", roles = "USER")
    void getOnlineResource_malformedUrl(String link) throws Exception {
        LinkedMultiValueMap<String, String> params = new LinkedMultiValueMap<>();
        params.add("link", link);
        params.add("courseId", String.valueOf(lecture1.getCourse().getId()));
        request.get("/api/lecture/lectures/online-units/fetch-online-resource", HttpStatus.BAD_REQUEST, OnlineResourceDTO.class, params);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "editor1", roles = "USER")
    void getOnlineResource_labelLongerThanLimit() throws Exception {
        LinkedMultiValueMap<String, String> params = new LinkedMultiValueMap<>();
        params.add("link", "http://" + "a".repeat(64) + ".com/");
        params.add("courseId", String.valueOf(lecture1.getCourse().getId()));
        request.get("/api/lecture/lectures/online-units/fetch-online-resource", HttpStatus.BAD_REQUEST, OnlineResourceDTO.class, params);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "editor1", roles = "USER")
    void getOnlineResource_domainLongerThanLimit() throws Exception {
        String label = "a".repeat(60);
        LinkedMultiValueMap<String, String> params = new LinkedMultiValueMap<>();
        params.add("link", "http://" + String.join(".", label, label, label, label, label) + ".com/");
        params.add("courseId", String.valueOf(lecture1.getCourse().getId()));
        request.get("/api/lecture/lectures/online-units/fetch-online-resource", HttpStatus.BAD_REQUEST, OnlineResourceDTO.class, params);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void getOnlineResource_asStudent_shouldBeForbidden() throws Exception {
        LinkedMultiValueMap<String, String> params = new LinkedMultiValueMap<>();
        params.add("link", "https://www.google.de");
        params.add("courseId", String.valueOf(lecture1.getCourse().getId()));
        request.get("/api/lecture/lectures/online-units/fetch-online-resource", HttpStatus.FORBIDDEN, OnlineResourceDTO.class, params);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void deleteOnlineUnit_correctId_shouldDeleteOnlineUnit() throws Exception {
        onlineUnit.setCompetencyLinks(Set.of(new CompetencyLectureUnitLink(competency, onlineUnit, 1)));
        persistOnlineUnitWithLecture();

        this.onlineUnit = (OnlineUnit) lectureRepository.findByIdWithLectureUnitsElseThrow(lecture1.getId()).getLectureUnits().stream().findFirst().orElseThrow();
        assertThat(this.onlineUnit.getId()).isNotNull();
        request.delete("/api/lecture/lectures/" + lecture1.getId() + "/lecture-units/" + this.onlineUnit.getId(), HttpStatus.OK);
        request.get("/api/lecture/lectures/" + lecture1.getId() + "/online-units/" + this.onlineUnit.getId(), HttpStatus.FORBIDDEN, OnlineUnitDTO.class);
        verify(competencyProgressApi, timeout(1000).times(1)).updateProgressForUpdatedLearningObjectAsync(eq(onlineUnit), eq(Optional.empty()));
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "editor1", roles = "USER")
    void onlineResourceReadsMetadataAndReportsNetworkFailure() throws Exception {
        String url = "https://example.com/metadata";
        documentFetcherMock.when(() -> LinkPreviewDocumentFetcher.fetch(url)).thenReturn(org.jsoup.parser.Parser
                .parse("<html><head><meta name='title' content='Course title'><meta property='og:description' content='Course description'></head></html>", url));
        var params = new LinkedMultiValueMap<String, String>();
        params.add("link", url);
        params.add("courseId", lecture1.getCourse().getId().toString());
        var response = request.get("/api/lecture/lectures/online-units/fetch-online-resource", HttpStatus.OK, OnlineResourceDTO.class, params);
        assertThat(response.url()).isEqualTo(url);
        assertThat(response.title()).isEqualTo("Course title");
        assertThat(response.description()).isEqualTo("Course description");
        documentFetcherMock.when(() -> LinkPreviewDocumentFetcher.fetch(url)).thenThrow(new java.io.IOException("external metadata unavailable"));
        request.get("/api/lecture/lectures/online-units/fetch-online-resource", HttpStatus.INTERNAL_SERVER_ERROR, OnlineResourceDTO.class, params);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "editor1", roles = "USER")
    void emptyMetadataLinkIsRejectedBeforeNetworkAccess() throws Exception {
        request.performMvcRequest(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get("/api/lecture/lectures/online-units/fetch-online-resource")
                .param("link", "").param("courseId", lecture1.getCourse().getId().toString()))
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.status().isBadRequest());
        documentFetcherMock.verifyNoInteractions();
    }

}
