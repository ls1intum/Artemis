/**
 * Vitest tests for HealthComponent.
 */
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { provideHttpClient } from '@angular/common/http';
import { provideHttpClientTesting } from '@angular/common/http/testing';
import { TranslateService } from '@ngx-translate/core';
import { NEVER, Subject, of, throwError } from 'rxjs';

import { HealthComponent } from 'app/admin/health/health.component';
import { HealthService } from 'app/admin/health/health.service';
import { ServiceHealth, SystemHealthOverview } from 'app/admin/health/health.model';
import { WebsocketService } from 'app/foundation/service/websocket.service';
import { MockWebsocketService } from 'test/helpers/mocks/service/mock-websocket.service';
import { MockTranslateService } from 'test/helpers/mocks/service/mock-translate.service';

const history = (...statuses: NonNullable<ServiceHealth['history']>) => statuses;

function service(key: string, group: string, status: ServiceHealth['status'], extra: Partial<ServiceHealth> = {}): ServiceHealth {
    return { key, group, status, responseTimeMs: 5, history: history('UP', status), ...extra };
}

const OVERVIEW: SystemHealthOverview = {
    status: 'DOWN',
    serviceCount: 4,
    degradedCount: 1,
    downCount: 1,
    unknownCount: 0,
    checkedAt: '2026-12-14T10:00:00Z',
    historyIntervalSeconds: 60,
    groups: [
        {
            id: 'infrastructure',
            status: 'DOWN',
            services: [
                service('db', 'infrastructure', 'DOWN', { product: 'PostgreSQL', version: '17.2', url: 'jdbc:postgresql://db:5432/artemis' }),
                service('ping', 'infrastructure', 'UP'),
            ],
        },
        {
            id: 'build',
            status: 'UP',
            services: [
                service('continuousIntegrationServer', 'build', 'UP', {
                    product: 'Artemis Local CI',
                    metrics: [
                        { id: 'buildAgents', unit: 'COUNT', value: 3, max: 4 },
                        { id: 'buildJobs', unit: 'COUNT', value: 7, max: 24 },
                        { id: 'queuedJobs', unit: 'COUNT', value: 2 },
                    ],
                    details: { buildAgents: [] },
                }),
            ],
        },
        { id: 'intelligence', status: 'DEGRADED', services: [service('athena', 'intelligence', 'DEGRADED', { version: '1.4.0' })] },
    ],
};

describe('HealthComponent', () => {
    let comp: HealthComponent;
    let fixture: ComponentFixture<HealthComponent>;
    let healthService: HealthService;
    let websocket: MockWebsocketService;

    beforeEach(async () => {
        await TestBed.configureTestingModule({
            imports: [HealthComponent],
            providers: [
                provideHttpClient(),
                provideHttpClientTesting(),
                { provide: TranslateService, useClass: MockTranslateService },
                { provide: WebsocketService, useClass: MockWebsocketService },
            ],
        }).compileComponents();

        healthService = TestBed.inject(HealthService);
        websocket = TestBed.inject(WebsocketService) as unknown as MockWebsocketService;
    });

    afterEach(() => {
        vi.restoreAllMocks();
    });

    function create(response: SystemHealthOverview = OVERVIEW) {
        vi.spyOn(healthService, 'getLatestHealth').mockReturnValue(of(response));
        vi.spyOn(healthService, 'checkHealth').mockReturnValue(of(response));
        fixture = TestBed.createComponent(HealthComponent);
        comp = fixture.componentInstance;
        fixture.detectChanges();
        return fixture.nativeElement as HTMLElement;
    }

    it.each([
        ['UP', 'success'],
        ['DEGRADED', 'warn'],
        ['DOWN', 'danger'],
        ['UNKNOWN', 'secondary'],
    ] as const)('should map status %s to severity %s', (status, severity) => {
        create();
        expect(comp.getBadgeSeverity(status)).toBe(severity);
    });

    it('should load the overview when the page opens', () => {
        create();

        expect(healthService.getLatestHealth).toHaveBeenCalledOnce();
        expect(healthService.checkHealth).not.toHaveBeenCalled();
        expect(comp.overview()).toEqual(OVERVIEW);
        expect(comp.loadFailed()).toBe(false);
    });

    it('should list the affected services with the ones that are down first', () => {
        create();

        expect(comp.affectedServices().map((affected) => affected.key)).toEqual(['db', 'athena']);
    });

    it('should count the services that work', () => {
        create();

        expect(comp.upCount()).toBe(2);
    });

    it('should keep the last result and report a failure when a check fails', () => {
        create();
        vi.spyOn(healthService, 'checkHealth').mockReturnValue(throwError(() => new Error('offline')));

        comp.refresh();

        expect(comp.loadFailed()).toBe(true);
        expect(comp.overview()).toEqual(OVERVIEW);
        expect(comp.isRefreshing()).toBe(false);
    });

    it('should not start a second check while one is running', () => {
        create();
        comp.isRefreshing.set(true);

        comp.refresh();

        expect(healthService.checkHealth).not.toHaveBeenCalled();
    });

    it('should open the details of a service', () => {
        create();
        const db = OVERVIEW.groups[0].services[0];

        comp.showHealth(db);

        expect(comp.selectedService()).toBe(db);
        expect(comp.showHealthModal()).toBe(true);
    });

    it('should show the overall status and how many services are affected', () => {
        const element = create();

        const banner = element.querySelector('[data-testid="overall-status"]')!;
        expect(banner.getAttribute('data-status')).toBe('DOWN');
        expect(banner.querySelector('[data-testid="overall-status-text"]')!.textContent).toContain('health.overall.DOWN');
        expect(banner.querySelectorAll('[data-testid="affected-services"] tumaet-ui-tag')).toHaveLength(2);
    });

    it('should not claim that all services work while the state of one is unknown', () => {
        const element = create({ ...OVERVIEW, status: 'UP', downCount: 0, degradedCount: 0, unknownCount: 1 });

        const summary = element.querySelector('[data-testid="overall-status-summary"]')!.textContent!;
        expect(summary).toContain('health.overall.summary.unknown');
        expect(summary).not.toContain('health.overall.summary.allUp');
    });

    it('should say that all services work if every one of them is up', () => {
        const element = create({ ...OVERVIEW, status: 'UP', downCount: 0, degradedCount: 0, unknownCount: 0 });

        expect(element.querySelector('[data-testid="overall-status-summary"]')!.textContent).toContain('health.overall.summary.allUp');
    });

    it('should group the services and show the status of each one', () => {
        const element = create();

        expect(element.querySelectorAll('tbody[data-testid^="health-group-"]').length).toBe(4);
        expect(element.querySelector('#db')!.getAttribute('data-status')).toBe('DOWN');
        expect(element.querySelector('#db [data-testid="status-cell"]')!.textContent).toContain('health.status.DOWN');
        expect(element.querySelector('#athena [data-testid="version-info"]')!.textContent).toContain('1.4.0');
    });

    it('should show product, version and address of a service', () => {
        const element = create();

        const info = element.querySelector('#db [data-testid="product-info"]')!.textContent!;
        expect(info).toContain('PostgreSQL');
        expect(info).toContain('17.2');
        expect(element.querySelector('#db [data-testid="url-tag"]')!.textContent).toContain('jdbc:postgresql://db:5432/artemis');
    });

    it('should show the build agents and jobs of the continuous integration server without opening the details', () => {
        const element = create();

        const metrics = element.querySelector('#continuousIntegrationServer [data-testid="service-metrics"]')!.textContent!;
        expect(metrics).toContain('3 / 4');
        expect(metrics).toContain('7 / 24');
        expect(metrics).toContain('2');
    });

    it('should draw the history of every service', () => {
        const element = create();

        expect(element.querySelectorAll('#db jhi-health-history-bar [data-status]')).toHaveLength(2);
    });

    it('should summarize the services in a footer that is not part of the scrolling body', () => {
        const element = create();

        const frame = element.querySelector('tumaet-ui-table-layout')!;
        const footer = frame.querySelector('[data-testid="health-footer"]')!;
        // The footer is a sibling of the scrolling body, so no row can show up behind it.
        expect(footer.parentElement).toBe(frame);
        expect(frame.querySelector('[data-testid="table-scroll-body"]')!.contains(footer)).toBe(false);
        expect(footer.querySelector('[data-testid="footer-down"]')!.textContent).toContain('health.footer.down');
    });

    it('should scroll the services under the column header inside the frame', () => {
        const element = create();

        const body = element.querySelector('tumaet-ui-table-layout [data-testid="table-scroll-body"]')!;
        expect(body.querySelector('table[data-testid="healthCheck"] thead')).not.toBeNull();
    });

    it('should show the connection of this browser to the server', () => {
        const element = create();
        const status = () => element.querySelector('[data-testid="websocketConnection"] [data-testid="status-cell"]')!.textContent;

        expect(status()).toContain('connectionStatus.connected');

        websocket.disconnect();
        fixture.detectChanges();

        expect(status()).toContain('connectionStatus.disconnected');
    });

    it('should show an error message if the first check fails', () => {
        vi.spyOn(healthService, 'getLatestHealth').mockReturnValue(throwError(() => new Error('offline')));
        vi.spyOn(healthService, 'checkHealth').mockReturnValue(throwError(() => new Error('offline')));
        fixture = TestBed.createComponent(HealthComponent);
        fixture.detectChanges();

        const element = fixture.nativeElement as HTMLElement;
        expect(element.querySelector('[data-testid="health-load-error"]')).not.toBeNull();
        expect(element.querySelector('[data-testid="healthCheck"]')).toBeNull();
    });

    it('should show a service that reports no version, like an Apollon converter that predates the version, without a version and without an error', () => {
        const withoutVersion: SystemHealthOverview = {
            ...OVERVIEW,
            groups: [
                {
                    id: 'infrastructure',
                    status: 'UP',
                    services: [
                        service('apollon', 'infrastructure', 'UP', { product: 'Apollon converter', url: 'https://apollon.example.org' }),
                        service('weaviate', 'infrastructure', 'UP'),
                    ],
                },
            ],
        };

        const element = create(withoutVersion);

        expect(element.querySelector('[data-testid="health-load-error"]')).toBeNull();
        expect(element.querySelector('#apollon [data-testid="product-info"]')!.textContent).toContain('Apollon converter');
        expect(element.querySelector('#apollon [data-testid="version-info"]')).toBeNull();
        expect(element.querySelector('#apollon')!.textContent).not.toContain('undefined');
        // Nothing is known about a service that reports neither a product nor a version, so no empty line is drawn for it
        expect(element.querySelector('#weaviate [data-testid="product-info"]')).toBeNull();
    });

    it('should draw no history for a service that has none', () => {
        const withoutHistory: SystemHealthOverview = {
            ...OVERVIEW,
            groups: [{ id: 'infrastructure', status: 'UP', services: [service('ping', 'infrastructure', 'UP', { history: undefined }), service('db', 'infrastructure', 'UP')] }],
        };

        const element = create(withoutHistory);

        expect(element.querySelector('#ping jhi-health-history-bar')).toBeNull();
        expect(element.querySelector('#db jhi-health-history-bar')).not.toBeNull();
    });

    it('should link only addresses that a browser can open', () => {
        const element = create({
            ...OVERVIEW,
            groups: [
                {
                    id: 'infrastructure',
                    status: 'UP',
                    services: [
                        service('db', 'infrastructure', 'UP', { url: 'jdbc:postgresql://db:5432/artemis' }),
                        service('athena', 'infrastructure', 'UP', { url: 'https://athena.example.org' }),
                    ],
                },
            ],
        });

        expect(element.querySelector('#db [data-testid="url-tag"]')!.hasAttribute('href')).toBe(false);
        expect(element.querySelector('#athena [data-testid="url-tag"]')!.getAttribute('href')).toBe('https://athena.example.org');
    });

    it('should announce the status of the banner but not the time of the check', () => {
        const element = create();

        const banner = element.querySelector('[data-testid="overall-status"]')!;
        expect(banner.hasAttribute('aria-live')).toBe(false);
        expect(banner.querySelector('[role="status"] [data-testid="overall-status-text"]')).not.toBeNull();
        expect(banner.querySelector('[role="status"]')!.textContent).not.toContain('health.checkedAt');
    });

    it('should keep the open details current when the next check has a different result', () => {
        create();
        comp.showHealth(OVERVIEW.groups[0].services[0]);
        expect(comp.selectedService()!.status).toBe('DOWN');

        const recovered: SystemHealthOverview = { ...OVERVIEW, groups: [{ id: 'infrastructure', status: 'UP', services: [service('db', 'infrastructure', 'UP')] }] };
        (healthService.checkHealth as ReturnType<typeof vi.fn>).mockReturnValue(of(recovered));
        comp.refresh();

        expect(comp.selectedService()!.status).toBe('UP');
    });

    describe('stored check and live check', () => {
        const withAge = (ageSeconds?: number): SystemHealthOverview => ({ ...OVERVIEW, ageSeconds });
        const LIVE: SystemHealthOverview = { ...OVERVIEW, status: 'UP', checkedAt: '2026-12-14T10:01:00Z', ageSeconds: 0 };

        it('should not check live when the stored check is fresh', () => {
            create(withAge(5));

            expect(healthService.checkHealth).not.toHaveBeenCalled();
            expect(comp.overview()).toEqual(withAge(5));
            expect(comp.isRefreshing()).toBe(false);
        });

        it('should treat a missing age as fresh', () => {
            create(withAge(undefined));

            expect(healthService.checkHealth).not.toHaveBeenCalled();
            expect(comp.isRefreshing()).toBe(false);
        });

        it.each([
            [14, false],
            [15, true],
        ])('should decide for a stored check of %s seconds whether a live check follows: %s', (ageSeconds, live) => {
            create(withAge(ageSeconds));

            expect(vi.mocked(healthService.checkHealth).mock.calls.length > 0).toBe(live);
        });

        it('should show an old stored check at once and replace it with the live check', () => {
            const live = new Subject<SystemHealthOverview>();
            vi.spyOn(healthService, 'getLatestHealth').mockReturnValue(of(withAge(42)));
            vi.spyOn(healthService, 'checkHealth').mockReturnValue(live);
            fixture = TestBed.createComponent(HealthComponent);
            comp = fixture.componentInstance;
            fixture.detectChanges();

            expect(comp.overview()).toEqual(withAge(42));
            expect(comp.isRefreshing()).toBe(true);
            const element = fixture.nativeElement as HTMLElement;
            expect(element.querySelector('[data-testid="health-updating"]')).not.toBeNull();
            expect(element.textContent).toContain('health.snapshotAge');

            live.next(LIVE);
            fixture.detectChanges();

            expect(comp.overview()).toEqual(LIVE);
            expect(comp.isRefreshing()).toBe(false);
            expect(element.querySelector('[data-testid="health-updating"]')).toBeNull();
        });

        it('should keep the old stored check and report a failure when the live check fails', () => {
            vi.spyOn(healthService, 'getLatestHealth').mockReturnValue(of(withAge(42)));
            vi.spyOn(healthService, 'checkHealth').mockReturnValue(throwError(() => new Error('offline')));
            fixture = TestBed.createComponent(HealthComponent);
            comp = fixture.componentInstance;
            fixture.detectChanges();

            expect(comp.overview()).toEqual(withAge(42));
            expect(comp.loadFailed()).toBe(true);
            expect(comp.isRefreshing()).toBe(false);
            expect((fixture.nativeElement as HTMLElement).querySelector('[data-testid="healthCheck"]')).not.toBeNull();
        });

        it('should check live when the stored check cannot be loaded', () => {
            vi.spyOn(healthService, 'getLatestHealth').mockReturnValue(throwError(() => new Error('offline')));
            vi.spyOn(healthService, 'checkHealth').mockReturnValue(of(LIVE));
            fixture = TestBed.createComponent(HealthComponent);
            comp = fixture.componentInstance;
            fixture.detectChanges();

            expect(healthService.checkHealth).toHaveBeenCalledOnce();
            expect(comp.overview()).toEqual(LIVE);
            expect(comp.loadFailed()).toBe(false);
        });

        it('should check live and not load the stored check when the refresh button is used', () => {
            create(withAge(5));
            vi.mocked(healthService.getLatestHealth).mockClear();

            comp.refresh();

            expect(healthService.checkHealth).toHaveBeenCalledOnce();
            expect(healthService.getLatestHealth).not.toHaveBeenCalled();
        });

        it('should not start another request while the live check after an old stored check is running', () => {
            vi.spyOn(healthService, 'getLatestHealth').mockReturnValue(of(withAge(42)));
            vi.spyOn(healthService, 'checkHealth').mockReturnValue(NEVER);
            fixture = TestBed.createComponent(HealthComponent);
            comp = fixture.componentInstance;
            fixture.detectChanges();

            comp.load();
            comp.refresh();

            expect(healthService.getLatestHealth).toHaveBeenCalledOnce();
            expect(healthService.checkHealth).toHaveBeenCalledOnce();
        });
    });

    describe('a stored check that is older than the one that is shown', () => {
        it('should not replace the newer check and should check live instead', () => {
            const newer: SystemHealthOverview = { ...OVERVIEW, status: 'DOWN', checkedAt: '2026-12-14T10:01:00Z', ageSeconds: 0 };
            const older: SystemHealthOverview = { ...OVERVIEW, status: 'UP', checkedAt: '2026-12-14T10:00:50Z', ageSeconds: 5 };
            create(newer);
            vi.mocked(healthService.getLatestHealth).mockReturnValue(of(older));
            vi.mocked(healthService.checkHealth).mockClear();
            vi.mocked(healthService.checkHealth).mockReturnValue(NEVER);

            comp.load();

            expect(comp.overview()).toEqual(newer);
            expect(healthService.checkHealth).toHaveBeenCalledOnce();
        });

        it('should replace the shown check with a stored check that is as new', () => {
            const shown: SystemHealthOverview = { ...OVERVIEW, status: 'DOWN', checkedAt: '2026-12-14T10:01:00Z', ageSeconds: 0 };
            const same: SystemHealthOverview = { ...OVERVIEW, status: 'UP', checkedAt: '2026-12-14T10:01:00Z', ageSeconds: 3 };
            create(shown);
            vi.mocked(healthService.getLatestHealth).mockReturnValue(of(same));

            comp.load();

            expect(comp.overview()).toEqual(same);
        });
    });

    describe('with timers', () => {
        beforeEach(() => {
            vi.useFakeTimers();
        });

        afterEach(() => {
            vi.useRealTimers();
        });

        it('should give up a check that does not answer, so that the refresh is not stuck', () => {
            vi.spyOn(healthService, 'getLatestHealth').mockReturnValue(throwError(() => new Error('offline')));
            vi.spyOn(healthService, 'checkHealth').mockReturnValue(NEVER);
            fixture = TestBed.createComponent(HealthComponent);
            comp = fixture.componentInstance;
            fixture.detectChanges();
            expect(comp.isRefreshing()).toBe(true);

            vi.advanceTimersByTime(30_001);

            expect(comp.isRefreshing()).toBe(false);
            expect(comp.loadFailed()).toBe(true);
        });

        it('should not check while the tab is hidden, and check again when it is shown', () => {
            const visibility = vi.spyOn(document, 'visibilityState', 'get').mockReturnValue('hidden');
            create();

            vi.advanceTimersByTime(60_000);
            expect(healthService.getLatestHealth).toHaveBeenCalledOnce();

            visibility.mockReturnValue('visible');
            document.dispatchEvent(new Event('visibilitychange'));
            expect(healthService.getLatestHealth).toHaveBeenCalledTimes(2);
        });

        it('should keep counting the age of a result that stays visible after a failed live check', () => {
            vi.spyOn(healthService, 'getLatestHealth').mockReturnValue(of({ ...OVERVIEW, ageSeconds: 42 }));
            vi.spyOn(healthService, 'checkHealth').mockReturnValue(throwError(() => new Error('offline')));
            fixture = TestBed.createComponent(HealthComponent);
            comp = fixture.componentInstance;
            fixture.detectChanges();
            expect(comp.shownAgeSeconds()).toBe(42);

            vi.advanceTimersByTime(10_000);

            expect(comp.shownAgeSeconds()).toBe(52);
        });

        it('should start counting at the age that the server gave when that age is zero', () => {
            create({ ...OVERVIEW, ageSeconds: 0 });
            const element = fixture.nativeElement as HTMLElement;
            expect(element.querySelector('[data-testid="health-age"]')).toBeNull();

            vi.advanceTimersByTime(5_000);
            fixture.detectChanges();

            expect(comp.shownAgeSeconds()).toBe(5);
            expect(element.querySelector('[data-testid="health-age"]')).not.toBeNull();
        });

        it('should keep counting when the clock of the computer is set back', () => {
            create({ ...OVERVIEW, ageSeconds: 0 });
            vi.advanceTimersByTime(5_000);
            vi.spyOn(Date, 'now').mockReturnValue(Date.now() - 3_600_000);

            vi.advanceTimersByTime(5_000);

            expect(comp.shownAgeSeconds()).toBe(10);
        });

        it('should start counting again from the age of a new result', () => {
            create({ ...OVERVIEW, ageSeconds: 0 });
            vi.advanceTimersByTime(20_000);
            vi.mocked(healthService.checkHealth).mockReturnValue(of({ ...OVERVIEW, ageSeconds: 0 }));

            comp.refresh();

            expect(comp.shownAgeSeconds()).toBe(0);
        });

        it('should fall back to a live check when the stored check does not answer', () => {
            vi.spyOn(healthService, 'getLatestHealth').mockReturnValue(NEVER);
            vi.spyOn(healthService, 'checkHealth').mockReturnValue(of(OVERVIEW));
            fixture = TestBed.createComponent(HealthComponent);
            comp = fixture.componentInstance;
            fixture.detectChanges();

            vi.advanceTimersByTime(30_001);

            expect(healthService.checkHealth).toHaveBeenCalledOnce();
            expect(comp.overview()).toEqual(OVERVIEW);
        });
    });
});
