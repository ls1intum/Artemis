import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { By } from '@angular/platform-browser';
import { CreateAgentTokenDialogComponent } from './create-agent-token-dialog.component';
import { provideHttpClient } from '@angular/common/http';
import { provideHttpClientTesting } from '@angular/common/http/testing';
import { TranslateService } from '@ngx-translate/core';
import { AgentAccessSettingsComponent } from 'app/account/user/settings/credentials/agent-access-settings/agent-access-settings.component';
import { PersonalAccessTokenApiService } from 'app/account/user/settings/credentials/agent-access-settings/services/personal-access-token-api.service';
import { PersonalAccessTokenDTO } from 'app/account/user/settings/credentials/agent-access-settings/dto/personal-access-token.dto';
import { AlertService } from 'app/foundation/service/alert.service';
import { MockAlertService } from 'test/helpers/mocks/service/mock-alert.service';
import { MockTranslateService } from 'test/helpers/mocks/service/mock-translate.service';

const existingToken: PersonalAccessTokenDTO = {
    id: 1,
    name: 'existing',
    tokenPrefix: 'art_pat_Zz9Y',
    scopes: ['courses:read'],
    createdDate: '2026-10-30T10:00:00Z',
    expiryDate: '2026-11-30T10:00:00Z',
};

describe('AgentAccessSettingsComponent', () => {
    let fixture: ComponentFixture<AgentAccessSettingsComponent>;
    let component: AgentAccessSettingsComponent;
    let creationDialog: CreateAgentTokenDialogComponent;
    let api: PersonalAccessTokenApiService;
    let alertService: AlertService;

    beforeEach(async () => {
        await TestBed.configureTestingModule({
            providers: [
                { provide: AlertService, useClass: MockAlertService },
                { provide: TranslateService, useClass: MockTranslateService },
                provideHttpClient(),
                provideHttpClientTesting(),
            ],
        }).compileComponents();

        api = TestBed.inject(PersonalAccessTokenApiService);
        alertService = TestBed.inject(AlertService);
        vi.spyOn(alertService, 'success');
        vi.spyOn(alertService, 'error');
        vi.spyOn(api, 'getTokens').mockResolvedValue([existingToken]);
        vi.spyOn(api, 'getScopes').mockResolvedValue(['courses:read', 'competencies:write']);

        fixture = TestBed.createComponent(AgentAccessSettingsComponent);
        component = fixture.componentInstance;
        fixture.detectChanges();
        await fixture.whenStable();
        creationDialog = fixture.debugElement.query(By.directive(CreateAgentTokenDialogComponent)).componentInstance;
    });

    afterEach(() => {
        vi.restoreAllMocks();
    });

    it('loads tokens and scopes when the components mount', () => {
        fixture.detectChanges();
        expect((fixture.nativeElement as HTMLElement).querySelector('[data-testid="agent-token-row"]')?.textContent).toContain(existingToken.name);
        expect(api.getScopes).toHaveBeenCalledOnce();
    });

    it('only allows creating a token with a name, a scope and a lifetime', async () => {
        component.creating.set(true);
        fixture.detectChanges();
        await fixture.whenStable();
        expect(creationDialog.canCreate()).toBe(false);

        creationDialog.tokenName.set('agent');
        expect(creationDialog.canCreate()).toBe(false);

        creationDialog.setScopeSelected('competencies:write', true);
        expect(creationDialog.canCreate()).toBe(true);

        creationDialog.setScopeSelected('competencies:write', false);
        expect(creationDialog.canCreate()).toBe(false);
    });

    it('does not select a scope twice', () => {
        creationDialog.setScopeSelected('courses:read', true);
        creationDialog.setScopeSelected('courses:read', true);

        expect(creationDialog.selectedScopes()).toEqual(['courses:read']);
    });

    it('creates a token, shows its secret once and resets the form', async () => {
        const created = { token: { ...existingToken, id: 2, name: 'agent' }, secret: 'art_pat_the_secret' };
        const createSpy = vi.spyOn(api, 'createToken').mockResolvedValue(created);
        component.creating.set(true);
        fixture.detectChanges();
        await fixture.whenStable();
        creationDialog.tokenName.set(' agent ');
        creationDialog.setScopeSelected('competencies:write', true);
        creationDialog.onLifetimeInput('14');

        await creationDialog.createToken();

        await fixture.whenStable();

        expect(api.getTokens).toHaveBeenCalledTimes(2);
        expect(api.getScopes).toHaveBeenCalledOnce();
        expect(createSpy).toHaveBeenCalledWith({ name: 'agent', scopes: ['competencies:write'], expiresInDays: 14 });
        expect(component.creating()).toBe(true);
        fixture.detectChanges();
        const secret = document.querySelector('[data-testid="agent-token-secret"] code');
        expect(secret?.textContent).toBe('art_pat_the_secret');

        document.querySelector<HTMLButtonElement>('[data-testid="confirm-agent-token-button"] button')!.click();
        fixture.detectChanges();
        expect(component.creating()).toBe(false);
        expect(document.querySelector('[data-testid="agent-token-secret"]')).toBeNull();
        expect(creationDialog.tokenName()).toBe('');
        expect(creationDialog.selectedScopes()).toEqual([]);
        expect(alertService.success).toHaveBeenCalledWith('artemisApp.userSettings.agentAccess.createSuccess');
    });

    it('reports a failed creation and keeps the form', async () => {
        vi.spyOn(api, 'createToken').mockRejectedValue(new Error('400'));
        component.creating.set(true);
        fixture.detectChanges();
        await fixture.whenStable();
        creationDialog.tokenName.set('agent');
        creationDialog.setScopeSelected('competencies:write', true);

        await creationDialog.createToken();

        expect(alertService.error).toHaveBeenCalledWith('artemisApp.userSettings.agentAccess.createFailure');
        expect(component.creating()).toBe(true);
        expect(creationDialog.createdSecret()).toBeUndefined();
    });

    it('shows a refresh message when loading scopes fails', async () => {
        vi.mocked(api.getScopes).mockRejectedValue(new Error('Scope lookup failed'));
        creationDialog.scopesResource.reload();
        component.creating.set(true);
        fixture.detectChanges();
        await fixture.whenStable();
        fixture.detectChanges();

        expect(document.querySelector('[role="dialog"] [role="status"]')?.textContent).toContain('loadScopesFailure');
        expect(document.querySelector('[data-testid="create-agent-token-button"]')).toBeNull();
    });

    it('revokes a token and reloads the list', async () => {
        const revokeSpy = vi.spyOn(api, 'revokeToken').mockResolvedValue();
        vi.mocked(api.getTokens).mockResolvedValue([]);

        await component.revokeToken(1);
        await fixture.whenStable();

        expect(api.getScopes).toHaveBeenCalledOnce();
        expect(revokeSpy).toHaveBeenCalledWith(1);
        fixture.detectChanges();
        expect((fixture.nativeElement as HTMLElement).querySelector('[data-testid="agent-token-row"]')).toBeNull();
        expect(alertService.success).toHaveBeenCalledWith('artemisApp.userSettings.agentAccess.revokeSuccess');
    });

    it('reports a failed revocation', async () => {
        vi.spyOn(api, 'revokeToken').mockRejectedValue(new Error('404'));

        await component.revokeToken(1);

        expect(alertService.error).toHaveBeenCalledWith('artemisApp.userSettings.agentAccess.revokeFailure');
    });

    it('shows the translated label for a scope', () => {
        component.creating.set(true);
        fixture.detectChanges();

        const label = document.querySelector('label[for="agent-scope-competencies:write"]');
        expect(label?.textContent).toContain('artemisApp.userSettings.agentAccess.scopes.competencies_write');
    });
});
