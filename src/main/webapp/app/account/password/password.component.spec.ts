/**
 * Vitest tests for PasswordComponent.
 */
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { CredentialRevocationConfirmationService } from 'app/account/shared/credential-revocation-confirmation.service';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { By } from '@angular/platform-browser';
import { TumAetUiCheckboxComponent } from '@tumaet/ui-angular/checkbox';
import { provideHttpClient } from '@angular/common/http';
import { LocalStorageService } from 'app/foundation/service/local-storage.service';
import { SessionStorageService } from 'app/foundation/service/session-storage.service';

import { PasswordComponent } from 'app/account/password/password.component';
import { AccountService } from 'app/core/auth/account.service';
import { User } from 'app/account/user/user.model';
import { ProfileService } from 'app/core/layouts/profiles/shared/profile.service';
import { MockProfileService } from 'test/helpers/mocks/service/mock-profile.service';
import { MockAccountService } from 'test/helpers/mocks/service/mock-account.service';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TranslateService } from '@ngx-translate/core';
import { MockTranslateService } from 'test/helpers/mocks/service/mock-translate.service';

const CHANGE_PASSWORD_URL = '/api/account/change-password';

describe('Password Component Tests', () => {
    describe('PasswordComponent', () => {
        let comp: PasswordComponent;
        let fixture: ComponentFixture<PasswordComponent>;
        let httpMock: HttpTestingController;

        beforeEach(async () => {
            await TestBed.configureTestingModule({
                imports: [PasswordComponent],
                providers: [
                    { provide: CredentialRevocationConfirmationService, useValue: { confirm: () => Promise.resolve(true) } },
                    LocalStorageService,
                    SessionStorageService,
                    { provide: AccountService, useClass: MockAccountService },
                    { provide: ProfileService, useClass: MockProfileService },
                    provideHttpClient(),
                    provideHttpClientTesting(),
                ],
            })
                .overrideTemplate(PasswordComponent, '')
                .compileComponents();
        });

        beforeEach(() => {
            fixture = TestBed.createComponent(PasswordComponent);
            comp = fixture.componentInstance;
            httpMock = TestBed.inject(HttpTestingController);
            comp.passwordForm.controls.currentPassword.setValue('oldPassword');
        });

        afterEach(() => {
            httpMock.verify();
        });

        /** Answers the one request that changes the password and returns the JSON it sent. */
        function answerPasswordChange(): string {
            const testRequest = httpMock.expectOne({ method: 'POST', url: CHANGE_PASSWORD_URL });
            testRequest.flush(null);
            return testRequest.request.serializeBody() as string;
        }

        it('should show error if passwords do not match', async () => {
            // GIVEN
            comp.passwordForm.patchValue({
                newPassword: 'password1',
                confirmPassword: 'password2',
            });
            // WHEN
            await comp.changePassword();
            // THEN
            expect(comp.doNotMatch()).toBe(true);
            expect(comp.error()).toBe(false);
            expect(comp.success()).toBe(false);
        });

        it('should not interrupt a routine password change with a confirmation', async () => {
            // A dialog on every password change is one users learn to click through, which would weaken it exactly where
            // it matters. Nothing is being deleted here, so nothing is asked.
            const confirmation = TestBed.inject(CredentialRevocationConfirmationService);
            const confirmSpy = vi.spyOn(confirmation, 'confirm');
            comp.passwordForm.patchValue({ currentPassword: 'old', newPassword: 'new-Password-1', confirmPassword: 'new-Password-1' });

            await comp.changePassword();

            expect(confirmSpy).toHaveBeenCalledExactlyOnceWith(undefined);
            answerPasswordChange();
        });

        it('should not change the password when the revocation confirmation is dismissed', async () => {
            // Dismissing the dialog has to abort the whole submit, not just skip the revocation: the user was asked
            // about deleting their credentials and said no, so silently changing the password anyway would surprise them.
            const confirmation = TestBed.inject(CredentialRevocationConfirmationService);
            vi.spyOn(confirmation, 'confirm').mockResolvedValue(false);
            comp.onPasswordMayBeCompromisedChange(true);
            comp.passwordForm.patchValue({ currentPassword: 'old', newPassword: 'new-Password-1', confirmPassword: 'new-Password-1' });

            await comp.changePassword();

            httpMock.expectNone(CHANGE_PASSWORD_URL);
            expect(comp.success()).toBe(false);
        });

        it('should ask before deleting credentials alongside a password change', async () => {
            const confirmation = TestBed.inject(CredentialRevocationConfirmationService);
            const confirmSpy = vi.spyOn(confirmation, 'confirm');
            comp.onPasswordMayBeCompromisedChange(true);
            comp.revokeSshKeys.set(false);
            comp.passwordForm.patchValue({ currentPassword: 'old', newPassword: 'new-Password-1', confirmPassword: 'new-Password-1' });

            await comp.changePassword();

            expect(confirmSpy).toHaveBeenCalledExactlyOnceWith({ passkeys: true, sshKeys: false, gitTokens: true });
            answerPasswordChange();
        });

        it('should send only the two passwords when they match', async () => {
            // GIVEN
            const passwordValues = {
                currentPassword: 'oldPassword',
                newPassword: 'myPassword',
            };

            comp.passwordForm.patchValue({
                currentPassword: passwordValues.currentPassword,
                newPassword: passwordValues.newPassword,
                confirmPassword: passwordValues.newPassword,
            });

            // WHEN
            await comp.changePassword();

            // THEN
            // Nothing is revoked unless the user says the old password may have been compromised, so a routine rotation
            // never costs them their authenticators, keys or tokens.
            expect(answerPasswordChange()).toBe(JSON.stringify(passwordValues));
        });

        it('should revoke the selected credentials when the old password may be compromised', async () => {
            comp.passwordForm.patchValue({ currentPassword: 'oldPassword', newPassword: 'myPassword', confirmPassword: 'myPassword' });

            comp.onPasswordMayBeCompromisedChange(true);
            comp.revokeSshKeys.set(false);
            await comp.changePassword();

            expect(JSON.parse(answerPasswordChange())).toEqual({
                currentPassword: 'oldPassword',
                newPassword: 'myPassword',
                revokeCredentials: { passkeys: true, sshKeys: false, gitTokens: true },
            });
        });

        it('should revoke nothing again when the user unticks the compromise question', async () => {
            comp.passwordForm.patchValue({ currentPassword: 'oldPassword', newPassword: 'myPassword', confirmPassword: 'myPassword' });

            comp.onPasswordMayBeCompromisedChange(true);
            comp.onPasswordMayBeCompromisedChange(false);
            await comp.changePassword();

            expect(answerPasswordChange()).toBe(JSON.stringify({ currentPassword: 'oldPassword', newPassword: 'myPassword' }));
        });

        it('should restore the safe defaults when the compromise choice is withdrawn', () => {
            // The three options are rendered inside `@if (passwordMayBeCompromised())`, so closing the section used to
            // leave a deselected group deselected. Reopening then presented options the user had been told default to
            // selected, while silently keeping a credential they would expect to be revoked.
            comp.onPasswordMayBeCompromisedChange(true);
            comp.revokeSshKeys.set(false);
            comp.revokeGitTokens.set(false);

            comp.onPasswordMayBeCompromisedChange(false);
            comp.onPasswordMayBeCompromisedChange(true);

            expect(comp.revokePasskeys()).toBe(true);
            expect(comp.revokeSshKeys()).toBe(true);
            expect(comp.revokeGitTokens()).toBe(true);
        });

        it('should set success to true upon success', async () => {
            // GIVEN
            comp.passwordForm.patchValue({
                newPassword: 'myPassword',
                confirmPassword: 'myPassword',
            });

            // WHEN
            await comp.changePassword();
            answerPasswordChange();

            // THEN
            expect(comp.doNotMatch()).toBe(false);
            expect(comp.error()).toBe(false);
            expect(comp.success()).toBe(true);
        });

        it('should notify of error if change password fails', async () => {
            // GIVEN
            comp.passwordForm.patchValue({
                newPassword: 'myPassword',
                confirmPassword: 'myPassword',
            });

            // WHEN
            await comp.changePassword();
            httpMock.expectOne({ method: 'POST', url: CHANGE_PASSWORD_URL }).flush(null, { status: 400, statusText: 'Bad Request' });

            // THEN
            expect(comp.doNotMatch()).toBe(false);
            expect(comp.success()).toBe(false);
            expect(comp.error()).toBe(true);
        });

        it.each(['ä'.repeat(37), '€'.repeat(25), '😀'.repeat(19), 'ä'.repeat(36) + 'a'])('should reject new passwords over 72 UTF-8 bytes: %s', async (password) => {
            const confirmSpy = vi.spyOn(TestBed.inject(CredentialRevocationConfirmationService), 'confirm');
            comp.passwordForm.setValue({ currentPassword: 'oldPassword', newPassword: password, confirmPassword: password });

            expect(comp.passwordForm.controls.newPassword.hasError('maxbytes')).toBe(true);
            await comp.changePassword();

            expect(confirmSpy).not.toHaveBeenCalled();
            httpMock.expectNone(CHANGE_PASSWORD_URL);
            expect(comp.success()).toBe(false);
        });

        it.each(['ä'.repeat(36), '€'.repeat(24), '😀'.repeat(18)])('should change to a password at the 72-byte limit: %s', async (password) => {
            comp.passwordForm.setValue({ currentPassword: 'oldPassword', newPassword: password, confirmPassword: password });

            expect(comp.passwordForm.valid).toBe(true);
            await comp.changePassword();

            expect(answerPasswordChange()).toBe(JSON.stringify({ currentPassword: 'oldPassword', newPassword: password }));
            expect(comp.success()).toBe(true);
        });

        it('sets user on init', async () => {
            comp.ngOnInit();
            await vi.waitFor(() => expect(comp.user()).toBeDefined());
            const expectedUser = { id: 99, login: 'admin' } as User;
            expect(comp.user()).toEqual(expectedUser);
        });
    });

    /**
     * Renders the real template, which the suite above replaces with an empty one. The revocation checkboxes sit inside
     * the reactive passwordForm, so binding them without {@code standalone: true} would throw at render time rather than
     * at compile time, and no test that only drives the component class would notice.
     */
    describe('PasswordComponent revocation options', () => {
        let comp: PasswordComponent;
        let fixture: ComponentFixture<PasswordComponent>;

        beforeEach(async () => {
            await TestBed.configureTestingModule({
                imports: [PasswordComponent],
                providers: [
                    { provide: CredentialRevocationConfirmationService, useValue: { confirm: () => Promise.resolve(true) } },
                    LocalStorageService,
                    SessionStorageService,
                    { provide: AccountService, useClass: MockAccountService },
                    { provide: ProfileService, useClass: MockProfileService },
                    { provide: TranslateService, useClass: MockTranslateService },
                    provideHttpClient(),
                    provideHttpClientTesting(),
                ],
            }).compileComponents();

            fixture = TestBed.createComponent(PasswordComponent);
            comp = fixture.componentInstance;
            comp.passwordResetEnabled.set(true);
            comp.user.set({ id: 99, login: 'admin' } as User);
        });

        it('should render the options only once the user says the password may be compromised', () => {
            fixture.detectChanges();

            expect(fixture.nativeElement.querySelector('[data-testid="password-may-be-compromised"]')).not.toBeNull();
            expect(fixture.nativeElement.querySelector('[data-testid="password-revocation-options"]')).toBeNull();

            comp.onPasswordMayBeCompromisedChange(true);
            fixture.detectChanges();

            const options = fixture.nativeElement.querySelector('[data-testid="password-revocation-options"]');
            expect(options).not.toBeNull();
            expect(options.querySelectorAll('tumaet-ui-checkbox')).toHaveLength(3);
        });

        it('explains the byte limit and allows submission after shortening the new password', () => {
            comp.passwordForm.setValue({ currentPassword: 'oldPassword', newPassword: 'ä'.repeat(37), confirmPassword: 'ä'.repeat(37) });
            comp.passwordForm.markAllAsTouched();
            fixture.detectChanges();

            const password = fixture.nativeElement.querySelector('#newPassword') as HTMLInputElement;
            const error = fixture.nativeElement.querySelector(`#${password.getAttribute('aria-describedby')}`) as HTMLElement;
            expect(error.hidden).toBe(false);
            expect(error.textContent).toContain('global.messages.validate.newpassword.maxbytes');
            expect(password.getAttribute('aria-invalid')).toBe('true');
            expect((fixture.nativeElement.querySelector('button[type="submit"]') as HTMLButtonElement).disabled).toBe(true);

            comp.passwordForm.patchValue({ newPassword: 'ä'.repeat(36), confirmPassword: 'ä'.repeat(36) });
            fixture.detectChanges();

            expect(password.getAttribute('aria-invalid')).toBeNull();
            expect((fixture.nativeElement.querySelector('button[type="submit"]') as HTMLButtonElement).disabled).toBe(false);
        });

        it('should read the checked state off the change event of each option', () => {
            // The kit checkbox reports the new state on `changed` as an event object, where the PrimeNG control it
            // replaced emitted a bare boolean on `ngModelChange`. Emitting from the real child proves each template
            // binding unwraps `$event.checked` rather than storing the event.
            comp.onPasswordMayBeCompromisedChange(true);
            fixture.detectChanges();

            const checkboxes = fixture.debugElement.queryAll(By.directive(TumAetUiCheckboxComponent));
            const options = new Map(checkboxes.map((checkbox) => [checkbox.componentInstance.inputId(), checkbox.componentInstance]));

            for (const [inputId, signal] of [
                ['revokePasskeys', comp.revokePasskeys],
                ['revokeSshKeys', comp.revokeSshKeys],
                ['revokeGitTokens', comp.revokeGitTokens],
            ] as const) {
                expect(signal()).toBe(true);
                options.get(inputId)!.changed.emit({ originalEvent: new Event('change'), checked: false });
                expect(signal()).toBe(false);
            }
        });
    });
});
