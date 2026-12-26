package de.tum.cit.aet.artemis.core.security.annotations;

import static de.tum.cit.aet.artemis.core.security.annotations.AnnotationUtils.getAnnotation;
import static de.tum.cit.aet.artemis.core.security.annotations.AnnotationUtils.getIdFromSignature;
import static de.tum.cit.aet.artemis.core.security.annotations.AnnotationUtils.getValue;

import java.lang.annotation.Annotation;
import java.lang.reflect.Method;
import java.util.Optional;

import org.springframework.beans.factory.ObjectFactory;

import de.tum.cit.aet.artemis.core.security.Role;
import de.tum.cit.aet.artemis.core.service.AuthorizationCheckService;

public abstract class EnforceRoleInResourceAspect extends RuntimeAnnotationAdvisor {

    protected final ObjectFactory<AuthorizationCheckService> authorizationCheckService;

    private final Class<? extends Annotation> genericAnnotationClass;

    private final Class<? extends Annotation> studentAnnotationClass;

    private final Class<? extends Annotation> tutorAnnotationClass;

    private final Class<? extends Annotation> editorAnnotationClass;

    private final Class<? extends Annotation> instructorAnnotationClass;

    protected EnforceRoleInResourceAspect(ObjectFactory<AuthorizationCheckService> authorizationCheckService, Class<? extends Annotation> genericAnnotationClass,
            Class<? extends Annotation> studentAnnotationClass, Class<? extends Annotation> tutorAnnotationClass, Class<? extends Annotation> editorAnnotationClass,
            Class<? extends Annotation> instructorAnnotationClass) {
        super(genericAnnotationClass, ROLE_CHECK_ORDER);
        this.authorizationCheckService = authorizationCheckService;
        this.genericAnnotationClass = genericAnnotationClass;
        this.studentAnnotationClass = studentAnnotationClass;
        this.tutorAnnotationClass = tutorAnnotationClass;
        this.editorAnnotationClass = editorAnnotationClass;
        this.instructorAnnotationClass = instructorAnnotationClass;
    }

    protected abstract void authorizationCheck(Role role, long resourceId);

    private static <T extends Annotation> Role getRole(T annotation) {
        return getValue(annotation, "value", Role.class).orElseThrow(() -> new IllegalStateException("Role value is missing in the annotation."));
    }

    private static <T extends Annotation> String getResourceIdFieldName(T annotation) {
        return getValue(annotation, "resourceIdFieldName", String.class).orElseThrow(() -> new IllegalStateException("Resource ID field name is missing in the annotation."));
    }

    private <T extends Annotation> String getResourceIdFieldName(T genericAnnotation, Role role, Method method) {
        final var defaultFieldName = getResourceIdFieldName(genericAnnotation);

        Optional<? extends Annotation> simpleAnnotation = switch (role) {
            case INSTRUCTOR -> getAnnotation(instructorAnnotationClass, method);
            case EDITOR -> getAnnotation(editorAnnotationClass, method);
            case TEACHING_ASSISTANT -> getAnnotation(tutorAnnotationClass, method);
            case STUDENT -> getAnnotation(studentAnnotationClass, method);
            default -> Optional.empty();
        };
        if (simpleAnnotation.isPresent()) {
            return getResourceIdFieldName(simpleAnnotation.get());
        }
        return defaultFieldName;
    }

    @Override
    protected void check(Method method, Object[] arguments) {
        final var genericAnnotation = getAnnotation(genericAnnotationClass, method).orElseThrow();
        final var role = getRole(genericAnnotation);
        final var resourceIdFieldName = getResourceIdFieldName(genericAnnotation, role, method);
        final var resourceId = getIdFromSignature(method, arguments, resourceIdFieldName).orElseThrow(() -> new IllegalArgumentException(
                "Method annotated with an EnforceRoleInResource annotation must have a parameter named " + resourceIdFieldName + " of type long/Long."));
        authorizationCheck(role, resourceId);
    }
}
