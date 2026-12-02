package de.tum.cit.aet.artemis.sharing.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import java.net.URI;
import java.util.List;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;

import tools.jackson.databind.json.JsonMapper;

import de.tum.cit.aet.artemis.core.exception.BadRequestAlertException;
import de.tum.cit.aet.artemis.sharing.service.ExerciseSharingService;
import de.tum.cit.aet.artemis.sharing.service.ProgrammingExerciseImportFromSharingService;
import de.tum.cit.aet.artemis.sharing.service.SharingConnectorService;

/**
 * Unit tests for the callback URL of the export to the Sharing Platform.
 * <p>
 * The callback URL comes from the request body and is handed to the Sharing Platform, so only an absolute http(s) URL may pass, and
 * the response has to be a properly serialized JSON string.
 */
@ExtendWith(MockitoExtension.class)
class ExerciseSharingResourceCallBackUrlTest {

    private static final long EXERCISE_ID = 1L;

    private static final String SHARING_EXPORT_URL = "https://sharing.example.org/import?exerciseUrl=https%3A%2F%2Fartemis.example.org%2Fexport%2Ftoken";

    @Mock
    private ExerciseSharingService exerciseSharingService;

    @Mock
    private SharingConnectorService sharingConnectorService;

    @Mock
    private ProgrammingExerciseImportFromSharingService programmingExerciseImportFromSharingService;

    private final JsonMapper jsonMapper = JsonMapper.builder().build();

    private ExerciseSharingResource resource;

    @BeforeEach
    void setUp() {
        resource = new ExerciseSharingResource(exerciseSharingService, sharingConnectorService, programmingExerciseImportFromSharingService, jsonMapper);
    }

    @Test
    void invalidCallBackUrlsAreRejectedBeforeTheExport() {
        for (String invalidCallBackUrl : List.of("javascript:alert(1)", "data:text/html,<script>alert(1)</script>", "/relative/path", "//testing/xyz1", "http:///no-host",
                "ftp://testing/xyz1", "http://testing/\"<script>", "http://:8080/", "http://user@:80/", "http://artemis_app:port/", "http://artemis_app:/",
                "https://example.test:65536/", "http://artemis_app:65536/", "https://example.test:/", "", " ")) {
            assertThatExceptionOfType(BadRequestAlertException.class).as(invalidCallBackUrl).isThrownBy(() -> resource.exportExerciseToSharing(invalidCallBackUrl, EXERCISE_ID))
                    .satisfies(exception -> assertThat(exception.getErrorKey()).isEqualTo("callBackUrlInvalid"));
        }
        verifyNoInteractions(exerciseSharingService);
    }

    @Test
    void missingCallBackUrlIsRejected() {
        assertThatExceptionOfType(BadRequestAlertException.class).isThrownBy(() -> resource.exportExerciseToSharing(null, EXERCISE_ID));
        verifyNoInteractions(exerciseSharingService);
    }

    @Test
    void validCallBackUrlIsAppendedAndReturnedAsJsonString() throws Exception {
        when(exerciseSharingService.exportExerciseToSharing(EXERCISE_ID)).thenReturn(URI.create(SHARING_EXPORT_URL).toURL());

        // a port, a query, a fragment, an IP address and a name with an underscore, which java.net.URI does not report as host
        for (String callBackUrl : List.of("https://artemis.example.org/course-management/1/programming-exercises/2?tab=a&b=c", "http://localhost:9000/programming-exercises/2#top",
                "http://[::1]:65535/x", "http://127.0.0.1:8080/x", "http://artemis_app:8080/programming-exercises/2")) {
            ResponseEntity<String> response = resource.exportExerciseToSharing(callBackUrl, EXERCISE_ID);

            assertThat(response.getStatusCode().value()).as(callBackUrl).isEqualTo(200);
            assertThat(response.getHeaders().getContentType()).isEqualTo(MediaType.APPLICATION_JSON);
            // the body is a JSON string literal that the client parses back into the redirect URL
            String redirectUrl = jsonMapper.readValue(response.getBody(), String.class);
            assertThat(redirectUrl).startsWith(SHARING_EXPORT_URL + "&callBack=");
            assertThat(URI.create(redirectUrl).getQuery()).endsWith("callBack=" + callBackUrl);
        }
    }
}
