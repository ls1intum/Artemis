import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { AccountService } from 'app/core/auth/account.service';
import { of, throwError } from 'rxjs';
import { User } from 'app/account/user/user.model';
import { MockTranslateService } from 'test/helpers/mocks/service/mock-translate.service';
import { TranslateService } from '@ngx-translate/core';
import { AlertService } from 'app/foundation/service/alert.service';
import { provideHttpClient } from '@angular/common/http';
import { VcsAccessTokensSettingsComponent } from 'app/account/user/settings/credentials/vcs-access-tokens-settings/vcs-access-tokens-settings.component';

describe('VcsAccessTokensSettingsComponent', () => {
    let fixture: ComponentFixture<VcsAccessTokensSettingsComponent>;
    let comp: VcsAccessTokensSettingsComponent;

    let accountServiceMock: {
        getAuthenticationState: ReturnType<typeof vi.fn>;
        deleteUserVcsAccessToken: ReturnType<typeof vi.fn>;
    };
    const alertServiceMock = { error: vi.fn(), addAlert: vi.fn(), success: vi.fn() };
    let translateService: TranslateService;

    const token = 'initial-token';

    beforeEach(async () => {
        accountServiceMock = {
            getAuthenticationState: vi.fn(),
            deleteUserVcsAccessToken: vi.fn(),
        };

        await TestBed.configureTestingModule({
            imports: [],
            providers: [
                { provide: AccountService, useValue: accountServiceMock },
                { provide: TranslateService, useClass: MockTranslateService },
                { provide: AlertService, useValue: alertServiceMock },
                provideHttpClient(),
            ],
        }).compileComponents();
        fixture = TestBed.createComponent(VcsAccessTokensSettingsComponent);
        comp = fixture.componentInstance;

        translateService = TestBed.inject(TranslateService);
        translateService.use('en');

        accountServiceMock.getAuthenticationState.mockReturnValue(of({ id: 1, vcsAccessToken: token, vcsAccessTokenExpiryDate: '2027-01-01T11:20:00Z' } as User));
        accountServiceMock.deleteUserVcsAccessToken.mockReturnValue(of({}));
    });

    afterEach(() => {
        vi.restoreAllMocks();
        fixture.destroy();
        TestBed.resetTestingModule();
    });

    it('shows the masked token with copy and delete actions', () => {
        fixture.detectChanges();

        const table = fixture.nativeElement.querySelector('table') as HTMLTableElement;
        expect(table.querySelectorAll('th:not([aria-hidden])')).toHaveLength(3);
        expect(table.textContent).toContain('***************');
        expect(table.textContent).not.toContain(token);
        expect(table.querySelector('tbody td:last-child jhi-copy-to-clipboard-button')).not.toBeNull();
        expect(table.querySelector('#delete-vcs-token-button')).not.toBeNull();
    });

    it('shows an empty table without actions when no token is set', () => {
        accountServiceMock.getAuthenticationState.mockReturnValue(of({ id: 1 } as User));
        fixture.detectChanges();

        const table = fixture.nativeElement.querySelector('table') as HTMLTableElement;
        expect(table.querySelector('td')?.textContent).toContain('noTokenSet');
        expect(table.querySelector('button')).toBeNull();
    });

    it('removes the token from the table after successful deletion', () => {
        fixture.detectChanges();
        comp.deleteVcsAccessToken();
        fixture.detectChanges();

        expect(accountServiceMock.deleteUserVcsAccessToken).toHaveBeenCalledOnce();
        expect(fixture.nativeElement.querySelector('#delete-vcs-token-button')).toBeNull();
    });

    it('retains the token and reports a failed deletion', () => {
        accountServiceMock.deleteUserVcsAccessToken.mockReturnValue(throwError(() => new Error('Delete failed')));
        fixture.detectChanges();
        comp.deleteVcsAccessToken();
        fixture.detectChanges();

        expect(fixture.nativeElement.querySelector('#delete-vcs-token-button')).not.toBeNull();
        expect(alertServiceMock.error).toHaveBeenCalledWith('artemisApp.userSettings.vcsAccessTokensSettingsPage.deleteFailure');
    });
});
