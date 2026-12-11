import { Component, inject, resource, signal } from '@angular/core';
import { faCircleExclamation } from '@fortawesome/free-solid-svg-icons/faCircleExclamation';
import { faCircleNotch } from '@fortawesome/free-solid-svg-icons/faCircleNotch';
import { faEye } from '@fortawesome/free-solid-svg-icons/faEye';
import { faTrash } from '@fortawesome/free-solid-svg-icons/faTrash';
import { FaIconComponent } from '@fortawesome/angular-fontawesome';
import { TumAetUiButtonComponent, TumAetUiButtonDirective } from '@tumaet/ui-angular/button';
import { TumAetUiEmptyStateActionsDirective, TumAetUiEmptyStateComponent } from '@tumaet/ui-angular/empty-state';
import { TumAetUiTableDirective } from '@tumaet/ui-angular/table-directive';
import { TumAetUiTooltipDirective } from '@tumaet/ui-angular/tooltip';
import { AlertService } from 'app/foundation/service/alert.service';
import { TranslateDirective } from 'app/foundation/language/translate.directive';
import { ArtemisDatePipe } from 'app/foundation/pipes/artemis-date.pipe';
import { ArtemisTranslatePipe } from 'app/foundation/pipes/artemis-translate.pipe';
import { DeleteButtonDirective } from 'app/shared-ui/delete-dialog/directive/delete-button.directive';
import { AgentTokenApiService } from './services/agent-token-api.service';
import { AgentTokenDTO } from 'app/account/user/settings/credentials/agent-token-settings/dto/agent-token.dto';

import { CreateAgentTokenDialogComponent } from './create-agent-token-dialog.component';
import { ViewAgentTokenDialogComponent } from './view-agent-token-dialog.component';

@Component({
    selector: 'jhi-agent-token-settings',
    templateUrl: './agent-token-settings.component.html',
    imports: [
        TranslateDirective,
        FaIconComponent,
        DeleteButtonDirective,
        TumAetUiButtonComponent,
        TumAetUiButtonDirective,
        TumAetUiEmptyStateActionsDirective,
        TumAetUiEmptyStateComponent,
        TumAetUiTableDirective,
        TumAetUiTooltipDirective,
        ArtemisDatePipe,
        ArtemisTranslatePipe,
        CreateAgentTokenDialogComponent,
        ViewAgentTokenDialogComponent,
    ],
})
export class AgentTokenSettingsComponent {
    private readonly api = inject(AgentTokenApiService);
    private readonly alertService = inject(AlertService);

    readonly faCircleExclamation = faCircleExclamation;
    readonly faCircleNotch = faCircleNotch;
    readonly faEye = faEye;
    readonly faTrash = faTrash;

    readonly tokensResource = resource({ loader: () => this.api.getTokens() });
    readonly selectedToken = signal<AgentTokenDTO | undefined>(undefined);
    readonly creating = signal(false);

    async revokeToken(tokenId: number) {
        try {
            await this.api.revokeToken(tokenId);
            this.alertService.success('artemisApp.userSettings.agentTokens.revokeSuccess');
            this.tokensResource.reload();
        } catch {
            this.alertService.error('artemisApp.userSettings.agentTokens.revokeFailure');
        }
    }
}
