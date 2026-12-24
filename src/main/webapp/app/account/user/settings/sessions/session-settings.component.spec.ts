import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { By } from '@angular/platform-browser';
import { TranslateService } from '@ngx-translate/core';
import { SessionSettingsComponent } from 'app/account/user/settings/sessions/session-settings.component';
import { UserSessionDTO } from 'app/account/user/settings/sessions/user-session-api.service';
import { LoginService } from 'app/core/login/login.service';
import { AlertService } from 'app/foundation/service/alert.service';
import { DeleteButtonDirective } from 'app/shared-ui/delete-dialog/directive/delete-button.directive';
import { MockTranslateService } from 'test/helpers/mocks/service/mock-translate.service';

const SESSIONS_URL = 'api/account/sessions';

const currentSession: UserSessionDTO = { id: 'current-session', createdAt: '2026-12-23T10:00:00Z', clientName: 'Mozilla Firefox, Windows', current: true };
const otherSession: UserSessionDTO = { id: 'other-session', createdAt: '2026-12-22T10:00:00Z', current: false };

describe('SessionSettingsComponent', () => {
    let fixture: ComponentFixture<SessionSettingsComponent>;
    let httpMock: HttpTestingController;
    let alertService: AlertService;
    const loginService = { logout: vi.fn() };

    beforeEach(async () => {
        TestBed.configureTestingModule({
            providers: [
                provideHttpClient(),
                provideHttpClientTesting(),
                { provide: TranslateService, useClass: MockTranslateService },
                { provide: LoginService, useValue: loginService },
            ],
        });
        httpMock = TestBed.inject(HttpTestingController);
        alertService = TestBed.inject(AlertService);
        vi.spyOn(alertService, 'error');
        vi.spyOn(alertService, 'success');
        fixture = TestBed.createComponent(SessionSettingsComponent);
        fixture.detectChanges();
    });

    afterEach(() => {
        httpMock.verify();
        vi.clearAllMocks();
    });

    async function answerSessions(sessions: UserSessionDTO[]) {
        httpMock.expectOne({ method: 'GET', url: SESSIONS_URL }).flush(sessions);
        await fixture.whenStable();
        fixture.detectChanges();
    }

    function rows(): HTMLElement[] {
        return Array.from(fixture.nativeElement.querySelectorAll('[data-testid="session-row"]'));
    }

    function confirm(testId: string) {
        fixture.debugElement
            .query(By.css(`[data-testid="${testId}"]`))
            .injector.get(DeleteButtonDirective)
            .delete.emit({});
    }

    it('shows the sessions and offers to end only the other ones', async () => {
        await answerSessions([currentSession, otherSession]);

        expect(rows()).toHaveLength(2);
        expect(rows()[0].textContent).toContain('Mozilla Firefox, Windows');
        expect(rows()[0].querySelector('[data-testid="current-session"]')).not.toBeNull();
        expect(rows()[0].querySelector('[data-testid="end-session-button"]')).toBeNull();
        expect(rows()[1].textContent).toContain('artemisApp.userSettings.sessions.unknownClient');
        // Without a label of its own, the delete button directive names every one of these buttons "End Now".
        const endButton = rows()[1].querySelector('[data-testid="end-session-button"]');
        expect(endButton?.getAttribute('aria-label')).toContain('artemisApp.userSettings.sessions.endLabel');
        const endAllButton = fixture.nativeElement.querySelector('[data-testid="end-all-sessions-button"]');
        expect(endAllButton.getAttribute('aria-label')).toBe('artemisApp.userSettings.sessions.endAll');
    });

    it('tells the user that the sessions could not be loaded', async () => {
        httpMock.expectOne({ method: 'GET', url: SESSIONS_URL }).flush(null, { status: 500, statusText: 'Server Error' });
        await fixture.whenStable();
        fixture.detectChanges();

        expect(rows()).toHaveLength(0);
        expect(fixture.nativeElement.textContent).toContain('artemisApp.userSettings.sessions.loadFailure');
    });

    it('ends one session and loads the remaining ones', async () => {
        await answerSessions([currentSession, otherSession]);

        confirm('end-session-button');
        httpMock.expectOne({ method: 'DELETE', url: `${SESSIONS_URL}/other-session` }).flush(null);
        await vi.waitFor(() => expect(alertService.success).toHaveBeenCalledWith('artemisApp.userSettings.sessions.endSuccess'));
        fixture.detectChanges();
        await answerSessions([currentSession]);

        expect(rows()).toHaveLength(1);
        expect(loginService.logout).not.toHaveBeenCalled();
    });

    it('reports a session that could not be ended and refreshes the list', async () => {
        await answerSessions([currentSession, otherSession]);

        confirm('end-session-button');
        httpMock.expectOne({ method: 'DELETE', url: `${SESSIONS_URL}/other-session` }).flush(null, { status: 404, statusText: 'Not Found' });
        await vi.waitFor(() => expect(alertService.error).toHaveBeenCalledWith('artemisApp.userSettings.sessions.endFailure'));
        fixture.detectChanges();
        await answerSessions([currentSession]);

        expect(rows()).toHaveLength(1);
    });

    it('signs out this browser after ending all sessions', async () => {
        await answerSessions([currentSession, otherSession]);

        confirm('end-all-sessions-button');
        httpMock.expectOne({ method: 'DELETE', url: SESSIONS_URL }).flush(null);

        await vi.waitFor(() => expect(loginService.logout).toHaveBeenCalledExactlyOnceWith(true));
    });

    it('leaves the report of a failure to the general alert if there is one', async () => {
        await answerSessions([currentSession]);
        vi.mocked(alertService.error).mockClear();

        confirm('end-all-sessions-button');
        httpMock.expectOne({ method: 'DELETE', url: SESSIONS_URL }).error(new ProgressEvent('error'));
        await fixture.whenStable();

        expect(alertService.error).not.toHaveBeenCalled();
        expect(loginService.logout).not.toHaveBeenCalled();
    });

    it('stays signed in when ending all sessions failed', async () => {
        await answerSessions([currentSession]);

        confirm('end-all-sessions-button');
        httpMock.expectOne({ method: 'DELETE', url: SESSIONS_URL }).flush(null, { status: 500, statusText: 'Server Error' });

        await vi.waitFor(() => expect(alertService.error).toHaveBeenCalledWith('artemisApp.userSettings.sessions.endAllFailure'));
        expect(loginService.logout).not.toHaveBeenCalled();
    });
});
