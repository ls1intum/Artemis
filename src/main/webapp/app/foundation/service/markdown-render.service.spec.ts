import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { signal } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { TranslateService } from '@ngx-translate/core';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { MODULE_FEATURE_SERVER_STATEMENTS } from 'app/app.constants';
import { AccountService } from 'app/core/auth/account.service';
import { ProfileService } from 'app/core/layouts/profiles/shared/profile.service';
import { Theme, ThemeService } from 'app/core/theme/shared/theme.service';
import { MarkdownRenderService } from 'app/foundation/service/markdown-render.service';

const URL = 'api/core/markdown/render';

describe('MarkdownRenderService', () => {
    let service: MarkdownRenderService;
    let http: HttpTestingController;
    let features: string[];
    let signedIn: boolean;

    beforeEach(() => {
        features = [MODULE_FEATURE_SERVER_STATEMENTS];
        signedIn = true;
        TestBed.configureTestingModule({
            providers: [
                provideHttpClient(),
                provideHttpClientTesting(),
                { provide: ProfileService, useValue: { getProfileInfo: () => ({ activeModuleFeatures: features }) } },
                { provide: AccountService, useValue: { isAuthenticated: () => signedIn } },
                { provide: ThemeService, useValue: { currentTheme: signal(Theme.DARK) } },
                { provide: TranslateService, useValue: { getCurrentLang: () => 'de' } },
            ],
        });
        service = TestBed.inject(MarkdownRenderService);
        http = TestBed.inject(HttpTestingController);
    });

    afterEach(() => {
        http.verify();
        vi.restoreAllMocks();
    });

    const nextRequest = () => vi.waitFor(() => http.expectOne(URL), 5000);

    it('should send all texts of a page in one request', async () => {
        const rendered = Promise.all([service.render('**a**'), service.render('b', { format: 'LINE_BREAKS' }), service.render('')]);
        const request = await nextRequest();

        expect(request.request.body).toEqual({
            texts: [
                { markdown: '**a**', format: 'STANDARD' },
                { markdown: 'b', format: 'LINE_BREAKS' },
            ],
            darkMode: true,
            locale: 'de',
        });
        request.flush([{ html: '<p>server a</p>', complete: true }, { complete: true }]);
        await expect(rendered).resolves.toEqual(['<p>server a</p>', '', '']);
    });

    it('should split a page with many texts', async () => {
        const rendered = Promise.all(Array.from({ length: 150 }, (_, index) => service.render(`text ${index}`)));
        const requests = await vi.waitFor(() => {
            const matches = http.match(URL);
            expect(matches).toHaveLength(2);
            return matches;
        }, 5000);

        requests.forEach((request) => request.flush(request.request.body.texts.map((text: { markdown: string }) => ({ html: text.markdown, complete: true }))));
        await expect(rendered).resolves.toEqual(Array.from({ length: 150 }, (_, index) => `text ${index}`));
    });

    it('should render in the browser when the request fails', async () => {
        const rendered = service.render('**a**');
        (await nextRequest()).flush('', { status: 503, statusText: 'Unavailable' });
        await expect(rendered).resolves.toContain('<strong>a</strong>');
    });

    it('should render only the texts in the browser whose formulas are missing', async () => {
        const rendered = Promise.all([service.render('**a** $x$'), service.render('**b**')]);
        (await nextRequest()).flush([
            { html: '$x$', complete: false },
            { html: '<p>server</p>', complete: true },
        ]);
        const [first, second] = await rendered;
        expect(first).toContain('katex');
        expect(second).toBe('<p>server</p>');
    });

    it.each(['switch', 'login'])('should not ask the server without the %s', async (missing) => {
        features = missing === 'switch' ? [] : features;
        signedIn = missing !== 'login';
        await expect(service.render('**a**')).resolves.toContain('<strong>a</strong>');
    });

    it('should not ask the server for a text that the browser has to render', async () => {
        await expect(service.render('**a** $x$', { inBrowser: true })).resolves.toContain('katex');
    });

    it('should show only paragraphs and code of texts about code', async () => {
        features = [];
        await expect(service.render('n*n*2 `a*b*c`', { format: 'CODE_ONLY' })).resolves.toBe('<p>n*n*2 <code>a*b*c</code></p>');
    });
});
