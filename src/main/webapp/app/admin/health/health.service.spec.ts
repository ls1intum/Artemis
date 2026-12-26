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

    const overview: SystemHealthOverview = {
        status: 'DEGRADED',
        serviceCount: 2,
        degradedCount: 1,
        checkedAt: '2026-12-14T10:00:00Z',
        historyIntervalSeconds: 60,
        ageSeconds: 42,
        groups: [
            {
                id: 'intelligence',
                status: 'DEGRADED',
                services: [{ key: 'athena', group: 'intelligence', status: 'DEGRADED', responseTimeMs: 12, history: ['UP', 'DEGRADED'] }],
            },
        ],
    };

    it('should load the latest stored check from the admin health endpoint without asking for a live check', () => {
        let result: SystemHealthOverview | undefined;
        service.getLatestHealth().subscribe((received) => (result = received));

        const req = httpMock.expectOne({ method: 'GET', url: 'api/core/admin/health' });
        req.flush(overview);
        expect(result).toEqual(overview);
    });

    it('should ask the admin health endpoint for a live check', () => {
        let result: SystemHealthOverview | undefined;
        service.checkHealth().subscribe((received) => (result = received));

        const req = httpMock.expectOne({ method: 'GET', url: 'api/core/admin/health?live=true' });
        req.flush(overview);
        expect(result).toEqual(overview);
    });
});
