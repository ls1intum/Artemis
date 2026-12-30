import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { WritableSignal } from '@angular/core';
import { FeedbackLearnerProfileComponent } from './feedback-learner-profile.component';
import { LearnerProfileApi } from 'app/openapi/api/learner-profile-api';
import { LearnerProfile } from 'app/openapi/model/learner-profile';
import { of, throwError } from 'rxjs';
import { MockTranslateService } from 'test/helpers/mocks/service/mock-translate.service';
import { TranslateService } from '@ngx-translate/core';
import { provideHttpClient } from '@angular/common/http';
import { provideHttpClientTesting } from '@angular/common/http/testing';
import { MockProvider } from 'ng-mocks';
import { HttpErrorResponse } from '@angular/common/http';
import { AlertService, AlertType } from 'app/foundation/service/alert.service';
import { MockAlertService } from 'test/helpers/mocks/service/mock-alert.service';

describe('FeedbackLearnerProfileComponent', () => {
    let component: FeedbackLearnerProfileComponent;
    let fixture: ComponentFixture<FeedbackLearnerProfileComponent>;
    let learnerProfileApi: LearnerProfileApi;
    let alertService: AlertService;

    const mockProfile: LearnerProfile = {
        id: 1,
        feedbackDetail: 1,
        feedbackFormality: 3,
    };

    beforeEach(async () => {
        await TestBed.configureTestingModule({
            imports: [FeedbackLearnerProfileComponent],
            providers: [
                { provide: TranslateService, useClass: MockTranslateService },
                { provide: AlertService, useClass: MockAlertService },
                MockProvider(LearnerProfileApi),
                provideHttpClient(),
                provideHttpClientTesting(),
            ],
        }).compileComponents();

        fixture = TestBed.createComponent(FeedbackLearnerProfileComponent);
        component = fixture.componentInstance;
        learnerProfileApi = TestBed.inject(LearnerProfileApi);
        alertService = TestBed.inject(AlertService);

        vi.spyOn(learnerProfileApi, 'getOrCreateLearnerProfile').mockReturnValue(of(mockProfile));
        vi.spyOn(learnerProfileApi, 'updateLearnerProfile').mockReturnValue(of(mockProfile));

        fixture.detectChanges();
        await fixture.whenStable();
        fixture.detectChanges();
        await fixture.whenStable();
    });

    afterEach(() => {
        vi.restoreAllMocks();
    });

    it('should create', () => {
        expect(component).toBeTruthy();
        expect(component.learnerProfile()).toEqual(mockProfile);
    });

    describe('Making put requests', () => {
        it('should update profile on successful request', async () => {
            // Arrange
            const newProfile: LearnerProfile = {
                id: mockProfile.id,
                feedbackDetail: 2,
                feedbackFormality: 3,
            };

            component.learnerProfile.set(mockProfile);
            component.disabled.set(false);
            component.feedbackDetail.set(newProfile.feedbackDetail);
            component.feedbackFormality.set(newProfile.feedbackFormality);

            const putSpy = vi.spyOn(learnerProfileApi, 'updateLearnerProfile').mockReturnValue(of(newProfile));
            const addAlertSpy = vi.spyOn(alertService, 'addAlert');
            const closeAllSpy = vi.spyOn(alertService, 'closeAll');

            // Act
            await component.onToggleChange();
            await fixture.whenStable();
            fixture.detectChanges();

            // Assert
            expect(putSpy).toHaveBeenCalledWith(newProfile);
            expect(component.learnerProfile()).toEqual(newProfile);
            expect(closeAllSpy).toHaveBeenCalled();
            expect(addAlertSpy).toHaveBeenCalledWith({
                type: AlertType.SUCCESS,
                message: 'artemisApp.learnerProfile.feedbackLearnerProfile.profileSaved',
            });
        });

        it('should error on bad request', async () => {
            // Arrange
            const newProfile: LearnerProfile = {
                id: mockProfile.id,
                feedbackDetail: 2,
                feedbackFormality: 2,
            };

            // Set initial state
            component.learnerProfile.set(mockProfile);
            component.disabled.set(false);

            // Set new values
            component.feedbackDetail.set(newProfile.feedbackDetail);
            component.feedbackFormality.set(newProfile.feedbackFormality);

            // Mock the API call to fail
            const putSpy = vi.spyOn(learnerProfileApi, 'updateLearnerProfile').mockReturnValue(throwError(() => new Error('Bad Request')));

            // Act
            await component.onToggleChange();
            await fixture.whenStable();
            fixture.detectChanges();

            // Assert
            expect(putSpy).toHaveBeenCalledWith(newProfile);
            // The profile should remain unchanged
            expect(component.learnerProfile()).toEqual(mockProfile);
            // The signals should keep their new values since the component doesn't reset them on error
            expect(component.feedbackDetail()).toBe(newProfile.feedbackDetail);
            expect(component.feedbackFormality()).toBe(newProfile.feedbackFormality);
        });
    });

    it('should not update profile if no profile exists', async () => {
        component.learnerProfile.set(undefined);
        await component.onToggleChange();
        await fixture.whenStable();

        expect(learnerProfileApi.updateLearnerProfile).not.toHaveBeenCalled();
    });

    describe('Error handling', () => {
        beforeEach(() => {
            // Reset the component state
            component.learnerProfile.set(undefined);
            component.disabled.set(true);
            // Clear any existing mocks
            vi.restoreAllMocks();
        });

        it('should handle HTTP errors with specific message', async () => {
            // Arrange
            const httpError = new HttpErrorResponse({
                error: 'Server Error',
                status: 500,
                statusText: 'Internal Server Error',
            });
            const addAlertSpy = vi.spyOn(alertService, 'addAlert');
            vi.spyOn(learnerProfileApi, 'getOrCreateLearnerProfile').mockReturnValue(throwError(() => httpError));

            // Act
            await component['initializeFeedbackLearnerProfileComponent']();
            await fixture.whenStable();

            // Assert
            expect(component.learnerProfile()).toBeUndefined();
            expect(component.disabled()).toBeTruthy();
            expect(addAlertSpy).toHaveBeenCalledWith({
                type: AlertType.DANGER,
                message: 'Http failure response for (unknown url): 500 Internal Server Error',
            });
        });

        it('should handle non-HTTP errors with generic message', async () => {
            // Arrange
            const genericError = new Error('Network error');
            const addAlertSpy = vi.spyOn(alertService, 'addAlert');
            vi.spyOn(learnerProfileApi, 'getOrCreateLearnerProfile').mockReturnValue(throwError(() => genericError));

            // Act
            await component['initializeFeedbackLearnerProfileComponent']();
            await fixture.whenStable();

            // Assert
            expect(component.learnerProfile()).toBeUndefined();
            expect(component.disabled()).toBeTruthy();
            expect(addAlertSpy).toHaveBeenCalledWith({
                type: AlertType.DANGER,
                message: 'artemisApp.learnerProfile.feedbackLearnerProfile.error',
            });
        });

        it('should handle HTTP errors during profile update', async () => {
            // Arrange
            component.learnerProfile.set(mockProfile);
            component.disabled.set(false);
            const httpError = new HttpErrorResponse({
                error: 'Update Failed',
                status: 500,
                statusText: 'Internal Server Error',
            });
            const addAlertSpy = vi.spyOn(alertService, 'addAlert');
            vi.spyOn(learnerProfileApi, 'updateLearnerProfile').mockReturnValue(throwError(() => httpError));

            // Act
            await component.onToggleChange();
            await fixture.whenStable();

            // Assert
            expect(component.learnerProfile()).toEqual(mockProfile); // Profile should remain unchanged
            expect(component.disabled()).toBeFalsy(); // Component should remain enabled
            expect(addAlertSpy).toHaveBeenCalledWith({
                type: AlertType.DANGER,
                message: 'Http failure response for (unknown url): 500 Internal Server Error',
            });
        });
    });

    it('should update all profile values when profile is loaded', async () => {
        // Arrange
        const newProfile: LearnerProfile = {
            id: 1,
            feedbackDetail: 1,
            feedbackFormality: 3,
        };

        // Mock the API to return our new profile
        vi.spyOn(learnerProfileApi, 'getOrCreateLearnerProfile').mockReturnValue(of(newProfile));

        // Act
        await component['initializeFeedbackLearnerProfileComponent']();
        await fixture.whenStable();

        // Assert
        expect(component.feedbackDetail()).toBe(newProfile.feedbackDetail);
        expect(component.feedbackFormality()).toBe(newProfile.feedbackFormality);
    });

    describe('Profile validation', () => {
        it('should handle successful profile update with success alert', async () => {
            // Arrange
            const newProfile: LearnerProfile = {
                id: mockProfile.id,
                feedbackDetail: 1,
                feedbackFormality: 3,
            };

            component.learnerProfile.set(mockProfile);
            component.disabled.set(false);
            component.feedbackDetail.set(newProfile.feedbackDetail);
            component.feedbackFormality.set(newProfile.feedbackFormality);

            const putSpy = vi.spyOn(learnerProfileApi, 'updateLearnerProfile').mockReturnValue(of(newProfile));
            const addAlertSpy = vi.spyOn(alertService, 'addAlert');
            const closeAllSpy = vi.spyOn(alertService, 'closeAll');

            // Act
            await component.onToggleChange();
            await fixture.whenStable();

            // Assert
            expect(putSpy).toHaveBeenCalledWith(newProfile);
            expect(component.learnerProfile()).toEqual(newProfile);
            expect(closeAllSpy).toHaveBeenCalled();

            expect(addAlertSpy).toHaveBeenCalledWith({
                type: AlertType.SUCCESS,
                message: 'artemisApp.learnerProfile.feedbackLearnerProfile.profileSaved',
            });
        });
    });

    describe('Profile initialization', () => {
        it('should initialize with profile values when profile exists', async () => {
            // Arrange
            const profile: LearnerProfile = {
                id: 1,
                feedbackDetail: 1,
                feedbackFormality: 3,
            };
            vi.spyOn(learnerProfileApi, 'getOrCreateLearnerProfile').mockReturnValue(of(profile));

            // Act
            await component['initializeFeedbackLearnerProfileComponent']();
            await fixture.whenStable();

            // Assert
            expect(component.feedbackDetail()).toBe(profile.feedbackDetail);
            expect(component.feedbackFormality()).toBe(profile.feedbackFormality);
            expect(component.disabled()).toBeFalsy();
        });
    });

    describe('Edge cases', () => {
        it('should test onToggleChange with undefined profile', async () => {
            // Arrange
            component.learnerProfile.set(undefined);
            component.disabled.set(false);

            // Act
            await component.onToggleChange();
            await fixture.whenStable();

            // Assert
            expect(learnerProfileApi.updateLearnerProfile).not.toHaveBeenCalled();
        });

        it('should test onToggleChange with null profile', async () => {
            // Arrange
            component.learnerProfile.set(null as any);
            component.disabled.set(false);

            // Act
            await component.onToggleChange();
            await fixture.whenStable();

            // Assert
            expect(learnerProfileApi.updateLearnerProfile).not.toHaveBeenCalled();
        });

        it('should test component disabled state changes', () => {
            // Arrange & Act
            component.disabled.set(false);
            expect(component.disabled()).toBeFalsy();

            component.disabled.set(true);
            expect(component.disabled()).toBeTruthy();
        });
    });

    describe('Dropdown selection', () => {
        it('should save when an option is chosen in the rendered control', async () => {
            component.learnerProfile.set({ id: 1, feedbackDetail: 1, feedbackFormality: 3, hasSetupFeedbackPreferences: true });
            component.disabled.set(false);
            fixture.detectChanges();
            await fixture.whenStable();
            fixture.detectChanges();

            // Drive the dropdown to verify its selectionChange binding saves the chosen value.
            const trigger = fixture.nativeElement.querySelector('tumaet-ui-select button[role="combobox"]') as HTMLButtonElement;
            expect(trigger).not.toBeNull();
            trigger.click();
            fixture.detectChanges();
            const options = document.querySelectorAll('[role="option"]');
            expect(options.length).toBeGreaterThan(2);
            (options[2] as HTMLElement).click();
            fixture.detectChanges();

            expect(component.feedbackDetail()).toBe(3);
            expect(learnerProfileApi.updateLearnerProfile).toHaveBeenCalled();
        });

        /** The controls disallow an empty selection, so only a numeric value may reach the profile. */
        function selectionChange(target: WritableSignal<number | undefined>, value: unknown): void {
            (component as unknown as { onSelectionChange: (t: WritableSignal<number | undefined>, v: unknown) => void }).onSelectionChange(target, value);
        }

        it('should apply the chosen feedback detail and save the profile', () => {
            selectionChange(component.feedbackDetail, 3);

            expect(component.feedbackDetail()).toBe(3);
            expect(learnerProfileApi.updateLearnerProfile).toHaveBeenCalled();
        });

        it('should apply the chosen feedback formality and save the profile', () => {
            selectionChange(component.feedbackFormality, 1);

            expect(component.feedbackFormality()).toBe(1);
            expect(learnerProfileApi.updateLearnerProfile).toHaveBeenCalled();
        });

        it('should ignore a cleared selection rather than writing it to the profile', () => {
            const before = component.feedbackDetail();

            selectionChange(component.feedbackDetail, undefined);

            expect(component.feedbackDetail()).toBe(before);
            expect(learnerProfileApi.updateLearnerProfile).not.toHaveBeenCalled();
        });
    });

    describe('Onboarding modal', () => {
        it('should open the onboarding modal', () => {
            expect(component.showOnboardingModal()).toBeFalsy();

            component.openOnboardingModal();

            expect(component.showOnboardingModal()).toBeTruthy();
        });

        it('should reload the profile once onboarding completes', async () => {
            const loadSpy = vi.spyOn(learnerProfileApi, 'getOrCreateLearnerProfile');
            loadSpy.mockClear();

            component.onOnboardingCompleted();
            await vi.waitFor(() => expect(loadSpy).toHaveBeenCalled());

            expect(component.learnerProfile()).toEqual(mockProfile);
        });
    });
});
