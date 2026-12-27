import { beforeEach, describe, expect, it } from 'vitest';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { MockPipe } from 'ng-mocks';
import { ArtemisTranslatePipe } from 'app/foundation/pipes/artemis-translate.pipe';
import { CompetencyRelevanceArrowsComponent } from 'app/atlas/shared/competency-relevance-arrows/competency-relevance-arrows.component';
import { HIGH_COMPETENCY_LINK_WEIGHT, LOW_COMPETENCY_LINK_WEIGHT, MEDIUM_COMPETENCY_LINK_WEIGHT } from 'app/atlas/shared/entities/competency.model';

describe('CompetencyRelevanceArrowsComponent', () => {
    let fixture: ComponentFixture<CompetencyRelevanceArrowsComponent>;

    beforeEach(async () => {
        await TestBed.configureTestingModule({
            imports: [CompetencyRelevanceArrowsComponent],
        })
            .overrideComponent(CompetencyRelevanceArrowsComponent, {
                remove: { imports: [ArtemisTranslatePipe] },
                add: { imports: [MockPipe(ArtemisTranslatePipe, (key: string) => key)] },
            })
            .compileComponents();
        fixture = TestBed.createComponent(CompetencyRelevanceArrowsComponent);
    });

    it.each([
        [LOW_COMPETENCY_LINK_WEIGHT, 'low', 1],
        [MEDIUM_COMPETENCY_LINK_WEIGHT, 'medium', 2],
        [HIGH_COMPETENCY_LINK_WEIGHT, 'high', 3],
    ])('should show weight %s as %s relevance with %s arrows', (weight, relevance, arrowCount) => {
        fixture.componentRef.setInput('weight', weight);
        fixture.detectChanges();

        const element: HTMLElement = fixture.nativeElement.querySelector(`[data-testid="competency-relevance-${relevance}"]`);
        expect(element).not.toBeNull();
        expect(element.querySelectorAll('fa-icon')).toHaveLength(arrowCount);
        expect(element.getAttribute('aria-label')).toBe(`artemisApp.competency.competencyContribution.weightIconTooltips.${relevance}`);
        // the extra arrows are shifted left by 0.5em each, so the same space is reserved before them
        expect(element.style.paddingLeft).toBe(`${(arrowCount - 1) * 0.5}em`);
    });

    it.each([
        [0.3, 'low'],
        [0.4, 'medium'],
        [0.74, 'medium'],
        [0.8, 'high'],
    ])('should classify weight %s as %s, like the instructor selector', (weight, relevance) => {
        fixture.componentRef.setInput('weight', weight);
        fixture.detectChanges();

        expect(fixture.componentInstance.relevance()).toBe(relevance);
    });

    it('should hide the arrows from assistive technology without a tooltip', () => {
        fixture.componentRef.setInput('weight', MEDIUM_COMPETENCY_LINK_WEIGHT);
        fixture.componentRef.setInput('showTooltip', false);
        fixture.detectChanges();

        const element: HTMLElement = fixture.nativeElement.querySelector('[data-testid="competency-relevance-medium"]');
        expect(element.getAttribute('aria-hidden')).toBe('true');
        expect(element.getAttribute('aria-label')).toBeNull();
    });
});
