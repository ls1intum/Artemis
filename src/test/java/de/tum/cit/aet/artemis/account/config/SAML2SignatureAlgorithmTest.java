package de.tum.cit.aet.artemis.account.config;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.util.Optional;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.opensaml.xmlsec.signature.Signature;
import org.springframework.security.saml2.core.Saml2ErrorCodes;

import de.tum.cit.aet.artemis.core.service.feature.Feature;
import de.tum.cit.aet.artemis.core.service.feature.FeatureToggleService;

/**
 * Checks which SAML2 signature algorithms {@link SAML2Configuration} accepts while the ECDSA toggle is off and on.
 */
class SAML2SignatureAlgorithmTest {

    private static final String XMLDSIG_MORE = "http://www.w3.org/2001/04/xmldsig-more#";

    private static final String RSA_SHA256 = XMLDSIG_MORE + "rsa-sha256";

    private final FeatureToggleService featureToggleService = mock(FeatureToggleService.class);

    private Signature signatureWith(String algorithm) {
        Signature signature = mock(Signature.class);
        when(signature.getSignatureAlgorithm()).thenReturn(algorithm);
        return signature;
    }

    @Test
    void refusesAuthenticationWhenTheSignaturePolicyIsUnavailable() {
        when(featureToggleService.getFeatureState(Feature.Saml2EcdsaSignatures)).thenReturn(Optional.empty());
        assertThat(SAML2Configuration.requireEcdsa(featureToggleService, signatureWith(RSA_SHA256)).hasErrors()).isTrue();
    }

    @ParameterizedTest
    @CsvSource({ "rsa-sha256", "rsa-sha512", "ecdsa-sha256", "ecdsa-sha384", "ecdsa-sha512" })
    void acceptsEveryAlgorithmWhileTheToggleIsOff(String algorithm) {
        when(featureToggleService.getFeatureState(Feature.Saml2EcdsaSignatures)).thenReturn(Optional.of(false));

        assertThat(SAML2Configuration.requireEcdsa(featureToggleService, signatureWith(XMLDSIG_MORE + algorithm)).hasErrors()).isFalse();
    }

    @ParameterizedTest
    @CsvSource({ "ecdsa-sha256", "ecdsa-sha384", "ecdsa-sha512" })
    void acceptsEcdsaWhileTheToggleIsOn(String algorithm) {
        when(featureToggleService.getFeatureState(Feature.Saml2EcdsaSignatures)).thenReturn(Optional.of(true));

        assertThat(SAML2Configuration.requireEcdsa(featureToggleService, signatureWith(XMLDSIG_MORE + algorithm)).hasErrors()).isFalse();
    }

    @ParameterizedTest
    @CsvSource({ "http://www.w3.org/2001/04/xmldsig-more#rsa-sha256", "http://www.w3.org/2001/04/xmldsig-more#rsa-sha512", "http://www.w3.org/2000/09/xmldsig#rsa-sha1",
            "http://www.w3.org/2007/05/xmldsig-more#sha256-rsa-MGF1", "http://www.w3.org/2001/04/xmldsig-more#eddsa-ed25519" })
    void refusesOtherAlgorithmsWhileTheToggleIsOn(String algorithmUri) {
        when(featureToggleService.getFeatureState(Feature.Saml2EcdsaSignatures)).thenReturn(Optional.of(true));

        var result = SAML2Configuration.requireEcdsa(featureToggleService, signatureWith(algorithmUri));

        assertThat(result.hasErrors()).isTrue();
        assertThat(result.getErrors()).singleElement().satisfies(error -> {
            assertThat(error.getErrorCode()).isEqualTo(Saml2ErrorCodes.INVALID_SIGNATURE);
            assertThat(error.getDescription()).doesNotContain(algorithmUri);
        });
    }

    @Test
    void refusesASignatureWithoutAnAlgorithmWhileTheToggleIsOn() {
        when(featureToggleService.getFeatureState(Feature.Saml2EcdsaSignatures)).thenReturn(Optional.of(true));

        assertThat(SAML2Configuration.requireEcdsa(featureToggleService, signatureWith(null)).hasErrors()).isTrue();
    }

    @Test
    void ignoresAnElementWithoutASignatureEvenWhileTheToggleIsOn() {
        when(featureToggleService.getFeatureState(Feature.Saml2EcdsaSignatures)).thenReturn(Optional.of(true));

        // A response may be unsigned when its assertion is signed, and the other way round; Spring Security requires one of them.
        assertThat(SAML2Configuration.requireEcdsa(featureToggleService, null).hasErrors()).isFalse();
    }

    @Test
    void readsTheToggleForEveryCall() {
        var rsaSignature = signatureWith(RSA_SHA256);

        when(featureToggleService.getFeatureState(Feature.Saml2EcdsaSignatures)).thenReturn(Optional.of(false));
        assertThat(SAML2Configuration.requireEcdsa(featureToggleService, rsaSignature).hasErrors()).isFalse();
        when(featureToggleService.getFeatureState(Feature.Saml2EcdsaSignatures)).thenReturn(Optional.of(true));
        assertThat(SAML2Configuration.requireEcdsa(featureToggleService, rsaSignature).hasErrors()).isTrue();
        when(featureToggleService.getFeatureState(Feature.Saml2EcdsaSignatures)).thenReturn(Optional.of(false));
        assertThat(SAML2Configuration.requireEcdsa(featureToggleService, rsaSignature).hasErrors()).isFalse();
    }
}
