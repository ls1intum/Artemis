import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { WritableSignal, signal } from '@angular/core';
import { AccountService } from 'app/core/auth/account.service';
import { of, throwError } from 'rxjs';
import { User } from 'app/account/user/user.model';
import { MockTranslateService } from 'test/helpers/mocks/service/mock-translate.service';
import { TranslateService } from '@ngx-translate/core';
import { AlertService } from 'app/foundation/service/alert.service';
import { provideHttpClient } from '@angular/common/http';
import { PersonalVcsTokenSettingsComponent } from 'app/account/user/settings/credentials/personal-vcs-token-settings/personal-vcs-token-settings.component';

describe('PersonalVcsTokenSettingsComponent', () => {
    let fixture: ComponentFixture<PersonalVcsTokenSettingsComponent>;
    let comp: PersonalVcsTokenSettingsComponent;

    let accountServiceMock: {
        userIdentity: WritableSignal<User | undefined>;
        deleteUserVcsAccessToken: ReturnType<typeof vi.fn>;
    };
    const alertServiceMock = { error: vi.fn(), addAlert: vi.fn(), success: vi.fn() };
    const expiryDate = '2030-01-01T12:00:00Z';

    beforeEach(async () => {
        vi.clearAllMocks();
        accountServiceMock = {
            userIdentity: signal<User | undefined>(undefined),
            deleteUserVcsAccessToken: vi.fn(),
        };

        await TestBed.configureTestingModule({
            providers: [
                { provide: AccountService, useValue: accountServiceMock },
                { provide: TranslateService, useClass: MockTranslateService },
                { provide: AlertService, useValue: alertServiceMock },
                provideHttpClient(),
            ],
        }).compileComponents();
        fixture = TestBed.createComponent(PersonalVcsTokenSettingsComponent);
        comp = fixture.componentInstance;
        TestBed.inject(TranslateService).use('en');

        accountServiceMock.userIdentity.set({ id: 1, vcsAccessTokenExpiryDate: expiryDate } as User);
        accountServiceMock.deleteUserVcsAccessToken.mockReturnValue(of(undefined));
    });

    afterEach(() => {
        vi.restoreAllMocks();
        fixture.destroy();
        TestBed.resetTestingModule();
    });

    function render() {
        fixture.detectChanges();
        return fixture.nativeElement as HTMLElement;
    }

    it('shows the deprecation notice, masked token, and delete button for an existing personal token', () => {
        const element = render();

        expect(comp.hasPersonalToken()).toBe(true);
        expect(element.querySelector('[data-testid="vcs-token-deprecation-notice"]')).not.toBeNull();
        expect(element.querySelector('table')).not.toBeNull();
        expect(element.textContent).toContain('***************');
        expect(element.querySelector('#delete-vcs-token-button')).not.toBeNull();
        expect(element.querySelector('jhi-copy-to-clipboard-button')).toBeNull();
    });

    it('shows an expired personal token so it can still be revoked', () => {
        accountServiceMock.userIdentity.set({ id: 1, vcsAccessTokenExpiryDate: '2001-01-01T12:00:00Z' } as User);
        const element = render();

        expect(comp.hasPersonalToken()).toBe(true);
        expect(element.querySelector('#delete-vcs-token-button')).not.toBeNull();
    });

    it('shows an empty table without actions when no personal token exists', () => {
        accountServiceMock.userIdentity.set({ id: 1 } as User);
        const element = render();

        expect(comp.hasPersonalToken()).toBe(false);
        expect(element.querySelector('[data-testid="vcs-token-deprecation-notice"]')).not.toBeNull();
        expect(element.querySelector('table')).not.toBeNull();
        expect(element.querySelector('#delete-vcs-token-button')).toBeNull();
        expect(element.innerHTML).toContain('artemisApp.userSettings.vcsAccessTokensSettingsPage.noTokenSet');
    });

    it('does not offer a way to create a personal token', () => {
        const element = render();

        expect(element.querySelector('#add-new-token-button')).toBeNull();
        expect(element.querySelector('#create-vcs-token-button')).toBeNull();
        expect(element.querySelector('tumaet-ui-date-picker')).toBeNull();
    });

    it('revokes a personal token and hides it afterwards', () => {
        const element = render();

        accountServiceMock.deleteUserVcsAccessToken.mockImplementation(() => {
            accountServiceMock.userIdentity.set({ ...accountServiceMock.userIdentity(), vcsAccessTokenExpiryDate: undefined } as User);
            return of(undefined);
        });

        comp.deleteVcsAccessToken();
        fixture.detectChanges();

        expect(accountServiceMock.deleteUserVcsAccessToken).toHaveBeenCalledOnce();
        expect(alertServiceMock.success).toHaveBeenCalledWith('artemisApp.userSettings.vcsAccessTokensSettingsPage.deleteSuccess');
        expect(comp.currentUser()!.vcsAccessTokenExpiryDate).toBeUndefined();
        expect(comp.hasPersonalToken()).toBe(false);
        expect(element.querySelector('#delete-vcs-token-button')).toBeNull();
    });

    it('keeps the personal token and reports a failed revocation', () => {
        accountServiceMock.deleteUserVcsAccessToken.mockReturnValue(throwError(() => new Error('Internal Server error')));
        render();

        comp.deleteVcsAccessToken();

        expect(accountServiceMock.deleteUserVcsAccessToken).toHaveBeenCalledOnce();
        expect(alertServiceMock.error).toHaveBeenCalledWith('artemisApp.userSettings.vcsAccessTokensSettingsPage.deleteFailure');
        expect(comp.hasPersonalToken()).toBe(true);
    });

    it('hides the token once the account service clears the expiry date', () => {
        render();

        accountServiceMock.userIdentity.set({ ...accountServiceMock.userIdentity(), vcsAccessTokenExpiryDate: undefined } as User);

        expect(comp.hasPersonalToken()).toBe(false);
    });
});
