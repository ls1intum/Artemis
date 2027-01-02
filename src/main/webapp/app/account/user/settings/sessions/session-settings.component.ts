import { HttpErrorResponse } from '@angular/common/http';
import { Component, inject, resource } from '@angular/core';
import { faCircleExclamation } from '@fortawesome/free-solid-svg-icons/faCircleExclamation';
import { faCircleNotch } from '@fortawesome/free-solid-svg-icons/faCircleNotch';
import { FaIconComponent } from '@fortawesome/angular-fontawesome';
import { TumAetUiButtonDirective } from '@tumaet/ui-angular/button';
import { TumAetUiEmptyStateComponent } from '@tumaet/ui-angular/empty-state';
import { TumAetUiTableDirective } from '@tumaet/ui-angular/table-directive';
import { LoginService } from 'app/core/login/login.service';
import { TranslateDirective } from 'app/foundation/language/translate.directive';
import { ArtemisDatePipe } from 'app/foundation/pipes/artemis-date.pipe';
import { ArtemisTranslatePipe } from 'app/foundation/pipes/artemis-translate.pipe';
import { AlertService } from 'app/foundation/service/alert.service';
import { UserSessionApi } from 'app/openapi/api/user-session-api';
import { ActionType } from 'app/shared-ui/delete-dialog/delete-dialog.model';
import { DeleteButtonDirective } from 'app/shared-ui/delete-dialog/directive/delete-button.directive';
import { firstValueFrom } from 'rxjs';

/** Shows where the user is signed in and lets them end one session or all of them. */
@Component({
    selector: 'jhi-session-settings',
    templateUrl: './session-settings.component.html',
    imports: [
        TranslateDirective,
        FaIconComponent,
        DeleteButtonDirective,
        TumAetUiButtonDirective,
        TumAetUiEmptyStateComponent,
        TumAetUiTableDirective,
        ArtemisDatePipe,
        ArtemisTranslatePipe,
    ],
})
export class SessionSettingsComponent {
    private readonly userSessionApi = inject(UserSessionApi);
    private readonly alertService = inject(AlertService);
    private readonly loginService = inject(LoginService);

    protected readonly ActionType = ActionType;
    protected readonly faCircleExclamation = faCircleExclamation;
    protected readonly faCircleNotch = faCircleNotch;

    readonly sessionsResource = resource({ loader: () => firstValueFrom(this.userSessionApi.getSessions()) });

    async endSession(sessionId: string) {
        try {
            await firstValueFrom(this.userSessionApi.endSession(sessionId));
            this.alertService.success('artemisApp.userSettings.sessions.endSuccess');
        } catch (error) {
            this.reportFailure(error, 'artemisApp.userSettings.sessions.endFailure');
        }
        // Also after a failure: the session may have ended in the meantime.
        this.sessionsResource.reload();
    }

    async endAllSessions() {
        try {
            await firstValueFrom(this.userSessionApi.endAllSessions());
        } catch (error) {
            this.reportFailure(error, 'artemisApp.userSettings.sessions.endAllFailure');
            return;
        }
        // The session of this browser has ended as well. The logout removes its cookie and opens the sign-in page.
        this.loginService.logout(true);
    }

    private reportFailure(error: unknown, message: string) {
        if (!(error instanceof HttpErrorResponse && this.alertService.showsHttpErrorAlert(error))) {
            this.alertService.error(message);
        }
    }
}
