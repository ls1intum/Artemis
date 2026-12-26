import { beforeEach, describe, expect, it } from 'vitest';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { By } from '@angular/platform-browser';
import { TranslateService } from '@ngx-translate/core';
import { TumAetUiTooltipDirective } from '@tumaet/ui-angular/tooltip';
import { IncludedInScoreBadgeComponent } from 'app/exercise/exercise-headers/included-in-score-badge/included-in-score-badge.component';
import { MockTranslateService } from 'test/helpers/mocks/service/mock-translate.service';
import { IncludedInOverallScore } from 'app/exercise/shared/entities/exercise/exercise.model';

describe('IncludedInScoreBadge', () => {
    let component: IncludedInScoreBadgeComponent;
    let fixture: ComponentFixture<IncludedInScoreBadgeComponent>;

    beforeEach(async () => {
        await TestBed.configureTestingModule({
            imports: [IncludedInScoreBadgeComponent],
            providers: [{ provide: TranslateService, useClass: MockTranslateService }],
        }).compileComponents();

        fixture = TestBed.createComponent(IncludedInScoreBadgeComponent);
        component = fixture.componentInstance;
    });

    it('should show no badge if no information about score inclusion is known', () => {
        expect(component.badgeClass()).toBeUndefined();
    });

    it('should show a warning badge if the score is included as bonus', () => {
        fixture.componentRef.setInput('includedInOverallScore', IncludedInOverallScore.INCLUDED_AS_BONUS);
        expect(component.badgeClass()).toBe('bg-state-warning text-(--tumaet-ui-state-warning-contrast)');
    });

    it('should show a success badge if the score is fully included', () => {
        fixture.componentRef.setInput('includedInOverallScore', IncludedInOverallScore.INCLUDED_COMPLETELY);
        expect(component.badgeClass()).toBe('bg-state-success text-(--tumaet-ui-state-success-contrast)');
    });

    it('should show a danger badge if the score is not included', () => {
        fixture.componentRef.setInput('includedInOverallScore', IncludedInOverallScore.NOT_INCLUDED);
        expect(component.badgeClass()).toBe('bg-surface-sunken');
    });

    it.each([
        { inclusion: IncludedInOverallScore.INCLUDED_AS_BONUS, tooltipKey: 'artemisApp.exercise.includedAsBonusTooltip' },
        { inclusion: IncludedInOverallScore.INCLUDED_COMPLETELY, tooltipKey: 'artemisApp.exercise.includedCompletelyTooltip' },
        { inclusion: IncludedInOverallScore.NOT_INCLUDED, tooltipKey: 'artemisApp.exercise.notIncludedTooltip' },
    ])('uses the explanatory translation key $tooltipKey for $inclusion', ({ inclusion, tooltipKey }) => {
        fixture.componentRef.setInput('includedInOverallScore', inclusion);
        fixture.detectChanges();

        const tooltip = fixture.debugElement.query(By.directive(TumAetUiTooltipDirective)).injector.get(TumAetUiTooltipDirective);
        expect(tooltip.content()).toBe(tooltipKey);
    });
});
