package de.tum.cit.aet.artemis.core.util;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.awaitility.Awaitility.await;

import java.util.ArrayList;
import java.util.concurrent.CompletionException;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Supplier;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

@Timeout(30)
class InFlightRequestsTest {

    private final InFlightRequests<String, String> requests = new InFlightRequests<>();

    private final AtomicInteger calls = new AtomicInteger();

    private final AtomicInteger callers = new AtomicInteger();

    private final CountDownLatch answer = new CountDownLatch(1);

    private ArrayList<Future<String>> joinWith50Callers(Supplier<String> result) {
        var results = new ArrayList<Future<String>>();
        try (var executor = Executors.newVirtualThreadPerTaskExecutor()) {
            Supplier<String> request = () -> {
                calls.incrementAndGet();
                try {
                    answer.await(20, TimeUnit.SECONDS);
                }
                catch (InterruptedException e) {
                    throw new IllegalStateException(e);
                }
                return result.get();
            };
            // The first caller runs the request, so that all others find it running.
            results.add(executor.submit(() -> requests.join("statement", request)));
            await().until(() -> calls.get() == 1);
            for (int i = 1; i < 50; i++) {
                results.add(executor.submit(() -> {
                    callers.incrementAndGet();
                    return requests.join("statement", request);
                }));
            }
            await().until(() -> callers.get() == 49);
            await().pollDelay(200, TimeUnit.MILLISECONDS).until(() -> true);
            answer.countDown();
        }
        return results;
    }

    @Test
    void callersOfTheSameKeyShareOneRequest() {
        var results = joinWith50Callers(() -> "image");

        assertThat(results).hasSize(50).allSatisfy(result -> assertThat(result.get()).isEqualTo("image"));
        assertThat(calls).hasValue(1);
        assertThat(requests.join("statement", () -> "new image")).as("nothing is kept after the request").isEqualTo("new image");
    }

    @Test
    void aFailureReachesAllCallersWithoutARetry() {
        var results = joinWith50Callers(() -> {
            throw new IllegalArgumentException("renderer down");
        });

        assertThat(calls).hasValue(1);
        assertThat(results).allSatisfy(result -> assertThatThrownBy(result::get).hasRootCauseInstanceOf(IllegalArgumentException.class));
        assertThat(results.getLast().exceptionNow()).isInstanceOf(CompletionException.class);
        assertThat(requests.join("statement", () -> "image")).isEqualTo("image");
    }
}
