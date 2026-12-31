import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { MarkdownDirective } from 'app/foundation/directives/markdown.directive';
import { TranslateDirective } from 'app/foundation/language/translate.directive';
import { SessionStorageService } from 'app/foundation/service/session-storage.service';
import { MockDirective } from 'ng-mocks';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { JhiLanguageHelper } from 'app/core/language/shared/language.helper';
import { BehaviorSubject } from 'rxjs';
import { ImprintComponent } from 'app/core/legal/imprint.component';
import { MockActivatedRoute } from 'test/helpers/mocks/activated-route/mock-activated-route';
import { ActivatedRoute } from '@angular/router';
import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { By } from '@angular/platform-browser';

describe('ImprintComponent', () => {
    let component: ImprintComponent;
    let fixture: ComponentFixture<ImprintComponent>;
    let httpMock: HttpTestingController;
    let language: BehaviorSubject<string>;
    let fragmentSubject: BehaviorSubject<string | null>;
    beforeEach(async () => {
        fragmentSubject = new BehaviorSubject<string | null>(null);
        language = new BehaviorSubject('en');
        await TestBed.configureTestingModule({
            imports: [ImprintComponent, MockDirective(TranslateDirective), MockDirective(MarkdownDirective)],
            providers: [
                { provide: JhiLanguageHelper, useValue: { language } },
                SessionStorageService,
                { provide: ActivatedRoute, useValue: Object.assign(new MockActivatedRoute(), { fragment: fragmentSubject }) },
                provideHttpClient(),
                provideHttpClientTesting(),
            ],
        }).compileComponents();
        fixture = TestBed.createComponent(ImprintComponent);
        component = fixture.componentInstance;
        httpMock = TestBed.inject(HttpTestingController);
        fixture.detectChanges();
    });

    afterEach(() => {
        httpMock.verify();
        vi.restoreAllMocks();
    });

    it('should load the text in the current language and ignore a late answer after a language change', () => {
        const englishRequest = httpMock.expectOne({ method: 'GET', url: '/api/core/public/imprint?language=en' });
        language.next('de');
        const germanRequest = httpMock.expectOne({ method: 'GET', url: '/api/core/public/imprint?language=de' });

        expect(englishRequest.cancelled).toBe(true);
        germanRequest.flush({ type: 'IMPRINT', language: 'GERMAN', text: '# Deutscher Text' });
        expect(component.imprint()).toBe('# Deutscher Text');
    });

    it('should empty the page if the document in the new language has no text', () => {
        httpMock.expectOne('/api/core/public/imprint?language=en').flush({ type: 'IMPRINT', language: 'ENGLISH', text: '# English text' });
        expect(component.imprint()).toBe('# English text');

        language.next('de');
        httpMock.expectOne('/api/core/public/imprint?language=de').flush({ type: 'IMPRINT', language: 'GERMAN' });

        expect(component.imprint()).toBeUndefined();
    });

    it('should retry fragment scrolling after markdown rendering completes', () => {
        httpMock.expectOne('/api/core/public/imprint?language=en').flush({ type: 'IMPRINT', language: 'ENGLISH', text: '# English text' });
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
