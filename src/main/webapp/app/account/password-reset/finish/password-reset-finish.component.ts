import { PasswordValidationErrorsComponent } from 'app/account/shared/password-validation-errors/password-validation-errors.component';
import { passwordMaxBytesValidator } from 'app/account/shared/password-max-bytes.validator';
import { AfterViewInit, ChangeDetectionStrategy, Component, DestroyRef, ElementRef, OnInit, inject, signal, viewChild } from '@angular/core';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { ActivatedRoute, RouterLink } from '@angular/router';
import { PasswordStrengthBarComponent } from 'app/account/password/password-strength-bar.component';

import { CredentialRevocationConfirmationService } from 'app/account/shared/credential-revocation-confirmation.service';
import { PublicAccountApi } from 'app/openapi/api/public-account-api';
import { FormControl, FormGroup, FormsModule, ReactiveFormsModule, Validators } from '@angular/forms';
import { PASSWORD_MAX_LENGTH, PASSWORD_MIN_LENGTH } from 'app/app.constants';
import { TranslateDirective } from 'app/foundation/language/translate.directive';
import { ArtemisTranslatePipe } from 'app/foundation/pipes/artemis-translate.pipe';
import { TumAetUiButtonComponent } from '@tumaet/ui-angular/button';
import { TumAetUiCheckboxComponent } from '@tumaet/ui-angular/checkbox';
import { TumAetUiFormFieldComponent } from '@tumaet/ui-angular/form-field';
import { TumAetUiInputDirective } from '@tumaet/ui-angular/input';
import { TumAetUiMessageComponent } from '@tumaet/ui-angular/message';

/**
 * Type definition for the password reset completion form controls.
 */
interface PasswordResetForm {
    newPassword: FormControl<string>;
    confirmPassword: FormControl<string>;
}

/**
 * Component for completing the password reset process.
 * Users arrive here from the password reset email link containing a unique key id and the key secret.
 * They enter and confirm their new password to complete the reset.
 */
@Component({
    selector: 'jhi-password-reset-finish',
    templateUrl: './password-reset-finish.component.html',
    imports: [
        PasswordValidationErrorsComponent,
        TranslateDirective,
        RouterLink,
        FormsModule,
        ReactiveFormsModule,
        PasswordStrengthBarComponent,
        ArtemisTranslatePipe,
        TumAetUiButtonComponent,
        TumAetUiCheckboxComponent,
        TumAetUiFormFieldComponent,
        TumAetUiInputDirective,
        TumAetUiMessageComponent,
    ],
    changeDetection: ChangeDetectionStrategy.OnPush,
})
export class PasswordResetFinishComponent implements OnInit, AfterViewInit {
    private readonly publicAccountApi = inject(PublicAccountApi);
    private readonly credentialRevocationConfirmationService = inject(CredentialRevocationConfirmationService);
    private readonly route = inject(ActivatedRoute);
    private readonly destroyRef = inject(DestroyRef);

    /** Reference to the new password input field for auto-focus */
    readonly newPasswordInput = viewChild<ElementRef>('newPassword');

    /** Minimum allowed password length exposed for template validation messages */
    readonly PASSWORD_MIN_LENGTH = PASSWORD_MIN_LENGTH;
    /** Maximum allowed password length exposed for template validation messages */
    readonly PASSWORD_MAX_LENGTH = PASSWORD_MAX_LENGTH;
    /** BCrypt limits passwords by their UTF-8 byte length, not their character count. */
    /** Indicates the component has finished extracting the reset key from URL */
    readonly initialized = signal(false);
    /** Indicates the new password and confirmation do not match */
    readonly doNotMatch = signal(false);
    /** Indicates an error occurred during password reset (e.g., expired or invalid key) */
    readonly error = signal(false);
    /** Indicates the password was successfully reset */
    readonly success = signal(false);
    /** The reset key id extracted from the URL query parameters */
    readonly resetKeyId = signal('');
    /** The reset key secret extracted from the URL query parameters */
    readonly resetKeySecret = signal('');

    // Default to revoking, so the safe outcome needs no thought and keeping a credential is the deliberate act.
    // A reset only proves the person controls the mailbox, which is a weaker claim to the account than knowing the
    // current password - but forgetting a password is not the same as losing it, so re-enrolling every authenticator
    // and key should not be forced on someone who simply forgot.
    /** Whether all passkeys should be deleted as part of the reset */
    readonly revokePasskeys = signal(true);
    /** Whether all SSH keys should be deleted as part of the reset */
    readonly revokeSshKeys = signal(true);
    /** Whether the deprecated personal VCS token and all student and staff git tokens should be deleted as part of the reset. */
    readonly revokeGitTokens = signal(true);

    readonly passwordForm = new FormGroup<PasswordResetForm>({
        newPassword: new FormControl('', {
            nonNullable: true,
            validators: [Validators.required, Validators.minLength(PASSWORD_MIN_LENGTH), Validators.maxLength(PASSWORD_MAX_LENGTH), passwordMaxBytesValidator],
        }),
        confirmPassword: new FormControl('', {
            nonNullable: true,
            validators: [Validators.required, Validators.minLength(PASSWORD_MIN_LENGTH), Validators.maxLength(PASSWORD_MAX_LENGTH)],
        }),
    });

    /**
     * Extracts the password reset key from URL query parameters on component initialization.
     * The key is required to verify the reset request with the server.
     */
    ngOnInit() {
        this.route.queryParams.pipe(takeUntilDestroyed(this.destroyRef)).subscribe((params) => {
            this.resetKeyId.set(params['keyId'] ?? '');
            this.resetKeySecret.set(params['keySecret'] ?? '');
            this.initialized.set(true);
        });
    }

    /**
     * Sets focus to the new password input field when the view initializes.
     */
    ngAfterViewInit(): void {
        this.newPasswordInput()?.nativeElement.focus();
    }

    /**
     * Completes the password reset process by submitting the new password.
     * Validates that passwords match before sending to server.
     * The reset key from the email link is sent along with the new password.
     */
    async finishReset(): Promise<void> {
        // Reset error states before attempting reset
        this.doNotMatch.set(false);
        this.error.set(false);

        const { newPassword, confirmPassword } = this.passwordForm.controls;

        if (newPassword.value !== confirmPassword.value) {
            this.doNotMatch.set(true);
            return;
        }

        if (this.passwordForm.invalid) {
            this.passwordForm.markAllAsTouched();
            return;
        }

        const revocationChoice = {
            passkeys: this.revokePasskeys(),
            sshKeys: this.revokeSshKeys(),
            gitTokens: this.revokeGitTokens(),
        };
        // This page arrives with all three options selected, so completing the reset deletes every authenticator, key and
        // token unless the user deselected them. That is the easiest destructive action in the product to trigger by
        // accident, and it is irreversible, so it is confirmed first. Deselecting all three skips the dialog.
        if (!(await this.credentialRevocationConfirmationService.confirm(revocationChoice))) {
            return;
        }

        // Without the choice the server would revoke every credential.
        const keyAndPassword = { keyId: this.resetKeyId(), keySecret: this.resetKeySecret(), newPassword: newPassword.value, revokeCredentials: revocationChoice };
        this.publicAccountApi.finishPasswordReset(keyAndPassword).subscribe({
            next: () => this.success.set(true),
            error: () => this.error.set(true),
        });
    }
}
