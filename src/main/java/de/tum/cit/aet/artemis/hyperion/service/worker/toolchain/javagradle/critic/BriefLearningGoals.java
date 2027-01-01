package de.tum.cit.aet.artemis.hyperion.service.worker.toolchain.javagradle.critic;

import java.util.List;

import org.jspecify.annotations.Nullable;

/**
 * Learner goals extracted from the instructor brief without candidate artifacts, retained across specification revisions.
 *
 * @param sourceBrief          the exact brief to which the inventory belongs
 * @param goals                source-grounded goals with server-assigned, prompt-local identities
 * @param suppliedDeclarations explicit starter requirements, separate from the work assigned to the learner
 */
public record BriefLearningGoals(String sourceBrief, List<Goal> goals, List<SuppliedDeclaration> suppliedDeclarations) {

    public BriefLearningGoals {
        goals = List.copyOf(goals);
        suppliedDeclarations = List.copyOf(suppliedDeclarations);
    }

    public BriefLearningGoals(String sourceBrief, List<Goal> goals) {
        this(sourceBrief, goals, List.of());
    }

    /** A supplied type alone may still require learners to declare members. */
    public enum DeclarationScope {
        TYPE, MEMBER, PUBLIC_API
    }

    /**
     * @param quote  the instructor's words requiring the declaration in the starter
     * @param scope  the declaration or group of declarations to supply
     * @param owner  the simple Java type name, or null when the brief leaves it open
     * @param member the method or constructor name for MEMBER, otherwise null
     */
    public record SuppliedDeclaration(String quote, DeclarationScope scope, @Nullable String owner, @Nullable String member) {
    }

    /** An explicit starting-state requirement, extracted before the proposed design is available. */
    public enum ConstructorBaseline {
        UNSPECIFIED, NO_EXPLICIT_CONSTRUCTORS
    }

    /** An artifact the brief explicitly asks the learner to author, extracted without candidate context. */
    public enum LearnerArtifact {
        UNSPECIFIED, TEST_SUITE
    }

    /**
     * One stated learner goal, with whitespace normalized for line-wrapped briefs.
     *
     * @param id                  the server-assigned identity retained during specification repair
     * @param quote               the instructor's words, rather than a candidate-derived interpretation
     * @param learnerArtifact     the artifact explicitly assigned to the learner
     * @param constructorBaseline whether the brief requires an existing class without explicit constructors
     */
    public record Goal(String id, String quote, ConstructorBaseline constructorBaseline, LearnerArtifact learnerArtifact) {

        public Goal(String id, String quote, ConstructorBaseline constructorBaseline) {
            this(id, quote, constructorBaseline, LearnerArtifact.UNSPECIFIED);
        }

        /**
         * @param id    the retained goal identity
         * @param quote the source-grounded goal without an additional constructor requirement
         */
        public Goal(String id, String quote) {
            this(id, quote, ConstructorBaseline.UNSPECIFIED);
        }
    }
}
