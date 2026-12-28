package de.tum.cit.aet.artemis.programming;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.ApplicationContext;
import org.springframework.http.HttpStatus;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.util.AopTestUtils;
import org.springframework.test.util.ReflectionTestUtils;

import de.tum.cit.aet.artemis.admin.service.RateLimitConfigurationService;
import de.tum.cit.aet.artemis.admin.service.RateLimitService;
import de.tum.cit.aet.artemis.core.config.RateLimitConfig;
import de.tum.cit.aet.artemis.core.config.RateLimitingProperties;
import de.tum.cit.aet.artemis.core.security.RateLimitType;
import de.tum.cit.aet.artemis.core.service.feature.Feature;
import de.tum.cit.aet.artemis.core.service.feature.FeatureToggleService;
import de.tum.cit.aet.artemis.exercise.util.ExerciseUtilService;
import de.tum.cit.aet.artemis.programming.domain.ProgrammingExercise;
import de.tum.cit.aet.artemis.programming.dto.UpdateProgrammingExerciseDTO;

class ProgrammingExerciseReEvaluationRateLimitIntegrationTest extends AbstractProgrammingIntegrationLocalCILocalVCTest {

    private static final String TEST_PREFIX = "reevaluationratelimit";

    @Autowired
    private ApplicationContext applicationContext;

    private Object resource;

    private Object originalRateLimitService;

    private Object updateResource;

    private Object originalUpdateRateLimitService;

    private String updateEndpoint;

    private ProgrammingExercise exercise;

    private String endpoint;

    @BeforeEach
    void init() {
        userUtilService.addUsers(TEST_PREFIX, 0, 0, 0, 2);
        var course = programmingExerciseUtilService.addEnrolledCourseWithOneProgrammingExerciseAndTestCases(TEST_PREFIX);
        exercise = ExerciseUtilService.getFirstExerciseWithType(course, ProgrammingExercise.class);
        endpoint = "/api/programming/programming-exercises/" + exercise.getId() + "/grading/re-evaluate";

        var properties = new RateLimitingProperties();
        properties.setEnabled(true);
        properties.setReEvaluationRequestsPerMinute(1);
        var features = mock(FeatureToggleService.class);
        when(features.isFeatureEnabled(Feature.RateLimit)).thenReturn(true);
        resource = AopTestUtils.getUltimateTargetObject(applicationContext.getBean("programmingExerciseGradingResource"));
        originalRateLimitService = ReflectionTestUtils.getField(resource, "rateLimitService");
        var originalLimiter = (RateLimitService) originalRateLimitService;
        // The resources are singletons that the other tests of the shared application context use as well, possibly at the same time. The limit of one request per minute
        // therefore applies only to the users of this class, and every other user is handled by the limiter that was in place before.
        var limiter = new RateLimitService(new RateLimitConfig().localRateLimitProxyManager(), new RateLimitConfigurationService(properties), features) {

            @Override
            public void enforceBudget(String key, RateLimitType rpmType) {
                if (key.startsWith(TEST_PREFIX)) {
                    super.enforceBudget(key, rpmType);
                }
                else {
                    originalLimiter.enforceBudget(key, rpmType);
                }
            }
        };
        ReflectionTestUtils.setField(resource, "rateLimitService", limiter);
        updateEndpoint = "/api/programming/programming-exercises/" + exercise.getId() + "/re-evaluate";
        updateResource = AopTestUtils.getUltimateTargetObject(applicationContext.getBean("programmingExerciseReEvaluationResource"));
        originalUpdateRateLimitService = ReflectionTestUtils.getField(updateResource, "rateLimitService");
        ReflectionTestUtils.setField(updateResource, "rateLimitService", limiter);
    }

    @AfterEach
    void restoreRateLimitService() {
        ReflectionTestUtils.setField(resource, "rateLimitService", originalRateLimitService);
        ReflectionTestUtils.setField(updateResource, "rateLimitService", originalUpdateRateLimitService);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void furtherReEvaluationsOfAUserAreRefusedOnceTheLimitIsUsedUp() throws Exception {
        request.putWithResponseBody(endpoint, "{}", Integer.class, HttpStatus.OK);

        request.put(endpoint, "{}", HttpStatus.TOO_MANY_REQUESTS);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void theLimitOfOneUserDoesNotAffectAnotherUser() throws Exception {
        request.putWithResponseBody(endpoint, "{}", Integer.class, HttpStatus.OK);
        request.put(endpoint, "{}", HttpStatus.TOO_MANY_REQUESTS);
        userUtilService.changeUser(TEST_PREFIX + "instructor2");

        request.putWithResponseBody(endpoint, "{}", Integer.class, HttpStatus.OK);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void reEvaluationWithAnUpdateSharesTheLimitOfTheUser() throws Exception {
        request.putWithResponseBody(endpoint, "{}", Integer.class, HttpStatus.OK);

        // the update path counts against the same budget
        var update = UpdateProgrammingExerciseDTO.of(exercise, programmingExerciseUtilService.buildConfigOf(exercise));
        request.put(updateEndpoint, update, HttpStatus.TOO_MANY_REQUESTS);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void usersOutsideThisClassKeepTheLimiterThatWasInPlace() {
        var limiter = (RateLimitService) ReflectionTestUtils.getField(resource, "rateLimitService");

        // without the user scope, the second call would be refused by the limit of one request per minute
        for (int i = 0; i < 3; i++) {
            assertThatCode(() -> limiter.enforceBudget("someOtherClassInstructor", RateLimitType.RE_EVALUATION)).doesNotThrowAnyException();
        }
    }
}
