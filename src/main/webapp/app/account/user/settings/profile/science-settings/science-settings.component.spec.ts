import { ComponentFixture, TestBed } from '@angular/core/testing';
import { TranslateService } from '@ngx-translate/core';
import { MockProvider } from 'ng-mocks';
import { BehaviorSubject, Subject, of, throwError } from 'rxjs';
import { beforeEach, describe, expect, it, vi } from 'vitest';
import { TumAetUiConfirmationService } from '@tumaet/ui-angular/confirm-dialog';
import { ScienceSettingsComponent } from 'app/account/user/settings/profile/science-settings/science-settings.component';
import { ScienceSettingsService } from 'app/account/user/settings/profile/science-settings/science-settings.service';
import { ScienceApi } from 'app/openapi/api/science-api';
import { ScienceCourseConsentSettings } from 'app/openapi/model/science-course-consent-settings';
import { AlertService } from 'app/foundation/service/alert.service';
import { MockTranslateService } from 'test/helpers/mocks/service/mock-translate.service';
import { FeatureToggleService } from 'app/foundation/feature-toggle/feature-toggle.service';

describe('ScienceSettingsComponent', () => {
    let fixture: ComponentFixture<ScienceSettingsComponent>;
    let component: ScienceSettingsComponent;
    let scienceSettingsService: ScienceSettingsService;
    let scienceApi: ScienceApi;
    let alertService: AlertService;

    const activeConsent: ScienceCourseConsentSettings = {
        courseId: 1,
        courseTitle: 'Course 1',
        courseShortName: 'C1',
        active: true,
        scienceEnabled: true,
        hasDataToDelete: true,
    };

    const undecidedConsent: ScienceCourseConsentSettings = {
        courseId: 2,
        courseTitle: 'Course 2',
        courseShortName: 'C2',
        scienceEnabled: true,
        hasDataToDelete: false,
    };

    let featureActive: BehaviorSubject<boolean>;

    const query = (testId: string) => fixture.nativeElement.querySelector(`[data-testid="${testId}"]`);

    beforeEach(async () => {
        featureActive = new BehaviorSubject<boolean>(true);

        await TestBed.configureTestingModule({
            imports: [ScienceSettingsComponent],
            providers: [
                MockProvider(ScienceSettingsService),
                MockProvider(ScienceApi),
                MockProvider(AlertService),
                MockProvider(FeatureToggleService),
                { provide: TranslateService, useClass: MockTranslateService },
            ],
        }).compileComponents();

        scienceSettingsService = TestBed.inject(ScienceSettingsService);
        scienceApi = TestBed.inject(ScienceApi);
        alertService = TestBed.inject(AlertService);
        const featureToggleService = TestBed.inject(FeatureToggleService);

        vi.spyOn(scienceSettingsService, 'getConsents').mockReturnValue(of([activeConsent, undecidedConsent]));
        vi.spyOn(featureToggleService, 'getFeatureToggleActive').mockReturnValue(featureActive.asObservable());

        fixture = TestBed.createComponent(ScienceSettingsComponent);
        component = fixture.componentInstance;
    });

    it('should show the consents the page loaded itself', () => {
        fixture.detectChanges();

        expect(scienceSettingsService.getConsents).toHaveBeenCalledOnce();
        expect(component.consents()).toEqual([activeConsent, undecidedConsent]);
        expect(component.loading()).toBe(false);
        expect(fixture.nativeElement.querySelectorAll('[data-testid="science-consent-row"]')).toHaveLength(2);
    });

    it('should show nothing but the spinner until its own response arrived', () => {
        const pendingLoad = new Subject<ScienceCourseConsentSettings[]>();
        vi.spyOn(scienceSettingsService, 'getConsents').mockReturnValue(pendingLoad.asObservable());

        fixture.detectChanges();
        expect(query('science-consent-loading')).not.toBeNull();
        expect(query('science-consent-list')).toBeNull();
        expect(query('science-consent-empty')).toBeNull();

        pendingLoad.next([]);
        fixture.detectChanges();
        expect(query('science-consent-loading')).toBeNull();
        expect(query('science-consent-empty')).not.toBeNull();
    });

    it('should keep only the latest load when an earlier one answers late', () => {
        const firstLoad = new Subject<ScienceCourseConsentSettings[]>();
        const secondLoad = new Subject<ScienceCourseConsentSettings[]>();
        vi.spyOn(scienceSettingsService, 'getConsents').mockReturnValueOnce(firstLoad.asObservable()).mockReturnValueOnce(secondLoad.asObservable());
        vi.spyOn(scienceApi, 'deleteScienceDataForCurrentUser').mockReturnValue(of(undefined));
        fixture.detectChanges();

        // The deletion reloads while the first load is still running.
        component.deleteData(activeConsent);
        fixture.debugElement.injector.get(TumAetUiConfirmationService).request(undefined)!.accept();
        firstLoad.next([activeConsent]);
        expect(component.loading()).toBe(true);

        secondLoad.next([undecidedConsent]);
        expect(component.consents()).toEqual([undecidedConsent]);
        expect(component.loading()).toBe(false);
    });

    it('should block consent changes while data deletion is pending', () => {
        const pendingDelete = new Subject<void>();
        vi.spyOn(scienceApi, 'deleteScienceDataForCurrentUser').mockReturnValue(pendingDelete.asObservable());
        const save = vi.spyOn(scienceApi, 'saveConsentForCurrentUser');
        fixture.detectChanges();

        component.deleteData(activeConsent);
        fixture.debugElement.injector.get(TumAetUiConfirmationService).request(undefined)!.accept();
        fixture.detectChanges();

        expect(component.actionPending()).toBe(true);
        expect(
            Array.from(fixture.nativeElement.querySelectorAll('[data-testid="science-consent-toggle"] input') as NodeListOf<HTMLInputElement>).every((toggle) => toggle.disabled),
        ).toBe(true);
        component.toggleConsent(undecidedConsent, true);
        expect(save).not.toHaveBeenCalled();

        pendingDelete.next();
        pendingDelete.complete();
        fixture.detectChanges();
        expect(component.actionPending()).toBe(false);
        expect(fixture.nativeElement.querySelectorAll('[data-testid="science-consent-toggle"] input')[1].disabled).toBe(false);
    });

    it('should ignore a load that answers after the page was destroyed', () => {
        const pendingLoad = new Subject<ScienceCourseConsentSettings[]>();
        vi.spyOn(scienceSettingsService, 'getConsents').mockReturnValue(pendingLoad.asObservable());
        const alertSpy = vi.spyOn(alertService, 'error');
        fixture.detectChanges();

        fixture.destroy();
        pendingLoad.error(new Error('late'));

        expect(pendingLoad.observed).toBe(false);
        expect(component.consents()).toEqual([]);
        expect(alertSpy).not.toHaveBeenCalled();
    });

    it('should ignore a deletion that answers after the page was destroyed', () => {
        const pendingDelete = new Subject<void>();
        vi.spyOn(scienceApi, 'deleteScienceDataForCurrentUser').mockReturnValue(pendingDelete.asObservable());
        const successSpy = vi.spyOn(alertService, 'success');
        fixture.detectChanges();
        component.deleteData(activeConsent);
        fixture.debugElement.injector.get(TumAetUiConfirmationService).request(undefined)!.accept();

        fixture.destroy();
        pendingDelete.next();

        expect(successSpy).not.toHaveBeenCalled();
        expect(scienceSettingsService.getConsents).toHaveBeenCalledOnce();
    });

    it('should not load consents while the science feature is disabled', () => {
        featureActive.next(false);
        fixture.detectChanges();

        expect(component.scienceFeatureActive()).toBe(false);
        expect(component.loading()).toBe(false);
        expect(scienceSettingsService.getConsents).not.toHaveBeenCalled();
        expect(query('science-consent-feature-disabled')).not.toBeNull();
    });

    it('should load the consents once the feature is switched on', () => {
        featureActive.next(false);
        fixture.detectChanges();

        featureActive.next(true);

        expect(scienceSettingsService.getConsents).toHaveBeenCalledOnce();
        expect(component.consents()).toEqual([activeConsent, undecidedConsent]);
    });

    it('should report a failed load and still show the list after a later reload', () => {
        const alertSpy = vi.spyOn(alertService, 'error');
        vi.spyOn(scienceSettingsService, 'getConsents')
            .mockReturnValueOnce(throwError(() => new Error('boom')))
            .mockReturnValueOnce(of([activeConsent]));

        fixture.detectChanges();
        expect(alertSpy).toHaveBeenCalledWith('error.unexpectedError', { error: 'boom' });
        expect(component.loading()).toBe(false);

        featureActive.next(false);
        featureActive.next(true);
        fixture.detectChanges();

        expect(component.consents()).toEqual([activeConsent]);
        expect(fixture.nativeElement.querySelectorAll('[data-testid="science-consent-row"]')).toHaveLength(1);
    });

    it('should store the state the switch moved to, not the inverse of a possibly stale row', () => {
        vi.spyOn(scienceApi, 'saveConsentForCurrentUser').mockReturnValue(of(undefined));
        fixture.detectChanges();

        component.toggleConsent(activeConsent, false);

        expect(scienceApi.saveConsentForCurrentUser).toHaveBeenCalledWith(activeConsent.courseId, { active: false });
        expect(component.consents()[0].active).toBe(false);
    });

    it('should treat an undecided course as an opt-in when toggled on', () => {
        vi.spyOn(scienceApi, 'saveConsentForCurrentUser').mockReturnValue(of(undefined));
        fixture.detectChanges();

        component.toggleConsent(undecidedConsent, true);

        expect(scienceApi.saveConsentForCurrentUser).toHaveBeenCalledWith(undecidedConsent.courseId, { active: true });
    });

    it('should lock all science actions while a decision is being stored', () => {
        const pendingSave = new Subject<void>();
        vi.spyOn(scienceApi, 'saveConsentForCurrentUser').mockReturnValue(pendingSave);
        fixture.detectChanges();

        component.toggleConsent(undecidedConsent, true);
        fixture.detectChanges();
        const toggles = fixture.nativeElement.querySelectorAll('[data-testid="science-consent-toggle"] input');
        expect(toggles[1].disabled).toBe(true);
        expect(toggles[0].disabled).toBe(true);
        expect(query('science-consent-delete-data').disabled).toBe(true);

        component.toggleConsent(undecidedConsent, false);
        component.toggleConsent(activeConsent, false);
        component.deleteData(activeConsent);
        expect(scienceApi.saveConsentForCurrentUser).toHaveBeenCalledOnce();
        expect(fixture.debugElement.injector.get(TumAetUiConfirmationService).request(undefined)).toBeUndefined();

        // The switch shows the decision the server confirmed, and is unlocked again.
        pendingSave.next();
        pendingSave.complete();
        fixture.detectChanges();
        expect(component.consents()[1].active).toBe(true);
        expect(fixture.nativeElement.querySelectorAll('[data-testid="science-consent-toggle"] input')[1].disabled).toBe(false);
        expect(query('science-consent-delete-data').disabled).toBe(false);
    });

    it('should re-read the stored decision and report the error when the save fails', () => {
        // Not reverted from memory: a withdrawal stores the decision before recording it, so a failure can still have
        // changed the stored state, and putting the row back would show consent the server does not have.
        const alertSpy = vi.spyOn(alertService, 'error');
        vi.spyOn(scienceApi, 'saveConsentForCurrentUser').mockReturnValue(throwError(() => new Error('nope')));
        fixture.detectChanges();

        component.toggleConsent(activeConsent, false);

        expect(alertSpy).toHaveBeenCalledWith('error.unexpectedError', { error: 'nope' });
        expect(scienceSettingsService.getConsents).toHaveBeenCalledTimes(2);
        expect(component.consents()[0].active).toBe(true);
    });

    it('should hide unconfirmed decisions when a save and its recovery load fail, until a retry succeeds', async () => {
        vi.spyOn(scienceSettingsService, 'getConsents')
            .mockReturnValueOnce(of([activeConsent]))
            .mockReturnValueOnce(throwError(() => new Error('reload failed')))
            .mockReturnValueOnce(of([activeConsent]));
        vi.spyOn(scienceApi, 'saveConsentForCurrentUser').mockReturnValue(throwError(() => new Error('save failed')));
        fixture.detectChanges();

        component.toggleConsent(activeConsent, false);
        fixture.detectChanges();

        expect(query('science-consent-load-failed')).not.toBeNull();
        expect(query('science-consent-toggle')).toBeNull();
        expect(query('science-consent-empty')).toBeNull();

        query('science-consent-retry').click();
        fixture.detectChanges();

        await fixture.whenStable();
        fixture.detectChanges();
        expect(query('science-consent-load-failed')).toBeNull();
        expect(fixture.nativeElement.querySelector('[data-testid="science-consent-toggle"] input').checked).toBe(true);
        expect(scienceSettingsService.getConsents).toHaveBeenCalledTimes(3);
    });

    it('should not delete science data before the confirmation is accepted', () => {
        vi.spyOn(scienceApi, 'deleteScienceDataForCurrentUser').mockReturnValue(of(undefined));
        fixture.detectChanges();

        component.deleteData(activeConsent);

        expect(scienceApi.deleteScienceDataForCurrentUser).not.toHaveBeenCalled();
    });

    it('should delete science data and reload the consents once confirmed', () => {
        const successSpy = vi.spyOn(alertService, 'success');
        vi.spyOn(scienceApi, 'deleteScienceDataForCurrentUser').mockReturnValue(of(undefined));
        fixture.detectChanges();

        component.deleteData(activeConsent);
        fixture.debugElement.injector.get(TumAetUiConfirmationService).request(undefined)!.accept();

        expect(scienceApi.deleteScienceDataForCurrentUser).toHaveBeenCalledWith(activeConsent.courseId);
        expect(scienceSettingsService.getConsents).toHaveBeenCalledTimes(2);
        expect(successSpy).toHaveBeenCalledWith('artemisApp.userSettings.scienceSettingsPage.deleteDataSuccess', { courseTitle: activeConsent.courseTitle });
    });

    it('should report a failed deletion with the error text', () => {
        const alertSpy = vi.spyOn(alertService, 'error');
        const successSpy = vi.spyOn(alertService, 'success');
        vi.spyOn(scienceApi, 'deleteScienceDataForCurrentUser').mockReturnValue(throwError(() => new Error('denied')));
        fixture.detectChanges();

        component.deleteData(activeConsent);
        fixture.debugElement.injector.get(TumAetUiConfirmationService).request(undefined)!.accept();

        expect(alertSpy).toHaveBeenCalledWith('error.unexpectedError', { error: 'denied' });
        expect(successSpy).not.toHaveBeenCalled();
    });

    it('should name each switch after its course, not just "Contribute"', () => {
        fixture.detectChanges();

        const labelledBy = fixture.nativeElement.querySelector(`#science-course-${activeConsent.courseId}`).getAttribute('aria-labelledby');
        expect(labelledBy).toContain(`science-course-title-${activeConsent.courseId}`);
    });
});
