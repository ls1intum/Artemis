import { ChangeDetectionStrategy, Component, DestroyRef, OnInit, computed, inject, signal } from '@angular/core';
import { takeUntilDestroyed, toSignal } from '@angular/core/rxjs-interop';
import { DatePipe } from '@angular/common';
import { filter, fromEvent, timeout, timer } from 'rxjs';

import { HealthModalComponent } from './health-modal.component';
import { HealthHistoryBarComponent } from './health-history-bar.component';
import { AdminHealthApi } from 'app/openapi/api/admin-health-api';
import { HealthGroup } from 'app/openapi/model/health-group';
import { HealthMetric } from 'app/openapi/model/health-metric';
import { ServiceHealth, ServiceHealthStatusEnum } from 'app/openapi/model/service-health';
import { SystemHealthOverview, SystemHealthOverviewStatusEnum } from 'app/openapi/model/system-health-overview';
import { HealthMetricSeverity, formatMetricValue, metricSeverity } from 'app/admin/health/health-metric.util';
import { faCircleCheck } from '@fortawesome/free-solid-svg-icons/faCircleCheck';
import { faCircleXmark } from '@fortawesome/free-solid-svg-icons/faCircleXmark';
import { faExclamation } from '@fortawesome/free-solid-svg-icons/faExclamation';
import { faEye } from '@fortawesome/free-solid-svg-icons/faEye';
import { faSync } from '@fortawesome/free-solid-svg-icons/faSync';
import { faTowerBroadcast } from '@fortawesome/free-solid-svg-icons/faTowerBroadcast';
import { faTriangleExclamation } from '@fortawesome/free-solid-svg-icons/faTriangleExclamation';
import { faUpRightFromSquare } from '@fortawesome/free-solid-svg-icons/faUpRightFromSquare';
import { TranslateService } from '@ngx-translate/core';
import { TranslateDirective } from 'app/foundation/language/translate.directive';
import { FaIconComponent } from '@fortawesome/angular-fontawesome';
import { ConnectionState, WebsocketService } from 'app/foundation/service/websocket.service';
import { ArtemisTranslatePipe } from 'app/foundation/pipes/artemis-translate.pipe';
import { AdminTitleBarTitleDirective } from 'app/admin/shared/admin-title-bar-title.directive';
import { AdminTitleBarActionsDirective } from 'app/admin/shared/admin-title-bar-actions.directive';
import { TumAetUiButtonComponent } from '@tumaet/ui-angular/button';
import { TumAetUiMessageComponent } from '@tumaet/ui-angular/message';
import { TumAetUiProgressSpinnerComponent } from '@tumaet/ui-angular/progress-spinner';
import { TumAetUiTableDirective } from '@tumaet/ui-angular/table-directive';
import { TumAetUiTableLayoutComponent } from '@tumaet/ui-angular/table-layout';
import { TumAetUiTagComponent, TumAetUiTagSeverity } from '@tumaet/ui-angular/tag';
import { TumAetUiTooltipDirective } from '@tumaet/ui-angular/tooltip';

/** How often the page loads the health again while it is open. */
const AUTO_REFRESH_INTERVAL_MS = 60_000;
/**
 * A stored check that is younger than this many seconds is shown as it is. One that is this old or older is shown at once, and a live check replaces it in the background.
 * The server gives the age in whole seconds rounded down, so "at least" is the rule that never reuses a check that is older than this.
 */
const SNAPSHOT_STALE_AFTER_SECONDS = 15;
/** How often the age of the shown check is brought up to date. */
const AGE_TICK_MS = 1_000;
/** A check that takes longer is given up, so that a request that hangs does not stop the automatic refresh. */
const REFRESH_TIMEOUT_MS = 30_000;

/** The look of the banner at the top for each overall status. The classes are complete strings so that Tailwind finds them. */
const BANNER_STYLE: Record<SystemHealthOverviewStatusEnum, { container: string; icon: string }> = {
    UP: { container: 'border-state-success bg-state-success/10', icon: 'text-state-success' },
    DEGRADED: { container: 'border-state-warning bg-state-warning/10', icon: 'text-state-warning' },
    DOWN: { container: 'border-state-danger bg-state-danger/10', icon: 'text-state-danger' },
};

/**
 * The health page of the administration: the overall status of the installation, and every service it depends on, grouped, with where it runs,
 * which product and version it is, and how it did in the last 30 minutes.
 */
@Component({
    selector: 'jhi-health',
    templateUrl: './health.component.html',
    changeDetection: ChangeDetectionStrategy.OnPush,
    imports: [
        TranslateDirective,
        FaIconComponent,
        DatePipe,
        ArtemisTranslatePipe,
        AdminTitleBarTitleDirective,
        AdminTitleBarActionsDirective,
        HealthModalComponent,
        HealthHistoryBarComponent,
        TumAetUiTagComponent,
        TumAetUiButtonComponent,
        TumAetUiMessageComponent,
        TumAetUiProgressSpinnerComponent,
        TumAetUiTableDirective,
        TumAetUiTableLayoutComponent,
        TumAetUiTooltipDirective,
    ],
})
export class HealthComponent implements OnInit {
    private readonly adminHealthApi = inject(AdminHealthApi);
    private readonly websocketService = inject(WebsocketService);
    private readonly translateService = inject(TranslateService);
    private readonly destroyRef = inject(DestroyRef);

    /** The result of the latest check. It stays visible while the next check runs, and when a check fails. */
    readonly overview = signal<SystemHealthOverview | undefined>(undefined);
    /** When the shown check arrived, so that the age of a check that stays visible keeps growing. A monotonic clock, so that a clock that is set back does not stop the age. */
    private readonly shownSince = signal(performance.now());
    private readonly clock = signal(performance.now());
    /** How old the shown check is now: the age that the server gave when it answered, plus the time since then. */
    readonly shownAgeSeconds = computed(() => {
        const overview = this.overview();
        return overview ? overview.ageSeconds + Math.max(0, Math.floor((this.clock() - this.shownSince()) / 1000)) : 0;
    });
    /** True if the latest check could not be completed, for example because the server could not be reached. */
    readonly loadFailed = signal(false);
    /** Drives the refresh button's loading spinner while a health check is in flight. */
    readonly isRefreshing = signal(false);

    readonly websocketConnected = toSignal(this.websocketService.connectionState, { initialValue: new ConnectionState(false, false) });

    /** Health modal visibility and data */
    readonly showHealthModal = signal(false);
    private readonly selectedKey = signal<string | undefined>(undefined);
    /** The selected service as of the latest check, so the open details follow the refreshes instead of showing the state at the time of the click. */
    readonly selectedService = computed<ServiceHealth | undefined>(() => {
        const key = this.selectedKey();
        return (this.overview()?.groups ?? []).flatMap((group) => group.services).find((service) => service.key === key);
    });

    /** The services that do not work, the ones that are down first. */
    readonly affectedServices = computed<ServiceHealth[]>(() => {
        const services = (this.overview()?.groups ?? []).flatMap((group) => group.services).filter((service) => service.status === 'DOWN' || service.status === 'DEGRADED');
        return services.sort((a, b) => Number(b.status === 'DOWN') - Number(a.status === 'DOWN'));
    });

    readonly upCount = computed(() => {
        const overview = this.overview();
        return overview ? overview.serviceCount - overview.degradedCount - overview.downCount - overview.unknownCount : 0;
    });

    protected readonly bannerStyle = computed(() => BANNER_STYLE[this.overview()?.status ?? 'UP']);
    protected readonly bannerIcon = computed(() => {
        switch (this.overview()?.status) {
            case 'DOWN':
                return faCircleXmark;
            case 'DEGRADED':
                return faTriangleExclamation;
            default:
                return faCircleCheck;
        }
    });

    /** Icons */
    protected readonly faSync = faSync;
    protected readonly faEye = faEye;
    protected readonly faTowerBroadcast = faTowerBroadcast;
    protected readonly faExclamation = faExclamation;
    protected readonly faUpRightFromSquare = faUpRightFromSquare;

    ngOnInit() {
        // The first load runs at once, the following ones keep the page current while an administrator watches it
        this.load();
        // A live check runs all health checks on the server, so a tab that nobody looks at does not poll, and catches up when it becomes visible again
        timer(AUTO_REFRESH_INTERVAL_MS, AUTO_REFRESH_INTERVAL_MS)
            .pipe(
                filter(() => document.visibilityState !== 'hidden'),
                takeUntilDestroyed(this.destroyRef),
            )
            .subscribe(() => this.load());
        timer(AGE_TICK_MS, AGE_TICK_MS)
            .pipe(
                filter(() => document.visibilityState !== 'hidden'),
                takeUntilDestroyed(this.destroyRef),
            )
            .subscribe(() => this.clock.set(performance.now()));
        fromEvent(document, 'visibilitychange')
            .pipe(
                filter(() => document.visibilityState === 'visible'),
                takeUntilDestroyed(this.destroyRef),
            )
            .subscribe(() => this.load());
    }

    getBadgeSeverity(status: ServiceHealthStatusEnum): TumAetUiTagSeverity {
        switch (status) {
            case 'UP':
                return 'success';
            case 'DEGRADED':
                return 'warn';
            case 'DOWN':
                return 'danger';
            default:
                return 'secondary';
        }
    }

    /**
     * Shows the latest stored check at once, and checks all services in the background if that check is older than {@link SNAPSHOT_STALE_AFTER_SECONDS} or cannot be loaded.
     * A request that is still running is not started a second time.
     */
    load(): void {
        if (this.isRefreshing()) {
            return;
        }
        this.isRefreshing.set(true);
        this.adminHealthApi
            .getHealth()
            .pipe(timeout(REFRESH_TIMEOUT_MS), takeUntilDestroyed(this.destroyRef))
            .subscribe({
                next: (overview) => {
                    const shown = this.overview();
                    if (shown && Date.parse(overview.checkedAt) < Date.parse(shown.checkedAt)) {
                        // A live check whose result could not be stored is newer than the stored one, so the stored one must not replace it
                        this.runLiveCheck();
                        return;
                    }
                    this.show(overview);
                    this.loadFailed.set(false);
                    if (overview.ageSeconds >= SNAPSHOT_STALE_AFTER_SECONDS) {
                        this.runLiveCheck();
                    } else {
                        this.isRefreshing.set(false);
                    }
                },
                error: () => this.runLiveCheck(),
            });
    }

    /** Checks all services now, which is what the refresh button does. A request that is still running is not started a second time. */
    refresh(): void {
        if (this.isRefreshing()) {
            return;
        }
        this.isRefreshing.set(true);
        this.runLiveCheck();
    }

    /** Checks all services now. The result replaces what is shown, and if the check fails, what is shown stays. */
    private runLiveCheck(): void {
        this.adminHealthApi
            .getHealth(true)
            .pipe(timeout(REFRESH_TIMEOUT_MS), takeUntilDestroyed(this.destroyRef))
            .subscribe({
                next: (overview) => {
                    this.show(overview);
                    this.loadFailed.set(false);
                    this.isRefreshing.set(false);
                },
                error: () => {
                    this.loadFailed.set(true);
                    this.isRefreshing.set(false);
                },
            });
    }

    private show(overview: SystemHealthOverview): void {
        const now = performance.now();
        this.overview.set(overview);
        this.shownSince.set(now);
        this.clock.set(now);
    }

    showHealth(service: ServiceHealth): void {
        this.selectedKey.set(service.key);
        this.showHealthModal.set(true);
    }

    /** The address if a browser can open it. A JDBC or Redis address, or a host with a port, is shown as text. */
    webUrl(url: string | undefined): string | undefined {
        return url && /^https?:\/\//i.test(url) ? url : undefined;
    }

    /** How many of the services of a group work. */
    operationalCount(group: HealthGroup): number {
        return group.services.filter((service) => service.status === 'UP').length;
    }

    metricLabel(metric: HealthMetric): string {
        return formatMetricValue(metric, this.translateService.getCurrentLang() ?? 'en');
    }

    metricSeverity(metric: HealthMetric): HealthMetricSeverity {
        return metricSeverity(metric);
    }
}
