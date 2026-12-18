import { beforeEach, describe, expect, it } from 'vitest';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { MockProvider } from 'ng-mocks';
import { TranslateService } from '@ngx-translate/core';
import { MockTranslateService } from 'test/helpers/mocks/service/mock-translate.service';
import { of } from 'rxjs';

import { FeatureUsageTableComponent } from './feature-usage-table.component';
import { FeatureUsageService } from '../feature-usage.service';
import { FeatureAdoption, FeatureInteraction, FeatureKind, FeatureUsageEndpoint, FeatureUsageStatus, UserFeatureUsage } from '../feature-usage.model';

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

describe('FeatureUsageTableComponent', () => {
    let component: FeatureUsageTableComponent;
    let fixture: ComponentFixture<FeatureUsageTableComponent>;

    const editor = feature('PROGRAMMING_ONLINE_EDITOR', 'PROGRAMMING', {
        actionCount: 60,
        viewCount: 40,
        errorCount: 10,
        previousUseCount: 50,
        trend: [10, 40, 50],
        lastUsedDay: '2026-09-24',
    });
    const faq = feature('FAQ', 'COMMUNICATION', { viewCount: 20, noActions: true, previousUseCount: 40, trend: [20, 0, 0], lastUsedDay: '2026-09-10' });
    const exam = feature('EXAM', 'EXAMS', { status: FeatureUsageStatus.UNUSED, previousUseCount: 120 });
    const variants = feature('HYPERION_VARIANT_GENERATION', 'AI_AUTHORING', { status: FeatureUsageStatus.ONLY_AUTOMATIC, automaticCount: 700 });
    const quiz = feature('QUIZ_LIVE', 'QUIZ', { status: FeatureUsageStatus.UNUSED });

    const endpoint: FeatureUsageEndpoint = {
        featureId: 1,
        featureKind: FeatureKind.REST,
        module: 'programming',
        identifier: 'POST api/programming/commit',
        featureLabel: editor.feature,
        interaction: FeatureInteraction.ACTION,
        resource: 'RepositoryResource',
        callCount: 60,
        errorCount: 10,
        durationSumMs: 0,
        durationMaxMs: 0,
        activeDays: 3,
    };
    const adoption: FeatureAdoption = { module: 'programming', key: 'online-editor', feature: editor.feature, count: 3, total: 10 };

    const names = () =>
        Array.from((fixture.nativeElement as HTMLElement).querySelectorAll('[data-testid^="feature-row-"]')).map((row) =>
            row.getAttribute('data-testid')!.slice('feature-row-'.length),
        );
    const click = (testId: string) => {
        ((fixture.nativeElement as HTMLElement).querySelector(`[data-testid="${testId}"]`) as HTMLElement).click();
        fixture.detectChanges();
    };

    beforeEach(() => {
        TestBed.configureTestingModule({
            imports: [FeatureUsageTableComponent],
            providers: [{ provide: TranslateService, useClass: MockTranslateService }, MockProvider(FeatureUsageService, { getFeatureTrend: () => of([]) })],
        });
        fixture = TestBed.createComponent(FeatureUsageTableComponent);
        component = fixture.componentInstance;
        fixture.componentRef.setInput('features', [quiz, faq, variants, editor]);
        fixture.componentRef.setInput('endpointsByFeature', new Map([[editor.feature, [endpoint]]]));
        fixture.componentRef.setInput('adoptionByFeature', new Map([[editor.feature, [adoption]]]));
        fixture.componentRef.setInput('days', 3);
        fixture.componentRef.setInput('from', '2026-09-22');
        fixture.detectChanges();
    });

    const row = (name: string) => (fixture.nativeElement as HTMLElement).querySelector(`[data-testid="feature-row-${name}"]`)!;

    it('should list the busiest feature first, then a heading, then the ones nobody used', () => {
        expect(names()).toEqual(['PROGRAMMING_ONLINE_EDITOR', 'FAQ', 'HYPERION_VARIANT_GENERATION', 'QUIZ_LIVE']);

        const section = (fixture.nativeElement as HTMLElement).querySelector('[data-testid="section-not-used"]')!;
        expect(section.textContent).toContain('artemisApp.featureUsage.table.notUsedSection');
        // the heading sits between the last used feature and the first one nobody used
        expect(row('FAQ').compareDocumentPosition(section) & Node.DOCUMENT_POSITION_FOLLOWING).toBeTruthy();
        expect(section.compareDocumentPosition(row('HYPERION_VARIANT_GENERATION')) & Node.DOCUMENT_POSITION_FOLLOWING).toBeTruthy();
    });

    it('should turn the order around when the same column is sorted again', () => {
        component.onSort({ field: 'uses', order: 1 } as never);
        fixture.detectChanges();

        // the used features turn around, the ones nobody used stay below them
        expect(names().slice(0, 2)).toEqual(['FAQ', 'PROGRAMMING_ONLINE_EDITOR']);
        expect(names().at(-1)).toBe('QUIZ_LIVE');
    });

    it('should tag the exceptions and say nothing about the ordinary feature', () => {
        // 10 failures in 100 uses is a tenth, and worth a word
        expect(row('PROGRAMMING_ONLINE_EDITOR').querySelector('[data-testid="feature-errors"]')!.textContent).toContain('artemisApp.featureUsage.tag.errors');
        expect(row('FAQ').querySelector('[data-testid="feature-no-actions"]')).not.toBeNull();
        expect(row('FAQ').querySelector('[data-testid="feature-errors"]')).toBeNull();
        expect(row('PROGRAMMING_ONLINE_EDITOR').querySelector('[data-testid="feature-new"]')).toBeNull();
    });

    it('should mark a feature that was not used before as new, but only when the period before was recorded', () => {
        const arrived = feature('LECTURE_VIEW', 'LECTURES', { viewCount: 30, previousUseCount: 0, trend: [0, 0, 30] });
        fixture.componentRef.setInput('features', [arrived]);
        fixture.detectChanges();
        expect(row('LECTURE_VIEW').querySelector('[data-testid="feature-new"]')).not.toBeNull();

        fixture.componentRef.setInput('comparable', false);
        fixture.detectChanges();
        expect(row('LECTURE_VIEW').querySelector('[data-testid="feature-new"]')).toBeNull();
        expect(row('LECTURE_VIEW').querySelector('[data-testid="change-value"]')).toBeNull();
    });

    it('should describe a feature nobody used by what became of it', () => {
        fixture.componentRef.setInput('features', [exam, variants, quiz]);
        fixture.detectChanges();

        expect(row('EXAM').getAttribute('data-status')).toBe('UNUSED');
        expect(row('EXAM').querySelector('[data-testid="feature-status"]')!.textContent).toContain('artemisApp.featureUsage.tag.stopped');
        expect(row('EXAM').textContent).toContain('artemisApp.featureUsage.table.wasUses');
        expect(row('HYPERION_VARIANT_GENERATION').querySelector('[data-testid="feature-status"]')!.textContent).toContain('artemisApp.featureUsage.tag.onlyAutomatic');
        expect(row('QUIZ_LIVE').querySelector('[data-testid="feature-status"]')!.textContent).toContain('artemisApp.featureUsage.tag.notUsed');
        // 700 automatic calls do not make it a used feature: there is no use column for it at all
        expect(row('HYPERION_VARIANT_GENERATION').querySelector('[data-testid="feature-uses"]')).toBeNull();
        // the stopped feature comes first
        expect(names()).toEqual(['EXAM', 'HYPERION_VARIANT_GENERATION', 'QUIZ_LIVE']);
    });

    it('should not call a feature stopped when the period before was not recorded', () => {
        fixture.componentRef.setInput('features', [exam]);
        fixture.componentRef.setInput('comparable', false);
        fixture.detectChanges();

        expect(row('EXAM').querySelector('[data-testid="feature-status"]')!.textContent).toContain('artemisApp.featureUsage.tag.notUsed');
    });

    it('should give the features nobody used their own columns when it lists nothing else', () => {
        fixture.componentRef.setInput('features', [exam, variants]);
        fixture.componentRef.setInput('notUsedView', true);
        fixture.detectChanges();

        expect((fixture.nativeElement as HTMLElement).querySelector('[data-testid="section-not-used"]')).toBeNull();
        expect(row('EXAM').querySelector('[data-testid="feature-previous-uses"]')!.textContent!.trim()).toBe('120');
        expect(row('HYPERION_VARIANT_GENERATION').querySelector('[data-testid="feature-previous-uses"]')!.textContent!.trim()).toBe('-');
        expect(row('HYPERION_VARIANT_GENERATION').querySelector('[data-testid="feature-automatic-calls"]')!.textContent!.trim()).toBe('700');
    });

    it('should draw the days a feature was used on, and a dash for one that was not', () => {
        expect(row('PROGRAMMING_ONLINE_EDITOR').querySelector('jhi-feature-usage-activity-strip')).not.toBeNull();
        expect(row('QUIZ_LIVE').querySelector('jhi-feature-usage-activity-strip')).toBeNull();
    });

    it('should open the details of a feature under its row and close them again', () => {
        click('toggle-feature-PROGRAMMING_ONLINE_EDITOR');

        const detail = (fixture.nativeElement as HTMLElement).querySelector('[data-testid="detail-row-PROGRAMMING_ONLINE_EDITOR"]')!;
        expect(detail).not.toBeNull();
        expect(detail.textContent).toContain('api/programming/commit');
        expect(detail.textContent).toContain('programming/online-editor');
        // the controller that serves the endpoint, so the feature can be traced to its code
        expect(detail.textContent).toContain('RepositoryResource');

        click('toggle-feature-PROGRAMMING_ONLINE_EDITOR');
        expect((fixture.nativeElement as HTMLElement).querySelector('[data-testid="detail-row-PROGRAMMING_ONLINE_EDITOR"]')).toBeNull();
    });

    it('should group by area, and hide the features of an area that is closed', () => {
        fixture.componentRef.setInput('groupByArea', true);
        fixture.detectChanges();

        const summary = (fixture.nativeElement as HTMLElement).querySelector('[data-testid="area-row-PROGRAMMING"] [data-testid="area-summary"]')!;
        expect(summary.textContent).toContain('artemisApp.featureUsage.featuresUsed');

        click('toggle-area-PROGRAMMING');
        expect(names()).not.toContain('PROGRAMMING_ONLINE_EDITOR');
        expect(names()).toContain('FAQ');
    });

    it('should say so when there is nothing to list', () => {
        fixture.componentRef.setInput('features', []);
        fixture.detectChanges();

        expect((fixture.nativeElement as HTMLElement).textContent).toContain('artemisApp.featureUsage.noMatches');
    });
});
