package de.tum.cit.aet.artemis.core.config;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.Test;

import io.swagger.v3.core.converter.AnnotatedType;
import io.swagger.v3.core.converter.ModelConverters;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.models.OpenAPI;

class EnumSchemaCollisionCustomizerTest {

    /**
     * Without the check, both DTOs refer to one schema {@code Type}, and the client gets the wrong enum for one of them.
     * The two enums have the same values, because a check that compares the values would miss them until one changes.
     */
    @Test
    void rejectsTwoEnumsWithTheSameSimpleName() {
        EnumSchemaCollisionCustomizer customizer = new EnumSchemaCollisionCustomizer();
        ModelConverters converters = new ModelConverters(true);
        converters.addConverter(customizer);

        converters.resolveAsResolvedSchema(new AnnotatedType(FirstDTO.class).resolveAsRef(true));
        converters.resolveAsResolvedSchema(new AnnotatedType(SecondDTO.class).resolveAsRef(true));

        assertThatThrownBy(() -> customizer.customise(new OpenAPI())).isInstanceOf(IllegalStateException.class).hasMessageContaining("schema Type:")
                .hasMessageContaining(FirstDTO.Type.class.getName()).hasMessageContaining(SecondDTO.Type.class.getName());
    }

    /**
     * Two DTOs that use one enum share its schema on purpose. A check that recorded the enum under two names would stop every generation of the specification.
     */
    @Test
    void acceptsOneEnumInTwoDTOs() {
        EnumSchemaCollisionCustomizer customizer = new EnumSchemaCollisionCustomizer();
        ModelConverters converters = new ModelConverters(true);
        converters.addConverter(customizer);

        var first = converters.resolveAsResolvedSchema(new AnnotatedType(ThirdDTO.class).resolveAsRef(true));
        var second = converters.resolveAsResolvedSchema(new AnnotatedType(FourthDTO.class).resolveAsRef(true));

        // both refer to the schema, so the customizer has recorded the enum for each of them
        assertThat(first.referencedSchemas).containsKey("SharedState");
        assertThat(second.referencedSchemas).containsKey("SharedState");
        assertThatCode(() -> customizer.customise(new OpenAPI())).doesNotThrowAnyException();
    }

    private record FirstDTO(Type type) {

        // enumAsRef does for this enum what the generation of the specification switches on for all enums
        @Schema(enumAsRef = true)
        private enum Type {
            OPEN, CLOSED
        }
    }

    private record SecondDTO(Type type) {

        @Schema(enumAsRef = true)
        private enum Type {
            OPEN, CLOSED
        }
    }

    private record ThirdDTO(SharedState state, SharedState previousState) {
    }

    private record FourthDTO(SharedState state) {
    }

    @Schema(enumAsRef = true)
    private enum SharedState {
        OPEN, CLOSED
    }
}
