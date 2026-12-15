/**
 * Vitest tests for HealthService.
 */
import { afterEach, beforeEach, describe, expect, it } from 'vitest';
import { TestBed } from '@angular/core/testing';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { provideHttpClient } from '@angular/common/http';

import { HealthService } from 'app/admin/health/health.service';
import { SystemHealthOverview } from 'app/admin/health/health.model';

describe('HealthService', () => {
    let service: HealthService;
    let httpMock: HttpTestingController;

    beforeEach(() => {
        TestBed.configureTestingModule({
            providers: [provideHttpClient(), provideHttpClientTesting()],
        });
        service = TestBed.inject(HealthService);
        httpMock = TestBed.inject(HttpTestingController);
    });

    afterEach(() => {
        httpMock.verify();
    });

    it('should load the overview from the admin health endpoint', () => {
        const overview: SystemHealthOverview = {
            status: 'DEGRADED',
            serviceCount: 2,
            degradedCount: 1,
            checkedAt: '2026-12-14T10:00:00Z',
            historyIntervalSeconds: 60,
            groups: [
                {
                    id: 'intelligence',
                    status: 'DEGRADED',
                    services: [{ key: 'athena', group: 'intelligence', status: 'DEGRADED', responseTimeMs: 12, history: ['UP', 'DEGRADED'] }],
                },
            ],
        };

        let result: SystemHealthOverview | undefined;
        service.checkHealth().subscribe((received) => (result = received));

        const req = httpMock.expectOne({ method: 'GET', url: 'api/core/admin/health' });
        req.flush(overview);
        expect(result).toEqual(overview);
    });
});
