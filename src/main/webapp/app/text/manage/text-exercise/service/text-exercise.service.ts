import { Service, inject } from '@angular/core';
import { HttpResponse } from '@angular/common/http';
import { Observable } from 'rxjs';
import { map } from 'rxjs/operators';
import { TextExercise } from 'app/text/shared/entities/text-exercise.model';
import { ExerciseServicable, ExerciseService, ExerciseUpdateRequestOptions } from 'app/exercise/services/exercise.service';
import { toUpdateTextExerciseDTO } from 'app/text/manage/text-exercise/service/update-text-exercise-dto.model';
import { PlagiarismOptions } from 'app/plagiarism/shared/entities/PlagiarismOptions';
import { PlagiarismResult } from 'app/plagiarism/shared/entities/PlagiarismResult';
import { PlagiarismResultDTO } from 'app/plagiarism/shared/entities/PlagiarismResultDTO';
import { hydrate } from 'app/foundation/util/deep-clone.util';
import { TextExerciseApi } from 'app/openapi/api/text-exercise-api';
import { TextExerciseCreationUpdateApi } from 'app/openapi/api/text-exercise-creation-update-api';
import { TextExerciseExportImportApi } from 'app/openapi/api/text-exercise-export-import-api';
import { TextExercisePlagiarismApi } from 'app/openapi/api/text-exercise-plagiarism-api';
import type { PlagiarismResult as PlagiarismResultResponse } from 'app/openapi/model/plagiarism-result';
import type { TextExerciseResponse } from 'app/openapi/model/text-exercise-response';

type EntityResponseType = HttpResponse<TextExercise>;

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
] as const satisfies readonly (keyof TextExercise)[];

/**
 * The ExerciseServicable of Text, over the generated client. The exercise editor's save command reads an HttpResponse
 * for every exercise type, so the adapter wraps the exercise in one; it turns the answer into a TextExercise with dayjs
 * dates, parsed categories and the access rights of the user, as the other exercise types do.
 */
@Service()
export class TextExerciseService implements ExerciseServicable<TextExercise> {
    private textExerciseApi = inject(TextExerciseApi);
    private textExerciseCreationUpdateApi = inject(TextExerciseCreationUpdateApi);
    private textExerciseExportImportApi = inject(TextExerciseExportImportApi);
    private textExercisePlagiarismApi = inject(TextExercisePlagiarismApi);
    private exerciseService = inject(ExerciseService);

    create(textExercise: TextExercise): Observable<EntityResponseType> {
        return this.textExerciseCreationUpdateApi.createTextExercise(toUpdateTextExerciseDTO(textExercise)).pipe(map((response) => this.fromServer(response)));
    }

    /**
     * Imports a text exercise by cloning the entity itself plus example solutions and example submissions
     *
     * @param adaptedSourceTextExercise The exercise that should be imported, including adapted values for the
     * new exercise. E.g. with another title than the original exercise. Old values that should get discarded
     * (like the old ID) will be handled by the server.
     */
    import(adaptedSourceTextExercise: TextExercise): Observable<EntityResponseType> {
        return this.textExerciseExportImportApi
            .importTextExercise(adaptedSourceTextExercise.id!, toUpdateTextExerciseDTO(adaptedSourceTextExercise))
            .pipe(map((response) => this.fromServer(response)));
    }

    update(textExercise: TextExercise, req?: ExerciseUpdateRequestOptions): Observable<EntityResponseType> {
        return this.textExerciseCreationUpdateApi
            .updateTextExercise(toUpdateTextExerciseDTO(textExercise), req?.notificationText)
            .pipe(map((response) => this.fromServer(response)));
    }

    /**
     * Finds the text exercise of the given exerciseId.
     * @param exerciseId of text exercise of type {number}
     * @param withPlagiarismDetectionConfig true if plagiarism detection context should be fetched with the exercise
     */
    find(exerciseId: number, withPlagiarismDetectionConfig = false): Observable<EntityResponseType> {
        return this.textExerciseApi.getTextExercise(exerciseId, withPlagiarismDetectionConfig).pipe(map((response) => this.fromServer(response)));
    }

    /** Loads management details of an exam exercise with the same options and conversion as course details. */
    findForExam(exerciseId: number, withPlagiarismDetectionConfig = false): Observable<EntityResponseType> {
        return this.textExerciseApi.getTextExerciseForExam(exerciseId, withPlagiarismDetectionConfig).pipe(map((response) => this.fromServer(response)));
    }

    /**
     * Check plagiarism with JPlag
     *
     * @param exerciseId
     * @param options
     */
    checkPlagiarism(exerciseId: number, options: PlagiarismOptions): Observable<PlagiarismResultDTO | undefined> {
        return this.textExercisePlagiarismApi.checkPlagiarism(exerciseId, options.similarityThreshold, options.minimumScore, options.minimumSize).pipe(map(toPlagiarismResult));
    }

    /**
     * Get the latest plagiarism result for the exercise with the given ID.
     *
     * @param exerciseId
     * @returns the result, or undefined if plagiarism was never checked
     */
    getLatestPlagiarismResult(exerciseId: number): Observable<PlagiarismResultDTO | undefined> {
        return this.textExercisePlagiarismApi.getPlagiarismResult(exerciseId).pipe(map(toPlagiarismResult));
    }

    /**
     * Re-evaluates and updates an existing text exercise.
     *
     * @param textExercise that should be updated of type {TextExercise}
     * @param req optional request options
     */
    reevaluateAndUpdate(textExercise: TextExercise, req?: ExerciseUpdateRequestOptions): Observable<EntityResponseType> {
        return this.textExerciseCreationUpdateApi
            .reEvaluateAndUpdateTextExercise(textExercise.id!, toUpdateTextExerciseDTO(textExercise), req?.deleteFeedback)
            .pipe(map((response) => this.fromServer(response)));
    }

    private fromServer(response: TextExerciseResponse): EntityResponseType {
        return this.exerciseService.processExerciseEntityResponse(new HttpResponse({ body: toTextExercise(response) }));
    }
}

function toTextExercise(response: TextExerciseResponse): TextExercise {
    const exercise: TextExercise = hydrate(new TextExercise(undefined, undefined), response);
    for (const key of CONSTRUCTOR_DEFAULTS) {
        if (!(key in response)) {
            exercise[key] = undefined;
        }
    }
    return exercise;
}

/** The server answers with an empty body when the exercise has no plagiarism result, which the generated type does not say. */
function toPlagiarismResult(response: PlagiarismResultResponse | null): PlagiarismResultDTO | undefined {
    if (!response) {
        return undefined;
    }
    return {
        plagiarismResult: response.plagiarismResult && hydrate(new PlagiarismResult(), response.plagiarismResult),
        plagiarismResultStats: response.plagiarismResultStats,
    };
}
