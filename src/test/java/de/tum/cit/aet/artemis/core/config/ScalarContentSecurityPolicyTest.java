package de.tum.cit.aet.artemis.core.config;

import static de.tum.cit.aet.artemis.core.config.Constants.PROFILE_CORE;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.Base64;
import java.util.List;

import org.apache.commons.codec.digest.DigestUtils;
import org.jsoup.Jsoup;
import org.jsoup.nodes.Element;
import org.junit.jupiter.api.Test;
import org.springdoc.core.configuration.SpringDocConfiguration;
import org.springdoc.core.properties.SpringDocConfigProperties;
import org.springdoc.webmvc.core.configuration.SpringDocWebMvcConfiguration;
import org.springdoc.webmvc.scalar.ScalarConfiguration;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.autoconfigure.context.PropertyPlaceholderAutoConfiguration;
import org.springframework.boot.env.YamlPropertySourceLoader;
import org.springframework.boot.test.context.runner.WebApplicationContextRunner;
import org.springframework.boot.webmvc.autoconfigure.DispatcherServletAutoConfiguration;
import org.springframework.boot.webmvc.autoconfigure.WebMvcAutoConfiguration;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Lazy;
import org.springframework.core.io.FileSystemResource;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.cors.UrlBasedCorsConfigurationSource;
import org.springframework.web.filter.CorsFilter;

import de.tum.cit.aet.artemis.account.security.ArtemisInternalAuthenticationProvider;
import de.tum.cit.aet.artemis.account.service.UserSessionService;
import de.tum.cit.aet.artemis.account.service.user.PasswordService;
import de.tum.cit.aet.artemis.core.security.jwt.JWTCookieService;
import de.tum.cit.aet.artemis.core.security.jwt.TokenProvider;
import de.tum.cit.aet.artemis.core.service.ModuleFeatureService;
import de.tum.cit.aet.artemis.core.service.PasskeyTokenRenewalService;

/**
 * Requests the Scalar API reference through the real filter chain, with the settings of the shipped {@code application.yml} and Scalar switched on.
 * <p>
 * The page starts itself with an inline script. If the policy of the response does not allow exactly that script, the page stays empty while every status code is fine. A
 * change of the policy or a new version of Scalar can cause this. The other integration tests run with Scalar switched off, and a server of their own only for this page
 * would slow the build down, so this test starts a small context.
 */
class ScalarContentSecurityPolicyTest {

    private final WebApplicationContextRunner contextRunner = new WebApplicationContextRunner().withInitializer(ScalarContentSecurityPolicyTest::addShippedSettings)
            .withPropertyValues("spring.profiles.active=" + PROFILE_CORE, "scalar.enabled=true", "springdoc.api-docs.enabled=true")
            .withConfiguration(AutoConfigurations.of(PropertyPlaceholderAutoConfiguration.class, DispatcherServletAutoConfiguration.class, WebMvcAutoConfiguration.class,
                    SpringDocConfiguration.class, SpringDocConfigProperties.class, SpringDocWebMvcConfiguration.class, ScalarConfiguration.class))
            .withUserConfiguration(MockDependenciesConfiguration.class, SecurityConfiguration.class);

    @Test
    void allowsTheInlineScriptOfThePageAndOnlyThere() {
        contextRunner.run(context -> {
            MockMvc mockMvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();

            MockHttpServletResponse page = mockMvc.perform(get("https://artemis.example.org/scalar")).andReturn().getResponse();
            assertThat(page.getStatus()).isEqualTo(200);
            List<Element> inlineScripts = Jsoup.parse(page.getContentAsString()).select("script:not([src])");
            assertThat(inlineScripts).hasSize(1);
            String hash = "'sha256-" + Base64.getEncoder().encodeToString(DigestUtils.sha256(inlineScripts.getFirst().data())) + "'";
            assertThat(scriptSources(page)).contains(hash, "'self'").doesNotContain("'unsafe-inline'");

            // the script of the page comes from the server itself, and its response shows the policy of every other path
            MockHttpServletResponse bundle = mockMvc.perform(get("/scalar/scalar.js")).andReturn().getResponse();
            assertThat(bundle.getStatus()).isEqualTo(200);
            assertThat(scriptSources(bundle)).contains("'self'").doesNotContain(hash);
        });
    }

    private static List<String> scriptSources(MockHttpServletResponse response) {
        String policy = response.getHeader("Content-Security-Policy");
        assertThat(policy).isNotNull();
        String directive = List.of(policy.split("; ")).stream().filter(candidate -> candidate.startsWith("script-src ")).findFirst().orElseThrow();
        return List.of(directive.split(" "));
    }

    /** The tests have an {@code application.yml} of their own, which hides the shipped one on the class path. */
    private static void addShippedSettings(ConfigurableApplicationContext context) {
        try {
            new YamlPropertySourceLoader().load("shipped application.yml", new FileSystemResource("src/main/resources/config/application.yml"))
                    .forEach(context.getEnvironment().getPropertySources()::addLast);
        }
        catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    @Configuration
    @Lazy
    static class MockDependenciesConfiguration {

        @Bean
        CorsFilter corsFilter() {
            return new CorsFilter(new UrlBasedCorsConfigurationSource());
        }

        @Bean
        PasswordService passwordService() {
            return mock(PasswordService.class);
        }

        @Bean
        UserSessionService userSessionService() {
            return mock(UserSessionService.class);
        }

        @Bean
        TokenProvider tokenProvider() {
            return mock(TokenProvider.class);
        }

        @Bean
        JWTCookieService jwtCookieService() {
            return mock(JWTCookieService.class);
        }

        @Bean
        PasskeyTokenRenewalService passkeyTokenRenewalService() {
            return mock(PasskeyTokenRenewalService.class);
        }

        @Bean
        ModuleFeatureService moduleFeatureService() {
            return mock(ModuleFeatureService.class);
        }

        @Bean
        ArtemisInternalAuthenticationProvider artemisInternalAuthenticationProvider() {
            return mock(ArtemisInternalAuthenticationProvider.class);
        }

        @Bean
        MonitoringAccessPolicy monitoringAccessPolicy() {
            return new MonitoringAccessPolicy(List.of("127.0.0.1"));
        }
    }
}
