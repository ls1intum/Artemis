import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { provideTranslateService } from '@ngx-translate/core';
import { LtiInitializerComponent } from 'app/course/overview/exercise-details/lti-initializer/lti-initializer.component';
import { UserApi } from 'app/openapi/api/user-api';
import { MockActivatedRoute } from 'test/helpers/mocks/activated-route/mock-activated-route';
import { ActivatedRoute, Router } from '@angular/router';
import { of } from 'rxjs';
import { MockRouter } from 'test/helpers/mocks/mock-router';
import { AlertService } from 'app/foundation/service/alert.service';
import { MockProvider } from 'ng-mocks';
import { AccountService } from 'app/core/auth/account.service';
import { MockAccountService } from 'test/helpers/mocks/service/mock-account.service';

describe('LtiInitializerComponent', () => {
    let comp: LtiInitializerComponent;
    let fixture: ComponentFixture<LtiInitializerComponent>;
    let userApi: UserApi;
    let activatedRoute: ActivatedRoute;
    let alertService: AlertService;
    let router: Router;

    let initializeUserStub: ReturnType<typeof vi.spyOn>;
    let infoSpy: ReturnType<typeof vi.spyOn>;
    let navigateSpy: ReturnType<typeof vi.spyOn>;

    beforeEach(async () => {
        TestBed.configureTestingModule({
            imports: [LtiInitializerComponent],
            providers: [
                MockProvider(AlertService),
                MockProvider(UserApi),
                { provide: ActivatedRoute, useValue: new MockActivatedRoute({}) },
                { provide: Router, useClass: MockRouter },
                { provide: AccountService, useClass: MockAccountService },
                provideTranslateService(),
            ],
        });
        await TestBed.compileComponents();
        fixture = TestBed.createComponent(LtiInitializerComponent);
        comp = fixture.componentInstance;
        userApi = TestBed.inject(UserApi);
        activatedRoute = TestBed.inject(ActivatedRoute);
        alertService = TestBed.inject(AlertService);
        router = TestBed.inject(Router);

        initializeUserStub = vi.spyOn(userApi, 'initializeUser');
        infoSpy = vi.spyOn(alertService, 'info');
        navigateSpy = vi.spyOn(router, 'navigate');
    });

    afterEach(() => {
        vi.restoreAllMocks();
    });

    it('should not initialize without flag', () => {
        comp.ngOnInit();
        expect(initializeUserStub).not.toHaveBeenCalled();
        expect(infoSpy).not.toHaveBeenCalled();
        expect(navigateSpy).not.toHaveBeenCalled();
        expect(comp.showLtiModal()).toBe(false);
    });

    it('should initialize and display with flag', () => {
        const returnedPassword = 'ThisIsARandomPassword';
        activatedRoute.queryParams = of({ initialize: '' });
        initializeUserStub.mockReturnValue(of({ password: returnedPassword }));

        comp.ngOnInit();
        expect(initializeUserStub).toHaveBeenCalledOnce();
        expect(infoSpy).not.toHaveBeenCalled();
        expect(navigateSpy).not.toHaveBeenCalled();
        expect(comp.showLtiModal()).toBe(true);
    });

    it('should end initialization without password', () => {
        (activatedRoute as MockActivatedRoute).setParameters({ initialize: '' });
        initializeUserStub.mockReturnValue(of({}));

        comp.ngOnInit();
        expect(initializeUserStub).toHaveBeenCalledOnce();
        expect(infoSpy).toHaveBeenCalledOnce();
        expect(navigateSpy).toHaveBeenCalledOnce();
        expect(comp.showLtiModal()).toBe(false);
    });
});
