import { SessionStorageService } from 'app/foundation/service/session-storage.service';
import { StudentExam } from 'app/exam/shared/entities/student-exam.model';
import { beforeEach, describe, expect, it, vi } from 'vitest';
import { TestBed } from '@angular/core/testing';
import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { signal } from '@angular/core';
import { TranslateService } from '@ngx-translate/core';
import { AccountService } from 'app/core/auth/account.service';
import { ProfileService } from 'app/core/layouts/profiles/shared/profile.service';
import { Theme, ThemeService } from 'app/core/theme/shared/theme.service';
import { ProblemStatementRenderService } from './problem-statement-render.service';

describe('ProblemStatementRenderService', () => {
    const endpoint = 'api/exercise/problem-statement/render';
    const user = signal({ id: 1 });
    const output = {
        mathMode: 'SERVER_SVG',
        html: '<div class="artemis-problem-statement"><script>bad()</script><span class="artemis-math"><img src="data:image/svg+xml;base64,PHN2Zy8+" onload="bad()"></span><span class="artemis-task" data-task-name="A" data-test-ids="7">ok</span><svg><path d="M1 1"/></svg><code>$x$</code></div>',
    };
    let service: ProblemStatementRenderService;
    let http: HttpTestingController;
    beforeEach(() => {
        TestBed.configureTestingModule({
            providers: [
                provideHttpClient(),
                provideHttpClientTesting(),
                { provide: ProfileService, useValue: { getProfileInfo: () => ({ activeModuleFeatures: ['serverProblemStatements', 'serverExamStatements'] }) } },
                { provide: AccountService, useValue: { userIdentity: user } },
                { provide: ThemeService, useValue: { currentTheme: signal(Theme.DARK) } },
                { provide: TranslateService, useValue: { getCurrentLang: () => 'en' } },
            ],
        });
        service = TestBed.inject(ProblemStatementRenderService);
        http = TestBed.inject(HttpTestingController);
        user.set({ id: 1 });
    });

    it('coalesces requests and returns only safe statement content', () => {
        const first = vi.fn();
        const second = vi.fn();
        service.render('abc').subscribe(first);
        service.render('abc').subscribe(second);
        const req = http.expectOne(endpoint);
        expect(req.request.body).toMatchObject({ markdown: 'abc', mathMode: 'SERVER_SVG', includeJs: false, darkMode: true });
        req.flush(output);
        for (const callback of [first, second]) {
            const html = callback.mock.calls[0][0];
            expect(html).toContain('data:image/svg+xml');
            expect(html).toContain('data-test-ids="7"');
            expect(html).toContain('<path');
            expect(html).not.toMatch(/script|onload|bad\(/);
        }
    });

    it('preserves PlantUML lifelines without allowing arbitrary styles or paint servers', () => {
        const callback = vi.fn();
        service.render('diagram').subscribe(callback);
        http.expectOne(endpoint).flush({
            mathMode: 'SERVER_SVG',
            html: '<div class="artemis-problem-statement"><svg><line style="stroke:#181818;stroke-width:0.5;stroke-dasharray:5,5;position:fixed;fill:url(https://example.org)"/></svg></div>',
        });
        expect(callback.mock.calls[0][0]).toMatch(/stroke="(#181818|rgb\(24, 24, 24\))"/);
        expect(callback.mock.calls[0][0]).toMatch(/stroke-dasharray="5, *5"/);
        expect(callback.mock.calls[0][0]).not.toMatch(/fixed|url|style=/);
    });

    it('keeps a disabled exam pinned when an administrator enables rendering during a reload', () => {
        const exam = { id: 99, exam: { id: 5 }, exercises: [{ id: 7 }] } as StudentExam;
        const profile = vi.spyOn(TestBed.inject(ProfileService), 'getProfileInfo').mockReturnValueOnce(undefined!);
        service.openExam(exam);
        expect(service.enabled(true)).toBe(false);
        profile.mockRestore();
        service.openExam(exam);
        expect(service.enabled(true)).toBe(false);
        service.closeExam();
    });

    it('discards stale user data and handles rate limits', () => {
        const callback = vi.fn();
        service.render('one').subscribe(callback);
        user.set({ id: 2 });
        http.expectOne(endpoint).flush(output);
        expect(callback).not.toHaveBeenCalledWith(expect.stringContaining('svg'));
        service.render('two').subscribe(callback);
        http.expectOne(endpoint).flush('', { status: 429, statusText: 'Too many requests' });
        expect(callback).toHaveBeenLastCalledWith(undefined);
    });

    it('does not send over-limit Markdown', () => {
        service.render('x'.repeat(100001)).subscribe();
        http.expectNone(endpoint);
    });
    it('reopens only the issued revision for the same participation and reader without changing exam data', () => {
        const exam = { id: 44, exam: { id: 5 }, exercises: [{ id: 7, problemStatement: 'issued', studentParticipations: [{ id: 8 }] }] } as StudentExam;
        const original = JSON.stringify(exam);
        const callback = vi.fn();
        service.openExam(exam);
        service.render('issued', undefined, 7).subscribe(callback);
        http.expectOne(endpoint).flush(output);
        service.openExam(exam);
        service.render('issued', undefined, 7).subscribe(callback);
        expect(callback).toHaveBeenCalledTimes(2);
        http.expectNone(endpoint);
        expect(JSON.stringify(exam)).toEqual(original);
        service.render('updated', undefined, 7).subscribe(callback);
        http.expectOne(endpoint).flush(output);
        user.set({ id: 2 });
        service.openExam(exam);
        service.render('updated', undefined, 7).subscribe(callback);
        http.expectOne(endpoint).flush(output);
        service.closeExam();
    });
    it('sends only test identifiers and visible outcomes, never messages or grading data', () => {
        service.render('abc', { feedbacks: [{ testCase: { id: 7 }, positive: true, detailText: 'hidden' }, { testCase: { id: 8 } }] }).subscribe();
        const req = http.expectOne(endpoint);
        expect(req.request.body.testResults).toEqual([{ testId: 7, testName: '', passed: true }]);
        expect(JSON.stringify(req.request.body)).not.toContain('hidden');
        req.flush(output);
    });

    it('does not silently truncate more than 100 test results or attempt a 31st request', () => {
        service.render('abc', { feedbacks: Array.from({ length: 101 }, (_, id) => ({ testCase: { id }, positive: true })) }).subscribe();
        http.expectNone(endpoint);
        for (let i = 0; i < 30; i++) {
            service.render('statement ' + i).subscribe();
            http.expectOne(endpoint).flush(output);
        }
        service.render('one more').subscribe();
        http.expectNone(endpoint);
    });

    it('never persists transient errors or feedback and tolerates a full session store', () => {
        const exam = { id: 44, exam: { id: 5 }, exercises: [{ id: 7, problemStatement: 'issued', studentParticipations: [{ id: 8 }] }] } as StudentExam;
        const storage = TestBed.inject(SessionStorageService);
        const store = vi.spyOn(storage, 'store').mockImplementation(() => {
            throw new Error('full');
        });
        service.openExam(exam);
        service.render('issued', undefined, 7).subscribe();
        http.expectOne(endpoint).flush({ html: output.html, mathMode: output.mathMode, mathDiagnostics: [{ code: 'UNAVAILABLE' }] });
        service.render('issued', undefined, 7).subscribe();
        http.expectOne(endpoint).flush(output);
        service.render('issued', { feedbacks: [{ testCase: { id: 7 }, positive: true }] }, 7).subscribe();
        http.expectOne(endpoint).flush(output);
        expect(store).toHaveBeenCalledTimes(2);
        service.closeExam();
    });
});
