import { Component, DestroyRef, inject, signal } from '@angular/core';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { Router } from '@angular/router';
import { finalize } from 'rxjs';
import { faTriangleExclamation } from '@fortawesome/free-solid-svg-icons/faTriangleExclamation';
import { FaIconComponent } from '@fortawesome/angular-fontawesome';
import { AccountService } from 'app/core/auth/account.service';
import { AlertService } from 'app/foundation/service/alert.service';
import { TranslateDirective } from 'app/foundation/language/translate.directive';
import { UserNudgeCoordinatorService } from 'app/core/user-nudges/user-nudge-coordinator.service';
import { TumAetUiButtonComponent } from '@tumaet/ui-angular/button';
import { TumAetUiDialogComponent } from '@tumaet/ui-angular/dialog';
import { EARLIEST_PERSONAL_VCS_ACCESS_TOKEN_REMINDER_DATE_LOCAL_STORAGE_KEY, LocalStorageService } from 'app/foundation/service/local-storage.service';

@Component({
    selector: 'jhi-personal-vcs-access-token-nudge',
    imports: [TranslateDirective, FaIconComponent, TumAetUiButtonComponent, TumAetUiDialogComponent],
    templateUrl: './personal-vcs-access-token-nudge.component.html',
})
export class PersonalVcsAccessTokenNudgeComponent {
    private readonly userNudgeCoordinatorService = inject(UserNudgeCoordinatorService);
    private readonly accountService = inject(AccountService);
    private readonly alertService = inject(AlertService);
    private readonly localStorageService = inject(LocalStorageService);
    private readonly router = inject(Router);
    private readonly destroyRef = inject(DestroyRef);

    readonly faTriangleExclamation = faTriangleExclamation;

    readonly visible = signal(true);
    readonly revoking = signal(false);

    remindMeTomorrow(): void {
        const currentDate = new Date();
        const futureDate = new Date(currentDate.setDate(currentDate.getDate() + 1));
        this.localStorageService.store<Date>(EARLIEST_PERSONAL_VCS_ACCESS_TOKEN_REMINDER_DATE_LOCAL_STORAGE_KEY, futureDate);
        this.userNudgeCoordinatorService.dismissActiveNudge();
    }

    goToSettings(): void {
        void this.router.navigate(['/user-settings/credentials']);
        this.userNudgeCoordinatorService.dismissActiveNudge();
    }

    revokeToken(): void {
        if (this.revoking()) {
            return;
        }
        this.revoking.set(true);
        this.accountService
            .deleteUserVcsAccessToken()
            .pipe(
                takeUntilDestroyed(this.destroyRef),
                finalize(() => this.revoking.set(false)),
            )
            .subscribe({
                next: () => {
                    this.userNudgeCoordinatorService.dismissActiveNudge();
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
