import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { By } from '@angular/platform-browser';
import { CreateAgentTokenDialogComponent } from './create-agent-token-dialog.component';
import { provideHttpClient } from '@angular/common/http';
import { provideHttpClientTesting } from '@angular/common/http/testing';
import { TranslateService } from '@ngx-translate/core';
import { AgentTokenSettingsComponent } from 'app/account/user/settings/credentials/agent-token-settings/agent-token-settings.component';
import { AgentTokenApiService } from 'app/account/user/settings/credentials/agent-token-settings/services/agent-token-api.service';
import { AgentTokenDTO } from 'app/account/user/settings/credentials/agent-token-settings/dto/agent-token.dto';
import { AlertService } from 'app/foundation/service/alert.service';
import { CopyToClipboardButtonComponent } from 'app/shared-ui/components/buttons/copy-to-clipboard-button/copy-to-clipboard-button.component';
import { MockAlertService } from 'test/helpers/mocks/service/mock-alert.service';
import { MockTranslateService } from 'test/helpers/mocks/service/mock-translate.service';

const existingToken: AgentTokenDTO = {
    id: 1,
    name: 'existing',
    tokenPrefix: 'art_pat_Zz9Y',
    scopes: ['courses:read'],
    createdDate: '2026-10-30T10:00:00Z',
    expiryDate: '2026-11-30T10:00:00Z',
};

describe('AgentTokenSettingsComponent', () => {
    let fixture: ComponentFixture<AgentTokenSettingsComponent>;
    let component: AgentTokenSettingsComponent;
    let creationDialog: CreateAgentTokenDialogComponent;
    let api: AgentTokenApiService;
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

        api = TestBed.inject(AgentTokenApiService);
        alertService = TestBed.inject(AlertService);
        vi.spyOn(alertService, 'success');
        vi.spyOn(alertService, 'error');
        vi.spyOn(api, 'getTokens').mockResolvedValue([existingToken]);
        vi.spyOn(api, 'getScopes').mockResolvedValue(['courses:read', 'competencies:write']);

        fixture = TestBed.createComponent(AgentTokenSettingsComponent);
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
        expect(alertService.success).toHaveBeenCalledWith('artemisApp.userSettings.agentTokens.createSuccess');
    });

    it('keeps the form open after a failed creation without showing a local error alert', async () => {
        vi.spyOn(api, 'createToken').mockRejectedValue(new Error('400'));
        component.creating.set(true);
        fixture.detectChanges();
        await fixture.whenStable();
        creationDialog.tokenName.set('agent');
        creationDialog.setScopeSelected('competencies:write', true);

        await creationDialog.createToken();

        expect(alertService.error).not.toHaveBeenCalled();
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
        expect(alertService.success).toHaveBeenCalledWith('artemisApp.userSettings.agentTokens.revokeSuccess');
    });

    it('reports a failed revocation', async () => {
        vi.spyOn(api, 'revokeToken').mockRejectedValue(new Error('404'));

        await component.revokeToken(1);

        expect(alertService.error).toHaveBeenCalledWith('artemisApp.userSettings.agentTokens.revokeFailure');
    });

    describe('MCP information', () => {
        const element = () => fixture.nativeElement as HTMLElement;

        it('shows the MCP address of this instance', () => {
            expect(component.mcpUrl).toBe(`${window.location.origin}/api/core/agent/mcp`);
            expect(element().querySelector('[data-testid="agent-mcp-url"]')?.textContent).toBe(component.mcpUrl);
        });

        it('resolves the address against the base href, so a sub-path is kept', () => {
            const base = document.createElement('base');
            base.href = '/artemis/';
            document.head.prepend(base);
            try {
                expect(TestBed.createComponent(AgentTokenSettingsComponent).componentInstance.mcpUrl).toBe(`${window.location.origin}/artemis/api/core/agent/mcp`);
            } finally {
                base.remove();
            }
        });

        it('offers a ready-to-copy command that uses the address and an environment variable for the token', () => {
            expect(component.mcpCommand).toBe(`claude mcp add --transport http artemis "${component.mcpUrl}" --header "Authorization: Bearer $ARTEMIS_TOKEN"`);
            expect(element().querySelector('[data-testid="agent-mcp-command"]')?.textContent).toBe(component.mcpCommand);
        });

        it('copies the address and the command with distinct labels', () => {
            const buttons = fixture.debugElement.queryAll(By.directive(CopyToClipboardButtonComponent)).map((button) => button.componentInstance as CopyToClipboardButtonComponent);

            expect(buttons.map((button) => button.copyText())).toEqual([component.mcpUrl, component.mcpCommand]);
            expect(buttons.map((button) => button.labelKey())).toEqual(['artemisApp.userSettings.agentTokens.mcp.copyUrl', 'artemisApp.userSettings.agentTokens.mcp.copyCommand']);
        });

        it('links to the documentation section on connecting through MCP', () => {
            const link = element().querySelector<HTMLAnchorElement>('[data-testid="agent-mcp-documentation-link"]');

            expect(link?.href).toBe('https://docs.artemis.tum.de/instructor/integrations/coding-agents#connect-through-mcp');
            expect(link?.target).toBe('_blank');
            expect(link?.rel).toContain('noopener');
        });
    });

    it('shows the translated label for a scope', () => {
        component.creating.set(true);
        fixture.detectChanges();

        const label = document.querySelector('label[for="agent-scope-competencies:write"]');
        expect(label?.textContent).toContain('artemisApp.userSettings.agentTokens.scopes.competencies_write');
    });
});
