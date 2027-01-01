/**
 * Vitest tests for PasswordResetFinishComponent.
 */
import { beforeEach, describe, expect, it, vi } from 'vitest';
import { CredentialRevocationConfirmationService } from 'app/account/shared/credential-revocation-confirmation.service';
import { ElementRef } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { FormBuilder } from '@angular/forms';
import { ActivatedRoute } from '@angular/router';
import { LocalStorageService } from 'app/foundation/service/local-storage.service';
import { SessionStorageService } from 'app/foundation/service/session-storage.service';

import { PasswordResetFinishComponent } from 'app/account/password-reset/finish/password-reset-finish.component';
import { MockActivatedRoute } from 'test/helpers/mocks/activated-route/mock-activated-route';
import { ProfileService } from 'app/core/layouts/profiles/shared/profile.service';
import { MockProfileService } from 'test/helpers/mocks/service/mock-profile.service';
import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';

describe('Component Tests', () => {
    describe('PasswordResetFinishComponent', () => {
        let fixture: ComponentFixture<PasswordResetFinishComponent>;
        let comp: PasswordResetFinishComponent;
        let httpMock: HttpTestingController;

        const finishUrl = '/api/core/public/account/reset-password/finish';

        beforeEach(() => {
            fixture = TestBed.configureTestingModule({
                imports: [PasswordResetFinishComponent],
                providers: [
                    { provide: CredentialRevocationConfirmationService, useValue: { confirm: () => Promise.resolve(true) } },
                    FormBuilder,
                    {
                        provide: ActivatedRoute,
                        useValue: new MockActivatedRoute({ keyId: 'XYZPDQ', keySecret: 'XYZSecret' }),
                    },
                    LocalStorageService,
                    SessionStorageService,
                    { provide: ProfileService, useClass: MockProfileService },
                    provideHttpClient(),
                    provideHttpClientTesting(),
                ],
            })
                .overrideTemplate(PasswordResetFinishComponent, '')
                .createComponent(PasswordResetFinishComponent);
        });

        beforeEach(() => {
            fixture = TestBed.createComponent(PasswordResetFinishComponent);
            comp = fixture.componentInstance;
            httpMock = TestBed.inject(HttpTestingController);
            comp.ngOnInit();
        });

        const finishRequest = () => httpMock.expectOne({ method: 'POST', url: finishUrl });

        it('should ask before the reset deletes every credential, and abort when dismissed', async () => {
            // This page arrives with all three options selected, so a plain submit would delete every authenticator, key and

            // token. It is the easiest destructive action in the product to trigger by accident, so it must be confirmed.

            const confirmation = TestBed.inject(CredentialRevocationConfirmationService);

            const confirmSpy = vi.spyOn(confirmation, 'confirm').mockResolvedValue(false);

            comp.passwordForm.patchValue({ newPassword: 'new-Password-1', confirmPassword: 'new-Password-1' });

            await comp.finishReset();

            expect(confirmSpy).toHaveBeenCalledExactlyOnceWith({ passkeys: true, sshKeys: true, gitTokens: true });

            httpMock.expectNone(finishUrl);

            expect(comp.success()).toBe(false);
        });

        it('should not ask when the user deselected every credential type', async () => {
            // Nothing is being deleted, so the reset completes without a dialog.

            const confirmation = TestBed.inject(CredentialRevocationConfirmationService);

            const confirmSpy = vi.spyOn(confirmation, 'confirm');

            comp.revokePasskeys.set(false);

            comp.revokeSshKeys.set(false);

            comp.revokeGitTokens.set(false);

            comp.passwordForm.patchValue({ newPassword: 'new-Password-1', confirmPassword: 'new-Password-1' });

            await comp.finishReset();

            const request = finishRequest();
            // without the choice the server would revoke every credential
            expect(JSON.parse(request.request.serializeBody() as string).revokeCredentials).toStrictEqual({ passkeys: false, sshKeys: false, gitTokens: false });
            request.flush(null);

            expect(confirmSpy).toHaveBeenCalledExactlyOnceWith({ passkeys: false, sshKeys: false, gitTokens: false });

            expect(comp.success()).toBe(true);
        });

        it('should define its initial state', () => {
            expect(comp.initialized()).toBe(true);
            expect(comp.resetKeyId()).toBe('XYZPDQ');
            expect(comp.resetKeySecret()).toBe('XYZSecret');
        });

        it('sets focus after the view has been initialized', () => {
            const mockElement = document.createElement('input');
            const focusSpy = vi.spyOn(mockElement, 'focus');

            // Mock the viewChild signal to return the element
            vi.spyOn(comp, 'newPasswordInput').mockReturnValue({ nativeElement: mockElement } as ElementRef);

            comp.ngAfterViewInit();

            expect(focusSpy).toHaveBeenCalledOnce();
        });

        it('should ensure the two passwords entered match', async () => {
            comp.passwordForm.patchValue({
                newPassword: 'password',
                confirmPassword: 'non-matching',
            });

            await comp.finishReset();

            expect(comp.doNotMatch()).toBe(true);
        });

        it('should update success to true after resetting password', async () => {
            comp.passwordForm.patchValue({
                newPassword: 'password',
                confirmPassword: 'password',
            });

            await comp.finishReset();

            const request = finishRequest();
            expect(JSON.parse(request.request.serializeBody() as string)).toStrictEqual({
                keyId: 'XYZPDQ',
                keySecret: 'XYZSecret',
                newPassword: 'password',
                revokeCredentials: { passkeys: true, sshKeys: true, gitTokens: true },
            });
            request.flush(null);
            expect(comp.success()).toBe(true);
        });

        it('should default to revoking every credential type', () => {
            // The safe outcome needs no thought: completing a reset only proves control of the mailbox, so keeping a
            // credential has to be the deliberate act rather than the default.
            expect(comp.revokePasskeys()).toBe(true);
            expect(comp.revokeSshKeys()).toBe(true);
            expect(comp.revokeGitTokens()).toBe(true);
        });

        it('should send the credentials the user chose to keep', async () => {
            // Forgetting a password is not the same as losing it, so a user who kept their keys must not have them
            // deleted anyway.
            comp.passwordForm.patchValue({ newPassword: 'password', confirmPassword: 'password' });
            comp.revokeSshKeys.set(false);
            comp.revokeGitTokens.set(false);

            await comp.finishReset();

            const request = finishRequest();
            expect(request.request.body.revokeCredentials).toStrictEqual({ passkeys: true, sshKeys: false, gitTokens: false });
            request.flush(null);
            expect(comp.success()).toBe(true);
        });

        it.each([
            { kept: 'SSH keys', sshKeys: false, gitTokens: true },
            { kept: 'Git tokens', sshKeys: true, gitTokens: false },
        ])('should keep only the $kept if the user chose so', async ({ sshKeys, gitTokens }) => {
            comp.passwordForm.patchValue({ newPassword: 'password', confirmPassword: 'password' });
            comp.revokeSshKeys.set(sshKeys);
            comp.revokeGitTokens.set(gitTokens);

            await comp.finishReset();

            expect(finishRequest().request.body.revokeCredentials).toStrictEqual({ passkeys: true, sshKeys, gitTokens });
        });

        it.each(['ä'.repeat(37), '€'.repeat(25), '😀'.repeat(19), 'ä'.repeat(36) + 'a'])(
            'should reject a password exceeding 72 UTF-8 bytes without submitting it: %s',
            async (password) => {
                const confirmSpy = vi.spyOn(TestBed.inject(CredentialRevocationConfirmationService), 'confirm');
                comp.passwordForm.setValue({ newPassword: password, confirmPassword: password });

                expect(comp.passwordForm.invalid).toBe(true);
                expect(comp.passwordForm.controls.newPassword.hasError('maxbytes')).toBe(true);
                await comp.finishReset();

                expect(confirmSpy).not.toHaveBeenCalled();
                httpMock.expectNone(finishUrl);
                expect(comp.error()).toBe(false);
            },
        );

        it.each(['ä'.repeat(36), '€'.repeat(24), '😀'.repeat(18), 'a'.repeat(50)])('should accept a password within the byte limit: %s', async (password) => {
            comp.passwordForm.setValue({ newPassword: password, confirmPassword: password });

            expect(comp.passwordForm.valid).toBe(true);
            await comp.finishReset();
            finishRequest().flush(null);

            expect(comp.success()).toBe(true);
        });

        it('should notify of generic error', async () => {
            comp.passwordForm.patchValue({
                newPassword: 'password',
                confirmPassword: 'password',
            });

            await comp.finishReset();
            finishRequest().flush({ status: 403 }, { status: 403, statusText: 'Forbidden' });

            expect(comp.success()).toBe(false);
            expect(comp.error()).toBe(true);
        });
    });
});
