import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { By } from '@angular/platform-browser';
import { HttpErrorResponse, provideHttpClient } from '@angular/common/http';
import { BehaviorSubject, of, throwError } from 'rxjs';
import dayjs from 'dayjs/esm';

import { ExamRequestAiFeedbackButtonComponent } from 'app/exam/overview/summary/exam-request-ai-feedback-button/exam-request-ai-feedback-button.component';
import { ExamParticipationService } from 'app/exam/overview/services/exam-participation.service';
import { ProfileService } from 'app/core/layouts/profiles/shared/profile.service';
import { AccountService } from 'app/core/auth/account.service';
import { UserService } from 'app/account/user/shared/user.service';
import { ParticipationWebsocketService } from 'app/course/shared/services/participation-websocket.service';
import { TranslateService } from '@ngx-translate/core';
import { AssessmentType } from 'app/assessment/shared/entities/assessment-type.model';
import { LLMSelectionDecision, LLM_MODAL_DISMISSED } from 'app/account/user/shared/dto/updateLLMSelectionDecision.dto';
import { LLMSelectionModalService } from 'app/logos/llm-selection-popup.service';
import { Result } from 'app/exercise/shared/entities/result/result.model';
import { StudentExam } from 'app/exam/shared/entities/student-exam.model';
import { Exam } from 'app/exam/shared/entities/exam.model';
import { ExerciseGroup } from 'app/exam/shared/entities/exercise-group.model';
import { ExerciseType } from 'app/exercise/shared/entities/exercise/exercise.model';
import { StudentParticipation } from 'app/exercise/shared/entities/participation/student-participation.model';
import { TextExercise } from 'app/text/shared/entities/text-exercise.model';
import { TextSubmission } from 'app/text/shared/entities/text-submission.model';
import { ModelingSubmission } from 'app/modeling/shared/entities/modeling-submission.model';
import { QuizExercise } from 'app/quiz/shared/entities/quiz-exercise.model';
import { QuizSubmission } from 'app/quiz/shared/entities/quiz-submission.model';
import { Course } from 'app/course/shared/entities/course.model';
import { User } from 'app/account/user/user.model';

import { MockExamParticipationService } from 'test/helpers/mocks/service/mock-exam-participation.service';
import { MockProfileService } from 'test/helpers/mocks/service/mock-profile.service';
import { MockAccountService } from 'test/helpers/mocks/service/mock-account.service';
import { MockParticipationWebsocketService } from 'test/helpers/mocks/service/mock-participation-websocket.service';
import { MockTranslateService } from 'test/helpers/mocks/service/mock-translate.service';
import { ExamMode } from 'app/exam/shared/entities/exam-mode.model';

describe('ExamRequestAiFeedbackButtonComponent', () => {
    let fixture: ComponentFixture<ExamRequestAiFeedbackButtonComponent>;
    let component: ExamRequestAiFeedbackButtonComponent;
    let examParticipationService: ExamParticipationService;

    const user = { id: 1, name: 'Test User' } as User;
    const course = { id: 1, accuracyOfScores: 2, athenaFormativeFeedbackEnabled: true } as Course;

    const exam = { id: 1, title: 'ExamForTesting', examMode: ExamMode.REAL, course } as Exam;
    const practiceExam = { id: 2, title: 'PracticeExam for Testing', examMode: ExamMode.PRACTICE, course } as Exam;
    const exerciseGroup = { exam, title: 'exercise group' } as ExerciseGroup;

    const textSubmission = { id: 1, submitted: true } as TextSubmission;
    const textParticipation = { id: 1, student: user, submissions: [textSubmission] } as StudentParticipation;
    const textExercise = {
        id: 1,
        type: ExerciseType.TEXT,
        studentParticipations: [textParticipation],
        exerciseGroup,
    } as TextExercise;

    const studentExam = { id: 1, exam, user, exercises: [textExercise] } as StudentExam;
    const studentExamForPracticeExam = { id: 2, exam: practiceExam, user, exercises: [textExercise] } as StudentExam;

    const feedbackRequestedKey = `artemis_exam_ai_feedback_requested_${studentExamForPracticeExam.id}`;

    beforeEach(async () => {
        await TestBed.configureTestingModule({
            imports: [ExamRequestAiFeedbackButtonComponent],
            providers: [
                { provide: ExamParticipationService, useClass: MockExamParticipationService },
                { provide: ProfileService, useClass: MockProfileService },
                { provide: AccountService, useClass: MockAccountService },
                { provide: UserService, useValue: { updateLLMSelectionDecision: vi.fn().mockReturnValue(of(undefined)) } },
                { provide: ParticipationWebsocketService, useClass: MockParticipationWebsocketService },
                { provide: TranslateService, useClass: MockTranslateService },
                provideHttpClient(),
            ],
        }).compileComponents();

        fixture = TestBed.createComponent(ExamRequestAiFeedbackButtonComponent);
        component = fixture.componentInstance;
        examParticipationService = TestBed.inject(ExamParticipationService);

        fixture.componentRef.setInput('courseId', 1);
        fixture.componentRef.setInput('studentExam', studentExam);
        fixture.componentRef.setInput('practiceExamConduction', false);
    });

    afterEach(() => {
        localStorage.removeItem(feedbackRequestedKey);
        vi.restoreAllMocks();
    });

    function setStudentExam(exam: StudentExam): void {
        fixture.componentRef.setInput('studentExam', exam);
    }

    function withOverrides<T>(base: T, overrides: Partial<T>): T {
        return Object.assign({}, base, overrides) as T;
    }

    function enableAthena(): void {
        const profileService = TestBed.inject(ProfileService);
        vi.spyOn(profileService, 'isModuleFeatureActive').mockReturnValue(true);
    }

    function mockUserIdentity(userId: number): void {
        const identity = new User();
        identity.id = userId;
        identity.selectedLLMUsage = LLMSelectionDecision.CLOUD_AI;
        vi.spyOn(TestBed.inject(AccountService), 'userIdentity').mockReturnValue(identity);
    }

    function acceptLLMUsage(): void {
        const accountService = TestBed.inject(AccountService);
        vi.spyOn(accountService, 'userIdentity').mockReturnValue({ selectedLLMUsage: LLMSelectionDecision.CLOUD_AI } as any);
    }

    describe('button visibility and behavior', () => {
        it('should show the button for a submitted test exam when Athena is active', () => {
            enableAthena();
            acceptLLMUsage();

            setStudentExam(withOverrides(studentExamForPracticeExam, { submitted: true }));
            fixture.detectChanges();

            const button = fixture.debugElement.query(By.css('#requestAIFeedbackButton'));
            expect(button).not.toBeNull();
        });

        it('should render a small button that the title row lays out itself instead of floating it', () => {
            enableAthena();
            acceptLLMUsage();

            setStudentExam(withOverrides(studentExamForPracticeExam, { submitted: true }));
            fixture.detectChanges();

            const button: HTMLElement = fixture.debugElement.query(By.css('#requestAIFeedbackButton')).nativeElement;
            // the small size keeps the page-level button at 34px, below the 40px of the title row it sits in
            expect(button.classList).toContain('tumaet:text-sm');
            expect(button.classList).not.toContain('tumaet:text-base');
            // a float and an extra right margin would put it 8px off the right edge and 16px away from the next button
            expect(button.classList).not.toContain('float-right');
            expect(button.classList).not.toContain('mr-2!');
        });

        it('should hide the button for a real exam', () => {
            enableAthena();

            setStudentExam(withOverrides(studentExam, { submitted: true }));
            fixture.detectChanges();

            const button = fixture.debugElement.query(By.css('#requestAIFeedbackButton'));
            expect(button).toBeNull();
        });

        it('should show the button for a submitted test run of a real exam owned by the current user', () => {
            enableAthena();
            mockUserIdentity(user.id!);

            setStudentExam(withOverrides(studentExam, { submitted: true, testRun: true }));
            fixture.detectChanges();

            const button = fixture.debugElement.query(By.css('#requestAIFeedbackButton'));
            expect(button).not.toBeNull();
        });

        it('should hide the button for a test run of another user', () => {
            enableAthena();
            mockUserIdentity(user.id! + 1);

            setStudentExam(withOverrides(studentExam, { submitted: true, testRun: true }));
            fixture.detectChanges();

            const button = fixture.debugElement.query(By.css('#requestAIFeedbackButton'));
            expect(button).toBeNull();
        });

        it('should hide the button when course-level Athena feedback is disabled', () => {
            enableAthena();

            const courseWithoutAthena = { id: 1, accuracyOfScores: 2 } as Course;
            const examWithoutAthena = { ...practiceExam, course: courseWithoutAthena };
            setStudentExam(withOverrides(studentExamForPracticeExam, { submitted: true, exam: examWithoutAthena }));
            fixture.detectChanges();

            const button = fixture.debugElement.query(By.css('#requestAIFeedbackButton'));
            expect(button).toBeNull();
        });

        it('should hide the button when Athena is not active', () => {
            const profileService = TestBed.inject(ProfileService);
            vi.spyOn(profileService, 'isModuleFeatureActive').mockReturnValue(false);

            setStudentExam(withOverrides(studentExamForPracticeExam, { submitted: true }));
            fixture.detectChanges();

            const button = fixture.debugElement.query(By.css('#requestAIFeedbackButton'));
            expect(button).toBeNull();
        });

        it('should disable the button while feedback is being requested', () => {
            enableAthena();
            acceptLLMUsage();

            setStudentExam(withOverrides(studentExamForPracticeExam, { submitted: true }));
            fixture.detectChanges();
            component.isRequestingFeedback.set(true);
            fixture.detectChanges();

            const button = fixture.debugElement.query(By.css('#requestAIFeedbackButton'));
            expect(button.nativeElement.disabled).toBe(true);
        });

        it('should call examParticipationService.requestAthenaFeedback on click', () => {
            enableAthena();
            acceptLLMUsage();

            const requestSpy = vi.spyOn(examParticipationService, 'requestAthenaFeedback').mockReturnValue(of(undefined));

            setStudentExam(withOverrides(studentExamForPracticeExam, { submitted: true }));
            fixture.detectChanges();

            const button = fixture.debugElement.query(By.css('#requestAIFeedbackButton'));
            button.nativeElement.click();

            expect(requestSpy).toHaveBeenCalledOnce();
            expect(component.feedbackRequested()).toBe(true);
            expect(component.isRequestingFeedback()).toBe(false);
            expect(localStorage.getItem(feedbackRequestedKey)).toBe('true');
        });

        it('should start with the button disabled when local storage says feedback was already requested', () => {
            localStorage.setItem(feedbackRequestedKey, 'true');

            enableAthena();
            acceptLLMUsage();

            setStudentExam(withOverrides(studentExamForPracticeExam, { submitted: true }));
            fixture.detectChanges();

            const button = fixture.debugElement.query(By.css('#requestAIFeedbackButton'));
            expect(component.feedbackRequested()).toBe(true);
            expect(button.nativeElement.disabled).toBe(true);
        });

        it('should not persist to local storage when the feedback request fails', () => {
            enableAthena();
            acceptLLMUsage();

            vi.spyOn(examParticipationService, 'requestAthenaFeedback').mockReturnValue(throwError(() => new HttpErrorResponse({ status: 400 })));

            setStudentExam(withOverrides(studentExamForPracticeExam, { submitted: true }));
            fixture.detectChanges();

            const button = fixture.debugElement.query(By.css('#requestAIFeedbackButton'));
            button.nativeElement.click();

            expect(localStorage.getItem(feedbackRequestedKey)).toBeNull();
        });

        it('should handle error when feedback request fails', () => {
            enableAthena();
            acceptLLMUsage();

            vi.spyOn(examParticipationService, 'requestAthenaFeedback').mockReturnValue(throwError(() => new HttpErrorResponse({ status: 400 })));

            setStudentExam(withOverrides(studentExamForPracticeExam, { submitted: true }));
            fixture.detectChanges();

            const button = fixture.debugElement.query(By.css('#requestAIFeedbackButton'));
            button.nativeElement.click();

            expect(component.feedbackRequested()).toBe(false);
            expect(component.isRequestingFeedback()).toBe(false);
        });
    });

    describe('loadAthenaFeedbackUsage', () => {
        const athenaUsage = { used: 3, limit: 10 };

        it('should fetch usage and populate used/limit for a submitted test exam', () => {
            enableAthena();
            const usageSpy = vi.spyOn(examParticipationService, 'getAthenaFeedbackUsage').mockReturnValue(of(athenaUsage));

            setStudentExam(withOverrides(studentExamForPracticeExam, { submitted: true }));
            fixture.detectChanges();

            expect(usageSpy).toHaveBeenCalledOnce();
            expect(usageSpy).toHaveBeenCalledWith(1, studentExamForPracticeExam.exam!.id, studentExamForPracticeExam.id);
            expect(component.athenaFeedbackUsed()).toBe(3);
            expect(component.athenaFeedbackLimit()).toBe(10);
        });

        it('should treat used = 0 as a real value (not undefined) and keep the button enabled', () => {
            enableAthena();
            acceptLLMUsage();
            vi.spyOn(examParticipationService, 'getAthenaFeedbackUsage').mockReturnValue(of({ used: 0, limit: 10 }));

            setStudentExam(withOverrides(studentExamForPracticeExam, { submitted: true }));
            fixture.detectChanges();

            expect(component.athenaFeedbackUsed()).toBe(0);
            expect(component.athenaFeedbackUsed()).not.toBeUndefined();
            expect(component.athenaFeedbackLimit()).toBe(10);

            const button = fixture.debugElement.query(By.css('#requestAIFeedbackButton'));
            expect(button).not.toBeNull();
            expect(button.nativeElement.disabled).toBe(false);
        });

        it('should skip fetching usage for a real (non-test) exam', () => {
            enableAthena();
            const usageSpy = vi.spyOn(examParticipationService, 'getAthenaFeedbackUsage');

            setStudentExam(withOverrides(studentExam, { submitted: true }));
            fixture.detectChanges();

            expect(usageSpy).not.toHaveBeenCalled();
        });

        it('should skip fetching usage when Athena is not active', () => {
            const profileService = TestBed.inject(ProfileService);
            vi.spyOn(profileService, 'isModuleFeatureActive').mockReturnValue(false);
            const usageSpy = vi.spyOn(examParticipationService, 'getAthenaFeedbackUsage');

            setStudentExam(withOverrides(studentExamForPracticeExam, { submitted: true }));
            fixture.detectChanges();

            expect(usageSpy).not.toHaveBeenCalled();
        });

        it('should skip fetching usage for an unsubmitted test exam (still in conduction)', () => {
            enableAthena();
            const usageSpy = vi.spyOn(examParticipationService, 'getAthenaFeedbackUsage');

            setStudentExam(withOverrides(studentExamForPracticeExam, { submitted: false }));
            fixture.detectChanges();

            expect(usageSpy).not.toHaveBeenCalled();
        });

        it('leaves usage as loaded from the server, unaffected by later handleAthenaResult calls', () => {
            enableAthena();
            vi.spyOn(examParticipationService, 'getAthenaFeedbackUsage').mockReturnValue(of(athenaUsage));

            const athenaTextSubmission = {
                id: 1,
                submitted: true,
                submissionDate: dayjs(),
                results: [{ assessmentType: AssessmentType.AUTOMATIC_ATHENA, rated: true } as Result],
            } as TextSubmission;
            const athenaTextParticipation = { id: 1, student: user, submissions: [athenaTextSubmission] } as StudentParticipation;
            const athenaTextExercise = {
                id: 1,
                type: ExerciseType.TEXT,
                studentParticipations: [athenaTextParticipation],
                exerciseGroup,
            } as TextExercise;

            setStudentExam(withOverrides(studentExamForPracticeExam, { submitted: true, exercises: [athenaTextExercise] }));
            fixture.detectChanges();

            // Usage is reservation-based on the server; handleAthenaResult only tracks per-exercise completion for the
            // spinner and must never touch athenaFeedbackUsed.
            (component as any).handleAthenaResult({ successful: true, completionDate: dayjs(), assessmentType: AssessmentType.AUTOMATIC_ATHENA } as Result, 1);
            expect(component.athenaFeedbackUsed()).toBe(3);
        });
    });

    describe('LLM selection modal', () => {
        function setupForModal(): { llmModalService: LLMSelectionModalService; userService: UserService; requestSpy: ReturnType<typeof vi.spyOn> } {
            enableAthena();
            vi.spyOn(examParticipationService, 'getAthenaFeedbackUsage').mockReturnValue(of({ used: 0, limit: 10 }));
            const requestSpy = vi.spyOn(examParticipationService, 'requestAthenaFeedback').mockReturnValue(of(undefined));

            setStudentExam(withOverrides(studentExamForPracticeExam, { submitted: true }));
            fixture.detectChanges();

            return {
                llmModalService: TestBed.inject(LLMSelectionModalService),
                userService: TestBed.inject(UserService),
                requestSpy,
            };
        }

        it('should trigger the feedback request when the user picks LOCAL_AI in the modal', async () => {
            const { llmModalService, userService, requestSpy } = setupForModal();
            vi.spyOn(llmModalService, 'open').mockResolvedValue(LLMSelectionDecision.LOCAL_AI);
            const updateSpy = vi.spyOn(userService, 'updateLLMSelectionDecision').mockReturnValue(of(undefined) as any);

            await component.requestAIFeedback();

            expect(updateSpy).toHaveBeenCalledWith(LLMSelectionDecision.LOCAL_AI);
            expect(component.hasUserAcceptedLLMUsage()).toBe(true);
            expect(requestSpy).toHaveBeenCalledOnce();
        });

        it('should trigger the feedback request when the user picks CLOUD_AI in the modal', async () => {
            const { llmModalService, userService, requestSpy } = setupForModal();
            vi.spyOn(llmModalService, 'open').mockResolvedValue(LLMSelectionDecision.CLOUD_AI);
            const updateSpy = vi.spyOn(userService, 'updateLLMSelectionDecision').mockReturnValue(of(undefined) as any);

            await component.requestAIFeedback();

            expect(updateSpy).toHaveBeenCalledWith(LLMSelectionDecision.CLOUD_AI);
            expect(component.hasUserAcceptedLLMUsage()).toBe(true);
            expect(requestSpy).toHaveBeenCalledOnce();
        });

        it('should not trigger the feedback request when the user picks NO_AI', async () => {
            const { llmModalService, userService, requestSpy } = setupForModal();
            vi.spyOn(llmModalService, 'open').mockResolvedValue(LLMSelectionDecision.NO_AI);
            const updateSpy = vi.spyOn(userService, 'updateLLMSelectionDecision').mockReturnValue(of(undefined) as any);

            await component.requestAIFeedback();

            expect(updateSpy).toHaveBeenCalledWith(LLMSelectionDecision.NO_AI);
            expect(component.hasUserAcceptedLLMUsage()).toBe(false);
            expect(requestSpy).not.toHaveBeenCalled();
        });

        it('should accept LOCAL_AI from previously-stored user identity without showing the modal', () => {
            enableAthena();
            const accountService = TestBed.inject(AccountService);
            vi.spyOn(accountService, 'userIdentity').mockReturnValue({ selectedLLMUsage: LLMSelectionDecision.LOCAL_AI } as any);

            setStudentExam(withOverrides(studentExamForPracticeExam, { submitted: true }));
            fixture.detectChanges();

            expect(component.hasUserAcceptedLLMUsage()).toBe(true);
        });

        it('should do nothing when the modal is dismissed', async () => {
            const { llmModalService, userService, requestSpy } = setupForModal();
            vi.spyOn(llmModalService, 'open').mockResolvedValue(LLM_MODAL_DISMISSED);
            const updateSpy = vi.spyOn(userService, 'updateLLMSelectionDecision');

            await component.requestAIFeedback();

            expect(updateSpy).not.toHaveBeenCalled();
            expect(requestSpy).not.toHaveBeenCalled();
        });
    });

    describe('handleAthenaResult', () => {
        // Usage counts reservations on the server, set as soon as a request is accepted - not once generation
        // completes - so handleAthenaResult only tracks per-exercise completion for the spinner and must never
        // touch athenaFeedbackUsed itself (see the `refreshAthenaFeedbackUsage` tests for how usage is kept in sync).

        it('marks the exercise as resolved for a successful result', () => {
            component.athenaFeedbackUsed.set(1);

            (component as any).handleAthenaResult({ successful: true, completionDate: dayjs(), assessmentType: AssessmentType.AUTOMATIC_ATHENA } as Result, 42);

            expect(component.receivedAthenaResultExerciseIds().has(42)).toBe(true);
            expect(component.athenaFeedbackUsed()).toBe(1);
        });

        it('marks the exercise as resolved when the result is final, even on failure', () => {
            component.athenaFeedbackUsed.set(1);

            (component as any).handleAthenaResult({ successful: false, completionDate: undefined, assessmentType: AssessmentType.AUTOMATIC_ATHENA } as Result, 42);

            expect(component.receivedAthenaResultExerciseIds().has(42)).toBe(true);
            expect(component.athenaFeedbackUsed()).toBe(1);
        });

        it('ignores in-progress broadcasts (successful=null/undefined)', () => {
            component.athenaFeedbackUsed.set(1);

            (component as any).handleAthenaResult({ successful: undefined, completionDate: undefined, assessmentType: AssessmentType.AUTOMATIC_ATHENA } as Result, 42);

            expect(component.receivedAthenaResultExerciseIds().has(42)).toBe(false);
            expect(component.athenaFeedbackUsed()).toBe(1);
        });

        it('ignores a final result with no exerciseId', () => {
            component.athenaFeedbackUsed.set(1);

            (component as any).handleAthenaResult({ successful: true, completionDate: dayjs(), assessmentType: AssessmentType.AUTOMATIC_ATHENA } as Result);

            expect(component.receivedAthenaResultExerciseIds().size).toBe(0);
            expect(component.athenaFeedbackUsed()).toBe(1);
        });
    });

    describe('eligibleExerciseIds (empty submission filter)', () => {
        it('excludes text exercises whose latest submission has no text', () => {
            enableAthena();
            vi.spyOn(examParticipationService, 'getAthenaFeedbackUsage').mockReturnValue(of({ used: 0, limit: 10 }));

            setStudentExam(withOverrides(studentExamForPracticeExam, { submitted: true, exercises: [textExercise] }));
            fixture.detectChanges();
            // Simulate a post-click state to exercise the spinner gate.
            component.feedbackRequested.set(true);

            // textSubmission in the shared fixture has no `text` field set → filtered out → no eligibles
            // → hasAllAthenaResultsForCurrentAttempt resolves to true (nothing to wait for) so the spinner
            // doesn't get stuck on a result the server will never emit.
            expect(component.hasAllAthenaResultsForCurrentAttempt()).toBe(true);
            expect(component.isGenerating()).toBe(false);
        });

        it('includes a text exercise once its latest submission has text', () => {
            enableAthena();
            vi.spyOn(examParticipationService, 'getAthenaFeedbackUsage').mockReturnValue(of({ used: 0, limit: 10 }));

            const filledSubmission = { id: 1, submitted: true, text: 'student answer' } as TextSubmission;
            const filledParticipation = { id: 1, student: user, submissions: [filledSubmission] } as StudentParticipation;
            const filledExercise = {
                id: 1,
                type: ExerciseType.TEXT,
                studentParticipations: [filledParticipation],
                exerciseGroup,
            } as TextExercise;

            setStudentExam(withOverrides(studentExamForPracticeExam, { submitted: true, exercises: [filledExercise] }));
            fixture.detectChanges();
            component.feedbackRequested.set(true);

            // One eligible exercise, no result yet → spinner active.
            expect(component.hasAllAthenaResultsForCurrentAttempt()).toBe(false);
            expect(component.isGenerating()).toBe(true);
        });
    });

    describe('hasAnyAthenaResultForCurrentAttempt', () => {
        it('should return false when no participations have Athena results', () => {
            setStudentExam(studentExamForPracticeExam);
            expect(component.hasAnyAthenaResultForCurrentAttempt()).toBe(false);
        });

        it('should return true when a text participation has an Athena result on its latest submission', () => {
            const submissionWithAthena = {
                id: 10,
                submitted: true,
                submissionDate: dayjs(),
                results: [{ assessmentType: AssessmentType.AUTOMATIC_ATHENA, rated: true } as Result],
            } as TextSubmission;
            const participation = { id: 42, student: user, submissions: [submissionWithAthena] } as StudentParticipation;
            const exercise = { id: 99, type: ExerciseType.TEXT, studentParticipations: [participation], exerciseGroup } as TextExercise;

            setStudentExam(withOverrides(studentExamForPracticeExam, { exercises: [exercise] }));
            expect(component.hasAnyAthenaResultForCurrentAttempt()).toBe(true);
        });

        it('should ignore Athena results on quiz or programming exercises', () => {
            const quizSubmissionWithAthena = { id: 11, results: [{ assessmentType: AssessmentType.AUTOMATIC_ATHENA, rated: true } as Result] } as QuizSubmission;
            const quizParticipationWithAthena = { id: 42, student: user, submissions: [quizSubmissionWithAthena] } as StudentParticipation;
            const quizExerciseWithAthena = {
                id: 99,
                type: ExerciseType.QUIZ,
                studentParticipations: [quizParticipationWithAthena],
                exerciseGroup,
            } as QuizExercise;

            setStudentExam(withOverrides(studentExamForPracticeExam, { exercises: [quizExerciseWithAthena] }));
            expect(component.hasAnyAthenaResultForCurrentAttempt()).toBe(false);
        });
    });

    describe('isGenerating spinner state', () => {
        const nonEmptyTextSubmission = { id: 1, submitted: true, text: 'student answer' } as TextSubmission;
        const nonEmptyTextParticipation = { id: 1, student: user, submissions: [nonEmptyTextSubmission] } as StudentParticipation;
        const nonEmptyTextExercise = {
            id: 1,
            type: ExerciseType.TEXT,
            studentParticipations: [nonEmptyTextParticipation],
            exerciseGroup,
        } as TextExercise;
        const modelingSubmission = { id: 5, submitted: true, model: '{"version":"3.0.0","type":"ClassDiagram","elements":{"a":{}}}' } as ModelingSubmission;
        const modelingExercise = {
            id: 2,
            type: ExerciseType.MODELING,
            studentParticipations: [{ id: 2, student: user, submissions: [modelingSubmission] } as StudentParticipation],
            exerciseGroup,
        } as TextExercise;

        function configureMultiExercise(): BehaviorSubject<Result | undefined>[] {
            enableAthena();
            acceptLLMUsage();
            vi.spyOn(examParticipationService, 'getAthenaFeedbackUsage').mockReturnValue(of({ used: 0, limit: 10 }));
            vi.spyOn(examParticipationService, 'requestAthenaFeedback').mockReturnValue(of(undefined));

            const textSubject = new BehaviorSubject<Result | undefined>(undefined);
            const modelingSubject = new BehaviorSubject<Result | undefined>(undefined);
            const websocketService = TestBed.inject(ParticipationWebsocketService);
            vi.spyOn(websocketService, 'subscribeForLatestResultOfParticipation').mockImplementation((participationId: number) => {
                return participationId === nonEmptyTextParticipation.id! ? textSubject : modelingSubject;
            });

            setStudentExam(withOverrides(studentExamForPracticeExam, { submitted: true, exercises: [nonEmptyTextExercise, modelingExercise] }));
            fixture.detectChanges();
            return [textSubject, modelingSubject];
        }

        it('keeps spinning after the POST resolves while results are still pending', () => {
            const [textSubject] = configureMultiExercise();
            fixture.detectChanges();

            const button = fixture.debugElement.query(By.css('#requestAIFeedbackButton'));
            button.nativeElement.click();
            fixture.detectChanges();

            // Synchronous mock observable already completed → isRequestingFeedback is false again.
            expect(component.isRequestingFeedback()).toBe(false);
            expect(component.feedbackRequested()).toBe(true);
            // Spinner stays on because no Athena results have arrived yet.
            expect(component.isGenerating()).toBe(true);
            expect(component.hasAllAthenaResultsForCurrentAttempt()).toBe(false);

            // Only one of two exercises has produced its Athena result so far.
            textSubject.next({ successful: true, completionDate: dayjs(), assessmentType: AssessmentType.AUTOMATIC_ATHENA } as Result);
            expect(component.isGenerating()).toBe(true);
            expect(component.hasAllAthenaResultsForCurrentAttempt()).toBe(false);
        });

        it('stops spinning once every eligible exercise has an Athena result', () => {
            const [textSubject, modelingSubject] = configureMultiExercise();
            fixture.detectChanges();

            const button = fixture.debugElement.query(By.css('#requestAIFeedbackButton'));
            button.nativeElement.click();
            fixture.detectChanges();

            textSubject.next({ successful: true, completionDate: dayjs(), assessmentType: AssessmentType.AUTOMATIC_ATHENA } as Result);
            modelingSubject.next({ successful: true, completionDate: dayjs(), assessmentType: AssessmentType.AUTOMATIC_ATHENA } as Result);

            expect(component.hasAllAthenaResultsForCurrentAttempt()).toBe(true);
            expect(component.isGenerating()).toBe(false);
        });

        it('hydrates the received-set on init from already-present Athena results so no spinner runs, and prunes the stale localStorage flag', () => {
            enableAthena();
            vi.spyOn(examParticipationService, 'getAthenaFeedbackUsage').mockReturnValue(of({ used: 1, limit: 10 }));

            const submissionWithAthena = {
                id: 10,
                submitted: true,
                submissionDate: dayjs(),
                text: 'student answer',
                results: [{ assessmentType: AssessmentType.AUTOMATIC_ATHENA, rated: true } as Result],
            } as TextSubmission;
            const seededParticipation = { id: 1, student: user, submissions: [submissionWithAthena] } as StudentParticipation;
            const seededExercise = {
                id: 1,
                type: ExerciseType.TEXT,
                studentParticipations: [seededParticipation],
                exerciseGroup,
            } as TextExercise;

            localStorage.setItem(feedbackRequestedKey, 'true');
            setStudentExam(withOverrides(studentExamForPracticeExam, { submitted: true, exercises: [seededExercise] }));
            fixture.detectChanges();

            // Once the server has an Athena result the localStorage bridge is redundant: it gets pruned and the
            // disabled state is driven by hasAnyAthenaResultForCurrentAttempt() alone.
            expect(component.feedbackRequested()).toBe(false);
            expect(localStorage.getItem(feedbackRequestedKey)).toBeNull();
            expect(component.hasAnyAthenaResultForCurrentAttempt()).toBe(true);
            expect(component.hasAllAthenaResultsForCurrentAttempt()).toBe(true);
            expect(component.isGenerating()).toBe(false);
        });
    });

    describe('subscribeToAthenaResultsForCurrentAttempt via websocket', () => {
        it('should forward Athena websocket results to handleAthenaResult without bumping usage', () => {
            enableAthena();
            vi.spyOn(examParticipationService, 'getAthenaFeedbackUsage').mockReturnValue(of({ used: 0, limit: 10 }));

            const resultSubject = new BehaviorSubject<Result | undefined>(undefined);
            const websocketService = TestBed.inject(ParticipationWebsocketService);
            const subscribeSpy = vi.spyOn(websocketService, 'subscribeForLatestResultOfParticipation').mockReturnValue(resultSubject);

            setStudentExam(withOverrides(studentExamForPracticeExam, { submitted: true }));
            fixture.detectChanges();

            expect(subscribeSpy).toHaveBeenCalled();

            // The stream skips its initial value (per component's `skip(1)`), so only the push below should count.
            resultSubject.next({ successful: true, completionDate: dayjs(), assessmentType: AssessmentType.AUTOMATIC_ATHENA } as Result);

            expect(component.receivedAthenaResultExerciseIds().has(textExercise.id!)).toBe(true);
            // Usage is reservation-based on the server and is only ever set from getAthenaFeedbackUsage, never bumped
            // locally when a websocket result arrives.
            expect(component.athenaFeedbackUsed()).toBe(0);

            resultSubject.next({ successful: true, completionDate: dayjs(), assessmentType: AssessmentType.AUTOMATIC_ATHENA } as Result);
            expect(component.athenaFeedbackUsed()).toBe(0);
        });

        it('should refresh usage from the server after a successful feedback request', () => {
            enableAthena();
            acceptLLMUsage();
            const usageSpy = vi
                .spyOn(examParticipationService, 'getAthenaFeedbackUsage')
                .mockReturnValueOnce(of({ used: 0, limit: 10 }))
                .mockReturnValueOnce(of({ used: 1, limit: 10 }));
            vi.spyOn(examParticipationService, 'requestAthenaFeedback').mockReturnValue(of(undefined));

            setStudentExam(withOverrides(studentExamForPracticeExam, { submitted: true }));
            fixture.detectChanges();
            expect(component.athenaFeedbackUsed()).toBe(0);

            const button = fixture.debugElement.query(By.css('#requestAIFeedbackButton'));
            button.nativeElement.click();

            // The server reserves the cap slot synchronously with accepting the request, so usage is refetched right
            // away instead of waiting for an Athena result to arrive - this is what keeps the badge correct even if
            // the page is reloaded while the request is still pending.
            expect(usageSpy).toHaveBeenCalledTimes(2);
            expect(component.athenaFeedbackUsed()).toBe(1);
        });

        it('should unsubscribe websocket subscriptions on destroy', () => {
            enableAthena();
            vi.spyOn(examParticipationService, 'getAthenaFeedbackUsage').mockReturnValue(of({ used: 0, limit: 10 }));

            const websocketService = TestBed.inject(ParticipationWebsocketService);
            vi.spyOn(websocketService, 'subscribeForLatestResultOfParticipation').mockReturnValue(new BehaviorSubject<Result | undefined>(undefined));

            setStudentExam(withOverrides(studentExamForPracticeExam, { submitted: true }));
            fixture.detectChanges();

            const subscriptions: { closed: boolean }[] = (component as any).athenaResultSubscriptions;
            expect(subscriptions.length).toBeGreaterThan(0);

            fixture.destroy();

            subscriptions.forEach((sub) => expect(sub.closed).toBe(true));
        });
    });
});
