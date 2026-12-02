package de.tum.cit.aet.artemis.sharing.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.net.URI;
import java.net.URISyntaxException;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Optional;

import org.apache.hc.core5.http.NameValuePair;
import org.apache.hc.core5.net.URLEncodedUtils;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import tools.jackson.databind.json.JsonMapper;

import de.tum.cit.aet.artemis.core.util.JsonObjectMapper;
import de.tum.cit.aet.artemis.core.util.RequestUtilService;
import de.tum.cit.aet.artemis.course.domain.Course;
import de.tum.cit.aet.artemis.exercise.util.ExerciseUtilService;
import de.tum.cit.aet.artemis.localci.service.LocalVCLocalCITestService;
import de.tum.cit.aet.artemis.programming.AbstractProgrammingIntegrationLocalCILocalVCTest;
import de.tum.cit.aet.artemis.programming.domain.ProgrammingExercise;
import de.tum.cit.aet.artemis.programming.test_repository.ProgrammingExerciseTestRepository;
import de.tum.cit.aet.artemis.programming.util.RepositoryExportTestUtil;
import de.tum.cit.aet.artemis.sharing.service.ExerciseSharingService;
import de.tum.cit.aet.artemis.sharing.service.SharingPlatformMockProvider;

/**
 * this class tests all export features of the ExerciseSharingResource class
 */

class ExerciseSharingResourceExportTest extends AbstractProgrammingIntegrationLocalCILocalVCTest {

    private static final String TEST_PREFIX = "exercisesharingexporttests";

    public static final String TEST_CALLBACK_URL = "http://testing/xyz1";

    private final JsonMapper objectMapper = JsonObjectMapper.get();

    @Autowired
    private SharingPlatformMockProvider sharingPlatformMockProvider;

    @Autowired
    private RequestUtilService requestUtilService;

    @Autowired
    private LocalVCLocalCITestService localVCLocalCITestService;

    @Autowired
    private ProgrammingExerciseTestRepository programmingExerciseRepository;

    @BeforeEach
    void startUp() throws Exception {
        sharingPlatformMockProvider.connectRequestFromSharingPlatform();
    }

    @AfterEach
    void tearDown() throws Exception {
        sharingPlatformMockProvider.reset();
    }

    private ProgrammingExercise programmingExercise1;

    @BeforeEach
    void setupExercise() throws Exception {
        userUtilService.addUsers(TEST_PREFIX, 2, 0, 1, 1);
        programmingExercise1 = ExerciseUtilService.getFirstExerciseWithType(programmingExerciseUtilService.addEnrolledCourseWithOneProgrammingExerciseAndTestCases(TEST_PREFIX),
                ProgrammingExercise.class);
        // Wire LocalVC URIs for base repos and persist so export service can locate them
        RepositoryExportTestUtil.createAndWireBaseRepositories(localVCLocalCITestService, programmingExercise1);
        programmingExercise1 = programmingExerciseRepository.save(programmingExercise1);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void testExportWithMissingRepositories() throws Exception {
        List<Course> courses = courseUtilService.createEnrolledCoursesWithExercisesAndLectures(TEST_PREFIX, false, 0);
        Optional<ProgrammingExercise> progrO = courses.getFirst().getExercises().stream().filter(e -> e instanceof ProgrammingExercise).map(e -> (ProgrammingExercise) e)
                .findFirst();
        assertThat(progrO).isPresent();
        ProgrammingExercise progr = progrO.get();
        MvcResult result = requestUtilService
                .performMvcRequest(post("/api/programming/sharing/export?exerciseId=" + progr.getId()).content(TEST_CALLBACK_URL).contentType(MediaType.APPLICATION_JSON))
                .andExpect(content().contentType(MediaType.TEXT_PLAIN + ";charset=UTF-8")).andExpect(status().isInternalServerError()).andReturn();

        String content = result.getResponse().getContentAsString();
        assertThat(content).startsWith("An error occurred while exporting the exercise");
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void testExportWithRepositoriesAsInstructor() throws Exception {
        testExportWithRepositories();
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "editor1", roles = "USER")
    void testExportWithRepositoriesAsEditor() throws Exception {
        testExportWithRepositories();
    }

    private void testExportWithRepositories() throws Exception {

        MvcResult result = requestUtilService
                .performMvcRequest(
                        post("/api/programming/sharing/export?exerciseId=" + programmingExercise1.getId()).content(TEST_CALLBACK_URL).contentType(MediaType.APPLICATION_JSON))
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON)).andExpect(status().isOk()).andReturn();
        String jsonResult = result.getResponse().getContentAsString();

        String redirectLink = objectMapper.readerFor(String.class).readValue(jsonResult);

        URI redirectUrl = new URI(redirectLink);
        assertThat(redirectLink).startsWith(SharingPlatformMockProvider.SHARING_BASEURL);

        List<NameValuePair> params = URLEncodedUtils.parse(redirectUrl, StandardCharsets.UTF_8);

        assertThat(params).hasSize(2);
        assertThat(params.get(0).getName()).isEqualTo("exerciseUrl");
        assertThat(params.get(1).getName()).isEqualTo("callBack");

        String exerciseUrl = params.get(0).getValue();
        String callBackUrl = params.get(1).getValue();
        assertThat(callBackUrl).isEqualTo(TEST_CALLBACK_URL);

        MockHttpServletRequestBuilder requestBuilder = convertToGetRequestBuilder(exerciseUrl);

        MvcResult zipResult = requestUtilService.performMvcRequest(requestBuilder).andExpect(content().contentType(MediaType.APPLICATION_OCTET_STREAM)).andExpect(status().isOk())
                .andReturn();

        byte[] binaryData = zipResult.getResponse().getContentAsByteArray();

        assertThat(binaryData).hasSizeGreaterThan(100); // a very trivial test that a valid zip is transferred
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void testExportWithInvalidCallBackUrlIsRejected() throws Exception {
        for (String invalidCallBackUrl : List.of("javascript:alert(1)", "/relative/path", "http:///no-host", "http://testing/\"<script>", " ")) {
            requestUtilService
                    .performMvcRequest(
                            post("/api/programming/sharing/export?exerciseId=" + programmingExercise1.getId()).content(invalidCallBackUrl).contentType(MediaType.APPLICATION_JSON))
                    .andExpect(status().isBadRequest());
        }
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void testExportWithRepositoriesAsStudentNotAuthorized() throws Exception {
        requestUtilService
                .performMvcRequest(
                        post("/api/programming/sharing/export?exerciseId=" + programmingExercise1.getId()).content(TEST_CALLBACK_URL).contentType(MediaType.APPLICATION_JSON))
                .andExpect(content().contentType(MediaType.APPLICATION_PROBLEM_JSON)).andExpect(status().isForbidden());
    }

    private static MockHttpServletRequestBuilder convertToGetRequestBuilder(String exerciseUrl) throws URISyntaxException {
        URI exerciseUri = new URI(exerciseUrl);
        List<NameValuePair> paramsExerciseUri = URLEncodedUtils.parse(exerciseUri, StandardCharsets.UTF_8);

        // reconstruct request with correctly encoded parameters from exerciseUri
        MockHttpServletRequestBuilder requestBuilder = get(exerciseUri.getPath());
        for (NameValuePair param : paramsExerciseUri) {
            requestBuilder = requestBuilder.queryParam(param.getName(), param.getValue());
        }
        return requestBuilder;
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void testExerciseZipdownloadInvalidToken() throws Exception {

        requestUtilService.performMvcRequest(get("/api/programming/sharing/export/INVALID_EXERCISE_TOKEN").queryParam("sec", "someSec")).andExpect(status().isUnauthorized());
    }

    @Autowired
    private ExerciseSharingService exerciseSharingService;

    @Test
    @WithMockUser(username = TEST_PREFIX + "editor1", roles = "USER")
    void validExportTokenWithRemovedTemporaryZipReturnsNotFound() throws Exception {
        var result = requestUtilService.performMvcRequest(post("/api/programming/sharing/export").param("exerciseId", programmingExercise1.getId().toString())
                .content(TEST_CALLBACK_URL).contentType(MediaType.APPLICATION_JSON)).andExpect(status().isOk()).andReturn();
        String redirect = objectMapper.readValue(result.getResponse().getContentAsString(), String.class);
        var redirectParams = URLEncodedUtils.parse(new URI(redirect), StandardCharsets.UTF_8);
        String url = redirectParams.stream().filter(p -> p.getName().equals("exerciseUrl")).findFirst().orElseThrow().getValue();
        var uri = new URI(url);
        String token = uri.getPath().substring(uri.getPath().lastIndexOf('/') + 1);
        var zip = exerciseSharingService.getExportedExerciseByToken(token).orElseThrow();
        assertThat(zip).exists();
        java.nio.file.Files.delete(zip);
        requestUtilService.performMvcRequest(convertToGetRequestBuilder(url)).andExpect(status().isNotFound()).andExpect(content().string(""));
    }

}
