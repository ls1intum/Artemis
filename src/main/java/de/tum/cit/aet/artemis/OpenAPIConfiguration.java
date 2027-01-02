package de.tum.cit.aet.artemis;

import static de.tum.cit.aet.artemis.core.config.Constants.PROFILE_CORE;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springdoc.core.customizers.OpenApiCustomizer;
import org.springdoc.core.customizers.OperationCustomizer;
import org.springdoc.core.models.GroupedOpenApi;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Lazy;
import org.springframework.context.annotation.Profile;

import de.tum.cit.aet.artemis.core.config.OpenApiSchemaReferences;
import de.tum.cit.aet.artemis.core.config.openapi.NullableSuccessBody;
import de.tum.cit.aet.artemis.core.config.openapi.NullableSuccessBodyCustomizer;
import de.tum.cit.aet.artemis.core.config.openapi.QueryMethodCustomizer;
import de.tum.cit.aet.artemis.core.security.allowedScopes.AllowedScopes;
import de.tum.cit.aet.artemis.notification.config.CourseNotificationOpenApiSchema;
import io.swagger.v3.oas.models.Components;
import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.Operation;
import io.swagger.v3.oas.models.Paths;
import io.swagger.v3.oas.models.info.Contact;
import io.swagger.v3.oas.models.info.Info;
import io.swagger.v3.oas.models.media.MediaType;
import io.swagger.v3.oas.models.media.Schema;
import io.swagger.v3.oas.models.media.StringSchema;
import io.swagger.v3.oas.models.responses.ApiResponse;
import io.swagger.v3.oas.models.responses.ApiResponses;
import io.swagger.v3.oas.models.security.SecurityRequirement;
import io.swagger.v3.oas.models.security.SecurityScheme;
import io.swagger.v3.oas.models.servers.Server;

/**
 * Configuration class for OpenAPI Spec customization.
 * <p>
 * This class customizes the OpenAPI schema to:
 * - Remove "DTO" suffixes from schema names and from every reference to them.
 * - Adjust response schemas to use a binary format for CSV responses.
 * - Name each operation after its API class and handler method, so operation ids never clash across controllers.
 * - Set application metadata such as title, version, and contact information.
 */
@Configuration
@Profile(PROFILE_CORE)
@Lazy
public class OpenAPIConfiguration {

    private static final Logger log = LoggerFactory.getLogger(OpenAPIConfiguration.class);

    private static final String OK_STATUS_CODE = "200";

    private static final int RESOURCE_NUMBER_OF_CHARACTERS = 9;

    private static final Pattern WORD = Pattern.compile("[A-Za-z0-9]+");

    private static final String AGENT_API_GROUP = "agent";

    private static final String AGENT_SECURITY_SCHEME = "agentToken";

    private static final String AGENT_API_VERSION = "1";

    private static final String AGENT_API_DESCRIPTION = """
            The part of the Artemis REST API that an agent token can call. Create a token in User Settings under Agent Access \
            and send it as `Authorization: Bearer art_pat_...`. A token acts as its owner, with at most the owner's role in each course, \
            and only on operations whose scopes it holds. Exercises and lecture units created through this API get a release date in \
            the future, which publishes them on its own, so a person must review them before it. Announcements, lectures and competencies \
            are visible to students at once.""";

    @Value("${artemis.version}")
    private String version;

    /**
     * Creates an {@link OpenApiCustomizer} that applies a series of schema and tag name transformations
     * to the generated OpenAPI definition for the Artemis Application Server API.
     *
     * <p>
     * The customizer will:
     * </p>
     * <ul>
     * <li>Set the API title, version, and contact information on the OpenAPI {@link Info} object.</li>
     * <li>Register the course notification payloads and compose the discriminated notification envelopes, see
     * {@link CourseNotificationOpenApiSchema}. This runs first, so the composed schemas are renamed like every other DTO.</li>
     * <li>Keep the component schemas that are DTOs and strip the “DTO” suffix from their names, and keep enum schemas under their own name,
     * see {@link OpenApiSchemaReferences}. Every {@code $ref} of the document, wherever it is, follows the new name.</li>
     * <li>Remove any resource-name suffix from operation tags.</li>
     * <li>Log the references that point at a schema that is not in the document, because their schema is neither a DTO nor an enum. The generation of the
     * specification fails on such a reference inside a schema or a parameter, see {@code pruneOpenApiSpec}.</li>
     * </ul>
     *
     * @return an {@link OpenApiCustomizer} that will apply the above transformations
     */
    @Bean
    public OpenApiCustomizer schemaCustomizer() {
        return openApi -> {
            Components components = openApi.getComponents();
            openApi.info(new Info().title("Artemis Application Server API").version(version).contact(new Contact().email("krusche@tum.de").name("Stephan Krusche")));

            if (components != null && components.getSchemas() != null) {
                CourseNotificationOpenApiSchema.registerPayloads(components);
                CourseNotificationOpenApiSchema.composeEnvelopes(components);
                Map<String, String> specificationNames = OpenApiSchemaReferences.specificationNames(components.getSchemas());
                OpenApiSchemaReferences.renameReferences(openApi, specificationNames);
                components.setSchemas(keepRenamedSchemas(components.getSchemas(), specificationNames));
            }
            else {
                log.warn("Components or Schemas are null in OpenAPI configuration.");
            }
            logUnresolvedReferences(openApi);

            Paths paths = openApi.getPaths();
            if (paths == null) {
                log.warn("Paths are null in OpenAPI configuration.");
                return;
            }
            paths.forEach((path, pathItem) -> pathItem.readOperations().forEach(OpenAPIConfiguration::removeResourceSuffixFromTags));
        };
    }

    /**
     * Names every operation of the application specification {@code <ApiClass>_<handlerMethod>}, for example {@code TutorialGroupFreePeriod_create}.
     * <p>
     * The generated client has one class per tag and drops the prefix again ({@code removeOperationIdPrefix} in {@code gradle/openapi.gradle}), so
     * the method is {@code create} in {@code TutorialGroupFreePeriodApi}. springdoc needs operation ids that are unique in the whole specification,
     * and appends _1 to a repeated one; the prefix makes the id unique as soon as the handler name is unique in its API class. Handlers of
     * different controllers can therefore share a name. The prefix comes from the tag that {@link #schemaCustomizer()} leaves on the operation,
     * because the tag decides the class. springdoc runs this customizer a second time on an operation that two handlers share (same path and
     * HTTP method), so an id that already has its prefix stays as it is.
     *
     * @return an {@link OperationCustomizer} that prefixes the operation id of every operation with its API class
     */
    @Bean
    public OperationCustomizer apiClassOperationIdCustomizer() {
        return (operation, handlerMethod) -> {
            // schemaCustomizer drops a tag too short to have the resource suffix, and the operation goes to the default client class.
            if (operation.getTags() != null && !operation.getTags().isEmpty() && operation.getTags().getFirst().length() > RESOURCE_NUMBER_OF_CHARACTERS) {
                String prefix = apiClassName(operation.getTags().getFirst()) + "_";
                if (!operation.getOperationId().startsWith(prefix)) {
                    operation.setOperationId(prefix + operation.getOperationId());
                }
            }
            return operation;
        };
    }

    /**
     * The name the client generator gives the class of a tag, without its Api suffix, and so the prefix of the tag's operation ids:
     * tutorial-group-free-period-resource becomes TutorialGroupFreePeriod. OpenApiOperationIdArchitectureTest compares controllers by it.
     *
     * @param tag the tag springdoc gives an operation, still with its resource suffix
     * @return the API class name
     */
    public static String apiClassName(String tag) {
        return WORD.matcher(withoutResourceSuffix(tag)).results().map(word -> Character.toUpperCase(word.group().charAt(0)) + word.group().substring(1))
                .collect(Collectors.joining());
    }

    private static Map<String, Schema> keepRenamedSchemas(Map<String, Schema> schemas, Map<String, String> specificationNames) {
        Map<String, Schema> keptSchemas = new LinkedHashMap<>();
        schemas.forEach((springdocName, schema) -> {
            String specificationName = specificationNames.get(springdocName);
            if (specificationName != null) {
                schema.setName(specificationName);
                keptSchemas.put(specificationName, schema);
            }
        });
        return keptSchemas;
    }

    private static void logUnresolvedReferences(OpenAPI openApi) {
        OpenApiSchemaReferences.unresolvedReferences(openApi)
                .forEach((schemaName, locations) -> log.warn(
                        "The OpenAPI schema {} is referenced at {} place(s) but is not part of the specification, because it is neither a DTO nor an enum. First reference: {}",
                        schemaName, locations.size(), locations.iterator().next()));
    }

    private static void removeResourceSuffixFromTags(Operation operation) {
        if (operation.getTags() != null) {
            operation.setTags(operation.getTags().stream().filter(tag -> {
                if (tag.length() > RESOURCE_NUMBER_OF_CHARACTERS) {
                    return true;
                }
                else {
                    log.warn("Tag '{}' is shorter than expected and cannot be trimmed.", tag);
                    return false;
                }
            }).map(OpenAPIConfiguration::withoutResourceSuffix).toList());
        }
    }

    private static String withoutResourceSuffix(String tag) {
        return tag.substring(0, tag.length() - RESOURCE_NUMBER_OF_CHARACTERS);
    }

    /**
     * Documents the {@code 200} response of every handler annotated with {@link NullableSuccessBody} as possibly empty, so the generated client types it as
     * {@code T | null}.
     *
     * @return the {@link OperationCustomizer} that applies {@link NullableSuccessBody}
     */
    @Bean
    public OperationCustomizer nullableSuccessBodyCustomizer() {
        return new NullableSuccessBodyCustomizer();
    }

    /**
     * Documents the handlers of the HTTP method {@code QUERY}, which springdoc leaves out.
     *
     * @return the customizer that documents them as {@code post} with an extension
     */
    @Bean
    public QueryMethodCustomizer queryMethodCustomizer() {
        return new QueryMethodCustomizer();
    }

    /**
     * Registers the agent API, a second specification that lists only the endpoints an agent token can call, that is those
     * annotated with {@link AllowedScopes}. It exists only while the specifications are generated, so a running server does not
     * serve it. It is deliberately not limited to the packages of the application specification, which feeds the generated client.
     *
     * @return the group for the agent API
     */
    @Bean
    @ConditionalOnProperty(name = "artemis.openapi-docs-generation", havingValue = "true")
    public GroupedOpenApi agentApi() {
        return GroupedOpenApi.builder().group(AGENT_API_GROUP).packagesToScan("de.tum.cit.aet.artemis")
                .addOpenApiMethodFilter(method -> method.isAnnotationPresent(AllowedScopes.class)).addOpenApiCustomizer(agentApiCustomizer()).build();
    }

    /**
     * Describes the agent API for the people and programs that read it: how to authenticate, what the scopes mean, which errors
     * every operation can return. It is applied only to the agent group, never to the application specification.
     */
    private OpenApiCustomizer agentApiCustomizer() {
        return openApi -> {
            // The version of this contract, not of Artemis: it would otherwise fall behind with every release, because the file is
            // published rather than bumped with the application version. Which operations exist depends on the instance's version.
            openApi.info(new Info().title("Artemis API for coding agents").version(AGENT_API_VERSION).description(AGENT_API_DESCRIPTION));
            openApi.servers(List.of(new Server().url("https://artemis.example.org").description("Replace with the address of your Artemis instance.")));
            if (openApi.getComponents() == null) {
                openApi.components(new Components());
            }
            openApi.getComponents().addSecuritySchemes(AGENT_SECURITY_SCHEME,
                    new SecurityScheme().type(SecurityScheme.Type.HTTP).scheme("bearer").description("An agent token, which starts with art_pat_."));
            openApi.addSecurityItem(new SecurityRequirement().addList(AGENT_SECURITY_SCHEME));
            openApi.getPaths().values().forEach(pathItem -> pathItem.readOperations().forEach(operation -> {
                ApiResponses responses = operation.getResponses();
                responses.putIfAbsent("400", new ApiResponse()
                        .description("The request is invalid. The body is an RFC 7807 problem document with a message and, for validation errors, a list of fieldErrors."));
                responses.putIfAbsent("401", new ApiResponse().description("The token is missing, unknown, expired or revoked, or its owner is an administrator."));
                responses.putIfAbsent("403", new ApiResponse().description("The token lacks a scope this operation needs, or its owner lacks the required role in the course."));
                responses.putIfAbsent("404", new ApiResponse().description("The course or object does not exist, or is not visible to the token's owner."));
            }));
        };
    }

    /**
     * Registers an OpenApiCustomizer that adjusts the schema for all CSV endpoints
     * in the generated OpenAPI specification.
     *
     * <p>
     * <strong>Default behavior:</strong> SpringDoc will document a response
     * producing "text/csv" as a plain string schema (i.e. {@code type="string"}
     * with no specific {@code format}). Client generators typically interpret
     * this as regular text, which may not trigger file-download behavior.
     * </p>
     *
     * <p>
     * <strong>Why this customizer is needed:</strong> By setting
     * {@code format="binary"} on the schema, we signal to OpenAPI tools and
     * generated clients that the CSV payload should be handled as a downloadable
     * binary stream (e.g. saving to file), rather than as inline text.
     * </p>
     *
     * @return an {@link OpenApiCustomizer} bean that finds every operation’s
     *         200 response with media type "text/csv" and replaces its schema
     *         with a binary string schema ({@code type="string"},
     *         {@code format="binary"}).
     */
    @Bean
    public OpenApiCustomizer binaryFormatCustomizer() {
        return openApi -> openApi.getPaths().values().forEach(pathItem -> pathItem.readOperations().forEach(op -> {
            ApiResponses responses = op.getResponses();
            ApiResponse okResponse = responses.get(OK_STATUS_CODE);
            if (okResponse == null) {
                return;
            }
            if (okResponse.getContent() == null) {
                return;
            }
            MediaType media = okResponse.getContent().get("text/csv");
            if (media == null) {
                return;
            }
            // replace schema with a binary string so clients treat CSV as a file download
            media.setSchema(new StringSchema().type("string").format("binary"));
        }));
    }

}
