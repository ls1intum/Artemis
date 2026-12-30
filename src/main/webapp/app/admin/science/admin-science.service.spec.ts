import { afterEach, beforeEach, describe, expect, it } from 'vitest';
import { TestBed } from '@angular/core/testing';
import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { AdminScienceService } from 'app/admin/science/admin-science.service';
import { ScienceResearchExportAudit } from 'app/admin/science/admin-science.model';

describe('AdminScienceService', () => {
    let service: AdminScienceService;
    let httpMock: HttpTestingController;

    beforeEach(() => {
        TestBed.configureTestingModule({ providers: [provideHttpClient(), provideHttpClientTesting(), AdminScienceService] });
        service = TestBed.inject(AdminScienceService);
        httpMock = TestBed.inject(HttpTestingController);
    });

    afterEach(() => httpMock.verify());

    it('should load the export audit history', () => {
        const audit: ScienceResearchExportAudit = { id: 7, purpose: 'Study', fileChecksum: 'abc' };
        service.getExportAudits().subscribe((audits) => expect(audits).toEqual([audit]));

        const request = httpMock.expectOne('api/atlas/admin/science/export-audits');
        expect(request.request.method).toBe('GET');
        request.flush([audit]);
    });
});
