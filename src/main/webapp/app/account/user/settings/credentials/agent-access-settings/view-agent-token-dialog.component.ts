import { Component, computed, input, output } from '@angular/core';
import { TumAetUiDialogComponent } from '@tumaet/ui-angular/dialog';
import { TranslateDirective } from 'app/foundation/language/translate.directive';
import { ArtemisDatePipe } from 'app/foundation/pipes/artemis-date.pipe';
import { ArtemisTranslatePipe } from 'app/foundation/pipes/artemis-translate.pipe';
import { PersonalAccessTokenDTO } from './dto/personal-access-token.dto';
import { getScopeLabelKey } from './util/agent-access.util';

@Component({
    selector: 'jhi-view-agent-token-dialog',
    templateUrl: './view-agent-token-dialog.component.html',
    imports: [TumAetUiDialogComponent, TranslateDirective, ArtemisDatePipe, ArtemisTranslatePipe],
})
export class ViewAgentTokenDialogComponent {
    readonly token = input.required<PersonalAccessTokenDTO>();
    readonly closed = output<void>();
    readonly scopeLabelKeys = computed(() => this.token().scopes.map(getScopeLabelKey));
}
