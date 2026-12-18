import { vi } from 'vitest';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { By } from '@angular/platform-browser';
import { TumAetUiTooltipDirective } from '@tumaet/ui-angular/tooltip';
import { CompetencyRingsComponent } from 'app/atlas/shared/competency-rings/competency-rings.component';
import { MockDirective, MockPipe } from 'ng-mocks';
import { ArtemisTranslatePipe } from 'app/foundation/pipes/artemis-translate.pipe';
import { TranslateService } from '@ngx-translate/core';
import { MockTranslateService } from 'test/helpers/mocks/service/mock-translate.service';

describe('CompetencyRings', () => {
    let fixture: ComponentFixture<CompetencyRingsComponent>;
    let component: CompetencyRingsComponent;

    beforeEach(async () => {
        await TestBed.configureTestingModule({
            imports: [MockDirective(TumAetUiTooltipDirective), CompetencyRingsComponent, MockPipe(ArtemisTranslatePipe)],
            declarations: [],
            providers: [{ provide: TranslateService, useClass: MockTranslateService }],
        }).compileComponents();

        fixture = TestBed.createComponent(CompetencyRingsComponent);
        component = fixture.componentInstance;

        fixture.componentRef.setInput('mastery', -10);
        fixture.componentRef.setInput('threshold', 110);
    });

    afterEach(() => {
        vi.restoreAllMocks();
    });

    it('should calculate percentage values', () => {
        fixture.detectChanges();

        expect(component.masteryPercentage).toBe(0);
        expect(component.thresholdPercentage).toBe(100);
    });

    it('should restrict number to percentage range', () => {
        expect(component.percentageRange(110)).toBe(100);
        expect(component.percentageRange(50)).toBe(50);
        expect(component.percentageRange(-10)).toBe(0);
    });

    it('should visualize the mastery and the threshold', () => {
        fixture.componentRef.setInput('mastery', 75);
        fixture.componentRef.setInput('threshold', 70);
        fixture.detectChanges();

        const masteryArc = fixture.debugElement.query(By.css('.progressbar'));
        expect(masteryArc.styles.opacity).toBe('1');
        expect(masteryArc.nativeElement.getAttribute('stroke-dasharray')).toBe('75, 100');
        expect(masteryArc.classes['mastered']).toBeFalsy();
        expect(fixture.debugElement.query(By.css('.threshold-zone')).nativeElement.getAttribute('stroke-dasharray')).toBe('70, 100');
        expect(fixture.debugElement.query(By.css('.value')).nativeElement.textContent).toBe('75%');
    });

    it('should hide the arc at zero and highlight a mastered competency', () => {
        fixture.detectChanges();
        expect(fixture.debugElement.query(By.css('.progressbar')).styles.opacity).toBe('0');

        fixture.componentRef.setInput('mastered', true);
        fixture.detectChanges();
        expect(fixture.debugElement.query(By.css('.progressbar')).classes['mastered']).toBeTruthy();
    });

    it('should show a dashed ring without a value when there is no data', () => {
        fixture.componentRef.setInput('noData', true);
        fixture.detectChanges();

        expect(fixture.debugElement.query(By.css('.track')).classes['no-data']).toBeTruthy();
        expect(fixture.debugElement.query(By.css('.progressbar'))).toBeNull();
        expect(fixture.debugElement.query(By.css('.value')).nativeElement.textContent).toBe('–');
    });
});
