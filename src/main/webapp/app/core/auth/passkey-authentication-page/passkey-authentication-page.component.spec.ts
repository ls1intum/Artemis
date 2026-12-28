import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { ActivatedRoute, Router, RouterLink } from '@angular/router';
import { of } from 'rxjs';
import { PasskeyAuthenticationPageComponent } from './passkey-authentication-page.component';
import { AccountService } from 'app/core/auth/account.service';
import { MockAccountService } from 'test/helpers/mocks/service/mock-account.service';
import { MockRouter } from 'test/helpers/mocks/mock-router';
import { TranslateDirective } from 'app/foundation/language/translate.directive';
import { TranslateService } from '@ngx-translate/core';
import { MockTranslateService } from 'test/helpers/mocks/service/mock-translate.service';
import { AlertService } from 'app/foundation/service/alert.service';
import { MockAlertService } from 'test/helpers/mocks/service/mock-alert.service';
import { WebauthnService } from 'app/account/user/settings/credentials/passkey-settings/webauthn.service';
import { User } from 'app/account/user/user.model';
import { By } from '@angular/platform-browser';
import { ButtonComponent } from 'app/shared-ui/components/buttons/button/button.component';
import { FaIconComponent } from '@fortawesome/angular-fontawesome';
import { MockComponent, MockDirective } from 'ng-mocks';

describe('PasskeyAuthenticationPageComponent', () => {
    let component: PasskeyAuthenticationPageComponent;
    let fixture: ComponentFixture<PasskeyAuthenticationPageComponent>;
    let accountService: AccountService;
    let webauthnService: WebauthnService;
    let alertService: AlertService;
    let router: Router;

    beforeEach(async () => {
        await TestBed.configureTestingModule({
            imports: [PasskeyAuthenticationPageComponent],
            providers: [
                { provide: AccountService, useClass: MockAccountService },
                { provide: Router, useClass: MockRouter },
                { provide: TranslateService, useClass: MockTranslateService },
                { provide: AlertService, useClass: MockAlertService },
                WebauthnService,
                {
                    provide: ActivatedRoute,
                    useValue: {
                        queryParams: of({ returnUrl: '/admin/user-management' }),
                    },
                },
            ],
        })
            .overrideComponent(PasskeyAuthenticationPageComponent, {
                remove: { imports: [TranslateDirective, FaIconComponent, RouterLink] },
                add: { imports: [MockDirective(TranslateDirective), MockComponent(FaIconComponent), MockDirective(RouterLink)] },
            })
            .compileComponents();

        fixture = TestBed.createComponent(PasskeyAuthenticationPageComponent);
        component = fixture.componentInstance;
        accountService = TestBed.inject(AccountService);
        webauthnService = TestBed.inject(WebauthnService);
        alertService = TestBed.inject(AlertService);
        router = TestBed.inject(Router);
    });

    afterEach(() => {
        fixture.destroy();
        vi.restoreAllMocks();
    });

    it('should create', () => {
        expect(component).toBeTruthy();
    });

    describe('ngOnInit', () => {
        it('should initialize user identity on init', async () => {
            const identitySpy = vi.spyOn(accountService, 'identity').mockResolvedValue({} as User);

            fixture.detectChanges();
            await fixture.whenStable();

            expect(identitySpy).toHaveBeenCalledOnce();
        });

        it('should retrieve returnUrl from query parameters on init', async () => {
            vi.spyOn(accountService, 'identity').mockResolvedValue({} as User);
            fixture.detectChanges();
            await fixture.whenStable();

            expect(component.returnUrl).toBe('/admin/user-management');
        });

        it('should redirect to returnUrl if user is already logged in with passkey', async () => {
            vi.spyOn(accountService, 'isUserLoggedInWithApprovedPasskey').mockReturnValue(true);
            const navigateByUrlSpy = vi.spyOn(router, 'navigateByUrl');

            // Mock identity to resolve after allowing the route subscription to fire first
            vi.spyOn(accountService, 'identity').mockImplementation(() => {
                return new Promise((resolve) => {
                    // Use queueMicrotask to allow the route subscription to fire first
                    queueMicrotask(() => resolve({} as User));
                });
            });

            // Trigger ngOnInit via detectChanges
            fixture.detectChanges();

            // Wait for all promises and microtasks to resolve
            await fixture.whenStable();
            await new Promise((resolve) => setTimeout(resolve, 0));

            expect(navigateByUrlSpy).toHaveBeenCalledWith('/admin/user-management');
        });
    });

    describe('redirectToOriginalUrlOrHome', () => {
        it('should navigate to returnUrl when redirectToOriginalUrlOrHome is called with returnUrl', () => {
            component.returnUrl = '/admin/metrics';
            const navigateByUrlSpy = vi.spyOn(router, 'navigateByUrl');

            component.redirectToOriginalUrlOrHome();

            expect(navigateByUrlSpy).toHaveBeenCalledExactlyOnceWith('/admin/metrics');
        });

        it('should navigate to sign-in when redirectToOriginalUrlOrHome is called without returnUrl', () => {
            component.returnUrl = undefined;
            const navigateSpy = vi.spyOn(router, 'navigate');

            component.redirectToOriginalUrlOrHome();

            expect(navigateSpy).toHaveBeenCalledExactlyOnceWith(['/sign-in']);
        });
    });

    describe('setupPasskey', () => {
        it('should cancel a passkey sign-in that still waits once the page is left', () => {
            const abortSpy = vi.spyOn(webauthnService, 'abortPendingCredentialRequest');

            component.ngOnDestroy();

            expect(abortSpy).toHaveBeenCalledOnce();
        });

        it('should call webauthnService.addNewPasskey with user identity', async () => {
            const mockUser = { id: 1, login: 'testuser' };
            vi.spyOn(accountService, 'userIdentity').mockReturnValue(mockUser as User);
            const addNewPasskeySpy = vi.spyOn(webauthnService, 'addNewPasskey').mockResolvedValue(undefined);
            const alertSuccessSpy = vi.spyOn(alertService, 'success');

            await component.setupPasskey();

            expect(addNewPasskeySpy).toHaveBeenCalledExactlyOnceWith(mockUser);
            expect(alertSuccessSpy).toHaveBeenCalledExactlyOnceWith('artemisApp.userSettings.passkeySettingsPage.success.registration');
        });

        it('should show success alert after passkey setup', async () => {
            const mockUser = { id: 1, login: 'testuser' };
            vi.spyOn(accountService, 'userIdentity').mockReturnValue(mockUser as User);
            vi.spyOn(webauthnService, 'addNewPasskey').mockResolvedValue(undefined);
            const alertSuccessSpy = vi.spyOn(alertService, 'success');

            await component.setupPasskey();

            expect(alertSuccessSpy).toHaveBeenCalledExactlyOnceWith('artemisApp.userSettings.passkeySettingsPage.success.registration');
        });
    });

    describe('signInWithPasskey', () => {
        it('should login with passkey and redirect when user is logged in with approved passkey', async () => {
            const loginSpy = vi.spyOn(webauthnService, 'loginWithPasskey').mockResolvedValue(undefined);
            const identitySpy = vi.spyOn(accountService, 'identity').mockResolvedValue({} as User);
            vi.spyOn(accountService, 'isUserLoggedInWithApprovedPasskey').mockReturnValue(true);
            const redirectSpy = vi.spyOn(component, 'redirectToOriginalUrlOrHome');

            await component.signInWithPasskey();

            expect(loginSpy).toHaveBeenCalledOnce();
            expect(identitySpy).toHaveBeenCalledExactlyOnceWith(true);
            expect(redirectSpy).toHaveBeenCalledOnce();
        });

        it('should show error when passkey is not super admin approved', async () => {
            vi.spyOn(webauthnService, 'loginWithPasskey').mockResolvedValue(undefined);
            vi.spyOn(accountService, 'identity').mockResolvedValue({} as User);
            vi.spyOn(accountService, 'isUserLoggedInWithApprovedPasskey').mockReturnValue(false);
            const alertErrorSpy = vi.spyOn(alertService, 'error');
            const redirectSpy = vi.spyOn(component, 'redirectToOriginalUrlOrHome');

            await component.signInWithPasskey();

            expect(alertErrorSpy).toHaveBeenCalledExactlyOnceWith('global.menu.admin.usedPasskeyIsNotSuperAdminApproved');
            expect(redirectSpy).not.toHaveBeenCalled();
        });

        it('should silently return when loginWithPasskey throws (e.g., user cancellation)', async () => {
            vi.spyOn(webauthnService, 'loginWithPasskey').mockRejectedValue(new DOMException('User cancelled', 'NotAllowedError'));
            const identitySpy = vi.spyOn(accountService, 'identity');
            const redirectSpy = vi.spyOn(component, 'redirectToOriginalUrlOrHome');

            await component.signInWithPasskey();

            expect(identitySpy).not.toHaveBeenCalled();
            expect(redirectSpy).not.toHaveBeenCalled();
        });

        it('should refresh identity after login', async () => {
            vi.spyOn(webauthnService, 'loginWithPasskey').mockResolvedValue(undefined);
            const identitySpy = vi.spyOn(accountService, 'identity').mockResolvedValue({} as User);
            vi.spyOn(accountService, 'isUserLoggedInWithApprovedPasskey').mockReturnValue(true);

            await component.signInWithPasskey();

            expect(identitySpy).toHaveBeenCalledExactlyOnceWith(true);
        });
    });

    it('should display setup passkey button when user should setup passkey', async () => {
        vi.spyOn(accountService, 'askToSetupPasskey').mockReturnValue(true);
        fixture.detectChanges();
        await fixture.whenStable();

        const buttonDebugElement = fixture.debugElement.query(By.directive(ButtonComponent));
        expect(buttonDebugElement).toBeTruthy();

        const buttonComponent = buttonDebugElement.componentInstance as ButtonComponent;
        expect(buttonComponent.title()).toBe('global.menu.admin.setupPasskey');
    });

    it('should display sign in button when user has passkey registered', async () => {
        vi.spyOn(accountService, 'askToSetupPasskey').mockReturnValue(false);
        fixture.detectChanges();
        await fixture.whenStable();

        const buttonDebugElement = fixture.debugElement.query(By.directive(ButtonComponent));
        expect(buttonDebugElement).toBeTruthy();

        const buttonComponent = buttonDebugElement.componentInstance as ButtonComponent;
        expect(buttonComponent.title()).toBe('global.menu.account.loginWithPasskey');
    });

    it('should display page heading', async () => {
        fixture.detectChanges();
        await fixture.whenStable();

        const heading = fixture.nativeElement.querySelector('h3 span[jhiTranslate="global.menu.admin.loginWithPasskeyToUseAdminFeatures"]');
        expect(heading).toBeTruthy();
    });

    it('should display info text when user is not logged in with passkey', async () => {
        vi.spyOn(accountService, 'isLoggedInWithPasskey').mockReturnValue(false);
        fixture.detectChanges();
        await fixture.whenStable();

        const infoText = fixture.nativeElement.querySelector('p[jhiTranslate="artemisApp.userSettings.passkeySettingsPage.infoText"]');
        expect(infoText).toBeTruthy();
    });

    it('should display info alert when user is not logged in with passkey', async () => {
        vi.spyOn(accountService, 'isLoggedInWithPasskey').mockReturnValue(false);
        fixture.detectChanges();
        await fixture.whenStable();

        const infoAlert = fixture.nativeElement.querySelector('tumaet-ui-message[severity="info"]');
        expect(infoAlert).toBeTruthy();

        const alertText = infoAlert.querySelector('[jhiTranslate="global.menu.admin.passkeyRestrictionExplanation"]');
        expect(alertText).toBeTruthy();
    });

    it('should display approval instructions with correct translation keys when user is logged in with passkey but not approved', async () => {
        vi.spyOn(accountService, 'isLoggedInWithPasskey').mockReturnValue(true);
        fixture.detectChanges();
        await fixture.whenStable();

        const instructionSpans = fixture.nativeElement.querySelectorAll('p.whitespace-normal span[jhiTranslate]');
        expect(instructionSpans.length).toBeGreaterThanOrEqual(3);

        const startSpan = Array.from<HTMLElement>(instructionSpans).find(
            (span: HTMLElement) => span.getAttribute('jhiTranslate') === 'global.menu.admin.passkeyApprovalInstructions.start',
        );
        expect(startSpan).toBeTruthy();

        const link = fixture.nativeElement.querySelector('a[routerLink="/user-settings/credentials"]');
        expect(link).toBeTruthy();

        const linkSpan = link.querySelector('span[jhiTranslate="global.menu.admin.passkeyApprovalInstructions.link"]');
        expect(linkSpan).toBeTruthy();

        const endSpan = Array.from<HTMLElement>(instructionSpans).find(
            (span: HTMLElement) => span.getAttribute('jhiTranslate') === 'global.menu.admin.passkeyApprovalInstructions.end',
        );
        expect(endSpan).toBeTruthy();
    });

    it('should display warning alert when user is logged in with passkey but not approved', async () => {
        vi.spyOn(accountService, 'isLoggedInWithPasskey').mockReturnValue(true);
        fixture.detectChanges();
        await fixture.whenStable();

        const warningAlert = fixture.nativeElement.querySelector('tumaet-ui-message[severity="warn"]');
        expect(warningAlert).toBeTruthy();

        const alertText = warningAlert.querySelector('[jhiTranslate="global.menu.admin.passkeyNotYetApproved"]');
        expect(alertText).toBeTruthy();
    });

    it('should set shouldSubmit to false on setup passkey button to prevent duplicate requests', async () => {
        vi.spyOn(accountService, 'askToSetupPasskey').mockReturnValue(true);
        fixture.detectChanges();
        await fixture.whenStable();

        const buttonDebugElement = fixture.debugElement.query(By.directive(ButtonComponent));
        const buttonElement = fixture.nativeElement.querySelector('jhi-button');
        const button = buttonElement.querySelector('button');

        const buttonComponent = buttonDebugElement.componentInstance as ButtonComponent;
        expect(buttonComponent.title()).toBe('global.menu.admin.setupPasskey');
        expect(button.type).toBe('button'); // would be 'submit' if shouldSubmit was true
    });

    it('should set shouldSubmit to false on sign in with passkey button to prevent duplicate requests', async () => {
        vi.spyOn(accountService, 'askToSetupPasskey').mockReturnValue(false);
        fixture.detectChanges();
        await fixture.whenStable();

        const buttonDebugElement = fixture.debugElement.query(By.directive(ButtonComponent));
        const buttonElement = fixture.nativeElement.querySelector('jhi-button');
        const button = buttonElement.querySelector('button');

        const buttonComponent = buttonDebugElement.componentInstance as ButtonComponent;
        expect(buttonComponent.title()).toBe('global.menu.account.loginWithPasskey');
        expect(button.type).toBe('button'); // would be 'submit' if shouldSubmit was true
    });
});
