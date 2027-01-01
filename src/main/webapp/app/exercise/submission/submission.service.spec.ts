import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { SubmissionService, SubmissionWithComplaintDTO } from 'app/exercise/submission/submission.service';
import { TestBed } from '@angular/core/testing';
import { LocalStorageService } from 'app/foundation/service/local-storage.service';
import { SessionStorageService } from 'app/foundation/service/session-storage.service';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TranslateService } from '@ngx-translate/core';
import { MockTranslateService } from 'test/helpers/mocks/service/mock-translate.service';
import { TextSubmission } from 'app/text/shared/entities/text-submission.model';
import { Result } from 'app/exercise/shared/entities/result/result.model';
import { Feedback, FeedbackType } from 'app/assessment/shared/entities/feedback.model';
import { provideHttpClient } from '@angular/common/http';
import { Submission, getLatestSubmissionResult } from 'app/exercise/shared/entities/submission/submission.model';
import dayjs from 'dayjs/esm';
import { AssessmentType } from 'app/assessment/shared/entities/assessment-type.model';
import { Language } from 'app/course/shared/entities/course.model';
import { StudentParticipation } from 'app/exercise/shared/entities/participation/student-participation.model';
import { ProgrammingExerciseStudentParticipation } from 'app/exercise/shared/entities/participation/programming-exercise-student-participation.model';
import { FileUploadExercise } from 'app/fileupload/shared/entities/file-upload-exercise.model';
import { FileUploadSubmission } from 'app/fileupload/shared/entities/file-upload-submission.model';
import { ProgrammingSubmission } from 'app/programming/shared/entities/programming-submission.model';
import { DetailedSubmission } from 'app/openapi/model/detailed-submission';
import { ParticipantUser } from 'app/openapi/model/participant-user';
import { SubmissionResponse } from 'app/openapi/model/submission-response';
import { SubmissionWithComplaint } from 'app/openapi/model/submission-with-complaint';
import { Team } from 'app/exercise/shared/entities/team/team.model';
import { SubmissionType } from 'app/exercise/shared/entities/submission/submission-type.model';

describe('Submission Service', () => {
    let service: SubmissionService;
    let httpMock: HttpTestingController;
    let submission: TextSubmission;

    beforeEach(async () => {
        await TestBed.configureTestingModule({
            providers: [provideHttpClient(), provideHttpClientTesting(), LocalStorageService, SessionStorageService, { provide: TranslateService, useClass: MockTranslateService }],
        }).compileComponents();

        service = TestBed.inject(SubmissionService);
        httpMock = TestBed.inject(HttpTestingController);

        submission = {
            id: 1,
            submitted: true,
            type: SubmissionType.TEST,
            text: 'Test\n\nTest\n\nTest',
            results: [
                {
                    id: 2374,
                    score: 8,
                    rated: true,
                    hasComplaint: false,
                },
            ],
        };

        getLatestSubmissionResult(submission)!.feedbacks = [
            {
                id: 2,
                detailText: 'Feedback',
                credits: 1,
            },
        ];
    });

    it('uses the explicit instructor complaint queue URL', () => {
        service.getSubmissionsWithComplaintsForInstructor(42).subscribe((response) => expect(response).toEqual([]));
        const req = httpMock.expectOne({ url: '/api/exercise/exercises/42/submissions-with-complaints/for-instructor', method: 'GET' });
        req.flush([]);
    });

    afterEach(() => {
        httpMock.verify();
        vi.restoreAllMocks();
    });

    const user = (id: number, name: string): ParticipantUser => ({
        id,
        name,
        login: `login${id}`,
        participantIdentifier: `login${id}`,
        activated: true,
        internal: true,
        testUser: false,
        bot: false,
        deleted: false,
    });

    it('should find all submissions of a given participation', () => {
        const dto: DetailedSubmission = {
            id: 1,
            submitted: true,
            submissionExerciseType: 'file-upload',
            submissionDate: '2022-02-02T12:34:56.789Z',
            filePath: 'answer.pdf',
            results: [{ id: 3, rated: true, exerciseId: 8, completionDate: '2022-02-03T12:00:00Z', assessor: user(4, 'Tutor') }],
            participation: {
                id: 187,
                type: 'student',
                testRun: false,
                attempt: 0,
                student: user(5, 'Student'),
                exercise: {
                    id: 8,
                    type: 'file-upload',
                    exerciseType: 'file-upload',
                    dueDate: '2022-02-02T18:00:00Z',
                    teamMode: false,
                    visibleToStudents: true,
                    allowComplaintsForAutomaticAssessments: false,
                    secondCorrectionEnabled: false,
                },
            },
        };
        let submissions: Submission[] = [];

        service.findAllSubmissionsOfParticipation(187).subscribe((found) => (submissions = found));
        httpMock.expectOne({ url: '/api/exercise/participations/187/submissions', method: 'GET' }).flush([dto]);

        expect(submissions).toHaveLength(1);
        const found = submissions[0];
        expect(found).toBeInstanceOf(FileUploadSubmission);
        expect(found).toMatchObject({ id: 1, submitted: true, filePath: 'answer.pdf', submissionDate: dayjs('2022-02-02T12:34:56.789Z') });
        expect(found.latestResult!.submission).toBe(found);
        expect(found.latestResult).toMatchObject({ id: 3, rated: true, assessor: { name: 'Tutor' }, completionDate: dayjs('2022-02-03T12:00:00Z') });
        expect(found.participation).toMatchObject({ id: 187, student: { name: 'Student' } });
        expect(found.participation!.exercise).toBeInstanceOf(FileUploadExercise);
        expect(found.participation!.exercise!.dueDate).toEqual(dayjs('2022-02-02T18:00:00Z'));
    });

    it('should keep the team of a participation with its members', () => {
        const dto: DetailedSubmission = {
            id: 1,
            submissionExerciseType: 'text',
            participation: { id: 187, type: 'student', testRun: false, attempt: 0, team: { id: 6, name: 'Team Rocket', shortName: 'rocket', students: [user(5, 'Student')] } },
        };
        let submissions: Submission[] = [];

        service.findAllSubmissionsOfParticipation(187).subscribe((found) => (submissions = found));
        httpMock.expectOne({ url: '/api/exercise/participations/187/submissions', method: 'GET' }).flush([dto]);

        const participation: StudentParticipation = submissions[0].participation!;
        expect(participation.team).toBeInstanceOf(Team);
        expect(participation.team).toMatchObject({ id: 6, name: 'Team Rocket', shortName: 'rocket', students: [{ id: 5, name: 'Student' }] });
        expect(participation.student).toBeUndefined();
    });

    it('should open the test run submission for a given exercise', () => {
        const dto: SubmissionResponse = {
            id: 1,
            submissionExerciseType: 'text',
            submitted: false,
            text: 'answer',
            language: 'GERMAN',
            submissionDate: '2022-02-02T12:34:56.789Z',
            participation: { id: 5, type: 'student', testRun: true },
            results: [
                { id: 3, correctionRound: 0 },
                { id: 4, correctionRound: 1, completionDate: '2022-02-03T12:00:00Z' },
            ],
        };
        let submissions: Submission[] = [];

        service.lockTestRunSubmissionsForExercise(42).subscribe((response) => (submissions = response.body!));
        httpMock.expectOne({ url: '/api/exercise/exercises/42/test-run-submissions/lock', method: 'POST' }).flush([dto]);

        expect(submissions).toHaveLength(1);
        expect(submissions[0]).toBeInstanceOf(TextSubmission);
        expect(submissions[0]).toMatchObject({ id: 1, text: 'answer', language: Language.GERMAN, submissionDate: dayjs('2022-02-02T12:34:56.789Z') });
        expect(submissions[0].results).toHaveLength(2);
        expect(submissions[0].results![1]).toMatchObject({ id: 4, correctionRound: 1, completionDate: dayjs('2022-02-03T12:00:00Z') });
        expect(submissions[0].participation).toBeInstanceOf(StudentParticipation);
        expect(submissions[0].participation).toMatchObject({ id: 5, testRun: true });
        expect(submissions[0].submitted).toBe(false);
    });

    it('should handle feedback correction round tag', () => {
        const firstFeedback: Feedback = {
            id: 3,
            detailText: 'Feedback',
            credits: 4,
            type: FeedbackType.MANUAL,
        };

        const secondFeedback: Feedback = {
            id: 4,
            detailText: 'Feedback',
            credits: 4,
            type: FeedbackType.MANUAL,
        };

        const firstRoundResult: Result = {
            id: 3556,
            score: 24,
            rated: true,
            hasComplaint: false,
            correctionRound: 0,
            feedbacks: [firstFeedback],
        };

        const secondRoundResult = submission.results![0];
        secondRoundResult.correctionRound = 1;
        // Prepended on purpose: the round a result belongs to is what decides the comparison, not its position.
        submission.results!.unshift(firstRoundResult);

        expect(secondFeedback.copiedFeedbackId).toBeUndefined();

        const secondRoundFeedbacks = secondRoundResult.feedbacks!;
        secondRoundFeedbacks.push(secondFeedback);

        // Copy checking should not be done for correction round 0.
        service.handleFeedbackCorrectionRoundTag(0, submission);
        expect(secondFeedback.copiedFeedbackId).toBeUndefined();

        // Only the second feedback has identical values to the first one, the other feedback should remain untouched.
        service.handleFeedbackCorrectionRoundTag(1, submission);
        expect(secondRoundFeedbacks[0].copiedFeedbackId).toBeUndefined();
        expect(secondFeedback.copiedFeedbackId).toBe(firstFeedback.id);

        secondFeedback.text = 'Feedback changed';
        // Feedback.text is changed so the Feedback is not a direct copy anymore.
        service.handleFeedbackCorrectionRoundTag(1, submission);
        expect(secondFeedback.copiedFeedbackId).toBeUndefined();
    });

    it('should get submissions with complaints for tutor', () => {
        const submittedTime = '2022-02-03T22:11:33.444Z';
        const dto: SubmissionWithComplaint = {
            submission: {
                id: 1,
                submitted: true,
                submissionExerciseType: 'programming',
                submissionDate: '2022-02-02T12:34:56.789Z',
                participation: {
                    id: 5,
                    type: 'programming',
                    testRun: false,
                    initializationDate: '2022-02-01T12:00:00Z',
                },
                results: [{ id: 2374, assessmentType: 'SEMI_AUTOMATIC', testCaseCount: 10, passedTestCaseCount: 7, codeIssueCount: 3, assessor: { id: 4, name: 'Tutor' } }],
            },
            complaint: { submittedTime, complaintIsAccepted: false, result: { id: 2374, successful: true } },
        };
        let queue: SubmissionWithComplaintDTO[] = [];

        service.getSubmissionsWithComplaintsForTutor(42).subscribe((submissions) => (queue = submissions));
        httpMock.expectOne({ url: '/api/exercise/exercises/42/submissions-with-complaints', method: 'GET' }).flush([dto]);

        expect(queue).toHaveLength(1);
        const { submission: listed, complaint } = queue[0];
        expect(listed).toBeInstanceOf(ProgrammingSubmission);
        expect(listed.submissionDate).toEqual(dayjs('2022-02-02T12:34:56.789Z'));
        expect(listed.participation).toBeInstanceOf(ProgrammingExerciseStudentParticipation);
        expect(dayjs.isDayjs(listed.participation!.initializationDate)).toBe(true);
        expect(listed.latestResult).toMatchObject({ id: 2374, assessmentType: AssessmentType.SEMI_AUTOMATIC, assessor: { name: 'Tutor' } });
        // the server leaves out what it does not know, an unfinished assessment must not become an unsuccessful one
        expect(listed.latestResult!.successful).toBeUndefined();

        expect(complaint.submittedTime).toEqual(dayjs(submittedTime));
        // a rejected complaint must stay rejected: `complaintIsAccepted: false` maps to `accepted: false`, not to undefined
        expect(complaint.accepted).toBe(false);
        // the reduced result of the complaint is what the more feedback request table renders: it needs the
        // programming numbers and the submission of the listed result with the same id
        expect(complaint.result).toMatchObject({ testCaseCount: 10, passedTestCaseCount: 7, codeIssueCount: 3 });
        expect(complaint.result!.submission).toBe(listed);
        // an Athena result is stripped from the listed submission, so `successful` has to survive from the complaint itself
        expect(complaint.result!.successful).toBe(true);
    });
});
