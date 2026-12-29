package de.tum.cit.aet.artemis.core.config;

import static de.tum.cit.aet.artemis.core.config.Constants.PROFILE_CORE;

import org.springframework.boot.jackson.autoconfigure.JsonFactoryBuilderCustomizer;
import org.springframework.boot.jackson.autoconfigure.JsonMapperBuilderCustomizer;
import org.springframework.boot.jackson.autoconfigure.XmlMapperBuilderCustomizer;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Profile;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;

import tools.jackson.core.StreamReadConstraints;

@Profile(PROFILE_CORE)
@Configuration
// NOTE: Do NOT add @Lazy to this class. The customizers must be available when Spring Boot's JacksonAutoConfiguration
// creates the JsonMapper.
public class JacksonConfiguration {

    /**
     * Applies {@link ArtemisJacksonDefaults} to the auto-configured {@code JsonMapper}.
     * <p>
     * The order is load-bearing: Spring's own property-driven customizer runs at order 0, and these defaults have to
     * win over it, so this is pinned to the lowest precedence rather than relying on the unordered default.
     *
     * @return the customizer applied to the auto-configured JsonMapper builder
     */
    @Bean
    @Order(Ordered.LOWEST_PRECEDENCE)
    public JsonMapperBuilderCustomizer artemisJacksonDefaultsCustomizer() {
        return ArtemisJacksonDefaults::apply;
    }

    /**
     * Limits the size of JSON request bodies parsed by the auto-configured {@code JsonMapper}.
     * <p>
     * The document limit is deliberately generous while preventing unbounded input from exhausting server resources.
     * Individual strings are limited to 2 Mi characters; the default nesting limit remains unchanged.
     *
     * @return the customizer applied to the auto-configured JsonFactory builder
     */
    @Bean
    public JsonFactoryBuilderCustomizer artemisStreamReadConstraintsCustomizer() {
        return builder -> builder.streamReadConstraints(StreamReadConstraints.builder().maxDocumentLength(20L * 1024 * 1024).maxStringLength(2 * 1024 * 1024).build());
    }

    /**
     * Applies the same defaults to the auto-configured {@code XmlMapper}.
     * <p>
     * Spring Boot builds one as soon as {@code jackson-dataformat-xml} is on the classpath and registers an XML
     * message converter from it, so without this an {@code Accept: application/xml} request would render enums
     * through {@code toString()} while the JSON of the same object renders them through {@code name()}.
     *
     * @return the customizer applied to the auto-configured XmlMapper builder
     */
    @Bean
    @Order(Ordered.LOWEST_PRECEDENCE)
    public XmlMapperBuilderCustomizer artemisXmlJacksonDefaultsCustomizer() {
        return ArtemisJacksonDefaults::apply;
    }
}
