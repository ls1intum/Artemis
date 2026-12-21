import { Component, WritableSignal, signal } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { beforeEach, describe, expect, it, vi } from 'vitest';
import { MODULE_FEATURE_AGENT_ACCESS, MODULE_FEATURE_PASSKEY } from 'app/app.constants';
import { AgentTokenSettingsComponent } from 'app/account/user/settings/credentials/agent-token-settings/agent-token-settings.component';
import { CredentialRevocationSettingsComponent } from 'app/account/user/settings/credentials/credential-revocation-settings/credential-revocation-settings.component';
import { PasskeySettingsComponent } from 'app/account/user/settings/credentials/passkey-settings/passkey-settings.component';
import { SshUserSettingsComponent } from 'app/account/user/settings/credentials/ssh-settings/ssh-user-settings.component';
import { GitTokenOverviewComponent } from 'app/account/user/settings/credentials/git-token-overview/git-token-overview.component';
import { PersonalVcsTokenSettingsComponent } from 'app/account/user/settings/credentials/personal-vcs-token-settings/personal-vcs-token-settings.component';
import { User } from 'app/account/user/user.model';
import { AccountService } from 'app/core/auth/account.service';
import { ProfileService } from 'app/core/layouts/profiles/shared/profile.service';
import { CredentialsSettingsComponent } from './credentials-settings.component';

@Component({ selector: 'jhi-passkey-settings', template: '' })
class MockPasskeySettingsComponent {}

@Component({ selector: 'jhi-ssh-user-settings', template: '' })
class MockSshUserSettingsComponent {}

@Component({ selector: 'jhi-personal-vcs-token-settings', template: '' })
class MockPersonalVcsTokenSettingsComponent {}

@Component({ selector: 'jhi-git-token-overview', template: '' })
class MockGitTokenOverviewComponent {}

@Component({ selector: 'jhi-agent-token-settings', template: '' })
class MockAgentTokenSettingsComponent {}

@Component({ selector: 'jhi-credential-revocation-settings', template: '' })
class MockCredentialRevocationSettingsComponent {}

describe('CredentialsSettingsComponent', () => {
    let fixture: ComponentFixture<CredentialsSettingsComponent>;
    let accountService: { userIdentity: WritableSignal<User | undefined>; mayCreateAgentTokens: ReturnType<typeof vi.fn>; authenticate: ReturnType<typeof vi.fn> };
    let profileService: { isModuleFeatureActive: ReturnType<typeof vi.fn> };

    beforeEach(async () => {
        accountService = {
            userIdentity: signal<User | undefined>(undefined),
            mayCreateAgentTokens: vi.fn().mockReturnValue(false),
            authenticate: vi.fn(),
        };
        profileService = { isModuleFeatureActive: vi.fn().mockReturnValue(false) };

        await TestBed.configureTestingModule({
            imports: [CredentialsSettingsComponent],
            providers: [
                { provide: AccountService, useValue: accountService },
                { provide: ProfileService, useValue: profileService },
            ],
        })
            .overrideComponent(CredentialsSettingsComponent, {
                remove: {
                    imports: [
                        PasskeySettingsComponent,
                        SshUserSettingsComponent,
                        PersonalVcsTokenSettingsComponent,
                        GitTokenOverviewComponent,
                        AgentTokenSettingsComponent,
                        CredentialRevocationSettingsComponent,
                    ],
                },
                add: {
                    imports: [
                        MockPasskeySettingsComponent,
                        MockSshUserSettingsComponent,
                        MockPersonalVcsTokenSettingsComponent,
                        MockGitTokenOverviewComponent,
                        MockAgentTokenSettingsComponent,
                        MockCredentialRevocationSettingsComponent,
                    ],
                },
            })
            .compileComponents();
    });

    const createComponent = (): void => {
        fixture = TestBed.createComponent(CredentialsSettingsComponent);
        fixture.detectChanges();
    };

    it('always renders SSH, Access Tokens, VCS Token, and credential revocation', () => {
        createComponent();

        expect(fixture.nativeElement.querySelector('jhi-ssh-user-settings')).toBeTruthy();
        expect(fixture.nativeElement.querySelector('jhi-git-token-overview')).toBeTruthy();
        expect(fixture.nativeElement.querySelector('jhi-personal-vcs-token-settings')).toBeTruthy();
        expect(fixture.nativeElement.querySelector('jhi-credential-revocation-settings')).toBeTruthy();
    });

    it('does not instantiate Passkeys or Agent Access when unavailable', () => {
        createComponent();

        expect(fixture.nativeElement.querySelector('jhi-passkey-settings')).toBeFalsy();
        expect(fixture.nativeElement.querySelector('jhi-agent-token-settings')).toBeFalsy();
    });

    it('renders Passkeys when the passkey module is available', () => {
        profileService.isModuleFeatureActive.mockImplementation((feature) => feature === MODULE_FEATURE_PASSKEY);

        createComponent();

        expect(fixture.nativeElement.querySelector('jhi-passkey-settings')).toBeTruthy();
    });

    it('renders Agent Access when the module is enabled and the user may create agent tokens', () => {
        profileService.isModuleFeatureActive.mockImplementation((feature) => feature === MODULE_FEATURE_AGENT_ACCESS);
        accountService.mayCreateAgentTokens.mockReturnValue(true);

        createComponent();

        expect(fixture.nativeElement.querySelector('jhi-agent-token-settings')).toBeTruthy();
    });

    it('refreshes only the credential lists affected by bulk revocation', () => {
        accountService.userIdentity.set({ id: 1, vcsAccessTokenExpiryDate: '2030-01-01T12:00:00Z' } as User);
        createComponent();
        const reloadRegisteredPasskeys = vi.fn();
        const refreshSshKeys = vi.fn();
        const loadTokens = vi.fn();
        Object.defineProperties(fixture.componentInstance, {
            passkeySettings: { value: () => ({ reloadRegisteredPasskeys }) },
            sshSettings: { value: () => ({ refreshSshKeys }) },
            gitTokenOverview: { value: () => ({ loadTokens }) },
        });

        fixture.componentInstance.onCredentialsRevoked({ passkeys: true, sshKeys: false, gitTokens: true });

        expect(reloadRegisteredPasskeys).toHaveBeenCalledOnce();
        expect(refreshSshKeys).not.toHaveBeenCalled();
        expect(accountService.authenticate).toHaveBeenCalledWith(expect.objectContaining({ vcsAccessTokenExpiryDate: undefined }));
        expect(loadTokens).toHaveBeenCalledOnce();
    });
});
