package de.tum.cit.aet.artemis.lti;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.any;
import static org.mockito.Mockito.anyBoolean;
import static org.mockito.Mockito.doNothing;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.reset;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

import java.time.ZonedDateTime;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicReference;

import jakarta.servlet.http.HttpServletResponse;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.mock.http.client.MockClientHttpRequest;
import org.springframework.security.authentication.InternalAuthenticationServiceException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.oauth2.client.registration.ClientRegistration;
import org.springframework.security.oauth2.core.oidc.OidcIdToken;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;
import org.springframework.web.util.UriComponentsBuilder;

import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.ObjectNode;

import de.tum.cit.aet.artemis.account.domain.User;
import de.tum.cit.aet.artemis.account.service.ldap.LdapUserService;
import de.tum.cit.aet.artemis.account.test_repository.UserTestRepository;
import de.tum.cit.aet.artemis.assessment.domain.AssessmentType;
import de.tum.cit.aet.artemis.assessment.domain.Feedback;
import de.tum.cit.aet.artemis.assessment.domain.FeedbackType;
import de.tum.cit.aet.artemis.assessment.domain.Result;
import de.tum.cit.aet.artemis.assessment.domain.Visibility;
import de.tum.cit.aet.artemis.assessment.repository.ResultGradeRepository;
import de.tum.cit.aet.artemis.core.config.Constants;
import de.tum.cit.aet.artemis.core.exception.AccessForbiddenAlertException;
import de.tum.cit.aet.artemis.core.exception.BadRequestAlertException;
import de.tum.cit.aet.artemis.core.exception.LtiAccountNotAcceptedException;
import de.tum.cit.aet.artemis.core.exception.LtiEmailAlreadyInUseException;
import de.tum.cit.aet.artemis.core.exception.LtiOidcSignInRequiredException;
import de.tum.cit.aet.artemis.core.test_repository.CourseTestRepository;
import de.tum.cit.aet.artemis.core.util.JsonObjectMapper;
import de.tum.cit.aet.artemis.course.domain.Course;
import de.tum.cit.aet.artemis.exam.domain.ExerciseGroup;
import de.tum.cit.aet.artemis.exercise.domain.Exercise;
import de.tum.cit.aet.artemis.exercise.domain.participation.StudentParticipation;
import de.tum.cit.aet.artemis.exercise.repository.ExerciseTestRepository;
import de.tum.cit.aet.artemis.exercise.service.ExerciseDateService;
import de.tum.cit.aet.artemis.lecture.api.LectureRepositoryApi;
import de.tum.cit.aet.artemis.lecture.domain.Lecture;
import de.tum.cit.aet.artemis.lti.config.Lti13TokenRetriever;
import de.tum.cit.aet.artemis.lti.domain.LtiPlatformConfiguration;
import de.tum.cit.aet.artemis.lti.domain.LtiResourceLaunch;
import de.tum.cit.aet.artemis.lti.domain.OnlineCourseConfiguration;
import de.tum.cit.aet.artemis.lti.dto.Lti13AgsClaim;
import de.tum.cit.aet.artemis.lti.dto.Lti13AuthenticationResponse;
import de.tum.cit.aet.artemis.lti.dto.Lti13LaunchRequest;
import de.tum.cit.aet.artemis.lti.dto.Scopes;
import de.tum.cit.aet.artemis.lti.repository.Lti13ResourceLaunchRepository;
import de.tum.cit.aet.artemis.lti.service.DeepLinkingType;
import de.tum.cit.aet.artemis.lti.service.Lti13Service;
import de.tum.cit.aet.artemis.lti.service.LtiOidcSignInService;
import de.tum.cit.aet.artemis.lti.service.LtiOidcSignInService.PendingLaunch;
import de.tum.cit.aet.artemis.lti.service.LtiService;
import de.tum.cit.aet.artemis.lti.service.OnlineCourseConfigurationService;
import de.tum.cit.aet.artemis.lti.test_repository.LtiPlatformConfigurationTestRepository;
import de.tum.cit.aet.artemis.lti.test_repository.OnlineCourseConfigurationTestRepository;
import de.tum.cit.aet.artemis.programming.domain.ProgrammingExercise;
import de.tum.cit.aet.artemis.programming.service.ProgrammingFeedbackSynthesizerService;
import de.tum.cit.aet.artemis.text.domain.TextExercise;
import uk.ac.ox.ctl.lti13.lti.Claims;

class Lti13ServiceTest {

    private Lti13Service lti13Service;

    @Mock
    private UserTestRepository userRepository;

    @Mock
    private ExerciseTestRepository exerciseRepository;

    @Mock
    private LectureRepositoryApi lectureRepositoryApi;

    @Mock
    private CourseTestRepository courseRepository;

    @Mock
    private Lti13ResourceLaunchRepository launchRepository;

    @Mock
    private LtiService ltiService;

    @Mock
    private ResultGradeRepository resultGradeRepository;

    @Mock
    private ExerciseDateService exerciseDateService;

    @Mock
    private OnlineCourseConfigurationService onlineCourseConfigurationService;

    @Mock
    private Lti13TokenRetriever tokenRetriever;

    @Mock
    private LdapUserService ldapUserService;

    @Mock
    private LtiPlatformConfigurationTestRepository ltiPlatformConfigurationRepository;

    @Mock
    private OnlineCourseConfigurationTestRepository onlineCourseConfigurationRepository;

    @Mock
    private ProgrammingFeedbackSynthesizerService programmingFeedbackSynthesizerService;

    @Mock
    private LtiOidcSignInService ltiOidcSignInService;

    private MockRestServiceServer server;

    private OidcIdToken oidcIdToken;

    private String clientRegistrationId;

    private OnlineCourseConfiguration onlineCourseConfiguration;

    private AutoCloseable closeable;

    private LtiPlatformConfiguration ltiPlatformConfiguration;

    @BeforeEach
    void init() {
        closeable = MockitoAnnotations.openMocks(this);
        RestClient.Builder restClientBuilder = RestClient.builder();
        server = MockRestServiceServer.bindTo(restClientBuilder).build();
        lti13Service = new Lti13Service(userRepository, exerciseRepository, Optional.of(lectureRepositoryApi), courseRepository, launchRepository, ltiService,
                resultGradeRepository, tokenRetriever, onlineCourseConfigurationService, restClientBuilder.build(), Optional.of(ldapUserService),
                ltiPlatformConfigurationRepository, onlineCourseConfigurationRepository, programmingFeedbackSynthesizerService, exerciseDateService, ltiOidcSignInService);
        clientRegistrationId = "clientId";
        onlineCourseConfiguration = new OnlineCourseConfiguration();
        onlineCourseConfiguration.setUserPrefix("prefix");
        oidcIdToken = mock(OidcIdToken.class);

        ltiPlatformConfiguration = new LtiPlatformConfiguration();
        ltiPlatformConfiguration.setRegistrationId("client-registration");
    }

    @AfterEach
    void tearDown() throws Exception {
        if (closeable != null) {
            closeable.close();
        }
        reset(userRepository, exerciseRepository, courseRepository, launchRepository, ltiService, resultGradeRepository, onlineCourseConfigurationService, tokenRetriever);
    }

    @Test
    void performLaunch_exerciseFound() {
        MockExercise result = getMockExercise(true);

        when(oidcIdToken.getClaim("sub")).thenReturn("1");
        when(oidcIdToken.getClaim("iss")).thenReturn("https://otherDomain.com");
        when(oidcIdToken.getClaim(Claims.LTI_DEPLOYMENT_ID)).thenReturn("1");
        ObjectNode jsonObject = JsonObjectMapper.get().createObjectNode();
        jsonObject.put("id", "resourceLinkUrl");
        when(oidcIdToken.getClaim(Claims.RESOURCE_LINK)).thenReturn(jsonObject);
        prepareForPerformExerciseLaunch(result.courseId(), result.exerciseId(), true);

        lti13Service.performLaunch(oidcIdToken, clientRegistrationId);

        verify(launchRepository).findByIssAndSubAndDeploymentIdAndResourceLinkId("https://otherDomain.com", "1", "1", "resourceLinkUrl");
        verify(launchRepository).save(any());
    }

    @Test
    void performLaunch_platformWithOidcSignIn_keepsTheLaunchInsteadOfCreatingAnAccount() {
        MockExercise exercise = getMockExercise(true);
        prepareResourceLinkClaims();
        prepareForPerformExerciseLaunch(exercise.courseId(), exercise.exerciseId(), true);
        when(oidcIdToken.getTokenValue()).thenReturn("lti-id-token");
        doReturn(true).when(ltiOidcSignInService).isSignInRequired(clientRegistrationId, "testuser@email.com");
        doReturn("handle").when(ltiOidcSignInService).keepUntilSignIn(eq("testuser@email.com"), any(), eq("lti-id-token"));

        assertThatExceptionOfType(LtiOidcSignInRequiredException.class).isThrownBy(() -> lti13Service.performLaunch(oidcIdToken, clientRegistrationId))
                .satisfies(exception -> assertThat(exception.getHandle()).isEqualTo("handle"));

        verify(ltiService, never()).createNewUserFromLaunchRequest(any(), any(), any(), any());
        verify(ltiService, never()).authenticateLtiUser(any(), any(), any(), any(), anyBoolean());
        verify(ltiService, never()).onSuccessfulLtiAuthentication(any(), any());
        verify(launchRepository, never()).save(any());
    }

    @Test
    void performLaunch_platformWithOidcSignIn_takesPrecedenceOverRequireExistingUser() {
        MockExercise exercise = getMockExercise(true);
        prepareResourceLinkClaims();
        prepareForPerformExerciseLaunch(exercise.courseId(), exercise.exerciseId(), true);
        OnlineCourseConfiguration requiringExistingUser = new OnlineCourseConfiguration();
        requiringExistingUser.setRequireExistingUser(true);
        doReturn(Optional.of(requiringExistingUser)).when(onlineCourseConfigurationRepository).findByCourseId(exercise.courseId());
        doReturn(true).when(ltiOidcSignInService).isSignInRequired(clientRegistrationId, "testuser@email.com");
        doReturn("handle").when(ltiOidcSignInService).keepUntilSignIn(any(), any(), any());

        assertThatExceptionOfType(LtiOidcSignInRequiredException.class).isThrownBy(() -> lti13Service.performLaunch(oidcIdToken, clientRegistrationId));
    }

    @Test
    void performLaunch_platformWithOidcSignIn_refusesMissingContentBeforeKeepingTheLaunch() {
        prepareForPerformLaunch(12, "https://some-artemis-domain.org/courses/12/unknown-page", true);
        doReturn(true).when(ltiOidcSignInService).isSignInRequired(any(), any());

        assertThatExceptionOfType(BadRequestAlertException.class).isThrownBy(() -> lti13Service.performLaunch(oidcIdToken, clientRegistrationId));

        verify(ltiOidcSignInService, never()).keepUntilSignIn(any(), any(), any());
    }

    @Test
    void completeLaunchAfterOidcSignIn_associatesTheLaunchAndEnrolsInTheCourse() {
        MockExercise exercise = getMockExercise(true);
        User user = userWithEmail("Testuser@Email.com");
        Lti13LaunchRequest launchRequest = pendingLaunchRequest("https://some-artemis-domain.org/courses/" + exercise.courseId() + "/exercises/" + exercise.exerciseId());
        doReturn(Optional.of(new PendingLaunch("testuser@email.com", launchRequest, "lti-id-token"))).when(ltiOidcSignInService).take("handle");
        doReturn(Optional.of(getMockCourse(exercise.courseId()))).when(courseRepository).findById(exercise.courseId());

        Lti13AuthenticationResponse response = lti13Service.completeLaunchAfterOidcSignIn("handle", user);

        assertThat(response.targetLinkUri()).isEqualTo(launchRequest.targetLinkUri());
        assertThat(response.ltiIdToken()).isEqualTo("lti-id-token");
        assertThat(response.clientRegistrationId()).isEqualTo(clientRegistrationId);
        assertThat(response.oidcSignInHandle()).isNull();
        ArgumentCaptor<LtiResourceLaunch> savedLaunch = ArgumentCaptor.forClass(LtiResourceLaunch.class);
        verify(launchRepository).save(savedLaunch.capture());
        assertThat(savedLaunch.getValue().getUser()).isSameAs(user);
        assertThat(savedLaunch.getValue().getScoreLineItemUrl()).isEqualTo("https://platform.example/lineitems/1");
        verify(ltiService).onSuccessfulLtiAuthentication(eq(user), any());
    }

    @Test
    void completeLaunchAfterOidcSignIn_otherEmailAddress_isRefusedWithoutAssociation() {
        MockExercise exercise = getMockExercise(true);
        Lti13LaunchRequest launchRequest = pendingLaunchRequest("https://some-artemis-domain.org/courses/" + exercise.courseId() + "/exercises/" + exercise.exerciseId());
        doReturn(Optional.of(new PendingLaunch("testuser@email.com", launchRequest, "lti-id-token"))).when(ltiOidcSignInService).take("handle");

        assertThatExceptionOfType(AccessForbiddenAlertException.class)
                .isThrownBy(() -> lti13Service.completeLaunchAfterOidcSignIn("handle", userWithEmail("someone-else@email.com")));

        verify(launchRepository, never()).save(any());
        verify(ltiService, never()).onSuccessfulLtiAuthentication(any(), any());
    }

    @Test
    void completeLaunchAfterOidcSignIn_unknownHandle_isRefused() {
        doReturn(Optional.empty()).when(ltiOidcSignInService).take("handle");

        assertThatExceptionOfType(BadRequestAlertException.class).isThrownBy(() -> lti13Service.completeLaunchAfterOidcSignIn("handle", userWithEmail("testuser@email.com")));

        verifyNoInteractions(launchRepository);
    }

    private void prepareResourceLinkClaims() {
        when(oidcIdToken.getClaim("sub")).thenReturn("1");
        when(oidcIdToken.getClaim("iss")).thenReturn("https://otherDomain.com");
        when(oidcIdToken.getClaim(Claims.LTI_DEPLOYMENT_ID)).thenReturn("1");
        ObjectNode jsonObject = JsonObjectMapper.get().createObjectNode();
        jsonObject.put("id", "resourceLinkUrl");
        when(oidcIdToken.getClaim(Claims.RESOURCE_LINK)).thenReturn(jsonObject);
    }

    private Lti13LaunchRequest pendingLaunchRequest(String targetLinkUri) {
        return new Lti13LaunchRequest("https://otherDomain.com", "1", "1", "resourceLinkUrl", targetLinkUri, new Lti13AgsClaim("https://platform.example/lineitems/1"),
                clientRegistrationId);
    }

    private static User userWithEmail(String email) {
        User user = new User();
        user.setId(5L);
        user.setLogin("signed-in");
        user.setEmail(email);
        return user;
    }

    @Test
    void performLaunch_invalidToken() {
        MockExercise exercise = this.getMockExercise(true);
        prepareForPerformExerciseLaunch(exercise.courseId, exercise.exerciseId, true);

        assertThatIllegalArgumentException().isThrownBy(() -> lti13Service.performLaunch(oidcIdToken, clientRegistrationId));

        verifyNoInteractions(launchRepository);
    }

    @Test
    void performLaunch_exerciseNotFound() {
        OidcIdToken oidcIdToken = mock(OidcIdToken.class);
        doReturn("https://some-artemis-domain.org/courses/1/exercises/100000").when(oidcIdToken).getClaim(Claims.TARGET_LINK_URI);

        assertThatExceptionOfType(BadRequestAlertException.class).isThrownBy(() -> lti13Service.performLaunch(oidcIdToken, clientRegistrationId));

        verify(userRepository, never()).save(any());
    }

    @Test
    void performLaunch_exerciseNotFoundInvalidPath() {
        OidcIdToken oidcIdToken = mock(OidcIdToken.class);
        doReturn("https://some-artemis-domain.org/with/invalid/path/to/exercise/11").when(oidcIdToken).getClaim(Claims.TARGET_LINK_URI);

        assertThatExceptionOfType(BadRequestAlertException.class).isThrownBy(() -> lti13Service.performLaunch(oidcIdToken, clientRegistrationId));

        verify(userRepository, never()).save(any());
    }

    @Test
    void performLaunch_malformedUrl() {
        OidcIdToken oidcIdToken = mock(OidcIdToken.class);
        doReturn("path").when(oidcIdToken).getClaim(Claims.TARGET_LINK_URI);

        assertThatExceptionOfType(BadRequestAlertException.class).isThrownBy(() -> lti13Service.performLaunch(oidcIdToken, clientRegistrationId));

        verify(userRepository, never()).save(any());
    }

    @ParameterizedTest
    @ValueSource(strings = { "https://some-artemis-domain.org/courses/234", "https://some-artemis-domain.org/courses/234/exercises",
            "https://some-artemis-domain.org/exericses/123", "https://some-artemis-domain.org/something/courses/234/exercises/123" })
    void performLaunch_invalidPath(String invalidPath) {
        OidcIdToken oidcIdToken = mock(OidcIdToken.class);
        doReturn(invalidPath).when(oidcIdToken).getClaim(Claims.TARGET_LINK_URI);

        assertThatExceptionOfType(BadRequestAlertException.class).isThrownBy(() -> lti13Service.performLaunch(oidcIdToken, clientRegistrationId));
    }

    @Test
    void performLaunch_courseNotFound() {
        long courseId = 1000L;
        long exerciseId = 123L;
        prepareForPerformExerciseLaunch(courseId, exerciseId, true);

        when(courseRepository.findByIdElseThrow(courseId)).thenThrow(new BadRequestAlertException("Course not found", "LTI", "ltiCourseNotFound"));
        when(courseRepository.findById(courseId)).thenReturn(Optional.empty());

        assertThatExceptionOfType(BadRequestAlertException.class).isThrownBy(() -> lti13Service.performLaunch(oidcIdToken, clientRegistrationId)).withMessage("Course not found")
                .satisfies(exception -> {
                    assertThat(exception.getEntityName()).isEqualTo("LTI");
                    assertThat(exception.getErrorKey()).isEqualTo("ltiCourseNotFound");
                });
    }

    @Test
    void performLaunch_notOnlineCourse() {
        MockExercise exercise = this.getMockExercise(false);
        OidcIdToken oidcIdToken = mock(OidcIdToken.class);
        doReturn("https://some-artemis-domain.org/courses/" + exercise.courseId + "/exercises/" + exercise.exerciseId).when(oidcIdToken).getClaim(Claims.TARGET_LINK_URI);

        assertThatExceptionOfType(BadRequestAlertException.class).isThrownBy(() -> lti13Service.performLaunch(oidcIdToken, clientRegistrationId));
    }

    @Test
    void performLaunch_hasTargetLinkWithoutExerciseCalled() {
        when(oidcIdToken.getClaim("sub")).thenReturn("1");
        when(oidcIdToken.getClaim("iss")).thenReturn("https://otherDomain.com");
        when(oidcIdToken.getClaim(Claims.LTI_DEPLOYMENT_ID)).thenReturn("1");
        ObjectNode jsonObject = JsonObjectMapper.get().createObjectNode();
        jsonObject.put("id", "resourceLinkUrl");
        when(oidcIdToken.getClaim(Claims.RESOURCE_LINK)).thenReturn(jsonObject);
        prepareForPerformCompetencyLaunch(1L, true);

        lti13Service.performLaunch(oidcIdToken, clientRegistrationId);

        verify(launchRepository).findByIssAndSubAndDeploymentIdAndResourceLinkId("https://otherDomain.com", "1", "1", "resourceLinkUrl");
        verify(launchRepository).save(any());
    }

    @Test
    void performLaunch_exerciseOfAnotherCourse_isRefused() {
        MockExercise exerciseOfOtherCourse = getMockExercise(true);
        long launchedCourseId = 13;
        prepareForPerformLaunch(launchedCourseId, "https://some-artemis-domain.org/courses/" + launchedCourseId + "/exercises/" + exerciseOfOtherCourse.exerciseId(), true);

        assertThatExceptionOfType(BadRequestAlertException.class).isThrownBy(() -> lti13Service.performLaunch(oidcIdToken, clientRegistrationId))
                .withMessageContaining("Content not found");

        verify(launchRepository, never()).save(any());
        verify(ltiService, never()).onSuccessfulLtiAuthentication(any(), any());
    }

    @Test
    void performLaunch_newAccountWithCollisionSuffix_isLookedUpUnderTheLoginItGot() {
        MockExercise result = getMockExercise(true);
        when(oidcIdToken.getClaim("sub")).thenReturn("1");
        when(oidcIdToken.getClaim("iss")).thenReturn("https://otherDomain.com");
        when(oidcIdToken.getClaim(Claims.LTI_DEPLOYMENT_ID)).thenReturn("1");
        ObjectNode jsonObject = JsonObjectMapper.get().createObjectNode();
        jsonObject.put("id", "resourceLinkUrl");
        when(oidcIdToken.getClaim(Claims.RESOURCE_LINK)).thenReturn(jsonObject);
        when(oidcIdToken.getPreferredUsername()).thenReturn("john");
        prepareForPerformExerciseLaunch(result.courseId(), result.exerciseId(), true);
        // The derived login is taken by an account with another email, so the new account got a suffix.
        doReturn(new UsernamePasswordAuthenticationToken("prefix_john2", "password")).when(ltiService).createNewUserFromLaunchRequest(any(), any(), any(), any());
        doReturn(Optional.of(new User())).when(userRepository).findOneWithAuthoritiesByLogin("prefix_john2");

        lti13Service.performLaunch(oidcIdToken, clientRegistrationId);

        verify(userRepository).findOneWithAuthoritiesByLogin("prefix_john2");
        verify(userRepository, times(1)).findOneWithAuthoritiesByLogin(any());
    }

    @Test
    void performLaunch_personOnlyTheDirectoryKnows_getsTheAccountFromTheDirectory() {
        launchWithoutAccountOfTheLogin();
        doReturn(Optional.of(new User())).when(ltiService).findOrCreateUserOfDirectory(eq("testuser@email.com"), anyBoolean());

        lti13Service.performLaunch(oidcIdToken, clientRegistrationId);

        verify(ltiService).findOrCreateUserOfDirectory(eq("testuser@email.com"), anyBoolean());
        verify(ltiService, never()).createNewUserFromLaunchRequest(any(), any(), any(), any());
    }

    @Test
    void performLaunch_personOnlyTheDirectoryKnows_isAskedToSignInWhenNoAccountMayBeCreated() {
        launchWithoutAccountOfTheLogin();
        doReturn(Optional.empty()).when(ltiService).findOrCreateUserOfDirectory(eq("testuser@email.com"), anyBoolean());

        assertThatExceptionOfType(LtiEmailAlreadyInUseException.class).isThrownBy(() -> lti13Service.performLaunch(oidcIdToken, clientRegistrationId));

        verify(launchRepository, never()).save(any());
    }

    private void launchWithoutAccountOfTheLogin() {
        MockExercise result = getMockExercise(true);
        when(oidcIdToken.getClaim("sub")).thenReturn("1");
        when(oidcIdToken.getClaim("iss")).thenReturn("https://otherDomain.com");
        when(oidcIdToken.getClaim(Claims.LTI_DEPLOYMENT_ID)).thenReturn("1");
        ObjectNode jsonObject = JsonObjectMapper.get().createObjectNode();
        jsonObject.put("id", "resourceLinkUrl");
        when(oidcIdToken.getClaim(Claims.RESOURCE_LINK)).thenReturn(jsonObject);
        prepareForPerformExerciseLaunch(result.courseId(), result.exerciseId(), true);
        when(ldapUserService.findLoginByAnyEmail("testuser@email.com")).thenReturn(Optional.of("directorylogin"));
        doReturn(Optional.empty()).when(userRepository).findOneWithAuthoritiesByLogin("directorylogin");
    }

    @Test
    void performLaunch_refusedAccount_leavesNoLaunchAssociationBehind() {
        MockExercise result = getMockExercise(true);
        when(oidcIdToken.getClaim("sub")).thenReturn("1");
        when(oidcIdToken.getClaim("iss")).thenReturn("https://otherDomain.com");
        when(oidcIdToken.getClaim(Claims.LTI_DEPLOYMENT_ID)).thenReturn("1");
        ObjectNode jsonObject = JsonObjectMapper.get().createObjectNode();
        jsonObject.put("id", "resourceLinkUrl");
        when(oidcIdToken.getClaim(Claims.RESOURCE_LINK)).thenReturn(jsonObject);
        prepareForPerformExerciseLaunch(result.courseId(), result.exerciseId(), true);
        doThrow(new InternalAuthenticationServiceException("refused")).when(ltiService).authenticateLtiUser(any(), any(), any(), any(), anyBoolean());

        assertThatExceptionOfType(InternalAuthenticationServiceException.class).isThrownBy(() -> lti13Service.performLaunch(oidcIdToken, clientRegistrationId));

        verify(launchRepository, never()).save(any());
    }

    @Test
    void performLaunch_existingAccountThatSignsInByHand_keepsTheLaunchAssociation() {
        MockExercise result = getMockExercise(true);
        when(oidcIdToken.getClaim("sub")).thenReturn("1");
        when(oidcIdToken.getClaim("iss")).thenReturn("https://otherDomain.com");
        when(oidcIdToken.getClaim(Claims.LTI_DEPLOYMENT_ID)).thenReturn("1");
        ObjectNode jsonObject = JsonObjectMapper.get().createObjectNode();
        jsonObject.put("id", "resourceLinkUrl");
        when(oidcIdToken.getClaim(Claims.RESOURCE_LINK)).thenReturn(jsonObject);
        prepareForPerformExerciseLaunch(result.courseId(), result.exerciseId(), true);
        doThrow(new LtiEmailAlreadyInUseException()).when(ltiService).authenticateLtiUser(any(), any(), any(), any(), anyBoolean());

        assertThatExceptionOfType(LtiEmailAlreadyInUseException.class).isThrownBy(() -> lti13Service.performLaunch(oidcIdToken, clientRegistrationId));

        verify(launchRepository).save(any());
    }

    @Test
    void performLaunch_accountThatIsNotAcceptedFromALaunch_leavesNoLaunchAssociationBehind() {
        MockExercise result = getMockExercise(true);
        when(oidcIdToken.getClaim("sub")).thenReturn("1");
        when(oidcIdToken.getClaim("iss")).thenReturn("https://otherDomain.com");
        when(oidcIdToken.getClaim(Claims.LTI_DEPLOYMENT_ID)).thenReturn("1");
        ObjectNode jsonObject = JsonObjectMapper.get().createObjectNode();
        jsonObject.put("id", "resourceLinkUrl");
        when(oidcIdToken.getClaim(Claims.RESOURCE_LINK)).thenReturn(jsonObject);
        prepareForPerformExerciseLaunch(result.courseId(), result.exerciseId(), true);
        doThrow(new LtiAccountNotAcceptedException()).when(ltiService).authenticateLtiUser(any(), any(), any(), any(), anyBoolean());

        assertThatExceptionOfType(LtiAccountNotAcceptedException.class).isThrownBy(() -> lti13Service.performLaunch(oidcIdToken, clientRegistrationId));

        verify(launchRepository, never()).save(any());
    }

    @Test
    void performLaunch_withoutAccountForTheEmailWhenAnExistingUserIsRequired_isRefusedBeforeAnythingIsSaved() {
        MockExercise result = getMockExercise(true);
        OnlineCourseConfiguration configuration = new OnlineCourseConfiguration();
        configuration.setRequireExistingUser(true);
        prepareForPerformExerciseLaunch(result.courseId(), result.exerciseId(), true);
        doReturn(Optional.of(configuration)).when(onlineCourseConfigurationRepository).findByCourseId(result.courseId());

        assertThatExceptionOfType(InternalAuthenticationServiceException.class).isThrownBy(() -> lti13Service.performLaunch(oidcIdToken, clientRegistrationId));

        verify(launchRepository, never()).save(any());
        verify(userRepository, never()).findOneWithAuthoritiesByLogin(any());
    }

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = { "  ", "no-at-sign", "student@@example.com", "a b@example.com", "@example.com" })
    void performLaunch_withoutUsableEmail_isRefusedBeforeAnAccountIsCreated(String email) {
        MockExercise result = getMockExercise(true);
        prepareForPerformExerciseLaunch(result.courseId(), result.exerciseId(), true);
        when(oidcIdToken.getEmail()).thenReturn(email);

        assertThatExceptionOfType(InternalAuthenticationServiceException.class).isThrownBy(() -> lti13Service.performLaunch(oidcIdToken, clientRegistrationId));

        verify(ltiService, never()).createNewUserFromLaunchRequest(any(), any(), any(), any());
    }

    @Test
    void performLaunch_lectureOfAnotherCourse_isRefused() {
        long launchedCourseId = 13;
        Lecture lectureOfOtherCourse = new Lecture();
        lectureOfOtherCourse.setCourse(getMockCourse(12));
        when(lectureRepositoryApi.findById(456L)).thenReturn(Optional.of(lectureOfOtherCourse));
        prepareForPerformLaunch(launchedCourseId, "https://some-artemis-domain.org/courses/" + launchedCourseId + "/lectures/456", true);

        assertThatExceptionOfType(BadRequestAlertException.class).isThrownBy(() -> lti13Service.performLaunch(oidcIdToken, clientRegistrationId))
                .withMessageContaining("Content not found");

        verify(launchRepository, never()).save(any());
    }

    @Test
    void performLaunch_lectureWithoutCourse_isRefused() {
        long launchedCourseId = 13;
        when(lectureRepositoryApi.findById(456L)).thenReturn(Optional.of(new Lecture()));
        prepareForPerformLaunch(launchedCourseId, "https://some-artemis-domain.org/courses/" + launchedCourseId + "/lectures/456", true);

        assertThatExceptionOfType(BadRequestAlertException.class).isThrownBy(() -> lti13Service.performLaunch(oidcIdToken, clientRegistrationId));
    }

    @Test
    void performLaunch_examExercise_isRefused() {
        MockExercise exercise = getMockExercise(true);
        Exercise examExercise = new TextExercise();
        examExercise.setId(135L);
        examExercise.setExerciseGroup(new ExerciseGroup());
        doReturn(Optional.of(examExercise)).when(exerciseRepository).findById(135L);
        prepareForPerformLaunch(exercise.courseId(), "https://some-artemis-domain.org/courses/" + exercise.courseId() + "/exercises/135", true);

        assertThatExceptionOfType(BadRequestAlertException.class).isThrownBy(() -> lti13Service.performLaunch(oidcIdToken, clientRegistrationId))
                .withMessageContaining("Content not found");

        verify(launchRepository, never()).save(any());
    }

    @Test
    void performLaunch_onlineCourseConfigurationNull() {
        when(oidcIdToken.getClaim("sub")).thenReturn("1");
        when(oidcIdToken.getClaim("iss")).thenReturn("https://otherDomain.com");
        when(oidcIdToken.getClaim(Claims.LTI_DEPLOYMENT_ID)).thenReturn("1");
        ObjectNode jsonObject = JsonObjectMapper.get().createObjectNode();
        jsonObject.put("id", "resourceLinkUrl");
        when(oidcIdToken.getClaim(Claims.RESOURCE_LINK)).thenReturn(jsonObject);
        prepareForPerformCompetencyLaunch(1L, false);

        assertThatExceptionOfType(BadRequestAlertException.class).isThrownBy(() -> lti13Service.performLaunch(oidcIdToken, clientRegistrationId))
                .withMessageContaining("LTI is not configured for this course");
    }

    @Test
    void createUsernameFromLaunchRequest_fromUsername() {
        when(oidcIdToken.getPreferredUsername()).thenReturn("john");

        String username = lti13Service.createUsernameFromLaunchRequest(oidcIdToken, onlineCourseConfiguration);

        assertThat(username).isEqualTo("prefix_john");
    }

    @Test
    void createUsernameFromLaunchRequest_lowercasesEverySource() {
        // Every source of the login is external, and the account is later looked up by an exact match, so an uppercase
        // letter anywhere would create a login that can never be found again.
        onlineCourseConfiguration.setUserPrefix("Prefix");
        when(oidcIdToken.getPreferredUsername()).thenReturn("John");

        assertThat(lti13Service.createUsernameFromLaunchRequest(oidcIdToken, onlineCourseConfiguration)).isEqualTo("prefix_john");

        when(oidcIdToken.getPreferredUsername()).thenReturn("");
        when(oidcIdToken.getGivenName()).thenReturn("Jon");
        when(oidcIdToken.getFamilyName()).thenReturn("Snow");

        assertThat(lti13Service.createUsernameFromLaunchRequest(oidcIdToken, onlineCourseConfiguration)).isEqualTo("prefix_jonsnow");

        when(oidcIdToken.getGivenName()).thenReturn("");
        when(oidcIdToken.getFamilyName()).thenReturn("");
        when(oidcIdToken.getEmail()).thenReturn("Jon.Snow@email.com");

        assertThat(lti13Service.createUsernameFromLaunchRequest(oidcIdToken, onlineCourseConfiguration)).isEqualTo("prefix_jon.snow");
    }

    @Test
    void createUsernameFromLaunchRequest_fromFullname() {
        when(oidcIdToken.getPreferredUsername()).thenReturn("");
        when(oidcIdToken.getGivenName()).thenReturn("jon");
        when(oidcIdToken.getFamilyName()).thenReturn("snow");

        String username = lti13Service.createUsernameFromLaunchRequest(oidcIdToken, onlineCourseConfiguration);

        assertThat(username).isEqualTo("prefix_jonsnow");
    }

    @Test
    void createUsernameFromLaunchRequest_fromEmailNoFamilyName() {
        when(oidcIdToken.getPreferredUsername()).thenReturn("");
        when(oidcIdToken.getGivenName()).thenReturn("john");
        when(oidcIdToken.getFamilyName()).thenReturn("");
        when(oidcIdToken.getEmail()).thenReturn("jon.snow@email.com");

        String username = lti13Service.createUsernameFromLaunchRequest(oidcIdToken, onlineCourseConfiguration);

        assertThat(username).isEqualTo("prefix_jon.snow");
    }

    @Test
    void createUsernameFromLaunchRequest_fromEmail() {
        when(oidcIdToken.getPreferredUsername()).thenReturn("");
        when(oidcIdToken.getGivenName()).thenReturn("");
        when(oidcIdToken.getFamilyName()).thenReturn("");
        when(oidcIdToken.getEmail()).thenReturn("jon.snow@email.com");

        String username = lti13Service.createUsernameFromLaunchRequest(oidcIdToken, onlineCourseConfiguration);

        assertThat(username).isEqualTo("prefix_jon.snow");
    }

    @Test
    void buildLtiResponseCallLtiService() {

        lti13Service.buildLtiResponse(UriComponentsBuilder.newInstance(), mock(HttpServletResponse.class));

        verify(ltiService).buildLtiResponse(any(), any());
    }

    @Test
    void onNewResultNoOnlineCourseConfiguration() {
        Course course = createOnlineCourse();
        Exercise exercise = new ProgrammingExercise();
        exercise.setCourse(course);
        StudentParticipation participation = new StudentParticipation();
        participation.setExercise(exercise);

        doReturn(course).when(courseRepository).findByIdElseThrow(course.getId());
        doReturn(null).when(onlineCourseConfigurationService).getClientRegistration(any());
        doReturn(Optional.of(ltiPlatformConfiguration)).when(ltiPlatformConfigurationRepository).findByRegistrationId(any());

        lti13Service.onNewResult(participation);

        verifyNoInteractions(resultGradeRepository);
        server.verify();
    }

    @Test
    void onNewResultNoLaunchesForUser() {
        Course course = createOnlineCourse();
        User user = new User();
        user.setId(1L);
        Exercise exercise = new ProgrammingExercise();
        exercise.setCourse(course);
        StudentParticipation participation = new StudentParticipation();
        participation.setExercise(exercise);
        participation.setParticipant(user);
        participation.setId(1L);

        doReturn(course).when(courseRepository).findByIdElseThrow(course.getId());
        doReturn(mock(ClientRegistration.class)).when(onlineCourseConfigurationService).getClientRegistration(any());
        doReturn(List.of()).when(launchRepository).findByUserAndExercise(user, exercise);
        doReturn(Optional.of(ltiPlatformConfiguration)).when(ltiPlatformConfigurationRepository).findByRegistrationId(any());

        lti13Service.onNewResult(participation);

        verifyNoInteractions(resultGradeRepository);
        server.verify();
    }

    @Test
    void onNewResultNoResultForUser() {
        Course course = createOnlineCourse();
        course.setOnlineCourse(true);
        User user = new User();
        user.setId(1L);
        Exercise exercise = new ProgrammingExercise();
        exercise.setCourse(course);
        StudentParticipation participation = new StudentParticipation();
        participation.setExercise(exercise);
        participation.setParticipant(user);
        participation.setId(1L);
        LtiResourceLaunch launch = new LtiResourceLaunch();
        ClientRegistration clientRegistration = mock(ClientRegistration.class);

        doReturn(course).when(courseRepository).findByIdElseThrow(course.getId());
        doReturn(clientRegistration).when(onlineCourseConfigurationService).getClientRegistration(any());
        doReturn(List.of(launch)).when(launchRepository).findByUserAndExercise(user, exercise);
        doReturn(Optional.empty()).when(resultGradeRepository).findLatestGradeRelevantResultWithCompletionDate(participation.getId());
        doReturn(Optional.of(ltiPlatformConfiguration)).when(ltiPlatformConfigurationRepository).findByRegistrationId(any());

        lti13Service.onNewResult(participation);

        verify(resultGradeRepository).findLatestGradeRelevantResultWithCompletionDate(participation.getId());
        verifyNoInteractions(tokenRetriever);
        server.verify();
    }

    @Test
    void onNewResultNoScoreUrl() {
        Result result = new Result();
        double scoreGiven = 60D;
        result.setScore(scoreGiven);

        Feedback feedback = new Feedback();
        feedback.setDetailText("Not so good");
        result.addFeedback(feedback);

        Course course = createOnlineCourse();
        course.setOnlineCourse(true);
        User user = new User();
        user.setId(1L);
        Exercise exercise = new ProgrammingExercise();
        exercise.setCourse(course);
        StudentParticipation participation = new StudentParticipation();
        participation.setExercise(exercise);
        participation.setParticipant(user);
        participation.setId(1L);
        LtiResourceLaunch launch = new LtiResourceLaunch();
        ClientRegistration clientRegistration = mock(ClientRegistration.class);

        doReturn(course).when(courseRepository).findByIdElseThrow(course.getId());
        doReturn(clientRegistration).when(onlineCourseConfigurationService).getClientRegistration(any());
        doReturn(List.of(launch)).when(launchRepository).findByUserAndExercise(user, exercise);
        doReturn(Optional.of(result)).when(resultGradeRepository).findLatestGradeRelevantResultWithCompletionDate(participation.getId());
        doReturn(Optional.of(ltiPlatformConfiguration)).when(ltiPlatformConfigurationRepository).findByRegistrationId(any());

        lti13Service.onNewResult(participation);

        verify(resultGradeRepository).findLatestGradeRelevantResultWithCompletionDate(participation.getId());
        verifyNoInteractions(tokenRetriever);
        server.verify();
    }

    @Test
    void onNewResultTokenFails() {
        Result result = new Result();
        double scoreGiven = 60D;
        result.setScore(scoreGiven);

        Feedback feedback = new Feedback();
        feedback.setDetailText("Not so good");
        result.addFeedback(feedback);

        State state = getValidStateForNewResult(result);
        LtiResourceLaunch launch = state.ltiResourceLaunch;
        User user = state.user();
        Exercise exercise = state.exercise();
        StudentParticipation participation = state.participation();
        Course course = exercise.getCourseViaExerciseGroupOrCourseMember();
        course.setOnlineCourse(true);
        ClientRegistration clientRegistration = state.clientRegistration();

        doReturn(course).when(courseRepository).findByIdElseThrow(course.getId());
        doReturn(clientRegistration).when(onlineCourseConfigurationService).getClientRegistration(any());
        doReturn(List.of(launch)).when(launchRepository).findByUserAndExercise(user, exercise);
        doReturn(Optional.of(result)).when(resultGradeRepository).findLatestGradeRelevantResultWithCompletionDate(participation.getId());
        doReturn(null).when(tokenRetriever).getToken(eq(clientRegistration), eq(Scopes.AGS_SCORE));
        doReturn(Optional.of(ltiPlatformConfiguration)).when(ltiPlatformConfigurationRepository).findByRegistrationId(any());

        lti13Service.onNewResult(participation);

        verify(resultGradeRepository).findLatestGradeRelevantResultWithCompletionDate(participation.getId());
        verify(tokenRetriever).getToken(clientRegistration, Scopes.AGS_SCORE);
        server.verify();
    }

    @ParameterizedTest
    // feedback of tests shown after the due date hidden in the views | assessment type | assessment due date passed | comment
    // the feedback of the assessor is part of the comment also before the assessment due date, since the comment is not sent again at that date
    @CsvSource(delimiter = '|', value = { "true|AUTOMATIC|true|Good job. Not so good", "false|AUTOMATIC|true|Good job. Not so good. Shown after the due date",
            "true|SEMI_AUTOMATIC|true|Good job. Not so good", "false|SEMI_AUTOMATIC|true|Good job. Not so good. Shown after the due date",
            "true|SEMI_AUTOMATIC|false|Good job. Not so good", "false|SEMI_AUTOMATIC|false|Good job. Not so good. Shown after the due date",
            "false|AUTOMATIC|false|Good job. Not so good. Shown after the due date" })
    void onNewResult(boolean afterDueDateFeedbackHidden, AssessmentType assessmentType, boolean assessmentDueDatePassed, String expectedComment) throws JacksonException {
        Result result = new Result();
        double scoreGiven = 60D;
        result.setScore(scoreGiven);
        result.setAssessmentType(assessmentType);

        Feedback feedback1 = new Feedback().type(FeedbackType.AUTOMATIC);
        Feedback feedback2 = new Feedback().type(FeedbackType.MANUAL);
        feedback1.setDetailText("Good job");
        feedback2.setDetailText("Not so good");

        result.addFeedback(feedback1);
        result.addFeedback(feedback2);
        // feedback that the learner cannot read in Artemis is not part of the comment
        result.addFeedback(new Feedback().type(FeedbackType.AUTOMATIC).detailText("Never shown").visibility(Visibility.NEVER));
        result.addFeedback(new Feedback().type(FeedbackType.AUTOMATIC).detailText("Shown after the due date").visibility(Visibility.AFTER_DUE_DATE));

        State state = getValidStateForNewResult(result);

        LtiResourceLaunch launch = state.ltiResourceLaunch;
        User user = state.user();
        Exercise exercise = state.exercise();
        // the views decide when the feedback of tests shown after the due date becomes visible
        exercise.setDueDate(ZonedDateTime.now().minusDays(1));
        exercise.setAssessmentDueDate(ZonedDateTime.now().plusDays(assessmentDueDatePassed ? -1 : 1));
        StudentParticipation participation = state.participation();
        doReturn(afterDueDateFeedbackHidden).when(exerciseDateService).isAfterDueDateFeedbackHidden(participation, assessmentType);
        Course course = exercise.getCourseViaExerciseGroupOrCourseMember();
        course.setOnlineCourse(true);
        ClientRegistration clientRegistration = state.clientRegistration();

        doReturn(List.of(launch)).when(launchRepository).findByUserAndExercise(user, exercise);
        doReturn(Optional.of(result)).when(resultGradeRepository).findLatestGradeRelevantResultWithCompletionDate(participation.getId());
        doReturn(course).when(courseRepository).findByIdElseThrow(course.getId());
        doReturn(Optional.of(ltiPlatformConfiguration)).when(ltiPlatformConfigurationRepository).findByRegistrationId(clientRegistrationId);
        doReturn(clientRegistration).when(onlineCourseConfigurationService).getClientRegistration(any());

        String accessToken = "accessToken";
        doReturn(accessToken).when(tokenRetriever).getToken(eq(clientRegistration), eq(Scopes.AGS_SCORE));

        AtomicReference<MockClientHttpRequest> capturedRequest = new AtomicReference<>();
        server.expect(requestTo(launch.getScoreLineItemUrl() + "/scores")).andExpect(method(HttpMethod.POST))
                .andExpect(request -> capturedRequest.set((MockClientHttpRequest) request)).andRespond(withSuccess());

        lti13Service.onNewResult(participation);

        // The request goes to the score endpoint of the line item, which is checked by the expectation above.
        server.verify();
        MockClientHttpRequest request = capturedRequest.get();
        assertThat(request.getHeaders().getContentType()).isEqualTo(MediaType.valueOf("application/vnd.ims.lis.v1.score+json"));

        List<String> authHeaders = request.getHeaders().get(HttpHeaders.AUTHORIZATION);
        assertThat(authHeaders).as("Score publish request must contain an Authorization header").isNotNull();
        assertThat(authHeaders).as("Score publish request must contain the corresponding Authorization Bearer token").contains(Constants.BEARER_PREFIX + accessToken);

        var requestBody = request.getBodyAsString();
        assertThat(requestBody).isNotNull();
        JsonNode body = JsonObjectMapper.get().readTree(requestBody);
        assertThat(body.get("userId").asString()).as("Invalid parameter in score publish request: userId").isEqualTo(launch.getSub());
        assertThat(body.get("timestamp").asString()).as("Parameter missing in score publish request: timestamp").isNotNull();
        assertThat(body.get("activityProgress").asString()).as("Parameter missing in score publish request: activityProgress").isNotNull();
        assertThat(body.get("gradingProgress").asString()).as("Parameter missing in score publish request: gradingProgress").isNotNull();

        assertThat(body.get("comment").asString()).as("Invalid parameter in score publish request: comment").isEqualTo(expectedComment);
        assertThat(body.get("scoreGiven").asDouble()).as("Invalid parameter in score publish request: scoreGiven").isEqualTo(scoreGiven);
        assertThat(body.get("scoreMaximum").asDouble()).as("Invalid parameter in score publish request: scoreMaximum").isEqualTo(100d);

    }

    @Test
    void onNewResultPublishesTheCompletedGradeSelectedByTheGradeRepository() {
        var manual = new Result().assessmentType(AssessmentType.MANUAL).score(60D).rated(true).completionDate(ZonedDateTime.now().minusMinutes(1));
        manual.addFeedback(new Feedback().detailText("Prior graded manual feedback"));
        var state = getValidStateForNewResult(manual);
        state.exercise().getCourseViaExerciseGroupOrCourseMember().setOnlineCourse(true);
        var participation = state.participation();
        var client = state.clientRegistration();

        doReturn(state.exercise().getCourseViaExerciseGroupOrCourseMember()).when(courseRepository).findByIdElseThrow(any());
        doReturn(List.of(state.ltiResourceLaunch())).when(launchRepository).findByUserAndExercise(state.user(), state.exercise());
        doReturn(Optional.of(manual)).when(resultGradeRepository).findLatestGradeRelevantResultWithCompletionDate(participation.getId());
        doReturn(client).when(onlineCourseConfigurationService).getClientRegistration(any());
        doReturn("accessToken").when(tokenRetriever).getToken(eq(client), eq(Scopes.AGS_SCORE));

        AtomicReference<MockClientHttpRequest> capturedRequest = new AtomicReference<>();
        server.expect(requestTo(state.ltiResourceLaunch().getScoreLineItemUrl() + "/scores")).andExpect(request -> capturedRequest.set((MockClientHttpRequest) request))
                .andRespond(withSuccess());

        lti13Service.onNewResult(participation);

        server.verify();
        var body = JsonObjectMapper.get().readTree(capturedRequest.get().getBodyAsString());
        assertThat(body.get("scoreGiven").asDouble()).isEqualTo(60D);
        assertThat(body.get("comment").asString()).isEqualTo("Prior graded manual feedback");
    }

    @Test
    void startDeepLinkingLtiConfigurationFound() {
        when(oidcIdToken.getEmail()).thenReturn("testuser@email.com");

        doReturn(Optional.of(ltiPlatformConfiguration)).when(ltiPlatformConfigurationRepository).findByRegistrationId(clientRegistrationId);
        Optional<User> user = Optional.of(new User());
        doReturn(user).when(userRepository).findOneWithAuthoritiesByLogin(any());
        doNothing().when(ltiService).authenticateLtiUser(any(), any(), any(), any(), anyBoolean());
        doNothing().when(ltiService).onSuccessfulLtiAuthentication(any(), any());

        lti13Service.startDeepLinking(oidcIdToken, clientRegistrationId);
    }

    @Test
    void startDeepLinkingPlatformNotFound() {
        when(oidcIdToken.getClaim(Claims.TARGET_LINK_URI)).thenReturn("https://some-artemis-domain.org/lti/deep-linking");
        assertThatExceptionOfType(BadRequestAlertException.class).isThrownBy(() -> lti13Service.startDeepLinking(oidcIdToken, clientRegistrationId));
    }

    @Test
    void getCourseFromTargetLink_validCoursePath() {
        String targetLinkUrl = "https://some-artemis-domain.org/courses/123";
        Course mockCourse = new Course();
        mockCourse.setId(123L);

        when(courseRepository.findById(123L)).thenReturn(Optional.of(mockCourse));

        Optional<Course> course = lti13Service.getCourseFromTargetLink(targetLinkUrl);

        assertThat(course).isPresent();
        assertThat(course.get().getId()).isEqualTo(123L);
        verify(courseRepository).findById(123L);
    }

    @Test
    void getCourseFromTargetLink_malformedUrl() {
        String targetLinkUrl = "invalid-url";

        Optional<Course> course = lti13Service.getCourseFromTargetLink(targetLinkUrl);

        assertThat(course).isEmpty();
        verifyNoInteractions(courseRepository);
    }

    @Test
    void getCourseFromTargetLink_missingCourseId() {
        String targetLinkUrl = "https://some-artemis-domain.org/with/invalid/path";

        Optional<Course> course = lti13Service.getCourseFromTargetLink(targetLinkUrl);

        assertThat(course).isEmpty();
        verifyNoInteractions(courseRepository);
    }

    @Test
    void getCourseFromTargetLink_noMatchingPath() {
        String targetLinkUrl = "https://some-artemis-domain.org/lectures/567";

        Optional<Course> course = lti13Service.getCourseFromTargetLink(targetLinkUrl);

        assertThat(course).isEmpty();
        verifyNoInteractions(courseRepository);
    }

    @Test
    void getCourseFromTargetLink_validCompetencyPath() {
        String targetLinkUrl = "https://some-artemis-domain.org/courses/456/competencies";
        Course mockCourse = new Course();
        mockCourse.setId(456L);

        when(courseRepository.findById(456L)).thenReturn(Optional.of(mockCourse));

        Optional<Course> course = lti13Service.getCourseFromTargetLink(targetLinkUrl);

        assertThat(course).isPresent();
        assertThat(course.get().getId()).isEqualTo(456L);
        verify(courseRepository).findById(456L);
    }

    @Test
    void getTargetLinkType_competencyPath() {
        String targetLinkUrl = "https://some-artemis-domain.org/courses/123/competencies";

        DeepLinkingType linkType = lti13Service.getTargetLinkType(targetLinkUrl);

        assertThat(linkType).isEqualTo(DeepLinkingType.COMPETENCY);
    }

    @Test
    void getTargetLinkType_irisPath() {
        String targetLinkUrl = "https://some-artemis-domain.org/courses/123/iris";

        DeepLinkingType linkType = lti13Service.getTargetLinkType(targetLinkUrl);

        assertThat(linkType).isEqualTo(DeepLinkingType.IRIS);
    }

    @Test
    void getTargetLinkType_legacyIrisDashboardPath() {
        // Deep links issued before the dashboard removal still point to /dashboard and must keep resolving to IRIS
        String targetLinkUrl = "https://some-artemis-domain.org/courses/123/dashboard";

        DeepLinkingType linkType = lti13Service.getTargetLinkType(targetLinkUrl);

        assertThat(linkType).isEqualTo(DeepLinkingType.IRIS);
    }

    @Test
    void getTargetLinkType_learningPath() {
        String targetLinkUrl = "https://some-artemis-domain.org/courses/123/learning-path";

        DeepLinkingType linkType = lti13Service.getTargetLinkType(targetLinkUrl);

        assertThat(linkType).isEqualTo(DeepLinkingType.LEARNING_PATH);
    }

    @Test
    void getTargetLinkType_unknownPath() {
        String targetLinkUrl = "https://some-artemis-domain.org/courses/123/invalid-path";

        assertThatExceptionOfType(BadRequestAlertException.class).isThrownBy(() -> lti13Service.getTargetLinkType(targetLinkUrl)).withMessage("Content type not found");
    }

    @Test
    void getLectureFromTargetLink_validLecturePath() {
        String targetLinkUrl = "https://some-artemis-domain.org/courses/123/lectures/456";
        Lecture mockLecture = new Lecture();
        mockLecture.setId(456L);

        when(lectureRepositoryApi.findById(456L)).thenReturn(Optional.of(mockLecture));

        Optional<Lecture> lecture = lti13Service.getLectureFromTargetLink(targetLinkUrl);

        assertThat(lecture).isPresent();
        assertThat(lecture.get().getId()).isEqualTo(456L);
        verify(lectureRepositoryApi).findById(456L);
    }

    @Test
    void buildLtiEmailInUseResponse_emailInUse() {
        HttpServletResponse response = mock(HttpServletResponse.class);
        OidcIdToken ltiIdToken = mock(OidcIdToken.class);
        String email = "testuser@email.com";
        String username = "testuser";

        when(ltiIdToken.getEmail()).thenReturn(email);
        when(ldapUserService.findLoginByAnyEmail(email)).thenReturn(Optional.of(username));

        lti13Service.buildLtiEmailInUseResponse(response, ltiIdToken);

        verify(response).addHeader("ltiSuccessLoginRequired", username);
        verify(ltiService).prepareLogoutCookie(response);
    }

    @Test
    void buildLtiEmailInUseResponse_emailOnlyKnownToArtemis() {
        HttpServletResponse response = mock(HttpServletResponse.class);
        OidcIdToken ltiIdToken = mock(OidcIdToken.class);
        String email = "testuser@email.com";
        User existingUser = new User();
        existingUser.setLogin("artemisuser");

        when(ltiIdToken.getEmail()).thenReturn(email);
        when(ldapUserService.findLoginByAnyEmail(email)).thenReturn(Optional.empty());
        when(userRepository.findOneByEmailIgnoreCase(email)).thenReturn(Optional.of(existingUser));

        lti13Service.buildLtiEmailInUseResponse(response, ltiIdToken);

        verify(response).addHeader("ltiSuccessLoginRequired", "artemisuser");
    }

    @Test
    void buildLtiEmailInUseResponse_withoutDirectory() {
        Lti13Service serviceWithoutDirectory = new Lti13Service(userRepository, exerciseRepository, Optional.of(lectureRepositoryApi), courseRepository, launchRepository,
                ltiService, resultGradeRepository, tokenRetriever, onlineCourseConfigurationService, RestClient.builder().build(), Optional.empty(),
                ltiPlatformConfigurationRepository, onlineCourseConfigurationRepository, programmingFeedbackSynthesizerService, exerciseDateService, ltiOidcSignInService);
        HttpServletResponse response = mock(HttpServletResponse.class);
        OidcIdToken ltiIdToken = mock(OidcIdToken.class);
        String email = "testuser@email.com";
        User existingUser = new User();
        existingUser.setLogin("artemisuser");

        when(ltiIdToken.getEmail()).thenReturn(email);
        when(userRepository.findOneByEmailIgnoreCase(email)).thenReturn(Optional.of(existingUser));

        serviceWithoutDirectory.buildLtiEmailInUseResponse(response, ltiIdToken);

        verify(response).addHeader("ltiSuccessLoginRequired", "artemisuser");
        verifyNoInteractions(ldapUserService);
    }

    @Test
    void buildLtiEmailInUseResponse_emailNotInUse() {
        HttpServletResponse response = mock(HttpServletResponse.class);
        OidcIdToken ltiIdToken = mock(OidcIdToken.class);
        String email = "testuser@email.com";

        when(ltiIdToken.getEmail()).thenReturn(email);
        when(ldapUserService.findLoginByAnyEmail(email)).thenReturn(Optional.empty());

        lti13Service.buildLtiEmailInUseResponse(response, ltiIdToken);

        verify(response, never()).addHeader(eq("ltiSuccessLoginRequired"), anyString());
        verify(ltiService).prepareLogoutCookie(response);
    }

    @Test
    void hasTargetLinkWithoutExercise_competencyPath() {
        String targetLinkUrl = "https://some-artemis-domain.org/courses/123/competencies";
        Optional<Lecture> targetLecture = Optional.empty();

        boolean result = lti13Service.hasTargetLinkWithoutExercise(targetLinkUrl, targetLecture);

        assertThat(result).isTrue();
    }

    @Test
    void hasTargetLinkWithoutExercise_learningPath() {
        String targetLinkUrl = "https://some-artemis-domain.org/courses/123/learning-path";
        Optional<Lecture> targetLecture = Optional.empty();

        boolean result = lti13Service.hasTargetLinkWithoutExercise(targetLinkUrl, targetLecture);

        assertThat(result).isTrue();
    }

    @Test
    void hasTargetLinkWithoutExercise_irisPath() {
        String targetLinkUrl = "https://some-artemis-domain.org/courses/123/iris";
        Optional<Lecture> targetLecture = Optional.empty();

        boolean result = lti13Service.hasTargetLinkWithoutExercise(targetLinkUrl, targetLecture);

        assertThat(result).isTrue();
    }

    @Test
    void hasTargetLinkWithoutExercise_legacyIrisDashboardPath() {
        String targetLinkUrl = "https://some-artemis-domain.org/courses/123/dashboard";
        Optional<Lecture> targetLecture = Optional.empty();

        boolean result = lti13Service.hasTargetLinkWithoutExercise(targetLinkUrl, targetLecture);

        assertThat(result).isTrue();
    }

    @Test
    void normalizeLegacyIrisTargetLink_rewritesLegacyDashboardToIris() {
        String legacyTargetLink = "https://some-artemis-domain.org/courses/123/dashboard";

        String normalized = lti13Service.normalizeLegacyIrisTargetLink(legacyTargetLink);

        assertThat(normalized).isEqualTo("https://some-artemis-domain.org/courses/123/iris");
    }

    @Test
    void normalizeLegacyIrisTargetLink_leavesCurrentIrisLinkUnchanged() {
        String currentTargetLink = "https://some-artemis-domain.org/courses/123/iris";

        String normalized = lti13Service.normalizeLegacyIrisTargetLink(currentTargetLink);

        assertThat(normalized).isEqualTo(currentTargetLink);
    }

    @Test
    void normalizeLegacyIrisTargetLink_leavesUnrelatedLinkUnchanged() {
        String unrelatedTargetLink = "https://some-artemis-domain.org/courses/123/exercises/42";

        String normalized = lti13Service.normalizeLegacyIrisTargetLink(unrelatedTargetLink);

        assertThat(normalized).isEqualTo(unrelatedTargetLink);
    }

    @Test
    void normalizeLegacyIrisTargetLink_handlesNullTargetLink() {
        // the target_link_uri claim can be absent (e.g. deep-linking requests), so null must not throw
        assertThat(lti13Service.normalizeLegacyIrisTargetLink(null)).isNull();
    }

    private State getValidStateForNewResult(Result result) {
        User user = new User();
        user.setLogin("someone");

        Course course = createOnlineCourse();

        Exercise exercise = new ProgrammingExercise();
        exercise.setMaxPoints(80d);
        exercise.setCourse(course);

        StudentParticipation participation = new StudentParticipation();
        participation.setExercise(exercise);
        participation.setParticipant(user);
        participation.setId(123L);

        String clientRegistrationId = "some-client-registration";
        ClientRegistration clientRegistration = mock(ClientRegistration.class);
        doReturn(clientRegistrationId).when(clientRegistration).getRegistrationId();

        LtiResourceLaunch launch = new LtiResourceLaunch();
        launch.setUser(user);
        launch.setSub("some-sub");
        launch.setExercise(exercise);
        launch.setScoreLineItemUrl("https://some-lti-platform/some/lineitem");

        return new State(launch, exercise, user, participation, result, clientRegistration);
    }

    /**
     * A wrapper for Entities that are related to each other.
     */
    private record State(LtiResourceLaunch ltiResourceLaunch, Exercise exercise, User user, StudentParticipation participation, Result result,
            ClientRegistration clientRegistration) {
    }

    private MockExercise getMockExercise(boolean isOnlineCourse) {
        long exerciseId = 134;
        Exercise exercise = new TextExercise();
        exercise.setId(exerciseId);

        long courseId = 12;
        Course course = new Course();
        course.setId(courseId);
        course.setOnlineCourse(true);
        if (isOnlineCourse) {
            doReturn(Optional.of(new OnlineCourseConfiguration())).when(onlineCourseConfigurationRepository).findByCourseId(courseId);
        }
        exercise.setCourse(course);
        doReturn(Optional.of(exercise)).when(exerciseRepository).findById(exerciseId);
        doReturn(course).when(courseRepository).findByIdElseThrow(courseId);
        return new MockExercise(exerciseId, courseId);
    }

    private Course getMockCourse(long courseId) {
        Course course = new Course();
        course.setId(courseId);
        course.setOnlineCourse(true);

        return course;
    }

    private record MockExercise(long exerciseId, long courseId) {
    }

    private void prepareForPerformExerciseLaunch(long courseId, long exerciseId, boolean isOnlineCourse) {
        this.prepareForPerformLaunch(courseId, "https://some-artemis-domain.org/courses/" + courseId + "/exercises/" + exerciseId, isOnlineCourse);
    }

    private void prepareForPerformCompetencyLaunch(long courseId, boolean isOnlineCourse) {
        this.prepareForPerformLaunch(courseId, "https://some-artemis-domain.org/courses/" + courseId + "/competencies", isOnlineCourse);
    }

    private void prepareForPerformLaunch(long courseId, String targetLinkUri, boolean isOnlineCourse) {
        when(oidcIdToken.getEmail()).thenReturn("testuser@email.com");

        when(oidcIdToken.getClaim(Claims.TARGET_LINK_URI)).thenReturn(targetLinkUri);

        Optional<User> user = Optional.of(new User());
        doReturn(user).when(userRepository).findOneWithAuthoritiesByLogin(any());

        if (isOnlineCourse) {
            doReturn(Optional.of(getMockCourse(courseId))).when(courseRepository).findById(courseId);
            doReturn(Optional.of(new OnlineCourseConfiguration())).when(onlineCourseConfigurationRepository).findByCourseId(courseId);
        }
        else {
            doReturn(Optional.of(getMockCourse(courseId))).when(courseRepository).findById(courseId);
            doReturn(Optional.empty()).when(onlineCourseConfigurationRepository).findByCourseId(courseId);
        }

        doNothing().when(ltiService).authenticateLtiUser(any(), any(), any(), any(), anyBoolean());
        doReturn(new UsernamePasswordAuthenticationToken("created-login", "password")).when(ltiService).createNewUserFromLaunchRequest(any(), any(), any(), any());
        doNothing().when(ltiService).onSuccessfulLtiAuthentication(any(), any());
    }

    private Course createOnlineCourse() {
        Course course = new Course();
        course.setId(1L);
        return course;
    }
}
