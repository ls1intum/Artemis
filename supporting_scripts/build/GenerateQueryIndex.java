import java.io.IOException;
import java.lang.reflect.Method;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;

import org.apache.commons.csv.CSVFormat;
import org.apache.commons.csv.CSVPrinter;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.jpa.repository.query.DeclaredQuery;
import org.springframework.data.jpa.repository.query.PreprocessedQuery;
import org.springframework.data.jpa.repository.query.QueryEnhancer;
import org.springframework.data.projection.SpelAwareProxyProjectionFactory;
import org.springframework.data.repository.Repository;
import org.springframework.data.repository.core.RepositoryMetadata;
import org.springframework.data.repository.core.support.AbstractRepositoryMetadata;
import org.springframework.data.repository.query.ReturnedType;

/** Generates metadata with the same Spring Data HQL enhancer shipped in the application. */
class GenerateQueryIndex {

    private final Map<String, Entry> entries = new TreeMap<>();
    private final Set<String> excluded = new HashSet<>();
    private final SpelAwareProxyProjectionFactory projections = new SpelAwareProxyProjectionFactory();

    public static void main(String[] args) throws Exception {
        var generator = new GenerateQueryIndex();
        Path classes = Path.of(args[0]);
        try (var paths = Files.walk(classes)) {
            for (Path path : paths.filter(p -> p.toString().endsWith("Repository.class")).sorted().toList()) {
                String name = classes.relativize(path).toString().replace(java.io.File.separatorChar, '.');
                Class<?> repository = Class.forName(name.substring(0, name.length() - ".class".length()), false, GenerateQueryIndex.class.getClassLoader());
                if (repository.isInterface() && Repository.class.isAssignableFrom(repository)) {
                    var metadata = AbstractRepositoryMetadata.getMetadata(repository);
                    for (Method method : repository.getDeclaredMethods()) {
                        generator.collect(method, metadata);
                    }
                }
            }
        }
        generator.write(Path.of(args[1]));
    }

    private void collect(Method method, RepositoryMetadata metadata) {
        Query query = method.getAnnotation(Query.class);
        if (query == null || query.nativeQuery() || query.value().isBlank() || query.value().contains("#{#entityName")) {
            return;
        }
        var parsed = PreprocessedQuery.parse(DeclaredQuery.jpqlQuery(query.value()));
        String key = parsed.getQueryString();
        // A single HQL string can back multiple methods. Exclude it if ANY of them requires runtime sorting or projection selection.
        if (Arrays.stream(method.getParameterTypes()).anyMatch(p -> p == Class.class || Pageable.class.isAssignableFrom(p) || Sort.class.isAssignableFrom(p))) {
            excluded.add(key);
            return;
        }
        var enhancer = QueryEnhancer.create(parsed);
        var result = ReturnedType.of(metadata.getReturnedDomainClass(method), metadata.getDomainType(), projections);
        String rendered = enhancer.getQuery().getQueryString();
        Entry entry = new Entry(rendered, enhancer.detectAlias(), enhancer.getProjection(), enhancer.isSelectQuery(), enhancer.hasConstructorExpression(), result.getReturnedType().getName());
        Entry previous = entries.putIfAbsent(key, entry);
        if ((previous != null && !previous.equals(entry)) || !rendered.equals(enhancer.rewrite(new Unsorted(result)))) {
            excluded.add(key);
        }
    }

    private void write(Path output) throws IOException {
        entries.keySet().removeAll(excluded);
        Files.createDirectories(output.getParent());
        try (var csv = new CSVPrinter(Files.newBufferedWriter(output, StandardCharsets.UTF_8), CSVFormat.DEFAULT)) {
            csv.printRecord("springDataVersion", "source", "rendered", "alias", "projection", "select", "constructor", "resultType");
            String version = QueryEnhancer.class.getPackage().getImplementationVersion();
            for (var item : entries.entrySet()) {
                var entry = item.getValue();
                csv.printRecord(version, item.getKey(), entry.rendered(), entry.alias(), entry.projection(), entry.select(), entry.constructor(), entry.resultType());
            }
        }
        System.out.println("Indexed " + entries.size() + " static repository queries");
    }

    private record Entry(String rendered, String alias, String projection, boolean select, boolean constructor, String resultType) {}

    private record Unsorted(ReturnedType getReturnedType) implements QueryEnhancer.QueryRewriteInformation {
        @Override
        public Sort getSort() {
            return Sort.unsorted();
        }
    }
}
