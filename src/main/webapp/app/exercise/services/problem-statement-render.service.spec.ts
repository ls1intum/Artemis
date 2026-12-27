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
import { firstValueFrom } from 'rxjs';
import { ProblemStatementRenderService } from './problem-statement-render.service';

describe('ProblemStatementRenderService', () => {
    const endpoint = 'api/exercise/problem-statement/render';
    const user = signal({ id: 1 });
    const output = {
        mathMode: 'SERVER_SVG',
        html: '<div class="artemis-problem-statement"><script>bad()</script><span class="artemis-math" style="font-size:1.21em;display:block;text-align:center;overflow-x:auto"><img src="data:image/svg+xml;base64,PHN2Zy8+" onload="bad()"></span><span class="artemis-task" data-task-name="A" data-test-ids="7">ok</span><svg><path d="M1 1"/></svg><code>$x$</code></div>',
    };
    let service: ProblemStatementRenderService;
    let http: HttpTestingController;
    beforeEach(() => {
        TestBed.configureTestingModule({
            providers: [
                provideHttpClient(),
                provideHttpClientTesting(),
                { provide: ProfileService, useValue: { getProfileInfo: () => ({ activeModuleFeatures: ['serverProblemStatements'] }) } },
                { provide: AccountService, useValue: { userIdentity: user } },
                { provide: ThemeService, useValue: { currentTheme: signal(Theme.DARK) } },
                { provide: TranslateService, useValue: { getCurrentLang: () => 'en' } },
            ],
        });
        service = TestBed.inject(ProblemStatementRenderService);
        http = TestBed.inject(HttpTestingController);
        user.set({ id: 1 });
    });

    it('requests saved statements without sending Markdown, test names or feedback', () => {
        const callback = vi.fn();
        const saved = { kind: 'saved' as const, exerciseId: 7, participationId: 22 };
        service.render('issued', { feedbacks: [{ testCase: { id: 8 }, positive: false, detailText: 'private' }] }, saved).subscribe(callback);
        const req = http.expectOne((r) => r.url === 'api/exercise/exercises/7/problem-statement' && r.method === 'GET');
        expect(req.request.body).toBeNull();
        expect(req.request.params.get('participationId')).toBe('22');
        expect(req.request.params.get('includeCss')).toBe('false');
        expect(req.request.params.get('darkMode')).toBe('true');
        expect(req.request.params.get('locale')).toBe('en');
        expect(req.request.urlWithParams).not.toMatch(/issued|private|testCase/);
        req.flush(output);
        expect(callback).toHaveBeenCalledWith(expect.stringContaining('artemis-task'));
        expect(callback).toHaveBeenCalledWith(expect.stringContaining('font-size:1.21em'));
        http.verify();
    });

    it('requests a fresh saved statement when the server-side grading result changes', () => {
        const saved = { kind: 'saved' as const, exerciseId: 7, participationId: 22 };
        service.render('issued', { id: 1, feedbacks: [] }, saved).subscribe();
        service.render('issued', { id: 2, feedbacks: [] }, saved).subscribe();
        const requests = http.match((request) => request.method === 'GET' && request.url === 'api/exercise/exercises/7/problem-statement');
        expect(requests).toHaveLength(2);
        requests.forEach((request) => request.flush(output));
    });

    it('keeps unsaved staff previews separate from saved statements and neutral readers', () => {
        service.render('draft', undefined, { kind: 'preview', exerciseId: 7 }).subscribe();
        service.render('draft', undefined, { kind: 'saved', exerciseId: 7 }).subscribe();
        service.render('draft', undefined, { kind: 'saved', exerciseId: 7, participationId: 5 }).subscribe();
        const req = http.expectOne('api/exercise/exercises/7/problem-statement/preview');
        expect(req.request.method).toBe('POST');
        expect(req.request.body).toMatchObject({ markdown: 'draft', mathMode: 'SERVER_SVG', includeJs: false });
        req.flush(output);
        const gets = http.match((r) => r.method === 'GET');
        expect(gets.map((r) => r.request.params.get('participationId'))).toEqual([null, '5']);
        gets.forEach((r) => r.flush(output));
        http.verify();
    });

    it('keeps visible test names for diagrams in issued Markdown and omits feedback details', () => {
        service.render('testsColor(sort())', { feedbacks: [{ testCase: { id: 8, testName: 'sort()' }, positive: false, detailText: 'private' }] }).subscribe();
        const req = http.expectOne(endpoint);
        expect(req.request.body.testResults).toEqual([{ testId: 8, testName: 'sort()', passed: false }]);
        req.flush(output);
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
            expect(html).not.toMatch(/<svg|<path/);
            expect(html).not.toMatch(/script|onload|bad\(/);
        }
    });

    it('keeps a diagram image and its labels while discarding inline SVG and arbitrary styles', () => {
        const callback = vi.fn();
        const diagram = 'data:image/svg+xml;base64,' + btoa('<svg xmlns="http://www.w3.org/2000/svg"><line stroke="green" stroke-dasharray="5,5"/></svg>');
        service.render('diagram').subscribe(callback);
        http.expectOne(endpoint).flush({
            mathMode: 'SERVER_SVG',
            html: `<div class="artemis-problem-statement"><img alt="Class A" src="${diagram}" style="position:fixed" onload="bad()"><svg><line stroke="red"/></svg></div>`,
        });
        const html = callback.mock.calls[0][0];
        expect(html).toContain(diagram);
        expect(html).toContain('alt="Class A"');
        expect(html).toContain('referrerpolicy="no-referrer"');
        expect(html).not.toMatch(/<svg|<line|fixed|onload|style=/);
    });

    it('keeps a disabled exam pinned when an administrator enables rendering during a reload', () => {
        const exam = { id: 99, exam: { id: 5 }, exercises: [{ id: 7 }] } as StudentExam;
        const profile = vi.spyOn(TestBed.inject(ProfileService), 'getProfileInfo').mockReturnValueOnce(undefined!);
        service.openExam(exam);
        expect(service.enabled(true)).toBe(false);
        profile.mockRestore();
        service.openExam(exam);
        expect(service.enabled(true)).toBe(false);
        service.closeExam(5, 99);
    });

    it('discards stale user data and handles rate limits', () => {
        const callback = vi.fn();
        service.render('one').subscribe(callback);
        user.set({ id: 2 });
        http.expectOne(endpoint).flush(output);
        expect(callback).toHaveBeenCalledExactlyOnceWith(undefined);
        service.render('two').subscribe(callback);
        http.expectOne(endpoint).flush('', { status: 429, statusText: 'Too many requests' });
        expect(callback).toHaveBeenLastCalledWith(undefined);
    });

    it('keeps the formatting of the editor and adds the colors of code blocks', async () => {
        const html = firstValueFrom(service.render('formatted'));
        http.expectOne(endpoint).flush({
            mathMode: 'SERVER_SVG',
            html: '<div class="artemis-problem-statement"><del>a</del><u>b</u><ins>c</ins><details open><summary>d</summary></details><table><tbody><tr><td>e</td></tr></tbody></table><pre><code class="language-java">public</code></pre></div>',
        });
        const result = await html;
        expect(result).toContain('<del>a</del><u>b</u><ins>c</ins><details open=""><summary>d</summary></details><table class="table">');
        expect(result).toContain('<span class="hljs-keyword">public</span>');
    });

    it('renders a statement with its own SVG elements locally', () => {
        const callback = vi.fn();
        service.render('Look: <svg viewBox="0 0 1 1"></svg>').subscribe(callback);
        http.expectNone(endpoint);
        expect(callback).toHaveBeenCalledExactlyOnceWith(undefined);
    });

    it('does not send over-limit Markdown', () => {
        service.render('x'.repeat(100001)).subscribe();
        http.expectNone(endpoint);
    });
    it('shares an ongoing exam prefetch with a reader and stops the queue on close', () => {
        vi.useFakeTimers();
        try {
            const exam = {
                id: 91,
                exam: { id: 5 },
                exercises: [
                    { id: 7, problemStatement: 'issued', studentParticipations: [{ id: 8 }] },
                    { id: 9, problemStatement: 'later', studentParticipations: [{ id: 10 }] },
                ],
            } as StudentExam;
            service.openExam(exam);
            vi.advanceTimersByTime(2199);
            http.expectNone(endpoint);
            vi.advanceTimersByTime(1);
            const first = http.expectOne(endpoint);
            const reader = vi.fn();
            service.render('issued', undefined, { kind: 'exam', exerciseId: 7 }).subscribe(reader);
            vi.advanceTimersByTime(2500);
            http.expectNone(endpoint);
            first.flush(output);
            expect(reader).toHaveBeenCalledOnce();
            service.closeExam(5, 91);
            vi.advanceTimersByTime(2200);
            http.verify();
        } finally {
            vi.useRealTimers();
        }
    });

    it('delivers an in-flight render to the new reader when the same attempt reopens', () => {
        const exam = { id: 880, exam: { id: 5 }, exercises: [{ id: 7, problemStatement: 'issued', studentParticipations: [{ id: 8 }] }] } as StudentExam;
        const reader = vi.fn();
        service.openExam(exam);
        const first = service.render('issued', undefined, { kind: 'exam', exerciseId: 7 }).subscribe();
        const request = http.expectOne(endpoint);
        service.openExam(exam);
        service.render('issued', undefined, { kind: 'exam', exerciseId: 7 }).subscribe(reader);
        first.unsubscribe();
        request.flush(output);
        http.expectNone(endpoint);
        expect(reader).toHaveBeenCalledWith(expect.stringContaining('artemis-task'));
        service.closeExam(5, 880);
    });

    it('reuses pending and cached neutral exam HTML when a feedback-free result arrives', () => {
        const exam = { id: 881, exam: { id: 5 }, exercises: [{ id: 7, studentParticipations: [{ id: 8 }] }] } as StudentExam;
        const source = { kind: 'exam' as const, exerciseId: 7 };
        const reader = vi.fn();
        service.openExam(exam);
        service.render('issued', undefined, source).subscribe();
        service.render('issued', { id: 23, feedbacks: [] }, source).subscribe(reader);
        http.expectOne(endpoint).flush(output);
        service.render('issued', { id: 24, feedbacks: [] }, source).subscribe(reader);
        http.expectNone(endpoint);
        expect(reader).toHaveBeenCalledTimes(2);
        service.closeExam(5, 881);
    });

    it('keeps the next attempt and its prefetch when a previous hand-in completes late', () => {
        vi.useFakeTimers();
        try {
            const exam = { id: 883, exam: { id: 5 }, exercises: [{ id: 7, problemStatement: 'issued', studentParticipations: [{ id: 8 }] }] } as StudentExam;
            service.openExam(exam);
            service.closeExam(5, 882);
            vi.advanceTimersByTime(2200);
            http.expectOne(endpoint).flush(output);
            const reader = vi.fn();
            service.render('issued', undefined, { kind: 'exam', exerciseId: 7 }).subscribe(reader);
            expect(reader).toHaveBeenCalledOnce();
            service.closeExam(5, 883);
            expect(TestBed.inject(SessionStorageService).retrieve('examStatementImages')).toBeUndefined();
        } finally {
            vi.useRealTimers();
        }
    });

    it('reopens only the issued revision for the same participation and reader without changing exam data', () => {
        const exam = { id: 44, exam: { id: 5 }, exercises: [{ id: 7, problemStatement: 'issued', studentParticipations: [{ id: 8 }] }] } as StudentExam;
        const original = JSON.stringify(exam);
        const callback = vi.fn();
        service.openExam(exam);
        service.render('issued', undefined, { kind: 'exam', exerciseId: 7 }).subscribe(callback);
        http.expectOne(endpoint).flush(output);
        service.openExam(exam);
        service.render('issued', undefined, { kind: 'exam', exerciseId: 7 }).subscribe(callback);
        expect(callback).toHaveBeenCalledTimes(2);
        http.expectNone(endpoint);
        expect(JSON.stringify(exam)).toEqual(original);
        service.render('updated', undefined, { kind: 'exam', exerciseId: 7 }).subscribe(callback);
        http.expectOne(endpoint).flush(output);
        user.set({ id: 2 });
        service.openExam(exam);
        service.render('updated', undefined, { kind: 'exam', exerciseId: 7 }).subscribe(callback);
        http.expectOne(endpoint).flush(output);
        service.closeExam(5, 44);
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

    it('uses the local renderer when the math service is unavailable', () => {
        const reader = vi.fn();
        service.render('$x$').subscribe(reader);
        http.expectOne(endpoint).flush({ html: output.html, mathMode: output.mathMode, mathDiagnostics: [{ code: 'UNAVAILABLE' }] });
        expect(reader).toHaveBeenCalledExactlyOnceWith(undefined);
    });

    it.each(['queued', 'in flight'])('keeps the corrected offline copy when the previous prefetch is %s', (state) => {
        vi.useFakeTimers();
        try {
            const exam = { id: 888, exam: { id: 5 }, exercises: [{ id: 7, problemStatement: 'issued', studentParticipations: [{ id: 8 }] }] } as StudentExam;
            const source = { kind: 'exam' as const, exerciseId: 7 };
            service.openExam(exam);
            if (state === 'in flight') {
                vi.advanceTimersByTime(2200);
            }
            const pending = state === 'in flight' ? http.expectOne(endpoint) : undefined;
            service.render('corrected', undefined, source).subscribe();
            http.expectOne(endpoint).flush(output);
            pending?.flush({ mathMode: output.mathMode, html: '<div class="artemis-problem-statement">issued</div>' });
            vi.advanceTimersByTime(2200);
            http.expectNone(endpoint);
            const offline = vi.spyOn(navigator, 'onLine', 'get').mockReturnValue(false);
            const reader = vi.fn();
            service.render('corrected', undefined, source).subscribe(reader);
            offline.mockRestore();
            expect(reader).toHaveBeenCalledWith(expect.stringContaining('artemis-task'));
        } finally {
            service.closeExam(5, 888);
            vi.useRealTimers();
        }
    });

    it('never persists transient errors or feedback and tolerates a full session store', () => {
        const exam = { id: 44, exam: { id: 5 }, exercises: [{ id: 7, problemStatement: 'issued', studentParticipations: [{ id: 8 }] }] } as StudentExam;
        const storage = TestBed.inject(SessionStorageService);
        const store = vi.spyOn(storage, 'store').mockImplementation(() => {
            throw new Error('full');
        });
        service.openExam(exam);
        service.render('issued', undefined, { kind: 'exam', exerciseId: 7 }).subscribe();
        http.expectOne(endpoint).flush({ html: output.html, mathMode: output.mathMode, mathDiagnostics: [{ code: 'UNAVAILABLE' }] });
        service.render('issued', undefined, { kind: 'exam', exerciseId: 7 }).subscribe();
        http.expectOne(endpoint).flush(output);
        service.render('issued', { feedbacks: [{ testCase: { id: 7 }, positive: true }] }, { kind: 'exam', exerciseId: 7 }).subscribe();
        http.expectOne(endpoint).flush(output);
        expect(store).toHaveBeenCalledTimes(2);
        service.closeExam(5, 44);
    });
});
