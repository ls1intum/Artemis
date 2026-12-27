package de.tum.cit.aet.artemis.core.architecture;

import java.util.Set;

import de.tum.cit.aet.artemis.core.web.open.PublicSecurityTxtResource;
import de.tum.cit.aet.artemis.shared.architecture.module.AbstractModuleResourceArchitectureTest;

class CoreResourceArchitectureTest extends AbstractModuleResourceArchitectureTest {

    public String getModulePackage() {
        return ARTEMIS_PACKAGE + ".core";
    }

    /** The location of security.txt is fixed by RFC 9116 to {@code /.well-known/security.txt}, outside of {@code api/core}. */
    @Override
    protected Set<Class<?>> getIgnoredModulePathPrefixResources() {
        return Set.of(PublicSecurityTxtResource.class);
    }
}
