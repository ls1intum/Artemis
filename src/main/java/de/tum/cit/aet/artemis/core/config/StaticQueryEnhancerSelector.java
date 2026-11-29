package de.tum.cit.aet.artemis.core.config;

import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Map;

import org.apache.commons.csv.CSVFormat;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.jpa.repository.query.DeclaredQuery;
import org.springframework.data.jpa.repository.query.QueryEnhancer;
import org.springframework.data.jpa.repository.query.QueryEnhancerFactories;
import org.springframework.data.jpa.repository.query.QueryEnhancerFactory;
import org.springframework.data.jpa.repository.query.QueryEnhancerSelector;
import org.springframework.data.jpa.repository.query.QueryProvider;

/** Reuses build-time HQL introspection for fixed query signatures. Spring Data still binds parameters and validates the rendered HQL against Hibernate's live metamodel. */
public final class StaticQueryEnhancerSelector implements QueryEnhancerSelector, QueryEnhancerFactory {

    private static final Logger log = LoggerFactory.getLogger(StaticQueryEnhancerSelector.class);

    // Spring creates a selector for each repository. The index belongs to the application class loader.
    private static final Map<String, QueryEnhancer> QUERIES = readIndex(StaticQueryEnhancerSelector.class.getResourceAsStream("/META-INF/artemis/static-queries.csv"));

    @Override
    public QueryEnhancerFactory select(DeclaredQuery query) {
        QueryEnhancerFactory standard = DEFAULT_SELECTOR.select(query);
        return standard == QueryEnhancerFactories.hql() && supports(query) ? this : standard;
    }

    @Override
    public boolean supports(DeclaredQuery query) {
        return query.isJpql() && QUERIES.containsKey(query.getQueryString());
    }

    @Override
    public QueryEnhancer create(QueryProvider query) {
        QueryEnhancer indexed = QUERIES.get(query.getQueryString());
        return indexed != null ? indexed : QueryEnhancerFactories.hql().create(query);
    }

    static Map<String, QueryEnhancer> readIndex(@Nullable InputStream resource) {
        if (resource == null) {
            return Map.of(); // IDE launches can run directly from compiler output.
        }
        String version = QueryEnhancer.class.getPackage().getImplementationVersion();
        var format = CSVFormat.DEFAULT.builder().setHeader().setSkipHeaderRecord(true).get();
        try (resource; var parser = format.parse(new InputStreamReader(resource, StandardCharsets.UTF_8))) {
            Map<String, QueryEnhancer> queries = new HashMap<>();
            for (var row : parser) {
                if (!row.isConsistent() || !row.get("springDataVersion").equals(version)) {
                    return Map.of();
                }
                String source = row.get("source");
                queries.put(source, new StaticQuery(source, row.get("rendered"), row.get("alias"), row.get("projection"), Boolean.parseBoolean(row.get("select")),
                        Boolean.parseBoolean(row.get("constructor")), row.get("resultType")));
            }
            return Map.copyOf(queries);
        }
        catch (IOException | UncheckedIOException | IllegalArgumentException ex) {
            log.warn("Could not load repository query metadata. Using Spring Data's HQL parser.", ex);
            return Map.of();
        }
    }

    private record StaticQuery(String source, String rendered, String alias, String projection, boolean select, boolean constructor, String resultType) implements QueryEnhancer {

        @Override
        public boolean isSelectQuery() {
            return select;
        }

        @Override
        public boolean hasConstructorExpression() {
            return constructor;
        }

        @Override
        public @Nullable String detectAlias() {
            return alias.isEmpty() ? null : alias;
        }

        @Override
        public String getProjection() {
            return projection;
        }

        @Override
        public QueryProvider getQuery() {
            return DeclaredQuery.jpqlQuery(rendered);
        }

        @Override
        public String rewrite(QueryRewriteInformation information) {
            if (information.getSort().isUnsorted() && information.getReturnedType().getReturnedType().getName().equals(resultType)) {
                return rendered;
            }
            return QueryEnhancerFactories.hql().create(() -> source).rewrite(information);
        }

        @Override
        public String createCountQueryFor(@Nullable String countProjection) {
            return QueryEnhancerFactories.hql().create(() -> source).createCountQueryFor(countProjection);
        }
    }
}
