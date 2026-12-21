import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { cloneWith } from 'app/foundation/util/deep-clone.util';
import { IrisSettingsUpdateComponent } from 'app/iris/manage/settings/iris-settings-update/iris-settings-update.component';
import { IrisCourseSettingsDTO, IrisCourseSettingsWithRateLimitDTO } from 'app/iris/shared/entities/settings/iris-course-settings.model';
import { MockComponent, MockPipe, MockProvider } from 'ng-mocks';
import { IrisLogoComponent } from 'app/iris/overview/iris-logo/iris-logo.component';
import { IrisSettingsService } from 'app/iris/manage/settings/shared/iris-settings.service';
import { FaIconComponent } from '@fortawesome/angular-fontawesome';
import { BehaviorSubject, of, throwError } from 'rxjs';
import { MockJhiTranslateDirective } from 'test/helpers/mocks/directive/mock-jhi-translate-directive.directive';
import { HttpErrorResponse, HttpResponse, provideHttpClient } from '@angular/common/http';
import { provideHttpClientTesting } from '@angular/common/http/testing';
import { AlertService } from 'app/foundation/service/alert.service';
import { MockTranslateService } from 'test/helpers/mocks/service/mock-translate.service';
import { TranslateService } from '@ngx-translate/core';
import { AccountService } from 'app/core/auth/account.service';
import { MockAccountService } from 'test/helpers/mocks/service/mock-account.service';
import { FeatureToggleService } from 'app/foundation/feature-toggle/feature-toggle.service';
import { ArtemisTranslatePipe } from 'app/foundation/pipes/artemis-translate.pipe';
import { ActivatedRoute, Params } from '@angular/router';
import { CourseManagementService } from 'app/course/manage/services/course-management.service';
import { Course } from 'app/course/shared/entities/course.model';
import { Exercise, ExerciseType } from 'app/exercise/shared/entities/exercise/exercise.model';

describe('IrisSettingsUpdateComponent', () => {
    let component: IrisSettingsUpdateComponent;
    let fixture: ComponentFixture<IrisSettingsUpdateComponent>;
    let irisSettingsService: IrisSettingsService;
    let alertService: AlertService;
    let accountService: AccountService;
    const routeParamsSubject = new BehaviorSubject<Params>({ courseId: '1' });
    let getCourseSettingsSpy: ReturnType<typeof vi.fn>;

    const mockSettings: IrisCourseSettingsDTO = {
        enabled: true,
        customInstructions: 'Test instructions',
        variant: 'default',
        supportLevel: 'moderate',
        rateLimit: { requests: 100, timeframeHours: 24 },
        proactiveStruggleEnabled: false,
    };

    const mockResponse: IrisCourseSettingsWithRateLimitDTO = {
        courseId: 1,
        settings: mockSettings,
        effectiveRateLimit: { requests: 100, timeframeHours: 24 },
        applicationRateLimitDefaults: { requests: 50, timeframeHours: 12 },
    };

    const exerciseOfType = (id: number, type: ExerciseType) => ({ id, type, title: `Exercise ${id}` }) as Exercise;
    const courseWithExercises = {
        id: 1,
        exercises: [exerciseOfType(1, ExerciseType.PROGRAMMING), exerciseOfType(2, ExerciseType.TEXT), exerciseOfType(3, ExerciseType.MODELING)],
    } as Course;

    beforeEach(() => {
        TestBed.configureTestingModule({
            imports: [MockJhiTranslateDirective, IrisSettingsUpdateComponent, FaIconComponent, MockPipe(ArtemisTranslatePipe), MockComponent(IrisLogoComponent)],
            providers: [
                {
                    provide: IrisSettingsService,
                    useValue: {
                        getCourseSettingsWithRateLimit: vi.fn().mockReturnValue(of(mockResponse)),
                        updateCourseSettings: vi.fn().mockReturnValue(of(new HttpResponse({ body: mockResponse }))),
                    },
                },
                provideHttpClient(),
                provideHttpClientTesting(),
                MockProvider(AlertService),
                { provide: TranslateService, useClass: MockTranslateService },
                { provide: AccountService, useClass: MockAccountService },
                { provide: ActivatedRoute, useValue: { params: routeParamsSubject.asObservable() } },
                { provide: CourseManagementService, useValue: { findWithExercises: vi.fn().mockReturnValue(of(new HttpResponse({ body: courseWithExercises }))) } },
            ],
        }).compileComponents();

        fixture = TestBed.createComponent(IrisSettingsUpdateComponent);
        component = fixture.componentInstance;
        irisSettingsService = TestBed.inject(IrisSettingsService);
        alertService = TestBed.inject(AlertService);
        accountService = TestBed.inject(AccountService);

        // Store spy reference so tests can override return values
        getCourseSettingsSpy = irisSettingsService.getCourseSettingsWithRateLimit as ReturnType<typeof vi.fn>;
        vi.spyOn(accountService, 'isAdmin').mockReturnValue(true);
    });

    afterEach(() => {
        vi.restoreAllMocks();
    });

    it('should create', () => {
        expect(component).toBeDefined();
    });

    describe('Additional Guidelines textarea height', () => {
        let contentHeight: number;
        let pendingFrames: FrameRequestCallback[];

        const textarea = (): HTMLTextAreaElement | null => fixture.nativeElement.querySelector('#customInstructions');

        /** Renders, then runs the animation frames that the rendering requested, as the browser does after a change. */
        async function settle(): Promise<void> {
            fixture.detectChanges();
            await fixture.whenStable();
            fixture.detectChanges();
            pendingFrames.splice(0).forEach((frame) => frame(0));
        }

        beforeEach(async () => {
            contentHeight = 120;
            // jsdom does no layout, so the height of the content is provided, and the animation frames are run by settle()
            vi.spyOn(HTMLTextAreaElement.prototype, 'scrollHeight', 'get').mockImplementation(() => contentHeight);
            pendingFrames = [];
            vi.spyOn(window, 'requestAnimationFrame').mockImplementation((callback: FrameRequestCallback) => pendingFrames.push(callback));
            routeParamsSubject.next({ courseId: '1' });
            fixture.detectChanges();
            await settle();
        });

        it('fits the textarea to its content while the General tab is shown', () => {
            expect(textarea()).not.toBeNull();
            expect(textarea()!.style.height).toBe('120px');
        });

        it('keeps the height when a setting changes on the Admin tab, and fits it again when General is shown', async () => {
            const generalTextarea = textarea()!;
            component['setActiveTab']('admin');
            await settle();

            // the hidden textarea measures as 0, and changing the pipeline variant touches the settings the effect reads
            contentHeight = 0;
            component.updateVariant('advanced');
            await settle();
            expect(generalTextarea.style.height).toBe('120px');

            contentHeight = 160;
            component['setActiveTab']('general');
            await settle();

            expect(textarea()!.style.height).toBe('160px');
        });

        it('never writes a height of 0 for a textarea that is not rendered', async () => {
            const generalTextarea = textarea()!;
            contentHeight = 0;

            component.updateCustomInstructions('changed from outside');
            await settle();

            expect(generalTextarea.style.height).toBe('120px');
        });
    });

    describe('ngOnInit', () => {
        it('should load settings from route params', async () => {
            routeParamsSubject.next({ courseId: '1' });
            const localGetCourseSettingsSpy = vi.spyOn(irisSettingsService, 'getCourseSettingsWithRateLimit');

            component.ngOnInit();
            await fixture.whenStable();

            expect(component.courseId).toBe(1);
            expect(localGetCourseSettingsSpy).toHaveBeenCalled();
            expect(localGetCourseSettingsSpy).toHaveBeenCalledWith(1);
            expect(component.settings()).toEqual(mockSettings);
            expect(component.rateLimitRequests()).toBe(100);
            expect(component.rateLimitTimeframeHours()).toBe(24);
            expect(component.effectiveRateLimit()).toEqual({ requests: 100, timeframeHours: 24 });
            expect(component.applicationDefaults()).toEqual({ requests: 50, timeframeHours: 12 });
            expect(component.isDirty()).toBe(false);
        });

        it('should handle null rateLimit from server', async () => {
            const nullRateLimitResponse: IrisCourseSettingsWithRateLimitDTO = {
                courseId: 1,
                settings: { enabled: true, variant: 'default', rateLimit: undefined as any },
                effectiveRateLimit: { requests: 50, timeframeHours: 12 },
                applicationRateLimitDefaults: { requests: 50, timeframeHours: 12 },
            };
            getCourseSettingsSpy.mockReturnValue(of(nullRateLimitResponse));
            routeParamsSubject.next({ courseId: '1' });

            component.ngOnInit();
            await fixture.whenStable();

            expect(component.rateLimitRequests()).toBeUndefined();
            expect(component.rateLimitTimeframeHours()).toBeUndefined();
        });

        it('should set isAdmin based on account service', () => {
            expect(component.isAdmin()).toBe(true); // Default mock returns true
        });
    });

    describe('loadSettings', () => {
        it('should show error if no courseId', async () => {
            const alertSpy = vi.spyOn(alertService, 'error');
            component.courseId = undefined;

            component.loadSettings();
            await fixture.whenStable();

            expect(alertSpy).toHaveBeenCalledWith('artemisApp.iris.settings.error.noCourseId');
        });

        it('should show error if response is undefined', async () => {
            getCourseSettingsSpy.mockReturnValue(of(undefined));
            const alertSpy = vi.spyOn(alertService, 'error');
            routeParamsSubject.next({ courseId: '1' });
            component.ngOnInit();
            await fixture.whenStable();

            expect(alertSpy).toHaveBeenCalledWith('artemisApp.iris.settings.error.noSettings');
        });

        it('should handle load error', async () => {
            getCourseSettingsSpy.mockReturnValue(throwError(() => new Error('Load failed')));
            const alertSpy = vi.spyOn(alertService, 'error');
            routeParamsSubject.next({ courseId: '1' });
            component.ngOnInit();
            await fixture.whenStable();

            expect(alertSpy).toHaveBeenCalledWith('artemisApp.iris.settings.error.load');
            expect(component.isLoading()).toBe(false);
        });

        it('should set loading states correctly', async () => {
            routeParamsSubject.next({ courseId: '1' });
            component.ngOnInit();
            await fixture.whenStable();
            expect(component.isLoading()).toBe(false);
        });
    });

    describe('saveSettings', () => {
        beforeEach(async () => {
            routeParamsSubject.next({ courseId: '1' });
            component.ngOnInit();
            await fixture.whenStable();
            fixture.detectChanges();
        });

        it('should save settings as admin with rate limit from form fields', async () => {
            vi.spyOn(accountService, 'isAdmin').mockReturnValue(true);
            component.isAdmin.set(true);
            const updateSpy = vi.spyOn(irisSettingsService, 'updateCourseSettings').mockReturnValue(of(new HttpResponse({ body: mockResponse })));
            const alertSpy = vi.spyOn(alertService, 'success');
            await fixture.whenStable();

            // Modify form fields (use spread to avoid mutating shared mock)
            component.settings.set({ ...component.settings()!, enabled: false });
            component.rateLimitRequests.set(200);
            component.rateLimitTimeframeHours.set(48);

            component.saveSettings();
            await fixture.whenStable();

            expect(updateSpy).toHaveBeenCalledOnce();
            const savedSettings = updateSpy.mock.calls[0][1];
            expect(savedSettings.enabled).toBe(false);
            expect(savedSettings.rateLimit).toEqual({ requests: 200, timeframeHours: 48 });
            expect(alertSpy).toHaveBeenCalledWith('artemisApp.iris.settings.success');
            expect(component.isDirty()).toBe(false);
            expect(component.isSaving()).toBe(false);
        });

        it('should send undefined rateLimit when both fields are cleared (revert to defaults)', async () => {
            // Course already has explicit rate limits from mockSettings
            vi.spyOn(accountService, 'isAdmin').mockReturnValue(true);
            component.isAdmin.set(true);
            const updateSpy = vi.spyOn(irisSettingsService, 'updateCourseSettings').mockReturnValue(of(new HttpResponse({ body: mockResponse })));
            await fixture.whenStable();

            // Admin clears both fields to revert to application defaults
            component.rateLimitRequests.set(undefined);
            component.rateLimitTimeframeHours.set(undefined);

            component.saveSettings();
            await fixture.whenStable();

            // Should send undefined rateLimit to use application defaults
            const savedSettings = updateSpy.mock.calls[0][1];
            expect(savedSettings.rateLimit).toBeUndefined();
        });

        it('should send rateLimit object when admin enters values', async () => {
            vi.spyOn(accountService, 'isAdmin').mockReturnValue(true);
            component.isAdmin.set(true);
            const updateSpy = vi.spyOn(irisSettingsService, 'updateCourseSettings').mockReturnValue(of(new HttpResponse({ body: mockResponse })));
            await fixture.whenStable();

            // Admin enters explicit values
            component.rateLimitRequests.set(200);
            component.rateLimitTimeframeHours.set(48);

            component.saveSettings();
            await fixture.whenStable();

            // Should send explicit rateLimit object
            const savedSettings = updateSpy.mock.calls[0][1];
            expect(savedSettings.rateLimit).toEqual({ requests: 200, timeframeHours: 48 });
        });

        it('should not allow non-admins to change variant', async () => {
            vi.spyOn(accountService, 'isAdmin').mockReturnValue(false);
            component.isAdmin.set(false);
            const updateSpy = vi.spyOn(irisSettingsService, 'updateCourseSettings').mockReturnValue(of(new HttpResponse({ body: mockResponse })));
            await fixture.whenStable();

            // Try to change variant as non-admin
            component.settings.set({ ...mockSettings, variant: 'advanced' });

            component.saveSettings();
            await fixture.whenStable();

            // Variant should be restored to original
            const callArgs = updateSpy.mock.calls[0];
            expect(callArgs[1].variant).toBe('default');
        });

        it('should not allow non-admins to change rate limits', async () => {
            vi.spyOn(accountService, 'isAdmin').mockReturnValue(false);
            component.isAdmin.set(false);
            const updateSpy = vi.spyOn(irisSettingsService, 'updateCourseSettings').mockReturnValue(of(new HttpResponse({ body: mockResponse })));
            await fixture.whenStable();

            // Try to change rate limits as non-admin (even though UI shouldn't show these fields)
            component.rateLimitRequests.set(200);
            component.rateLimitTimeframeHours.set(48);

            component.saveSettings();
            await fixture.whenStable();

            // Rate limits should be restored to original from originalSettings
            const callArgs = updateSpy.mock.calls[0];
            expect(callArgs[1].rateLimit).toEqual({ requests: 100, timeframeHours: 24 });
        });

        it('should handle save error with message', async () => {
            const errorResponse = new HttpErrorResponse({
                status: 400,
                error: { message: 'Custom error message' },
            });
            vi.spyOn(irisSettingsService, 'updateCourseSettings').mockReturnValue(throwError(() => errorResponse));
            const alertSpy = vi.spyOn(alertService, 'error');
            await fixture.whenStable();

            component.saveSettings();
            await fixture.whenStable();

            expect(alertSpy).toHaveBeenCalledWith('Custom error message');
            expect(component.isSaving()).toBe(false);
        });

        it('should handle save error without message', async () => {
            vi.spyOn(irisSettingsService, 'updateCourseSettings').mockReturnValue(throwError(() => new Error('Save failed')));
            const alertSpy = vi.spyOn(alertService, 'error');
            await fixture.whenStable();

            component.saveSettings();
            await fixture.whenStable();

            expect(alertSpy).toHaveBeenCalledWith('artemisApp.iris.settings.error.save');
            expect(component.isSaving()).toBe(false);
        });

        it('should do nothing if no courseId', () => {
            const updateSpy = vi.spyOn(irisSettingsService, 'updateCourseSettings');
            component.courseId = undefined;

            component.saveSettings();

            expect(updateSpy).not.toHaveBeenCalled();
        });

        it('should do nothing if no settings', () => {
            const updateSpy = vi.spyOn(irisSettingsService, 'updateCourseSettings');
            component.settings.set(undefined);

            component.saveSettings();

            expect(updateSpy).not.toHaveBeenCalled();
        });
    });

    describe('setEnabled', () => {
        const initComponent = async () => {
            (irisSettingsService.getCourseSettingsWithRateLimit as ReturnType<typeof vi.fn>).mockReturnValue(of(mockResponse));
            (irisSettingsService.updateCourseSettings as ReturnType<typeof vi.fn>).mockReturnValue(of(new HttpResponse({ body: mockResponse })));
            routeParamsSubject.next({ courseId: '1' });
            component.ngOnInit();
            await fixture.whenStable();
        };

        it('should toggle enabled state and auto-save', async () => {
            await initComponent();

            // Override mock for this specific test
            (irisSettingsService.updateCourseSettings as ReturnType<typeof vi.fn>).mockReturnValue(
                of(new HttpResponse({ body: { ...mockResponse, settings: { ...mockSettings, enabled: false } } })),
            );

            component.setEnabled(false);
            await fixture.whenStable();

            expect(component.settings()!.enabled).toBe(false);
            expect(irisSettingsService.updateCourseSettings).toHaveBeenCalledOnce();
        });

        it('should not call save if enabled state is unchanged', async () => {
            await initComponent();

            // Clear any previous calls
            (irisSettingsService.updateCourseSettings as ReturnType<typeof vi.fn>).mockClear();

            // Get current enabled state and try to set it to the same value
            const currentEnabled = component.settings()!.enabled;
            component.setEnabled(currentEnabled);
            await fixture.whenStable();

            // Should not trigger save when setting to same value
            expect(irisSettingsService.updateCourseSettings).not.toHaveBeenCalled();
        });

        it('should revert on error', async () => {
            await initComponent();

            // Store initial enabled state
            const initialEnabled = component.settings()!.enabled;

            (irisSettingsService.updateCourseSettings as ReturnType<typeof vi.fn>).mockReturnValue(throwError(() => new Error('Save failed')));

            // Try to toggle - should revert on error
            component.setEnabled(!initialEnabled);
            await fixture.whenStable();

            // Should revert back to initial state on error
            expect(component.settings()!.enabled).toBe(initialEnabled);
        });

        it('should do nothing if settings are undefined', () => {
            // Reset component state to test undefined case
            component.settings.set(undefined);
            component['originalSettings'].set(undefined);
            expect(() => component.setEnabled(true)).not.toThrow();
        });

        it('should preserve unsaved support-level edits when toggling enabled', async () => {
            await initComponent();

            // Stage an unsaved support-level edit, then toggle the enable switch.
            component.onSupportLevelSliderChange(100);
            expect(component.settings()!.supportLevel).toBe('high');

            const updateSpy = irisSettingsService.updateCourseSettings as ReturnType<typeof vi.fn>;
            updateSpy.mockClear();
            updateSpy.mockImplementation((_courseId: number, settings: IrisCourseSettingsDTO) => of(new HttpResponse({ body: { ...mockResponse, settings } })));

            component.setEnabled(false);
            await fixture.whenStable();

            // The in-progress support-level edit must be carried into the auto-save payload,
            // not silently discarded in favour of the original value.
            const savedSettings = updateSpy.mock.calls[0][1] as IrisCourseSettingsDTO;
            expect(savedSettings.supportLevel).toBe('high');
            expect(savedSettings.enabled).toBe(false);
            expect(component.settings()!.supportLevel).toBe('high');
        });

        it('should not auto-save a partial rateLimit when the form is invalid (admin)', async () => {
            await initComponent();
            component.isAdmin.set(true);

            // Admin leaves the rate-limit form in an invalid, partial state:
            // only requests is filled, timeframe is empty.
            component.rateLimitRequests.set(200);
            component.rateLimitTimeframeHours.set(undefined);
            expect(component.isFormValid()).toBe(false);

            const updateSpy = irisSettingsService.updateCourseSettings as ReturnType<typeof vi.fn>;
            updateSpy.mockClear();
            updateSpy.mockImplementation((_courseId: number, settings: IrisCourseSettingsDTO) => of(new HttpResponse({ body: { ...mockResponse, settings } })));

            component.setEnabled(false);
            await fixture.whenStable();

            // The auto-save must keep the persisted rateLimit rather than sending the
            // partial { requests: 200, timeframeHours: undefined } override.
            const savedSettings = updateSpy.mock.calls[0][1] as IrisCourseSettingsDTO;
            expect(savedSettings.rateLimit).toEqual({ requests: 100, timeframeHours: 24 });
            expect(savedSettings.enabled).toBe(false);
        });
    });

    describe('solution study', () => {
        it('offers the programming and text exercises and toggles them without a change of order counting as one', async () => {
            component.ngOnInit();
            await fixture.whenStable();
            expect(component.studyExerciseCandidates().map((exercise) => exercise.id)).toEqual([1, 2]);

            component.updateSolutionStudyExercise(2, true);
            component.updateSolutionStudyExercise(1, true);
            expect(component.settings()?.solutionStudyExerciseIds).toEqual([2, 1]);
            expect(component.isDirty()).toBe(true);

            component.updateSolutionStudyExercise(2, false);
            component.updateSolutionStudyExercise(1, false);
            expect(component.settings()?.solutionStudyExerciseIds).toEqual([]);
            // The server omits an empty list, so the cleared list equals the loaded settings.
            expect(component.isDirty()).toBe(false);
        });
    });

    describe('updateProactiveStruggleEnabled', () => {
        it('updateProactiveStruggleEnabled sets the flag on the settings signal', () => {
            component.settings.set(cloneWith(mockSettings, { proactiveStruggleEnabled: false }));
            component.updateProactiveStruggleEnabled(true);
            expect(component.settings()?.proactiveStruggleEnabled).toBe(true);
        });

        it('sends a non-admin change to the server instead of restoring it', async () => {
            routeParamsSubject.next({ courseId: '1' });
            component.ngOnInit();
            await fixture.whenStable();

            vi.spyOn(accountService, 'isAdmin').mockReturnValue(false);
            component.isAdmin.set(false);
            const updateSpy = vi.spyOn(irisSettingsService, 'updateCourseSettings').mockReturnValue(of(new HttpResponse({ body: mockResponse })));

            component.settings.set(cloneWith(component.settings()!, { proactiveStruggleEnabled: true, legacyBuildTriggersEnabled: false }));
            component.saveSettings();
            await fixture.whenStable();

            expect(updateSpy.mock.calls[0][1].proactiveStruggleEnabled).toBe(true);
            expect(updateSpy.mock.calls[0][1].legacyBuildTriggersEnabled).toBe(false);
        });
    });

    describe('updateLegacyBuildTriggersEnabled', () => {
        it('writes an explicit decision, which is what ends the undecided state', () => {
            component.settings.set(cloneWith(mockSettings, { legacyBuildTriggersEnabled: undefined }));

            component.updateLegacyBuildTriggersEnabled(false);

            expect(component.settings()?.legacyBuildTriggersEnabled).toBe(false);
        });

        it('an explicit false survives the enabled-toggle auto-save', async () => {
            // The path that made the field nullable in the first place: flipping "Iris enabled" auto-saves the whole
            // payload. If that save dropped or inverted the admin's opt-out, Artemis' own proactive events would come
            // back on a study course without anyone touching the switch.
            routeParamsSubject.next({ courseId: '1' });
            component.ngOnInit();
            await fixture.whenStable();

            const updateSpy = vi.spyOn(irisSettingsService, 'updateCourseSettings').mockReturnValue(of(new HttpResponse({ body: mockResponse })));
            component.settings.set(cloneWith(component.settings()!, { legacyBuildTriggersEnabled: false, enabled: true }));

            component.setEnabled(false);
            await fixture.whenStable();

            expect(updateSpy.mock.calls[0][1].legacyBuildTriggersEnabled).toBe(false);
        });

        it('treats an undecided course as on, so a stored opt-out is never invented', () => {
            // `?? true`, never `!!`: absent means "no admin decided", and every course behaved as on before the
            // field existed. Collapsing it to false here would show the toggle off for the whole installation.
            component.settings.set(cloneWith(mockSettings, { legacyBuildTriggersEnabled: undefined, proactiveStruggleEnabled: true }));
            expect(component.bothProactiveMechanismsActive()).toBe(true);

            component.settings.set(cloneWith(mockSettings, { legacyBuildTriggersEnabled: false, proactiveStruggleEnabled: true }));
            expect(component.bothProactiveMechanismsActive()).toBe(false);

            component.settings.set(cloneWith(mockSettings, { legacyBuildTriggersEnabled: true, proactiveStruggleEnabled: false }));
            expect(component.bothProactiveMechanismsActive()).toBe(false);
        });

        it('keeps a course that opted in visible while the switch is locked', async () => {
            // The course keeps its decision for when the installation turns the mechanism back on, so the switch
            // has to render checked AND disabled. Asserted on the DOM: the model alone would not catch a
            // ControlValueAccessor that drops its value once the control is disabled.
            vi.spyOn(TestBed.inject(FeatureToggleService), 'getFeatureToggleActive').mockReturnValue(of(false));
            const locked = TestBed.createComponent(IrisSettingsUpdateComponent);
            locked.detectChanges();
            await locked.whenStable();

            locked.componentInstance.settings.set(cloneWith(mockSettings, { proactiveStruggleEnabled: true }));
            locked.detectChanges();
            await locked.whenStable();
            locked.detectChanges();

            const toggle = locked.nativeElement.querySelector('#proactiveStruggleEnabled') as HTMLInputElement;
            expect(toggle.checked).toBe(true);
            expect(toggle.disabled).toBe(true);
        });

        it('reports nothing armed while the installation serves no struggle detection', () => {
            // A course can hold proactiveStruggleEnabled true on an installation whose runtime toggle is off.
            // Warning about two mechanisms firing at once would be wrong there: only one of them can fire.
            vi.spyOn(TestBed.inject(FeatureToggleService), 'getFeatureToggleActive').mockReturnValue(of(false));
            const unavailable = TestBed.createComponent(IrisSettingsUpdateComponent).componentInstance;

            unavailable.settings.set(cloneWith(mockSettings, { legacyBuildTriggersEnabled: true, proactiveStruggleEnabled: true }));

            expect(unavailable.struggleAvailable()).toBe(false);
            expect(unavailable.bothProactiveMechanismsActive()).toBe(false);
        });
    });

    describe('getCustomInstructionsLength', () => {
        it('should return length of custom instructions', () => {
            component.settings.set({ ...mockSettings, customInstructions: 'Test' });
            expect(component.getCustomInstructionsLength()).toBe(4);

            component.settings.set({ ...mockSettings, customInstructions: 'Hello World' });
            expect(component.getCustomInstructionsLength()).toBe(11);
        });

        it('should return 0 if custom instructions are undefined', () => {
            component.settings.set({ ...mockSettings, customInstructions: undefined });
            expect(component.getCustomInstructionsLength()).toBe(0);
        });

        it('should return 0 if settings are undefined', () => {
            component.settings.set(undefined);
            expect(component.getCustomInstructionsLength()).toBe(0);
        });
    });

    describe('support level', () => {
        const initComponent = async () => {
            (irisSettingsService.getCourseSettingsWithRateLimit as ReturnType<typeof vi.fn>).mockReturnValue(of(mockResponse));
            routeParamsSubject.next({ courseId: '1' });
            component.ngOnInit();
            await fixture.whenStable();
        };

        it('should map support level to slider value (low=0, moderate=50, high=100)', async () => {
            await initComponent();

            component.settings.set({ ...component.settings()!, supportLevel: 'low' });
            expect(component.supportLevelSliderValue()).toBe(0);

            component.settings.set({ ...component.settings()!, supportLevel: 'moderate' });
            expect(component.supportLevelSliderValue()).toBe(50);

            component.settings.set({ ...component.settings()!, supportLevel: 'high' });
            expect(component.supportLevelSliderValue()).toBe(100);
        });

        it('should default slider value to 50 when supportLevel is undefined', async () => {
            await initComponent();

            component.settings.set({ ...component.settings()!, supportLevel: undefined });

            expect(component.currentSupportLevel()).toBe('moderate');
            expect(component.supportLevelSliderValue()).toBe(50);
        });

        it('should set supportLevel to low when slider moves to 0', async () => {
            await initComponent();

            component.onSupportLevelSliderChange(0);

            expect(component.settings()!.supportLevel).toBe('low');
        });

        it('should set supportLevel to high when slider moves to 100', async () => {
            await initComponent();

            component.onSupportLevelSliderChange(100);

            expect(component.settings()!.supportLevel).toBe('high');
        });

        it('should fall back to moderate for an unmapped slider value', async () => {
            await initComponent();

            component.onSupportLevelSliderChange(42);

            expect(component.settings()!.supportLevel).toBe('moderate');
        });

        it('should not throw when settings are undefined', async () => {
            await initComponent();
            component.settings.set(undefined);

            expect(() => component.onSupportLevelSliderChange(0)).not.toThrow();
        });

        it('should mark the form dirty after changing the support level and clean after reverting', async () => {
            await initComponent();
            expect(component.isDirty()).toBe(false);

            // mockSettings starts at 'moderate'; switch to 'high'
            component.onSupportLevelSliderChange(100);
            expect(component.isDirty()).toBe(true);

            // Revert to the original 'moderate'
            component.onSupportLevelSliderChange(50);
            expect(component.isDirty()).toBe(false);
        });

        it('should expose one tick per support level, in order', async () => {
            await initComponent();

            expect(component.supportLevelTicks).toEqual([
                { level: 'low', value: 0 },
                { level: 'moderate', value: 50 },
                { level: 'high', value: 100 },
            ]);
        });
    });

    describe('reset to default', () => {
        const initComponent = async () => {
            (irisSettingsService.getCourseSettingsWithRateLimit as ReturnType<typeof vi.fn>).mockReturnValue(of(mockResponse));
            routeParamsSubject.next({ courseId: '1' });
            component.ngOnInit();
            await fixture.whenStable();
        };

        it('should reset supportLevel and customInstructions to their defaults and persist', async () => {
            await initComponent();
            const updateSpy = vi.spyOn(irisSettingsService, 'updateCourseSettings');
            // Move both General-tab fields away from their defaults
            component.settings.set({ ...component.settings()!, supportLevel: 'low', customInstructions: 'some custom text' });

            component.resetToDefault();

            const saved = updateSpy.mock.calls[0][1];
            expect(saved.supportLevel).toBe('moderate');
            // createDefaultCourseSettings() omits customInstructions; saveSettings() normalizes empty -> undefined
            expect(saved.customInstructions).toBeUndefined();
        });

        it('should leave the admin-only variant and rateLimit untouched on reset', async () => {
            await initComponent();
            const updateSpy = vi.spyOn(irisSettingsService, 'updateCourseSettings');

            component.resetToDefault();

            const saved = updateSpy.mock.calls[0][1];
            // mockSettings: variant 'default', rateLimit {100, 24} — must survive the reset
            expect(saved.variant).toBe('default');
            expect(saved.rateLimit).toEqual({ requests: 100, timeframeHours: 24 });
        });

        it('should keep the persisted rateLimit when resetting with an invalid admin rate-limit draft', async () => {
            await initComponent();
            const updateSpy = vi.spyOn(irisSettingsService, 'updateCourseSettings');
            component.rateLimitRequests.set(200);
            component.rateLimitTimeframeHours.set(undefined);
            expect(component.isFormValid()).toBe(false);

            component.resetToDefault();

            const saved = updateSpy.mock.calls[0][1];
            expect(saved.supportLevel).toBe('moderate');
            expect(saved.customInstructions).toBeUndefined();
            expect(saved.rateLimit).toEqual({ requests: 100, timeframeHours: 24 });
        });

        it('should not throw or persist when settings are undefined', async () => {
            await initComponent();
            const updateSpy = vi.spyOn(irisSettingsService, 'updateCourseSettings');
            component.settings.set(undefined);

            expect(() => component.resetToDefault()).not.toThrow();
            expect(updateSpy).not.toHaveBeenCalled();
        });

        it('should not persist when the General-tab fields are already at their defaults', async () => {
            await initComponent();
            const updateSpy = vi.spyOn(irisSettingsService, 'updateCourseSettings');
            // Both General-tab fields already hold their default values
            component.settings.set({ ...component.settings()!, supportLevel: 'moderate', customInstructions: undefined });

            component.resetToDefault();

            // Idempotent click — no unnecessary network request
            expect(updateSpy).not.toHaveBeenCalled();
        });

        it('should treat empty-string custom instructions as already default', async () => {
            await initComponent();
            const updateSpy = vi.spyOn(irisSettingsService, 'updateCourseSettings');
            // Empty string normalizes to undefined, matching the default
            component.settings.set({ ...component.settings()!, supportLevel: 'moderate', customInstructions: '' });

            component.resetToDefault();

            expect(updateSpy).not.toHaveBeenCalled();
        });
    });

    describe('active tab', () => {
        it('should default the active tab to general', () => {
            expect(component.activeTab()).toBe('general');
        });

        it('should update the active tab from a string value', () => {
            component['setActiveTab']('admin');
            expect(component.activeTab()).toBe('admin');
        });

        it('should coerce a numeric tab value to a string', () => {
            component['setActiveTab'](2);
            expect(component.activeTab()).toBe('2');
        });

        it('should ignore an undefined tab value', () => {
            component['setActiveTab']('admin');
            component['setActiveTab'](undefined);
            expect(component.activeTab()).toBe('admin');
        });
    });

    describe('admin tab', () => {
        it('should not render the admin tab when isAdmin() is false', async () => {
            vi.spyOn(accountService, 'isAdmin').mockReturnValue(false);
            (irisSettingsService.getCourseSettingsWithRateLimit as ReturnType<typeof vi.fn>).mockReturnValue(of(mockResponse));
            routeParamsSubject.next({ courseId: '1' });
            component.isAdmin.set(false);
            component.ngOnInit();
            await fixture.whenStable();
            fixture.detectChanges();

            expect(fixture.nativeElement.querySelector('tumaet-ui-tab-panel[value="admin"]')).toBeNull();
        });

        it('should render the admin tab when isAdmin() is true', async () => {
            (irisSettingsService.getCourseSettingsWithRateLimit as ReturnType<typeof vi.fn>).mockReturnValue(of(mockResponse));
            routeParamsSubject.next({ courseId: '1' });
            component.isAdmin.set(true);
            component.ngOnInit();
            await fixture.whenStable();
            fixture.detectChanges();

            expect(fixture.nativeElement.querySelector('tumaet-ui-tab-panel[value="admin"]')).not.toBeNull();
        });
    });

    describe('dirty checking', () => {
        const initComponent = async () => {
            (irisSettingsService.getCourseSettingsWithRateLimit as ReturnType<typeof vi.fn>).mockReturnValue(of(mockResponse));
            routeParamsSubject.next({ courseId: '1' });
            component.ngOnInit();
            await fixture.whenStable();
        };

        it('should detect changes and set isDirty', async () => {
            await initComponent();

            expect(component.isDirty()).toBe(false);

            // Make a change to customInstructions
            component.settings.set({ ...component.settings()!, customInstructions: 'Changed instructions' });

            expect(component.isDirty()).toBe(true);
        });

        it('should not mark as dirty if no changes', async () => {
            await initComponent();

            expect(component.isDirty()).toBe(false);

            // No changes made - isDirty should still be false
            expect(component.isDirty()).toBe(false);
        });

        it('should detect rate limit changes and set isDirty', async () => {
            await initComponent();

            expect(component.isDirty()).toBe(false);

            // Change only rate limit fields
            component.rateLimitRequests.set(999);

            expect(component.isDirty()).toBe(true);
        });

        it('should reset isDirty to false when changes are reverted', async () => {
            await initComponent();

            expect(component.isDirty()).toBe(false);

            // Store the original value
            const originalInstructions = component.settings()!.customInstructions;

            // Make a change to customInstructions
            component.settings.set({ ...component.settings()!, customInstructions: 'Some completely different instructions' });
            expect(component.isDirty()).toBe(true);

            // Revert the change to original
            component.settings.set({ ...component.settings()!, customInstructions: originalInstructions });
            expect(component.isDirty()).toBe(false);
        });
    });

    describe('canDeactivate', () => {
        it('should allow deactivation when not dirty', async () => {
            routeParamsSubject.next({ courseId: '1' });
            component.ngOnInit();
            await fixture.whenStable();
            // No changes made, isDirty should be false
            expect(component.canDeactivate()).toBe(true);
        });

        it('should prevent deactivation when dirty', async () => {
            routeParamsSubject.next({ courseId: '1' });
            component.ngOnInit();
            await fixture.whenStable();
            // Make a change to trigger dirty state
            component.settings.set({ ...component.settings()!, customInstructions: 'Changed' });
            expect(component.canDeactivate()).toBe(false);
        });
    });

    describe('CUSTOM_INSTRUCTIONS_MAX_LENGTH', () => {
        it('should be set to 2048', () => {
            expect(component.CUSTOM_INSTRUCTIONS_MAX_LENGTH).toBe(2048);
        });
    });

    describe('rate limit validation', () => {
        beforeEach(async () => {
            routeParamsSubject.next({ courseId: '1' });
            component.ngOnInit();
            await fixture.whenStable();
        });

        it('should be valid when both fields are empty (use defaults)', async () => {
            component.rateLimitRequests.set(undefined);
            component.rateLimitTimeframeHours.set(undefined);

            expect(component.rateLimitRequestsError()).toBeUndefined();
            expect(component.rateLimitTimeframeError()).toBeUndefined();
            expect(component.isFormValid()).toBe(true);
        });

        it('should be valid when both fields are filled with valid values', async () => {
            component.rateLimitRequests.set(100);
            component.rateLimitTimeframeHours.set(24);

            expect(component.rateLimitRequestsError()).toBeUndefined();
            expect(component.rateLimitTimeframeError()).toBeUndefined();
            expect(component.isFormValid()).toBe(true);
        });

        it('should be valid when requests is 0 and timeframe is positive', async () => {
            component.rateLimitRequests.set(0);
            component.rateLimitTimeframeHours.set(24);

            expect(component.rateLimitRequestsError()).toBeUndefined();
            expect(component.rateLimitTimeframeError()).toBeUndefined();
            expect(component.isFormValid()).toBe(true);
        });

        it('should mark timeframe field as invalid when only requests is filled', async () => {
            component.rateLimitRequests.set(100);
            component.rateLimitTimeframeHours.set(undefined);

            expect(component.rateLimitRequestsError()).toBeUndefined();
            expect(component.rateLimitTimeframeError()).toBe('artemisApp.iris.settings.rateLimitValidation.bothRequired');
            expect(component.isFormValid()).toBe(false);
        });

        it('should mark requests field as invalid when only timeframe is filled', async () => {
            component.rateLimitRequests.set(undefined);
            component.rateLimitTimeframeHours.set(24);

            expect(component.rateLimitRequestsError()).toBe('artemisApp.iris.settings.rateLimitValidation.bothRequired');
            expect(component.rateLimitTimeframeError()).toBeUndefined();
            expect(component.isFormValid()).toBe(false);
        });

        it('should mark requests field as invalid when requests is negative', async () => {
            component.rateLimitRequests.set(-1);
            component.rateLimitTimeframeHours.set(24);

            expect(component.rateLimitRequestsError()).toBe('artemisApp.iris.settings.rateLimitValidation.requestsNonNegative');
            expect(component.rateLimitTimeframeError()).toBeUndefined();
            expect(component.isFormValid()).toBe(false);
        });

        it('should mark timeframe field as invalid when timeframe is zero', async () => {
            component.rateLimitRequests.set(100);
            component.rateLimitTimeframeHours.set(0);

            expect(component.rateLimitRequestsError()).toBeUndefined();
            expect(component.rateLimitTimeframeError()).toBe('artemisApp.iris.settings.rateLimitValidation.timeframePositive');
            expect(component.isFormValid()).toBe(false);
        });

        it('should mark timeframe field as invalid when timeframe is negative', async () => {
            component.rateLimitRequests.set(100);
            component.rateLimitTimeframeHours.set(-1);

            expect(component.rateLimitRequestsError()).toBeUndefined();
            expect(component.rateLimitTimeframeError()).toBe('artemisApp.iris.settings.rateLimitValidation.timeframePositive');
            expect(component.isFormValid()).toBe(false);
        });

        it('should handle empty string as empty value for requests', async () => {
            component.rateLimitRequests.set('' as unknown as number);
            component.rateLimitTimeframeHours.set(undefined);

            // Both effectively empty, should be valid
            expect(component.rateLimitRequestsError()).toBeUndefined();
            expect(component.rateLimitTimeframeError()).toBeUndefined();
            expect(component.isFormValid()).toBe(true);
        });

        it('should handle empty string as empty value for timeframe', async () => {
            component.rateLimitRequests.set(undefined);
            component.rateLimitTimeframeHours.set('' as unknown as number);

            // Both effectively empty, should be valid
            expect(component.rateLimitRequestsError()).toBeUndefined();
            expect(component.rateLimitTimeframeError()).toBeUndefined();
            expect(component.isFormValid()).toBe(true);
        });

        it('should mark both fields as invalid when both have errors', async () => {
            component.rateLimitRequests.set(-5);
            component.rateLimitTimeframeHours.set(-3);

            expect(component.rateLimitRequestsError()).toBe('artemisApp.iris.settings.rateLimitValidation.requestsNonNegative');
            expect(component.rateLimitTimeframeError()).toBe('artemisApp.iris.settings.rateLimitValidation.timeframePositive');
            expect(component.isFormValid()).toBe(false);
        });
    });

    describe('effective rate limit preview', () => {
        beforeEach(async () => {
            routeParamsSubject.next({ courseId: '1' });
            component.ngOnInit();
            await fixture.whenStable();
        });

        it('should return application defaults when both fields are empty', async () => {
            component.rateLimitRequests.set(undefined);
            component.rateLimitTimeframeHours.set(undefined);

            expect(component.effectiveRateLimitPreview()).toEqual({ requests: 50, timeframeHours: 12 });
        });

        it('should return entered values when both fields are filled', async () => {
            component.rateLimitRequests.set(200);
            component.rateLimitTimeframeHours.set(48);

            expect(component.effectiveRateLimitPreview()).toEqual({ requests: 200, timeframeHours: 48 });
        });

        it('should merge entered values with defaults when only requests is filled', async () => {
            component.rateLimitRequests.set(200);
            component.rateLimitTimeframeHours.set(undefined);

            expect(component.effectiveRateLimitPreview()).toEqual({ requests: 200, timeframeHours: 12 });
        });

        it('should merge entered values with defaults when only timeframe is filled', async () => {
            component.rateLimitRequests.set(undefined);
            component.rateLimitTimeframeHours.set(48);

            expect(component.effectiveRateLimitPreview()).toEqual({ requests: 50, timeframeHours: 48 });
        });

        it('should handle zero requests as a valid value', async () => {
            component.rateLimitRequests.set(0);
            component.rateLimitTimeframeHours.set(24);

            expect(component.effectiveRateLimitPreview()).toEqual({ requests: 0, timeframeHours: 24 });
        });

        it('should treat empty string as empty value', async () => {
            component.rateLimitRequests.set('' as unknown as number);
            component.rateLimitTimeframeHours.set('' as unknown as number);

            expect(component.effectiveRateLimitPreview()).toEqual({ requests: 50, timeframeHours: 12 });
        });
    });

    describe('isEffectiveRateLimitUnlimited', () => {
        beforeEach(async () => {
            routeParamsSubject.next({ courseId: '1' });
            component.ngOnInit();
            await fixture.whenStable();
        });

        it('should return false when defaults have values', async () => {
            component.rateLimitRequests.set(undefined);
            component.rateLimitTimeframeHours.set(undefined);
            // applicationDefaults is { requests: 50, timeframeHours: 12 }

            expect(component.isEffectiveRateLimitUnlimited()).toBe(false);
        });

        it('should return false when explicit values are set', async () => {
            component.rateLimitRequests.set(100);
            component.rateLimitTimeframeHours.set(24);

            expect(component.isEffectiveRateLimitUnlimited()).toBe(false);
        });

        it('should return true when defaults are null', async () => {
            // Simulate unlimited defaults
            component.applicationDefaults.set({ requests: undefined, timeframeHours: undefined });
            component.rateLimitRequests.set(undefined);
            component.rateLimitTimeframeHours.set(undefined);

            expect(component.isEffectiveRateLimitUnlimited()).toBe(true);
        });
    });

    describe('hasEffectiveRequestsLimit and hasEffectiveTimeframeLimit', () => {
        beforeEach(async () => {
            routeParamsSubject.next({ courseId: '1' });
            component.ngOnInit();
            await fixture.whenStable();
        });

        it('should return true when defaults have values and fields are empty', async () => {
            component.rateLimitRequests.set(undefined);
            component.rateLimitTimeframeHours.set(undefined);

            expect(component.hasEffectiveRequestsLimit()).toBe(true);
            expect(component.hasEffectiveTimeframeLimit()).toBe(true);
        });

        it('should return true when explicit values are set', async () => {
            component.rateLimitRequests.set(100);
            component.rateLimitTimeframeHours.set(24);

            expect(component.hasEffectiveRequestsLimit()).toBe(true);
            expect(component.hasEffectiveTimeframeLimit()).toBe(true);
        });

        it('should return true for requests when requests is 0', async () => {
            component.rateLimitRequests.set(0);
            component.rateLimitTimeframeHours.set(24);

            expect(component.hasEffectiveRequestsLimit()).toBe(true);
        });

        it('should return false when defaults are null and fields are empty', async () => {
            component.applicationDefaults.set({ requests: undefined, timeframeHours: undefined });
            component.rateLimitRequests.set(undefined);
            component.rateLimitTimeframeHours.set(undefined);

            expect(component.hasEffectiveRequestsLimit()).toBe(false);
            expect(component.hasEffectiveTimeframeLimit()).toBe(false);
        });
    });
});
