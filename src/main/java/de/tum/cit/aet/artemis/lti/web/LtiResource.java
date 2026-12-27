package de.tum.cit.aet.artemis.lti.web;

import java.text.ParseException;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;

import jakarta.validation.Valid;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Conditional;
import org.springframework.context.annotation.Lazy;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.oauth2.core.oidc.OidcIdToken;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import com.nimbusds.jwt.SignedJWT;

import de.tum.cit.aet.artemis.account.domain.User;
import de.tum.cit.aet.artemis.account.repository.UserRepository;
import de.tum.cit.aet.artemis.core.exception.BadRequestAlertException;
import de.tum.cit.aet.artemis.core.exception.EntityNotFoundException;
import de.tum.cit.aet.artemis.core.security.annotations.EnforceAtLeastStudent;
import de.tum.cit.aet.artemis.core.security.annotations.ManualConfig;
import de.tum.cit.aet.artemis.core.security.annotations.enforceRoleInCourse.EnforceAtLeastInstructorInCourse;
import de.tum.cit.aet.artemis.core.service.featureusage.FeatureUsage;
import de.tum.cit.aet.artemis.core.service.featureusage.UserFeature;
import de.tum.cit.aet.artemis.core.util.JsonObjectMapper;
import de.tum.cit.aet.artemis.course.domain.Course;
import de.tum.cit.aet.artemis.course.dto.OnlineCourseDTO;
import de.tum.cit.aet.artemis.course.repository.CourseRepository;
import de.tum.cit.aet.artemis.course.service.CourseService;
import de.tum.cit.aet.artemis.lti.config.LtiEnabled;
import de.tum.cit.aet.artemis.lti.domain.OnlineCourseConfiguration;
import de.tum.cit.aet.artemis.lti.dto.Lti13AuthenticationResponse;
import de.tum.cit.aet.artemis.lti.dto.LtiOidcSignInCompletionDTO;
import de.tum.cit.aet.artemis.lti.dto.OnlineCourseConfigurationDTO;
import de.tum.cit.aet.artemis.lti.repository.LtiPlatformConfigurationRepository;
import de.tum.cit.aet.artemis.lti.repository.OnlineCourseConfigurationRepository;
import de.tum.cit.aet.artemis.lti.service.DeepLinkingType;
import de.tum.cit.aet.artemis.lti.service.Lti13Service;
import de.tum.cit.aet.artemis.lti.service.LtiDeepLinkingService;
import de.tum.cit.aet.artemis.lti.service.OnlineCourseConfigurationService;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;

/**
 * REST controller to handle LTI13 launches.
 */
@Conditional(LtiEnabled.class)
@Lazy
@FeatureUsage(UserFeature.LTI)
@RestController
@RequestMapping("api/lti/")
public class LtiResource {

    private static final Logger log = LoggerFactory.getLogger(LtiResource.class);

    private final LtiDeepLinkingService ltiDeepLinkingService;

    private final OnlineCourseConfigurationService onlineCourseConfigurationService;

    private final CourseRepository courseRepository;

    private final LtiPlatformConfigurationRepository ltiPlatformConfigurationRepository;

    private final OnlineCourseConfigurationRepository onlineCourseConfigurationRepository;

    private final UserRepository userRepository;

    private final CourseService courseService;

    private final Lti13Service lti13Service;

    /**
     * Constructor for LtiResource.
     *
     * @param courseRepository                    Repository for course data access.
     * @param ltiDeepLinkingService               Service for LTI deep linking.
     * @param onlineCourseConfigurationService    Service for online course configuration.
     * @param ltiPlatformConfigurationRepository  Repository for LTI platform configuration.
     * @param onlineCourseConfigurationRepository Repository for the online course configuration of a course.
     * @param userRepository                      Repository for user data access.
     * @param courseService                       Service for course operations.
     * @param lti13Service                        Service for LTI 1.3 launches.
     */
    public LtiResource(CourseRepository courseRepository, LtiDeepLinkingService ltiDeepLinkingService, OnlineCourseConfigurationService onlineCourseConfigurationService,
            LtiPlatformConfigurationRepository ltiPlatformConfigurationRepository, OnlineCourseConfigurationRepository onlineCourseConfigurationRepository,
            UserRepository userRepository, CourseService courseService, Lti13Service lti13Service) {
        this.courseRepository = courseRepository;
        this.ltiDeepLinkingService = ltiDeepLinkingService;
        this.onlineCourseConfigurationService = onlineCourseConfigurationService;
        this.ltiPlatformConfigurationRepository = ltiPlatformConfigurationRepository;
        this.onlineCourseConfigurationRepository = onlineCourseConfigurationRepository;
        this.userRepository = userRepository;
        this.courseService = courseService;
        this.lti13Service = lti13Service;
    }

    /**
     * POST lti13/oidc-sign-in/complete : Completes a launch that waited for the sign-in through the identity provider of the OIDC sign-in. The signed-in account must have the
     * email address of the launch.
     *
     * @param completion the handle from the launch response
     * @return the target of the launch and the ID token, which the client needs to show the launched content
     */
    @PostMapping("lti13/oidc-sign-in/complete")
    @EnforceAtLeastStudent
    public ResponseEntity<Lti13AuthenticationResponse> completeLaunchAfterOidcSignIn(@Valid @RequestBody LtiOidcSignInCompletionDTO completion) {
        User user = userRepository.getUser();
        log.debug("REST request to complete the launch for {} after the sign-in through the identity provider", user.getLogin());
        return ResponseEntity.ok(lti13Service.completeLaunchAfterOidcSignIn(completion.handle(), user));
    }

    /**
     * PUT courses/:courseId/online-course-configuration : Updates the onlineCourseConfiguration for the given course.
     *
     * @param courseId                     the id of the course to update
     * @param onlineCourseConfigurationDTO the online course configuration to update
     * @return the ResponseEntity with status 200 (OK) and with body the updated online course configuration
     */
    @PutMapping("courses/{courseId}/online-course-configuration")
    @EnforceAtLeastInstructorInCourse
    public ResponseEntity<OnlineCourseConfigurationDTO> updateOnlineCourseConfiguration(@PathVariable Long courseId,
            @Valid @RequestBody OnlineCourseConfigurationDTO onlineCourseConfigurationDTO) {
        log.debug("REST request to update the online course configuration for Course : {}", courseId);

        Course course = courseRepository.findByIdElseThrow(courseId);

        OnlineCourseConfiguration onlineCourseConfiguration = OnlineCourseConfigurationDTO.from(onlineCourseConfigurationDTO);
        if (onlineCourseConfigurationDTO.ltiPlatformConfiguration() != null) {
            Long platformId = onlineCourseConfigurationDTO.ltiPlatformConfiguration().id();
            if (platformId == null) {
                throw new BadRequestAlertException("LTI platform id must not be null", OnlineCourseConfiguration.ENTITY_NAME, "invalidRegistrationId");
            }
            onlineCourseConfiguration.setLtiPlatformConfiguration(ltiPlatformConfigurationRepository.findByIdElseThrow(platformId));
        }

        if (!course.isOnlineCourse()) {
            throw new BadRequestAlertException("Course must be online course", Course.ENTITY_NAME, "courseMustBeOnline");
        }

        OnlineCourseConfiguration existingConfiguration = onlineCourseConfigurationRepository.findByCourseId(courseId).orElse(null);
        if (existingConfiguration == null || !Objects.equals(existingConfiguration.getId(), onlineCourseConfiguration.getId())) {
            throw new BadRequestAlertException("The onlineCourseConfigurationId does not match the id of the course's onlineCourseConfiguration",
                    OnlineCourseConfiguration.ENTITY_NAME, "idMismatch");
        }

        onlineCourseConfigurationService.validateOnlineCourseConfiguration(onlineCourseConfiguration);
        if (onlineCourseConfigurationRepository.updateSettings(courseId, existingConfiguration.getId(), onlineCourseConfiguration.getUserPrefix(),
                onlineCourseConfiguration.isRequireExistingUser(), onlineCourseConfiguration.getLtiPlatformConfiguration()) != 1) {
            throw new EntityNotFoundException(OnlineCourseConfiguration.ENTITY_NAME, existingConfiguration.getId());
        }

        // Answer with what was just stored rather than reading it again: the row keeps its id, and a course switched offline in the
        // meantime would no longer be found by the read, although the update succeeded.
        return ResponseEntity.ok(OnlineCourseConfigurationDTO.of(onlineCourseConfiguration));
    }

    /**
     * Handles the HTTP POST request for LTI 1.3 Deep Linking. This endpoint enables deep linking of LTI links
     * for various course-related resources, such as exercises, lectures, competencies, learning paths, and IRIS integrations.
     * The method processes the provided course and resource identifiers, validates LTI configurations,
     * and constructs a deep linking response based on the specified resource type. The resulting deep link target URI
     * is returned in a JSON object.
     *
     * @param courseId             The identifier of the course for which deep linking is being performed.
     * @param resourceType         The type of resource being linked. Valid values are defined in the {@link DeepLinkingType} enum.
     * @param contentIds           A set of content identifiers (e.g., exercise IDs or lecture IDs) to be included in the deep linking response.
     *                                 This parameter is required for resource types that support multiple content items (e.g., EXERCISE, LECTURE).
     * @param ltiIdToken           The token containing the deep linking information.
     * @param clientRegistrationId The identifier of the course's online configuration.
     * @return A ResponseEntity containing a JSON object with the 'targetLinkUri' property set to the deep linking response target link.
     * @throws ParseException           If the LTI ID token cannot be parsed.
     * @throws BadRequestAlertException If LTI is not configured for the course, if no valid deep linking type is provided,
     *                                      or if content IDs are required but not provided for the specified resource type.
     */
    @ApiResponse(responseCode = "200", content = @Content(mediaType = "application/json", schema = @Schema(implementation = DeepLinkingTargetDTO.class)))
    @PostMapping("lti13/courses/{courseId}/deep-linking")
    @EnforceAtLeastInstructorInCourse
    public ResponseEntity<String> lti13DeepLinking(@PathVariable Long courseId, @RequestParam(name = "resourceType") DeepLinkingType resourceType,
            @RequestParam(name = "contentIds", required = false) Set<Long> contentIds, @RequestParam(name = "ltiIdToken") String ltiIdToken,
            @RequestParam(name = "clientRegistrationId") String clientRegistrationId) throws ParseException {

        log.info("LTI 1.3 Deep Linking request received for course {} with resourceType: {}, contentIds: {}", courseId, resourceType, contentIds);

        Course course = courseRepository.findByIdElseThrow(courseId);

        if (!course.isOnlineCourse() || onlineCourseConfigurationRepository.findByCourseId(courseId).isEmpty()) {
            throw new BadRequestAlertException("LTI is not configured for this course", "LTI", "ltiNotConfigured");
        }

        OidcIdToken idToken = new OidcIdToken(ltiIdToken, null, null, SignedJWT.parse(ltiIdToken).getJWTClaimsSet().getClaims());

        String targetLink = switch (resourceType) {
            case EXERCISE, LECTURE, GROUPED_EXERCISE, GROUPED_LECTURE -> {
                if (contentIds == null || contentIds.isEmpty()) {
                    throw new BadRequestAlertException("Content IDs are required for resource type: " + resourceType, "LTI", "contentIdsRequired");
                }
                yield ltiDeepLinkingService.performDeepLinking(idToken, clientRegistrationId, courseId, contentIds, resourceType);
            }
            case COMPETENCY, LEARNING_PATH, IRIS -> ltiDeepLinkingService.performDeepLinking(idToken, clientRegistrationId, courseId, null, resourceType);
        };

        // Set explicitly: a String body is otherwise written as text/plain when the client accepts any type.
        return ResponseEntity.ok().contentType(MediaType.APPLICATION_JSON).body(JsonObjectMapper.get().writeValueAsString(new DeepLinkingTargetDTO(targetLink)));
    }

    /**
     * The JSON object that the deep linking endpoint returns.
     * It is deliberately not annotated with {@code @JsonInclude}: the property is always written, as it always was.
     *
     * @param targetLinkUri the deep linking response target link
     */
    private record DeepLinkingTargetDTO(String targetLinkUri) {
    }

    /**
     * GET courses/for-lti-dashboard : Retrieves a list of online courses for a specific LTI dashboard based on the client ID.
     *
     * @param clientId the client ID of the LTI platform used to filter the courses.
     * @return a {@link ResponseEntity} containing a list of {@link OnlineCourseDTO} for the courses the user has access to.
     */
    @GetMapping("courses/for-lti-dashboard")
    @EnforceAtLeastStudent
    @ManualConfig
    public ResponseEntity<Set<OnlineCourseDTO>> findAllOnlineCoursesForLtiDashboard(@RequestParam("clientId") String clientId) {
        if (clientId == null || clientId.isBlank()) {
            throw new BadRequestAlertException("clientId must not be blank", "LTI", "clientIdBlank");
        }
        String registrationId = clientId.trim();
        // Pre-load the current user's course roles so the per-course isInstructorInCourse check inside
        // findAllOnlineCoursesForPlatformForUser resolves in memory instead of one EXISTS query per online course.
        User user = userRepository.getUserWithCourseRolesAndAuthorities();
        log.debug("REST request to get all online courses the user {} has access to", user.getLogin());

        Set<Course> courses = courseService.findAllOnlineCoursesForPlatformForUser(registrationId, user);

        Set<OnlineCourseDTO> onlineCourseDTOS = courses.stream().map(course -> OnlineCourseDTO.from(course, registrationId)).collect(Collectors.toSet());

        return ResponseEntity.ok(onlineCourseDTOS);
    }
}
