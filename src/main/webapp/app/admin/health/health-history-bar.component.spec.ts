import { beforeEach, describe, expect, it } from 'vitest';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { HealthHistoryBarComponent } from 'app/admin/health/health-history-bar.component';
import { ServiceHealthHistoryEnum } from 'app/openapi/model/service-health';
import { MockTranslateService } from 'test/helpers/mocks/service/mock-translate.service';
import { TranslateService } from '@ngx-translate/core';

describe('HealthHistoryBarComponent', () => {
    let fixture: ComponentFixture<HealthHistoryBarComponent>;

    function render(history: ServiceHealthHistoryEnum[]) {
        fixture.componentRef.setInput('history', history);
        fixture.detectChanges();
        return fixture.nativeElement as HTMLElement;
    }

    beforeEach(() => {
        TestBed.configureTestingModule({
            imports: [HealthHistoryBarComponent],
            providers: [{ provide: TranslateService, useClass: MockTranslateService }],
        });
        fixture = TestBed.createComponent(HealthHistoryBarComponent);
    });

    it('draws one bar per minute with the status as attribute', () => {
        const element = render(['NO_DATA', 'UP', 'DEGRADED', 'DOWN', 'UNKNOWN']);

        const bars = Array.from(element.querySelectorAll('[data-status]')).map((bar) => bar.getAttribute('data-status'));
        expect(bars).toEqual(['NO_DATA', 'UP', 'DEGRADED', 'DOWN', 'UNKNOWN']);
    });

    it('colors a bar by its status and a missing minute neutral', () => {
        const element = render(['UP', 'DEGRADED', 'DOWN', 'NO_DATA', 'UNKNOWN']);

        const classes = Array.from(element.querySelectorAll('[data-status]')).map((bar) => bar.className);
        expect(classes[0]).toContain('bg-state-success');
        expect(classes[1]).toContain('bg-state-warning');
        expect(classes[2]).toContain('bg-state-danger');
        expect(classes[3]).toContain('bg-border');
        expect(classes[4]).toContain('bg-surface-hover');
    });
});
