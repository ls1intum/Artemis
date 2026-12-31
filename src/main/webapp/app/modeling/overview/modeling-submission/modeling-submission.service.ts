import { EditorViewingPurpose } from 'app/exercise/shared/exercise-submission.interface';
import { Service, inject } from '@angular/core';
import { HttpResponse } from '@angular/common/http';
import { Observable } from 'rxjs';
import { map } from 'rxjs/operators';

import { ModelingSubmission } from 'app/modeling/shared/entities/modeling-submission.model';
import { SubmissionService } from 'app/exercise/submission/submission.service';
import { hydrate } from 'app/foundation/util/deep-clone.util';
import { ModelingSubmissionApi } from 'app/openapi/api/modeling-submission-api';
import type { ModelingSubmissionRequest } from 'app/openapi/model/modeling-submission-request';
import type { ModelingSubmissionResponse } from 'app/openapi/model/modeling-submission-response';

/**
 * Saves and loads modeling submissions through the generated client. It stays because the views read class instances
 * whose latest result is linked and whose participation and exercise carry converted dates and access rights.
 */
@Service()
export class ModelingSubmissionService {
    private modelingSubmissionApi = inject(ModelingSubmissionApi);
    private submissionService = inject(SubmissionService);

    /**
     * Create a new modeling submission
     * @param modelingSubmission - New submission to be created
     * @param exerciseId - Id of the exercise, for which the submission is made
     */
    create(modelingSubmission: ModelingSubmission, exerciseId: number): Observable<ModelingSubmission> {
        return this.modelingSubmissionApi.createModelingSubmission(exerciseId, toModelingSubmissionRequest(modelingSubmission)).pipe(map((response) => this.fromServer(response)));
    }

    /**
     * Update an existing modeling submission
     * @param modelingSubmission - Updated submission
     * @param exerciseId - Id of the exercise, for which the submission is made
     */
    update(modelingSubmission: ModelingSubmission, exerciseId: number): Observable<ModelingSubmission> {
        return this.modelingSubmissionApi.updateModelingSubmission(exerciseId, toModelingSubmissionRequest(modelingSubmission)).pipe(map((response) => this.fromServer(response)));
    }

    /**
     * Lists submissions with participant identities; requires instructor access.
     * The response wraps the list because the assessment dashboard reads the lists of every exercise type the same way.
     * @param exerciseId - Id of the exercise
     * @param req - Request option
     * @param correctionRound correctionRound for which to get the Submissions
     */
    getSubmissions(exerciseId: number, req?: { submittedOnly?: boolean; assessedByMe?: boolean }, correctionRound = 0): Observable<HttpResponse<ModelingSubmission[]>> {
        return this.modelingSubmissionApi
            .getAllModelingSubmissions(exerciseId, req?.submittedOnly, req?.assessedByMe, sentCorrectionRound(correctionRound))
            .pipe(map((submissions) => new HttpResponse({ body: submissions.map((submission) => this.fromServer(submission)) })));
    }

    /** Lists the authenticated assessor's submissions with anonymous participants, including for instructors. */
    getMyAssessedSubmissions(exerciseId: number, correctionRound = 0): Observable<HttpResponse<ModelingSubmission[]>> {
        return this.modelingSubmissionApi
            .getMyAssessedModelingSubmissions(exerciseId, sentCorrectionRound(correctionRound))
            .pipe(map((submissions) => new HttpResponse({ body: submissions.map((submission) => this.fromServer(submission)) })));
    }

    /**
     * Get an unassessed modeling exercise for an exercise
     * @param exerciseId - Id of the exercise
     * @param {boolean?} lock - whether to lock the submission for the current assessor
     * @param correctionRound correctionRound for which to get the Submissions
     * @returns the submission, or undefined when the server answers with an empty body because none is left
     */
    getSubmissionWithoutAssessment(exerciseId: number, lock?: boolean, correctionRound = 0): Observable<ModelingSubmission | undefined> {
        const sentRound = sentCorrectionRound(correctionRound);
        const request = lock
            ? this.modelingSubmissionApi.lockModelingSubmissionWithoutAssessment(exerciseId, sentRound)
            : this.modelingSubmissionApi.getModelingSubmissionWithoutAssessment(exerciseId, sentRound);
        return request.pipe(map((response?: ModelingSubmissionResponse | null) => (response ? this.fromServer(response) : undefined)));
    }

    /**
     * Opens a submission for assessment: loads the given result, or locks the submission for the current assessor if none is given
     * @param submissionId - Id of the submission
     * @param correctionRound
     * @param resultId
     */
    getSubmission(submissionId: number, correctionRound = 0, resultId?: number): Observable<ModelingSubmission> {
        const request =
            resultId && resultId > 0
                ? this.modelingSubmissionApi.getModelingSubmissionForAssessment(submissionId, resultId)
                : this.modelingSubmissionApi.lockModelingSubmission(submissionId, sentCorrectionRound(correctionRound));
        return request.pipe(map((response) => this.fromServer(response)));
    }

    /**
     * Get the latest submission for a given participation
     * @param participationId - Id of the participation
     */
    getLatestSubmissionForModelingEditor(participationId: number, purpose: EditorViewingPurpose = 'owner'): Observable<ModelingSubmission> {
        const request =
            purpose === 'staff-preview'
                ? this.modelingSubmissionApi.getLatestModelingSubmissionForStaff(participationId)
                : this.modelingSubmissionApi.getLatestModelingSubmission(participationId);
        return request.pipe(map((response) => this.fromServer(response)));
    }

    /**
     * Get all submissions with results for a participation
     * @param participationId - Id of the participation
     */
    getSubmissionsWithResultsForParticipation(participationId: number, purpose: EditorViewingPurpose = 'owner'): Observable<ModelingSubmission[]> {
        const request =
            purpose === 'staff-preview'
                ? this.modelingSubmissionApi.getSubmissionsWithResultsForParticipationForStaff(participationId)
                : this.modelingSubmissionApi.getSubmissionsWithResultsForParticipation(participationId);
        return request.pipe(map((submissions) => submissions.map((submission) => this.fromServer(submission))));
    }

    /** hydrate already copied the response, so this uses the converter that works in place rather than the one that copies again. */
    private fromServer(response: ModelingSubmissionResponse): ModelingSubmission {
        return this.submissionService.convertSubmissionResponseFromServer(new HttpResponse({ body: toModelingSubmission(response) })).body!;
    }
}

/** The server reads round 0 when the parameter is missing, and the client has always left it out then. */
function sentCorrectionRound(correctionRound: number): number | undefined {
    return correctionRound !== 0 ? correctionRound : undefined;
}

/** Picks the fields the server reads from a saved submission; the rest of the submission links back to its participation and results. */
function toModelingSubmissionRequest(submission: ModelingSubmission): ModelingSubmissionRequest {
    return {
        id: submission.id,
        model: submission.model,
        explanationText: submission.explanationText,
        submitted: submission.submitted,
    };
}

function toModelingSubmission(response: ModelingSubmissionResponse): ModelingSubmission {
    const submission = hydrate(new ModelingSubmission(), response);
    // The constructor marks a new submission as not submitted; a submission the server sent without the flag keeps none.
    if (response.submitted === undefined) {
        submission.submitted = undefined;
    }
    return submission;
}
