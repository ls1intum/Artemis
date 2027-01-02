import { Component, computed, inject, model, output, resource, signal } from '@angular/core';
import { TumAetUiButtonComponent } from '@tumaet/ui-angular/button';
import { TumAetUiCheckboxComponent } from '@tumaet/ui-angular/checkbox';
import { TumAetUiDialogComponent } from '@tumaet/ui-angular/dialog';
import { TumAetUiFormFieldComponent } from '@tumaet/ui-angular/form-field';
import { TumAetUiInputDirective } from '@tumaet/ui-angular/input';
import { FaIconComponent } from '@fortawesome/angular-fontawesome';
import { faCircleExclamation } from '@fortawesome/free-solid-svg-icons/faCircleExclamation';
import { faCircleNotch } from '@fortawesome/free-solid-svg-icons/faCircleNotch';
import { CopyToClipboardButtonComponent } from 'app/shared-ui/components/buttons/copy-to-clipboard-button/copy-to-clipboard-button.component';
import { AlertService } from 'app/foundation/service/alert.service';
import { TranslateDirective } from 'app/foundation/language/translate.directive';
import { ArtemisTranslatePipe } from 'app/foundation/pipes/artemis-translate.pipe';
import { AgentTokenApi } from 'app/openapi/api/agent-token-api';
import { firstValueFrom } from 'rxjs';
import { getAgentTokenScopeLabelKey } from './util/agent-token.util';

@Component({
    selector: 'jhi-create-agent-token-dialog',
    templateUrl: './create-agent-token-dialog.component.html',
    imports: [
        TumAetUiButtonComponent,
        TumAetUiCheckboxComponent,
        TumAetUiDialogComponent,
        TumAetUiFormFieldComponent,
        TumAetUiInputDirective,
        TranslateDirective,
        ArtemisTranslatePipe,
        FaIconComponent,
        CopyToClipboardButtonComponent,
    ],
})
export class CreateAgentTokenDialogComponent {
    private readonly agentTokenApi = inject(AgentTokenApi);
    private readonly alertService = inject(AlertService);

    readonly faCircleExclamation = faCircleExclamation;
    readonly faCircleNotch = faCircleNotch;

    readonly created = output<void>();
    readonly scopesResource = resource({
        loader: async () => (await firstValueFrom(this.agentTokenApi.getAgentTokenScopes())).map((scope) => ({ scope, labelKey: getAgentTokenScopeLabelKey(scope) })),
    });
    readonly createdSecret = signal<string | undefined>(undefined);
    readonly visible = model(false);
    readonly isCreatingToken = signal(false);
    readonly canCreate = computed(() => this.computeCanCreate());

    readonly tokenName = signal('');
    readonly lifetimeInDays = signal(30);
    readonly selectedScopes = signal<string[]>([]);

    cancelCreation() {
        this.visible.set(false);
        this.createdSecret.set(undefined);
        this.tokenName.set('');
        this.selectedScopes.set([]);
        this.lifetimeInDays.set(30);
    }

    setScopeSelected(scope: string, selected: boolean) {
        this.selectedScopes.update((scopes) => (selected ? [...scopes.filter((existing) => existing !== scope), scope] : scopes.filter((existing) => existing !== scope)));
    }

    onLifetimeInput(value: string) {
        this.lifetimeInDays.set(Number.parseInt(value, 10) || 0);
    }

    async createToken() {
        if (!this.canCreate()) {
            return;
        }
        this.isCreatingToken.set(true);
        try {
            const created = await firstValueFrom(
                this.agentTokenApi.createAgentToken({ name: this.tokenName().trim(), scopes: this.selectedScopes(), expiresInDays: this.lifetimeInDays() }),
            );
            this.createdSecret.set(created.secret);
            this.alertService.success('artemisApp.userSettings.agentTokens.createSuccess');
            this.created.emit();
        } catch {
            // HTTP errors are handled by the global interceptor.
        } finally {
            this.isCreatingToken.set(false);
        }
    }

    private computeCanCreate(): boolean {
        return (
            this.scopesResource.hasValue() &&
            !this.createdSecret() &&
            !this.isCreatingToken() &&
            this.tokenName().trim().length > 0 &&
            this.selectedScopes().length > 0 &&
            this.lifetimeInDays() >= 1
        );
    }
}
