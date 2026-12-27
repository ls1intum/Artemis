package de.tum.cit.aet.artemis.core.util;

import java.util.ArrayList;
import java.util.List;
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
        if (result.statements.size() != times) {
            throw failureWithActualExpected(result.statements.size(), times, "Expected <%d> queries, but <%d> were performed: %s", times, result.statements.size(),
                    result.describeStatements());
        }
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
        if (result.statements.size() > times) {
            throw failureWithActualExpected(result.statements.size(), times, "Expected at most <%d> queries, but <%d> were performed: %s", times, result.statements.size(),
                    result.describeStatements());
        }
        return result.result;
    }

    private record CallResult<T>(T result, List<String> statements) {

        private String describeStatements() {
            return String.join("\n", statements);
        }
    }

    /**
     * Runs the call and collects its statements. The header with the content security policy contains the LTI platforms, which the server caches for a while. Any request can be
     * the one that refreshes them, so one such query does not count.
     */
    private CallResult<T> performCall() throws E {
        interceptor.startQueryCount();
        T result = actual.call();
        var statements = new ArrayList<>(interceptor.getStatements());
        statements.stream().filter(LOADS_LTI_PLATFORMS).findFirst().ifPresent(statements::remove);
        log.info("result.callCount: {}", statements.size());
        return new CallResult<>(result, statements);
    }
}
