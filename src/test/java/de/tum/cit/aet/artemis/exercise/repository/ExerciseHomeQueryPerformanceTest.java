package de.tum.cit.aet.artemis.exercise.repository;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Arrays;
import java.util.List;

import org.antlr.v4.runtime.BailErrorStrategy;
import org.antlr.v4.runtime.CharStreams;
import org.antlr.v4.runtime.CommonTokenStream;
import org.antlr.v4.runtime.atn.PredictionMode;
import org.hibernate.grammars.hql.HqlLexer;
import org.hibernate.grammars.hql.HqlParser;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.jpa.repository.query.DeclaredQuery;
import org.springframework.data.jpa.repository.query.PreprocessedQuery;

import de.tum.cit.aet.artemis.core.config.StaticQueryEnhancerSelector;

class ExerciseHomeQueryPerformanceTest {

    private static List<String> openItemQueries() {
        return List.of("findDeadline", "findInProgress", "findNewAction", "findAvailableAction");
    }

    private static String hql(String name) {
        return Arrays.stream(ExerciseHomeRepository.class.getDeclaredMethods()).filter(method -> method.getName().equals(name)).findFirst().orElseThrow().getAnnotation(Query.class)
                .value();
    }

    @ParameterizedTest
    @MethodSource("openItemQueries")
    @EnabledIfSystemProperty(named = "artemis.test.queryIndex", matches = "true")
    void productionBuildReusesIndexedQuery(String name) {
        var selector = new StaticQueryEnhancerSelector();
        var query = PreprocessedQuery.parse(DeclaredQuery.jpqlQuery(hql(name)));
        assertThat(selector.select(query)).as("generated HQL metadata for %s", name).isSameAs(selector);
    }

    @ParameterizedTest
    @MethodSource("openItemQueries")
    void queryHasBoundedHibernateParserLookahead(String name) {
        var parser = new HqlParser(new CommonTokenStream(new HqlLexer(CharStreams.fromString(hql(name)))));
        parser.setProfile(true);
        parser.getInterpreter().setPredictionMode(PredictionMode.SLL);
        parser.setErrorHandler(new BailErrorStrategy());
        parser.statement();

        // The original queries took 8,144–9,695 lookahead operations and up to 300 tokens for one decision.
        // The shared query takes 5,013–5,615 and at most 159 respectively. Allow headroom for small changes.
        var profile = parser.getParseInfo();
        assertThat(profile.getTotalSLLLookaheadOps()).as("total HQL lookahead for %s", name).isLessThanOrEqualTo(6_500L);
        assertThat(Arrays.stream(profile.getDecisionInfo()).mapToLong(decision -> decision.SLL_MaxLook).max().orElseThrow()).as("longest HQL lookahead for %s", name)
                .isLessThanOrEqualTo(200L);
    }
}
