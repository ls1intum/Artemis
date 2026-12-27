import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { DebugElement } from '@angular/core';
import { MODULE_FEATURE_ATHENA } from 'app/app.constants';
import { ProfileService } from 'app/core/layouts/profiles/shared/profile.service';
import { BehaviorSubject, Observable, Subject, of, throwError } from 'rxjs';
import { Exercise, ExerciseType } from 'app/exercise/shared/entities/exercise/exercise.model';
import { StudentParticipation } from 'app/exercise/shared/entities/participation/student-participation.model';
import { By } from '@angular/platform-browser';
import { AlertService } from 'app/foundation/service/alert.service';
import { CourseExerciseService } from 'app/exercise/course-exercises/course-exercise.service';
import { HttpErrorResponse, HttpHeaders, HttpResponse, provideHttpClient } from '@angular/common/http';
import { ExerciseService } from 'app/exercise/services/exercise.service';
import {
    DEFAULT_ATHENA_FEEDBACK_REQUEST_LIMIT,
    RequestFeedbackButtonComponent,
    countSuccessfulAthenaFeedbackRequests,
} from 'app/course/overview/exercise-details/request-feedback-button/request-feedback-button.component';
import { MockProfileService } from 'test/helpers/mocks/service/mock-profile.service';
import { MockTranslateService } from 'test/helpers/mocks/service/mock-translate.service';
import { TranslateService } from '@ngx-translate/core';
import { AccountService } from 'app/core/auth/account.service';
import { MockAccountService } from 'test/helpers/mocks/service/mock-account.service';
import { ProfileInfo } from 'app/core/layouts/profiles/profile-info.model';
import { ParticipationWebsocketService } from 'app/course/shared/services/participation-websocket.service';
import { MockParticipationWebsocketService } from 'test/helpers/mocks/service/mock-participation-websocket.service';
import { LLMSelectionModalService } from 'app/logos/llm-selection-popup.service';
import { UserService } from 'app/account/user/shared/user.service';
import { LLMSelectionDecision, LLM_MODAL_DISMISSED } from 'app/account/user/shared/dto/updateLLMSelectionDecision.dto';
import { Result } from 'app/exercise/shared/entities/result/result.model';
import { AssessmentType } from 'app/assessment/shared/entities/assessment-type.model';
import dayjs from 'dayjs/esm';
import { WebsocketService } from 'app/foundation/service/websocket.service';
import { MockWebsocketService } from 'test/helpers/mocks/service/mock-websocket.service';
import { ParticipationService } from 'app/exercise/participation/participation.service';
import { MockParticipationService } from 'test/helpers/mocks/service/mock-participation.service';

describe('RequestFeedbackButtonComponent', () => {
    let component: RequestFeedbackButtonComponent;
    let fixture: ComponentFixture<RequestFeedbackButtonComponent>;
    let debugElement: DebugElement;
    let profileService: ProfileService;
    let alertService: AlertService;
    let courseExerciseService: CourseExerciseService;
    let exerciseService: ExerciseService;
    let userService: UserService;
    let accountService: AccountService;
    let participationWebsocketService: ParticipationWebsocketService;
    let llmModalService: LLMSelectionModalService;

    beforeEach(async () => {
        // Created per test: vi.restoreAllMocks() does not clear the call history of shared vi.fn() mocks,
        // so calls from an earlier test would otherwise count towards a later test's assertions.
        const mockLLMModalService = {
            open: vi.fn().mockResolvedValue(LLM_MODAL_DISMISSED),
        } as any;
        const mockUserService = {
            updateLLMSelectionDecision: vi.fn().mockReturnValue(of(new HttpResponse<void>())),
        } as any;

        await TestBed.configureTestingModule({
            imports: [RequestFeedbackButtonComponent],
            providers: [
                { provide: ProfileService, useClass: MockProfileService },
                { provide: TranslateService, useClass: MockTranslateService },
                { provide: AccountService, useClass: MockAccountService },
                { provide: ParticipationWebsocketService, useClass: MockParticipationWebsocketService },
                { provide: LLMSelectionModalService, useValue: mockLLMModalService },
                { provide: UserService, useValue: mockUserService },
                provideHttpClient(),
            ],
        }).compileComponents();
        fixture = TestBed.createComponent(RequestFeedbackButtonComponent);
        component = fixture.componentInstance;
        debugElement = fixture.debugElement;
        courseExerciseService = TestBed.inject(CourseExerciseService);
        exerciseService = TestBed.inject(ExerciseService);
        profileService = TestBed.inject(ProfileService);
        alertService = TestBed.inject(AlertService);
        userService = TestBed.inject(UserService);
        accountService = TestBed.inject(AccountService);
        participationWebsocketService = TestBed.inject(ParticipationWebsocketService);
        llmModalService = TestBed.inject(LLMSelectionModalService);
    });

    afterEach(() => {
        vi.useRealTimers();
        vi.restoreAllMocks();
    });

    function setAthenaEnabled(enabled: boolean) {
        vi.spyOn(profileService, 'getProfileInfo').mockReturnValue({ activeModuleFeatures: enabled ? [MODULE_FEATURE_ATHENA] : [] } as ProfileInfo);
    }

    function mockExerciseDetails(exercise: Exercise) {
        vi.spyOn(exerciseService, 'getExerciseDetails').mockReturnValue(of(new HttpResponse({ body: { exercise: exercise } })));
    }

    async function initAndTick() {
        component.ngOnInit();
        await vi.advanceTimersByTimeAsync(0);
        fixture.detectChanges();
    }

    function createBaseExercise(type: ExerciseType, isExam = false, participation?: StudentParticipation): Exercise {
        return {
            id: 1,
            type,
            course: isExam ? undefined : { athenaFormativeFeedbackEnabled: true },
            studentParticipations: participation ? [participation] : undefined,
        } as Exercise;
    }

    function createParticipation(submitted = true): StudentParticipation {
        const participation = {
            id: 1,
            submissions: [{ id: 1, submitted }],
            testRun: false,
        } as StudentParticipation;
        component.participation = participation;
        return participation;
    }

    function setupComponentInputs(exercise: Exercise, isSubmitted?: boolean) {
        fixture.componentRef.setInput('exercise', exercise);
        // Most tests cover the AI Experience prompt, which callers opt into; the plain default is tested separately.
        fixture.componentRef.setInput('showAiExperiencePrompt', true);
        if (isSubmitted !== undefined) {
            fixture.componentRef.setInput('isSubmitted', isSubmitted);
        }
        mockExerciseDetails(exercise);
    }

    it('should handle errors when requestAIFeedback fails', async () => {
        vi.useFakeTimers();
        setAthenaEnabled(true);
        const participation = createParticipation();
        const exercise = createBaseExercise(ExerciseType.TEXT, true, participation);
        setupComponentInputs(exercise);
        accountService.userIdentity.set({ selectedLLMUsage: LLMSelectionDecision.CLOUD_AI } as any);
        component.hasUserAcceptedLLMUsage.set(true);

        vi.spyOn(courseExerciseService, 'requestFeedback').mockReturnValue(
            new Observable<StudentParticipation>((subscriber) => {
                subscriber.error({ error: { errorKey: 'someError' } });
            }),
        );
        vi.spyOn(alertService, 'error');

        await component.requestAIFeedback();
        await vi.advanceTimersByTimeAsync(0);

        expect(alertService.error).toHaveBeenCalledWith('artemisApp.exercise.someError');
        expect(component.isFeedbackGenerationInProgress()).toBe(false);
    });

    describe('when user has accepted LLM usage', () => {
        beforeEach(() => {
            const accountService = TestBed.inject(AccountService);
            accountService.userIdentity.set({
                selectedLLMUsage: LLMSelectionDecision.CLOUD_AI,
            } as any);
        });

        it('should display the button when Athena is enabled and it is not an exam exercise', async () => {
            vi.useFakeTimers();
            setAthenaEnabled(true);
            const exercise = createBaseExercise(ExerciseType.TEXT, false);
            exercise.course = { athenaFormativeFeedbackEnabled: true };
            setupComponentInputs(exercise);

            await initAndTick();

            const button = debugElement.query(By.css('button'));
            expect(button).not.toBeNull();
            expect(button.nativeElement.disabled).toBe(true);
        });

        it('should not display the button when it is an exam exercise', async () => {
            vi.useFakeTimers();
            setAthenaEnabled(true);
            const exercise = createBaseExercise(ExerciseType.TEXT, true);
            setupComponentInputs(exercise);

            await initAndTick();

            const button = debugElement.query(By.css('button'));
            const link = debugElement.query(By.css('a'));
            expect(button).toBeNull();
            expect(link).toBeNull();
        });

        it('should disable the button when participation is missing', async () => {
            vi.useFakeTimers();
            setAthenaEnabled(true);
            const exercise = createBaseExercise(ExerciseType.TEXT, false);
            setupComponentInputs(exercise);

            await initAndTick();

            const button = debugElement.query(By.css('button'));
            expect(button).not.toBeNull();
            expect(button.nativeElement.disabled).toBe(true);
        });

        it('should display the correct button label and style when Athena is enabled', async () => {
            vi.useFakeTimers();
            setAthenaEnabled(true);
            const participation = createParticipation();
            const exercise = createBaseExercise(ExerciseType.TEXT, false, participation);
            setupComponentInputs(exercise);
            component.isExamExercise.set(false);

            await initAndTick();

            const button = debugElement.query(By.css('button'));
            expect(button).not.toBeNull();

            const span = button.query(By.css('span'));
            expect(span.nativeElement.textContent).toContain('artemisApp.exerciseActions.requestAutomaticFeedback');
        });

        it('should call requestAIFeedback() when button is clicked', async () => {
            vi.useFakeTimers();
            setAthenaEnabled(true);
            const participation = createParticipation();
            const exercise = createBaseExercise(ExerciseType.PROGRAMMING, false, participation);
            setupComponentInputs(exercise, true);
            component.hasUserAcceptedLLMUsage.set(true);

            await initAndTick();

            vi.spyOn(component, 'requestAIFeedback');
            vi.spyOn(courseExerciseService, 'requestFeedback').mockReturnValue(of({} as StudentParticipation));

            const button = debugElement.query(By.css('button'));
            expect(button).not.toBeNull();
            button.nativeElement.click();
            await vi.advanceTimersByTimeAsync(0);

            expect(component.requestAIFeedback).toHaveBeenCalled();
        });

        it('should show an alert when requestAIFeedback() is called and conditions are not satisfied', async () => {
            vi.useFakeTimers();
            setAthenaEnabled(true);
            const participation = createParticipation();
            const exercise = createBaseExercise(ExerciseType.TEXT, false, participation);
            setupComponentInputs(exercise);
            component.hasUserAcceptedLLMUsage.set(true);

            vi.spyOn(component, 'hasAthenaResultForLatestSubmission').mockReturnValue(true);
            vi.spyOn(alertService, 'warning');

            await component.requestAIFeedback();
            await vi.advanceTimersByTimeAsync(0);

            expect(alertService.warning).toHaveBeenCalled();
        });

        it('should disable the button if latest submission is not submitted', async () => {
            vi.useFakeTimers();
            setAthenaEnabled(true);
            const participation = createParticipation();
            const exercise = createBaseExercise(ExerciseType.TEXT, false, participation);
            setupComponentInputs(exercise, false);

            await initAndTick();

            const button = debugElement.query(By.css('button'));
            expect(button).not.toBeNull();
            expect(button.nativeElement.disabled).toBe(true);
        });

        it('should enable the button if latest submission is submitted', async () => {
            vi.useFakeTimers();
            setAthenaEnabled(true);
            const participation = createParticipation();
            const exercise = createBaseExercise(ExerciseType.TEXT, false, participation);
            setupComponentInputs(exercise, true);

            await initAndTick();

            const button = debugElement.query(By.css('button'));
            expect(button).not.toBeNull();
            expect(button.nativeElement.disabled).toBe(false);
        });

        it('should disable the programming feedback button if no submission exists', async () => {
            vi.useFakeTimers();
            setAthenaEnabled(true);
            const exercise = createBaseExercise(ExerciseType.PROGRAMMING, false);
            setupComponentInputs(exercise, false);

            await initAndTick();

            const button = debugElement.query(By.css('button'));
            expect(button).not.toBeNull();
            expect(button.nativeElement.disabled).toBe(true);
        });

        it('should disable the programming feedback button if the submission state is omitted', async () => {
            vi.useFakeTimers();
            setAthenaEnabled(true);
            const exercise = createBaseExercise(ExerciseType.PROGRAMMING, false);
            setupComponentInputs(exercise);

            await initAndTick();

            const button = debugElement.query(By.css('button'));
            expect(button).not.toBeNull();
            expect(button.nativeElement.disabled).toBe(true);
        });

        it('should not open modal when hasUserAcceptedLLMUsage is true and requestAIFeedback is clicked', async () => {
            vi.useFakeTimers();
            setAthenaEnabled(true);
            const participation = createParticipation();
            const exercise = createBaseExercise(ExerciseType.TEXT, false, participation);
            setupComponentInputs(exercise, true);
            component.hasUserAcceptedLLMUsage.set(true);

            const modalSpy = vi.spyOn(llmModalService, 'open');
            const processFeedbackSpy = vi.spyOn(courseExerciseService, 'requestFeedback').mockReturnValue(of({} as StudentParticipation));

            await component.requestAIFeedback();
            await vi.advanceTimersByTimeAsync(0);

            expect(modalSpy).not.toHaveBeenCalled();
            expect(processFeedbackSpy).toHaveBeenCalledWith(exercise.id, participation.id);
        });
    });

    it('should re-check the AI Experience choice before sending, so a No AI choice made in another tab is honored without a reload', async () => {
        // Regression test for the bug where requestAIFeedback() relied only on the snapshot cached in ngOnInit(),
        // so a decision change made in another tab (or another component instance) was invisible until reload.
        vi.useFakeTimers();
        setAthenaEnabled(true);
        const participation = createParticipation();
        const exercise = createBaseExercise(ExerciseType.TEXT, false, participation);
        setupComponentInputs(exercise, true);
        accountService.userIdentity.set({ selectedLLMUsage: LLMSelectionDecision.CLOUD_AI } as any);

        await initAndTick();
        expect(component.hasUserAcceptedLLMUsage()).toBe(true);

        // Simulate the other tab switching the account to No AI, without this tab reloading or re-running ngOnInit().
        accountService.userIdentity.set({ selectedLLMUsage: LLMSelectionDecision.NO_AI } as any);
        const modalSpy = vi.spyOn(llmModalService, 'open').mockResolvedValue(LLM_MODAL_DISMISSED);
        const requestFeedbackSpy = vi.spyOn(courseExerciseService, 'requestFeedback');

        await component.requestAIFeedback();
        await vi.advanceTimersByTimeAsync(0);

        expect(component.hasUserAcceptedLLMUsage()).toBe(false);
        expect(modalSpy).toHaveBeenCalled();
        expect(requestFeedbackSpy).not.toHaveBeenCalled();
    });

    it('should abort the feedback request and show an error when the AI Experience refresh fails', async () => {
        // A failed refresh must not fall back to a cached accepted choice that another tab may have revoked.
        vi.useFakeTimers();
        setAthenaEnabled(true);
        const participation = createParticipation();
        const exercise = createBaseExercise(ExerciseType.TEXT, false, participation);
        setupComponentInputs(exercise, true);
        accountService.userIdentity.set({ selectedLLMUsage: LLMSelectionDecision.CLOUD_AI } as any);
        await initAndTick();

        vi.spyOn(accountService, 'refreshSelectedLLMUsage').mockReturnValue(throwError(() => new Error('network error')));
        vi.spyOn(alertService, 'error');
        const modalSpy = vi.spyOn(llmModalService, 'open');
        const requestFeedbackSpy = vi.spyOn(courseExerciseService, 'requestFeedback');

        await component.requestAIFeedback();
        await vi.advanceTimersByTimeAsync(0);

        expect(alertService.error).toHaveBeenCalledWith('artemisApp.exercise.aiExperienceRefreshFailed');
        expect(modalSpy).not.toHaveBeenCalled();
        expect(requestFeedbackSpy).not.toHaveBeenCalled();
    });

    it('should not send a request for another exercise loaded into the reused component while the AI Experience refresh is pending', async () => {
        // Regression test: the router reuses this component across exercises. A click on exercise A whose refresh
        // is still pending must not continue and send a feedback request for exercise B.
        vi.useFakeTimers();
        setAthenaEnabled(true);
        const participation = createParticipation();
        const exercise = createBaseExercise(ExerciseType.TEXT, false, participation);
        setupComponentInputs(exercise, true);
        accountService.userIdentity.set({ selectedLLMUsage: LLMSelectionDecision.CLOUD_AI } as any);
        await initAndTick();

        const pendingRefresh = new Subject<LLMSelectionDecision | undefined>();
        vi.spyOn(accountService, 'refreshSelectedLLMUsage').mockReturnValue(pendingRefresh.asObservable());
        const requestFeedbackSpy = vi.spyOn(courseExerciseService, 'requestFeedback').mockReturnValue(of({} as StudentParticipation));
        const exerciseDetailsSpy = vi.spyOn(exerciseService, 'getExerciseDetails');

        const click = component.requestAIFeedback();

        const otherExercise = { ...createBaseExercise(ExerciseType.TEXT, false, participation), id: exercise.id! + 1 } as Exercise;
        setupComponentInputs(otherExercise, true);
        await initAndTick();
        exerciseDetailsSpy.mockClear();

        pendingRefresh.next(LLMSelectionDecision.CLOUD_AI);
        pendingRefresh.complete();
        await click;
        await vi.advanceTimersByTimeAsync(0);

        expect(exerciseDetailsSpy).not.toHaveBeenCalled();
        expect(requestFeedbackSpy).not.toHaveBeenCalled();
    });

    it('should unsubscribe from listeners on destroy', async () => {
        vi.useFakeTimers();
        setAthenaEnabled(true);
        const participation = createParticipation();
        const exercise = createBaseExercise(ExerciseType.TEXT, false, participation);
        setupComponentInputs(exercise);

        await initAndTick();

        // Manually set up subscriptions
        const mockSubscription = { unsubscribe: vi.fn() };
        (component as any).athenaResultUpdateListener = mockSubscription;
        (component as any).acceptSubscription = mockSubscription;

        component.ngOnDestroy();

        expect(mockSubscription.unsubscribe).toHaveBeenCalledTimes(2);
    });

    it('should handle error when getExerciseDetails fails', async () => {
        vi.useFakeTimers();
        setAthenaEnabled(true);
        const exercise = createBaseExercise(ExerciseType.TEXT, false);
        fixture.componentRef.setInput('exercise', exercise);

        const errorResponse = new HttpErrorResponse({
            error: { entityName: 'exercise', errorKey: 'notFound' },
            status: 404,
        });
        vi.spyOn(exerciseService, 'getExerciseDetails').mockReturnValue(throwError(() => errorResponse));
        vi.spyOn(alertService, 'error');

        await initAndTick();

        expect(alertService.error).toHaveBeenCalledWith('artemisApp.exercise.errors.notFound');
    });

    it('should set hasUserAcceptedLLMUsage based on account service', () => {
        vi.spyOn(accountService, 'userIdentity').mockReturnValue({ selectedLLMUsage: LLMSelectionDecision.CLOUD_AI } as any);

        component.setUserAcceptedLLMUsage();

        expect(component.hasUserAcceptedLLMUsage()).toBe(true);
    });

    it('should set hasUserAcceptedLLMUsage to true when selectedLLMUsage is LOCAL_AI', () => {
        vi.spyOn(accountService, 'userIdentity').mockReturnValue({ selectedLLMUsage: LLMSelectionDecision.LOCAL_AI } as any);

        component.setUserAcceptedLLMUsage();

        expect(component.hasUserAcceptedLLMUsage()).toBe(true);
    });

    it('should set hasUserAcceptedLLMUsage to false when user identity is undefined', () => {
        vi.spyOn(accountService, 'userIdentity').mockReturnValue(undefined);

        component.setUserAcceptedLLMUsage();

        expect(component.hasUserAcceptedLLMUsage()).toBe(false);
    });

    it('should set hasUserAcceptedLLMUsage to false when selectedLLMUsage is NO_AI', () => {
        vi.spyOn(accountService, 'userIdentity').mockReturnValue({ selectedLLMUsage: LLMSelectionDecision.NO_AI } as any);

        component.setUserAcceptedLLMUsage();

        expect(component.hasUserAcceptedLLMUsage()).toBe(false);
    });

    it.each([
        { selection: undefined, actionKey: 'chooseAiExperience' },
        { selection: LLMSelectionDecision.NO_AI, actionKey: 'changeAiExperience' },
    ])('should offer to $actionKey when the AI Experience selection is $selection', ({ selection, actionKey }) => {
        vi.spyOn(accountService, 'userIdentity').mockReturnValue({ selectedLLMUsage: selection } as any);

        expect(component.aiExperienceActionKey()).toBe(`artemisApp.exerciseActions.${actionKey}`);
    });

    it('should open LLM modal when hasUserAcceptedLLMUsage is false', async () => {
        vi.useFakeTimers();
        setAthenaEnabled(true);
        const participation = createParticipation();
        const exercise = createBaseExercise(ExerciseType.TEXT, false, participation);
        setupComponentInputs(exercise, true);
        component.hasUserAcceptedLLMUsage.set(false);

        const modalSpy = vi.spyOn(llmModalService, 'open').mockResolvedValue(LLM_MODAL_DISMISSED);

        await initAndTick();

        await component.requestAIFeedback();
        await vi.advanceTimersByTimeAsync(0);

        expect(modalSpy).toHaveBeenCalled();
    });

    it('should accept cloud LLM usage when modal returns cloud', async () => {
        vi.useFakeTimers();
        setAthenaEnabled(true);
        const participation = createParticipation();
        const exercise = createBaseExercise(ExerciseType.PROGRAMMING, false, participation);
        setupComponentInputs(exercise);
        await initAndTick();
        component.hasUserAcceptedLLMUsage.set(false);

        vi.spyOn(llmModalService, 'open').mockResolvedValue(LLMSelectionDecision.CLOUD_AI);
        vi.spyOn(userService, 'updateLLMSelectionDecision').mockReturnValue(of(new HttpResponse<void>({})));
        vi.spyOn(accountService, 'setUserLLMSelectionDecision');
        vi.spyOn(courseExerciseService, 'requestFeedback').mockReturnValue(of({} as StudentParticipation));

        await component.showLLMSelectionModal();
        await vi.advanceTimersByTimeAsync(0);

        expect(userService.updateLLMSelectionDecision).toHaveBeenCalledWith(LLMSelectionDecision.CLOUD_AI);
        expect(component.hasUserAcceptedLLMUsage()).toBe(true);
        expect(accountService.setUserLLMSelectionDecision).toHaveBeenCalledWith(LLMSelectionDecision.CLOUD_AI);
    });

    it('should save the choice but not request feedback for another exercise loaded while the AI Experience modal was open', async () => {
        // Regression test: the router reuses this component across exercises. Accepting AI in a modal opened on
        // exercise A must not send a feedback request for exercise B that was loaded in the meantime.
        vi.useFakeTimers();
        setAthenaEnabled(true);
        const participation = createParticipation();
        const exercise = createBaseExercise(ExerciseType.TEXT, false, participation);
        setupComponentInputs(exercise, true);
        await initAndTick();

        let resolveModal: (choice: LLMSelectionDecision) => void = () => {};
        vi.spyOn(llmModalService, 'open').mockReturnValue(new Promise((resolve) => (resolveModal = resolve)));
        vi.spyOn(userService, 'updateLLMSelectionDecision').mockReturnValue(of(new HttpResponse<void>({})));
        const requestFeedbackSpy = vi.spyOn(courseExerciseService, 'requestFeedback').mockReturnValue(of({} as StudentParticipation));

        const modal = component.showLLMSelectionModal();

        const otherExercise = { ...createBaseExercise(ExerciseType.TEXT, false, participation), id: exercise.id! + 1 } as Exercise;
        setupComponentInputs(otherExercise, true);
        await initAndTick();

        resolveModal(LLMSelectionDecision.CLOUD_AI);
        await modal;
        await vi.advanceTimersByTimeAsync(0);

        expect(userService.updateLLMSelectionDecision).toHaveBeenCalledWith(LLMSelectionDecision.CLOUD_AI);
        expect(requestFeedbackSpy).not.toHaveBeenCalled();
    });

    it('should not send a feedback request when another exercise is loaded while the participation is refetched', async () => {
        // Regression test: the refetch for exercise A can resolve after the reused component switched to exercise B;
        // the request must not combine B's exercise ID with A's participation.
        vi.useFakeTimers();
        setAthenaEnabled(true);
        const participation = createParticipation();
        const exercise = createBaseExercise(ExerciseType.TEXT, false, participation);
        setupComponentInputs(exercise, true);
        await initAndTick();

        const pendingDetails = new Subject<HttpResponse<any>>();
        vi.spyOn(exerciseService, 'getExerciseDetails').mockReturnValue(pendingDetails.asObservable());
        const requestFeedbackSpy = vi.spyOn(courseExerciseService, 'requestFeedback').mockReturnValue(of({} as StudentParticipation));

        component.requestFeedback();

        const otherExercise = { ...createBaseExercise(ExerciseType.TEXT, false, participation), id: exercise.id! + 1 } as Exercise;
        setupComponentInputs(otherExercise, true);
        fixture.detectChanges();

        pendingDetails.next(new HttpResponse({ body: { exercise } }));
        pendingDetails.complete();
        await vi.advanceTimersByTimeAsync(0);

        expect(requestFeedbackSpy).not.toHaveBeenCalled();
    });

    it('should accept local LLM usage when modal returns local', async () => {
        vi.useFakeTimers();
        setAthenaEnabled(true);
        const participation = createParticipation();
        const exercise = createBaseExercise(ExerciseType.PROGRAMMING, false, participation);
        exercise.assessmentType = AssessmentType.SEMI_AUTOMATIC;
        setupComponentInputs(exercise, true);
        await initAndTick();

        vi.spyOn(llmModalService, 'open').mockResolvedValue(LLMSelectionDecision.LOCAL_AI);
        vi.spyOn(userService, 'updateLLMSelectionDecision').mockReturnValue(of(new HttpResponse<void>({})));
        vi.spyOn(accountService, 'setUserLLMSelectionDecision');
        vi.spyOn(courseExerciseService, 'requestFeedback').mockReturnValue(of({} as StudentParticipation));

        await component.showLLMSelectionModal();
        await vi.advanceTimersByTimeAsync(0);

        expect(userService.updateLLMSelectionDecision).toHaveBeenCalledWith(LLMSelectionDecision.LOCAL_AI);
        expect(component.hasUserAcceptedLLMUsage()).toBe(true);
        expect(accountService.setUserLLMSelectionDecision).toHaveBeenCalledWith(LLMSelectionDecision.LOCAL_AI);
        expect(courseExerciseService.requestFeedback).toHaveBeenCalledWith(exercise.id, participation.id);
    });

    it('should handle no_ai choice from modal', async () => {
        vi.useFakeTimers();
        setAthenaEnabled(true);
        const participation = createParticipation();
        const exercise = createBaseExercise(ExerciseType.PROGRAMMING, false, participation);
        setupComponentInputs(exercise);
        await initAndTick();

        vi.spyOn(llmModalService, 'open').mockResolvedValue(LLMSelectionDecision.NO_AI);
        vi.spyOn(userService, 'updateLLMSelectionDecision').mockReturnValue(of(new HttpResponse<void>({})));
        vi.spyOn(accountService, 'setUserLLMSelectionDecision');
        vi.spyOn(courseExerciseService, 'requestFeedback').mockReturnValue(of({} as StudentParticipation));

        await component.showLLMSelectionModal();
        await vi.advanceTimersByTimeAsync(0);

        expect(userService.updateLLMSelectionDecision).toHaveBeenCalledWith(LLMSelectionDecision.NO_AI);
        expect(accountService.setUserLLMSelectionDecision).toHaveBeenCalledWith(LLMSelectionDecision.NO_AI);
        expect(courseExerciseService.requestFeedback).not.toHaveBeenCalled();
    });

    it('should not update when modal returns none', async () => {
        vi.useFakeTimers();
        setAthenaEnabled(true);
        const participation = createParticipation();
        const exercise = createBaseExercise(ExerciseType.PROGRAMMING, false, participation);
        setupComponentInputs(exercise);
        await initAndTick();

        vi.spyOn(llmModalService, 'open').mockResolvedValue(LLM_MODAL_DISMISSED);

        await component.showLLMSelectionModal();
        await vi.advanceTimersByTimeAsync(0);

        expect(userService.updateLLMSelectionDecision).not.toHaveBeenCalled();
    });

    it('should handle Athena assessment result and increment feedback count', async () => {
        vi.useFakeTimers();
        setAthenaEnabled(true);
        const participation = createParticipation();
        const exercise = createBaseExercise(ExerciseType.TEXT, false, participation);
        setupComponentInputs(exercise);

        await initAndTick();

        const initialCount = component.currentFeedbackRequestCount();

        // Simulate receiving an Athena assessment result
        const athenaResult: Result = {
            id: 1,
            assessmentType: AssessmentType.AUTOMATIC_ATHENA,
            completionDate: dayjs(),
            successful: true,
        } as Result;

        // Call the private method directly
        (component as any).handleAthenaAssessment(athenaResult);

        expect(component.currentFeedbackRequestCount()).toBe(initialCount + 1);
        expect(component.isFeedbackGenerationInProgress()).toBe(false);
    });

    it('should stay disabled for a pending websocket result until the server timeout', async () => {
        vi.useFakeTimers();
        setAthenaEnabled(true);
        accountService.userIdentity.set({ selectedLLMUsage: LLMSelectionDecision.CLOUD_AI } as any);
        const participation = createParticipation();
        const exercise = createBaseExercise(ExerciseType.PROGRAMMING, false, participation);
        setupComponentInputs(exercise, true);
        const resultSubject = new BehaviorSubject<Result | undefined>(undefined);
        vi.spyOn(participationWebsocketService, 'subscribeForLatestResultOfParticipation').mockReturnValue(resultSubject);
        vi.spyOn(courseExerciseService, 'requestFeedback').mockReturnValue(of(participation));

        await initAndTick();
        await component.requestAIFeedback();
        await vi.advanceTimersByTimeAsync(0);

        const pendingAthenaResult = {
            assessmentType: AssessmentType.AUTOMATIC_ATHENA,
            completionDate: dayjs().add(5, 'minutes'),
            successful: undefined,
        } as Result;
        resultSubject.next(pendingAthenaResult);
        fixture.detectChanges();

        expect(component.isFeedbackGenerationInProgress()).toBe(true);
        expect(debugElement.query(By.css('button')).nativeElement.disabled).toBe(true);

        await vi.advanceTimersByTimeAsync(5 * 60 * 1000);
        fixture.detectChanges();

        expect(component.isFeedbackGenerationInProgress()).toBe(false);
        expect(debugElement.query(By.css('button')).nativeElement.disabled).toBe(false);
    });

    it('should stay disabled for a pending websocket result without a completion date', async () => {
        vi.useFakeTimers();
        setAthenaEnabled(true);
        accountService.userIdentity.set({ selectedLLMUsage: LLMSelectionDecision.CLOUD_AI } as any);
        const participation = createParticipation();
        const exercise = createBaseExercise(ExerciseType.PROGRAMMING, false, participation);
        setupComponentInputs(exercise, true);
        const resultSubject = new BehaviorSubject<Result | undefined>(undefined);
        vi.spyOn(participationWebsocketService, 'subscribeForLatestResultOfParticipation').mockReturnValue(resultSubject);

        await initAndTick();
        resultSubject.next({ assessmentType: AssessmentType.AUTOMATIC_ATHENA, successful: undefined } as Result);
        fixture.detectChanges();

        expect(component.isFeedbackGenerationInProgress()).toBe(true);
        expect(debugElement.query(By.css('button')).nativeElement.disabled).toBe(true);

        await vi.advanceTimersByTimeAsync(10 * 60 * 1000);

        expect(component.isFeedbackGenerationInProgress()).toBe(true);
    });

    it.each([true, false])('should re-enable after a terminal websocket result with successful=%s', async (successful) => {
        vi.useFakeTimers();
        setAthenaEnabled(true);
        accountService.userIdentity.set({ selectedLLMUsage: LLMSelectionDecision.CLOUD_AI } as any);
        const participation = createParticipation();
        const exercise = createBaseExercise(ExerciseType.PROGRAMMING, false, participation);
        setupComponentInputs(exercise, true);
        const resultSubject = new BehaviorSubject<Result | undefined>(undefined);
        vi.spyOn(participationWebsocketService, 'subscribeForLatestResultOfParticipation').mockReturnValue(resultSubject);

        await initAndTick();
        resultSubject.next({ assessmentType: AssessmentType.AUTOMATIC_ATHENA, completionDate: dayjs().add(5, 'minutes') } as Result);
        expect(component.isFeedbackGenerationInProgress()).toBe(true);

        resultSubject.next({ assessmentType: AssessmentType.AUTOMATIC_ATHENA, completionDate: dayjs(), successful } as Result);

        expect(component.isFeedbackGenerationInProgress()).toBe(false);
    });

    it('should restore the pending feedback state from the participation', async () => {
        vi.useFakeTimers();
        setAthenaEnabled(true);
        accountService.userIdentity.set({ selectedLLMUsage: LLMSelectionDecision.CLOUD_AI } as any);
        const participation = createParticipation();
        participation.submissions![0].results = [
            {
                assessmentType: AssessmentType.AUTOMATIC_ATHENA,
                completionDate: dayjs().add(5, 'minutes'),
                successful: undefined,
            } as Result,
        ];
        const exercise = createBaseExercise(ExerciseType.PROGRAMMING, false, participation);
        setupComponentInputs(exercise, true);

        await initAndTick();

        const button = debugElement.query(By.css('button'));
        expect(button.nativeElement.disabled).toBe(true);
        expect(component.isFeedbackGenerationInProgress()).toBe(true);
    });

    it('should restore a pending feedback state without a completion date from the participation', async () => {
        vi.useFakeTimers();
        setAthenaEnabled(true);
        accountService.userIdentity.set({ selectedLLMUsage: LLMSelectionDecision.CLOUD_AI } as any);
        const participation = createParticipation();
        participation.submissions![0].results = [
            {
                assessmentType: AssessmentType.AUTOMATIC_ATHENA,
                successful: undefined,
            } as Result,
        ];
        const exercise = createBaseExercise(ExerciseType.PROGRAMMING, false, participation);
        setupComponentInputs(exercise, true);

        await initAndTick();

        expect(component.isFeedbackGenerationInProgress()).toBe(true);
        expect(debugElement.query(By.css('button')).nativeElement.disabled).toBe(true);
    });

    it('should not increment feedback count for unsuccessful Athena assessment', async () => {
        vi.useFakeTimers();
        setAthenaEnabled(true);
        const participation = createParticipation();
        const exercise = createBaseExercise(ExerciseType.TEXT, false, participation);
        setupComponentInputs(exercise);

        await initAndTick();

        const initialCount = component.currentFeedbackRequestCount();

        const athenaResult: Result = {
            id: 1,
            assessmentType: AssessmentType.AUTOMATIC_ATHENA,
            completionDate: dayjs(),
            successful: false,
        } as Result;

        (component as any).handleAthenaAssessment(athenaResult);

        expect(component.currentFeedbackRequestCount()).toBe(initialCount);
    });

    it('should subscribe to result updates when participation has id', async () => {
        vi.useFakeTimers();
        setAthenaEnabled(true);
        const participation = createParticipation();
        participation.id = 123;
        const exercise = createBaseExercise(ExerciseType.TEXT, false, participation);
        setupComponentInputs(exercise);

        const resultSubject = new BehaviorSubject<Result | undefined>(undefined);
        vi.spyOn(participationWebsocketService, 'subscribeForLatestResultOfParticipation').mockReturnValue(resultSubject);

        await initAndTick();

        expect(participationWebsocketService.subscribeForLatestResultOfParticipation).toHaveBeenCalled();
    });

    it('should use the explicitly selected participation for state and feedback requests', async () => {
        vi.useFakeTimers();
        setAthenaEnabled(true);
        accountService.userIdentity.set({ selectedLLMUsage: LLMSelectionDecision.CLOUD_AI } as any);
        const practiceParticipation = { id: 1, testRun: true, submissions: [{ id: 1, submitted: true }] } as StudentParticipation;
        const gradedParticipation = { id: 2, testRun: false, submissions: [{ id: 2, submitted: true }] } as StudentParticipation;
        const exercise = createBaseExercise(ExerciseType.PROGRAMMING, false);
        exercise.assessmentType = AssessmentType.SEMI_AUTOMATIC;
        exercise.studentParticipations = [practiceParticipation, gradedParticipation];
        setupComponentInputs(exercise, true);
        fixture.componentRef.setInput('participationId', gradedParticipation.id);
        const resultSubject = new BehaviorSubject<Result | undefined>(undefined);
        vi.spyOn(participationWebsocketService, 'subscribeForLatestResultOfParticipation').mockReturnValue(resultSubject);
        const requestFeedbackSpy = vi.spyOn(courseExerciseService, 'requestFeedback').mockReturnValue(of(gradedParticipation));

        await initAndTick();

        expect(component.participation).toBe(gradedParticipation);
        expect(participationWebsocketService.subscribeForLatestResultOfParticipation).toHaveBeenCalledWith(gradedParticipation.id, true);

        await component.requestAIFeedback();
        await vi.advanceTimersByTimeAsync(0);

        expect(requestFeedbackSpy).toHaveBeenCalledWith(exercise.id, gradedParticipation.id);
    });

    it('should reload participation state when the selected participation changes', async () => {
        vi.useFakeTimers();
        setAthenaEnabled(true);
        const practiceParticipation = { id: 1, testRun: true, submissions: [{ id: 1, submitted: true }] } as StudentParticipation;
        const gradedParticipation = { id: 2, testRun: false, submissions: [{ id: 2, submitted: true }] } as StudentParticipation;
        const exercise = createBaseExercise(ExerciseType.PROGRAMMING, false);
        exercise.studentParticipations = [practiceParticipation, gradedParticipation];
        setupComponentInputs(exercise, true);
        fixture.componentRef.setInput('participationId', gradedParticipation.id);
        const resultSubject = new BehaviorSubject<Result | undefined>(undefined);
        vi.spyOn(participationWebsocketService, 'subscribeForLatestResultOfParticipation').mockReturnValue(resultSubject);

        await initAndTick();

        fixture.componentRef.setInput('participationId', practiceParticipation.id);
        fixture.detectChanges();
        await vi.advanceTimersByTimeAsync(0);

        expect(component.participation).toBe(practiceParticipation);
        expect(participationWebsocketService.subscribeForLatestResultOfParticipation).toHaveBeenLastCalledWith(practiceParticipation.id, true);
    });

    it('should return true for programming exercises with manual assessment enabled in assureConditionsSatisfied', () => {
        const participation = createParticipation();
        const exercise = createBaseExercise(ExerciseType.PROGRAMMING, false, participation);
        exercise.assessmentType = AssessmentType.SEMI_AUTOMATIC;
        fixture.componentRef.setInput('exercise', exercise);

        const result = component.assureConditionsSatisfied();

        expect(result).toBe(true);
    });

    it('should return false for programming exercises without manual assessment enabled in assureConditionsSatisfied', () => {
        const participation = createParticipation();
        const exercise = createBaseExercise(ExerciseType.PROGRAMMING, false, participation);
        exercise.assessmentType = AssessmentType.AUTOMATIC;
        fixture.componentRef.setInput('exercise', exercise);

        const result = component.assureConditionsSatisfied();

        expect(result).toBe(false);
    });

    it('should show warning for pending changes in text exercises', () => {
        vi.useFakeTimers();
        setAthenaEnabled(true);
        const exercise = createBaseExercise(ExerciseType.TEXT, false);
        fixture.componentRef.setInput('exercise', exercise);
        fixture.componentRef.setInput('pendingChanges', true);

        vi.spyOn(alertService, 'warning');

        const result = component.assureTextModelingConditions();

        expect(result).toBe(false);
        expect(alertService.warning).toHaveBeenCalled();
    });

    it('should not render any button when Athena is disabled', async () => {
        vi.useFakeTimers();
        setAthenaEnabled(false);
        const participation = createParticipation();
        const exercise = createBaseExercise(ExerciseType.TEXT, false, participation);
        setupComponentInputs(exercise);

        await initAndTick();

        expect(debugElement.query(By.css('button'))).toBeNull();
        expect(debugElement.query(By.css('a.btn'))).toBeNull();
    });

    describe('when Athena is enabled but user has not accepted LLM usage', () => {
        it('should show the AI Experience button instead of the raw feedback link', async () => {
            vi.useFakeTimers();
            setAthenaEnabled(true);
            const participation = createParticipation();
            const exercise = createBaseExercise(ExerciseType.TEXT, false, participation);
            setupComponentInputs(exercise, true);

            await initAndTick();

            expect(debugElement.query(By.css('#enable-ai-feedback-' + exercise.id))).not.toBeNull();
            const rawLink = debugElement.query(By.css('a.btn'));
            expect(rawLink).toBeNull();
        });

        it('should open the LLM selection modal when the AI Experience button is clicked, without sending a raw feedback request', async () => {
            vi.useFakeTimers();
            setAthenaEnabled(true);
            const participation = createParticipation();
            const exercise = createBaseExercise(ExerciseType.TEXT, false, participation);
            setupComponentInputs(exercise, true);
            const modalSpy = vi.spyOn(llmModalService, 'open').mockResolvedValue(LLM_MODAL_DISMISSED);
            const requestSpy = vi.spyOn(courseExerciseService, 'requestFeedback');

            await initAndTick();

            const button = debugElement.query(By.css('#enable-ai-feedback-' + exercise.id));
            expect(button).not.toBeNull();
            button.nativeElement.click();
            await vi.advanceTimersByTimeAsync(0);

            expect(modalSpy).toHaveBeenCalled();
            expect(requestSpy).not.toHaveBeenCalled();
        });

        it('should keep the plain request button instead of the AI Experience prompt when not opted in', async () => {
            expect(component.showAiExperiencePrompt()).toBe(false);
            vi.useFakeTimers();
            setAthenaEnabled(true);
            const participation = createParticipation();
            const exercise = createBaseExercise(ExerciseType.TEXT, false, participation);
            setupComponentInputs(exercise, true);
            fixture.componentRef.setInput('showAiExperiencePrompt', false);
            const modalSpy = vi.spyOn(llmModalService, 'open').mockResolvedValue(LLM_MODAL_DISMISSED);
            const requestSpy = vi.spyOn(courseExerciseService, 'requestFeedback');

            await initAndTick();

            expect(debugElement.query(By.css('#enable-ai-feedback-' + exercise.id))).toBeNull();
            const button = debugElement.query(By.css('#request-feedback-' + exercise.id));
            expect(button).not.toBeNull();
            button.nativeElement.click();
            await vi.advanceTimersByTimeAsync(0);

            expect(modalSpy).toHaveBeenCalled();
            expect(requestSpy).not.toHaveBeenCalled();
        });

        it('should request feedback automatically after the user accepts AI usage from the AI Experience modal', async () => {
            vi.useFakeTimers();
            setAthenaEnabled(true);
            const participation = createParticipation();
            const exercise = createBaseExercise(ExerciseType.TEXT, false, participation);
            setupComponentInputs(exercise, true);
            vi.spyOn(llmModalService, 'open').mockResolvedValue(LLMSelectionDecision.CLOUD_AI);
            vi.spyOn(userService, 'updateLLMSelectionDecision').mockReturnValue(of(new HttpResponse<void>({})));
            const requestSpy = vi.spyOn(courseExerciseService, 'requestFeedback').mockReturnValue(of({} as StudentParticipation));

            await initAndTick();

            const button = debugElement.query(By.css('#enable-ai-feedback-' + exercise.id));
            button.nativeElement.click();
            await vi.advanceTimersByTimeAsync(0);

            expect(requestSpy).toHaveBeenCalledWith(exercise.id, participation.id);
        });

        it('should provide an accessible name for the AI Experience button', async () => {
            vi.useFakeTimers();
            setAthenaEnabled(true);
            const participation = createParticipation();
            const exercise = createBaseExercise(ExerciseType.TEXT, false, participation);
            setupComponentInputs(exercise, true);

            await initAndTick();

            const button = debugElement.query(By.css('#enable-ai-feedback-' + exercise.id));
            expect(button.nativeElement.getAttribute('aria-label')).toBeTruthy();
        });

        it('should keep the AI Experience button enabled before a submission and open the modal without a request', async () => {
            vi.useFakeTimers();
            setAthenaEnabled(true);
            const participation = createParticipation();
            const exercise = createBaseExercise(ExerciseType.PROGRAMMING, false, participation);
            setupComponentInputs(exercise, false);
            const modalSpy = vi.spyOn(llmModalService, 'open').mockResolvedValue(LLMSelectionDecision.CLOUD_AI);
            vi.spyOn(userService, 'updateLLMSelectionDecision').mockReturnValue(of(new HttpResponse<void>({})));
            const requestSpy = vi.spyOn(courseExerciseService, 'requestFeedback');

            await initAndTick();

            const button = debugElement.query(By.css('#enable-ai-feedback-' + exercise.id));
            expect(button.nativeElement.disabled).toBe(false);
            button.nativeElement.click();
            await vi.advanceTimersByTimeAsync(0);

            expect(modalSpy).toHaveBeenCalled();
            expect(requestSpy).not.toHaveBeenCalled();
        });

        it('should keep the AI Experience button enabled once the feedback limit is reached', async () => {
            vi.useFakeTimers();
            setAthenaEnabled(true);
            const participation: StudentParticipation = {
                id: 1,
                submissions: [
                    {
                        id: 1,
                        submitted: true,
                        results: Array.from({ length: DEFAULT_ATHENA_FEEDBACK_REQUEST_LIMIT }, (_, index) => ({
                            id: index + 1,
                            assessmentType: AssessmentType.AUTOMATIC_ATHENA,
                            successful: true,
                        })) as Result[],
                    },
                ],
                testRun: false,
            } as StudentParticipation;
            const exercise = createBaseExercise(ExerciseType.TEXT, false, participation);
            setupComponentInputs(exercise, true);

            await initAndTick();

            // Choosing an AI Experience is still possible; the request that may follow is blocked by the limit (see below).
            const button = debugElement.query(By.css('#enable-ai-feedback-' + exercise.id));
            expect(button.nativeElement.disabled).toBe(false);
        });

        it('should not request feedback after accepting AI usage when the feedback limit was already reached', async () => {
            vi.useFakeTimers();
            setAthenaEnabled(true);
            const participation: StudentParticipation = {
                id: 1,
                submissions: [
                    {
                        id: 1,
                        submitted: true,
                        results: Array.from({ length: DEFAULT_ATHENA_FEEDBACK_REQUEST_LIMIT }, (_, index) => ({
                            id: index + 1,
                            assessmentType: AssessmentType.AUTOMATIC_ATHENA,
                            successful: true,
                        })) as Result[],
                    },
                ],
                testRun: false,
            } as StudentParticipation;
            const exercise = createBaseExercise(ExerciseType.TEXT, false, participation);
            setupComponentInputs(exercise, true);
            vi.spyOn(llmModalService, 'open').mockResolvedValue(LLMSelectionDecision.CLOUD_AI);
            vi.spyOn(userService, 'updateLLMSelectionDecision').mockReturnValue(of(new HttpResponse<void>({})));
            const requestSpy = vi.spyOn(courseExerciseService, 'requestFeedback');

            await initAndTick();

            debugElement.query(By.css('#enable-ai-feedback-' + exercise.id)).nativeElement.click();
            await vi.advanceTimersByTimeAsync(0);

            expect(requestSpy).not.toHaveBeenCalled();
        });

        it('should not request feedback after accepting AI usage for an unsubmitted programming exercise', async () => {
            vi.useFakeTimers();
            setAthenaEnabled(true);
            const participation = createParticipation();
            const exercise = createBaseExercise(ExerciseType.PROGRAMMING, false, participation);
            setupComponentInputs(exercise, false);
            vi.spyOn(llmModalService, 'open').mockResolvedValue(LLMSelectionDecision.CLOUD_AI);
            vi.spyOn(userService, 'updateLLMSelectionDecision').mockReturnValue(of(new HttpResponse<void>({})));
            const requestSpy = vi.spyOn(courseExerciseService, 'requestFeedback');

            await initAndTick();

            // Bypasses the disabled button to verify the guard inside acceptLLMUsage() itself, not just the disabled attribute.
            await component.showLLMSelectionModal();
            await vi.advanceTimersByTimeAsync(0);

            expect(requestSpy).not.toHaveBeenCalled();
        });

        it('should still send the feedback request after accepting AI usage if the popover destroyed this component while the participation was still loading', async () => {
            vi.useFakeTimers();
            setAthenaEnabled(true);
            const participation = createParticipation();
            const exercise = createBaseExercise(ExerciseType.TEXT, false, participation);
            fixture.componentRef.setInput('exercise', exercise);
            fixture.componentRef.setInput('isSubmitted', true);

            // The initial participation load never completes, simulating the popover wrapper destroying this
            // component (canceling this subscription via ngOnDestroy()) before it resolves.
            const pendingExerciseDetails = new Subject<HttpResponse<{ exercise: Exercise }>>();
            vi.spyOn(exerciseService, 'getExerciseDetails').mockReturnValueOnce(pendingExerciseDetails);

            component.ngOnInit();
            await vi.advanceTimersByTimeAsync(0);
            component.ngOnDestroy();

            expect(component.participation).toBeUndefined();

            // The modal continuation still runs on the (logically destroyed) component instance; requestFeedback()
            // re-fetches the participation independently of the canceled subscription above.
            vi.spyOn(exerciseService, 'getExerciseDetails').mockReturnValue(of(new HttpResponse({ body: { exercise } })));
            vi.spyOn(userService, 'updateLLMSelectionDecision').mockReturnValue(of(new HttpResponse<void>({})));
            const requestSpy = vi.spyOn(courseExerciseService, 'requestFeedback').mockReturnValue(of({} as StudentParticipation));

            component.acceptLLMUsage(LLMSelectionDecision.CLOUD_AI);
            await vi.advanceTimersByTimeAsync(0);

            expect(requestSpy).toHaveBeenCalledWith(exercise.id, participation.id);
        });

        it('should not send the feedback request after such a teardown race if the freshly fetched participation already reached the feedback limit', async () => {
            vi.useFakeTimers();
            setAthenaEnabled(true);
            const participation = createParticipation();
            const exercise = createBaseExercise(ExerciseType.TEXT, false, participation);
            fixture.componentRef.setInput('exercise', exercise);
            fixture.componentRef.setInput('isSubmitted', true);

            // Same canceled-initial-load setup as above: the popover destroys this component before its participation
            // load resolves, leaving currentFeedbackRequestCount()/isFeedbackLimitReached() at their reset defaults.
            const pendingExerciseDetails = new Subject<HttpResponse<{ exercise: Exercise }>>();
            vi.spyOn(exerciseService, 'getExerciseDetails').mockReturnValueOnce(pendingExerciseDetails);

            component.ngOnInit();
            await vi.advanceTimersByTimeAsync(0);
            component.ngOnDestroy();

            expect(component.isFeedbackLimitReached()).toBe(false);

            // The participation requestFeedback() re-fetches independently already reached the limit, even though
            // the canceled load above left this component's own currentFeedbackRequestCount() signal at 0.
            const limitReachedParticipation: StudentParticipation = {
                id: participation.id,
                submissions: [
                    {
                        id: 1,
                        submitted: true,
                        results: Array.from({ length: DEFAULT_ATHENA_FEEDBACK_REQUEST_LIMIT }, (_, index) => ({
                            id: index + 1,
                            assessmentType: AssessmentType.AUTOMATIC_ATHENA,
                            successful: true,
                        })) as Result[],
                    },
                ],
                testRun: false,
            } as StudentParticipation;
            vi.spyOn(exerciseService, 'getExerciseDetails').mockReturnValue(
                of(new HttpResponse({ body: { exercise: { ...exercise, studentParticipations: [limitReachedParticipation] } } })),
            );
            vi.spyOn(userService, 'updateLLMSelectionDecision').mockReturnValue(of(new HttpResponse<void>({})));
            const requestSpy = vi.spyOn(courseExerciseService, 'requestFeedback');

            component.acceptLLMUsage(LLMSelectionDecision.CLOUD_AI);
            await vi.advanceTimersByTimeAsync(0);

            expect(requestSpy).not.toHaveBeenCalled();
        });
    });

    describe('when the course has turned feedback requests off after the page loaded', () => {
        const notEnabledError = new HttpErrorResponse({
            status: 400,
            headers: new HttpHeaders({ 'X-artemisApp-error': 'error.feedbackRequest.notEnabled', 'X-artemisApp-params': 'participation' }),
            error: { entityName: 'participation', errorKey: 'feedbackRequest.notEnabled', title: 'Feedback requests are not enabled for this course' },
        });

        async function requestFeedbackRefusedWith(error: HttpErrorResponse) {
            vi.useFakeTimers();
            setAthenaEnabled(true);
            const participation = createParticipation();
            setupComponentInputs(createBaseExercise(ExerciseType.TEXT, false, participation));
            accountService.userIdentity.set({ selectedLLMUsage: LLMSelectionDecision.CLOUD_AI } as any);
            component.hasUserAcceptedLLMUsage.set(true);
            vi.spyOn(courseExerciseService, 'requestFeedback').mockReturnValue(throwError(() => error));
            vi.spyOn(alertService, 'error');
            expect(component.requestFeedbackEnabled()).toBe(true);

            await component.requestAIFeedback();
            await vi.advanceTimersByTimeAsync(0);
        }

        it('should hide the button and leave the alert to the server error', async () => {
            await requestFeedbackRefusedWith(notEnabledError);

            expect(component.requestFeedbackEnabled()).toBe(false);
            // The server's own alert, translated from its error header, is the only one
            expect(alertService.showsHttpErrorAlert(notEnabledError)).toBe(true);
            expect(alertService.error).not.toHaveBeenCalled();
            fixture.detectChanges();
            expect(debugElement.query(By.css('button'))).toBeNull();
        });

        it('should still alert a rejection whose server alert is skipped', async () => {
            const alreadySentError = new HttpErrorResponse({ status: 400, error: { errorKey: 'feedbackRequestAlreadySent', skipAlert: true } });

            await requestFeedbackRefusedWith(alreadySentError);

            expect(alertService.error).toHaveBeenCalledWith('artemisApp.exercise.feedbackRequestAlreadySent');
            expect(component.requestFeedbackEnabled()).toBe(true);
        });

        it('should not hide the button of another exercise loaded before the refusal arrives', async () => {
            vi.useFakeTimers();
            setAthenaEnabled(true);
            const participation = createParticipation();
            setupComponentInputs(createBaseExercise(ExerciseType.TEXT, false, participation));
            accountService.userIdentity.set({ selectedLLMUsage: LLMSelectionDecision.CLOUD_AI } as any);
            component.hasUserAcceptedLLMUsage.set(true);
            const pendingRequest = new Subject<StudentParticipation>();
            vi.spyOn(courseExerciseService, 'requestFeedback').mockReturnValue(pendingRequest.asObservable());

            await component.requestAIFeedback();
            await vi.advanceTimersByTimeAsync(0);
            const otherExercise = { ...createBaseExercise(ExerciseType.TEXT), id: 2 } as Exercise;
            fixture.componentRef.setInput('exercise', otherExercise);
            pendingRequest.error(notEnabledError);
            await vi.advanceTimersByTimeAsync(0);

            expect(component.requestFeedbackEnabled()).toBe(true);
        });
    });

    it('should follow the course setting of a newly loaded exercise', () => {
        fixture.componentRef.setInput('exercise', createBaseExercise(ExerciseType.TEXT));
        expect(component.requestFeedbackEnabled()).toBe(true);

        fixture.componentRef.setInput('exercise', { id: 1, type: ExerciseType.TEXT, course: { athenaFormativeFeedbackEnabled: false } } as Exercise);
        expect(component.requestFeedbackEnabled()).toBe(false);
    });

    it('should return early from ngOnInit if exercise has no id', async () => {
        vi.useFakeTimers();
        setAthenaEnabled(true);
        const exercise = { type: ExerciseType.TEXT, course: {} } as Exercise;
        fixture.componentRef.setInput('exercise', exercise);

        vi.spyOn(exerciseService, 'getExerciseDetails');

        await initAndTick();

        expect(exerciseService.getExerciseDetails).not.toHaveBeenCalled();
    });

    it('should disable the button after feedback request succeeds while feedback is generating', async () => {
        vi.useFakeTimers();
        setAthenaEnabled(true);
        accountService.userIdentity.set({ selectedLLMUsage: LLMSelectionDecision.CLOUD_AI } as any);
        const participation = createParticipation();
        const exercise = createBaseExercise(ExerciseType.PROGRAMMING, false, participation);
        exercise.assessmentType = AssessmentType.SEMI_AUTOMATIC;
        setupComponentInputs(exercise, true);
        component.hasUserAcceptedLLMUsage.set(true);

        vi.spyOn(courseExerciseService, 'requestFeedback').mockReturnValue(of(participation));

        await initAndTick();

        const button = debugElement.query(By.css('button'));
        expect(button.nativeElement.disabled).toBe(false);

        await component.requestAIFeedback();
        await vi.advanceTimersByTimeAsync(0);
        fixture.detectChanges();

        expect(button.nativeElement.disabled).toBe(true);
    });

    it('should enable the programming feedback button for a submitted participation', async () => {
        vi.useFakeTimers();
        setAthenaEnabled(true);
        // Set user with accepted LLM usage so button is visible
        accountService.userIdentity.set({ selectedLLMUsage: LLMSelectionDecision.CLOUD_AI } as any);
        const participation = createParticipation();
        const exercise = createBaseExercise(ExerciseType.PROGRAMMING, false, participation);
        setupComponentInputs(exercise, true);

        await initAndTick();

        const button = debugElement.query(By.css('button'));
        expect(button).not.toBeNull();
        expect(button.nativeElement.disabled).toBe(false);
    });

    it('should display modeling exercise button with correct disabled logic', async () => {
        vi.useFakeTimers();
        setAthenaEnabled(true);
        // Set user with accepted LLM usage so button is visible
        accountService.userIdentity.set({ selectedLLMUsage: LLMSelectionDecision.CLOUD_AI } as any);
        const participation = createParticipation();
        const exercise = createBaseExercise(ExerciseType.MODELING, false, participation);
        setupComponentInputs(exercise, true);

        await initAndTick();

        const button = debugElement.query(By.css('button'));
        expect(button).not.toBeNull();
        expect(button.nativeElement.disabled).toBe(false);
    });

    it('should count existing Athena results in participation', async () => {
        vi.useFakeTimers();
        setAthenaEnabled(true);
        const participation: StudentParticipation = {
            id: 1,
            submissions: [
                {
                    id: 1,
                    submitted: true,
                    results: [
                        { id: 1, assessmentType: AssessmentType.AUTOMATIC_ATHENA, successful: true } as Result,
                        { id: 2, assessmentType: AssessmentType.AUTOMATIC_ATHENA, successful: true } as Result,
                    ],
                },
            ],
            testRun: false,
        } as StudentParticipation;
        const exercise = createBaseExercise(ExerciseType.TEXT, false, participation);
        setupComponentInputs(exercise);

        await initAndTick();

        expect(component.currentFeedbackRequestCount()).toBe(2);
    });

    describe('feedback request limit', () => {
        it('isFeedbackLimitReached should be true when count is at or above the limit', () => {
            component.currentFeedbackRequestCount.set(component.feedbackRequestLimit);
            expect(component.isFeedbackLimitReached()).toBe(true);

            component.currentFeedbackRequestCount.set(component.feedbackRequestLimit + 5);
            expect(component.isFeedbackLimitReached()).toBe(true);
        });

        it('isFeedbackLimitReached should be false when count is below the limit', () => {
            component.currentFeedbackRequestCount.set(0);
            expect(component.isFeedbackLimitReached()).toBe(false);

            component.currentFeedbackRequestCount.set(component.feedbackRequestLimit - 1);
            expect(component.isFeedbackLimitReached()).toBe(false);
        });

        it('requestAIFeedback should short-circuit when the limit is reached, skipping the modal and the feedback call', async () => {
            vi.useFakeTimers();
            setAthenaEnabled(true);
            const participation = createParticipation();
            const exercise = createBaseExercise(ExerciseType.TEXT, false, participation);
            setupComponentInputs(exercise, true);
            // The plain button: the AI Experience prompt still opens the modal, as choosing needs no free request.
            fixture.componentRef.setInput('showAiExperiencePrompt', false);
            component.hasUserAcceptedLLMUsage.set(false);
            component.currentFeedbackRequestCount.set(component.feedbackRequestLimit);

            const requestSpy = vi.spyOn(courseExerciseService, 'requestFeedback');

            await component.requestAIFeedback();
            await vi.advanceTimersByTimeAsync(0);

            expect(llmModalService.open).not.toHaveBeenCalled();
            expect(requestSpy).not.toHaveBeenCalled();
        });

        it('DEFAULT_ATHENA_FEEDBACK_REQUEST_LIMIT should match the component default', () => {
            expect(component.feedbackRequestLimit).toBe(DEFAULT_ATHENA_FEEDBACK_REQUEST_LIMIT);
        });
    });

    describe('countSuccessfulAthenaFeedbackRequests', () => {
        it('returns 0 when the participation is undefined', () => {
            expect(countSuccessfulAthenaFeedbackRequests(undefined)).toBe(0);
        });

        it('returns 0 when there are no submissions', () => {
            expect(countSuccessfulAthenaFeedbackRequests({ submissions: [] } as any)).toBe(0);
        });

        it('counts only successful Athena results and ignores unsuccessful or manual results', () => {
            const participation = {
                submissions: [
                    {
                        results: [
                            { assessmentType: AssessmentType.AUTOMATIC_ATHENA, successful: true } as Result,
                            { assessmentType: AssessmentType.AUTOMATIC_ATHENA, successful: true } as Result,
                            { assessmentType: AssessmentType.AUTOMATIC_ATHENA, successful: false } as Result,
                            { assessmentType: AssessmentType.MANUAL, successful: true } as Result,
                        ],
                    },
                ],
            } as unknown as StudentParticipation;

            expect(countSuccessfulAthenaFeedbackRequests(participation)).toBe(2);
        });

        it('sums successful Athena results across multiple submissions', () => {
            const participation = {
                submissions: [
                    { results: [{ assessmentType: AssessmentType.AUTOMATIC_ATHENA, successful: true } as Result] },
                    { results: [{ assessmentType: AssessmentType.AUTOMATIC_ATHENA, successful: true } as Result] },
                ],
            } as unknown as StudentParticipation;

            expect(countSuccessfulAthenaFeedbackRequests(participation)).toBe(2);
        });
    });

    it('should not subscribe to result updates when participation has no id', async () => {
        vi.useFakeTimers();
        setAthenaEnabled(true);
        const participation = createParticipation();
        participation.id = undefined as any;
        const exercise = createBaseExercise(ExerciseType.TEXT, false, participation);

        vi.spyOn(exerciseService, 'getExerciseDetails').mockReturnValue(
            of(
                new HttpResponse({
                    body: {
                        exercise: {
                            ...exercise,
                            studentParticipations: [{ ...participation, id: undefined }],
                        },
                    },
                }),
            ),
        );
        fixture.componentRef.setInput('exercise', exercise);

        vi.spyOn(participationWebsocketService, 'subscribeForLatestResultOfParticipation');

        await initAndTick();

        expect(participationWebsocketService.subscribeForLatestResultOfParticipation).not.toHaveBeenCalled();
    });
});

describe('RequestFeedbackButtonComponent accepted HTTP participation', () => {
    let fixture: ComponentFixture<RequestFeedbackButtonComponent>;
    let updates: ParticipationWebsocketService;
    let response: Subject<StudentParticipation>;
    let exercise: Exercise;

    function participationWith(result?: Result): StudentParticipation {
        return { id: 1, testRun: false, submissions: [{ id: 3, submitted: true, results: result ? [result] : [] }] } as StudentParticipation;
    }

    function cachedResult(): Result | undefined {
        return updates.getParticipationsForExercise(1)[0]?.submissions?.[0].results?.[0];
    }

    beforeEach(async () => {
        vi.useFakeTimers();
        await TestBed.configureTestingModule({
            imports: [RequestFeedbackButtonComponent],
            providers: [
                { provide: ProfileService, useClass: MockProfileService },
                { provide: TranslateService, useClass: MockTranslateService },
                { provide: AccountService, useClass: MockAccountService },
                { provide: WebsocketService, useClass: MockWebsocketService },
                { provide: ParticipationService, useClass: MockParticipationService },
                { provide: LLMSelectionModalService, useValue: { open: vi.fn() } },
                { provide: UserService, useValue: { updateLLMSelectionDecision: vi.fn() } },
                provideHttpClient(),
            ],
        }).compileComponents();
        const initial = participationWith();
        exercise = { id: 1, type: ExerciseType.TEXT, course: { athenaFormativeFeedbackEnabled: true }, studentParticipations: [initial] } as Exercise;
        TestBed.inject(AccountService).userIdentity.set({ id: 42, selectedLLMUsage: LLMSelectionDecision.CLOUD_AI } as any);
        vi.spyOn(TestBed.inject(ProfileService), 'getProfileInfo').mockReturnValue({ activeModuleFeatures: [MODULE_FEATURE_ATHENA] } as ProfileInfo);
        vi.spyOn(TestBed.inject(ExerciseService), 'getExerciseDetails').mockReturnValue(of(new HttpResponse({ body: { exercise } })));
        response = new Subject<StudentParticipation>();
        vi.spyOn(TestBed.inject(CourseExerciseService), 'requestFeedback').mockReturnValue(response);
        updates = TestBed.inject(ParticipationWebsocketService);
        updates.addParticipation(initial, exercise);
        fixture = TestBed.createComponent(RequestFeedbackButtonComponent);
        fixture.componentRef.setInput('exercise', exercise);
        fixture.componentRef.setInput('participationId', initial.id);
        fixture.componentRef.setInput('isSubmitted', true);
        fixture.detectChanges();
    });

    afterEach(() => {
        fixture.destroy();
        vi.useRealTimers();
        vi.restoreAllMocks();
    });

    it('publishes a persisted HTTP-only pending result to participation subscribers and unlocks at its deadline', async () => {
        let observed: StudentParticipation | undefined;
        const subscription = updates.subscribeForParticipationChanges().subscribe((participation) => (observed = participation as StudentParticipation));
        const button = fixture.nativeElement.querySelector('button') as HTMLButtonElement;
        button.click();
        await vi.advanceTimersByTimeAsync(0);
        response.next(participationWith({ id: 61, assessmentType: AssessmentType.AUTOMATIC_ATHENA, completionDate: dayjs().add(1, 'second') } as Result));
        fixture.detectChanges();

        expect(cachedResult()?.id).toBe(61);
        expect(observed?.submissions?.[0].results?.[0].id).toBe(61);
        expect(fixture.componentInstance.participation?.submissions?.[0].results?.[0].id).toBe(61);
        expect(button.disabled).toBe(true);

        await vi.advanceTimersByTimeAsync(1001);
        fixture.detectChanges();
        expect(button.disabled).toBe(false);
        subscription.unsubscribe();
    });

    it.each([true, false])('preserves a terminal websocket result when its stale pending HTTP response arrives (successful=%s)', async (successful) => {
        const button = fixture.nativeElement.querySelector('button') as HTMLButtonElement;
        button.click();
        await vi.advanceTimersByTimeAsync(0);
        updates.notifyAllResultSubscribers({
            id: 61,
            assessmentType: AssessmentType.AUTOMATIC_ATHENA,
            successful,
            completionDate: dayjs(),
            submission: { id: 3, participation: { id: 1 } },
        } as Result);
        response.next(participationWith({ id: 61, assessmentType: AssessmentType.AUTOMATIC_ATHENA, completionDate: dayjs().add(5, 'minutes') } as Result));
        fixture.detectChanges();

        expect(cachedResult()).toMatchObject({ id: 61, successful });
        expect(fixture.componentInstance.participation?.submissions?.[0].results?.[0]).toMatchObject({ id: 61, successful });
        expect(fixture.componentInstance.isFeedbackGenerationInProgress()).toBe(false);
        expect(fixture.componentInstance.currentFeedbackRequestCount()).toBe(successful ? 1 : 0);
        expect(button.disabled).toBe(false);
    });

    it.each([true, false])('uses terminal state returned directly over HTTP (successful=%s)', async (successful) => {
        const button = fixture.nativeElement.querySelector('button') as HTMLButtonElement;
        button.click();
        await vi.advanceTimersByTimeAsync(0);
        response.next(participationWith({ id: 61, assessmentType: AssessmentType.AUTOMATIC_ATHENA, successful, completionDate: dayjs() } as Result));
        fixture.detectChanges();

        expect(cachedResult()).toMatchObject({ id: 61, successful });
        expect(fixture.componentInstance.isFeedbackGenerationInProgress()).toBe(false);
        expect(fixture.componentInstance.currentFeedbackRequestCount()).toBe(successful ? 1 : 0);
        expect(button.disabled).toBe(false);
    });
});
