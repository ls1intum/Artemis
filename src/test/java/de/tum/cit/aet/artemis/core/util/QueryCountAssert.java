package de.tum.cit.aet.artemis.core.util;

import java.util.function.Predicate;
import java.util.regex.Pattern;

import org.assertj.core.api.AbstractAssert;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public class QueryCountAssert<T, E extends Exception> extends AbstractAssert<QueryCountAssert<T, E>, ThrowingProducer<T, E>> {

    private static final Logger log = LoggerFactory.getLogger(QueryCountAssert.class);

    private static final Predicate<String> LOADS_LTI_PLATFORMS = Pattern.compile("^select [\\w., ]+ from lti_platform_configuration \\w+$").asMatchPredicate();

    private final HibernateQueryInterceptor interceptor;

    protected QueryCountAssert(HibernateQueryInterceptor interceptor, ThrowingProducer<T, E> tProducer, Class<?> selfType) {
        super(tProducer, selfType);
        this.interceptor = interceptor;
    }

    public static <T, E extends Exception> QueryCountAssert<T, E> assertThatDb(HibernateQueryInterceptor interceptor, ThrowingProducer<T, E> call) {
        return new QueryCountAssert<>(interceptor, call, QueryCountAssert.class);
    }

    /**
     * Asserts that the number of database queries executed during a REST call exactly matches the expected count
     *
     * @param times the amount of queries expected on the database
     * @return the result of the original call for which this assertion has been performed
     * @throws AssertionError if the expected calls do not match the actual queries on the database
     */
    public T hasBeenCalledTimes(long times) throws E {
        var result = performCall();
        if (result.callCount != times) {
            throw failureWithActualExpected(interceptor.getQueryCount(), times, "Expected <%d> queries, but <%d> were performed.", times, result.callCount);
        }
        log.info("result.callCount: {}", result.callCount);
        return result.result;
    }

    /**
     * Asserts that the number of database queries executed during a REST call don't exceed the expected count
     *
     * @param times the maximal amount of queries expected on the database
     * @return the result of the original call for which this assertion has been performed
     * @throws AssertionError if the number of actual queries on the database exceed the expected calls
     */
    public T hasBeenCalledAtMostTimes(long times) throws E {
        var result = performCall();
        if (result.callCount > times) {
            throw failureWithActualExpected(interceptor.getQueryCount(), times, "Expected at most <%d> queries, but <%d> were performed.", times, result.callCount);
        }
        log.info("result.callCount: {}", result.callCount);
        return result.result;
    }

    /**
     * The CSP response header can refresh the cached LTI platform origins during the same REST request.
     * Keep the endpoint's query budget and allow at most one independent refresh.
     *
     * @param times maximum number of endpoint queries
     * @return the result of the call
     */
    public T hasBeenCalledAtMostTimesExcludingLtiOriginRefresh(long times) throws E {
        var result = performCall();
        var statements = interceptor.getStatements();
        long refreshes = statements.stream().filter(LOADS_LTI_PLATFORMS).count();
        if (refreshes > 1 || result.callCount - refreshes > times) {
            failWithMessage("Expected at most <%d> endpoint queries and one LTI origin refresh, but observed <%d> endpoint queries and <%d> refreshes. Statements: %s", times,
                    result.callCount - refreshes, refreshes, statements);
        }
        return result.result;
    }

    private record CallResult<T>(T result, long callCount) {
    }

    private CallResult<T> performCall() throws E {
        interceptor.startQueryCount();
        T result = actual.call();
        long callCount = interceptor.getQueryCount();
        return new CallResult<>(result, callCount);
    }
}
