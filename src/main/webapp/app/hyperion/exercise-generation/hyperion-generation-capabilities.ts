import { Injector, Signal, computed, inject } from '@angular/core';
import { rxResource } from '@angular/core/rxjs-interop';
import { catchError, of } from 'rxjs';
import { MODULE_FEATURE_HYPERION_EXERCISE_GENERATION } from 'app/app.constants';
import { ProfileService } from 'app/core/layouts/profiles/shared/profile.service';
import { Exercise, ExerciseType } from 'app/exercise/shared/entities/exercise/exercise.model';
import { ExerciseGenerationCapabilities } from 'app/openapi/model/exercise-generation-capabilities';
import { GenerationCapabilityRequestsService } from './generation-capability-requests.service';
import { ProgrammingExercise } from 'app/programming/shared/entities/programming-exercise.model';
import { GENERATION_LANGUAGES, HyperionGenerationBlocker, supportsHyperionExerciseGeneration } from './hyperion-generation-support';

/** Cheap presentation prefilter; lifecycle and repository policy remain authoritative on the server. */
export function hasSupportedProgrammingConfiguration(exercise: Exercise | undefined): boolean {
    return exercise?.type === ExerciseType.PROGRAMMING && !programmingConfigurationBlocker(exercise);
}

/** The list and the detail view use the same checks before requesting capabilities. */
export function programmingConfigurationBlocker(programming: ProgrammingExercise): HyperionGenerationBlocker | undefined {
    if (programming.exerciseGroup) return 'examExercise';
    if (!programming.programmingLanguage || !GENERATION_LANGUAGES.includes(programming.programmingLanguage)) return 'unsupportedLanguage';
    if (!supportsHyperionExerciseGeneration(programming.programmingLanguage, programming.projectType)) return 'unsupportedProjectType';
    if (programming.staticCodeAnalysisEnabled) return 'staticCodeAnalysis';
    if (programming.buildConfig?.sequentialTestRuns) return 'sequentialTestRuns';
    if (programming.auxiliaryRepositories?.length) return 'auxiliaryRepositories';
    return undefined;
}

/** Cancels stale exercise requests and fails closed. Quiz surfaces never request programming capabilities. */
export function injectGenerationCapabilities(exercise: Signal<Exercise | undefined>, authorized: Signal<boolean>) {
    const injector = inject(Injector);
    const profiles = inject(ProfileService);
    const exerciseId = computed(() => {
        const current = exercise();
        return authorized() && profiles.isModuleFeatureActive(MODULE_FEATURE_HYPERION_EXERCISE_GENERATION) && hasSupportedProgrammingConfiguration(current) && current?.id
            ? current.id
            : undefined;
    });
    return rxResource({
        params: exerciseId,
        stream: ({ params }) =>
            injector
                .get(GenerationCapabilityRequestsService)
                .describe(params)
                .pipe(catchError(() => of(undefined))),
    });
}

/** A missing capability response must not accidentally enable an action. Admission always rechecks. */
export function generationCapabilityBlocker(capabilities: ExerciseGenerationCapabilities | undefined): string | undefined {
    const prefix = 'artemisApp.hyperion.generation.blocker.';
    if (!capabilities) return prefix + 'capabilitiesUnavailable';
    if (capabilities.canAdapt) return undefined;
    if (capabilities.supported && capabilities.canCreateVariant === false && !capabilities.restriction) return prefix + 'variantTestsUnsupported';
    switch (capabilities.restriction) {
        case 'generationHarnessUnsupported':
            return prefix + 'harnessUnsupported';
        case 'generationHarnessUnavailable':
            return prefix + 'harnessUnavailable';
        case 'exerciseAlreadyReleased':
            return prefix + 'released';
        case 'exerciseHasParticipations':
            return prefix + 'studentParticipations';
        default:
            return prefix + 'preparationOnly';
    }
}
