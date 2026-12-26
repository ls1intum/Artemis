import { beforeEach, describe, expect, it, vi } from 'vitest';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { MockProvider } from 'ng-mocks';
import { TranslateService } from '@ngx-translate/core';
import { MockTranslateService } from 'test/helpers/mocks/service/mock-translate.service';
import { Subject, of, throwError } from 'rxjs';

import { FeatureUsageComponent, TAB_ENDPOINTS, TAB_FEATURES, TAB_OVERVIEW } from './feature-usage.component';
import { FeatureUsageService } from './feature-usage.service';
import { AlertService } from 'app/foundation/service/alert.service';
import {
    FeatureAdoption,
    FeatureInteraction,
    FeatureKind,
    FeatureStatusFilter,
    FeatureUsageEndpoint,
    FeatureUsageOverview,
    FeatureUsageStatus,
    UserFeatureUsage,
} from './feature-usage.model';

function endpoint(featureId: number, overrides: Partial<FeatureUsageEndpoint>): FeatureUsageEndpoint {
    return {
        featureId,
        featureKind: FeatureKind.REST,
        module: 'programming',
        identifier: `GET api/programming/endpoint-${featureId}`,
        interaction: FeatureInteraction.VIEW,
        resource: 'SomeResource',
        callCount: 0,
        errorCount: 0,
        durationSumMs: 0,
        durationMaxMs: 0,
        activeDays: 0,
        ...overrides,
    };
}

function feature(name: string, area: string, overrides: Partial<UserFeatureUsage> = {}): UserFeatureUsage {
    return {
        feature: name,
        area,
        status: FeatureUsageStatus.USED,
        noActions: false,
        actionCount: 0,
        viewCount: 0,
        automaticCount: 0,
        systemCount: 0,
        errorCount: 0,
        durationSumMs: 0,
        durationMaxMs: 0,
        activeDays: 0,
        actionDays: 0,
        endpointCount: 1,
        hasActionEndpoints: true,
        previousUseCount: 0,
        ...overrides,
    };
}

describe('FeatureUsageComponent', () => {
    let component: FeatureUsageComponent;
    let fixture: ComponentFixture<FeatureUsageComponent>;
    let featureUsageService: FeatureUsageService;
    let alertService: AlertService;

    const editor = feature('PROGRAMMING_ONLINE_EDITOR', 'PROGRAMMING', {
        actionCount: 15,
        viewCount: 40,
        activeDays: 3,
        modules: ['programming'],
        previousUseCount: 44,
        trend: [0, 10, 45],
    });
    const variants = feature('HYPERION_VARIANT_GENERATION', 'AI_AUTHORING', { status: FeatureUsageStatus.ONLY_AUTOMATIC, automaticCount: 700, modules: ['hyperion'] });
    const faq = feature('FAQ', 'COMMUNICATION', { noActions: true, viewCount: 20, modules: ['communication'] });
    const science = feature('SCIENCE', 'COMPETENCIES', { status: FeatureUsageStatus.NOT_AVAILABLE, endpointCount: 0 });

    const endpoints: FeatureUsageEndpoint[] = [
        endpoint(1, {
            featureLabel: editor.feature,
            identifier: 'POST api/programming/participations/{participationId}/repository/commit',
            interaction: FeatureInteraction.ACTION,
            resource: 'RepositoryProgrammingExerciseParticipationResource',
            callCount: 15,
        }),
        endpoint(2, { featureLabel: variants.feature, module: 'hyperion', identifier: 'GET api/hyperion/variant-jobs', interaction: FeatureInteraction.AUTOMATIC, callCount: 700 }),
        endpoint(3, { featureLabel: faq.feature, module: 'communication', identifier: 'GET api/communication/courses/{courseId}/faqs', callCount: 20 }),
        endpoint(4, { featureLabel: 'configuration/old-label', identifier: 'GET api/programming/removed', retired: true }),
    ];

    const overview: FeatureUsageOverview = {
        days: 7,
        from: '2026-09-18',
        availableFeatures: 3,
        usedFeatures: 2,
        onlyAutomatic: 1,
        unusedFeatures: 0,
        notAvailable: 1,
        noActions: 1,
        retiredEndpoints: 1,
        actionCount: 15,
        viewCount: 60,
        automaticCount: 700,
        systemCount: 0,
        previousUseCount: 50,
        previousUsedFeatures: 1,
        useTrend: [0, 10, 65],
        previousUseTrend: [20, 20, 10],
        recordingSince: '2026-01-15T08:00:00Z',
        features: [editor, faq, science, variants],
        endpoints,
        roleDistribution: [{ callerRole: 'STUDENT', callCount: 75 }],
    };

    const adoption: FeatureAdoption[] = [
        { module: 'programming', key: 'online-editor', feature: editor.feature, count: 3, total: 10 },
        { module: 'course', key: 'communication', feature: 'MESSAGING', count: 1, total: 2 },
    ];

    beforeEach(() => {
        TestBed.configureTestingModule({
            imports: [FeatureUsageComponent],
            providers: [
                MockProvider(FeatureUsageService, {
                    getOverview: () => of(overview),
                    getAdoption: () => of(adoption),
                    getFeatureTrend: () =>
                        of([
                            { usageDay: '2026-09-24', interaction: FeatureInteraction.ACTION, callCount: 2 },
                            { usageDay: '2026-09-24', interaction: FeatureInteraction.AUTOMATIC, callCount: 400 },
                            { usageDay: '2026-09-24', interaction: FeatureInteraction.SYSTEM, callCount: 3 },
                        ]),
                    getEndpointTrend: () => of([{ usageDay: '2026-09-23', interaction: FeatureInteraction.VIEW, callCount: 20 }]),
                    sendDigestEmail: () => of(undefined),
                }),
                MockProvider(AlertService, { error: vi.fn(), success: vi.fn() }),
                { provide: TranslateService, useClass: MockTranslateService },
            ],
        });

        fixture = TestBed.createComponent(FeatureUsageComponent);
        component = fixture.componentInstance;
        featureUsageService = TestBed.inject(FeatureUsageService);
        alertService = TestBed.inject(AlertService);
    });

    it('should load the report and the adoption on init', () => {
        const overviewSpy = vi.spyOn(featureUsageService, 'getOverview');
        const adoptionSpy = vi.spyOn(featureUsageService, 'getAdoption');

        fixture.detectChanges();

        expect(overviewSpy).toHaveBeenCalledWith(30, undefined);
        expect(adoptionSpy).toHaveBeenCalledOnce();
        expect(component.overview()).toEqual(overview);
        expect(component.loading()).toBe(false);
    });

    it('should lead with use, not with calls, so automatic calls cannot make the page look busy', () => {
        fixture.detectChanges();

        expect(component.useCount()).toBe(75);
        const card = fixture.nativeElement.querySelector('[data-testid="kpi-calls"] [data-testid="kpi-value"]');
        expect(card.textContent.trim()).toBe('75');
        // the feature only automatic calls reached counts as not used, next to the one nobody called at all
        expect(fixture.nativeElement.querySelector('[data-testid="kpi-not-used"] [data-testid="kpi-value"]').textContent.trim()).toBe('1');
    });

    it('should compare the headline numbers with the period before', () => {
        fixture.detectChanges();

        // the features used went from one to two, the ones not used from two to one, which is good news in both directions
        // 75 against 50 is half as many again, and the change is drawn next to the number
        expect(fixture.nativeElement.querySelector('[data-testid="kpi-calls"] [data-testid="change-value"]').textContent).toContain('50%');
    });

    it('should not compare with a period that was not recorded in full', () => {
        // recording began inside the previous period: every feature would read as new, which says nothing about use
        vi.spyOn(featureUsageService, 'getOverview').mockReturnValue(of({ ...overview, recordingSince: '2026-09-15T08:00:00Z' }));

        fixture.detectChanges();

        expect(component.comparable()).toBe(false);
        expect(fixture.nativeElement.querySelector('[data-testid="change-value"]')).toBeNull();
        expect(fixture.nativeElement.querySelector('[data-testid="change-new"]')).toBeNull();
        expect(fixture.nativeElement.querySelector('[data-testid="kpi-value"]')).not.toBeNull();
    });

    it('should compare when recording covers the previous period', () => {
        fixture.detectChanges();

        expect(component.comparable()).toBe(true);
    });

    it('should open on the overview, and leave the features table for its own tab', () => {
        fixture.detectChanges();

        expect(component.activeTab()).toBe(TAB_OVERVIEW);
        expect(fixture.nativeElement.querySelector('[data-testid="overview"]')).not.toBeNull();
        expect(fixture.nativeElement.querySelector('[data-testid="feature-table"]')).toBeNull();
        // the area filter and the search belong to the lists, which the overview does not have
        expect(fixture.nativeElement.querySelector('[data-testid="search-input"]')).toBeNull();
        expect(fixture.nativeElement.querySelector('[data-testid="status-filter"]')).toBeNull();
    });

    it('should clear a search and an area left over from the lists when jumping to the features nobody used', () => {
        fixture.detectChanges();
        component.searchTerm.set('faq');
        component.selectedArea.set('COMMUNICATION');

        component.showNotUsed();

        expect(component.searchTerm()).toBe('');
        expect(component.selectedArea()).toBe('');
        expect(component.visibleFeatures().map((entry) => entry.feature)).toEqual([variants.feature]);
    });

    it('should jump from the overview to the features nobody used', () => {
        fixture.detectChanges();

        fixture.nativeElement.querySelector('[data-testid="show-not-used"]').click();
        fixture.detectChanges();

        expect(component.activeTab()).toBe(TAB_FEATURES);
        expect(component.statusFilter()).toBe(FeatureStatusFilter.NOT_USED);
        expect(fixture.nativeElement.querySelector('[data-testid="feature-table"]')).not.toBeNull();
        // the table lists them by what became of them: the status, the use before and the automatic calls
        expect(fixture.nativeElement.querySelector('[data-testid="feature-row-HYPERION_VARIANT_GENERATION"] [data-testid="feature-automatic-calls"]').textContent.trim()).toBe(
            '700',
        );
    });

    it('should give the table all the height the tabs leave, and scroll inside it', () => {
        component.activeTab.set(TAB_FEATURES);
        fixture.detectChanges();

        const area: HTMLElement = fixture.nativeElement.querySelector('[data-testid="feature-usage-table-area"]');
        expect(area.querySelector('[data-testid="feature-table"]')).not.toBeNull();
        expect(area.classList).toContain('flex-1');
        // the kit's layout is told to fill the area, instead of capping itself at a fixed share of the viewport
        expect(area.querySelector('tumaet-ui-table-layout')!.classList).toContain('tumaet-ui-table-layout-fill');
        // the explanation moved behind the info button, so no legend is printed above the table any more
        expect(fixture.nativeElement.querySelector('[data-testid="interaction-legend"]')).toBeNull();
    });

    it('should count what each status chip holds, among the features the other filters leave', () => {
        fixture.detectChanges();

        const counts = () => Object.fromEntries(component.statusOptions().map((option) => [option.value, option.count]));
        expect(counts()).toEqual({ ALL: 3, USED: 2, NOT_USED: 1, ONLY_VIEWED: 1 });

        component.selectedArea.set('PROGRAMMING');
        expect(counts()).toEqual({ ALL: 1, USED: 1, NOT_USED: 0, ONLY_VIEWED: 0 });
    });

    it('should list only the features the selected status chip lets through', () => {
        fixture.detectChanges();

        component.statusFilter.set(FeatureStatusFilter.NOT_USED);
        expect(component.visibleFeatures().map((entry) => entry.feature)).toEqual([variants.feature]);

        component.statusFilter.set(FeatureStatusFilter.ONLY_VIEWED);
        expect(component.visibleFeatures().map((entry) => entry.feature)).toEqual([faq.feature]);
    });

    it('should hide features this deployment does not offer unless asked to show them', () => {
        fixture.detectChanges();

        expect(component.visibleFeatures().map((entry) => entry.feature)).toEqual([editor.feature, faq.feature, variants.feature]);

        component.showNotAvailable.set(true);
        expect(component.visibleFeatures().map((entry) => entry.feature)).toContain(science.feature);
    });

    it('should filter features by area', () => {
        fixture.detectChanges();

        component.selectedArea.set('AI_AUTHORING');

        expect(component.visibleFeatures().map((entry) => entry.feature)).toEqual([variants.feature]);
    });

    it('should find a feature by its name, its module and a path behind it', () => {
        fixture.detectChanges();

        component.searchTerm.set('faq');
        expect(component.visibleFeatures().map((entry) => entry.feature)).toEqual([faq.feature]);

        component.searchTerm.set('hyperion');
        expect(component.visibleFeatures().map((entry) => entry.feature)).toEqual([variants.feature]);

        // a path reaches the feature behind it, which is how a developer looks up an endpoint
        component.searchTerm.set('repository/commit');
        expect(component.visibleFeatures().map((entry) => entry.feature)).toEqual([editor.feature]);
    });

    it('should apply the search and the area to the endpoints and the adoption as well', () => {
        fixture.detectChanges();

        component.selectedArea.set('PROGRAMMING');
        expect(component.visibleEndpoints().map((entry) => entry.featureId)).toEqual([1]);
        expect(component.visibleAdoption().map((entry) => entry.key)).toEqual(['online-editor']);

        component.selectedArea.set('');
        component.searchTerm.set('removed');
        expect(component.visibleEndpoints().map((entry) => entry.featureId)).toEqual([4]);
    });

    it('should reload with the selected role and window and discard the stale report', () => {
        fixture.detectChanges();
        const overviewSpy = vi.spyOn(featureUsageService, 'getOverview').mockReturnValue(new Subject<FeatureUsageOverview>());

        component.onCallerRoleChanged('STUDENT');
        expect(overviewSpy).toHaveBeenLastCalledWith(30, 'STUDENT');
        expect(component.overview()).toBeUndefined();

        component.onWindowChanged(90);
        expect(overviewSpy).toHaveBeenLastCalledWith(90, 'STUDENT');
    });

    it('should ignore a slower earlier response that arrives after a newer request', () => {
        fixture.detectChanges();
        const first = new Subject<FeatureUsageOverview>();
        const second = new Subject<FeatureUsageOverview>();
        vi.spyOn(featureUsageService, 'getOverview').mockReturnValueOnce(first).mockReturnValueOnce(second);

        component.onWindowChanged(7);
        component.onWindowChanged(90);
        second.next({ ...overview, days: 90 });
        first.next({ ...overview, days: 7 });

        expect(component.overview()?.days).toBe(90);
    });

    it('should report whether the digest email could be sent', () => {
        fixture.detectChanges();

        component.sendDigestEmail();
        expect(alertService.success).toHaveBeenCalledWith('artemisApp.featureUsage.digestSent');
        expect(component.sendingDigest()).toBe(false);

        vi.spyOn(featureUsageService, 'sendDigestEmail').mockReturnValue(throwError(() => new Error('no recipient')));
        component.sendDigestEmail();
        expect(alertService.error).toHaveBeenCalledWith('artemisApp.featureUsage.digestFailed');
    });

    it('should report a failing overview request', () => {
        vi.spyOn(featureUsageService, 'getOverview').mockReturnValue(throwError(() => new Error('down')));

        fixture.detectChanges();

        expect(alertService.error).toHaveBeenCalledWith('down');
        expect(component.loading()).toBe(false);
    });

    it('should render the feature table with a row per listed feature, and open the details of one', () => {
        component.activeTab.set(TAB_FEATURES);
        fixture.detectChanges();
        expect(fixture.nativeElement.querySelectorAll('[data-testid^="feature-row-"]')).toHaveLength(3);

        fixture.nativeElement.querySelector('[data-testid="toggle-feature-PROGRAMMING_ONLINE_EDITOR"]').click();
        fixture.detectChanges();

        expect(fixture.nativeElement.querySelector('[data-testid="detail-row-PROGRAMMING_ONLINE_EDITOR"]')).not.toBeNull();
        expect(fixture.nativeElement.querySelector('[data-testid="feature-detail-endpoints"]').textContent).toContain('api/programming/participations');
    });

    it('should render the endpoints table', () => {
        fixture.detectChanges();

        component.activeTab.set(TAB_ENDPOINTS);
        fixture.detectChanges();

        expect(fixture.nativeElement.querySelector('[data-testid="endpoints-table"]')).not.toBeNull();
        expect(fixture.nativeElement.querySelectorAll('[data-testid^="endpoint-row-"]')).toHaveLength(4);
    });
});
