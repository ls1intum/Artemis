package de.tum.cit.aet.artemis.localvc.service;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;

import org.junit.jupiter.api.Test;
import org.springframework.boot.actuate.info.Info;
import org.springframework.test.util.ReflectionTestUtils;

class LocalVCInfoContributorTest {

    @Test
    void testContribute_doesNotOfferThePassword() {
        Info.Builder builder = new Info.Builder();
        var repositoryAuthenticationMechanisms = List.of("token", "ssh", "password");
        LocalVCInfoContributor localVCInfoContributor = new LocalVCInfoContributor();
        ReflectionTestUtils.setField(localVCInfoContributor, "orderedRepositoryAuthenticationMechanisms", repositoryAuthenticationMechanisms);

        try {
            localVCInfoContributor.contribute(builder);
        }
        catch (NullPointerException e) {
        }

        Info info = builder.build();
        assertThat(info.getDetails().get("repositoryAuthenticationMechanisms")).isEqualTo(List.of("token", "ssh"));
    }

    @Test
    void testContribute_fallsBackToTheTokenWhenOnlyThePasswordIsConfigured() {
        Info.Builder builder = new Info.Builder();
        LocalVCInfoContributor localVCInfoContributor = new LocalVCInfoContributor();
        ReflectionTestUtils.setField(localVCInfoContributor, "orderedRepositoryAuthenticationMechanisms", List.of("password"));

        try {
            localVCInfoContributor.contribute(builder);
        }
        catch (NullPointerException e) {
        }

        Info info = builder.build();
        assertThat(info.getDetails().get("repositoryAuthenticationMechanisms")).isEqualTo(List.of("token"));
    }
}
