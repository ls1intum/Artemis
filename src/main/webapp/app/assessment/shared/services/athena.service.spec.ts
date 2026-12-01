import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { provideHttpClient } from '@angular/common/http';
import { AthenaService } from 'app/assessment/shared/services/athena.service';
import { ProfileService } from 'app/core/layouts/profiles/shared/profile.service';
import { Exercise } from 'app/exercise/shared/entities/exercise/exercise.model';
import { lastValueFrom } from 'rxjs';
import { Feedback, FeedbackType } from 'app/assessment/shared/entities/feedback.model';
import { ModelingSubmission } from 'app/modeling/shared/entities/modeling-submission.model';
import { ModelingFeedback } from 'app/openapi/model/modeling-feedback';
import { ProgrammingFeedback } from 'app/openapi/model/programming-feedback';
import { TextFeedback } from 'app/openapi/model/text-feedback';
import { TextSubmission } from 'app/text/shared/entities/text-submission.model';
import { TextBlockRef } from 'app/text/shared/entities/text-block-ref.model';
import { MockProfileService } from 'test/helpers/mocks/service/mock-profile.service';
import { AccountService } from 'app/core/auth/account.service';
import { MockAccountService } from 'test/helpers/mocks/service/mock-account.service';
import { LLMSelectionDecision } from 'app/account/user/shared/dto/updateLLMSelectionDecision.dto';
import { SKIP_HTTP_ERROR_ALERT } from 'app/core/interceptor/errorhandler.interceptor';

describe('AthenaService', () => {
    let service: AthenaService;
    let httpMock: HttpTestingController;
    let profileService: ProfileService;
    let accountService: AccountService;

    const gradingCriteria = [
        {
            id: 1,
            title: 'Criterion',
            structuredGradingInstructions: [
                {
                    id: 99,
                    credits: 1,
                    usageCount: 0,
                    instructionDescription: 'Important',
                },
            ],
        },
    ];

    const exerciseBase = {
        id: 10,
        gradingCriteria,
    } as Exercise;

    beforeEach(() => {
        TestBed.configureTestingModule({
            providers: [
                AthenaService,
                provideHttpClient(),
                provideHttpClientTesting(),
                { provide: ProfileService, useClass: MockProfileService },
                { provide: AccountService, useClass: MockAccountService },
            ],
        });

        service = TestBed.inject(AthenaService);
        httpMock = TestBed.inject(HttpTestingController);
        profileService = TestBed.inject(ProfileService);
        accountService = TestBed.inject(AccountService);
        vi.spyOn(profileService, 'isModuleFeatureActive').mockReturnValue(true);
        accountService.userIdentity.set({ selectedLLMUsage: LLMSelectionDecision.CLOUD_AI } as any);
    });

    afterEach(() => {
        httpMock.verify();
        vi.restoreAllMocks();
    });

    it('returns no suggestions without a request when Athena is disabled', async () => {
        vi.mocked(profileService.isModuleFeatureActive).mockReturnValue(false);
        const submission = { id: 11 } as ModelingSubmission;

        await expect(lastValueFrom(service.getTextFeedbackSuggestions(exerciseBase, { id: 5 } as TextSubmission))).resolves.toEqual([]);
        await expect(lastValueFrom(service.getProgrammingFeedbackSuggestions(exerciseBase, 9))).resolves.toEqual([]);
        await expect(lastValueFrom(service.getModelingFeedbackSuggestions(exerciseBase, submission))).resolves.toEqual([]);
        httpMock.expectNone((request) => request.url.includes('/api/athena/'));
    });

    it('propagates an Athena error', async () => {
        const result = lastValueFrom(service.getProgrammingFeedbackSuggestions(exerciseBase, 9));
        const request = httpMock.expectOne('/api/athena/programming-exercises/10/submissions/9/feedback-suggestions');
        // The assessment shows its own error, so the global HTTP alert stays silent.
        expect(request.request.context.get(SKIP_HTTP_ERROR_ALERT)).toBe(true);
        request.flush(null, { status: 503, statusText: 'Service Unavailable' });
        await expect(result).rejects.toMatchObject({ status: 503 });
    });

    it('keeps the global HTTP alert silent for a failed text suggestion request', async () => {
        const result = lastValueFrom(service.getTextFeedbackSuggestions(exerciseBase, { id: 5 } as TextSubmission));
        const request = httpMock.expectOne('/api/athena/text-exercises/10/submissions/5/feedback-suggestions');
        // The text assessment shows its own error, so a second, generic alert must not appear.
        expect(request.request.context.get(SKIP_HTTP_ERROR_ALERT)).toBe(true);
        request.flush(null, { status: 403, statusText: 'Forbidden' });
        await expect(result).rejects.toMatchObject({ status: 403 });
    });

    it('should rehydrate grading instructions for text suggestions', async () => {
        const exercise = { ...exerciseBase, type: 'text' } as Exercise;
        const submission = { id: 5, text: 'Hello World' } as TextSubmission;
        const suggestion = {
            id: 1,
            exerciseId: exercise.id!,
            submissionId: submission.id!,
            title: 'Title',
            description: 'Description',
            credits: 2,
            structuredGradingInstructionId: 99,
        } satisfies TextFeedback;
        const suggestionsPromise = lastValueFrom(service.getTextFeedbackSuggestions(exercise, submission));
        httpMock.expectOne('/api/athena/text-exercises/10/submissions/5/feedback-suggestions').flush([suggestion]);
        const suggestions = await suggestionsPromise;
        const feedback = suggestions[0] as Feedback;

        expect(feedback).toBeDefined();
        expect(feedback.type).toBe(FeedbackType.MANUAL_UNREFERENCED);
        expect(feedback.gradingInstruction?.id).toBe(99);
    });

    it('maps a referenced text suggestion starting at zero to a text block', async () => {
        const exercise = { ...exerciseBase, type: 'text' } as Exercise;
        const submission = { id: 5, text: 'Hello World' } as TextSubmission;
        const suggestion = {
            id: 1,
            exerciseId: exercise.id!,
            submissionId: submission.id!,
            title: 'Title',
            description: 'Description',
            credits: 2,
            structuredGradingInstructionId: 99,
            indexStart: 0,
            indexEnd: 5,
        } satisfies TextFeedback;
        const result = lastValueFrom(service.getTextFeedbackSuggestions(exercise, submission));
        httpMock.expectOne('/api/athena/text-exercises/10/submissions/5/feedback-suggestions').flush([suggestion]);

        const [blockRef] = await result;
        expect(blockRef).toBeInstanceOf(TextBlockRef);
        if (!(blockRef instanceof TextBlockRef)) {
            throw new Error('Expected a referenced text suggestion');
        }
        expect(blockRef.block?.text).toBe('Hello');
        expect(blockRef.block?.id).toBeTruthy();
        expect(blockRef.feedback?.reference).toBe(blockRef.block?.id);
        expect(blockRef.feedback?.credits).toBe(2);
        expect(blockRef.feedback?.gradingInstruction?.id).toBe(99);
    });

    it('should use lineStart fallback when programming suggestion lacks an end line', async () => {
        const exercise = { ...exerciseBase, type: 'programming' } as Exercise;
        const programmingSuggestion = {
            id: 2,
            exerciseId: exercise.id!,
            submissionId: 9,
            title: 'Issue',
            description: 'Fix it',
            credits: 0.5,
            structuredGradingInstructionId: 99,
            filePath: 'src/Main.java',
            lineStart: 4,
        } satisfies ProgrammingFeedback;
        const suggestionsPromise = lastValueFrom(service.getProgrammingFeedbackSuggestions(exercise, 9));
        httpMock.expectOne('/api/athena/programming-exercises/10/submissions/9/feedback-suggestions').flush([programmingSuggestion]);
        const [feedback] = await suggestionsPromise;

        expect(feedback.reference).toBe('file:src/Main.java_line:4');
        expect(feedback.type).toBe(FeedbackType.MANUAL);
        expect(feedback.gradingInstruction?.instructionDescription).toBe('Important');
    });

    it('should mark programming suggestions without location as unreferenced', async () => {
        const exercise = { ...exerciseBase, type: 'programming' } as Exercise;
        const suggestion = {
            id: 3,
            exerciseId: exercise.id!,
            submissionId: 9,
            title: 'Hint',
            description: 'Think about edge cases',
            credits: 1,
            filePath: '',
        } satisfies ProgrammingFeedback;
        const suggestionsPromise = lastValueFrom(service.getProgrammingFeedbackSuggestions(exercise, 9));
        httpMock.expectOne('/api/athena/programming-exercises/10/submissions/9/feedback-suggestions').flush([suggestion]);
        const [feedback] = await suggestionsPromise;

        expect(feedback.type).toBe(FeedbackType.MANUAL_UNREFERENCED);
        expect(feedback.reference).toBeUndefined();
    });

    it('should keep programming suggestion line ranges', async () => {
        const exercise = { ...exerciseBase, type: 'programming' } as Exercise;
        const programmingSuggestion = {
            id: 2,
            exerciseId: exercise.id!,
            submissionId: 9,
            title: 'Issue',
            description: 'Fix it',
            credits: 0.5,
            structuredGradingInstructionId: 99,
            filePath: 'src/Main.java',
            lineStart: 11,
            lineEnd: 13,
        } satisfies ProgrammingFeedback;
        const suggestionsPromise = lastValueFrom(service.getProgrammingFeedbackSuggestions(exercise, 9));
        httpMock.expectOne('/api/athena/programming-exercises/10/submissions/9/feedback-suggestions').flush([programmingSuggestion]);
        const [feedback] = await suggestionsPromise;

        expect(feedback.reference).toBe('file:src/Main.java_line:11-13');
        expect(feedback.type).toBe(FeedbackType.MANUAL);
    });

    it.each([4, 2, -1, 4.5])('should fall back to the valid start line for invalid line end %s', async (lineEnd) => {
        const exercise = { ...exerciseBase, type: 'programming' } as Exercise;
        const suggestion = {
            id: 2,
            exerciseId: exercise.id!,
            submissionId: 9,
            title: 'Issue',
            description: 'Fix it',
            credits: 0.5,
            structuredGradingInstructionId: 99,
            filePath: 'src/Main.java',
            lineStart: 4,
            lineEnd: lineEnd,
        } satisfies ProgrammingFeedback;
        const suggestionsPromise = lastValueFrom(service.getProgrammingFeedbackSuggestions(exercise, 9));
        httpMock.expectOne('/api/athena/programming-exercises/10/submissions/9/feedback-suggestions').flush([suggestion]);
        const [feedback] = await suggestionsPromise;

        expect(feedback.reference).toBe('file:src/Main.java_line:4');
        expect(feedback.type).toBe(FeedbackType.MANUAL);
    });

    it('should mark programming suggestions without a start line as unreferenced', async () => {
        const exercise = { ...exerciseBase, type: 'programming' } as Exercise;
        const suggestion = {
            id: 3,
            exerciseId: exercise.id!,
            submissionId: 9,
            title: 'Hint',
            description: 'Think about edge cases',
            credits: 1,
            filePath: 'src/Main.java',
            lineEnd: 13,
        } satisfies ProgrammingFeedback;
        const suggestionsPromise = lastValueFrom(service.getProgrammingFeedbackSuggestions(exercise, 9));
        httpMock.expectOne('/api/athena/programming-exercises/10/submissions/9/feedback-suggestions').flush([suggestion]);
        const [feedback] = await suggestionsPromise;

        expect(feedback.type).toBe(FeedbackType.MANUAL_UNREFERENCED);
        expect(feedback.reference).toBeUndefined();
    });

    it('should reference the first line of a file, since Athena numbers lines from 0', async () => {
        const exercise = { ...exerciseBase, type: 'programming' } as Exercise;
        const suggestion = {
            id: 3,
            exerciseId: exercise.id!,
            submissionId: 9,
            title: 'Hint',
            description: 'Add a package declaration',
            credits: 1,
            filePath: 'src/Main.java',
            lineStart: 0,
        } satisfies ProgrammingFeedback;
        const suggestionsPromise = lastValueFrom(service.getProgrammingFeedbackSuggestions(exercise, 9));
        httpMock.expectOne('/api/athena/programming-exercises/10/submissions/9/feedback-suggestions').flush([suggestion]);
        const [feedback] = await suggestionsPromise;

        expect(feedback.type).toBe(FeedbackType.MANUAL);
        expect(feedback.reference).toBe('file:src/Main.java_line:0');
    });

    it.each([-1, 1.5])('should mark programming suggestions with invalid start line %s as unreferenced', async (lineStart) => {
        const exercise = { ...exerciseBase, type: 'programming' } as Exercise;
        const suggestion = {
            id: 3,
            exerciseId: exercise.id!,
            submissionId: 9,
            title: 'Hint',
            description: 'Think about edge cases',
            credits: 1,
            filePath: 'src/Main.java',
            lineStart: lineStart,
            lineEnd: 13,
        } satisfies ProgrammingFeedback;
        const suggestionsPromise = lastValueFrom(service.getProgrammingFeedbackSuggestions(exercise, 9));
        httpMock.expectOne('/api/athena/programming-exercises/10/submissions/9/feedback-suggestions').flush([suggestion]);
        const [feedback] = await suggestionsPromise;

        expect(feedback.type).toBe(FeedbackType.MANUAL_UNREFERENCED);
        expect(feedback.reference).toBeUndefined();
    });

    it('should split modeling references into type and id and expose positivity', async () => {
        const exercise = { ...exerciseBase, type: 'modeling' } as Exercise;
        const modelingSuggestion = {
            id: 4,
            exerciseId: exercise.id!,
            submissionId: 11,
            title: 'Model',
            description: 'Looks good',
            credits: 2,
            structuredGradingInstructionId: 99,
            reference: 'element:123',
        } satisfies ModelingFeedback;
        const submission = { id: 11 } as ModelingSubmission;
        const suggestionsPromise = lastValueFrom(service.getModelingFeedbackSuggestions(exercise, submission));
        httpMock.expectOne('/api/athena/modeling-exercises/10/submissions/11/feedback-suggestions').flush([modelingSuggestion]);
        const [feedback] = await suggestionsPromise;

        expect(feedback.type).toBe(FeedbackType.AUTOMATIC);
        expect(feedback.reference).toBe('element:123');
        expect(feedback.referenceType).toBe('element');
        expect(feedback.referenceId).toBe('123');
        expect(feedback.positive).toBe(true);
        expect(feedback.gradingInstruction?.id).toBe(99);
    });

    it('should fallback to suggestion metadata when modeling reference is missing', async () => {
        const exercise = { ...exerciseBase, type: 'modeling' } as Exercise;
        const modelingSuggestion = { id: 5, exerciseId: exercise.id!, submissionId: 11, title: 'Model', description: 'Needs work', credits: 0 } satisfies ModelingFeedback;
        const submission = { id: 11 } as ModelingSubmission;
        const suggestionsPromise = lastValueFrom(service.getModelingFeedbackSuggestions(exercise, submission));
        httpMock.expectOne('/api/athena/modeling-exercises/10/submissions/11/feedback-suggestions').flush([modelingSuggestion]);
        const [feedback] = await suggestionsPromise;

        expect(feedback.type).toBe(FeedbackType.MANUAL_UNREFERENCED);
        expect(feedback.text).toBe('FeedbackSuggestion:accepted:Model');
        expect(feedback.detailText).toBe('Needs work');
        expect(feedback.reference).toBeUndefined();
    });

    describe('assessor AI Experience gating', () => {
        it('should not request text feedback suggestions when the assessor has not accepted AI usage', async () => {
            accountService.userIdentity.set({ selectedLLMUsage: LLMSelectionDecision.NO_AI } as any);
            const exercise = { ...exerciseBase, type: 'text' } as Exercise;
            const submission = { id: 5, text: 'Hello World' } as TextSubmission;

            const suggestions = await lastValueFrom(service.getTextFeedbackSuggestions(exercise, submission));

            httpMock.expectNone('/api/athena/text-exercises/10/submissions/5/feedback-suggestions');
            expect(suggestions).toEqual([]);
        });

        it('should not request programming feedback suggestions when the assessor has no AI Experience decision yet', async () => {
            accountService.userIdentity.set({ selectedLLMUsage: undefined } as any);
            const exercise = { ...exerciseBase, type: 'programming' } as Exercise;

            const suggestions = await lastValueFrom(service.getProgrammingFeedbackSuggestions(exercise, 9));

            httpMock.expectNone('/api/athena/programming-exercises/10/submissions/9/feedback-suggestions');
            expect(suggestions).toEqual([]);
        });

        it('should not request modeling feedback suggestions when the assessor has not accepted AI usage', async () => {
            accountService.userIdentity.set({ selectedLLMUsage: LLMSelectionDecision.NO_AI } as any);
            const exercise = { ...exerciseBase, type: 'modeling' } as Exercise;
            const submission = { id: 11 } as ModelingSubmission;

            const suggestions = await lastValueFrom(service.getModelingFeedbackSuggestions(exercise, submission));

            httpMock.expectNone('/api/athena/modeling-exercises/10/submissions/11/feedback-suggestions');
            expect(suggestions).toEqual([]);
        });

        it('should request feedback suggestions when the assessor has accepted local AI usage', async () => {
            accountService.userIdentity.set({ selectedLLMUsage: LLMSelectionDecision.LOCAL_AI } as any);
            const exercise = { ...exerciseBase, type: 'text' } as Exercise;
            const submission = { id: 5, text: 'Hello World' } as TextSubmission;

            const suggestionsPromise = lastValueFrom(service.getTextFeedbackSuggestions(exercise, submission));
            httpMock.expectOne('/api/athena/text-exercises/10/submissions/5/feedback-suggestions').flush([]);

            expect(await suggestionsPromise).toEqual([]);
        });
    });
});
