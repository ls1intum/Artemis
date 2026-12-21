import { ChangeDetectionStrategy, Component, OnInit, computed, inject, signal } from '@angular/core';
import { toSignal } from '@angular/core/rxjs-interop';
import { NgTemplateOutlet } from '@angular/common';
import { FormsModule } from '@angular/forms';
import { Subscription, map } from 'rxjs';

import { faCircleInfo } from '@fortawesome/free-solid-svg-icons/faCircleInfo';
import { faEnvelope } from '@fortawesome/free-solid-svg-icons/faEnvelope';
import { faSearch } from '@fortawesome/free-solid-svg-icons/faSearch';
import { faSpinner } from '@fortawesome/free-solid-svg-icons/faSpinner';
import { FaIconComponent } from '@fortawesome/angular-fontawesome';

import { TumAetUiButtonDirective } from '@tumaet/ui-angular/button';
import { TumAetUiIconFieldComponent } from '@tumaet/ui-angular/icon-field';
import { TumAetUiInputDirective } from '@tumaet/ui-angular/input';
import { TumAetUiMessageComponent } from '@tumaet/ui-angular/message';
import { TumAetUiPopoverComponent, TumAetUiPopoverTriggerDirective } from '@tumaet/ui-angular/popover';
import { TumAetUiSelectComponent } from '@tumaet/ui-angular/select';
import { TumAetUiSelectButtonComponent } from '@tumaet/ui-angular/select-button';
import { TumAetUiTabComponent, TumAetUiTabListComponent, TumAetUiTabsComponent } from '@tumaet/ui-angular/tabs';
import { TumAetUiTagComponent } from '@tumaet/ui-angular/tag';
import { TumAetUiToggleSwitchComponent } from '@tumaet/ui-angular/toggle-switch';

import { TranslateService } from '@ngx-translate/core';
import { TranslateDirective } from 'app/foundation/language/translate.directive';
import { ArtemisTranslatePipe } from 'app/foundation/pipes/artemis-translate.pipe';
import { AdminTitleBarTitleDirective } from 'app/admin/shared/admin-title-bar-title.directive';
import { AdminTitleBarActionsDirective } from 'app/admin/shared/admin-title-bar-actions.directive';
import { AlertService } from 'app/foundation/service/alert.service';

import { FeatureUsageService } from './feature-usage.service';
import {
    FEATURE_USAGE_CALLER_ROLES,
    FEATURE_USAGE_WINDOWS_IN_DAYS,
    FeatureAdoption,
    FeatureStatusFilter,
    FeatureUsageEndpoint,
    FeatureUsageOverview,
    FeatureUsageStatus,
    PRODUCT_AREAS,
    UserFeatureUsage,
} from './feature-usage.model';
import { areaTranslationKey, featureTranslationKey, groupAdoptionByFeature, groupEndpointsByFeature, matchesStatusFilter } from './feature-usage.util';
import { FeatureUsageTableComponent } from './feature-usage-table/feature-usage-table.component';
import { FeatureUsageOverviewComponent } from './feature-usage-overview/feature-usage-overview.component';
import { FeatureUsageAdoptionComponent } from './feature-usage-adoption/feature-usage-adoption.component';
import { FeatureUsageEndpointsComponent } from './feature-usage-endpoints/feature-usage-endpoints.component';

const MILLISECONDS_PER_DAY = 24 * 60 * 60 * 1000;

const ALL_AREAS = '';

const ALL_ROLES = '';

/** Tab order: the overview first, because it answers the question the page is opened for, then the features behind it, then the technical views. */
export const TAB_OVERVIEW = 0;
export const TAB_FEATURES = 1;
export const TAB_ADOPTION = 2;
export const TAB_ENDPOINTS = 3;

/**
 * Admin page for the built-in feature usage analysis.
 *
 * It opens on an overview that says in one screen whether use is going up or down, which areas are alive and which features
 * grew, shrank, stopped or were never used. Behind it, one table fills the whole screen: a row per feature, sortable,
 * filterable by what became of it, with the details one click away. What the page counts and what it cannot see is
 * explained behind the info button instead of above the table.
 *
 * Use means actions and views. The automatic calls the client makes on its own are reported next to them, but never
 * counted as use: counted together, a status probe on a busy page made features nobody used look like the most popular.
 */
@Component({
    selector: 'jhi-feature-usage',
    templateUrl: './feature-usage.component.html',
    changeDetection: ChangeDetectionStrategy.OnPush,
    // fills the body of the admin page, so that the table can take whatever height the tabs leave
    host: { class: 'flex h-full min-h-0 flex-col' },
    imports: [
        FormsModule,
        NgTemplateOutlet,
        FaIconComponent,
        TranslateDirective,
        ArtemisTranslatePipe,
        AdminTitleBarTitleDirective,
        AdminTitleBarActionsDirective,
        TumAetUiButtonDirective,
        TumAetUiIconFieldComponent,
        TumAetUiInputDirective,
        TumAetUiMessageComponent,
        TumAetUiPopoverComponent,
        TumAetUiPopoverTriggerDirective,
        TumAetUiSelectButtonComponent,
        TumAetUiSelectComponent,
        TumAetUiTabsComponent,
        TumAetUiTabListComponent,
        TumAetUiTabComponent,
        TumAetUiTagComponent,
        TumAetUiToggleSwitchComponent,
        FeatureUsageTableComponent,
        FeatureUsageOverviewComponent,
        FeatureUsageAdoptionComponent,
        FeatureUsageEndpointsComponent,
    ],
})
export class FeatureUsageComponent implements OnInit {
    private readonly featureUsageService = inject(FeatureUsageService);
    private readonly alertService = inject(AlertService);
    private readonly translateService = inject(TranslateService);

    protected readonly faCircleInfo = faCircleInfo;
    protected readonly faSearch = faSearch;
    protected readonly faSpinner = faSpinner;
    protected readonly faEnvelope = faEnvelope;
    protected readonly TAB_OVERVIEW = TAB_OVERVIEW;
    protected readonly TAB_FEATURES = TAB_FEATURES;
    protected readonly TAB_ADOPTION = TAB_ADOPTION;
    protected readonly TAB_ENDPOINTS = TAB_ENDPOINTS;
    protected readonly FeatureStatusFilter = FeatureStatusFilter;

    protected readonly windowOptions = FEATURE_USAGE_WINDOWS_IN_DAYS.map((days) => ({ label: `artemisApp.featureUsage.window.days${days}`, value: days }));

    readonly loading = signal<boolean>(false);
    readonly sendingDigest = signal<boolean>(false);
    readonly overview = signal<FeatureUsageOverview | undefined>(undefined);
    readonly adoption = signal<FeatureAdoption[] | undefined>(undefined);
    readonly selectedWindow = signal<number>(30);
    readonly activeTab = signal<number>(TAB_OVERVIEW);

    onTabChange(value: number | string | undefined): void {
        if (typeof value === 'number') {
            this.activeTab.set(value);
        }
    }

    /**
     * Opens the table on the features nobody used, which the overview only sketches. A search or an area left over from
     * earlier would hide features the overview just listed, so both are cleared. The period and the role stay.
     */
    showNotUsed(): void {
        this.searchTerm.set('');
        this.selectedArea.set(ALL_AREAS);
        this.statusFilter.set(FeatureStatusFilter.NOT_USED);
        this.activeTab.set(TAB_FEATURES);
    }
    readonly searchTerm = signal<string>('');
    readonly selectedArea = signal<string>(ALL_AREAS);
    readonly selectedCallerRole = signal<string>(ALL_ROLES);
    /** Which features the table lists, by what became of them. Everything by default: the chips show how many each holds. */
    readonly statusFilter = signal<FeatureStatusFilter>(FeatureStatusFilter.ALL);
    /** Whether the table groups its features under their product area, as the catalogue lists them, instead of one ranked list. */
    readonly groupByArea = signal<boolean>(false);
    /**
     * Features this deployment does not offer are hidden by default. Their zero usage is not a decision, and listing all of
     * them next to the offered ones would bury the rows that are.
     */
    readonly showNotAvailable = signal<boolean>(false);

    /**
     * The window and the role can be changed faster than the server answers. Each new request cancels the one it
     * supersedes, because a slower earlier response arriving last would otherwise overwrite the page with data for a
     * filter the controls no longer show.
     */
    private overviewSubscription?: Subscription;

    readonly features = computed<UserFeatureUsage[]>(() => this.overview()?.features ?? []);

    readonly endpoints = computed<FeatureUsageEndpoint[]>(() => this.overview()?.endpoints ?? []);

    readonly knownFeatures = computed<ReadonlySet<string>>(() => new Set(this.features().map((feature) => feature.feature)));

    readonly endpointsByFeature = computed(() => groupEndpointsByFeature(this.endpoints(), this.features()));

    readonly adoptionByFeature = computed(() => groupAdoptionByFeature(this.adoption() ?? []));

    /** Use means actions and views; automatic and system calls are reported next to it but never counted as use. */
    readonly useCount = computed<number>(() => (this.overview()?.actionCount ?? 0) + (this.overview()?.viewCount ?? 0));

    /**
     * The current language, so the labels below are translated again when it changes. They are resolved eagerly rather
     * than through a pipe, because the select renders `optionLabel` verbatim.
     */
    private readonly language = toSignal(this.translateService.onLangChange.pipe(map((event) => event.lang)), { initialValue: this.translateService.getCurrentLang() ?? '' });

    protected readonly allModulesLabel = computed(() => this.translated('artemisApp.featureUsage.allModules'));

    readonly areaOptions = computed(() => [
        { label: this.translated('artemisApp.featureUsage.allAreas'), value: ALL_AREAS },
        ...PRODUCT_AREAS.map((area) => ({ label: this.translated(areaTranslationKey(area)), value: area })),
    ]);

    readonly callerRoleOptions = computed(() => [
        { label: this.translated('artemisApp.featureUsage.allRoles'), value: ALL_ROLES },
        ...FEATURE_USAGE_CALLER_ROLES.map((role) => ({ label: role, value: role })),
    ]);

    /** The features after the area, search and availability filters, which is the set the status chips count. */
    readonly scopedFeatures = computed<UserFeatureUsage[]>(() => {
        const area = this.selectedArea();
        const term = this.searchTerm().trim().toLowerCase();
        const showNotAvailable = this.showNotAvailable();
        const endpointsByFeature = this.endpointsByFeature();
        return this.features().filter(
            (feature) =>
                (showNotAvailable || feature.status !== FeatureUsageStatus.NOT_AVAILABLE) &&
                (area === ALL_AREAS || feature.area === area) &&
                (!term || this.featureMatches(feature, endpointsByFeature.get(feature.feature) ?? [], term)),
        );
    });

    /** The features the table lists: the scoped ones that the selected status chip lets through. */
    readonly visibleFeatures = computed<UserFeatureUsage[]>(() => {
        const filter = this.statusFilter();
        return this.scopedFeatures().filter((feature) => matchesStatusFilter(feature, filter));
    });

    /** The status chips with how many features each holds, so the shape of the whole catalogue is visible before any is picked. */
    readonly statusOptions = computed(() => {
        const features = this.scopedFeatures();
        const count = (filter: FeatureStatusFilter) => features.filter((feature) => matchesStatusFilter(feature, filter)).length;
        return [FeatureStatusFilter.ALL, FeatureStatusFilter.USED, FeatureStatusFilter.NOT_USED, FeatureStatusFilter.ONLY_VIEWED].map((value) => ({
            value,
            label: `artemisApp.featureUsage.statusFilter.${value}`,
            count: count(value),
        }));
    });

    /**
     * Whether recording already covered the whole previous period. On a deployment that started recording during it, or after
     * it, every feature would read as new and every count as a rise, which is an artefact of the missing data and not a finding.
     */
    readonly comparable = computed<boolean>(() => {
        const report = this.overview();
        if (!report?.recordingSince) {
            return false;
        }
        const previousStart = Date.parse(`${report.from}T00:00:00Z`) - report.days * MILLISECONDS_PER_DAY;
        return Date.parse(report.recordingSince) <= previousStart;
    });

    /** The endpoints the technical view shows, after the area and search filters. */
    readonly visibleEndpoints = computed<FeatureUsageEndpoint[]>(() => {
        const area = this.selectedArea();
        const term = this.searchTerm().trim().toLowerCase();
        const areaOf = new Map(this.features().map((feature) => [feature.feature, feature.area]));
        return this.endpoints().filter(
            (endpoint) =>
                (area === ALL_AREAS || (endpoint.featureLabel !== undefined && areaOf.get(endpoint.featureLabel) === area)) &&
                (!term || this.endpointMatches(endpoint, term) || (!!endpoint.featureLabel && this.featureNameMatches(endpoint.featureLabel, term))),
        );
    });

    readonly visibleAdoption = computed<FeatureAdoption[]>(() => {
        const area = this.selectedArea();
        const term = this.searchTerm().trim().toLowerCase();
        const areaOf = new Map(this.features().map((feature) => [feature.feature, feature.area]));
        return (this.adoption() ?? []).filter(
            (entry) =>
                (area === ALL_AREAS || (entry.feature !== undefined && areaOf.get(entry.feature) === area)) &&
                (!term || entry.key.toLowerCase().includes(term) || entry.module.toLowerCase().includes(term) || (!!entry.feature && this.featureNameMatches(entry.feature, term))),
        );
    });

    readonly roleDistribution = computed(() => this.overview()?.roleDistribution ?? []);

    ngOnInit(): void {
        this.load();
    }

    onWindowChanged(days: number): void {
        this.selectedWindow.set(days);
        this.load();
    }

    onCallerRoleChanged(callerRole: string): void {
        this.selectedCallerRole.set(callerRole);
        this.load();
    }

    /** The role the report is filtered to, as the trend charts and the table need it: undefined for every caller. */
    protected readonly callerRole = computed<string | undefined>(() => (this.selectedCallerRole() === ALL_ROLES ? undefined : this.selectedCallerRole()));

    /**
     * Sends the weekly digest email on demand. The scheduled job needs the scheduling profile and a configured recipient, so
     * this is how an administrator finds out whether it will actually arrive.
     */
    sendDigestEmail(): void {
        this.sendingDigest.set(true);
        this.featureUsageService.sendDigestEmail().subscribe({
            next: () => {
                this.sendingDigest.set(false);
                this.alertService.success('artemisApp.featureUsage.digestSent');
            },
            error: () => {
                this.sendingDigest.set(false);
                this.alertService.error('artemisApp.featureUsage.digestFailed');
            },
        });
    }

    private load(): void {
        this.overviewSubscription?.unsubscribe();
        // Discarded rather than left on screen. The window and role signals have already changed by the time this runs, so
        // keeping the previous report would show the old selection's numbers under the new controls with nothing marking
        // them as stale, and would leave them there indefinitely if the request fails.
        this.overview.set(undefined);
        this.loading.set(true);
        const callerRole = this.selectedCallerRole();
        this.overviewSubscription = this.featureUsageService.getOverview(this.selectedWindow(), callerRole === ALL_ROLES ? undefined : callerRole).subscribe({
            next: (overview) => {
                this.overview.set(overview);
                this.loading.set(false);
            },
            error: (error) => {
                this.loading.set(false);
                this.alertService.error(error.message);
            },
        });
        if (!this.adoption()) {
            this.featureUsageService.getAdoption().subscribe({
                next: (adoption) => this.adoption.set(adoption),
                error: (error) => this.alertService.error(error.message),
            });
        }
    }

    /**
     * A feature is found by its name and description, as users know it, by its catalogue constant, as developers write it,
     * and by anything behind it: a module, a controller or a path.
     */
    private featureMatches(feature: UserFeatureUsage, endpoints: FeatureUsageEndpoint[], term: string): boolean {
        return (
            this.featureNameMatches(feature.feature, term) ||
            this.translateService.instant(featureTranslationKey(feature.feature, 'description')).toLowerCase().includes(term) ||
            (feature.modules ?? []).some((module) => module.toLowerCase().includes(term)) ||
            endpoints.some((endpoint) => this.endpointMatches(endpoint, term))
        );
    }

    /** Translates a key in a way that makes the calling computed depend on the current language. */
    private translated(key: string): string {
        this.language();
        return this.translateService.instant(key);
    }

    private featureNameMatches(feature: string, term: string): boolean {
        return feature.toLowerCase().includes(term) || this.translateService.instant(featureTranslationKey(feature, 'name')).toLowerCase().includes(term);
    }

    private endpointMatches(endpoint: FeatureUsageEndpoint, term: string): boolean {
        return endpoint.identifier.toLowerCase().includes(term) || endpoint.module.toLowerCase().includes(term) || !!endpoint.resource?.toLowerCase().includes(term);
    }
}
