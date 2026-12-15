import { Service, inject } from '@angular/core';
import { HttpResponse } from '@angular/common/http';
import { Observable } from 'rxjs';
import { map } from 'rxjs/operators';
import { ModelingExercise } from 'app/modeling/shared/entities/modeling-exercise.model';
import { ExerciseServicable, ExerciseService, ExerciseUpdateRequestOptions } from 'app/exercise/services/exercise.service';
import { toImportModelingExerciseDTO, toUpdateModelingExerciseDTO } from 'app/modeling/shared/entities/modeling-exercise-update-dto.model';
import { hydrate } from 'app/foundation/util/deep-clone.util';
import { ModelingExerciseApi } from 'app/openapi/api/modeling-exercise-api';
import type { ModelingExerciseResponse } from 'app/openapi/model/modeling-exercise-response';

export type EntityResponseType = HttpResponse<ModelingExercise>;

/**
 * Optional fields the exercise classes fill in for a new exercise; an exercise loaded from the server keeps only what the
 * server sent. Two client-only fields keep their defaults, because their types declare them always present:
 * numberOfAssessmentsOfCorrectionRounds and studentAssignedTeamIdComputed.
 */
const CONSTRUCTOR_DEFAULTS = [
    'mode',
    'includedInOverallScore',
    'plagiarismDetectionConfig',
    'bonusPoints',
    'isAtLeastTutor',
    'isAtLeastEditor',
    'isAtLeastInstructor',
    'teamMode',
    'assessmentDueDateError',
    'dueDateError',
    'startDateError',
    'exampleSolutionPublicationDateError',
    'presentationScoreEnabled',
    'allowComplaintsForAutomaticAssessments',
    'assessmentType',
] as const satisfies readonly (keyof ModelingExercise)[];

/**
 * The ExerciseServicable of Modeling, over the generated client. The exercise editor's save command reads an HttpResponse
 * for every exercise type, so the adapter wraps the exercise in one; it turns the answer into a ModelingExercise with dayjs
 * dates, parsed categories and the access rights of the user, as the other exercise types do.
 */
@Service()
export class ModelingExerciseService implements ExerciseServicable<ModelingExercise> {
    private modelingExerciseApi = inject(ModelingExerciseApi);
    private exerciseService = inject(ExerciseService);

    create(modelingExercise: ModelingExercise): Observable<EntityResponseType> {
        return this.modelingExerciseApi.createModelingExercise(toUpdateModelingExerciseDTO(modelingExercise)).pipe(map((response) => this.fromServer(response)));
    }

    update(modelingExercise: ModelingExercise, req?: ExerciseUpdateRequestOptions): Observable<EntityResponseType> {
        return this.modelingExerciseApi
            .updateModelingExercise(toUpdateModelingExerciseDTO(modelingExercise), req?.notificationText)
            .pipe(map((response) => this.fromServer(response)));
    }

    find(modelingExerciseId: number): Observable<EntityResponseType> {
        return this.modelingExerciseApi.getModelingExercise(modelingExerciseId).pipe(map((response) => this.fromServer(response)));
    }

    /**
     * Imports a modeling exercise by cloning the entity itself plus example solutions and example submissions
     *
     * @param adaptedSourceModelingExercise The exercise that should be imported, including adapted values for the
     * new exercise. E.g. with another title than the original exercise. Old values that should get discarded
     * (like the old ID) will be handled by the server.
     */
    import(adaptedSourceModelingExercise: ModelingExercise): Observable<EntityResponseType> {
        return this.modelingExerciseApi
            .importExercise(adaptedSourceModelingExercise.id!, toImportModelingExerciseDTO(adaptedSourceModelingExercise))
            .pipe(map((response) => this.fromServer(response)));
    }

    /**
     * Re-evaluates and updates a modeling exercise.
     *
     * @param modelingExercise that should be updated of type {ModelingExercise}
     * @param req optional request options
     */
    reevaluateAndUpdate(modelingExercise: ModelingExercise, req?: ExerciseUpdateRequestOptions): Observable<EntityResponseType> {
        return this.modelingExerciseApi
            .reEvaluateAndUpdateModelingExercise(modelingExercise.id!, toUpdateModelingExerciseDTO(modelingExercise), req?.deleteFeedback)
            .pipe(map((response) => this.fromServer(response)));
    }

    private fromServer(response: ModelingExerciseResponse): EntityResponseType {
        return this.exerciseService.processExerciseEntityResponse(new HttpResponse({ body: toModelingExercise(response) }));
    }
}

function toModelingExercise(response: ModelingExerciseResponse): ModelingExercise {
    const exercise: ModelingExercise = hydrate(new ModelingExercise(undefined, undefined, undefined), response);
    for (const key of CONSTRUCTOR_DEFAULTS) {
        if (!(key in response)) {
            exercise[key] = undefined;
        }
    }
    return exercise;
}
