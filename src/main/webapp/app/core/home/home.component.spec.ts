import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { NgModel } from '@angular/forms';
import { By } from '@angular/platform-browser';
import { HomeComponent } from './home.component';
import { AccountService } from 'app/core/auth/account.service';
import { User } from 'app/account/user/user.model';
import { LoginService, SignInCancelledError, SignOutPendingError } from 'app/core/login/login.service';
import { ProfileService } from 'app/core/layouts/profiles/shared/profile.service';
import { EventManager } from 'app/foundation/service/event-manager.service';
import { AlertService } from 'app/foundation/service/alert.service';
import { TranslateService } from '@ngx-translate/core';
import { WebauthnService } from 'app/account/user/settings/credentials/passkey-settings/webauthn.service';
import { WebauthnApiService } from 'app/account/user/settings/credentials/passkey-settings/webauthn-api.service';
import { MockComponent, MockDirective, MockProvider } from 'ng-mocks';
import { MockAccountService } from 'test/helpers/mocks/service/mock-account.service';
import { ActivatedRoute, Router } from '@angular/router';
import { MockTranslateService } from 'test/helpers/mocks/service/mock-translate.service';
import { HttpTestingController, TestRequest, provideHttpClientTesting } from '@angular/common/http/testing';
import { HttpErrorResponse, provideHttpClient } from '@angular/common/http';
import { MockRouterLinkDirective } from 'test/helpers/mocks/directive/mock-router-link.directive';
import { MockProfileService } from 'test/helpers/mocks/service/mock-profile.service';
import { Subject, of } from 'rxjs';
import { MockRouter } from 'test/helpers/mocks/mock-router';
import { Saml2LoginComponent } from './saml2-login/saml2-login.component';
import { RouterLink } from '@angular/router';
import { TumAetUiButtonComponent } from '@tumaet/ui-angular/button';
import { TumAetUiCheckboxComponent } from '@tumaet/ui-angular/checkbox';
import { TumAetUiInputDirective } from '@tumaet/ui-angular/input';
import { TumAetUiMessageComponent } from '@tumaet/ui-angular/message';

describe('HomeComponent', () => {
    const originalPublicKeyCredential = Object.getOwnPropertyDescriptor(window, 'PublicKeyCredential');
    let component: HomeComponent;
    let fixture: ComponentFixture<HomeComponent>;
    let loginService: LoginService;
    let webauthnService: WebauthnService;
    let httpMock: HttpTestingController;
    let translateService: TranslateService;

    let router: MockRouter;

    const route = {
        data: of({}),
        children: [],
        queryParams: of({}),
    } as any as ActivatedRoute;

    beforeEach(async () => {
        router = new MockRouter();
        router.setUrl('');

        await TestBed.configureTestingModule({
            providers: [
                { provide: AccountService, useClass: MockAccountService },
                { provide: ActivatedRoute, useValue: route },
                { provide: Router, useValue: router },
                { provide: ProfileService, useClass: MockProfileService },
                { provide: TranslateService, useClass: MockTranslateService },
                MockProvider(LoginService),
                MockProvider(EventManager),
                MockProvider(AlertService),
                MockProvider(WebauthnService),
                MockProvider(WebauthnApiService),
                provideHttpClient(),
                provideHttpClientTesting(),
            ],
        })
            .overrideComponent(HomeComponent, {
                remove: {
                    imports: [Saml2LoginComponent, RouterLink, TumAetUiButtonComponent, TumAetUiInputDirective, TumAetUiCheckboxComponent, TumAetUiMessageComponent],
                },
                add: {
                    imports: [
                        MockComponent(Saml2LoginComponent),
                        MockRouterLinkDirective,
                        MockComponent(TumAetUiButtonComponent),
                        MockDirective(TumAetUiInputDirective),
                        MockComponent(TumAetUiCheckboxComponent),
                        MockComponent(TumAetUiMessageComponent),
                    ],
                },
            })
            .compileComponents();

        fixture = TestBed.createComponent(HomeComponent);
        component = fixture.componentInstance;
        loginService = TestBed.inject(LoginService);
        webauthnService = TestBed.inject(WebauthnService);
        httpMock = TestBed.inject(HttpTestingController);
        translateService = TestBed.inject(TranslateService);

        // Replace the mock property with a real Subject before detectChanges triggers the subscription
        (translateService as any).onLangChange = new Subject<any>();

        fixture.detectChanges();
    });

    afterEach(() => {
        vi.restoreAllMocks();
        // Several specs replace the global; an assignment is not undone by restoring the mocks.
        if (originalPublicKeyCredential) {
            Object.defineProperty(window, 'PublicKeyCredential', originalPublicKeyCredential);
        } else {
            delete (window as any).PublicKeyCredential;
        }
    });

    it('should create the component', () => {
        expect(component).toBeTruthy();
    });

    it('should show the form again when the session ends after the page was created while signed in', async () => {
        const accountService = TestBed.inject(AccountService);
        const wrapper = (fixture.nativeElement as HTMLElement).firstElementChild as HTMLElement;
        const prefillSpy = vi.spyOn(component as any, 'prefillPasskeysIfPossible').mockResolvedValue(undefined);
        accountService.userIdentity.set({ id: 99, login: 'admin' } as User);
        await fixture.whenStable();
        fixture.detectChanges();
        expect(component.account()).toBeDefined();
        expect(component.loading()).toBe(true);
        expect(wrapper.hidden).toBe(true);
        expect(prefillSpy).not.toHaveBeenCalled();

        accountService.userIdentity.set(undefined);
        await fixture.whenStable();
        fixture.detectChanges();

        expect(component.account()).toBeUndefined();
        expect(component.loading()).toBe(false);
        expect(wrapper.hidden).toBe(false);
        expect(prefillSpy).toHaveBeenCalledOnce();
    });

    it('should initialize with profile info and prefilled username', () => {
        expect(component.username).toBe('prefilledUsername');
        expect(component.isPasskeyEnabled()).toBe(false);
    });

    it('should place the password field before the reset link in keyboard order', () => {
        component.currentStage.set(2);
        component.loginMethod.set('PASSWORD');
        fixture.detectChanges();

        const passwordInput = fixture.nativeElement.querySelector('#password') as HTMLInputElement;
        const resetLink = fixture.nativeElement.querySelector('a[routerLink="/account/reset/request"]') as HTMLAnchorElement;
        expect(passwordInput.compareDocumentPosition(resetLink) & Node.DOCUMENT_POSITION_FOLLOWING).toBeTruthy();
    });

    it('should validate identifier length and pattern correctly', () => {
        component.username = 'validUser';
        component.checkIdentifierValidity();
        expect(component.isIdentifierValid()).toBe(true);

        component.username = 'abc';
        component.checkIdentifierValidity();
        expect(component.isIdentifierValid()).toBe(false);
    });

    it.each(['pwreset+6139@mailpit.local', 'student+tag@example.org'])('should accept an email independently of the configured username pattern: %s', (email) => {
        component.usernameRegexPattern.set(/^[a-z]{7}$/);
        component.username = email;
        component.checkIdentifierValidity();

        expect(component.isIdentifierValid()).toBe(true);
        component.onContinue();
        const req = httpMock.expectOne((request) => request.url === 'api/core/public/login-options');
        expect(req.request.params.get('usernameOrEmail')).toBe(email);
        expect(req.request.urlWithParams).toContain('%2B');
        req.flush({ loginMethod: 'PASSWORD' });
        expect(component.currentStage()).toBe(2);
    });

    it.each(['user+tag', 'abc', 'user+tag@', 'user+tag@@example.org', 'user name@example.org', "o'brien+tag@example.org"])(
        'should reject invalid identifiers without looking up login options: %s',
        (identifier) => {
            component.username = identifier;
            component.checkIdentifierValidity();
            expect(component.isIdentifierValid()).toBe(false);
            component.onContinue();
            httpMock.expectNone((request) => request.url === 'api/core/public/login-options');
            expect(component.currentStage()).toBe(1);
        },
    );

    it('should accept a plus-address in the rendered identifier form', async () => {
        component.usernameRegexPattern.set(/^[a-z]{7}$/);
        const input = fixture.debugElement.query(By.css('#username'));
        input.nativeElement.value = 'pwreset+6139@mailpit.local';
        input.nativeElement.dispatchEvent(new Event('input'));
        await fixture.whenStable();
        fixture.detectChanges();

        expect(component.isIdentifierValid()).toBe(true);
        expect(input.injector.get(NgModel).valid).toBe(true);
        expect(fixture.debugElement.query(By.directive(TumAetUiButtonComponent)).componentInstance.disabled()).toBe(false);
    });

    it.each(['user@dept_name', 'user@@department'])('should retain configured username support for @ identifiers: %s', async (identifier) => {
        const input = fixture.debugElement.query(By.css('#username'));
        input.nativeElement.value = identifier;
        input.nativeElement.dispatchEvent(new Event('input'));
        await fixture.whenStable();
        fixture.detectChanges();

        expect(component.isIdentifierValid()).toBe(true);
        expect(input.injector.get(NgModel).valid).toBe(true);
        expect(fixture.debugElement.query(By.directive(TumAetUiButtonComponent)).componentInstance.disabled()).toBe(false);
        component.onContinue();
        const req = httpMock.expectOne((request) => request.url === 'api/core/public/login-options');
        expect(req.request.params.get('usernameOrEmail')).toBe(identifier);
        req.flush({ loginMethod: 'PASSWORD' });
        expect(component.currentStage()).toBe(2);
    });

    it('should apply the server email grammar to the rendered form', async () => {
        const input = fixture.debugElement.query(By.css('#username'));
        input.nativeElement.value = "o'brien+tag@example.org";
        input.nativeElement.dispatchEvent(new Event('input'));
        await fixture.whenStable();
        fixture.detectChanges();

        expect(component.isIdentifierValid()).toBe(false);
        expect(input.injector.get(NgModel).valid).toBe(false);
        expect(fixture.debugElement.query(By.directive(TumAetUiButtonComponent)).componentInstance.disabled()).toBe(true);
    });

    it('should keep the configured pattern for usernames', () => {
        component.usernameRegexPattern.set(/^[a-z]{7}$/);
        component.username = 'validid';
        component.checkIdentifierValidity();
        expect(component.isIdentifierValid()).toBe(true);
        component.username = 'validUser';
        component.checkIdentifierValidity();
        expect(component.isIdentifierValid()).toBe(false);
    });

    it('should reset stage state when goBack is triggered', () => {
        component.currentStage.set(2);
        component.password = 'somePassword';

        component.goBack();

        expect(component.currentStage()).toBe(1);
        expect(component.password).toBe('');
    });

    describe('onContinue', () => {
        it('should advance to Stage 2 and resolve PASSWORD method with explicit IdP name', () => {
            component.username = 'testUser';
            vi.spyOn(component, 'isIdentifierValid').mockReturnValue(true);

            component.onContinue();
            expect(component.isCheckingIdentifier()).toBe(true);

            const req = httpMock.expectOne('api/core/public/login-options?usernameOrEmail=testUser');
            expect(req.request.method).toBe('GET');
            req.flush({ loginMethod: 'PASSWORD', idpName: 'Custom Identity Provider' });

            expect(component.isCheckingIdentifier()).toBe(false);
            expect(component.loginMethod()).toBe('PASSWORD');
            expect(component.externalIdpName()).toBe('Custom Identity Provider');
            expect(component.currentStage()).toBe(2);
            expect(component.authenticationError()).toBe(false);
        });

        it.each([
            ['the login options load', (req: TestRequest) => req.flush({ loginMethod: 'PASSWORD', idpName: 'Custom Identity Provider' })],
            ['the login options fail', (req: TestRequest) => req.flush(null, { status: 500, statusText: 'Internal Server Error' })],
        ])('should clear the errors of the previous attempt when %s', (_, respond) => {
            component.authenticationUnavailable.set(true);
            component.authenticationError.set(true);
            component.goBack();
            component.username = 'otherUser';
            vi.spyOn(component, 'isIdentifierValid').mockReturnValue(true);

            component.onContinue();
            respond(httpMock.expectOne('api/core/public/login-options?usernameOrEmail=otherUser'));

            expect(component.authenticationUnavailable()).toBe(false);
            expect(component.authenticationError()).toBe(false);
        });

        it('should use dynamic fallback translation when the server returns an empty or null idpName', () => {
            vi.spyOn(translateService, 'instant').mockReturnValue('University Credentials');
            component.username = 'oidcUser';
            vi.spyOn(component, 'isIdentifierValid').mockReturnValue(true);

            component.onContinue();

            const req = httpMock.expectOne('api/core/public/login-options?usernameOrEmail=oidcUser');
            req.flush({ loginMethod: 'OIDC', idpName: null });

            expect(component.loginMethod()).toBe('OIDC');
            expect(translateService.instant).toHaveBeenCalledWith('home.login.form.universityCredentials');
            expect(component.externalIdpName()).toBe('University Credentials');
            expect(component['isUsingFallbackIdpName']).toBe(true);
        });

        it('should accurately process SAML2 login option criteria from server configuration', () => {
            component.username = 'samlUser';
            vi.spyOn(component, 'isIdentifierValid').mockReturnValue(true);

            component.onContinue();

            const req = httpMock.expectOne('api/core/public/login-options?usernameOrEmail=samlUser');
            req.flush({ loginMethod: 'SAML2', idpName: 'SAML Provider' });

            expect(component.loginMethod()).toBe('SAML2');
            expect(component.currentStage()).toBe(2);
        });

        it('should default loginMethod to PASSWORD if server returns an unexpected method option', () => {
            component.username = 'invalidMethodUser';
            vi.spyOn(component, 'isIdentifierValid').mockReturnValue(true);

            component.onContinue();

            const req = httpMock.expectOne('api/core/public/login-options?usernameOrEmail=invalidMethodUser');
            req.flush({ loginMethod: 'UNKNOWN_JUNK_METHOD_STRING', idpName: 'Fallback Provider' });

            expect(component.loginMethod()).toBe('PASSWORD');
            expect(component.currentStage()).toBe(2);
        });

        it('should default smoothly to PASSWORD layout options upon generic HTTP failure status', () => {
            component.username = 'networkErrorUser';
            vi.spyOn(component, 'isIdentifierValid').mockReturnValue(true);

            component.onContinue();

            const req = httpMock.expectOne('api/core/public/login-options?usernameOrEmail=networkErrorUser');
            req.error(new ProgressEvent('Network error'));

            expect(component.isCheckingIdentifier()).toBe(false);
            expect(component.loginMethod()).toBe('PASSWORD');
            expect(component.externalIdpName()).toBeNull();
            expect(component.currentStage()).toBe(2);
        });
    });

    describe('Language Translation Synchronization', () => {
        it('should re-translate university credentials dynamically upon language change event if active', () => {
            vi.spyOn(translateService, 'instant').mockImplementation((key) => {
                if (key === 'home.login.form.universityCredentials') return 'Universitäre Zugangsdaten';
                return '';
            });
            component['isUsingFallbackIdpName'] = true;

            (translateService.onLangChange as Subject<any>).next({ lang: 'de' });

            expect(translateService.instant).toHaveBeenCalledWith('home.login.form.universityCredentials');
            expect(component.externalIdpName()).toBe('Universitäre Zugangsdaten');
        });
    });

    describe('Traditional Password Login', () => {
        it('should handle successful login', async () => {
            const loginSpy = vi.spyOn(loginService, 'login').mockResolvedValue(undefined);
            const handleLoginSuccessSpy = vi.spyOn(component as any, 'handleLoginSuccess').mockImplementation(() => {});

            component.username = 'testUser';
            component.password = 'password123';
            component.rememberMe = true;

            await component.login();
            await fixture.whenStable();

            expect(component.isSubmittingLogin()).toBe(false);
            expect(loginSpy).toHaveBeenCalledWith(
                {
                    username: 'testUser',
                    password: 'password123',
                    rememberMe: true,
                },
                expect.any(AbortSignal),
            );
            expect(handleLoginSuccessSpy).toHaveBeenCalled();
            expect(component.authenticationError()).toBe(false);
        });

        it('should cancel a sign-in that still waits when the page is left, and show no error for it', async () => {
            const loginSpy = vi.spyOn(loginService, 'login').mockRejectedValue(new SignInCancelledError());
            component.username = 'testUser';
            component.password = 'password123';

            component.login();
            const signal = loginSpy.mock.calls[0][1]!;
            expect(signal.aborted).toBe(false);
            component.ngOnDestroy();
            await fixture.whenStable();

            expect(signal.aborted).toBe(true);
            expect(component.authenticationError()).toBe(false);
        });

        it('should cancel a sign-in that still waits when the user goes back to change the identifier', async () => {
            const loginSpy = vi.spyOn(loginService, 'login').mockReturnValue(new Promise<void>(() => {}));
            component.username = 'testUser';
            component.password = 'password123';

            component.login();
            const signal = loginSpy.mock.calls[0][1]!;
            component.goBack();

            expect(signal.aborted).toBe(true);
        });

        it('should cancel a selected passkey that still waits for a sign-out when the user goes back, and offer the passkey autofill again', () => {
            const stopSpy = vi.spyOn(webauthnService, 'stopConditionalMediation');
            const prefillSpy = vi.spyOn(component, 'prefillPasskeysIfPossible').mockResolvedValue(undefined);
            component.currentStage.set(2);

            component.goBack();

            // Stopping aborts the signal the passkey waits with, so it sends no credential once the sign-out has its answer.
            expect(stopSpy).toHaveBeenCalledOnce();
            expect(prefillSpy).toHaveBeenCalledOnce();
            expect(stopSpy.mock.invocationCallOrder[0]).toBeLessThan(prefillSpy.mock.invocationCallOrder[0]);
        });

        it('should keep submitting while a newer sign-in runs, although the one it replaced ended', async () => {
            let cancelFirst!: (error: unknown) => void;
            vi.spyOn(loginService, 'login')
                .mockReturnValueOnce(new Promise<void>((_, reject) => (cancelFirst = reject)))
                .mockReturnValueOnce(new Promise<void>(() => {}));
            component.username = 'testUser';
            component.password = 'password123';

            component.login();
            component.login();
            cancelFirst(new SignInCancelledError());
            await fixture.whenStable();

            expect(component.isSubmittingLogin()).toBe(true);
            expect(component.authenticationError()).toBe(false);
        });

        it('should say that the user can try again if a sign-out still had no answer, instead of reporting wrong credentials', async () => {
            vi.spyOn(loginService, 'login').mockRejectedValue(new SignOutPendingError());
            const alertSpy = vi.spyOn(TestBed.inject(AlertService), 'error');
            component.username = 'testUser';
            component.password = 'password123';

            component.login();
            await fixture.whenStable();

            expect(component.authenticationError()).toBe(false);
            expect(alertSpy).toHaveBeenCalledWith('login.messages.error.signOutPending');
            expect(component.isSubmittingLogin()).toBe(false);
        });

        it('should handle failed login', async () => {
            vi.spyOn(loginService, 'login').mockRejectedValue(new Error('Login failed'));

            component.username = 'testUser';
            component.password = 'wrongPassword';

            await component.login();
            await fixture.whenStable();

            expect(component.isSubmittingLogin()).toBe(false);
            expect(component.authenticationError()).toBe(true);
        });

        it('should not blame the password when the server could not check it', async () => {
            vi.spyOn(loginService, 'login').mockRejectedValue(new HttpErrorResponse({ status: 503, statusText: 'Service Unavailable' }));

            component.username = 'testUser';
            component.password = 'correctPassword';

            await component.login();
            await fixture.whenStable();

            expect(component.authenticationError()).toBe(false);
            expect(component.authenticationUnavailable()).toBe(true);
        });

        it('should blame the credentials when the server refused them', async () => {
            vi.spyOn(loginService, 'login').mockRejectedValue(new HttpErrorResponse({ status: 401, statusText: 'Unauthorized' }));

            await component.login();
            await fixture.whenStable();

            expect(component.authenticationError()).toBe(true);
            expect(component.authenticationUnavailable()).toBe(false);
        });

        it('should set and reset isSubmittingLogin flag', async () => {
            const loginSpy = vi.spyOn(loginService, 'login').mockResolvedValue(undefined);
            vi.spyOn(component as any, 'handleLoginSuccess').mockImplementation(() => {});

            component.username = 'testUser';
            component.password = 'password123';

            const loginPromise = component.login();
            expect(component.isSubmittingLogin()).toBe(true);

            await loginPromise;
            await fixture.whenStable();
            expect(component.isSubmittingLogin()).toBe(false);
            expect(loginSpy).toHaveBeenCalled();
        });
    });

    describe('loginWithPasskey', () => {
        it('should handle login success', async () => {
            const loginWithPasskeySpy = vi.spyOn(webauthnService, 'loginWithPasskey').mockResolvedValue(undefined);
            const handleLoginSuccessSpy = vi.spyOn(component as any, 'handleLoginSuccess').mockImplementation(() => {});

            await component.loginWithPasskey();

            expect(loginWithPasskeySpy).toHaveBeenCalledOnce();
            expect(handleLoginSuccessSpy).toHaveBeenCalledOnce();
        });

        it('should restart passkey autofill after user aborts passkey login', async () => {
            const cancellationError = new DOMException('User cancelled', 'NotAllowedError');
            vi.spyOn(webauthnService, 'loginWithPasskey').mockRejectedValue(cancellationError);
            const prefillPasskeysSpy = vi.spyOn(component, 'prefillPasskeysIfPossible').mockResolvedValue(undefined);
            const handleLoginSuccessSpy = vi.spyOn(component as any, 'handleLoginSuccess').mockImplementation(() => {});

            await expect(component.loginWithPasskey()).resolves.toBeUndefined();

            expect(prefillPasskeysSpy).toHaveBeenCalledOnce();
            expect(handleLoginSuccessSpy).not.toHaveBeenCalled();
        });

        it('should rethrow non-abort passkey login errors', async () => {
            const networkError = new Error('Network error');
            vi.spyOn(webauthnService, 'loginWithPasskey').mockRejectedValue(networkError);
            const prefillPasskeysSpy = vi.spyOn(component, 'prefillPasskeysIfPossible').mockResolvedValue(undefined);
            const handleLoginSuccessSpy = vi.spyOn(component as any, 'handleLoginSuccess').mockImplementation(() => {});

            await expect(component.loginWithPasskey()).rejects.toThrow(networkError);

            expect(prefillPasskeysSpy).not.toHaveBeenCalled();
            expect(handleLoginSuccessSpy).not.toHaveBeenCalled();
        });
    });

    describe('loginWithOidc', () => {
        it('should handle initiation of OIDC login with rememberMe true without triggering handleLoginSuccess', async () => {
            const loginOidcSpy = vi.spyOn(loginService, 'loginOIDC').mockResolvedValue(undefined);
            const handleLoginSuccessSpy = vi.spyOn(component as any, 'handleLoginSuccess').mockImplementation(() => {});

            component.rememberMe = true;

            component.loginWithOidc();
            await fixture.whenStable();

            expect(loginOidcSpy).toHaveBeenCalledWith(true, expect.any(AbortSignal));
            // OIDC redirect happens external, so handleLoginSuccess is NOT called immediately
            expect(handleLoginSuccessSpy).not.toHaveBeenCalled();
            expect(component.authenticationError()).toBe(false);
        });

        it('should handle initiation of OIDC login with rememberMe false', async () => {
            const loginOidcSpy = vi.spyOn(loginService, 'loginOIDC').mockResolvedValue(undefined);
            const handleLoginSuccessSpy = vi.spyOn(component as any, 'handleLoginSuccess').mockImplementation(() => {});

            component.rememberMe = false;

            component.loginWithOidc();
            await fixture.whenStable();

            expect(loginOidcSpy).toHaveBeenCalledWith(false, expect.any(AbortSignal));
            expect(handleLoginSuccessSpy).not.toHaveBeenCalled();
            expect(component.authenticationError()).toBe(false);
        });

        it('should handle failed OIDC login', async () => {
            vi.spyOn(loginService, 'loginOIDC').mockRejectedValue(new Error('OIDC failed'));

            component.loginWithOidc();
            await fixture.whenStable();

            expect(component.authenticationError()).toBe(true);
            expect(component.isSubmittingLogin()).toBe(false);
        });

        it('should execute template branch for loading icon', async () => {
            // Enable isOidcEnabled flag
            component.currentStage.set(2);
            component.loginMethod.set('OIDC');

            // Mock loginOIDC
            let resolveLogin: () => void = () => {};
            const pendingPromise = new Promise<void>((resolve) => {
                resolveLogin = resolve;
            });
            vi.spyOn(loginService, 'loginOIDC').mockReturnValue(pendingPromise);
            vi.spyOn(component as any, 'handleLoginSuccess').mockImplementation(() => {});

            component.loginWithOidc();
            fixture.detectChanges();

            // Verify that login button is rendered
            expect(component.isSubmittingLogin()).toBe(true);
            const button = fixture.nativeElement.querySelector('#oidc-login-button');
            expect(button).toBeTruthy();

            // Clean
            resolveLogin();
            fixture.detectChanges();
        });
    });

    describe('bfcache pageshow navigation', () => {
        it('should reset loading state when page is restored from browser cache', () => {
            component.isSubmittingLogin.set(true);
            component.isCheckingIdentifier.set(true);

            // Dispatch persisted pageshow event simulating Back button navigation
            const event = new PageTransitionEvent('pageshow', { persisted: true });
            window.dispatchEvent(event);

            expect(component.isSubmittingLogin()).toBe(false);
            expect(component.isCheckingIdentifier()).toBe(false);
        });
    });

    describe('prefillPasskeysIfPossible', () => {
        it('should call startConditionalMediation if passkey is enabled and conditional mediation is available', async () => {
            component.isPasskeyEnabled.set(true);
            const startSpy = vi.spyOn(webauthnService, 'startConditionalMediation');
            (window as any).PublicKeyCredential = {
                isConditionalMediationAvailable: vi.fn().mockResolvedValue(true),
            };

            await component.prefillPasskeysIfPossible();

            expect(window.PublicKeyCredential!.isConditionalMediationAvailable).toHaveBeenCalledOnce();
            expect(startSpy).toHaveBeenCalledOnce();
            expect(startSpy).toHaveBeenCalledWith(expect.any(Function), expect.any(Function));
        });

        it('should not start conditional mediation when the user signed in during the capability check', async () => {
            component.isPasskeyEnabled.set(true);
            const startSpy = vi.spyOn(webauthnService, 'startConditionalMediation');
            let resolveAvailability!: (available: boolean) => void;
            const isConditionalMediationAvailable = vi.fn().mockReturnValue(new Promise<boolean>((resolve) => (resolveAvailability = resolve)));
            (window as any).PublicKeyCredential = { isConditionalMediationAvailable };

            const pending = component.prefillPasskeysIfPossible();
            expect(isConditionalMediationAvailable).toHaveBeenCalledOnce();
            TestBed.inject(AccountService).userIdentity.set({ id: 99, login: 'admin' } as User);
            resolveAvailability(true);
            await pending;

            expect(startSpy).not.toHaveBeenCalled();
        });

        it('should not start conditional mediation when the page was destroyed during the capability check', async () => {
            component.isPasskeyEnabled.set(true);
            const startSpy = vi.spyOn(webauthnService, 'startConditionalMediation');
            let resolveAvailability!: (available: boolean) => void;
            const isConditionalMediationAvailable = vi.fn().mockReturnValue(new Promise<boolean>((resolve) => (resolveAvailability = resolve)));
            (window as any).PublicKeyCredential = { isConditionalMediationAvailable };

            const pending = component.prefillPasskeysIfPossible();
            expect(isConditionalMediationAvailable).toHaveBeenCalledOnce();
            fixture.destroy();
            resolveAvailability(true);
            await pending;

            expect(startSpy).not.toHaveBeenCalled();
        });

        it('should not call startConditionalMediation if passkey is disabled', async () => {
            component.isPasskeyEnabled.set(false);
            const startSpy = vi.spyOn(webauthnService, 'startConditionalMediation');

            await component.prefillPasskeysIfPossible();

            expect(startSpy).not.toHaveBeenCalled();
        });

        it('should not call startConditionalMediation if conditional mediation is unavailable', async () => {
            component.isPasskeyEnabled.set(true);
            const startSpy = vi.spyOn(webauthnService, 'startConditionalMediation');
            (window as any).PublicKeyCredential = {
                isConditionalMediationAvailable: vi.fn().mockResolvedValue(false),
            };

            await component.prefillPasskeysIfPossible();

            expect(window.PublicKeyCredential!.isConditionalMediationAvailable).toHaveBeenCalledOnce();
            expect(startSpy).not.toHaveBeenCalled();
        });

        it('should not throw if PublicKeyCredential is undefined', async () => {
            component.isPasskeyEnabled.set(true);
            (window as any).PublicKeyCredential = undefined;

            await expect(component.prefillPasskeysIfPossible()).resolves.not.toThrow();
        });

        describe('refocus of the username field', () => {
            /** Starts the conditional mediation and returns the callback that the browser-side flow calls once it is active. */
            async function startMediationAndGetRefocus(): Promise<() => void> {
                component.isPasskeyEnabled.set(true);
                const startSpy = vi.spyOn(webauthnService, 'startConditionalMediation');
                (window as any).PublicKeyCredential = {
                    isConditionalMediationAvailable: vi.fn().mockResolvedValue(true),
                };
                await component.prefillPasskeysIfPossible();
                return startSpy.mock.calls[0][1] as () => void;
            }

            beforeEach(() => {
                vi.useFakeTimers();
            });

            afterEach(() => {
                vi.useRealTimers();
            });

            it('should focus the username field again while it is focused and empty', async () => {
                const refocus = await startMediationAndGetRefocus();
                // The form is hidden while the page loads or a user is signed in, and an element inside a hidden subtree cannot be focused.
                component.account.set(undefined);
                component.loading.set(false);
                fixture.detectChanges();
                const input: HTMLInputElement = component.usernameInput()!.nativeElement;
                component.username = '';
                input.focus();
                const blurSpy = vi.spyOn(input, 'blur');
                const focusSpy = vi.spyOn(input, 'focus');

                refocus();
                vi.runAllTimers();

                expect(blurSpy).toHaveBeenCalledOnce();
                expect(focusSpy).toHaveBeenCalledOnce();
            });

            it('should do nothing without an error once the username field is gone', async () => {
                const refocus = await startMediationAndGetRefocus();
                // the user continued to the next stage, which replaces the field of the first one
                component.currentStage.set(2);
                fixture.detectChanges();
                expect(component.usernameInput()).toBeUndefined();

                refocus();

                expect(() => vi.runAllTimers()).not.toThrow();
            });
        });
    });

    it('should set authenticationError and display alert if loginError=deactivated query param is present', () => {
        const route = TestBed.inject(ActivatedRoute);
        // Imitate there is "loginError=deactivated" attribute
        route.queryParams = of({ loginError: 'deactivated' });

        const alertService = TestBed.inject(AlertService) as any;
        const alertSpy = vi.spyOn(alertService, 'error');

        const customFixture = TestBed.createComponent(HomeComponent);
        const customComponent = customFixture.componentInstance;
        customFixture.detectChanges();

        // Verify red banner is shown
        expect(customComponent.authenticationError()).toBe(true);
        // Verify the correct error message is shown
        expect(alertSpy).toHaveBeenCalledWith('home.errors.loginDeactivated');

        customFixture.destroy();
    });

    it('should show the internal account message if loginError=internalAccount query param is present', () => {
        const route = TestBed.inject(ActivatedRoute);
        route.queryParams = of({ loginError: 'internalAccount' });

        const alertService = TestBed.inject(AlertService) as any;
        const alertSpy = vi.spyOn(alertService, 'error');

        const customFixture = TestBed.createComponent(HomeComponent);
        customFixture.detectChanges();

        expect(customFixture.componentInstance.authenticationError()).toBe(true);
        expect(alertSpy).toHaveBeenCalledWith('home.errors.internalAccount');

        customFixture.destroy();
    });

    describe('ngOnDestroy', () => {
        it('should stop conditional mediation on destroy', () => {
            const stopSpy = vi.spyOn(webauthnService, 'stopConditionalMediation');

            component.ngOnDestroy();

            expect(stopSpy).toHaveBeenCalledOnce();
        });
    });
});
