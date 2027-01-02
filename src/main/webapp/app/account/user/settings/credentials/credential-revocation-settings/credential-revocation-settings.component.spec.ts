import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { Observable } from 'rxjs';
import { TranslateService } from '@ngx-translate/core';
import { MockTranslateService } from 'test/helpers/mocks/service/mock-translate.service';
import { AlertService } from 'app/foundation/service/alert.service';
import { CredentialRevocationSettingsComponent } from 'app/account/user/settings/credentials/credential-revocation-settings/credential-revocation-settings.component';

const REVOKE_REQUEST = { method: 'POST', url: '/api/account/revoke-credentials' };

describe('CredentialRevocationSettingsComponent', () => {
    let component: CredentialRevocationSettingsComponent;
    let fixture: ComponentFixture<CredentialRevocationSettingsComponent>;
    let httpMock: HttpTestingController;
    let alertService: AlertService;

    beforeEach(async () => {
        await TestBed.configureTestingModule({
            imports: [CredentialRevocationSettingsComponent],
            providers: [{ provide: TranslateService, useClass: MockTranslateService }, provideHttpClient(), provideHttpClientTesting()],
        })
            .overrideTemplate(CredentialRevocationSettingsComponent, '')
            .compileComponents();

        fixture = TestBed.createComponent(CredentialRevocationSettingsComponent);
        component = fixture.componentInstance;
        httpMock = TestBed.inject(HttpTestingController);
        alertService = TestBed.inject(AlertService);
    });

    afterEach(() => {
        httpMock.verify();
    });

    it('should select nothing by default', () => {
        // Each option costs the user something real, so the page must not arrive with any of them armed.
        expect(component.revokePasskeys()).toBe(false);
        expect(component.revokeSshKeys()).toBe(false);
        expect(component.revokeGitTokens()).toBe(false);
        expect(component.hasSelection()).toBe(false);
    });

    it.each([{ option: 'revokePasskeys' as const }, { option: 'revokeSshKeys' as const }, { option: 'revokeGitTokens' as const }])(
        'should offer the action once $option is selected',
        ({ option }) => {
            component[option].set(true);
            expect(component.hasSelection()).toBe(true);
        },
    );

    it('should send exactly the selected credential types', () => {
        component.revokeSshKeys.set(true);

        component.revokeSelectedCredentials();

        const { request } = httpMock.expectOne(REVOKE_REQUEST);
        expect(request.body).toEqual({ passkeys: false, sshKeys: true, gitTokens: false });
    });

    it('should clear the selection after a successful revocation', () => {
        const successSpy = vi.spyOn(alertService, 'success');
        const revokedSpy = vi.spyOn(component.credentialsRevoked, 'emit');
        component.revokePasskeys.set(true);
        component.revokeSshKeys.set(true);
        component.revokeGitTokens.set(true);

        component.revokeSelectedCredentials();
        httpMock.expectOne(REVOKE_REQUEST).flush(null);

        // Leaving the boxes ticked would let a second click fire the same destructive request against nothing.
        expect(component.revokePasskeys()).toBe(false);
        expect(component.revokeSshKeys()).toBe(false);
        expect(component.revokeGitTokens()).toBe(false);
        expect(component.isRevoking()).toBe(false);
        expect(revokedSpy).toHaveBeenCalledExactlyOnceWith({ passkeys: true, sshKeys: true, gitTokens: true });
        expect(successSpy).toHaveBeenCalledWith('artemisApp.userSettings.credentialRevocation.success');
    });

    it('should close the confirmation dialog on success', async () => {
        component.revokePasskeys.set(true);
        const dialogError = firstValueFromNext(component.dialogError$);

        component.revokeSelectedCredentials();
        httpMock.expectOne(REVOKE_REQUEST).flush(null);

        // The delete dialog closes on an empty error and stays open showing a non-empty one.
        await expect(dialogError).resolves.toBe('');
    });

    it('should keep the selection and report the error when revocation fails', async () => {
        const errorSpy = vi.spyOn(alertService, 'error').mockImplementation(() => undefined!);
        const revokedSpy = vi.spyOn(component.credentialsRevoked, 'emit');
        component.revokeGitTokens.set(true);
        const dialogError = firstValueFromNext(component.dialogError$);

        component.revokeSelectedCredentials();
        // 400 is what this endpoint actually returns on a rejected request; onError deliberately stays silent on 500.
        httpMock.expectOne(REVOKE_REQUEST).flush(null, { status: 400, statusText: 'Bad Request' });

        // Empty on the failure path too: a non-empty value would make DeleteDialogService raise a second alert with the
        // raw HttpErrorResponse text alongside the translated one below.
        await expect(dialogError).resolves.toBe('');
        // Nothing was revoked, so the user's choice has to survive for them to retry.
        expect(component.revokeGitTokens()).toBe(true);
        expect(component.isRevoking()).toBe(false);
        expect(revokedSpy).not.toHaveBeenCalled();
        expect(errorSpy).toHaveBeenCalledExactlyOnceWith('error.http.400');
    });

    function firstValueFromNext<T>(source: Observable<T>): Promise<T> {
        return new Promise<T>((resolve) => {
            const subscription = source.subscribe((value) => {
                resolve(value);
                subscription.unsubscribe();
            });
        });
    }
});
