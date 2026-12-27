import { afterEach, describe, expect, it, vi } from 'vitest';
import { TestBed } from '@angular/core/testing';
import { ActivatedRoute, convertToParamMap } from '@angular/router';
import { TranslateService } from '@ngx-translate/core';
import { MockTranslateService } from 'test/helpers/mocks/service/mock-translate.service';
import { LtiLoginContinuationService } from 'app/lti/overview/lti13-exercise-launch/lti-login-continuation.service';
import { Lti13OidcSignInComponent } from './lti13-oidc-sign-in.component';

describe('Lti13OidcSignInComponent', () => {
    const startOidcSignIn = vi.fn();

    const create = (queryParams: Record<string, string>) => {
        TestBed.configureTestingModule({
            imports: [Lti13OidcSignInComponent],
            providers: [
                { provide: ActivatedRoute, useValue: { snapshot: { queryParamMap: convertToParamMap(queryParams) } } },
                { provide: LtiLoginContinuationService, useValue: { startOidcSignIn } },
                { provide: TranslateService, useClass: MockTranslateService },
            ],
        });
        const fixture = TestBed.createComponent(Lti13OidcSignInComponent);
        fixture.detectChanges();
        return fixture;
    };

    afterEach(() => {
        vi.clearAllMocks();
    });

    it('starts the sign-in for the launch of the frame that opened the window', () => {
        const fixture = create({ handle: 'handle' });

        expect(startOidcSignIn).toHaveBeenCalledExactlyOnceWith('handle', true);
        expect(fixture.componentInstance.failed()).toBe(false);
    });

    it('explains a window opened without a launch', () => {
        const fixture = create({});

        expect(startOidcSignIn).not.toHaveBeenCalled();
        expect(fixture.nativeElement.querySelector('[data-testid="lti-oidc-sign-in-failed"]')).not.toBeNull();
    });
});
