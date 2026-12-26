package de.tum.cit.aet.artemis.core.config;

import static de.tum.cit.aet.artemis.core.config.Constants.PROFILE_CORE;

import java.lang.reflect.Type;
import java.util.Iterator;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.springdoc.core.customizers.GlobalOpenApiCustomizer;
import org.springframework.context.annotation.Lazy;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;
import org.springframework.util.ClassUtils;

import io.swagger.v3.core.converter.AnnotatedType;
import io.swagger.v3.core.converter.ModelConverter;
import io.swagger.v3.core.converter.ModelConverterContext;
import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.media.Schema;

/**
 * Rejects a specification in which two different enums would share one schema.
 * <p>
 * swagger-core names an enum schema after the simple name of the Java type, so the nested {@code Type} enums of two DTOs are both called {@code Type}. springdoc keeps
 * the first one and points both DTOs at it, which gives one of them the wrong values. The finished document no longer shows this, so this class listens as a
 * {@link ModelConverter} while swagger-core describes the types, and fails as a customizer once the document is complete. It cannot fail earlier, because springdoc
 * logs an exception of a converter and carries on without the schema.
 * <p>
 * Two enums with the same values are rejected as well. They would only share a schema until one of them gets a new value.
 * <p>
 * The check sees every enum that swagger-core describes, also one that only entities use and that {@code pruneOpenApiSpec} would remove later. Two such enums with
 * one name stop the generation too, and a {@code @Schema(name = "...")} on one of them solves it.
 */
@Component
@Profile(PROFILE_CORE)
@Lazy
public class EnumSchemaCollisionCustomizer implements ModelConverter, GlobalOpenApiCustomizer {

    /**
     * How Jackson 2, which swagger-core uses and Artemis code must not, writes the type of a field.
     */
    private static final Pattern JACKSON_SIMPLE_TYPE = Pattern.compile("\\[simple type, class ([^<>\\]]+)]");

    /**
     * The enums by the name of their schema. springdoc builds a document on one thread, so documents that are built at the same time stay apart.
     */
    private final ThreadLocal<Map<String, Set<String>>> enumsBySchemaName = ThreadLocal.withInitial(TreeMap::new);

    @Override
    public Schema<?> resolve(AnnotatedType type, ModelConverterContext context, Iterator<ModelConverter> chain) {
        Schema<?> schema = chain.hasNext() ? chain.next().resolve(type, context, chain) : null;
        if (schema != null && schema.get$ref() != null) {
            String schemaName = schema.get$ref().substring(schema.get$ref().lastIndexOf('/') + 1);
            enumClass(type.getType()).ifPresent(enumClass -> enumsBySchemaName.get().computeIfAbsent(schemaName, name -> new TreeSet<>()).add(enumClass.getName()));
        }
        return schema;
    }

    /**
     * Checks the enums described since the last document was complete.
     *
     * @param openApi the complete document, which is not changed
     * @throws IllegalStateException if two enums have the same schema name
     */
    @Override
    public void customise(OpenAPI openApi) {
        Map<String, Set<String>> described = enumsBySchemaName.get();
        enumsBySchemaName.remove();
        described.forEach((schemaName, enums) -> {
            if (enums.size() > 1) {
                throw new IllegalStateException("Different enums would share the OpenAPI schema " + schemaName + ": " + String.join(", ", enums)
                        + ". Give one of them a name of its own with @Schema(name = \"...\") on the enum.");
            }
        });
    }

    /**
     * The class of a type if it is an enum, and nothing for any other type, which can refer to an enum schema through its annotations.
     */
    private static Optional<Class<?>> enumClass(Type type) {
        if (type instanceof Class<?> javaClass) {
            return Optional.<Class<?>>of(javaClass).filter(Class::isEnum);
        }
        Matcher simpleType = JACKSON_SIMPLE_TYPE.matcher(type.getTypeName());
        return simpleType.matches()
                ? Optional.<Class<?>>of(ClassUtils.resolveClassName(simpleType.group(1), EnumSchemaCollisionCustomizer.class.getClassLoader())).filter(Class::isEnum)
                : Optional.empty();
    }
}
