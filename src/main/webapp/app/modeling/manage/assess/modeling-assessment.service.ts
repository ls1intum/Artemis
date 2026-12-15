import { EditorViewingPurpose } from 'app/exercise/shared/exercise-submission.interface';
import { Service, inject } from '@angular/core';
import { Observable } from 'rxjs';
import { ComplaintResponse } from 'app/assessment/shared/entities/complaint-response.model';
import { Feedback } from 'app/assessment/shared/entities/feedback.model';
import { Result } from 'app/exercise/shared/entities/result/result.model';
import { map } from 'rxjs/operators';
import { convertDateFromServer } from 'app/foundation/util/date.utils';
import { hydrate } from 'app/foundation/util/deep-clone.util';
import { toFeedbackRequest } from 'app/assessment/shared/util/example-submission-request.util';
import { ModelingAssessmentApi } from 'app/openapi/api/modeling-assessment-api';
import type { ComplaintResponseRequest } from 'app/openapi/model/complaint-response-request';
import type { Feedback as FeedbackRequest } from 'app/openapi/model/feedback';
import type { Result as ResultResponse } from 'app/openapi/model/result';
import type { Visibility } from 'app/openapi/model/visibility';

const VISIBILITIES: readonly Visibility[] = ['ALWAYS', 'AFTER_DUE_DATE', 'NEVER'];

/** The longest feedback `text` the server stores; a longer description has to go into `detailText`. */
export const MAX_FEEDBACK_TEXT_LENGTH = 500;

/**
 * The longest description an assessor can write in an assessment box of the diagram. The server keeps a description up to
 * this length inline; a longer one comes back as a short preview, which the box would then edit in place of the full text.
 */
const MAX_FEEDBACK_DESCRIPTION_LENGTH = 1000;

/**
 * Saves and loads modeling assessments through the generated client. It stays because the editors read Result instances
 * whose feedback carries the split diagram reference, and it checks the feedback lengths before a save.
 */
@Service()
export class ModelingAssessmentService {
    private modelingAssessmentApi = inject(ModelingAssessmentApi);

    private readonly MAX_FEEDBACK_DETAIL_TEXT_LENGTH = 5000;

    saveAssessment(resultId: number, feedbacks: Feedback[], submissionId: number, assessmentNote?: string, submit = false): Observable<Result> {
        return this.modelingAssessmentApi
            .saveModelingAssessment(submissionId, resultId, { feedbacks: feedbacks.map(toModelingFeedbackRequest), assessmentNote }, submit || undefined)
            .pipe(map((response) => this.convertResult(toResult(response))));
    }

    saveExampleAssessment(feedbacks: Feedback[], exampleSubmissionId: number): Observable<Result> {
        return this.modelingAssessmentApi
            .saveModelingExampleAssessment(exampleSubmissionId, feedbacks.map(toModelingFeedbackRequest))
            .pipe(map((response) => this.convertResult(toResult(response))));
    }

    /**
     * Updates an assessment after its complaint was answered.
     * Unlike the other calls, this one converts the dates of the result and of its submission and participation.
     */
    updateAssessmentAfterComplaint(feedbacks: Feedback[], complaintResponse: ComplaintResponse, submissionId: number, assessmentNote?: string): Observable<Result> {
        const assessmentUpdate = {
            feedbacks: feedbacks.map(toModelingFeedbackRequest),
            complaintResponse: toComplaintResponseRequest(complaintResponse),
            assessmentNote,
        };
        return this.modelingAssessmentApi.updateModelingAssessmentAfterComplaint(submissionId, assessmentUpdate).pipe(
            map((response) => {
                const result = this.convertResult(toResult(response));
                result.completionDate = convertDateFromServer(result.completionDate);
                if (result.submission) {
                    result.submission.submissionDate = convertDateFromServer(result.submission.submissionDate);
                }
                if (result.submission?.participation) {
                    result.submission.participation.initializationDate = convertDateFromServer(result.submission.participation.initializationDate);
                }
                return result;
            }),
        );
    }

    /**
     * Retrieves the assessment result for a modeling submission.
     * @param submissionId - The ID of the submission
     * @param resultId - Optional ID of a specific result to retrieve; if not provided, returns the latest result
     * @returns Observable of the assessment result
     */
    getAssessment(submissionId: number, resultId?: number, purpose: EditorViewingPurpose = 'owner'): Observable<Result> {
        const request =
            purpose === 'staff-preview'
                ? this.modelingAssessmentApi.getAssessmentBySubmissionIdForInstructor(submissionId, resultId || undefined)
                : this.modelingAssessmentApi.getAssessmentBySubmissionId(submissionId, resultId || undefined);
        return request.pipe(map((response) => this.convertResult(toResult(response))));
    }

    /** Emits undefined while the example has no assessment: the server then answers with an empty body. */
    getExampleAssessment(exerciseId: number, submissionId: number): Observable<Result | undefined> {
        return this.modelingAssessmentApi
            .getModelingExampleAssessment(exerciseId, submissionId)
            .pipe(map((response?: ResultResponse | null) => (response ? this.convertResult(toResult(response)) : undefined)));
    }

    cancelAssessment(submissionId: number, resultId?: number): Observable<void> {
        return this.modelingAssessmentApi.cancelAssessment(submissionId, resultId || undefined);
    }

    /**
     * Deletes an assessment
     * @param participationId id of the participation, to which the assessment and the submission belong to
     * @param submissionId id of the submission, to which the assessment belongs to
     * @param resultId     id of the result which is deleted
     */
    deleteAssessment(participationId: number, submissionId: number, resultId: number): Observable<void> {
        return this.modelingAssessmentApi.deleteModelingAssessment(participationId, submissionId, resultId);
    }

    /**
     * Iterates over all feedback elements of a response and converts the reference field of the feedback into
     * separate referenceType and referenceId fields. The reference field is of the form <referenceType>:<referenceId>.
     */
    convertResult(result: Result): Result {
        if (!result || !result.feedbacks) {
            return result;
        }
        for (const feedback of result.feedbacks) {
            if (feedback.reference) {
                feedback.referenceType = feedback.reference.split(':')[0];
                feedback.referenceId = feedback.reference.split(':')[1];
            }
        }
        return result;
    }

    /**
     * Checks if the feedback text and detail text of every feedback item is within its maximum length. A manual description of a
     * diagram element has to stay inline; general feedback and AI feedback suggestions keep the longer limit. Returns true if the
     * length of the texts is valid or if there is no feedback, false otherwise.
     */
    isFeedbackTextValid(feedback: Feedback[]): boolean {
        if (!feedback) {
            return true;
        }
        return feedback.every(
            (feedbackItem) =>
                (!feedbackItem.text || feedbackItem.text.length <= MAX_FEEDBACK_TEXT_LENGTH) &&
                (!feedbackItem.detailText ||
                    feedbackItem.detailText.length <= (this.isEditedInAssessmentBox(feedbackItem) ? MAX_FEEDBACK_DESCRIPTION_LENGTH : this.MAX_FEEDBACK_DETAIL_TEXT_LENGTH)),
        );
    }

    /** Whether the assessor writes this feedback's description in an assessment box of the diagram. */
    private isEditedInAssessmentBox(feedback: Feedback): boolean {
        return feedback.reference != undefined && !Feedback.isFeedbackSuggestion(feedback);
    }
}

function toResult(response: ResultResponse): Result {
    const result: Result = hydrate(new Result(), response);
    // The constructor marks a new result as not successful; a result the server sent without the flag keeps none.
    if (response.successful === undefined) {
        result.successful = undefined;
    }
    return result;
}

/**
 * Picks the feedback fields the server reads. The client model does not declare the visibility, but feedback loaded from
 * the server carries it, and the server writes it back, so it is sent along as before.
 */
function toModelingFeedbackRequest(feedback: Feedback): FeedbackRequest {
    const request = toFeedbackRequest(feedback);
    request.visibility = 'visibility' in feedback ? VISIBILITIES.find((visibility) => visibility === feedback.visibility) : undefined;
    return request;
}

/** Picks the fields of a complaint response the server reads: the lock id, the answer and the decision on the complaint. */
function toComplaintResponseRequest(complaintResponse: ComplaintResponse): ComplaintResponseRequest {
    const complaint = complaintResponse.complaint;
    return {
        id: complaintResponse.id,
        responseText: complaintResponse.responseText,
        complaint: complaint && { id: complaint.id, accepted: complaint.accepted },
    };
}
