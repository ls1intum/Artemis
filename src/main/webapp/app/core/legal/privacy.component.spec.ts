import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { MarkdownDirective } from 'app/foundation/directives/markdown.directive';
import { TranslateDirective } from 'app/foundation/language/translate.directive';
import { PrivacyComponent } from 'app/core/legal/privacy.component';
import { SessionStorageService } from 'app/foundation/service/session-storage.service';
import { MockDirective } from 'ng-mocks';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { JhiLanguageHelper } from 'app/core/language/shared/language.helper';
import { MockTranslateService } from 'test/helpers/mocks/service/mock-translate.service';
import { BehaviorSubject } from 'rxjs';
import { ActivatedRoute, RouterModule } from '@angular/router';
import { MockActivatedRoute } from 'test/helpers/mocks/activated-route/mock-activated-route';
import { AccountService } from 'app/core/auth/account.service';
import { MockAccountService } from 'test/helpers/mocks/service/mock-account.service';
import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TranslateService } from '@ngx-translate/core';
import { By } from '@angular/platform-browser';

describe('PrivacyComponent', () => {
    let component: PrivacyComponent;
    let fixture: ComponentFixture<PrivacyComponent>;
    let httpMock: HttpTestingController;
    let language: BehaviorSubject<string>;
    let fragmentSubject: BehaviorSubject<string | null>;
    beforeEach(async () => {
        fragmentSubject = new BehaviorSubject<string | null>(null);
        language = new BehaviorSubject('en');
        await TestBed.configureTestingModule({
            imports: [RouterModule, PrivacyComponent, MockDirective(TranslateDirective), MockDirective(MarkdownDirective)],
            providers: [
                { provide: JhiLanguageHelper, useValue: { language } },
                { provide: TranslateService, useClass: MockTranslateService },
                SessionStorageService,
                { provide: ActivatedRoute, useValue: Object.assign(new MockActivatedRoute(), { fragment: fragmentSubject }) },
                { provide: AccountService, useClass: MockAccountService },
                provideHttpClient(),
                provideHttpClientTesting(),
            ],
        }).compileComponents();
        fixture = TestBed.createComponent(PrivacyComponent);
        component = fixture.componentInstance;
        httpMock = TestBed.inject(HttpTestingController);
    });

    afterEach(() => {
        httpMock.verify();
        vi.restoreAllMocks();
    });

    it('should load the text in the current language and ignore a late answer after a language change', () => {
        fixture.detectChanges();
        const englishRequest = httpMock.expectOne({ method: 'GET', url: '/api/core/public/privacy-statement?language=en' });
        language.next('de');
        const germanRequest = httpMock.expectOne({ method: 'GET', url: '/api/core/public/privacy-statement?language=de' });

        expect(englishRequest.cancelled).toBe(true);
        germanRequest.flush({ type: 'PRIVACY_STATEMENT', language: 'GERMAN', text: '# Deutscher Text' });
        expect(component.privacyStatement()).toBe('# Deutscher Text');
    });

    it.each([true, false])('should show the text, and the link to the data export only to signed-in users (signed in: %s)', (signedIn) => {
        vi.spyOn(TestBed.inject(AccountService), 'isAuthenticated').mockReturnValue(signedIn);
        fixture.detectChanges();

        httpMock.expectOne('/api/core/public/privacy-statement?language=en').flush({ type: 'PRIVACY_STATEMENT', language: 'ENGLISH', text: '# English text' });

        expect(component.privacyStatement()).toBe('# English text');
        expect(fixture.debugElement.queryAll(By.css('a'))).toHaveLength(signedIn ? 1 : 0);
    });

    it('should empty the page if the document in the new language has no text', () => {
        fixture.detectChanges();
        httpMock.expectOne('/api/core/public/privacy-statement?language=en').flush({ type: 'PRIVACY_STATEMENT', language: 'ENGLISH', text: '# English text' });
        expect(component.privacyStatement()).toBe('# English text');

        language.next('de');
        httpMock.expectOne('/api/core/public/privacy-statement?language=de').flush({ type: 'PRIVACY_STATEMENT', language: 'GERMAN' });

        expect(component.privacyStatement()).toBeUndefined();
    });

    it('should retry fragment scrolling after markdown rendering completes', () => {
        fixture.detectChanges();
        httpMock.expectOne('/api/core/public/privacy-statement?language=en').flush({ type: 'PRIVACY_STATEMENT', language: 'ENGLISH', text: '# English text' });
        vi.spyOn(window, 'requestAnimationFrame').mockImplementation(() => 0);
        fragmentSubject.next('delayed-fragment');
        const fragment = document.createElement('div');
        fragment.id = 'delayed-fragment';
        fragment.scrollIntoView = vi.fn();
        document.body.append(fragment);

        fixture.debugElement.query(By.css('div')).triggerEventHandler('markdownRendered');

        expect(fragment.scrollIntoView).toHaveBeenCalledOnce();
        fragment.remove();
    });
});
