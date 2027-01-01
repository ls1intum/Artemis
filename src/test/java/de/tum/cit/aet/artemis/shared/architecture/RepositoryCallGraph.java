package de.tum.cit.aet.artemis.shared.architecture;

import java.util.ArrayDeque;
import java.util.Collection;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.SortedMap;
import java.util.SortedSet;
import java.util.TreeMap;
import java.util.TreeSet;

import jakarta.persistence.Entity;
import jakarta.persistence.EntityManager;
import jakarta.persistence.MappedSuperclass;

import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.repository.Repository;
import org.springframework.data.repository.query.FluentQuery;
import org.springframework.web.bind.annotation.GetMapping;

import com.tngtech.archunit.core.domain.AccessTarget;
import com.tngtech.archunit.core.domain.JavaAccess;
import com.tngtech.archunit.core.domain.JavaClass;
import com.tngtech.archunit.core.domain.JavaClasses;
import com.tngtech.archunit.core.domain.JavaCodeUnit;
import com.tngtech.archunit.core.domain.JavaMethod;
import com.tngtech.archunit.core.domain.JavaModifier;
import com.tngtech.archunit.core.domain.JavaType;

import de.tum.cit.aet.artemis.core.repository.base.ArtemisJpaRepositoryCustom;
import de.tum.cit.aet.artemis.core.web.annotation.QueryMapping;
import de.tum.cit.aet.artemis.core.web.annotation.QueryOrPostMapping;

/**
 * Follows the calls from the production code to the repositories, to find out whether code that loads entities also writes to the database.
 * <p>
 * The graph knows calls and method references, including those in lambdas, but no conditions. It therefore contains more paths than the server ever takes: a caller counts as
 * writing as soon as one of its paths can write. Paths through Spring events and through listeners of distributed data are not followed. A reference to an inherited method that
 * loads, for example {@code repository::findById}, is not counted as a read, because the bytecode does not name the repository.
 */
class RepositoryCallGraph {

    private static final String ARTEMIS_PACKAGE = "de.tum.cit.aet.artemis.";

    private static final String DISTRIBUTED_DATA_PACKAGE = ARTEMIS_PACKAGE + "core.service.distributed";

    private static final String SPRING_DATA_PACKAGE = "org.springframework.data.";

    private static final Set<String> ENTITY_MANAGER_WRITES = Set.of("persist", "merge", "remove");

    /** Methods that log or count something in another thread. Requests that only read may use them. */
    private static final Set<String> ASYNCHRONOUS_LOGGING = Set.of("FeatureUsageCollector.recordUsage", "FeatureUsageCollector.recordRestUsage",
            "LLMTokenUsageService.saveLLMTokenUsageAsync");

    private final Map<JavaCodeUnit, Set<JavaCodeUnit>> callers = new HashMap<>();

    /** The code units that call each query returning entities, by {@code module Repository.method}. */
    private final Map<String, Set<JavaCodeUnit>> entityReads = new HashMap<>();

    /** The queries returning entities that each code unit calls directly or through a default method of the repository. */
    private final Map<JavaCodeUnit, Set<String>> entityReadsByCaller = new HashMap<>();

    private final Set<JavaCodeUnit> directWriters = new HashSet<>();

    RepositoryCallGraph(JavaClasses classes) {
        for (JavaClass javaClass : classes) {
            for (JavaCodeUnit caller : javaClass.getCodeUnits()) {
                caller.getCallsFromSelf().forEach(call -> addAccess(caller, call));
                caller.getMethodReferencesFromSelf().forEach(reference -> addAccess(caller, reference));
                caller.getConstructorReferencesFromSelf().forEach(reference -> addAccess(caller, reference));
            }
        }
        propagateRepositoryReads();
    }

    // Work backwards from queries. A default method that only filters supplied entities never enters the queue.
    private void propagateRepositoryReads() {
        Deque<JavaCodeUnit> pending = new ArrayDeque<>(entityReadsByCaller.keySet());
        while (!pending.isEmpty()) {
            JavaCodeUnit method = pending.remove();
            if (!isRepository(method.getOwner()) || !returnsEntity(method.getReturnType())) {
                continue;
            }
            for (JavaCodeUnit caller : callers.getOrDefault(method, Set.of())) {
                if (!entityReadsByCaller.containsKey(caller)) {
                    pending.add(caller);
                }
                addEntityRead(caller, method.getOwner(), method.getName());
            }
        }
    }

    /**
     * @return the queries that load entities although no code path leading to them can write, as {@code module Repository.method}
     */
    SortedSet<String> findEntityReadsWithoutWrite() {
        Set<JavaCodeUnit> writers = withAllCallers(directWriters);
        SortedSet<String> violations = new TreeSet<>();
        entityReads.forEach((query, readers) -> {
            if (withAllCallers(readers).stream().noneMatch(writers::contains)) {
                violations.add(query);
            }
        });
        return violations;
    }

    /**
     * Another caller of the same query may need the entity for a write. This method therefore looks at each caller alone.
     *
     * @return the methods that load entities although neither they nor their callers can write, as {@code module Class.method < Repository.method}
     */
    SortedSet<String> findCallersThatReadEntitiesWithoutWrite() {
        Set<JavaCodeUnit> writers = withAllCallers(directWriters);
        SortedSet<String> violations = new TreeSet<>();
        entityReadsByCaller.forEach((caller, queries) -> {
            // The callers of a default method that returns the entity are examined instead.
            boolean passesEntityOn = isRepository(caller.getOwner()) && returnsEntity(caller.getReturnType());
            if (!passesEntityOn && withAllCallers(Set.of(caller)).stream().noneMatch(writers::contains)) {
                queries.forEach(query -> violations.add(moduleOf(caller.getOwner()) + " " + simpleName(caller) + " < " + query));
            }
        });
        return violations;
    }

    /**
     * @return the handlers of {@code GET} and {@code QUERY} requests that can write to the database, as {@code module Resource.method}, each with the calls that lead to the write
     */
    SortedMap<String, String> findReadRequestsThatWrite() {
        Map<JavaCodeUnit, String> pathToWrite = new HashMap<>();
        directWriters.forEach(writer -> pathToWrite.put(writer, simpleName(writer)));
        Deque<JavaCodeUnit> open = new ArrayDeque<>(directWriters);
        while (!open.isEmpty()) {
            JavaCodeUnit callee = open.poll();
            if (ASYNCHRONOUS_LOGGING.contains(simpleName(callee))) {
                continue;
            }
            for (JavaCodeUnit caller : callers.getOrDefault(callee, Set.of())) {
                if (pathToWrite.putIfAbsent(caller, simpleName(caller) + " > " + pathToWrite.get(callee)) == null) {
                    open.add(caller);
                }
            }
        }
        SortedMap<String, String> violations = new TreeMap<>();
        pathToWrite.forEach((codeUnit, path) -> {
            if (codeUnit.isAnnotatedWith(GetMapping.class) || codeUnit.isAnnotatedWith(QueryMapping.class) || codeUnit.isAnnotatedWith(QueryOrPostMapping.class)) {
                violations.put(moduleOf(codeUnit.getOwner()) + " " + simpleName(codeUnit), path);
            }
        });
        return violations;
    }

    private static String simpleName(JavaCodeUnit codeUnit) {
        return codeUnit.getOwner().getSimpleName() + "." + codeUnit.getName();
    }

    private static String moduleOf(JavaClass javaClass) {
        return javaClass.getName().substring(ARTEMIS_PACKAGE.length()).split("\\.")[0];
    }

    private Set<JavaCodeUnit> withAllCallers(Collection<JavaCodeUnit> start) {
        Set<JavaCodeUnit> found = new HashSet<>(start);
        Deque<JavaCodeUnit> open = new ArrayDeque<>(start);
        while (!open.isEmpty()) {
            for (JavaCodeUnit caller : callers.getOrDefault(open.poll(), Set.of())) {
                if (found.add(caller)) {
                    open.add(caller);
                }
            }
        }
        return found;
    }

    private void addAccess(JavaCodeUnit caller, JavaAccess<?> access) {
        JavaClass owner = access.getTargetOwner();
        String name = access.getName();
        if (owner.isAssignableTo(EntityManager.class) && ENTITY_MANAGER_WRITES.contains(name)) {
            directWriters.add(caller);
            return;
        }
        // The compiler names the interface of Spring Data as the owner of a reference to an inherited method, for example repository::delete.
        if (owner.getPackageName().startsWith(SPRING_DATA_PACKAGE) && isRepository(owner) && isWrite(name)) {
            directWriters.add(caller);
            return;
        }
        if (!owner.getName().startsWith(ARTEMIS_PACKAGE)) {
            return;
        }
        Optional<JavaCodeUnit> target = ((AccessTarget.CodeUnitAccessTarget) access.getTarget()).resolveMember().map(JavaCodeUnit.class::cast);
        if (isRepository(owner) && target.map(RepositoryCallGraph::isQuery).orElse(true)) {
            addQuery(caller, owner, name, target);
            return;
        }
        target.ifPresent(callee -> addCall(caller, callee));
    }

    /** Default methods of a repository and the methods of its hand-written fragments are ordinary code. Everything else is executed by Spring Data. */
    private static boolean isQuery(JavaCodeUnit target) {
        JavaClass declaringClass = target.getOwner();
        boolean isInherited = !declaringClass.getName().startsWith(ARTEMIS_PACKAGE) || declaringClass.isEquivalentTo(ArtemisJpaRepositoryCustom.class);
        return isInherited || isRepository(declaringClass) && target.getModifiers().contains(JavaModifier.ABSTRACT);
    }

    private void addQuery(JavaCodeUnit caller, JavaClass repository, String name, Optional<JavaCodeUnit> target) {
        boolean isModifying = target.filter(query -> query.isAnnotatedWith(Modifying.class)).isPresent();
        if (isModifying || isWrite(name)) {
            directWriters.add(caller);
            return;
        }
        // An inherited method returns the entity through a type variable, for example findById and findByIdElseThrow.
        boolean isDeclaredQuery = target.filter(query -> isRepository(query.getOwner()) && query.getOwner().getName().startsWith(ARTEMIS_PACKAGE)).isPresent();
        if (isDeclaredQuery ? returnsEntity(target.get().getReturnType()) : name.startsWith("find") && !selectsProjection(caller)) {
            entityReads.computeIfAbsent(moduleOf(repository) + " " + repository.getSimpleName() + "." + name, ignored -> new HashSet<>()).add(caller);
            addEntityRead(caller, repository, name);
        }
    }

    private void addEntityRead(JavaCodeUnit caller, JavaClass repository, String name) {
        entityReadsByCaller.computeIfAbsent(caller, ignored -> new HashSet<>()).add(repository.getSimpleName() + "." + name);
    }

    private static boolean isWrite(String name) {
        return name.startsWith("save") || name.startsWith("delete") || name.startsWith("remove");
    }

    /**
     * A fluent query returns the type that its caller passes to {@code as}. If the type is a parameter of the caller, it counts as a projection, because only its callers know it.
     * A fluent query that merely selects properties with {@code project} still returns the entity.
     */
    private static boolean selectsProjection(JavaCodeUnit caller) {
        return caller.getMethodCallsFromSelf().stream().anyMatch(call -> call.getTargetOwner().isAssignableTo(FluentQuery.class) && call.getName().equals("as"))
                && caller.getReferencedClassObjects().stream().noneMatch(reference -> isEntity(reference.getRawType()));
    }

    private void addCall(JavaCodeUnit caller, JavaCodeUnit callee) {
        // Changing distributed data notifies listeners, which then work on their own and not for the caller.
        if (caller.getOwner().getPackageName().startsWith(DISTRIBUTED_DATA_PACKAGE) && callee.getOwner().isInterface()) {
            return;
        }
        Set<JavaCodeUnit> implementations = new LinkedHashSet<>(Set.of(callee));
        if (callee instanceof JavaMethod method) {
            String[] parameterTypes = method.getRawParameterTypes().stream().map(JavaClass::getName).toArray(String[]::new);
            method.getOwner().getAllSubclasses().forEach(subclass -> subclass.tryGetMethod(method.getName(), parameterTypes).ifPresent(implementations::add));
        }
        implementations.forEach(implementation -> callers.computeIfAbsent(implementation, ignored -> new HashSet<>()).add(caller));
    }

    private static boolean isRepository(JavaClass javaClass) {
        return javaClass.isInterface() && javaClass.isAssignableTo(Repository.class);
    }

    private static boolean returnsEntity(JavaType returnType) {
        return returnType.getAllInvolvedRawTypes().stream().anyMatch(type -> isEntity(type) || isProjectionWithEntity(type));
    }

    /** A projection that carries an entity loads the entity like a query that returns it directly. */
    private static boolean isProjectionWithEntity(JavaClass type) {
        return type.getName().startsWith(ARTEMIS_PACKAGE) && !type.isEnum()
                && (type.getFields().stream().anyMatch(field -> field.getType().getAllInvolvedRawTypes().stream().anyMatch(RepositoryCallGraph::isEntity)) || type.isInterface()
                        && type.getMethods().stream().anyMatch(getter -> getter.getReturnType().getAllInvolvedRawTypes().stream().anyMatch(RepositoryCallGraph::isEntity)));
    }

    private static boolean isEntity(JavaClass type) {
        return type.isAnnotatedWith(Entity.class) || type.isAnnotatedWith(MappedSuperclass.class);
    }
}
