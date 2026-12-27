package de.tum.cit.aet.artemis.lti;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.ZonedDateTime;
import java.util.Locale;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.security.test.context.support.WithMockUser;

import de.tum.cit.aet.artemis.account.domain.User;
import de.tum.cit.aet.artemis.core.domain.CourseRole;
import de.tum.cit.aet.artemis.core.test_repository.UserCourseRoleTestRepository;
import de.tum.cit.aet.artemis.course.domain.Course;
import de.tum.cit.aet.artemis.lti.dto.Lti13AgsClaim;
import de.tum.cit.aet.artemis.lti.dto.Lti13AuthenticationResponse;
import de.tum.cit.aet.artemis.lti.dto.Lti13LaunchRequest;
import de.tum.cit.aet.artemis.lti.dto.LtiOidcSignInCompletionDTO;
import de.tum.cit.aet.artemis.lti.repository.Lti13ResourceLaunchRepository;
import de.tum.cit.aet.artemis.lti.service.LtiOidcSignInService;
import de.tum.cit.aet.artemis.text.domain.TextExercise;
import de.tum.cit.aet.artemis.text.util.TextExerciseUtilService;

/**
 * A launch from a platform that signs its people in through the identity provider is kept until the sign-in, and completed with the handle afterwards.
 */
class LtiOidcSignInIntegrationTest extends AbstractLtiIntegrationTest {

    private static final String TEST_PREFIX = "ltioidcsignin";

    private static final String LEARNER = TEST_PREFIX + "learner";

    private static final String LEARNER_EMAIL = LEARNER + "@example.org";

    private static final String COMPLETE_URL = "/api/lti/lti13/oidc-sign-in/complete";

    @Autowired
    private LtiOidcSignInService ltiOidcSignInService;

    @Autowired
    private Lti13ResourceLaunchRepository launchRepository;

    @Autowired
    private UserCourseRoleTestRepository userCourseRoleRepository;

    @Autowired
    private TextExerciseUtilService textExerciseUtilService;

    private User learner;

    private Course course;

    private TextExercise exercise;

    @BeforeEach
    void setUp() {
        learner = userUtilService.createAndSaveUserWithEmail(LEARNER, LEARNER_EMAIL);
        userUtilService.createAndSaveUserWithEmail(TEST_PREFIX + "other", TEST_PREFIX + "other@example.org");
        course = courseUtilService.createCourse();
        course.setOnlineCourse(true);
        course = courseRepository.save(course);
        ZonedDateTime now = ZonedDateTime.now();
        exercise = textExerciseUtilService.createIndividualTextExercise(course, now.minusDays(1), now.plusDays(5), now.plusDays(6));
    }

    @Test
    @WithMockUser(username = LEARNER, roles = "USER")
    void completeLaunch_associatesTheLaunchAndEnrolsTheSignedInAccount() throws Exception {
        String handle = keepLaunch(LEARNER_EMAIL.toUpperCase(Locale.ROOT));

        Lti13AuthenticationResponse response = request.postWithResponseBody(COMPLETE_URL, new LtiOidcSignInCompletionDTO(handle), Lti13AuthenticationResponse.class, HttpStatus.OK);

        assertThat(response.targetLinkUri()).isEqualTo(targetLink());
        assertThat(response.ltiIdToken()).isEqualTo("lti-id-token");
        assertThat(response.clientRegistrationId()).isEqualTo("edx");
        assertThat(launchRepository.findByUserAndExercise(learner, exercise)).singleElement()
                .satisfies(launch -> assertThat(launch.getScoreLineItemUrl()).isEqualTo("https://platform.example/lineitems/1"));
        assertThat(userCourseRoleRepository.existsByUser_IdAndCourse_IdAndRole(learner.getId(), course.getId(), CourseRole.STUDENT)).isTrue();
    }

    @Test
    @WithMockUser(username = LEARNER, roles = "USER")
    void completeLaunch_withUsedHandle_isRefused() throws Exception {
        String handle = keepLaunch(LEARNER_EMAIL);
        request.postWithResponseBody(COMPLETE_URL, new LtiOidcSignInCompletionDTO(handle), Lti13AuthenticationResponse.class, HttpStatus.OK);

        request.postWithResponseBody(COMPLETE_URL, new LtiOidcSignInCompletionDTO(handle), Lti13AuthenticationResponse.class, HttpStatus.BAD_REQUEST);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "other", roles = "USER")
    void completeLaunch_byAccountWithAnotherEmailAddress_isRefusedAndUsesUpTheHandle() throws Exception {
        String handle = keepLaunch(LEARNER_EMAIL);

        request.postWithResponseBody(COMPLETE_URL, new LtiOidcSignInCompletionDTO(handle), Lti13AuthenticationResponse.class, HttpStatus.FORBIDDEN);

        assertThat(launchRepository.findByUserAndExercise(learner, exercise)).isEmpty();
        assertThat(ltiOidcSignInService.take(handle)).isEmpty();
    }

    @Test
    @WithMockUser(username = LEARNER, roles = "USER")
    void completeLaunch_afterTheCourseStoppedUsingLti_isRefusedWithoutEnrolment() throws Exception {
        String handle = keepLaunch(LEARNER_EMAIL);
        course.setOnlineCourse(false);
        courseRepository.save(course);

        request.postWithResponseBody(COMPLETE_URL, new LtiOidcSignInCompletionDTO(handle), Lti13AuthenticationResponse.class, HttpStatus.BAD_REQUEST);

        assertThat(launchRepository.findByUserAndExercise(learner, exercise)).isEmpty();
        assertThat(userCourseRoleRepository.existsByUser_IdAndCourse_IdAndRole(learner.getId(), course.getId(), CourseRole.STUDENT)).isFalse();
    }

    @Test
    @WithMockUser(username = LEARNER, roles = "USER")
    void completeLaunch_withUnknownHandle_isRefused() throws Exception {
        request.postWithResponseBody(COMPLETE_URL, new LtiOidcSignInCompletionDTO("unknown"), Lti13AuthenticationResponse.class, HttpStatus.BAD_REQUEST);
    }

    private String keepLaunch(String email) {
        var launchRequest = new Lti13LaunchRequest("https://platform.example", "platform-user", "deployment", "resource-" + exercise.getId(), targetLink(),
                new Lti13AgsClaim("https://platform.example/lineitems/1"), "edx");
        return ltiOidcSignInService.keepUntilSignIn(email, launchRequest, "lti-id-token");
    }

    private String targetLink() {
        return "https://artemis.example/courses/" + course.getId() + "/exercises/" + exercise.getId();
    }
}
