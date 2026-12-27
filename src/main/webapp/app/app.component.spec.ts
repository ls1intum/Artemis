import { Component } from '@angular/core';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { ComponentFixture, DeferBlockBehavior, DeferBlockState, TestBed } from '@angular/core/testing';
import { MockTranslateService } from 'test/helpers/mocks/service/mock-translate.service';
import { By } from '@angular/platform-browser';
import { Location, NgClass } from '@angular/common';
import { Router, RouterModule, RouterOutlet } from '@angular/router';
import { CdkScrollable } from '@angular/cdk/scrolling';
import { of } from 'rxjs';
import { MockComponent } from 'ng-mocks';
import { provideHttpClientTesting } from '@angular/common/http/testing';
import { provideHttpClient } from '@angular/common/http';
import { AppComponent } from './app.component';
import { TranslateService } from '@ngx-translate/core';
import { ThemeService } from 'app/core/theme/shared/theme.service';
import { AlertOverlayComponent } from 'app/core/alert/alert-overlay.component';
import { ProfileService } from 'app/core/layouts/profiles/shared/profile.service';
import { ClientErrorHandler } from 'app/core/error-reporting/client-error.handler';
import { LazyRouteRecoveryService } from 'app/core/navigation/lazy-route-recovery.service';
import { PageRibbonComponent } from 'app/core/layouts/profiles/page-ribbon.component';
import { FooterComponent } from 'app/core/layouts/footer/footer.component';
import { CourseNotificationPopupOverlayComponent } from 'app/notification/course-notification/course-notification-popup-overlay/course-notification-popup-overlay.component';
import { LLMSelectionModalComponent } from 'app/logos/llm-selection-popup.component';
import { GlobalSearchModalComponent } from 'app/core/navbar/global-search/components/modal/global-search-modal.component';
import { UserNudgeHostComponent } from 'app/core/user-nudges/user-nudge-host.component';
import { MockProfileService } from 'test/helpers/mocks/service/mock-profile.service';
import { ExamParticipationService } from 'app/exam/overview/services/exam-participation.service';
import { LtiService } from 'app/foundation/service/lti.service';
import { FeatureToggleService } from 'app/foundation/feature-toggle/feature-toggle.service';
import { JhiLanguageHelper } from 'app/core/language/shared/language.helper';
import { LLMSelectionModalService } from 'app/logos/llm-selection-popup.service';
import { LLMSelectionLoadErrorComponent } from 'app/logos/llm-selection-load-error.component';
import { Alert, AlertService } from 'app/foundation/service/alert.service';
import { WINDOW_INJECTOR_TOKEN } from 'app/core/interceptor/artemis-version.interceptor';
import { LLMSelectionDecision, LLM_MODAL_DISMISSED } from 'app/account/user/shared/dto/updateLLMSelectionDecision.dto';
import { AccountService } from 'app/core/auth/account.service';
import { BrowserFingerprintService } from 'app/account/fingerprint/browser-fingerprint.service';
import { User } from 'app/account/user/user.model';

/** A page that keeps the navigation away while it has unsaved changes. */
@Component({ template: '' })
class PageWithUnsavedChangesComponent {}

@Component({ template: '' })
class LandingStubComponent {
    static created = 0;

    constructor() {
        LandingStubComponent.created++;
    }
}

let leaveAllowed = true;

class MockThemeService {
    initialize() {
        return of();
    }
}

/** The routed pages of the harness render nothing; only their route data matters. */
@Component({ template: '', standalone: true })
class EmptyRouteComponent {}

describe('AppComponent', () => {
    let fixture: ComponentFixture<AppComponent>;
    let comp: AppComponent;
    let handleNavigationError: ReturnType<typeof vi.fn>;

    async function createAppComponent(deferBlockBehavior = DeferBlockBehavior.Playthrough) {
        handleNavigationError = vi.fn();
        await TestBed.configureTestingModule({
            deferBlockBehavior,
            imports: [
                AppComponent,
                RouterModule.forRoot([
                    // A route whose lazily loaded chunk cannot be fetched, and one whose loader fails the way a
                    // resolver surfaces a missing entity, so both NavigationError branches can be driven for real.
                    { path: 'chunk-failure', loadComponent: () => Promise.reject(new Error('Failed to fetch dynamically imported module: /chunk-ABC123.js')) },
                    { path: 'server-error-404', loadComponent: () => Promise.reject({ status: 404 }) },
                    { path: 'rejected-without-error', loadComponent: () => Promise.reject() },
                    // A full-bleed page that sets the overlay flag itself, and one that sets it on a parent so the
                    // deepest snapshot has to inherit it, plus an ordinary page for the default.
                    { path: 'full-bleed', component: EmptyRouteComponent, data: { hideGlobalOverlays: true, showSkeleton: false } },
                    {
                        path: 'full-bleed-shell',
                        data: { hideGlobalOverlays: true, showSkeleton: false },
                        children: [{ path: 'child', component: EmptyRouteComponent }],
                    },
                    { path: 'regular-page', component: EmptyRouteComponent },
                    { path: 'unsaved-changes', component: PageWithUnsavedChangesComponent, canDeactivate: [() => leaveAllowed] },
                    { path: '', pathMatch: 'full', component: LandingStubComponent },
                ]),
            ],
            providers: [
                { provide: TranslateService, useClass: MockTranslateService },
                { provide: ThemeService, useClass: MockThemeService },
                { provide: ClientErrorHandler, useValue: { reportIfPasskeyIsNotSupported: vi.fn() } },
                { provide: ProfileService, useClass: MockProfileService },
                { provide: ExamParticipationService, useValue: { examIsStarted$: of(false), testRunStarted$: of(false) } },
                { provide: LtiService, useValue: { isShownViaLti$: of(false) } },
                {
                    provide: FeatureToggleService,
                    useValue: { getFeatureToggleActive: () => of(false), subscribeFeatureToggleUpdates: () => {}, unsubscribeFeatureToggleUpdates: () => {} },
                },
                { provide: JhiLanguageHelper, useValue: { updateTitle: vi.fn() } },
                { provide: WINDOW_INJECTOR_TOKEN, useValue: { location: { reload: vi.fn() } } },
                { provide: LazyRouteRecoveryService, useValue: { handleNavigationError } },
                provideHttpClient(),
                provideHttpClientTesting(),
            ],
        })
            // The standalone AppComponent template pulls in many heavy child components; replace them with mocks.
            .overrideComponent(AppComponent, {
                set: {
                    imports: [
                        NgClass,
                        RouterOutlet,
                        CdkScrollable,
                        MockComponent(AlertOverlayComponent),
                        MockComponent(PageRibbonComponent),
                        MockComponent(FooterComponent),
                        MockComponent(CourseNotificationPopupOverlayComponent),
                        MockComponent(LLMSelectionModalComponent),
                        LLMSelectionLoadErrorComponent,
                        MockComponent(GlobalSearchModalComponent),
                        MockComponent(UserNudgeHostComponent),
                    ],
                },
            })
            .compileComponents();

        fixture = TestBed.createComponent(AppComponent);
        comp = fixture.componentInstance;
        fixture.detectChanges();
    }

    beforeEach(async () => {
        await createAppComponent();
    });

    afterEach(() => {
        vi.restoreAllMocks();
        leaveAllowed = true;
        document.body.classList.remove('transparent-background');
    });

    describe('skeleton', () => {
        const shownPage = () => fixture.debugElement.query(By.directive(PageWithUnsavedChangesComponent))?.componentInstance;

        it('keeps the page and its unsaved changes when its guard cancels a navigation to the landing page', async () => {
            await fixture.ngZone!.run(() => TestBed.inject(Router).navigateByUrl('/unsaved-changes'));
            await fixture.whenStable();
            const page = shownPage();
            expect(page).toBeDefined();
            leaveAllowed = false;

            const navigated = await fixture.ngZone!.run(() => TestBed.inject(Router).navigateByUrl('/'));
            await fixture.whenStable();

            expect(navigated).toBe(false);
            expect(comp.showSkeleton()).toBe(true);
            expect(document.body.classList).not.toContain('transparent-background');
            expect(shownPage()).toBe(page);
        });

        it.each([
            ['/', false],
            ['/courses/1/exercises/2/problem-statement', false],
            ['/courses', true],
        ])('decides from the URL %s whether to show the skeleton before the first navigation has ended', (url, shown) => {
            vi.spyOn(TestBed.inject(Location), 'path').mockReturnValue(url);
            document.body.classList.remove('transparent-background');
            const created = TestBed.createComponent(AppComponent);

            created.detectChanges();

            expect(created.componentInstance.showSkeleton()).toBe(shown);
            expect(created.debugElement.query(By.css('jhi-footer')) !== null).toBe(shown);
            expect(document.body.classList.contains('transparent-background')).toBe(!shown);
        });

        it('hides the skeleton once the navigation to the landing page has ended', async () => {
            await fixture.ngZone!.run(() => TestBed.inject(Router).navigateByUrl('/unsaved-changes'));
            await fixture.whenStable();

            await fixture.ngZone!.run(() => TestBed.inject(Router).navigateByUrl('/'));
            await fixture.whenStable();

            expect(comp.showSkeleton()).toBe(false);
            expect(document.body.classList).toContain('transparent-background');
        });

        it('creates the page only once when the skeleton changes with the navigation to it', async () => {
            await fixture.ngZone!.run(() => TestBed.inject(Router).navigateByUrl('/unsaved-changes'));
            await fixture.whenStable();
            LandingStubComponent.created = 0;

            await fixture.ngZone!.run(() => TestBed.inject(Router).navigateByUrl('/'));
            await fixture.whenStable();

            expect(comp.showSkeleton()).toBe(false);
            expect(LandingStubComponent.created).toBe(1);
            expect(fixture.debugElement.queryAll(By.directive(LandingStubComponent))).toHaveLength(1);
        });
    });

    it('should display footer if there is no exam', () => {
        comp.isExamStarted.set(false);
        comp.showSkeleton.set(true);
        fixture.changeDetectorRef.detectChanges();

        const footerElement = fixture.debugElement.query(By.css('jhi-footer'));

        expect(footerElement).not.toBeNull();
    });

    it('should not display footer during an exam', () => {
        comp.isExamStarted.set(true);
        comp.showSkeleton.set(true);
        fixture.changeDetectorRef.detectChanges();

        const footerElement = fixture.debugElement.query(By.css('jhi-footer'));

        expect(footerElement).toBeNull();
    });

    // Driven through real navigations to the routes registered above, so the router reports the NavigationError the
    // same way it does in the browser rather than the test pushing a synthetic event into its event stream.
    describe('LLM selection popup', () => {
        it('should not create the popup, and so not load its code, before a request to open it', async () => {
            TestBed.inject(AccountService).userIdentity.set({ id: 1, login: 'student' } as User);
            await fixture.whenStable();
            fixture.detectChanges();

            expect(fixture.debugElement.query(By.css('jhi-llm-selection-modal'))).toBeNull();
        });

        it('should create the popup when a signed-in user makes a request to open it, although no popup existed to hear the request', async () => {
            TestBed.inject(AccountService).userIdentity.set({ id: 1, login: 'student' } as User);
            fixture.detectChanges();
            void TestBed.inject(LLMSelectionModalService).open();
            fixture.detectChanges();
            await fixture.whenStable();
            fixture.detectChanges();

            expect(fixture.debugElement.query(By.css('jhi-llm-selection-modal'))).not.toBeNull();
        });
    });

    describe('when the code of the LLM selection popup cannot be loaded', () => {
        beforeEach(async () => {
            // The defer blocks are driven by hand, so that the test can put the block of the popup into the state of a failed download.
            TestBed.resetTestingModule();
            await createAppComponent(DeferBlockBehavior.Manual);
        });

        it('dismisses the previous session request when signing out before the popup loads', async () => {
            const account = TestBed.inject(AccountService);
            const modal = TestBed.inject(LLMSelectionModalService);
            account.authenticate({ id: 1, login: 'first' } as User);
            fixture.detectChanges();
            const previousAnswer = modal.open();
            fixture.detectChanges();

            account.authenticate(undefined);
            fixture.detectChanges();
            expect(modal.isOpen()).toBe(false);
            expect(await previousAnswer).toBe(LLM_MODAL_DISMISSED);

            account.authenticate({ id: 2, login: 'second' } as User);
            fixture.detectChanges();
            expect(modal.pendingRequest()).toBeUndefined();
            const newAnswer = modal.open();
            modal.emitChoice(LLMSelectionDecision.LOCAL_AI);
            expect(await newAnswer).toBe(LLMSelectionDecision.LOCAL_AI);
        });

        it('should answer the request as dismissed and offer a reload, instead of leaving the caller waiting', async () => {
            const addAlert = vi.spyOn(TestBed.inject(AlertService), 'addAlert').mockReturnValue({} as Alert);
            TestBed.inject(AccountService).userIdentity.set({ id: 1, login: 'student' } as User);
            fixture.detectChanges();
            const answer = TestBed.inject(LLMSelectionModalService).open();
            const [popupBlock] = await fixture.getDeferBlocks();

            await popupBlock.render(DeferBlockState.Error);
            fixture.detectChanges();
            await fixture.whenStable();

            expect(await answer).toBe(LLM_MODAL_DISMISSED);
            expect(addAlert).toHaveBeenCalledWith(expect.objectContaining({ message: 'artemisApp.llmSelectionPopup.loadFailedAlert' }));
            expect(fixture.debugElement.query(By.css('jhi-llm-selection-modal'))).toBeNull();
        });
    });

    describe('browser fingerprint', () => {
        it('should start the fingerprint for a signed-in user only, so a visitor of the sign-in page never loads it', () => {
            const startWhenIdle = vi.spyOn(TestBed.inject(BrowserFingerprintService), 'startWhenIdle');
            const accountService = TestBed.inject(AccountService);

            fixture.detectChanges();
            expect(startWhenIdle).not.toHaveBeenCalled();

            accountService.userIdentity.set({ id: 1, login: 'student' } as User);
            fixture.detectChanges();

            expect(startWhenIdle).toHaveBeenCalled();
        });
    });

    describe('global overlays', () => {
        async function navigateTo(url: string) {
            await TestBed.inject(Router).navigateByUrl(url);
            fixture.detectChanges();
            await fixture.whenStable();
            fixture.detectChanges();
        }

        /** A signed-in user with a pending request would create the deferred popup on an ordinary route. */
        async function requestTheLlmSelectionModal() {
            TestBed.inject(AccountService).authenticate({ id: 1, login: 'student' } as User);
            void TestBed.inject(LLMSelectionModalService).open();
            fixture.detectChanges();
            await fixture.whenStable();
            fixture.detectChanges();
        }

        function isRendered(selector: string): boolean {
            return fixture.debugElement.query(By.css(selector)) !== null;
        }

        it('should hide the notification popup, the nudge host and the LLM selection modal on a route that sets the flag, and keep the alert overlay', async () => {
            await navigateTo('/full-bleed');
            await requestTheLlmSelectionModal();

            expect(isRendered('jhi-course-notification-popup-overlay')).toBe(false);
            expect(isRendered('jhi-user-nudge-host')).toBe(false);
            expect(isRendered('jhi-llm-selection-modal')).toBe(false);
            expect(isRendered('jhi-alert-overlay')).toBe(true);
        });

        it('should hide them on a child route whose parent sets the flag, because the flag is read from the deepest snapshot', async () => {
            await navigateTo('/full-bleed-shell/child');
            await requestTheLlmSelectionModal();

            expect(isRendered('jhi-course-notification-popup-overlay')).toBe(false);
            expect(isRendered('jhi-user-nudge-host')).toBe(false);
            expect(isRendered('jhi-llm-selection-modal')).toBe(false);
            expect(isRendered('jhi-alert-overlay')).toBe(true);
        });

        it('should render the notification popup and the nudge host on a route without the flag', async () => {
            await navigateTo('/regular-page');

            expect(isRendered('jhi-course-notification-popup-overlay')).toBe(true);
            expect(isRendered('jhi-user-nudge-host')).toBe(true);
        });
    });

    describe('navigation errors', () => {
        it('should hand a failed route chunk to the recovery service', async () => {
            const router = TestBed.inject(Router);

            await router.navigateByUrl('/chunk-failure').catch(() => {});

            expect(handleNavigationError).toHaveBeenCalledOnce();
            const [error, url] = handleNavigationError.mock.calls[0];
            expect((error as Error).message).toContain('Failed to fetch dynamically imported module');
            expect(url).toBe('/chunk-failure');
        });

        it('should still send a 404 to the not-found page rather than the recovery service', async () => {
            const router = TestBed.inject(Router);
            const navigate = vi.spyOn(router, 'navigate').mockResolvedValue(true);

            await router.navigateByUrl('/server-error-404').catch(() => {});

            expect(navigate).toHaveBeenCalledExactlyOnceWith(['/404']);
            expect(handleNavigationError).not.toHaveBeenCalled();
        });

        // The router types the error as any, so reading a property off it unconditionally would throw here.
        it('should survive a navigation that failed without an error value', async () => {
            const router = TestBed.inject(Router);

            await router.navigateByUrl('/rejected-without-error').catch(() => {});

            expect(handleNavigationError).toHaveBeenCalledExactlyOnceWith(undefined, '/rejected-without-error');
        });
    });
});
