import { EditorViewingPurpose } from 'app/exercise/shared/exercise-submission.interface';
import { Service, inject } from '@angular/core';
import { HttpResponse } from '@angular/common/http';
import { Observable } from 'rxjs';
import { map } from 'rxjs/operators';
import { TextSubmission } from 'app/text/shared/entities/text-submission.model';
import { getLatestSubmissionResult, setLatestSubmissionResult } from 'app/exercise/shared/entities/submission/submission.model';
import { SubmissionService } from 'app/exercise/submission/submission.service';
import { hydrate } from 'app/foundation/util/deep-clone.util';
import { TextSubmissionApi } from 'app/openapi/api/text-submission-api';
import type { TextSubmissionRequest } from 'app/openapi/model/text-submission-request';
import type { TextSubmissionResponse } from 'app/openapi/model/text-submission-response';
import type { TextSubmissionWithoutAssessment } from 'app/openapi/model/text-submission-without-assessment';

/**
 * Saves and loads text submissions through the generated client. It stays because the views read class instances whose
 * latest result is linked and whose participation and exercise carry converted dates and access rights.
 */
@Service()
export class TextSubmissionService {
    private textSubmissionApi = inject(TextSubmissionApi);
    private submissionService = inject(SubmissionService);

    update(textSubmission: TextSubmission, exerciseId: number): Observable<TextSubmission> {
        return this.textSubmissionApi.updateTextSubmission(exerciseId, toTextSubmissionRequest(textSubmission)).pipe(map((response) => this.fromServer(response)));
    }

    getTextSubmission(submissionId: number, purpose: EditorViewingPurpose = 'owner'): Observable<TextSubmission> {
        const request =
            purpose === 'staff-preview' ? this.textSubmissionApi.getTextSubmissionForStaff(submissionId) : this.textSubmissionApi.getTextSubmissionWithResults(submissionId);
        return request.pipe(map(toTextSubmission));
    }

    /**
     * Lists submissions with participant identities; requires instructor access.
     * The response wraps the list because the assessment dashboard reads the lists of every exercise type the same way.
     */
    getSubmissions(exerciseId: number, req: { submittedOnly?: boolean; assessedByMe?: boolean }, correctionRound = 0): Observable<HttpResponse<TextSubmission[]>> {
        return this.textSubmissionApi
            .getAllTextSubmissions(exerciseId, req.submittedOnly, req.assessedByMe, sentCorrectionRound(correctionRound))
            .pipe(map((submissions) => new HttpResponse({ body: submissions.map((submission) => this.fromServer(submission)) })));
    }

    /** Lists the authenticated assessor's submissions with anonymous participants, including for instructors. */
    getMyAssessedSubmissions(exerciseId: number, correctionRound = 0): Observable<HttpResponse<TextSubmission[]>> {
        return this.textSubmissionApi
            .getMyAssessedTextSubmissions(exerciseId, sentCorrectionRound(correctionRound))
            .pipe(map((submissions) => new HttpResponse({ body: submissions.map((submission) => this.fromServer(submission)) })));
    }

    /**
     *
     * @param exerciseId id of the exerciser
     * @param lock whether to select the submission that should be assessed next and lock it for the current assessor, instead of only checking whether one is left
     * @param correctionRound: The correction round for which we want to get a new assessment
     * @returns the submission, or undefined when the server answers with an empty body because none is left
     */
    getSubmissionWithoutAssessment(exerciseId: number, lock = false, correctionRound = 0): Observable<TextSubmission | undefined> {
        const sentRound = sentCorrectionRound(correctionRound);
        const request = lock
            ? this.textSubmissionApi.lockTextSubmissionWithoutAssessment(exerciseId, sentRound)
            : this.textSubmissionApi.getTextSubmissionWithoutAssessment(exerciseId, sentRound);
        return request.pipe(map((response?: TextSubmissionWithoutAssessment | null) => (response ? toSubmissionToAssess(response) : undefined)));
    }

    /** hydrate already copied the response, so this uses the converter that works in place rather than the one that copies again. */
    private fromServer(response: TextSubmissionResponse): TextSubmission {
        return this.submissionService.convertSubmissionResponseFromServer(new HttpResponse({ body: toTextSubmission(response) })).body!;
    }
}

/** The server reads round 0 when the parameter is missing, and the client has always left it out then. */
function sentCorrectionRound(correctionRound: number): number | undefined {
    return correctionRound !== 0 ? correctionRound : undefined;
}

/** Picks the fields the server reads from a saved submission; the rest of the submission links back to its participation and results. */
function toTextSubmissionRequest(submission: TextSubmission): TextSubmissionRequest {
    return {
        id: submission.id,
        text: submission.text,
        language: submission.language,
        submitted: submission.submitted,
    };
}

function toTextSubmission(response: TextSubmissionResponse | TextSubmissionWithoutAssessment): TextSubmission {
    const submission: TextSubmission = hydrate(new TextSubmission(), response);
    // The constructor marks a new submission as not submitted; a submission the server sent without the flag keeps none.
    if (response.submitted === undefined) {
        submission.submitted = undefined;
    }
    return submission;
}

function toSubmissionToAssess(response: TextSubmissionWithoutAssessment): TextSubmission {
    const submission = toTextSubmission(response);
    // The server nests the locked submission's results and text blocks inside participation.submissions; they
    // are no longer carried on the top-level submission. Hoist them onto the returned submission so the
    // assessment editor (which reads participation.submissions.last() and its results/blocks) receives the
    // locked result it needs to save and submit.
    // Participation.submissions is typed as the base Submission[]; narrow it to TextSubmission[] so
    // lockedSubmission.blocks (a text-only field) type-checks below.
    const participationSubmissions: TextSubmission[] | undefined = submission.participation?.submissions;
    const lockedSubmission = participationSubmissions?.find((s) => s.id === submission.id) ?? participationSubmissions?.last();
    if (lockedSubmission) {
        submission.results = lockedSubmission.results;
        submission.blocks = lockedSubmission.blocks;
    }
    setLatestSubmissionResult(submission, getLatestSubmissionResult(submission));

    submission.participation!.submissions = [submission];

    return submission;
}
