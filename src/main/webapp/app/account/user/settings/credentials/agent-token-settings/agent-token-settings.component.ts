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
import { CopyToClipboardButtonComponent } from 'app/shared-ui/components/buttons/copy-to-clipboard-button/copy-to-clipboard-button.component';
import { TranslateDirective } from 'app/foundation/language/translate.directive';
import { ArtemisDatePipe } from 'app/foundation/pipes/artemis-date.pipe';
import { ArtemisTranslatePipe } from 'app/foundation/pipes/artemis-translate.pipe';
import { DeleteButtonDirective } from 'app/shared-ui/delete-dialog/directive/delete-button.directive';
import { AgentTokenApi } from 'app/openapi/api/agent-token-api';
import { AgentToken } from 'app/openapi/model/agent-token';
import { firstValueFrom } from 'rxjs';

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
        CopyToClipboardButtonComponent,
    ],
})
export class AgentTokenSettingsComponent {
    private readonly agentTokenApi = inject(AgentTokenApi);
    private readonly alertService = inject(AlertService);

    readonly faCircleExclamation = faCircleExclamation;
    readonly faCircleNotch = faCircleNotch;
    readonly faEye = faEye;
    readonly faTrash = faTrash;

    /** The MCP endpoint of this instance. Keep it in sync with `AgentMcpResource`. */
    readonly mcpUrl = new URL('api/core/agent/mcp', document.baseURI).href;
    readonly mcpCommand = `claude mcp add --transport http artemis "${this.mcpUrl}" --header "Authorization: Bearer $ARTEMIS_TOKEN"`;
    readonly mcpDocumentationUrl = 'https://docs.artemis.tum.de/instructor/integrations/coding-agents#connect-through-mcp';

    readonly tokensResource = resource({ loader: () => firstValueFrom(this.agentTokenApi.getAgentTokens()) });
    readonly selectedToken = signal<AgentToken | undefined>(undefined);
    readonly creating = signal(false);

    async revokeToken(tokenId: number) {
        try {
            await firstValueFrom(this.agentTokenApi.revokeAgentToken(tokenId));
            this.alertService.success('artemisApp.userSettings.agentTokens.revokeSuccess');
            this.tokensResource.reload();
        } catch {
            this.alertService.error('artemisApp.userSettings.agentTokens.revokeFailure');
        }
    }
}
