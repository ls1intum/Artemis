import { HttpClient, HttpContext } from '@angular/common/http';
import { Injector, Service, inject } from '@angular/core';
import { TranslateService } from '@ngx-translate/core';
import { MODULE_FEATURE_SERVER_STATEMENTS } from 'app/app.constants';
import { AccountService } from 'app/core/auth/account.service';
import { ProfileService } from 'app/core/layouts/profiles/shared/profile.service';
import { SKIP_HTTP_ERROR_ALERT } from 'app/core/interceptor/errorhandler.interceptor';
import { Theme, ThemeService } from 'app/core/theme/shared/theme.service';
import type { Result } from 'app/exercise/shared/entities/result/result.model';
import { formatServerHtml, needsFormat, sanitizeServerHtml } from 'app/foundation/util/server-html.util';
import type { StudentExam } from 'app/exam/shared/entities/student-exam.model';
import { SessionStorageService } from 'app/foundation/service/session-storage.service';
import { Observable, Subscription, catchError, concatMap, filter, finalize, from, map, of, shareReplay, switchMap, timeout, timer } from 'rxjs';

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
    return sanitizeServerHtml(html, '.artemis-problem-statement');
}

function formatted(html: string | undefined): Observable<string | undefined> {
    return needsFormat(html) ? from(formatServerHtml(html)) : of(html);
}

/** One in-flight request per reader and exact set of rendering inputs. Nothing is written to the exercise or its submissions. */
@Service()
export class ProblemStatementRenderService {
    private readonly injector = inject(Injector);
    private readonly storage = inject(SessionStorageService);
    private readonly requests = new Map<string, Observable<string | undefined>>();

    private session?: ExamSession;
    private examRequests = new Map<string, Observable<string | undefined>>();
    private readonly participationIds = new Map<number, number>();
    private readonly latestExamRevision = new Map<number, string>();
    private prefetch?: Subscription;

    /** Pin the mode and scope to the issued exam. Store separately from local answers, only for this tab. */
    openExam(exam: StudentExam) {
        if (exam.submitted || exam.ended) {
            this.closeExam(exam.exam?.id, exam.id);
            return;
        }
        if (!exam.id || !exam.exam?.id || !exam.exercises?.length) {
            this.clearExam();
            return;
        }
        const user = this.injector.get(AccountService).userIdentity()?.id;
        if (!user || (exam.user?.id && user !== exam.user.id)) {
            this.clearExam();
            return;
        }
        this.prefetch?.unsubscribe();
        this.participationIds.clear();
        const id = JSON.stringify([user, exam.exam.id, exam.id]);
        // Readers may still be awaiting a response on this very attempt. Preserve its identity and in-memory copies.
        if (this.session?.id !== id) {
            this.latestExamRevision.clear();
            this.examRequests = new Map();
            this.session = undefined;
            const previous = this.storedSession();
            this.session = previous?.id === id && previous.entries ? previous : { id, user, enabled: this.enabled(true), entries: {} };
        }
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
                concatMap((exercise) =>
                    timer(2200).pipe(
                        // A reader may already have requested a correction while the original text waited in the queue.
                        filter(() => !this.latestExamRevision.has(exercise.id!)),
                        concatMap(() => this.render(exercise.problemStatement!, undefined, { kind: 'exam', exerciseId: exercise.id! })),
                    ),
                ),
            )
            .subscribe();
    }

    /** A delayed hand-in must never clear another attempt that has since opened in the same tab. */
    closeExam(examId: number | undefined, studentExamId: number | undefined) {
        const session = this.session ?? this.storedSession();
        if (session && examId && studentExamId && session.id === JSON.stringify([session.user, examId, studentExamId])) {
            this.clearExam();
        }
    }

    private storedSession(): ExamSession | undefined {
        try {
            return this.storage.retrieve<ExamSession>(SESSION_KEY);
        } catch {
            // Private browsing can disable session storage.
            return undefined;
        }
    }

    private clearExam() {
        this.latestExamRevision.clear();
        this.examRequests = new Map();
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
        return !!this.injector.get(ProfileService).getProfileInfo()?.activeModuleFeatures?.includes(MODULE_FEATURE_SERVER_STATEMENTS);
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
        if (tests.size > 1000) {
            return of(undefined);
        }
        const account = this.injector.get(AccountService);
        const user = account.userIdentity()?.id;
        if (liveId && this.session && this.session.user !== user) {
            this.clearExam();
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
        const session = liveId ? this.session : undefined;
        const participation = liveId && this.participationIds.get(liveId);
        // An empty result does not change the exam POST. Saved statements still depend on the result on the server.
        const resultId = liveId && !tests.size ? undefined : result?.id;
        const key = JSON.stringify([user, session?.id, participation, source, resultId, body]);
        if (liveId && session && !tests.size && participation) {
            // Record the newest request before checking the cache. An older response must never replace that revision.
            this.latestExamRevision.set(liveId, key);
        }
        const cached = liveId && !tests.size && session?.entries[liveId];
        if (cached && cached.revision === key && typeof cached.html === 'string') {
            return formatted(statementBody('<div class="artemis-problem-statement">' + cached.html + '</div>'));
        }
        const requests = session ? this.examRequests : this.requests;
        const pending = requests.get(key);
        if (pending) {
            return pending;
        }
        if (!navigator.onLine) {
            return of(undefined);
        }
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
            map((response) => {
                if (user !== account.userIdentity()?.id || (session && this.session !== session) || response.mathDiagnostics?.some((issue) => issue.code === 'UNAVAILABLE')) {
                    return undefined;
                }
                const html = response.mathMode === 'SERVER_SVG' && response.html ? statementBody(response.html) : undefined;
                if (html && liveId && session && !tests.size && participation && this.latestExamRevision.get(liveId) === key && key.length + html.length < 500_000) {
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
            switchMap((html) => formatted(html)),
            catchError(() => of(undefined)),
            finalize(() => requests.delete(key)),
            shareReplay({ bufferSize: 1, refCount: true }),
        );
        requests.set(key, request);
        return request;
    }
}
