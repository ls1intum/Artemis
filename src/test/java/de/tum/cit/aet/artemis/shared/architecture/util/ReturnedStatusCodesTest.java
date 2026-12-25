package de.tum.cit.aet.artemis.shared.architecture.util;

import static org.assertj.core.api.Assertions.assertThat;

import java.net.URI;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Stream;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;

import com.tngtech.archunit.core.importer.ClassFileImporter;

import de.tum.cit.aet.artemis.shared.architecture.AbstractArchitectureTest;

/**
 * Covers what no Artemis endpoint does at the moment, so that {@code specifiedEndpointsShouldDocumentTheirSuccessCodes} would not notice when it is read wrongly.
 */
class ReturnedStatusCodesTest extends AbstractArchitectureTest {

    @ParameterizedTest
    @CsvSource({ "ofOptional, 200", "ofNullable, 200", "otherResponseIsInspected, 201", "statusOfOtherResponse, 202" })
    void readsTheSuccessCode(String handler, int successCode) {
        ReturnedStatusCodes.Result result = read(handler);

        assertThat(result.unreadable()).isEmpty();
        assertThat(result.successCodes()).containsExactly(successCode);
    }

    @ParameterizedTest
    @ValueSource(strings = { "ofProblemDetail", "computedStatus", "cachedResponse" })
    void reportsAStatusThatIsNotAConstant(String handler) {
        assertThat(read(handler).unreadable()).isNotEmpty();
    }

    private static ReturnedStatusCodes.Result read(String handler) {
        var method = Stream.of(Handlers.class.getDeclaredMethods()).filter(candidate -> candidate.getName().equals(handler)).findFirst().orElseThrow();
        return ReturnedStatusCodes.of(new ClassFileImporter().importClasses(Handlers.class), Handlers.class, method);
    }

    static class Handlers {

        static ResponseEntity<String> ofOptional(Optional<String> body) {
            return ResponseEntity.of(body);
        }

        static ResponseEntity<String> ofNullable(String body) {
            return ResponseEntity.ofNullable(body);
        }

        static ResponseEntity<String> otherResponseIsInspected() {
            ResponseEntity<String> other = ResponseEntity.created(URI.create("/other")).body("other");
            return other.hasBody() ? new ResponseEntity<>(other.getBody(), other.getHeaders(), HttpStatus.CREATED) : ResponseEntity.notFound().build();
        }

        static ResponseEntity<String> statusOfOtherResponse() {
            ResponseEntity<String> other = ResponseEntity.accepted().body("other");
            return ResponseEntity.status(other.getStatusCode()).body(other.getBody());
        }

        static ResponseEntity<String> ofProblemDetail(ProblemDetail problem) {
            return problem == null ? ResponseEntity.ok().build() : ResponseEntity.of(problem).build();
        }

        static ResponseEntity<String> cachedResponse(Map<String, ResponseEntity<String>> cache) {
            return cache.containsKey("key") ? cache.get("key") : ResponseEntity.ok("ok");
        }

        static ResponseEntity<String> computedStatus(boolean created) {
            return ResponseEntity.status(created ? HttpStatus.CREATED : HttpStatus.OK).build();
        }
    }
}
