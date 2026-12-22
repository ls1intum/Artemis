package de.tum.cit.aet.artemis.core.config;

import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;
import java.util.regex.Pattern;

import io.swagger.v3.oas.models.Components;
import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.Operation;
import io.swagger.v3.oas.models.PathItem;
import io.swagger.v3.oas.models.callbacks.Callback;
import io.swagger.v3.oas.models.headers.Header;
import io.swagger.v3.oas.models.media.Content;
import io.swagger.v3.oas.models.media.Schema;
import io.swagger.v3.oas.models.parameters.Parameter;
import io.swagger.v3.oas.models.parameters.RequestBody;
import io.swagger.v3.oas.models.responses.ApiResponse;

/**
 * Decides which component schemas of the OpenAPI specification are kept and under which name, and keeps every {@code $ref} pointing at
 * them consistent.
 * <p>
 * The specification only contains DTOs and the enums they use, so the schemas are filtered. Filtering and renaming used to be spread over several
 * methods that each rewrote the references of one part of the document (responses, request bodies, schema properties). Whatever a
 * method did not visit kept the old name and pointed at a schema that no longer existed: query parameters, response headers, generic
 * types. Here there is one mapping from the name springdoc gave a schema to the name it has in the specification, and one walk that
 * visits every schema of the document, so a reference cannot be forgotten.
 * <p>
 * The mapping:
 * <ul>
 * <li>{@code FooDTO} is kept as {@code Foo}.</li>
 * <li>A generic type has the name of its type arguments appended, so {@code SearchTermPageableSearchDTO<String>} is called
 * {@code SearchTermPageableSearchDTOString}. It contains a DTO, but does not end with the suffix, and is kept under that name. A generic
 * type that ends with a DTO, {@code SearchResultPageDTO<SimpleLectureDTO>}, is stripped like any other name.</li>
 * <li>An enum is kept under its own name. The specification is generated with {@code enums-as-ref}, so a DTO refers to an enum it uses instead of
 * repeating its values, and the client gets one type per enum.</li>
 * <li>Every other schema (entities, view models, helper types) is dropped. A type that a DTO needs in the specification is renamed to end with
 * {@code DTO}. A reference to a dropped schema is reported by {@link #unresolvedReferences}.</li>
 * </ul>
 */
public final class OpenApiSchemaReferences {

    /**
     * The prefix of a reference to a component schema.
     */
    public static final String SCHEMA_REFERENCE_PREFIX = "#/components/schemas/";

    private static final String DTO_SUFFIX = "DTO";

    /**
     * A DTO inside a generated generic name: the suffix is followed by the name of a type argument, which starts with a capital letter or digit.
     */
    private static final Pattern DTO_FOLLOWED_BY_TYPE_ARGUMENT = Pattern.compile(".*DTO[A-Z0-9].*");

    private OpenApiSchemaReferences() {
        // utility class
    }

    /**
     * Gives the name a DTO schema has in the specification, or nothing if the name is not that of a DTO.
     *
     * @param springdocName the name springdoc gave the schema
     * @return the name in the specification, empty if the schema is not a DTO
     */
    public static Optional<String> specificationName(String springdocName) {
        if (springdocName.endsWith(DTO_SUFFIX)) {
            return Optional.of(springdocName.substring(0, springdocName.length() - DTO_SUFFIX.length()));
        }
        if (DTO_FOLLOWED_BY_TYPE_ARGUMENT.matcher(springdocName).matches()) {
            return Optional.of(springdocName);
        }
        return Optional.empty();
    }

    /**
     * Maps every schema that is part of the specification from its springdoc name to its name in the specification.
     *
     * @param schemas the schemas by the name springdoc gave them
     * @return the old and new names of the schemas that are kept, in the order of the given schemas
     * @throws IllegalStateException if two schemas would end up with the same name, which would silently replace one of them
     */
    public static Map<String, String> specificationNames(Map<String, Schema> schemas) {
        Map<String, String> specificationNames = new LinkedHashMap<>();
        Map<String, String> springdocNameOfSpecificationName = new LinkedHashMap<>();
        schemas.forEach((springdocName, schema) -> {
            Optional<String> specificationName = specificationName(springdocName).or(() -> isEnumSchema(schema) ? Optional.of(springdocName) : Optional.empty());
            if (specificationName.isEmpty()) {
                return;
            }
            String previous = springdocNameOfSpecificationName.put(specificationName.get(), springdocName);
            if (previous != null) {
                throw new IllegalStateException("The OpenAPI schemas " + previous + " and " + springdocName + " would both be called " + specificationName.get());
            }
            specificationNames.put(springdocName, specificationName.get());
        });
        return specificationNames;
    }

    private static boolean isEnumSchema(Schema<?> schema) {
        return schema.getEnum() != null && !schema.getEnum().isEmpty() && schema.getProperties() == null;
    }

    /**
     * Points every reference of the document at the new name of the schema it refers to. References to schemas that are not in the mapping are left as
     * they are: they either already use the name in the specification, or the schema is dropped and the reference is reported by {@link #unresolvedReferences}.
     *
     * @param openApi            the document to change
     * @param specificationNames the old and new names of the schemas, see {@link #specificationNames}
     */
    public static void renameReferences(OpenAPI openApi, Map<String, String> specificationNames) {
        visitSchemas(openApi, (location, schema) -> {
            String referencedName = schemaName(schema.get$ref());
            if (referencedName != null && specificationNames.containsKey(referencedName)) {
                schema.set$ref(SCHEMA_REFERENCE_PREFIX + specificationNames.get(referencedName));
            }
            if (schema.getDiscriminator() != null && schema.getDiscriminator().getMapping() != null) {
                // a new map instead of replaceAll: the mapping of a document that was built by hand may be immutable
                Map<String, String> renamedMapping = new LinkedHashMap<>();
                schema.getDiscriminator().getMapping().forEach((key, target) -> {
                    String mappedName = schemaName(target);
                    renamedMapping.put(key,
                            mappedName != null && specificationNames.containsKey(mappedName) ? SCHEMA_REFERENCE_PREFIX + specificationNames.get(mappedName) : target);
                });
                schema.getDiscriminator().setMapping(renamedMapping);
            }
        });
    }

    /**
     * Finds the references of the document that point at a schema that is not in its components.
     *
     * @param openApi the document to check
     * @return the names of the missing schemas, each with the places that refer to it
     */
    public static Map<String, Set<String>> unresolvedReferences(OpenAPI openApi) {
        Set<String> existingSchemas = openApi.getComponents() != null && openApi.getComponents().getSchemas() != null ? openApi.getComponents().getSchemas().keySet() : Set.of();
        Map<String, Set<String>> unresolved = new TreeMap<>();
        visitSchemas(openApi, (location, schema) -> {
            addIfMissing(unresolved, existingSchemas, schemaName(schema.get$ref()), location);
            if (schema.getDiscriminator() != null && schema.getDiscriminator().getMapping() != null) {
                schema.getDiscriminator().getMapping().values().forEach(target -> addIfMissing(unresolved, existingSchemas, schemaName(target), location + ".discriminator"));
            }
        });
        return unresolved;
    }

    private static void addIfMissing(Map<String, Set<String>> unresolved, Set<String> existingSchemas, String referencedName, String location) {
        if (referencedName != null && !existingSchemas.contains(referencedName)) {
            unresolved.computeIfAbsent(referencedName, name -> new LinkedHashSet<>()).add(location);
        }
    }

    private static String schemaName(String reference) {
        return reference != null && reference.startsWith(SCHEMA_REFERENCE_PREFIX) ? reference.substring(SCHEMA_REFERENCE_PREFIX.length()) : null;
    }

    /**
     * Receives every schema of a document together with a description of where it is.
     */
    @FunctionalInterface
    private interface SchemaVisitor {

        void visit(String location, Schema<?> schema);
    }

    /**
     * Visits every schema of the document, whichever part of it holds the schema: component schemas, parameters, headers, request bodies, responses and callbacks,
     * on the path items and on the operations. A part that is missing from the document is skipped.
     */
    private static void visitSchemas(OpenAPI openApi, SchemaVisitor visitor) {
        Walk walk = new Walk(visitor);
        Components components = openApi.getComponents();
        if (components != null) {
            walk.schemas("components.schemas", components.getSchemas());
            walk.parameters("components.parameters", components.getParameters() == null ? null : List.copyOf(components.getParameters().values()));
            walk.headers("components.headers", components.getHeaders());
            walk.requestBodies("components.requestBodies", components.getRequestBodies());
            walk.responses("components.responses", components.getResponses());
            walk.callbacks("components.callbacks", components.getCallbacks());
            walk.pathItems("components.pathItems", components.getPathItems());
        }
        walk.pathItems("paths", openApi.getPaths());
    }

    /**
     * The walk over a document. It remembers the schemas it has visited, so that a schema reachable twice, or from itself, is visited once.
     */
    private static final class Walk {

        private final SchemaVisitor visitor;

        private final Set<Schema<?>> visited = Collections.newSetFromMap(new IdentityHashMap<>());

        private Walk(SchemaVisitor visitor) {
            this.visitor = visitor;
        }

        private void pathItems(String location, Map<String, PathItem> pathItems) {
            if (pathItems == null) {
                return;
            }
            pathItems.forEach((path, pathItem) -> pathItem(location + "." + path, pathItem));
        }

        private void pathItem(String location, PathItem pathItem) {
            if (pathItem == null) {
                return;
            }
            parameters(location + ".parameters", pathItem.getParameters());
            pathItem.readOperationsMap().forEach((method, operation) -> operation(location + "." + method.name().toLowerCase(Locale.ROOT), operation));
        }

        private void operation(String location, Operation operation) {
            parameters(location + ".parameters", operation.getParameters());
            requestBody(location + ".requestBody", operation.getRequestBody());
            responses(location + ".responses", operation.getResponses());
            callbacks(location + ".callbacks", operation.getCallbacks());
        }

        private void parameters(String location, List<Parameter> parameters) {
            if (parameters == null) {
                return;
            }
            for (Parameter parameter : parameters) {
                if (parameter != null) {
                    String parameterLocation = location + "[" + parameter.getName() + "]";
                    schema(parameterLocation + ".schema", parameter.getSchema());
                    content(parameterLocation + ".content", parameter.getContent());
                }
            }
        }

        private void headers(String location, Map<String, Header> headers) {
            if (headers == null) {
                return;
            }
            headers.forEach((name, header) -> {
                if (header != null) {
                    schema(location + "." + name + ".schema", header.getSchema());
                    content(location + "." + name + ".content", header.getContent());
                }
            });
        }

        private void requestBodies(String location, Map<String, RequestBody> requestBodies) {
            if (requestBodies != null) {
                requestBodies.forEach((name, requestBody) -> requestBody(location + "." + name, requestBody));
            }
        }

        private void requestBody(String location, RequestBody requestBody) {
            if (requestBody != null) {
                content(location + ".content", requestBody.getContent());
            }
        }

        private void responses(String location, Map<String, ApiResponse> responses) {
            if (responses == null) {
                return;
            }
            responses.forEach((code, response) -> {
                if (response != null) {
                    content(location + "." + code + ".content", response.getContent());
                    headers(location + "." + code + ".headers", response.getHeaders());
                }
            });
        }

        private void callbacks(String location, Map<String, Callback> callbacks) {
            if (callbacks != null) {
                callbacks.forEach((name, callback) -> pathItems(location + "." + name, callback));
            }
        }

        private void content(String location, Content content) {
            if (content != null) {
                content.forEach((mediaType, media) -> {
                    if (media != null) {
                        schema(location + "." + mediaType, media.getSchema());
                    }
                });
            }
        }

        private void schemas(String location, Map<String, Schema> schemas) {
            if (schemas != null) {
                schemas.forEach((name, schema) -> schema(location + "." + name, schema));
            }
        }

        private void schemaList(String location, List<Schema> schemas) {
            if (schemas != null) {
                for (int index = 0; index < schemas.size(); index++) {
                    schema(location + "[" + index + "]", schemas.get(index));
                }
            }
        }

        private void schema(String location, Schema<?> schema) {
            if (schema == null || !visited.add(schema)) {
                return;
            }
            visitor.visit(location, schema);
            schema(location + ".items", schema.getItems());
            if (schema.getAdditionalProperties() instanceof Schema<?> additionalProperties) {
                schema(location + ".additionalProperties", additionalProperties);
            }
            schemas(location + ".properties", schema.getProperties());
            schemas(location + ".patternProperties", schema.getPatternProperties());
            schemas(location + ".dependentSchemas", schema.getDependentSchemas());
            schemaList(location + ".allOf", schema.getAllOf());
            schemaList(location + ".anyOf", schema.getAnyOf());
            schemaList(location + ".oneOf", schema.getOneOf());
            schemaList(location + ".prefixItems", schema.getPrefixItems());
            schema(location + ".not", schema.getNot());
            schema(location + ".if", schema.getIf());
            schema(location + ".then", schema.getThen());
            schema(location + ".else", schema.getElse());
            schema(location + ".contains", schema.getContains());
            schema(location + ".propertyNames", schema.getPropertyNames());
            schema(location + ".contentSchema", schema.getContentSchema());
            schema(location + ".unevaluatedProperties", schema.getUnevaluatedProperties());
            schema(location + ".unevaluatedItems", schema.getUnevaluatedItems());
            schema(location + ".additionalItems", schema.getAdditionalItems());
        }
    }
}
