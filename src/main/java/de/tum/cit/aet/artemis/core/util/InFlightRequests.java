package de.tum.cit.aet.artemis.core.util;

import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Supplier;

/**
 * Lets callers that ask for the same value at the same time share one request, for example when all students of an exam open the same statement.
 * A failure is shared as well, so that the waiting callers do not repeat a request to a service that does not answer. Nothing is kept after the request ends:
 * storing the value is up to a cache.
 *
 * @param <K> the inputs that determine the value
 * @param <V> the value
 */
public class InFlightRequests<K, V> {

    private final ConcurrentHashMap<K, CompletableFuture<V>> running = new ConcurrentHashMap<>();

    /**
     * Runs the request, or waits for the one that is already running for the same key.
     *
     * @param key     the inputs of the request
     * @param request the request, which has to end by itself, for example with a timeout
     * @return the value of the request
     * @throws java.util.concurrent.CompletionException if the request of another caller failed; the caller that ran it gets the original exception
     */
    public V join(K key, Supplier<V> request) {
        var own = new CompletableFuture<V>();
        var other = running.putIfAbsent(key, own);
        if (other != null) {
            return other.join();
        }
        try {
            V value = request.get();
            own.complete(value);
            return value;
        }
        catch (RuntimeException | Error failure) {
            own.completeExceptionally(failure);
            throw failure;
        }
        finally {
            running.remove(key);
        }
    }
}
