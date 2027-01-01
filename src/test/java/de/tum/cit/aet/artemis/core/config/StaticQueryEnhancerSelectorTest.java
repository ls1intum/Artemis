package de.tum.cit.aet.artemis.core.config;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.jpa.repository.query.DeclaredQuery;
import org.springframework.data.jpa.repository.query.EntityQuery;
import org.springframework.data.jpa.repository.query.ParameterBinding;
import org.springframework.data.jpa.repository.query.PreprocessedQuery;
import org.springframework.data.jpa.repository.query.QueryEnhancer;
import org.springframework.data.jpa.repository.query.QueryEnhancerSelector;
import org.springframework.data.projection.SpelAwareProxyProjectionFactory;
import org.springframework.data.repository.core.support.AbstractRepositoryMetadata;
import org.springframework.data.repository.query.ReturnedType;

import de.tum.cit.aet.artemis.account.repository.UserRepository;
import de.tum.cit.aet.artemis.exercise.repository.StudentParticipationRepository;

class StaticQueryEnhancerSelectorTest {

    private final StaticQueryEnhancerSelector selector = new StaticQueryEnhancerSelector();

    /** Includes a statement with SpEL bindings, a mutation with subqueries, and a DTO constructor with TREAT and correlated subqueries. */
    @ParameterizedTest
    @EnabledIfSystemProperty(named = "artemis.test.queryIndex", matches = "true")
    @CsvSource({ "UserRepository,findUserRolesInCourse", "UserRepository,applyConfirmedEmailChange", "StudentParticipationRepository,findIndividualRowsForCourseOverview" })
    void indexedMethodsMatchFrameworkRendering(String name, String methodName) {
        Class<?> repository = name.equals("UserRepository") ? UserRepository.class : StudentParticipationRepository.class;
        var method = Arrays.stream(repository.getDeclaredMethods()).filter(m -> m.getName().equals(methodName)).findFirst().orElseThrow();
        var metadata = AbstractRepositoryMetadata.getMetadata(repository);
        var declared = DeclaredQuery.jpqlQuery(method.getAnnotation(Query.class).value());
        var query = PreprocessedQuery.parse(declared);
        var result = ReturnedType.of(metadata.getReturnedDomainClass(method), metadata.getDomainType(), new SpelAwareProxyProjectionFactory());
        assertThat(selector.select(query)).isSameAs(selector);
        var indexed = selector.select(query).create(query);
        var standard = QueryEnhancer.create(query);
        assertThat(EntityQuery.create(declared, selector).getParameterBindings()).extracting(StaticQueryEnhancerSelectorTest::binding).containsExactlyElementsOf(
                EntityQuery.create(declared, QueryEnhancerSelector.DEFAULT_SELECTOR).getParameterBindings().stream().map(StaticQueryEnhancerSelectorTest::binding).toList());
        assertThat(indexed.getQuery().getQueryString()).isEqualTo(standard.getQuery().getQueryString());
        assertThat(indexed.isSelectQuery()).isEqualTo(standard.isSelectQuery());
        assertThat(indexed.hasConstructorExpression()).isEqualTo(standard.hasConstructorExpression());
        assertThat(indexed.detectAlias()).isEqualTo(standard.detectAlias());
        assertThat(indexed.getProjection()).isEqualTo(standard.getProjection());
        assertThat(indexed.rewrite(new Rewrite(Sort.unsorted(), result))).isEqualTo(standard.rewrite(new Rewrite(Sort.unsorted(), result)));
        if (standard.isSelectQuery()) {
            var sorted = new Rewrite(Sort.by("id"), result);
            assertThat(indexed.rewrite(sorted)).isEqualTo(standard.rewrite(sorted));
            assertThat(indexed.createCountQueryFor(null)).isEqualTo(standard.createCountQueryFor(null));
        }
        else {
            assertThatThrownBy(() -> indexed.rewrite(new Rewrite(Sort.by("id"), result))).isInstanceOf(IllegalStateException.class);
        }
    }

    private static List<Object> binding(ParameterBinding binding) {
        var origin = binding.getOrigin();
        return List.of(binding.getClass(), binding.getIdentifier(),
                origin instanceof ParameterBinding.Expression expression ? expression.expression().getExpressionString() : origin);
    }

    @Test
    @EnabledIfSystemProperty(named = "artemis.test.queryIndex", matches = "true")
    void everyPackagedQueryHasTheFrameworkRenderingAndMetadata() {
        var queries = StaticQueryEnhancerSelector.readIndex(getClass().getResourceAsStream("/META-INF/artemis/static-queries.csv"));
        assertThat(queries).isNotEmpty();
        queries.forEach((source, actual) -> {
            var standard = QueryEnhancer.create(DeclaredQuery.jpqlQuery(source));
            assertThat(actual.getQuery().getQueryString()).isEqualTo(standard.getQuery().getQueryString());
            assertThat(actual.isSelectQuery()).isEqualTo(standard.isSelectQuery());
            assertThat(actual.hasConstructorExpression()).isEqualTo(standard.hasConstructorExpression());
            assertThat(actual.detectAlias()).isEqualTo(standard.detectAlias());
            assertThat(actual.getProjection()).isEqualTo(standard.getProjection());
        });
    }

    @Test
    void readsFixedQueryMetadataAndDelegatesAnUnexpectedSort() {
        String source = "SELECT u FROM User u";
        String csv = "springDataVersion,source,rendered,alias,projection,select,constructor,resultType\n" + QueryEnhancer.class.getPackage().getImplementationVersion() + ","
                + source + "," + source + ",u,u,true,false,java.lang.Object";
        var query = StaticQueryEnhancerSelector.readIndex(new ByteArrayInputStream(csv.getBytes(StandardCharsets.UTF_8))).get(source);
        var result = ReturnedType.of(Object.class, Object.class, new SpelAwareProxyProjectionFactory());
        assertThat(query.rewrite(new Rewrite(Sort.unsorted(), result))).isEqualTo(source);
        var sort = new Rewrite(Sort.by("id"), result);
        assertThat(query.rewrite(sort)).isEqualTo(QueryEnhancer.create(DeclaredQuery.jpqlQuery(source)).rewrite(sort));
    }

    @Test
    void delegatesQueriesWithPageableAndUnknownOrNativeQueries() {
        var pageable = Arrays.stream(UserRepository.class.getDeclaredMethods()).filter(m -> m.getName().equals("searchAccountRowsByLoginOrName")).findFirst().orElseThrow();
        var queries = List.of(PreprocessedQuery.parse(DeclaredQuery.jpqlQuery(pageable.getAnnotation(Query.class).value())),
                DeclaredQuery.jpqlQuery("SELECT account FROM User account ORDER BY account.id DESC"), DeclaredQuery.nativeQuery("SELECT id FROM jhi_user"));
        for (var query : queries) {
            assertThat(selector.select(query)).isSameAs(QueryEnhancerSelector.DEFAULT_SELECTOR.select(query));
        }
    }

    @ParameterizedTest
    @ValueSource(strings = { "source,rendered\nSELECT x,invalid", "springDataVersion,source\nother-version,SELECT x", "springDataVersion,source\n\"truncated" })
    void usesFrameworkParserWhenMetadataCannotBeRead(String contents) {
        assertThat(StaticQueryEnhancerSelector.readIndex(new ByteArrayInputStream(contents.getBytes(StandardCharsets.UTF_8)))).isEmpty();
        assertThat(StaticQueryEnhancerSelector.readIndex(null)).isEmpty();
    }

    private record Rewrite(Sort getSort, ReturnedType getReturnedType) implements QueryEnhancer.QueryRewriteInformation {
    }
}
