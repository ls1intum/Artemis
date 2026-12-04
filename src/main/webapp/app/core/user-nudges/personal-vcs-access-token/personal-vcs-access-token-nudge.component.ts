import { Component, DestroyRef, inject, signal } from '@angular/core';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { Router } from '@angular/router';
import { finalize } from 'rxjs';
import { faTriangleExclamation } from '@fortawesome/free-solid-svg-icons';
import { FaIconComponent } from '@fortawesome/angular-fontawesome';
import { AccountService } from 'app/core/auth/account.service';
import { AlertService } from 'app/foundation/service/alert.service';
import { cloneWith } from 'app/foundation/util/deep-clone.util';
import { TranslateDirective } from 'app/foundation/language/translate.directive';
import { UserNudgeCoordinatorService } from 'app/core/user-nudges/user-nudge-coordinator.service';
import { TumAetUiButtonComponent } from '@tumaet/ui-angular/button';
import { TumAetUiDialogComponent } from '@tumaet/ui-angular/dialog';

@Component({
    selector: 'jhi-personal-vcs-access-token-nudge',
    imports: [TranslateDirective, FaIconComponent, TumAetUiButtonComponent, TumAetUiDialogComponent],
    templateUrl: './personal-vcs-access-token-nudge.component.html',
})
export class PersonalVcsAccessTokenNudgeComponent {
    private readonly userNudgeCoordinator = inject(UserNudgeCoordinatorService);
    private readonly accountService = inject(AccountService);
    private readonly alertService = inject(AlertService);
    private readonly router = inject(Router);
    private readonly destroyRef = inject(DestroyRef);

    readonly faTriangleExclamation = faTriangleExclamation;

    readonly visible = signal(true);
    readonly revoking = signal(false);

    dismiss(): void {
        this.userNudgeCoordinator.dismissActiveNudge();
    }

    goToSettings(): void {
        void this.router.navigate(['/user-settings/credentials']);
        this.dismiss();
    }

    revokeToken(): void {
        if (this.revoking()) {
            return;
        }
        const userId = this.accountService.userIdentity()?.id;
        this.revoking.set(true);
        this.accountService
            .deleteUserVcsAccessToken()
            .pipe(
                takeUntilDestroyed(this.destroyRef),
                finalize(() => this.revoking.set(false)),
            )
            .subscribe({
                next: () => {
                    const user = this.accountService.userIdentity();
                    this.dismiss();
                    if (user && user.id === userId) {
                        this.accountService.authenticate(cloneWith(user, { vcsAccessTokenExpiryDate: undefined }));
                    }
                    this.alertService.success('artemisApp.userSettings.vcsAccessTokensSettingsPage.deleteSuccess');
                },
                error: (error) => {
                    if (!this.alertService.showsHttpErrorAlert(error)) {
                        this.alertService.error('artemisApp.userSettings.vcsAccessTokensSettingsPage.deleteFailure');
                    }
                },
            });
    }
}
