import { Service, inject } from '@angular/core';
import { HttpResponse } from '@angular/common/http';
import { Observable } from 'rxjs';
import { Submission, getLatestSubmissionResult, getSubmissionResultByCorrectionRound, setLatestSubmissionResult } from 'app/exercise/shared/entities/submission/submission.model';
import { map, tap } from 'rxjs/operators';
import { Feedback } from 'app/assessment/shared/entities/feedback.model';
import { Complaint } from 'app/assessment/shared/entities/complaint.model';
import { ComplaintService } from 'app/assessment/shared/services/complaint.service';
import { AccountService } from 'app/core/auth/account.service';
import { submissionFromDetails, submissionFromResponse } from 'app/exercise/submission/submission-response.mapper';
import { ParticipationRetrievalApi } from 'app/openapi/api/participation-retrieval-api';
import { SubmissionApi } from 'app/openapi/api/submission-api';
import { SubmissionWithComplaint } from 'app/openapi/model/submission-with-complaint';
import { ParticipationService } from 'app/exercise/participation/participation.service';
import { convertDateFromServer } from 'app/foundation/util/date.utils';
import { ExerciseService } from 'app/exercise/services/exercise.service';
import { deepClone } from 'app/foundation/util/deep-clone.util';

export interface SubmissionWithComplaintDTO {
    submission: Submission;
    complaint: Complaint;
}

@Service()
export class SubmissionService {
    private readonly submissionApi = inject(SubmissionApi);
    private readonly participationRetrievalApi = inject(ParticipationRetrievalApi);
    private readonly complaintService = inject(ComplaintService);
    private readonly accountService = inject(AccountService);

    /**
     * Find all submissions of a given participation
     * @param {number} participationId - The id of the participation to be searched for
     */
    findAllSubmissionsOfParticipation(participationId: number): Observable<Submission[]> {
        return this.participationRetrievalApi.getSubmissionsOfParticipation(participationId).pipe(
            map((dtos) => dtos.map(submissionFromDetails)),
            tap((submissions) =>
                submissions.forEach((submission) => {
                    SubmissionService.reconnectSubmissionAndResult(submission);
                    this.setSubmissionAccessRights(submission);
                }),
            ),
        );
    }

    /**
     * Find the submissions with complaints for a tutor for a specified exercise (complaintType == 'COMPLAINT').
     * @param exerciseId
     */
    getSubmissionsWithComplaintsForTutor(exerciseId: number): Observable<SubmissionWithComplaintDTO[]> {
        return this.submissionApi.getSubmissionsWithComplaintsForAssessmentDashboard(exerciseId).pipe(map((dtos) => this.submissionsWithComplaintsFromResponse(dtos)));
    }

    /** Find all complained-about assessments for the instructor's exercise review queue. */
    getSubmissionsWithComplaintsForInstructor(exerciseId: number): Observable<SubmissionWithComplaintDTO[]> {
        return this.submissionApi.getSubmissionsWithComplaintsForInstructorAssessmentDashboard(exerciseId).pipe(map((dtos) => this.submissionsWithComplaintsFromResponse(dtos)));
    }

    /**
     * Find more feedback requests for tutor in this exercise.
     * @param exerciseId
     */
    getSubmissionsWithMoreFeedbackRequestsForTutor(exerciseId: number): Observable<SubmissionWithComplaintDTO[]> {
        return this.submissionApi.getSubmissionsWithMoreFeedbackRequestForAssessmentDashboard(exerciseId).pipe(map((dtos) => this.submissionsWithComplaintsFromResponse(dtos)));
    }

    private submissionsWithComplaintsFromResponse(dtos: SubmissionWithComplaint[]): SubmissionWithComplaintDTO[] {
        return dtos.map((dto) => {
            const submission = submissionFromResponse(dto.submission);
            SubmissionService.reconnectSubmissionAndResult(submission);
            const complaint = this.complaintService.convertComplaintFromServerInList(dto.complaint);
            SubmissionService.completeComplainedResult(complaint, submission);
            return { submission, complaint };
        });
    }

    /**
     * The complaint carries a reduced copy of the complained-about result, and the more feedback request table renders
     * that copy. The listed submission holds the same result in full, so take the programming numbers from there and
     * hang the submission itself on the result: the result string, the code issue warning, the build log request and
     * the commit line all read those. The result is matched by id, the latest result is not always the complained one.
     * Anything the listed submission may not hold (an Athena result is stripped from it) has to come from the complaint
     * itself.
     */
    private static completeComplainedResult(complaint: Complaint, submission: Submission) {
        const complainedResult = complaint.result;
        if (!complainedResult) {
            return;
        }
        complainedResult.submission = submission;
        const listedResult = submission.results?.find((result) => result.id === complainedResult.id);
        if (listedResult) {
            complainedResult.testCaseCount = listedResult.testCaseCount;
            complainedResult.passedTestCaseCount = listedResult.passedTestCaseCount;
            complainedResult.codeIssueCount = listedResult.codeIssueCount;
        }
    }

    public static convertSubmissionDateFromServer(submission: Submission | undefined) {
        if (submission) {
            submission.submissionDate = convertDateFromServer(submission.submissionDate);
            this.reconnectSubmissionAndResult(submission);
        }
        return submission;
    }

    /**
     * reconnect submission and result
     * @param submission
     */
    private static reconnectSubmissionAndResult(submission: Submission) {
        const result = getLatestSubmissionResult(submission);
        if (result) {
            setLatestSubmissionResult(submission, result);
            result.submission = submission;
        }
    }

    /** Opens the submission of the user's own test run for assessment; the server creates the assessment if there is none yet. */
    lockTestRunSubmissionsForExercise(exerciseId: number): Observable<HttpResponse<Submission[]>> {
        return this.submissionApi.lockTestRunSubmissions(exerciseId).pipe(
            // The dashboard reads the submissions of every exercise type and correction round from a response.
            map((dtos) => new HttpResponse({ body: dtos.map(submissionFromResponse) })),
        );
    }

    public convertSubmissionResponseFromServer<T extends Submission>(response: HttpResponse<T>): HttpResponse<T> {
        const submission = response.body!;
        setLatestSubmissionResult(submission, getLatestSubmissionResult(submission));
        this.setSubmissionAccessRights(submission);
        SubmissionService.convertConnectedParticipationFromServer(submission);
        return response;
    }

    /**
     * Sets the result and the access rights for the submission.
     *
     * @param submission
     * @return convertedSubmission with set result and access rights
     */
    public convertSubmissionFromServer<T extends Submission>(submission: T): T {
        const convertedSubmission = this.convert(submission);
        setLatestSubmissionResult(convertedSubmission, getLatestSubmissionResult(convertedSubmission));
        this.setSubmissionAccessRights(convertedSubmission);
        SubmissionService.convertConnectedParticipationFromServer(convertedSubmission);
        return convertedSubmission;
    }

    /**
     * Convert a Submission to a JSON which can be sent to the server.
     */
    public convert<T extends Submission>(submission: T): T {
        return deepClone(submission);
    }

    /**
     * Sets the access rights for the exercise that is referenced by the participation of the submission.
     *
     * @param submission
     * @return submission with set access rights
     */
    public setSubmissionAccessRights(submission: Submission): Submission {
        if (submission.participation?.exercise) {
            this.accountService.setAccessRightsForExerciseAndReferencedCourse(submission.participation.exercise);
        }
        return submission;
    }

    /**
     * Converts the participation that is connected to the given submission from server to client format.
     * @param submission to which the conversion should be applied.
     */
    private static convertConnectedParticipationFromServer(submission: Submission): Submission {
        if (submission.participation) {
            submission.participation = ParticipationService.convertParticipationDatesFromServer(submission.participation);
            ExerciseService.convertExerciseDatesFromServer(submission.participation?.exercise);
        }
        return submission;
    }

    /**
     * Sets the transient property copiedFeedback for feedbacks when comparing a submissions results of two correction rounds
     * copiedFeedback indicates if the feedback is directly copied and unmodified compared to the first correction round
     *
     * @param correctionRound current correction round
     * @param submission current submission
     */
    public handleFeedbackCorrectionRoundTag(correctionRound: number, submission: Submission) {
        if (correctionRound <= 0) {
            return;
        }
        // Both results are looked up by their own correction round rather than by their position: the server holds a
        // submission's results in a set, so the order they arrive in carries no meaning.
        const previousRoundFeedbacks = getSubmissionResultByCorrectionRound(submission, correctionRound - 1)?.feedbacks;
        const currentRoundFeedbacks = getSubmissionResultByCorrectionRound(submission, correctionRound)?.feedbacks;
        if (!previousRoundFeedbacks || !currentRoundFeedbacks) {
            return;
        }
        currentRoundFeedbacks.forEach((currentFeedback) => {
            previousRoundFeedbacks.forEach((previousFeedback) => {
                if (currentFeedback.copiedFeedbackId === undefined && this.areFeedbacksCopies(previousFeedback, currentFeedback)) {
                    currentFeedback.copiedFeedbackId = previousFeedback.id;
                } else if (currentFeedback.copiedFeedbackId === previousFeedback.id && !this.areFeedbacksCopies(previousFeedback, currentFeedback)) {
                    currentFeedback.copiedFeedbackId = undefined;
                }
            });
        });
    }

    /**
     * Checks if one of the two Feedback instances directly copied from the other and unmodified
     * by comparing a set of fields for equality.
     * @param firstFeedback
     * @param secondFeedback
     * @returns true if the compared set of fields match, false otherwise.
     */
    private areFeedbacksCopies(firstFeedback: Feedback, secondFeedback: Feedback) {
        return (
            secondFeedback.type === firstFeedback.type &&
            secondFeedback.credits === firstFeedback.credits &&
            secondFeedback.detailText === firstFeedback.detailText &&
            secondFeedback.reference === firstFeedback.reference &&
            secondFeedback.text === firstFeedback.text
        );
    }
}
