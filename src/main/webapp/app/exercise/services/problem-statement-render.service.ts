import { convertSvgDrawingStyles } from 'app/foundation/util/svg-drawing-styles.util';
import { HttpClient, HttpContext } from '@angular/common/http';
import { Injector, Service, inject } from '@angular/core';
import { TranslateService } from '@ngx-translate/core';
import { MODULE_FEATURE_SERVER_EXAM_STATEMENTS, MODULE_FEATURE_SERVER_STATEMENTS } from 'app/app.constants';
import { AccountService } from 'app/core/auth/account.service';
import { ProfileService } from 'app/core/layouts/profiles/shared/profile.service';
import { SKIP_HTTP_ERROR_ALERT } from 'app/core/interceptor/errorhandler.interceptor';
import { Theme, ThemeService } from 'app/core/theme/shared/theme.service';
import type { Result } from 'app/exercise/shared/entities/result/result.model';
import { isImageSourceAllowed } from 'app/foundation/util/image-host-policy.util';
import type { StudentExam } from 'app/exam/shared/entities/student-exam.model';
import { SessionStorageService } from 'app/foundation/service/session-storage.service';
import DOMPurify from 'dompurify';
import { Observable, Subscription, catchError, concatMap, filter, finalize, from, map, of, shareReplay, timeout, timer } from 'rxjs';

export type StatementSource = { kind: 'saved'; exerciseId: number; participationId?: number } | { kind: 'preview' | 'exam'; exerciseId: number };

interface Snapshot {
    revision: string;
    html: string;
}

interface ExamSession {
    id: string;
    user: number;
    enabled: boolean;
    entries: Record<number, Snapshot>;
}

const SESSION_KEY = 'examStatementImages';

interface StatementResponse {
    html: string;
    mathMode?: string;
    mathDiagnostics?: { code: string }[];
}

/** Extract just the statement. Never insert an entire server document, stylesheet or script into the application. */
function statementBody(html: string): string | undefined {
    const fragment = DOMPurify.sanitize(html, {
        RETURN_DOM_FRAGMENT: true,
        ALLOWED_TAGS: [
            'div',
            'span',
            'p',
            'pre',
            'code',
            'img',
            'a',
            'hr',
            'br',
            'strong',
            'em',
            'del',
            's',
            'b',
            'i',
            'sub',
            'sup',
            'blockquote',
            'ul',
            'ol',
            'li',
            'h1',
            'h2',
            'h3',
            'h4',
            'h5',
            'h6',
            'table',
            'caption',
            'thead',
            'tbody',
            'tfoot',
            'tr',
            'th',
            'td',
            'svg',
            'g',
            'path',
            'circle',
            'line',
            'ellipse',
            'polygon',
            'polyline',
            'rect',
            'text',
            'tspan',
            'defs',
            'clipPath',
        ],
        FORBID_ATTR: ['srcset', 'id', 'name', 'background', 'xlink:href', 'filter', 'mask', 'clip-path'],
    });
    const body = fragment?.querySelector<HTMLElement>('.artemis-problem-statement');
    if (!body) {
        return undefined;
    }
    for (const element of body.querySelectorAll('*')) {
        // Keep PlantUML strokes and math geometry. Discard arbitrary CSS, including external resources.
        convertSvgDrawingStyles(element);
        const style = element.getAttribute('style');
        element.removeAttribute('style');
        if (
            style &&
            element.matches('span.artemis-math') &&
            /^(display:block;text-align:center;overflow-x:auto|display:inline-block;max-width:100%;overflow-x:auto;line-height:0;vertical-align:-?[\d.]+em)$/.test(style)
        ) {
            element.setAttribute('style', style);
        }
        if (style && element.matches('.artemis-math > img') && /^width:[\d.]+em;height:auto;max-width:none;vertical-align:bottom$/.test(style)) {
            element.setAttribute('style', style);
        }
        if (element.tagName !== 'A') {
            element.removeAttribute('href');
        }
        for (const attribute of ['fill', 'stroke']) {
            if (element.getAttribute(attribute)?.toLowerCase().includes('url(')) {
                element.removeAttribute(attribute);
            }
        }
        if (element.tagName === 'IMG' && !isImageSourceAllowed(element.getAttribute('src'))) {
            element.removeAttribute('src');
        }
    }
    return body.innerHTML;
}

/** One in-flight request per reader and exact set of rendering inputs. Nothing is written to the exercise or its submissions. */
@Service()
export class ProblemStatementRenderService {
    private readonly injector = inject(Injector);
    private readonly storage = inject(SessionStorageService);
    private readonly requests = new Map<string, Observable<string | undefined>>();
    private readonly starts: number[] = [];

    private session?: ExamSession;
    private readonly participationIds = new Map<number, number>();
    private prefetch?: Subscription;

    /** Pin the mode and scope to the issued exam. Store separately from local answers, only for this tab. */
    openExam(exam: StudentExam) {
        this.prefetch?.unsubscribe();
        this.participationIds.clear();
        this.session = undefined;
        if (!exam.id || !exam.exam?.id || !exam.exercises?.length || exam.submitted || exam.ended) {
            this.closeExam();
            return;
        }
        const user = this.injector.get(AccountService).userIdentity()?.id;
        if (!user || (exam.user?.id && user !== exam.user.id)) {
            this.closeExam();
            return;
        }
        const id = JSON.stringify([user, exam.exam.id, exam.id]);
        let previous: ExamSession | undefined;
        try {
            previous = this.storage.retrieve<ExamSession>(SESSION_KEY);
        } catch {
            // Private browsing can disable session storage.
        }
        this.session = previous?.id === id && previous.entries ? previous : { id, user, enabled: this.enabled(true), entries: {} };
        // Pin the disabled mode too. A server restart must not opt an ongoing exam into a new renderer.
        this.persist();
        if (!this.session.enabled) {
            return;
        }
        for (const exercise of exam.exercises) {
            const participation = exercise.studentParticipations?.[0]?.id;
            if (exercise.id && participation) {
                this.participationIds.set(exercise.id, participation);
            }
        }
        // Leave the first slot to the visible statement. Only issued exercise Markdown is prefetched.
        this.prefetch = from(exam.exercises)
            .pipe(
                filter((exercise) => !!exercise.problemStatement && !!exercise.id && this.participationIds.has(exercise.id)),
                concatMap((exercise) => timer(2200).pipe(concatMap(() => this.render(exercise.problemStatement!, undefined, { kind: 'exam', exerciseId: exercise.id! })))),
            )
            .subscribe();
    }

    /** Clearing these optional copies must never interrupt submission or remove an exam answer. */
    closeExam() {
        this.prefetch?.unsubscribe();
        this.session = undefined;
        this.participationIds.clear();
        this.persist();
    }

    private persist() {
        try {
            if (this.session) {
                this.storage.store(SESSION_KEY, this.session);
            } else {
                this.storage.remove(SESSION_KEY);
            }
        } catch {
            // Quota exhaustion only loses the optional rendered copies.
        }
    }

    enabled(liveExam = false) {
        if (liveExam && this.session) {
            return this.session.enabled;
        }
        const features = this.injector.get(ProfileService).getProfileInfo()?.activeModuleFeatures;
        return !!features?.includes(MODULE_FEATURE_SERVER_STATEMENTS) && (!liveExam || features.includes(MODULE_FEATURE_SERVER_EXAM_STATEMENTS));
    }

    /** Returns undefined when this installation cannot serve the statement. The issued Markdown remains available offline. */
    render(markdown: string, result?: Result, source?: StatementSource): Observable<string | undefined> {
        const liveId = source?.kind === 'exam' ? source.exerciseId : undefined;
        if (!this.enabled(liveId !== undefined) || markdown.length > 100_000 || !markdown.trim()) {
            return of(undefined);
        }
        // Saved statements derive feedback from the authorized participation on the server.
        const tests = new Map<number, { testId: number; testName: string; passed: boolean }>();
        for (const feedback of source?.kind === 'saved' ? [] : (result?.feedbacks ?? [])) {
            const id = feedback.testCase?.id;
            if (id !== undefined && feedback.positive !== undefined && !tests.has(id)) {
                const name = feedback.testCase?.testName ?? '';
                tests.set(id, { testId: id, testName: name.length <= 500 ? name : '', passed: feedback.positive });
            }
        }
        if (tests.size > 100) {
            return of(undefined);
        }
        const account = this.injector.get(AccountService);
        const user = account.userIdentity()?.id;
        if (liveId && this.session && this.session.user !== user) {
            this.closeExam();
            return of(undefined);
        }
        const body = {
            markdown,
            testResults: Array.from(tests.values()),
            mathMode: 'SERVER_SVG',
            includeCss: false,
            includeJs: false,
            inlineImages: false,
            darkMode: this.injector.get(ThemeService).currentTheme() === Theme.DARK,
            locale: this.injector.get(TranslateService).getCurrentLang() ?? 'en',
        };
        // Feedback and instructor views never enter session storage. Require an exact revision, participation, theme and locale.
        const session = liveId && !tests.size ? this.session : undefined;
        const participation = liveId && this.participationIds.get(liveId);
        const key = JSON.stringify([user, session?.id, participation, source, result?.id, body]);
        const cached = liveId && session?.entries[liveId];
        if (cached && cached.revision === key && typeof cached.html === 'string') {
            return of(statementBody('<div class="artemis-problem-statement">' + cached.html + '</div>'));
        }
        const pending = this.requests.get(key);
        if (pending) {
            return pending;
        }
        const now = Date.now();
        while (this.starts.length && this.starts[0] <= now - 60_000) {
            this.starts.shift();
        }
        if (this.starts.length >= 30 || !navigator.onLine) {
            return of(undefined);
        }
        this.starts.push(now);
        const http = this.injector.get(HttpClient);
        const context = new HttpContext().set(SKIP_HTTP_ERROR_ALERT, true);
        let response$: Observable<StatementResponse>;
        if (source?.kind === 'saved') {
            const params: Record<string, string | number | boolean> = { locale: body.locale, darkMode: body.darkMode, includeCss: false };
            if (source.participationId !== undefined) {
                params.participationId = source.participationId;
            }
            response$ = http.get<StatementResponse>(`api/exercise/exercises/${source.exerciseId}/problem-statement`, { params, context });
        } else {
            const endpoint = source?.kind === 'preview' ? `api/exercise/exercises/${source.exerciseId}/problem-statement/preview` : 'api/exercise/problem-statement/render';
            response$ = http.post<StatementResponse>(endpoint, body, { context });
        }
        const request = response$.pipe(
            timeout(10000),
            filter(() => user === account.userIdentity()?.id && (!session || this.session === session)),
            map((response) => {
                const html = response.mathMode === 'SERVER_SVG' && response.html ? statementBody(response.html) : undefined;
                if (html && liveId && session && participation && !response.mathDiagnostics?.some((issue) => issue.code === 'UNAVAILABLE') && key.length + html.length < 500_000) {
                    session.entries[liveId] = { revision: key, html };
                    for (const id of Object.keys(session.entries)) {
                        if (JSON.stringify(session.entries).length <= 1_000_000) {
                            break;
                        }
                        if (Number(id) !== liveId) {
                            delete session.entries[Number(id)];
                        }
                    }
                    this.persist();
                }
                return html;
            }),
            catchError(() => of(undefined)),
            finalize(() => this.requests.delete(key)),
            shareReplay({ bufferSize: 1, refCount: true }),
        );
        this.requests.set(key, request);
        return request;
    }
}
