/**
 * Vitest tests for PasswordResetInitComponent.
 */
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { ComponentFixture, TestBed, inject } from '@angular/core/testing';
import { FormBuilder } from '@angular/forms';
import { PasswordResetInitComponent } from 'app/account/password-reset/init/password-reset-init.component';
import { ProfileService } from 'app/core/layouts/profiles/shared/profile.service';
import { AlertService } from 'app/foundation/service/alert.service';
import { MockProvider } from 'ng-mocks';
import { MockTranslateService } from 'test/helpers/mocks/service/mock-translate.service';
import { TranslateService } from '@ngx-translate/core';
import { By } from '@angular/platform-browser';
import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';

describe('PasswordResetInitComponent', () => {
    let fixture: ComponentFixture<PasswordResetInitComponent>;
    let comp: PasswordResetInitComponent;
    let httpMock: HttpTestingController;

    const requestResetUrl = '/api/core/public/account/reset-password/init';

    beforeEach(async () => {
        TestBed.configureTestingModule({
            imports: [PasswordResetInitComponent],
            providers: [
                FormBuilder,
                ProfileService,
                MockProvider(AlertService),
                { provide: TranslateService, useClass: MockTranslateService },
                provideHttpClient(),
                provideHttpClientTesting(),
            ],
        });
        await TestBed.compileComponents();

        // Mock ProfileService before component creation
        const profileService = TestBed.inject(ProfileService);
        vi.spyOn(profileService, 'getProfileInfo').mockReturnValue({
            useExternal: false,
            externalCredentialProvider: '',
            externalPasswordResetLinkMap: {},
        } as any);

        httpMock = TestBed.inject(HttpTestingController);
        fixture = TestBed.createComponent(PasswordResetInitComponent);
        comp = fixture.componentInstance;
    });

    afterEach(() => {
        vi.restoreAllMocks();
    });

    it('associates the accessible name with the visible form-field label', () => {
        fixture.detectChanges();

        const input: HTMLInputElement = fixture.nativeElement.querySelector('#emailUsername');
        const labelId = input.getAttribute('aria-labelledby');
        const labelText: HTMLElement = fixture.nativeElement.querySelector(`#${labelId}`);
        expect(labelId).toBeTruthy();
        expect(labelText).toBeTruthy();
        expect(labelText.closest('label')?.htmlFor).toBe(input.id);
        expect(labelText.textContent?.trim()).toBeTruthy();
    });

    it('sets focus after the view has been initialized', () => {
        fixture.detectChanges();

        const emailUsernameInput = fixture.debugElement.query(By.css('#emailUsername')).nativeElement;
        const focusedElement = fixture.debugElement.query(By.css(':focus')).nativeElement;
        expect(focusedElement).toBe(emailUsernameInput);
    });

    it('sends the input as plain text and notifies of success', inject([AlertService], (alertService: AlertService) => {
        const successSpy = vi.spyOn(alertService, 'success');
        comp.emailUsernameValue = 'user+tag@domain.com';

        comp.requestReset();

        const resetRequest = httpMock.expectOne({ method: 'POST', url: requestResetUrl });
        // the server looks up the body as it is, so quotes or another content type would find no account
        expect(resetRequest.request.serializeBody()).toBe('user+tag@domain.com');
        expect(resetRequest.request.headers.get('Content-Type') ?? resetRequest.request.detectContentTypeHeader()).toBe('text/plain');
        expect(successSpy).not.toHaveBeenCalled();
        resetRequest.flush(null);
        expect(successSpy).toHaveBeenCalledExactlyOnceWith('reset.request.messages.success');
    }));

    it('no notification of success upon error response', inject([AlertService], (alertService: AlertService) => {
        const successSpy = vi.spyOn(alertService, 'success');
        comp.emailUsernameValue = 'user@domain.com';

        comp.requestReset();
        httpMock.expectOne({ method: 'POST', url: requestResetUrl }).flush(null, { status: 503, statusText: 'Service Unavailable' });

        expect(successSpy).not.toHaveBeenCalled();
        expect(comp.showExternalResetModal()).toBe(false);
    }));

    it('opens external reset modal upon external user error response', () => {
        // Need to recreate component with useExternal: true
        const profileService = TestBed.inject(ProfileService);
        vi.spyOn(profileService, 'getProfileInfo').mockReturnValue({ useExternal: true, externalCredentialProvider: 'LDAP' } as any);

        // Recreate the component with the new profile info
        fixture = TestBed.createComponent(PasswordResetInitComponent);
        comp = fixture.componentInstance;

        comp.emailUsernameValue = 'user@domain.com';
        comp.requestReset();
        httpMock.expectOne({ method: 'POST', url: requestResetUrl }).flush({ errorKey: 'externalUser' }, { status: 400, statusText: 'Bad Request' });

        expect(comp.showExternalResetModal()).toBe(true);
    });

    it('shows error alert when emailUsernameValue is empty', inject([AlertService], (alertService: AlertService) => {
        const errorSpy = vi.spyOn(alertService, 'error');
        comp.emailUsernameValue = '';

        comp.requestReset();

        expect(errorSpy).toHaveBeenCalledWith('reset.request.messages.info');
    }));

    it('shows error alert when emailUsernameValue is undefined', inject([AlertService], (alertService: AlertService) => {
        const errorSpy = vi.spyOn(alertService, 'error');
        comp.emailUsernameValue = undefined as any;

        comp.requestReset();

        expect(errorSpy).toHaveBeenCalledWith('reset.request.messages.info');
    }));
});
