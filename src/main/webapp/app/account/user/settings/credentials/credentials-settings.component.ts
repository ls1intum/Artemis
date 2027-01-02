import { Component, inject, viewChild } from '@angular/core';
import { CredentialRevocationChoice } from 'app/openapi/model/credential-revocation-choice';
import { MODULE_FEATURE_AGENT_ACCESS, MODULE_FEATURE_PASSKEY } from 'app/app.constants';
import { AgentTokenSettingsComponent } from 'app/account/user/settings/credentials/agent-token-settings/agent-token-settings.component';
import { CredentialRevocationSettingsComponent } from 'app/account/user/settings/credentials/credential-revocation-settings/credential-revocation-settings.component';
import { PasskeySettingsComponent } from 'app/account/user/settings/credentials/passkey-settings/passkey-settings.component';
import { SshUserSettingsComponent } from 'app/account/user/settings/credentials/ssh-settings/ssh-user-settings.component';
import { GitTokenOverviewComponent } from 'app/account/user/settings/credentials/git-token-overview/git-token-overview.component';
import { PersonalVcsTokenSettingsComponent } from 'app/account/user/settings/credentials/personal-vcs-token-settings/personal-vcs-token-settings.component';
import { AccountService } from 'app/core/auth/account.service';
import { ProfileService } from 'app/core/layouts/profiles/shared/profile.service';
import { cloneWith } from 'app/foundation/util/deep-clone.util';

@Component({
    selector: 'jhi-credentials-settings',
    templateUrl: './credentials-settings.component.html',
    imports: [
        PasskeySettingsComponent,
        SshUserSettingsComponent,
        PersonalVcsTokenSettingsComponent,
        GitTokenOverviewComponent,
        AgentTokenSettingsComponent,
        CredentialRevocationSettingsComponent,
    ],
})
export class CredentialsSettingsComponent {
    private readonly accountService = inject(AccountService);
    private readonly profileService = inject(ProfileService);
    private readonly passkeySettings = viewChild(PasskeySettingsComponent);
    private readonly sshSettings = viewChild(SshUserSettingsComponent);
    private readonly gitTokenOverview = viewChild(GitTokenOverviewComponent);

    readonly isPasskeyAvailable = this.profileService.isModuleFeatureActive(MODULE_FEATURE_PASSKEY);
    readonly areAgentTokensAvailable = () => this.profileService.isModuleFeatureActive(MODULE_FEATURE_AGENT_ACCESS) && this.accountService.mayCreateAgentTokens();

    onCredentialsRevoked(choice: CredentialRevocationChoice): void {
        if (choice.passkeys) {
            this.passkeySettings()?.reloadRegisteredPasskeys();
        }
        if (choice.sshKeys) {
            this.sshSettings()?.refreshSshKeys();
        }
        if (choice.gitTokens) {
            const user = this.accountService.userIdentity();
            if (user) {
                this.accountService.authenticate(cloneWith(user, { vcsAccessTokenExpiryDate: undefined }));
            }
            this.gitTokenOverview()?.loadTokens();
        }
    }
}
