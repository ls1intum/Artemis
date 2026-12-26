package de.tum.cit.aet.artemis.exam.config;

import org.springframework.context.annotation.Condition;
import org.springframework.context.annotation.ConditionContext;
import org.springframework.core.type.AnnotatedTypeMetadata;

import de.tum.cit.aet.artemis.core.config.ArtemisConfigHelper;

/**
 * Condition to check if the exam summary is rendered to a PDF by the exam PDF renderer service. It needs the exam module, because the summary is part of it.
 * Without it the components that talk to the renderer do not exist, and the client hides the export.
 */
public class ExamPdfEnabled implements Condition {

    private final ArtemisConfigHelper artemisConfigHelper;

    public ExamPdfEnabled() {
        this.artemisConfigHelper = new ArtemisConfigHelper();
    }

    @Override
    public boolean matches(ConditionContext context, AnnotatedTypeMetadata metadata) {
        var environment = context.getEnvironment();
        return artemisConfigHelper.isExamEnabled(environment) && artemisConfigHelper.isExamPdfEnabled(environment);
    }
}
