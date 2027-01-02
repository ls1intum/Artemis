import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { firstValueFrom } from 'rxjs';
import { DataExportService } from 'app/core/legal/data-export/data-export.service';
import { DataExport } from 'app/admin/admin-data-exports/data-export.model';
import { User } from 'app/account/user/user.model';
import dayjs from 'dayjs/esm';
import { MockTranslateService } from 'test/helpers/mocks/service/mock-translate.service';
import { TranslateService } from '@ngx-translate/core';
import { provideHttpClient } from '@angular/common/http';

describe('DataExportService', () => {
    let service: DataExportService;
    let httpMock: HttpTestingController;

    beforeEach(() => {
        TestBed.configureTestingModule({
            providers: [provideHttpClient(), provideHttpClientTesting(), { provide: TranslateService, useClass: MockTranslateService }],
        });
        service = TestBed.inject(DataExportService);
        httpMock = TestBed.inject(HttpTestingController);
    });

    afterEach(() => {
        vi.restoreAllMocks();
    });

    it('should request a data export without a body and convert its date', async () => {
        const promise = firstValueFrom(service.requestDataExport());
        const req = httpMock.expectOne({ method: 'POST', url: `/api/core/data-exports` });
        expect(req.request.body).toBeNull();
        req.flush({ id: 1, dataExportState: 'REQUESTED', createdDate: '2026-12-01T10:00:00Z' });
        const dataExport = await promise;
        expect(dataExport.id).toBe(1);
        expect(dataExport.dataExportState).toBe('REQUESTED');
        expect(dataExport.createdDate?.isSame(dayjs('2026-12-01T10:00:00Z'))).toBe(true);
    });

    describe('download', () => {
        const startedCookie = 'data-export-1-download-started';
        const markAsDownloaded = { method: 'PUT', url: '/api/core/data-exports/1/mark-as-downloaded' };

        beforeEach(() => vi.useFakeTimers());

        afterEach(() => {
            vi.useRealTimers();
            document.cookie = `${startedCookie}=; Max-Age=0; Path=/`;
        });

        it('should record the download once after the server starts to send the file', () => {
            document.cookie = `${startedCookie}=true; Path=/`;
            const windowSpy = vi.spyOn(window, 'open').mockReturnValue(window);

            service.downloadDataExport(1);

            expect(windowSpy).toHaveBeenCalledWith('api/core/data-exports/1', '_blank');
            vi.advanceTimersByTime(2000);
            // the cookie of an earlier download does not count
            httpMock.expectNone(markAsDownloaded);

            document.cookie = `${startedCookie}=true; Path=/`;
            vi.advanceTimersByTime(2000);
            httpMock.expectOne(markAsDownloaded).flush(null);
        });

        it('should not record a download that the server refuses', () => {
            vi.spyOn(window, 'open').mockReturnValue(window);

            service.downloadDataExport(1);
            vi.runAllTimers();

            httpMock.expectNone(markAsDownloaded);
        });

        it('should not record a download that the browser blocks', () => {
            vi.spyOn(window, 'open').mockReturnValue(null);

            service.downloadDataExport(1);
            document.cookie = `${startedCookie}=true; Path=/`;
            vi.runAllTimers();

            httpMock.expectNone(markAsDownloaded);
        });
    });

    it('should make POST request to request data export as admin for another user', async () => {
        const dataExport = new DataExport();
        const user = new User();
        user.login = 'ge12abc';
        const promise = firstValueFrom(service.requestDataExportForAnotherUser(user.login));
        const req = httpMock.expectOne({ method: 'POST', url: `api/admin/data-exports/ge12abc` });
        req.flush(dataExport);
        const resp = await promise;
        expect(resp).toEqual(dataExport);
    });

    it('should convert the dates of a data export that can be downloaded', async () => {
        const promise = firstValueFrom(service.canDownloadAnyDataExport());
        httpMock
            .expectOne({ method: 'GET', url: `/api/core/data-exports/can-download` })
            .flush({ id: 5, dataExportState: 'EMAIL_SENT', createdDate: '2026-12-01T10:00:00Z', nextRequestDate: '2026-12-15T10:00:00Z' });
        const dataExport = await promise;
        expect(dataExport.id).toBe(5);
        expect(dataExport.createdDate?.isSame(dayjs('2026-12-01T10:00:00Z'))).toBe(true);
        expect(dataExport.nextRequestDate?.isSame(dayjs('2026-12-15T10:00:00Z'))).toBe(true);
    });

    it('should have no dates if the user never requested a data export', async () => {
        const promise = firstValueFrom(service.canDownloadAnyDataExport());
        httpMock.expectOne({ method: 'GET', url: `/api/core/data-exports/can-download` }).flush({});
        expect(await promise).toEqual({});
    });
});
