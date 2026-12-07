package de.tum.cit.aet.artemis.core.config;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.springdoc.core.customizers.OpenApiCustomizer;

import de.tum.cit.aet.artemis.OpenAPIConfiguration;
import io.swagger.v3.oas.models.Components;
import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.Operation;
import io.swagger.v3.oas.models.PathItem;
import io.swagger.v3.oas.models.Paths;
import io.swagger.v3.oas.models.headers.Header;
import io.swagger.v3.oas.models.media.Content;
import io.swagger.v3.oas.models.media.Discriminator;
import io.swagger.v3.oas.models.media.MediaType;
import io.swagger.v3.oas.models.media.ObjectSchema;
import io.swagger.v3.oas.models.media.Schema;
import io.swagger.v3.oas.models.media.StringSchema;
import io.swagger.v3.oas.models.parameters.Parameter;
import io.swagger.v3.oas.models.parameters.RequestBody;
import io.swagger.v3.oas.models.responses.ApiResponse;
import io.swagger.v3.oas.models.responses.ApiResponses;

/**
 * The schema customizer used to rewrite the references of the parts of the document it happened to know: responses, request bodies and schema properties. The names of
 * schemas that a query parameter, a response header or a generic type pointed at were not rewritten, so the reference dangled. These tests build a document in which
 * every part holds a reference and check that none is left behind.
 */
class OpenApiSchemaReferencesTest {

    private static final String SCHEMAS = "#/components/schemas/";

    private final OpenApiCustomizer customizer = new OpenAPIConfiguration().schemaCustomizer();

    private static Schema<?> reference(String schemaName) {
        return new Schema<>().$ref(SCHEMAS + schemaName);
    }

    private static Content contentOf(Schema<?> schema) {
        return new Content().addMediaType("application/json", new MediaType().schema(schema));
    }

    private static Schema<?> objectWith(String propertyName, Schema<?> property) {
        return new ObjectSchema().addProperty(propertyName, property);
    }

    private static OpenAPI documentWith(Map<String, Schema> schemas, PathItem pathItem) {
        return new OpenAPI().components(new Components().schemas(schemas)).paths(new Paths().addPathItem("/api/test", pathItem));
    }

    @Test
    void referencesOfEveryPartOfTheDocumentFollowTheRenamedSchemas() {
        Map<String, Schema> schemas = new LinkedHashMap<>();
        schemas.put("PostContextFilterDTO", objectWith("query", new StringSchema()));
        schemas.put("PagedSearchDTO", objectWith("page", new StringSchema()));
        schemas.put("ContentParameterDTO", new ObjectSchema());
        schemas.put("RequestDTO", new ObjectSchema());
        schemas.put("ResponseDTO", new ObjectSchema());
        schemas.put("ElementDTO", new ObjectSchema());
        schemas.put("ValueDTO", new ObjectSchema());
        schemas.put("MemberDTO", new ObjectSchema());
        schemas.put("NegatedDTO", new ObjectSchema());
        schemas.put("PathLevelDTO", new ObjectSchema());
        schemas.put("ParentDTO",
                new ObjectSchema().addProperty("elements", new Schema<>().type("array").items(reference("ElementDTO")))
                        .addProperty("values", new ObjectSchema().additionalProperties(reference("ValueDTO"))).addProperty("not", new Schema<>().not(reference("NegatedDTO")))
                        .addProperty("one", new Schema<>().oneOf(List.of(reference("MemberDTO"))))
                        .discriminator(new Discriminator().propertyName("type").mapping(Map.of("member", SCHEMAS + "MemberDTO"))));

        Operation operation = new Operation().addParametersItem(new Parameter().name("filter").in("query").schema(reference("PostContextFilterDTO")))
                .addParametersItem(new Parameter().name("content").in("query").content(contentOf(reference("ContentParameterDTO"))))
                .requestBody(new RequestBody().content(contentOf(reference("RequestDTO")))).responses(new ApiResponses().addApiResponse("200",
                        new ApiResponse().content(contentOf(reference("ResponseDTO"))).addHeaderObject("X-Page", new Header().schema(reference("PagedSearchDTO")))));
        PathItem pathItem = new PathItem().get(operation).addParametersItem(new Parameter().name("shared").in("query").schema(reference("PathLevelDTO")));
        OpenAPI openApi = documentWith(schemas, pathItem);

        customizer.customise(openApi);

        assertThat(openApi.getComponents().getSchemas()).containsOnlyKeys("PostContextFilter", "PagedSearch", "ContentParameter", "Request", "Response", "Element", "Value",
                "Member", "Negated", "PathLevel", "Parent");
        assertThat(OpenApiSchemaReferences.unresolvedReferences(openApi)).isEmpty();
        assertThat(operation.getParameters().getFirst().getSchema().get$ref()).isEqualTo(SCHEMAS + "PostContextFilter");
        assertThat(operation.getParameters().get(1).getContent().get("application/json").getSchema().get$ref()).isEqualTo(SCHEMAS + "ContentParameter");
        assertThat(pathItem.getParameters().getFirst().getSchema().get$ref()).isEqualTo(SCHEMAS + "PathLevel");
        assertThat(operation.getResponses().get("200").getHeaders().get("X-Page").getSchema().get$ref()).isEqualTo(SCHEMAS + "PagedSearch");
        assertThat(operation.getRequestBody().getContent().get("application/json").getSchema().get$ref()).isEqualTo(SCHEMAS + "Request");
        assertThat(operation.getResponses().get("200").getContent().get("application/json").getSchema().get$ref()).isEqualTo(SCHEMAS + "Response");
        Schema<?> parent = openApi.getComponents().getSchemas().get("Parent");
        assertThat(parent.getDiscriminator().getMapping()).containsEntry("member", SCHEMAS + "Member");
        Map<String, Schema> parentProperties = parent.getProperties();
        assertThat(parentProperties.get("elements").getItems().get$ref()).isEqualTo(SCHEMAS + "Element");
        assertThat(((Schema<?>) parentProperties.get("values").getAdditionalProperties()).get$ref()).isEqualTo(SCHEMAS + "Value");
        assertThat(parentProperties.get("not").getNot().get$ref()).isEqualTo(SCHEMAS + "Negated");
        List<Schema> oneOf = parentProperties.get("one").getOneOf();
        assertThat(oneOf).hasSize(1);
        assertThat(oneOf.getFirst().get$ref()).isEqualTo(SCHEMAS + "Member");
    }

    @Test
    void genericTypeWithTheSuffixInTheMiddleOfItsNameIsKept() {
        Map<String, Schema> schemas = new LinkedHashMap<>();
        schemas.put("SearchTermPageableSearchDTOString", new ObjectSchema());
        schemas.put("SearchResultPageDTOSimpleLectureDTO", new ObjectSchema());
        schemas.put("SimpleLectureDTO", new ObjectSchema());
        Operation operation = new Operation().addParametersItem(new Parameter().name("search").in("query").schema(reference("SearchTermPageableSearchDTOString")))
                .responses(new ApiResponses().addApiResponse("200", new ApiResponse().content(contentOf(reference("SearchResultPageDTOSimpleLectureDTO")))));
        OpenAPI openApi = documentWith(schemas, new PathItem().get(operation));

        customizer.customise(openApi);

        assertThat(openApi.getComponents().getSchemas()).containsOnlyKeys("SearchTermPageableSearchDTOString", "SearchResultPageDTOSimpleLecture", "SimpleLecture");
        assertThat(operation.getParameters().getFirst().getSchema().get$ref()).isEqualTo(SCHEMAS + "SearchTermPageableSearchDTOString");
        assertThat(operation.getResponses().get("200").getContent().get("application/json").getSchema().get$ref()).isEqualTo(SCHEMAS + "SearchResultPageDTOSimpleLecture");
        assertThat(OpenApiSchemaReferences.unresolvedReferences(openApi)).isEmpty();
    }

    @Test
    void twoSchemasWithTheSameNameInTheSpecificationAreRejected() {
        assertThatThrownBy(() -> OpenApiSchemaReferences.specificationNames(Map.of("FooDTOBar", new ObjectSchema(), "FooDTOBarDTO", new ObjectSchema())))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("FooDTOBar").hasMessageContaining("FooDTOBarDTO");
    }

    @Test
    void referenceToADroppedSchemaIsReportedWithItsLocation() {
        Map<String, Schema> schemas = new LinkedHashMap<>();
        schemas.put("FileSubmission", new ObjectSchema());
        schemas.put("HolderDTO", objectWith("submission", reference("FileSubmission")));
        Operation operation = new Operation().responses(new ApiResponses().addApiResponse("200", new ApiResponse().content(contentOf(reference("FileSubmission")))));
        OpenAPI openApi = documentWith(schemas, new PathItem().get(operation));

        customizer.customise(openApi);

        assertThat(openApi.getComponents().getSchemas()).containsOnlyKeys("Holder");
        assertThat(OpenApiSchemaReferences.unresolvedReferences(openApi)).containsOnlyKeys("FileSubmission");
        assertThat(OpenApiSchemaReferences.unresolvedReferences(openApi).get("FileSubmission")).containsExactlyInAnyOrder("components.schemas.Holder.properties.submission",
                "paths./api/test.get.responses.200.content.application/json");
    }

    @Test
    void referenceNamedWithoutTheSuffixByAnotherCustomizerIsLeftAlone() {
        Map<String, Schema> schemas = new LinkedHashMap<>();
        schemas.put("ComplaintDTO", new ObjectSchema());
        Operation operation = new Operation().addParametersItem(new Parameter().name("complaint").in("query").schema(reference("Complaint")));
        OpenAPI openApi = documentWith(schemas, new PathItem().get(operation));

        customizer.customise(openApi);

        assertThat(operation.getParameters().getFirst().getSchema().get$ref()).isEqualTo(SCHEMAS + "Complaint");
        assertThat(OpenApiSchemaReferences.unresolvedReferences(openApi)).isEmpty();
    }

    @Test
    void documentWithoutComponentsPathsOrContentIsTolerated() {
        OpenAPI withoutAnything = new OpenAPI();
        customizer.customise(withoutAnything);
        assertThat(OpenApiSchemaReferences.unresolvedReferences(withoutAnything)).isEmpty();

        Operation operation = new Operation().requestBody(new RequestBody()).responses(new ApiResponses().addApiResponse("204", new ApiResponse()));
        OpenAPI withEmptyParts = new OpenAPI().paths(new Paths().addPathItem("/api/empty", new PathItem().post(operation)));
        customizer.customise(withEmptyParts);
        assertThat(OpenApiSchemaReferences.unresolvedReferences(withEmptyParts)).isEmpty();
    }

    @Test
    void schemaThatReferencesItselfIsVisitedOnce() {
        Schema<?> node = new ObjectSchema();
        node.addProperty("children", new Schema<>().type("array").items(reference("NodeDTO")));
        node.addProperty("self", node);
        Map<String, Schema> schemas = new LinkedHashMap<>();
        schemas.put("NodeDTO", node);

        OpenAPI openApi = new OpenAPI().components(new Components().schemas(schemas));
        customizer.customise(openApi);

        assertThat(openApi.getComponents().getSchemas()).containsOnlyKeys("Node");
        assertThat(OpenApiSchemaReferences.unresolvedReferences(openApi)).isEmpty();
    }
}
