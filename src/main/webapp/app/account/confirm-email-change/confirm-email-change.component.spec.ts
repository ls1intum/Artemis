/**
 * Vitest tests for ConfirmEmailChangeComponent.
 */
import { beforeEach, describe, expect, it, vi } from 'vitest';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { ActivatedRoute, provideRouter } from '@angular/router';
import { By } from '@angular/platform-browser';
import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, TestRequest, provideHttpClientTesting } from '@angular/common/http/testing';
import { TranslateService } from '@ngx-translate/core';
import { AccountService } from 'app/core/auth/account.service';
import { ConfirmEmailChangeComponent } from 'app/account/confirm-email-change/confirm-email-change.component';
import { SKIP_HTTP_ERROR_ALERT } from 'app/core/interceptor/errorhandler.interceptor';
import { MockActivatedRoute } from 'test/helpers/mocks/activated-route/mock-activated-route';
import { MockAccountService } from 'test/helpers/mocks/service/mock-account.service';
import { MockTranslateService } from 'test/helpers/mocks/service/mock-translate.service';

describe('ConfirmEmailChangeComponent', () => {
    let fixture: ComponentFixture<ConfirmEmailChangeComponent>;
    let accountService: AccountService;
    let httpMock: HttpTestingController;

    const confirmUrl = '/api/core/public/account/confirm-email-change';

    function setUp(queryParams: Record<string, string>) {
        TestBed.configureTestingModule({
            imports: [ConfirmEmailChangeComponent],
            providers: [
                provideRouter([]),
                { provide: ActivatedRoute, useValue: new MockActivatedRoute(queryParams) },
                { provide: AccountService, useClass: MockAccountService },
                { provide: TranslateService, useClass: MockTranslateService },
                provideHttpClient(),
                provideHttpClientTesting(),
            ],
        });
        accountService = TestBed.inject(AccountService);
        httpMock = TestBed.inject(HttpTestingController);
        fixture = TestBed.createComponent(ConfirmEmailChangeComponent);
        fixture.detectChanges();
    }

    function byTestId(testId: string) {
        return fixture.debugElement.query(By.css(`[data-testid="${testId}"]`));
    }

    function clickConfirm() {
        byTestId('confirm-email-change-button').query(By.css('button')).nativeElement.click();
        fixture.detectChanges();
    }

    const confirmRequest = (): TestRequest => httpMock.expectOne({ method: 'POST', url: confirmUrl });

    function respondWith(response: { completed: boolean; address: 'CURRENT' | 'NEW' }) {
        confirmRequest().flush(response);
        fixture.detectChanges();
    }

    function failWith(status: number, error: object | null = null) {
        confirmRequest().flush(error, { status, statusText: 'Error' });
        fixture.detectChanges();
    }

    beforeEach(() => {
        TestBed.resetTestingModule();
    });

    describe('with a complete link', () => {
        beforeEach(() => setUp({ keyId: 'id1', keySecret: 'secret1' }));

        it('should not send a request when the page loads', () => {
            httpMock.expectNone(confirmUrl);
            expect(fixture.componentInstance.state()).toBe('idle');
            expect(byTestId('confirm-email-change-button')).not.toBeNull();
            expect(byTestId('confirm-email-change-key-missing')).toBeNull();
        });

        it('should post the key from the link when the button is clicked', () => {
            clickConfirm();

            const { request } = confirmRequest();
            expect(request.body).toEqual({ keyId: 'id1', keySecret: 'secret1' });
            // the page shows failures itself
            expect(request.context.get(SKIP_HTTP_ERROR_ALERT)).toBe(true);
        });

        it('should show that the email was changed when both addresses are confirmed', () => {
            const identitySpy = vi.spyOn(accountService, 'identity');
            vi.spyOn(accountService, 'isAuthenticated').mockReturnValue(true);

            clickConfirm();
            respondWith({ completed: true, address: 'NEW' });

            expect(byTestId('confirm-email-change-completed')).not.toBeNull();
            expect(byTestId('confirm-email-change-button')).toBeNull();
            // a signed-in user gets the new email address
            expect(identitySpy).toHaveBeenCalledWith(true);
            // the account settings are on the profile page of the user settings
            expect(byTestId('confirm-email-change-settings-link').nativeElement.getAttribute('href')).toBe('/user-settings/profile');
        });

        it('should not reload the identity of a visitor who is not signed in', () => {
            const identitySpy = vi.spyOn(accountService, 'identity');
            vi.spyOn(accountService, 'isAuthenticated').mockReturnValue(false);

            clickConfirm();
            respondWith({ completed: true, address: 'CURRENT' });

            expect(byTestId('confirm-email-change-completed')).not.toBeNull();
            expect(identitySpy).not.toHaveBeenCalled();
        });

        it('should show that the other address is still missing', () => {
            clickConfirm();
            respondWith({ completed: false, address: 'CURRENT' });

            expect(byTestId('confirm-email-change-waiting')).not.toBeNull();
            expect(byTestId('confirm-email-change-completed')).toBeNull();
            expect(byTestId('confirm-email-change-button')).toBeNull();
        });

        it('should show that the link is invalid or expired', () => {
            clickConfirm();
            failWith(400, { errorKey: 'invalidEmailChangeKey' });

            expect(byTestId('confirm-email-change-invalid')).not.toBeNull();
            expect(byTestId('confirm-email-change-button')).toBeNull();
        });

        it('should show that the address is already in use', () => {
            clickConfirm();
            failWith(400, { errorKey: 'emailAlreadyUsed' });

            expect(byTestId('confirm-email-change-email-already-used')).not.toBeNull();
            expect(byTestId('confirm-email-change-button')).toBeNull();
        });

        it('should show a generic error and allow another attempt on other failures', () => {
            clickConfirm();
            failWith(429);

            expect(byTestId('confirm-email-change-error')).not.toBeNull();
            expect(byTestId('confirm-email-change-button')).not.toBeNull();

            clickConfirm();
            respondWith({ completed: false, address: 'NEW' });

            expect(byTestId('confirm-email-change-error')).toBeNull();
            expect(byTestId('confirm-email-change-waiting')).not.toBeNull();
        });

        it('should send only one request while one is running', () => {
            clickConfirm();
            fixture.componentInstance.confirm();

            // expectOne fails on a second request
            confirmRequest();
            expect(fixture.componentInstance.state()).toBe('running');
        });
    });

    describe('with an incomplete link', () => {
        it('should show an error and no button when the secret is missing', () => {
            setUp({ keyId: 'id1' });

            expect(byTestId('confirm-email-change-key-missing')).not.toBeNull();
            expect(byTestId('confirm-email-change-button')).toBeNull();
            fixture.componentInstance.confirm();
            httpMock.expectNone(confirmUrl);
        });
    });
});
