package de.tum.cit.aet.artemis.exam.architecture;

import java.util.Set;

import de.tum.cit.aet.artemis.exam.config.ExamApiNotPresentException;
import de.tum.cit.aet.artemis.exam.config.ExamPdfEnabled;
import de.tum.cit.aet.artemis.shared.architecture.module.AbstractModuleAccessArchitectureTest;

class ExamApiArchitectureTest extends AbstractModuleAccessArchitectureTest {

    @Override
    public String getModulePackage() {
        return ARTEMIS_PACKAGE + ".exam";
    }

    @Override
    protected Set<Class<?>> getIgnoredClasses() {
        // ExamPdfEnabled is intentionally referenced from core (RestClientConfiguration) so the RestClients of the exam PDF renderer exist only when it is enabled
        return Set.of(ExamApiNotPresentException.class, ExamPdfEnabled.class);
    }
}
