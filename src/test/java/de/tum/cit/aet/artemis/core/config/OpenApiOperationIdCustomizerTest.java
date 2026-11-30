package de.tum.cit.aet.artemis.core.config;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.springdoc.core.customizers.OperationCustomizer;

import de.tum.cit.aet.artemis.OpenAPIConfiguration;
import io.swagger.v3.oas.models.Operation;

class OpenApiOperationIdCustomizerTest {

    private final OperationCustomizer customizer = new OpenAPIConfiguration().apiClassOperationIdCustomizer();

    @Test
    void prefixesTheOperationIdWithTheApiClassOfItsTag() {
        Operation operation = new Operation().operationId("create").addTagsItem("tutorial-group-free-period-resource");

        assertThat(customizer.customize(operation, null).getOperationId()).isEqualTo("TutorialGroupFreePeriod_create");
    }

    @Test
    void takesTheApiClassFromTheWordsOfACustomTag() {
        Operation operation = new Operation().operationId("search").addTagsItem("Global Search Resource");

        assertThat(customizer.customize(operation, null).getOperationId()).isEqualTo("GlobalSearch_search");
    }

    @Test
    void prefixesAnOperationOnlyOnceWhenSeveralHandlersShareIt() {
        // springdoc runs the customizer once for each handler of the same path and HTTP method, on one operation.
        Operation operation = new Operation().operationId("create").addTagsItem("tutorial-group-free-period-resource");
        customizer.customize(operation, null);

        assertThat(customizer.customize(operation, null).getOperationId()).isEqualTo("TutorialGroupFreePeriod_create");
    }

    @Test
    void leavesAnOperationWithoutTagUnchanged() {
        Operation operation = new Operation().operationId("create");

        assertThat(customizer.customize(operation, null).getOperationId()).isEqualTo("create");
    }
}
