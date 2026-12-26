package de.tum.cit.aet.artemis.account.config;

import static de.tum.cit.aet.artemis.core.config.Constants.OIDC_BUTTON_LABEL_PROPERTY_NAME;
import static de.tum.cit.aet.artemis.core.config.Constants.OIDC_INFO_KEY;

import java.util.Map;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.actuate.info.Info;
import org.springframework.boot.actuate.info.InfoContributor;
import org.springframework.context.annotation.Conditional;
import org.springframework.context.annotation.Lazy;
import org.springframework.stereotype.Component;

/**
 * Publishes the label of the OIDC login button as {@code oidc.buttonLabel} on /management/info.
 * <p>
 * Deployments often set the label with the environment variable {@code INFO_OIDC_BUTTONLABEL}. Spring maps such a variable to the all-lowercase key
 * {@code buttonlabel}, which clients that decode the response strictly, such as the iOS app, reject. A fixed key keeps the spelling independent of where the value
 * comes from. The block is only published while OIDC is enabled.
 */
@Conditional(OIDCEnabled.class)
@Component
@Lazy
public class OIDCInfoContributor implements InfoContributor {

    public static final String BUTTON_LABEL_INFO_KEY = "buttonLabel";

    private final String buttonLabel;

    public OIDCInfoContributor(@Value("${" + OIDC_BUTTON_LABEL_PROPERTY_NAME + ":TUM Login}") String buttonLabel) {
        this.buttonLabel = buttonLabel;
    }

    @Override
    public void contribute(Info.Builder builder) {
        builder.withDetail(OIDC_INFO_KEY, Map.of(BUTTON_LABEL_INFO_KEY, buttonLabel));
    }
}
