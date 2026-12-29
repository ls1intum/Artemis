package de.tum.cit.aet.artemis.course.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyMap;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.nio.charset.StandardCharsets;
import java.time.ZonedDateTime;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicLong;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Captor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.invocation.InvocationOnMock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.core.io.ByteArrayResource;
import org.springframework.test.util.ReflectionTestUtils;

import de.tum.cit.aet.artemis.account.domain.User;
import de.tum.cit.aet.artemis.account.test_repository.UserTestRepository;
import de.tum.cit.aet.artemis.communication.service.conversation.ChannelService;
import de.tum.cit.aet.artemis.core.domain.CourseRole;
import de.tum.cit.aet.artemis.core.service.AuthorizationCheckService;
import de.tum.cit.aet.artemis.core.service.ResourceLoaderService;
import de.tum.cit.aet.artemis.core.test_repository.CourseTestRepository;
import de.tum.cit.aet.artemis.course.domain.Course;
import de.tum.cit.aet.artemis.course.domain.CourseConfiguration;
import de.tum.cit.aet.artemis.course.domain.CourseRequest;
import de.tum.cit.aet.artemis.course.domain.CourseRequestStatus;
import de.tum.cit.aet.artemis.course.dto.CourseRequestCreateDTO;
import de.tum.cit.aet.artemis.course.dto.CourseRequestDTO;
import de.tum.cit.aet.artemis.course.repository.CourseRepository.NewCourse;
import de.tum.cit.aet.artemis.course.repository.CourseRequestRepository;
import de.tum.cit.aet.artemis.notification.dto.MailRecipientDTO;
import de.tum.cit.aet.artemis.notification.service.notifications.MailSendingService;

@ExtendWith(MockitoExtension.class)
class CourseRequestServiceTest {

    @Mock
    private CourseRequestRepository courseRequestRepository;

    @Mock
    private CourseTestRepository courseRepository;

    @Mock
    private UserTestRepository userRepository;

    @Mock
    private CourseAccessService courseAccessService;

    @Mock
    private ChannelService channelService;

    @Mock
    private MailSendingService mailSendingService;

    @Mock
    private ResourceLoaderService resourceLoaderService;

    @Mock
    private AuthorizationCheckService authCheckService;

    @Mock
    private CourseLinkService courseLinkService;

    @InjectMocks
    private CourseRequestService courseRequestService;

    @Captor
    private ArgumentCaptor<Course> courseCaptor;

    @Captor
    private ArgumentCaptor<CourseConfiguration> configurationCaptor;

    @Captor
    private ArgumentCaptor<CourseRequest> courseRequestCaptor;

    @Captor
    private ArgumentCaptor<MailRecipientDTO> mailRecipientCaptor;

    @Captor
    private ArgumentCaptor<Map<String, Object>> modelCaptor;

    @BeforeEach
    void setUp() {
        ReflectionTestUtils.setField(courseRequestService, "contactEmail", "contact@example.org");
    }

    @Test
    void acceptRequestShouldCreateCourseWithDefaultsAndNotify() {
        CourseRequest pendingRequest = new CourseRequest();
        pendingRequest.setId(1L);
        pendingRequest.setTitle("New Course");
        pendingRequest.setShortName("NEW123");
        pendingRequest.setSemester("WS25");
        pendingRequest.setStartDate(ZonedDateTime.now().minusDays(1));
        pendingRequest.setEndDate(ZonedDateTime.now().plusDays(10));
        pendingRequest.setGradeRelevant(false);
        User requester = new User();
        requester.setId(7L);
        requester.setLogin("instructor1");
        requester.setEmail("instructor@uni.test");
        pendingRequest.setRequester(requester);

        when(courseRequestRepository.findOneWithEagerRelationshipsById(1L)).thenReturn(Optional.of(pendingRequest));
        when(courseRepository.existsByShortNameIgnoreCase("NEW123")).thenReturn(false);
        when(courseRequestRepository.findOneByShortNameIgnoreCase("NEW123")).thenReturn(Optional.empty());
        when(courseRepository.createWithConfiguration(any(Course.class), any(CourseConfiguration.class))).thenAnswer(invocation -> {
            Course course = invocation.getArgument(0);
            course.setId(22L);
            return course;
        });
        when(userRepository.findByIdWithAuthoritiesElseThrow(7L)).thenReturn(requester);
        when(courseRequestRepository.save(any(CourseRequest.class))).thenAnswer(invocation -> invocation.getArgument(0));
        when(resourceLoaderService.getResource(any())).thenReturn(new ByteArrayResource("code of conduct".getBytes(StandardCharsets.UTF_8)));

        CourseRequestDTO result = courseRequestService.acceptRequest(1L);

        verify(courseRepository).createWithConfiguration(any(Course.class), configurationCaptor.capture());
        verify(channelService).createDefaultChannels(courseCaptor.capture());
        verify(courseAccessService).addUserToCourse(eq(requester), eq(courseCaptor.getValue()), eq(CourseRole.INSTRUCTOR));
        verify(mailSendingService).buildAndSendAsync(eq(MailRecipientDTO.from(requester)), anyString(), eq("mail/courseRequestAcceptedEmail"), anyMap());
        verify(courseRequestRepository).save(courseRequestCaptor.capture());

        assertThat(result.status()).isEqualTo(CourseRequestStatus.ACCEPTED);
        assertThat(result.createdCourseId()).isEqualTo(22L);
        assertThat(result.gradeRelevant()).isFalse();
        assertThat(configurationCaptor.getValue().isGradeRelevant()).isFalse();
        assertThat(courseRequestCaptor.getValue().getProcessedDate()).isNotNull();
    }

    /**
     * Regression test: save() calls merge() for existing entities, which replaces the eagerly loaded
     * requester User with an uninitialized lazy proxy. The email method must use the User reference
     * captured before save(), not the one from the merged entity. Otherwise, accessing User properties
     * on the async thread throws LazyInitializationException and the email is silently not sent.
     */
    @Test
    void acceptRequestShouldSendEmailWithEagerlyLoadedRequesterNotMergedProxy() {
        User requester = createRequester();
        CourseRequest pendingRequest = createPendingRequest(requester);

        when(courseRequestRepository.findOneWithEagerRelationshipsById(1L)).thenReturn(Optional.of(pendingRequest));
        when(courseRepository.existsByShortNameIgnoreCase("NEW123")).thenReturn(false);
        when(courseRequestRepository.findOneByShortNameIgnoreCase("NEW123")).thenReturn(Optional.empty());
        when(courseRepository.createWithConfiguration(any(Course.class), any(CourseConfiguration.class))).thenAnswer(invocation -> {
            Course course = invocation.getArgument(0);
            course.setId(22L);
            return course;
        });
        when(userRepository.findByIdWithAuthoritiesElseThrow(7L)).thenReturn(requester);
        when(resourceLoaderService.getResource(any())).thenReturn(new ByteArrayResource("code of conduct".getBytes(StandardCharsets.UTF_8)));

        // Simulate merge() behavior: return a new entity where the requester association is null
        // (in production, merge() replaces it with an uninitialized lazy proxy)
        when(courseRequestRepository.save(any(CourseRequest.class))).thenAnswer(invocation -> {
            CourseRequest original = invocation.getArgument(0);
            CourseRequest merged = new CourseRequest();
            merged.setId(original.getId());
            merged.setTitle(original.getTitle());
            merged.setShortName(original.getShortName());
            merged.setStatus(original.getStatus());
            merged.setCreatedCourseId(original.getCreatedCourseId());
            merged.setRequester(null);
            return merged;
        });

        courseRequestService.acceptRequest(1L);

        verify(mailSendingService).buildAndSendAsync(mailRecipientCaptor.capture(), anyString(), eq("mail/courseRequestAcceptedEmail"), anyMap());
        // The recipient DTO must be built from the original eagerly-loaded requester (not the merged proxy whose requester is null);
        // asserting full equality verifies every field is extracted, not just the email.
        assertThat(mailRecipientCaptor.getValue()).isEqualTo(MailRecipientDTO.from(requester));
    }

    @Test
    void acceptsCreatedCourseAndLinksTestCourseWhenPreviousCourseLookupFails() {
        var requester = createRequester();
        var pendingRequest = createPendingRequest(requester);
        pendingRequest.setAdditionalTestCourse(true);
        pendingRequest.setPreviousCourseId(8L);
        when(courseRequestRepository.findOneWithEagerRelationshipsById(1L)).thenReturn(Optional.of(pendingRequest));
        when(courseRepository.createAllWithConfigurations(anyList())).thenAnswer(invocation -> {
            List<Course> courses = requestedCourses(invocation);
            courses.getFirst().setId(22L);
            courses.getLast().setId(23L);
            return courses;
        });
        when(userRepository.findByIdWithAuthoritiesElseThrow(7L)).thenReturn(requester);
        when(resourceLoaderService.getResource(any())).thenReturn(new ByteArrayResource("code of conduct".getBytes(StandardCharsets.UTF_8)));
        when(courseRepository.findById(8L)).thenThrow(new IllegalStateException("Previous course lookup failed"));
        when(courseRequestRepository.save(pendingRequest)).thenReturn(pendingRequest);

        var result = courseRequestService.acceptRequest(1L);

        assertThat(result.status()).isEqualTo(CourseRequestStatus.ACCEPTED);
        assertThat(result.createdCourseId()).isEqualTo(22L);
        verify(courseRequestRepository).save(pendingRequest);
        verify(courseLinkService).setMainCourse(argThat(course -> course.getId() == 23L), argThat(course -> course.getId() == 22L));
    }

    @Test
    void acceptRequestWithAdditionalTestCourseShouldPassTheTestCourseToTheEmail() {
        User requester = createRequester();
        CourseRequest pendingRequest = createPendingRequest(requester);
        pendingRequest.setAdditionalTestCourse(true);

        when(courseRequestRepository.findOneWithEagerRelationshipsById(1L)).thenReturn(Optional.of(pendingRequest));
        when(courseRepository.existsByShortNameIgnoreCase(anyString())).thenReturn(false);
        when(courseRequestRepository.findOneByShortNameIgnoreCase(anyString())).thenReturn(Optional.empty());
        AtomicLong nextCourseId = new AtomicLong(22L);
        when(courseRepository.createAllWithConfigurations(anyList())).thenAnswer(invocation -> {
            List<Course> courses = requestedCourses(invocation);
            courses.forEach(course -> course.setId(nextCourseId.getAndIncrement()));
            return courses;
        });
        when(userRepository.findByIdWithAuthoritiesElseThrow(7L)).thenReturn(requester);
        when(courseRequestRepository.save(any(CourseRequest.class))).thenAnswer(invocation -> invocation.getArgument(0));
        when(resourceLoaderService.getResource(any())).thenReturn(new ByteArrayResource("code of conduct".getBytes(StandardCharsets.UTF_8)));

        courseRequestService.acceptRequest(1L);

        verify(mailSendingService).buildAndSendAsync(any(MailRecipientDTO.class), anyString(), eq("mail/courseRequestAcceptedEmail"), modelCaptor.capture());
        Map<String, Object> model = modelCaptor.getValue();
        assertThat(((Course) model.get("course")).getId()).isEqualTo(22L);
        Course testCourse = (Course) model.get("testCourse");
        assertThat(testCourse.getId()).isEqualTo(23L);
        assertThat(testCourse.getShortName()).isEqualTo("testNEW123");
        // The test course points at the requested course
        verify(courseLinkService).setMainCourse(argThat(course -> course.getId() == 23L), argThat(course -> course.getId() == 22L));
    }

    private static List<Course> requestedCourses(InvocationOnMock invocation) {
        List<NewCourse> newCourses = invocation.getArgument(0);
        return newCourses.stream().map(NewCourse::course).toList();
    }

    /**
     * Same regression test as above, but for the reject flow.
     */
    @Test
    void rejectRequestShouldSendEmailWithEagerlyLoadedRequesterNotMergedProxy() {
        User requester = createRequester();
        CourseRequest pendingRequest = createPendingRequest(requester);

        when(courseRequestRepository.findOneWithEagerRelationshipsById(1L)).thenReturn(Optional.of(pendingRequest));

        // Simulate merge() behavior: return a new entity where the requester association is null
        when(courseRequestRepository.save(any(CourseRequest.class))).thenAnswer(invocation -> {
            CourseRequest original = invocation.getArgument(0);
            CourseRequest merged = new CourseRequest();
            merged.setId(original.getId());
            merged.setTitle(original.getTitle());
            merged.setShortName(original.getShortName());
            merged.setStatus(original.getStatus());
            merged.setDecisionReason(original.getDecisionReason());
            merged.setRequester(null);
            return merged;
        });

        courseRequestService.rejectRequest(1L, "Not enough justification");

        verify(mailSendingService).buildAndSendAsync(mailRecipientCaptor.capture(), anyString(), eq("mail/courseRequestRejectedEmail"), anyMap());
        assertThat(mailRecipientCaptor.getValue()).isEqualTo(MailRecipientDTO.from(requester));
    }

    /**
     * Verifies that createCourseRequest sends the received confirmation email with the
     * eagerly loaded requester User, not from the post-save entity. While new entities
     * use persist() (which preserves the association), this test ensures the defensive
     * pattern is in place for consistency with accept/reject.
     */
    @Test
    void createCourseRequestShouldSendReceivedEmailWithCorrectRequester() {
        User requester = createRequester();
        when(userRepository.getUserWithAuthorities()).thenReturn(requester);
        when(courseRepository.existsByShortNameIgnoreCase("NEW123")).thenReturn(false);
        when(courseRequestRepository.findOneByShortNameIgnoreCase("NEW123")).thenReturn(Optional.empty());

        // save() returns a new entity without requester (simulates merge behavior for defensive testing)
        when(courseRequestRepository.savePendingWithReservedNames(any(CourseRequest.class), eq(5))).thenAnswer(invocation -> {
            CourseRequest original = invocation.getArgument(0);
            CourseRequest saved = new CourseRequest();
            saved.setId(42L);
            saved.setTitle(original.getTitle());
            saved.setShortName(original.getShortName());
            saved.setSemester(original.getSemester());
            saved.setStartDate(original.getStartDate());
            saved.setEndDate(original.getEndDate());
            saved.setTestCourse(original.isTestCourse());
            saved.setReason(original.getReason());
            saved.setStatus(original.getStatus());
            saved.setRequester(null);
            return saved;
        });
        when(courseRequestRepository.findOneWithEagerRelationshipsById(42L)).thenAnswer(invocation -> {
            CourseRequest refetched = new CourseRequest();
            refetched.setId(42L);
            refetched.setTitle("New Course");
            refetched.setShortName("NEW123");
            refetched.setStatus(CourseRequestStatus.PENDING);
            refetched.setRequester(requester);
            return Optional.of(refetched);
        });

        var createDTO = new CourseRequestCreateDTO("New Course", "NEW123", "WS25", ZonedDateTime.now().minusDays(1), ZonedDateTime.now().plusDays(10), false, null, "Need a course",
                false, null);
        courseRequestService.createCourseRequest(createDTO);

        // Verify received email was sent with the original requester, not from the saved entity
        verify(mailSendingService).buildAndSendAsync(mailRecipientCaptor.capture(), eq("email.courseRequest.received.title"), eq("mail/courseRequestReceivedEmail"), anyMap());
        assertThat(mailRecipientCaptor.getValue()).isEqualTo(MailRecipientDTO.from(requester));

        // Verify contact notification was also sent
        verify(mailSendingService).buildAndSendAsync(any(MailRecipientDTO.class), eq("email.courseRequest.contact.title"), any(List.class), eq("mail/courseRequestContactEmail"),
                anyMap());
    }

    private User createRequester() {
        User requester = new User();
        requester.setId(7L);
        requester.setLogin("instructor1");
        requester.setEmail("instructor@uni.test");
        requester.setLangKey("en");
        return requester;
    }

    private CourseRequest createPendingRequest(User requester) {
        CourseRequest request = new CourseRequest();
        request.setId(1L);
        request.setTitle("New Course");
        request.setShortName("NEW123");
        request.setSemester("WS25");
        request.setStartDate(ZonedDateTime.now().minusDays(1));
        request.setEndDate(ZonedDateTime.now().plusDays(10));
        request.setStatus(CourseRequestStatus.PENDING);
        request.setRequester(requester);
        return request;
    }
}
