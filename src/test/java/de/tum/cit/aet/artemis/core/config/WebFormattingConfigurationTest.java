package de.tum.cit.aet.artemis.core.config;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;

import java.time.LocalDate;

import org.junit.jupiter.api.Test;
import org.springframework.context.ApplicationContext;
import org.springframework.data.repository.support.DomainClassConverter;
import org.springframework.format.support.DefaultFormattingConversionService;

class WebFormattingConfigurationTest {

    @Test
    void bindsTextVerbatimWithoutResolvingDomainRepositories() {
        var registry = new DefaultFormattingConversionService();
        ApplicationContext application = mock();
        new DomainClassConverter<>(registry).setApplicationContext(application);
        new WebFormattingConfiguration().addFormatters(registry);

        assertThat(registry.convert("  001  ", String.class)).isEqualTo("  001  ");
        assertThat(registry.convert("", String.class)).isEmpty();
        assertThat(registry.convert("123", Long.class)).isEqualTo(123L);
        assertThat(registry.convert("2026-11-29", LocalDate.class)).isEqualTo(LocalDate.of(2026, 11, 29));
        verifyNoInteractions(application);
    }
}
