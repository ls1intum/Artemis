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
import java.util.SortedSet;
import java.util.TreeSet;

import jakarta.persistence.Entity;
import jakarta.persistence.EntityManager;
import jakarta.persistence.MappedSuperclass;

import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.repository.Repository;
import org.springframework.data.repository.query.FluentQuery;

import com.tngtech.archunit.core.domain.AccessTarget;
import com.tngtech.archunit.core.domain.JavaAccess;
import com.tngtech.archunit.core.domain.JavaClass;
import com.tngtech.archunit.core.domain.JavaClasses;
import com.tngtech.archunit.core.domain.JavaCodeUnit;
import com.tngtech.archunit.core.domain.JavaMethod;
import com.tngtech.archunit.core.domain.JavaModifier;
import com.tngtech.archunit.core.domain.JavaType;

import de.tum.cit.aet.artemis.core.repository.base.ArtemisJpaRepositoryCustom;

/**
 * Follows the calls from the production code to the repositories, to find out whether code that loads entities also writes to the database.
 * <p>
 * The graph knows calls and method references, including those in lambdas, but no conditions. It therefore contains more paths than the server ever takes: a caller counts as
 * writing as soon as one of its paths can write. Paths through Spring events and through listeners of distributed data are not followed.
 */
class RepositoryCallGraph {

    private static final String ARTEMIS_PACKAGE = "de.tum.cit.aet.artemis.";

    private static final String DISTRIBUTED_DATA_PACKAGE = ARTEMIS_PACKAGE + "core.service.distributed";

    private static final Set<String> ENTITY_MANAGER_WRITES = Set.of("persist", "merge", "remove");

    private final Map<JavaCodeUnit, Set<JavaCodeUnit>> callers = new HashMap<>();

    /** The code units that call each query returning entities, by {@code module Repository.method}. */
    private final Map<String, Set<JavaCodeUnit>> entityReads = new HashMap<>();

    private final Set<JavaCodeUnit> directWriters = new HashSet<>();

    RepositoryCallGraph(JavaClasses classes) {
        for (JavaClass javaClass : classes) {
            for (JavaCodeUnit caller : javaClass.getCodeUnits()) {
                caller.getCallsFromSelf().forEach(call -> addAccess(caller, call));
                caller.getMethodReferencesFromSelf().forEach(reference -> addAccess(caller, reference));
                caller.getConstructorReferencesFromSelf().forEach(reference -> addAccess(caller, reference));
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
        if (isModifying || name.startsWith("save") || name.startsWith("delete") || name.startsWith("remove")) {
            directWriters.add(caller);
            return;
        }
        // An inherited method returns the entity through a type variable, for example findById and findByIdElseThrow.
        boolean isDeclaredQuery = target.filter(query -> isRepository(query.getOwner()) && query.getOwner().getName().startsWith(ARTEMIS_PACKAGE)).isPresent();
        if (isDeclaredQuery ? returnsEntity(target.get().getReturnType()) : name.startsWith("find") && !selectsProjection(caller)) {
            String module = repository.getName().substring(ARTEMIS_PACKAGE.length()).split("\\.")[0];
            entityReads.computeIfAbsent(module + " " + repository.getSimpleName() + "." + name, ignored -> new HashSet<>()).add(caller);
        }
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
