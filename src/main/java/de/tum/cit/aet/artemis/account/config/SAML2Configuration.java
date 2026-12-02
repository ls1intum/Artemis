package de.tum.cit.aet.artemis.account.config;

import java.security.Security;

import org.bouncycastle.jce.provider.BouncyCastleProvider;
import org.opensaml.xmlsec.signature.Signature;
import org.springframework.boot.web.servlet.FilterRegistrationBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Conditional;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Lazy;
import org.springframework.core.annotation.Order;
import org.springframework.security.authentication.ProviderManager;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.saml2.core.Saml2Error;
import org.springframework.security.saml2.core.Saml2ErrorCodes;
import org.springframework.security.saml2.core.Saml2ResponseValidatorResult;
import org.springframework.security.saml2.provider.service.authentication.OpenSaml5AuthenticationProvider;
import org.springframework.security.saml2.provider.service.metadata.OpenSaml5MetadataResolver;
import org.springframework.security.saml2.provider.service.registration.RelyingPartyRegistrationRepository;
import org.springframework.security.saml2.provider.service.registration.RelyingPartyRegistrations;
import org.springframework.security.saml2.provider.service.web.DefaultRelyingPartyRegistrationResolver;
import org.springframework.security.saml2.provider.service.web.RelyingPartyRegistrationResolver;
import org.springframework.security.saml2.provider.service.web.Saml2MetadataFilter;
import org.springframework.security.web.SecurityFilterChain;

import de.tum.cit.aet.artemis.core.service.feature.Feature;
import de.tum.cit.aet.artemis.core.service.feature.FeatureToggleService;

/**
 * Describes the security configuration for SAML2.
 */
@Configuration
@Lazy
@Conditional(Saml2Enabled.class)
public class SAML2Configuration {

    /**
     * The XML signature algorithm URIs for ECDSA (ecdsa-sha256, ecdsa-sha384 and ecdsa-sha512) share this prefix.
     */
    private static final String ECDSA_SIGNATURE_ALGORITHM_PREFIX = "http://www.w3.org/2001/04/xmldsig-more#ecdsa-";

    /**
     * Constructs a new instance.
     */
    public SAML2Configuration() {
        // SAML2 / Shibboleth uses several algorithms that are provided by BouncyCastle
        Security.addProvider(new BouncyCastleProvider());
    }

    /**
     * Returns the RelyingPartyRegistrationRepository used by SAML2 configuration.
     * <p>
     * The relying parties are configured in the SAML2 properties. A helper method
     * {@link RelyingPartyRegistrations#fromMetadataLocation} extracts the needed information from the given
     * XML metadata file. Optionally X509 Credentials can be supplied to enable encryption.
     *
     * @return the RelyingPartyRegistrationRepository used by SAML2 configuration.
     */
    @Bean
    RelyingPartyRegistrationResolver relyingPartyRegistrationResolver(RelyingPartyRegistrationRepository registrations) {
        return new DefaultRelyingPartyRegistrationResolver(registrations);
    }

    @Bean
    FilterRegistrationBean<Saml2MetadataFilter> metadata(RelyingPartyRegistrationResolver registrations) {
        Saml2MetadataFilter metadata = new Saml2MetadataFilter(registrations, new OpenSaml5MetadataResolver());
        FilterRegistrationBean<Saml2MetadataFilter> filter = new FilterRegistrationBean<>(metadata);
        filter.setOrder(-101);
        return filter;
    }

    /**
     * Creates the authentication provider that validates SAML2 responses.
     * <p>
     * It applies the default checks of Spring Security. While {@link Feature#Saml2EcdsaSignatures} is turned on, it additionally refuses a response or assertion whose
     * signature does not use ECDSA. The identity provider decides which algorithm it signs with, so Artemis can only refuse the others: an administrator turns the toggle on
     * once the provider signs with ECDSA. The toggle is read for every login, so switching it takes effect on all nodes without a restart.
     *
     * @param featureToggleService the service that holds the runtime feature toggles
     * @return the provider used by the SAML2 login
     */
    @Bean
    OpenSaml5AuthenticationProvider saml2AuthenticationProvider(FeatureToggleService featureToggleService) {
        var provider = new OpenSaml5AuthenticationProvider();
        var defaultResponseValidator = OpenSaml5AuthenticationProvider.createDefaultResponseValidator();
        var defaultAssertionValidator = OpenSaml5AuthenticationProvider.createDefaultAssertionValidator();
        provider.setResponseValidator(token -> defaultResponseValidator.convert(token).concat(requireEcdsa(featureToggleService, token.getResponse().getSignature())));
        provider.setAssertionValidator(token -> defaultAssertionValidator.convert(token).concat(requireEcdsa(featureToggleService, token.getAssertion().getSignature())));
        return provider;
    }

    static Saml2ResponseValidatorResult requireEcdsa(FeatureToggleService featureToggleService, Signature signature) {
        var policy = featureToggleService.getFeatureState(Feature.Saml2EcdsaSignatures);
        if (policy.isEmpty()) {
            return Saml2ResponseValidatorResult.failure(new Saml2Error(Saml2ErrorCodes.INVALID_SIGNATURE, "The SAML2 signature policy is unavailable"));
        }
        if (signature == null || !policy.orElseThrow()) {
            return Saml2ResponseValidatorResult.success();
        }
        String algorithm = signature.getSignatureAlgorithm();
        if (algorithm != null && algorithm.startsWith(ECDSA_SIGNATURE_ALGORITHM_PREFIX)) {
            return Saml2ResponseValidatorResult.success();
        }
        return Saml2ResponseValidatorResult.failure(new Saml2Error(Saml2ErrorCodes.INVALID_SIGNATURE, "The SAML2 signature does not use ECDSA, which is required"));
    }

    /**
     * Since this configuration is annotated with {@link Order} and {@link de.tum.cit.aet.artemis.core.config.SecurityConfiguration}
     * is not, this configuration is evaluated first when the SAML2 Profile is active.
     *
     * @param http                        The Spring http security configurer.
     * @param saml2AuthenticationProvider the provider that validates SAML2 responses.
     * @return The configured http security filter chain.
     * @throws Exception Thrown in case Spring detects an issue with the security configuration.
     */
    @Bean
    @Order(1)
    protected SecurityFilterChain saml2FilterChain(final HttpSecurity http, final OpenSaml5AuthenticationProvider saml2AuthenticationProvider) throws Exception {
        // @formatter:off
        http
            // This filter chain is only applied if the URL matches
            // Else the request is filtered by {@link de.tum.cit.aet.artemis.core.config.SecurityConfiguration}.
            .securityMatcher("/api/core/public/saml2", "/saml2/**", "/login/saml2/**")
            // Needed for SAML to work properly
            .csrf(AbstractHttpConfigurer::disable) // NOSONAR - reviewed (Sonar S4502), the SAML response posted by the identity provider cannot carry a CSRF token and is authenticated by its signature // codeql[java/spring-disabled-csrf-protection]
            .authorizeHttpRequests(auth -> auth
                // The request to the api is permitted and checked directly
                // This allows returning a 401 if the user is not logged in via SAML2
                // to notify the client that a login is needed.
                .requestMatchers("/api/core/public/saml2").permitAll()
                // Every other request must be authenticated. Any request triggers a SAML2
                // authentication flow
                .anyRequest().authenticated()
            )
            // Processes the RelyingPartyRegistrationRepository Bean and installs the filters for SAML2
            // Redirect back to the root
            .saml2Login((config) -> config.authenticationManager(new ProviderManager(saml2AuthenticationProvider)).defaultSuccessUrl("/", true));
        // @formatter:on

        return http.build();
    }
}
