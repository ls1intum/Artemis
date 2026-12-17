import { Service, inject } from '@angular/core';
import { HttpClient, HttpResponse } from '@angular/common/http';
import { Observable } from 'rxjs';
import { map } from 'rxjs/operators';
import { Result } from 'app/exercise/shared/entities/result/result.model';
import { ComplaintResponse } from 'app/assessment/shared/entities/complaint-response.model';
import { Feedback } from 'app/assessment/shared/entities/feedback.model';
import { StudentParticipation } from 'app/exercise/shared/entities/participation/student-participation.model';
import { TextBlock } from 'app/text/shared/entities/text-block.model';
import { TextBlockRef } from 'app/text/shared/entities/text-block-ref.model';
import {
    Submission,
    getLatestSubmissionResult,
    getSubmissionResultByCorrectionRound,
    getSubmissionResultById,
    setLatestSubmissionResult,
} from 'app/exercise/shared/entities/submission/submission.model';
import { Participation } from 'app/exercise/shared/entities/participation/participation.model';
import { TextAssessmentEvent } from 'app/text/shared/entities/text-assesment-event.model';
import { AccountService } from 'app/core/auth/account.service';
import { convertDateFromServer } from 'app/foundation/util/date.utils';
import { deepClone, hydrate } from 'app/foundation/util/deep-clone.util';
import { toFeedbackRequest } from 'app/assessment/shared/util/example-submission-request.util';
import { TextAssessmentApi } from 'app/openapi/api/text-assessment-api';
import type { Feedback as FeedbackRequest } from 'app/openapi/model/feedback';
import type { Result as ResultResponse } from 'app/openapi/model/result';
import type { TextAssessment } from 'app/openapi/model/text-assessment';
import type { TextBlock as TextBlockRequest } from 'app/openapi/model/text-block';
import type { TextComplaintResponseRequest } from 'app/openapi/model/text-complaint-response-request';
import type { TextExampleResult } from 'app/openapi/model/text-example-result';
import type { TextParticipation } from 'app/openapi/model/text-participation';
import { VisibilityValues } from 'app/openapi/model/visibility';

type EntityResponseEventType = HttpResponse<TextAssessmentEvent>;

/**
 * Saves and loads text assessments through the generated client. It stays because the editors read class instances whose
 * submission, result and participation link to each other, and whose dates and access rights are set.
 */
@Service()
export class TextAssessmentService {
    private http = inject(HttpClient);
    private textAssessmentApi = inject(TextAssessmentApi);
    private accountService = inject(AccountService);

    private readonly RESOURCE_URL = 'api/text';

    /**
     * Saves the passed feedback items of the assessment.
     * @param participationId id of the participation the assessed submission was made to of type {number}
     * @param resultId id of the corresponding result of type {number}
     * @param feedbacks list of feedback made during assessment of type {Feedback[]}
     * @param textBlocks list of text blocks of type {TextBlock[]}
     * @param assessmentNote the internal tutor note for the text assessment
     */
    public save(participationId: number, resultId: number, feedbacks: Feedback[], textBlocks: TextBlock[], assessmentNote?: string): Observable<Result> {
        return this.textAssessmentApi
            .saveTextAssessment(participationId, resultId, toTextAssessment(feedbacks, textBlocks, assessmentNote))
            .pipe(map((response) => this.convertSavedResult(response)));
    }

    /**
     * Submits the passed feedback items of the assessment.
     * @param participationId the assessed submission was made to of type {number}
     * @param resultId of the corresponding result of type {number}
     * @param feedbacks made during assessment of type {Feedback[]}
     * @param textBlocks of type {TextBlock[]}
     * @param assessmentNote of the result
     */
    public submit(participationId: number, resultId: number, feedbacks: Feedback[], textBlocks: TextBlock[], assessmentNote?: string): Observable<Result> {
        return this.textAssessmentApi
            .submitTextAssessment(participationId, resultId, toTextAssessment(feedbacks, textBlocks, assessmentNote))
            .pipe(map((response) => this.convertSavedResult(response)));
    }

    /**
     * Submits an assessment event to the artemis analytics for text exercises.
     * @param assessmentEvent an event of type {TextAssessmentEvent}
     */
    public addTextAssessmentEvent(assessmentEvent: TextAssessmentEvent): Observable<EntityResponseEventType> {
        const body = deepClone(assessmentEvent);
        return this.http
            .post<TextAssessmentEvent>(this.RESOURCE_URL + '/event-insights/text-assessment/events', body, { observe: 'response' })
            .pipe(map((res: EntityResponseEventType) => deepClone(res)));
    }

    /**
     * Submits an assessment event to the artemis analytics for text exercises.
     * @param courseId the id of the respective assessment event course id
     * @param exerciseId the id of the respective assessment event exercise id
     */
    public getNumberOfTutorsInvolvedInAssessment(courseId: number, exerciseId: number): Observable<number> {
        return this.http.get<number>(`${this.RESOURCE_URL}/event-insights/text-assessment/courses/${courseId}/text-exercises/${exerciseId}/tutors-involved`);
    }

    /**
     * Updates an assessment after a complaint.
     * @param feedbacks made during assessment of type {Feedback[]}
     * @param textBlocks of type {TextBlock[]}
     * @param complaintResponse of type {ComplaintResponse}
     * @param submissionId of corresponding submission of type {number}
     * @param assessmentNote of the result, if one exists
     */
    public updateAssessmentAfterComplaint(
        feedbacks: Feedback[],
        textBlocks: TextBlock[],
        complaintResponse: ComplaintResponse,
        submissionId: number,
        participationId: number,
        assessmentNote?: string,
    ): Observable<Result> {
        const assessmentUpdate = {
            feedbacks: feedbacks.map(toTextFeedbackRequest),
            textBlocks: textBlocks.map(toTextBlockRequest),
            complaintResponse: toComplaintResponseRequest(complaintResponse),
            assessmentNote,
        };
        return this.textAssessmentApi
            .updateTextAssessmentAfterComplaint(participationId, submissionId, assessmentUpdate)
            .pipe(map((response) => this.convertSavedResult(response)));
    }

    saveExampleAssessment(exerciseId: number, exampleSubmissionId: number, feedbacks: Feedback[], textBlocks: TextBlock[]): Observable<Result> {
        return this.textAssessmentApi
            .saveTextExampleAssessment(exerciseId, exampleSubmissionId, toTextAssessment(feedbacks, textBlocks))
            .pipe(map((response) => this.convertSavedResult(response)));
    }

    /**
     * Cancels an assessment.
     * @param participationId the assessed submission was made to of type {number}
     * @param submissionId of corresponding submission of type {number}
     */
    public cancelAssessment(participationId: number, submissionId: number, resultId?: number): Observable<void> {
        return this.textAssessmentApi.cancelTextAssessment(participationId, submissionId, resultId || undefined);
    }

    /**
     * Deletes an assessment.
     * @param participationId id of the participation, to which the assessment and the submission belong to
     * @param submissionId id of the submission, to which the assessment belongs to
     * @param resultId     id of the result which is deleted
     */
    deleteAssessment(participationId: number, submissionId: number, resultId: number): Observable<void> {
        return this.textAssessmentApi.deleteTextAssessment(participationId, submissionId, resultId);
    }

    /**
     * @param submissionId id of the submission for which the feedback items should be retrieved of type {number}
     * @param correctionRound
     * @param resultId id of the searched result (if instructors search for a specific result)
     */
    public getFeedbackDataForExerciseSubmission(submissionId: number, correctionRound = 0, resultId?: number): Observable<StudentParticipation> {
        // in case resultId is set, we do not need the correction round
        const sentResultId = resultId && resultId > 0 ? resultId : undefined;
        return this.textAssessmentApi.retrieveParticipationForSubmission(submissionId, sentResultId ? undefined : correctionRound, sentResultId).pipe(
            map((response) => {
                const participation = toStudentParticipation(response);
                if (participation.exercise) {
                    this.accountService.setAccessRightsForExercise(participation.exercise);
                }
                // Wire up Result and Submission
                const submission = participation.submissions!.last()!;
                let result;
                if (resultId) {
                    result = getSubmissionResultById(submission, resultId);
                } else {
                    result = getSubmissionResultByCorrectionRound(submission, correctionRound);
                }
                TextAssessmentService.reconnectResultsParticipation(participation, submission, result);
                return participation;
            }),
        );
    }

    /**
     * Gets an example result for defined exercise and submission.
     * @param exerciseId id of the exercise for which the example result should be retrieved of type {number}
     * @param submissionId id of the submission for which the example result should be retrieved of type {number}
     * @returns the result, or undefined while the example has no assessment: the server then answers with an empty body
     */
    public getExampleResult(exerciseId: number, submissionId: number, purpose: 'training' | 'instructor' = 'training'): Observable<Result | undefined> {
        const request =
            purpose === 'instructor'
                ? this.textAssessmentApi.getExampleResultForInstructor(exerciseId, submissionId)
                : this.textAssessmentApi.getExampleResultForTutor(exerciseId, submissionId);
        return request.pipe(map((response?: TextExampleResult | null) => (response ? toResult(response) : undefined)));
    }

    /**
     * Deletes the example assessment associated with given example submission.
     *
     * @param exerciseId   for which the example assessment should be deleted
     * @param exampleSubmissionId for which the example assessment should be deleted
     */
    public deleteExampleAssessment(exerciseId: number, exampleSubmissionId: number): Observable<void> {
        return this.textAssessmentApi.deleteTextExampleAssessment(exerciseId, exampleSubmissionId);
    }

    private convertSavedResult(response: ResultResponse): Result {
        const result = toResult(response);
        result.completionDate = convertDateFromServer(result.completionDate);

        if (result.submission) {
            result.submission.submissionDate = convertDateFromServer(result.submission.submissionDate);
            if (result.submission.participation) {
                result.submission.participation.initializationDate = convertDateFromServer(result.submission.participation.initializationDate);
                result.submission.participation.individualDueDate = convertDateFromServer(result.submission.participation.individualDueDate);
                if (result.submission.participation.exercise) {
                    this.accountService.setAccessRightsForExercise(result.submission.participation.exercise);
                }
            }
        }

        return result;
    }

    /**
     * Match given text blocks and feedback items by text block references.
     * @param blocks list of text blocks of type {TextBlock[]}
     * @param feedbacks list of feedback made during assessment of type {Feedback[]}
     */
    public static matchBlocksWithFeedbacks(blocks: TextBlock[], feedbacks: Feedback[]): TextBlockRef[] {
        return blocks.map(
            (block: TextBlock) =>
                new TextBlockRef(
                    block,
                    feedbacks.find(({ reference }) => block.id === reference),
                ),
        );
    }

    /**
     * Connects the participation with the submission and result
     *
     *  @param participation
     *  @param submission
     *  @param result
     */
    private static reconnectResultsParticipation(participation: Participation, submission: Submission, result: Result | undefined) {
        setLatestSubmissionResult(submission, getLatestSubmissionResult(submission));
        submission.participation = participation;
        // A correction round the tutor has not assessed yet simply has no result, so there is nothing to reconnect.
        if (!result) {
            return;
        }
        result.submission = submission;
        // Make sure Feedbacks Array is initialized
        result.feedbacks = result.feedbacks || [];
    }
}

function toResult(response: ResultResponse | TextExampleResult): Result {
    const result: Result = hydrate(new Result(), response);
    // The constructor marks a new result as not successful; a result the server sent without the flag keeps none.
    if (!('successful' in response)) {
        result.successful = undefined;
    }
    return result;
}

/** The text blocks stay the plain objects the server sent: a TextBlock instance computes its id anew, and the id links a block to its feedback. */
function toStudentParticipation(response: TextParticipation): StudentParticipation {
    return hydrate(new StudentParticipation(), response);
}

function toTextAssessment(feedbacks: Feedback[], textBlocks: TextBlock[], assessmentNote?: string): TextAssessment {
    return { feedbacks: feedbacks.map(toTextFeedbackRequest), textBlocks: textBlocks.map(toTextBlockRequest), assessmentNote };
}

/**
 * Picks the feedback fields the server reads. The shared mapper leaves out the severity and the visibility, but the server
 * writes both back. The client model does not declare the visibility; feedback loaded from the server carries it.
 */
function toTextFeedbackRequest(feedback: Feedback): FeedbackRequest {
    const request = toFeedbackRequest(feedback);
    request.severity = feedback.severity;
    request.visibility = 'visibility' in feedback ? VisibilityValues.find((visibility) => visibility === feedback.visibility) : undefined;
    return request;
}

/** Picks the fields of a text block the server reads, without the submission id and the private fields of the class. */
function toTextBlockRequest(textBlock: TextBlock): TextBlockRequest {
    return {
        id: textBlock.id,
        type: textBlock.type,
        startIndex: textBlock.startIndex,
        endIndex: textBlock.endIndex,
        text: textBlock.text,
    };
}

/** Picks the fields of a complaint response the server reads: the lock id, the answer and the decision on the complaint. */
function toComplaintResponseRequest(complaintResponse: ComplaintResponse): TextComplaintResponseRequest {
    const complaint = complaintResponse.complaint;
    return {
        id: complaintResponse.id,
        responseText: complaintResponse.responseText,
        complaint: complaint && { id: complaint.id, accepted: complaint.accepted },
    };
}
