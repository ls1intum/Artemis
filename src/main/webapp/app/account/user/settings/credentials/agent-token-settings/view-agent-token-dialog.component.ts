import { Component, computed, input, output } from '@angular/core';
import { TumAetUiDialogComponent } from '@tumaet/ui-angular/dialog';
import { TranslateDirective } from 'app/foundation/language/translate.directive';
import { ArtemisDatePipe } from 'app/foundation/pipes/artemis-date.pipe';
import { ArtemisTranslatePipe } from 'app/foundation/pipes/artemis-translate.pipe';
import { AgentToken } from 'app/openapi/model/agent-token';
import { getAgentTokenScopeLabelKey } from './util/agent-token.util';

@Component({
    selector: 'jhi-view-agent-token-dialog',
    templateUrl: './view-agent-token-dialog.component.html',
    imports: [TumAetUiDialogComponent, TranslateDirective, ArtemisDatePipe, ArtemisTranslatePipe],
})
export class ViewAgentTokenDialogComponent {
    readonly token = input.required<AgentToken>();
    readonly closed = output<void>();
    readonly scopeLabelKeys = computed(() => this.token().scopes.map(getAgentTokenScopeLabelKey));
}
