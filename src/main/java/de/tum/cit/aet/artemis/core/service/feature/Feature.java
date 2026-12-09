package de.tum.cit.aet.artemis.core.service.feature;

// Must be the same as FeatureToggle in feature-toggle.service.ts on the client side, except for retired constants
// Append new constants only: Redis map keys use Kryo's ordinal-based enum encoding.
// AtlasML and Memiris are retired and kept only for their positions; see FeatureToggleService#RETIRED_FEATURES.
public enum Feature {
    ProgrammingExercises, PlagiarismChecks, Exports, LearningPaths, Science, StandardizedCompetencies, TutorSuggestions, AtlasML, AtlasAgent, Memiris, LectureContentProcessing,
    RateLimit, GlobalSearch, AutonomousTutor, Deimos, IrisProactiveStruggle, GlobalSearchReconcile, GlobalSearchReconcileOrphan, PresentationAssessments, SmartQuizzes,
    SshLegacyUserKeys, IrisSolutionChoice, IrisSolutionOfferGroup
}
