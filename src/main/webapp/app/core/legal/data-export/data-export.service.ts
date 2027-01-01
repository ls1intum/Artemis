import { HttpClient } from '@angular/common/http';
import { Service, inject } from '@angular/core';
import { Observable, switchMap } from 'rxjs';
import { DataExport } from 'app/admin/admin-data-exports/data-export.model';
import { openDownload } from 'app/foundation/util/download.util';

@Service()
export class DataExportService {
    private http = inject(HttpClient);

    requestDataExport(): Observable<DataExport> {
        return this.http.post<DataExport>(`api/core/data-exports`, {});
    }

    /**
     * Opens the download in a new window, so that the browser streams the file to the disk. When the server sends the file, a second request stores that the user
     * downloaded the export.
     */
    downloadDataExport(dataExportId: number) {
        const url = `api/core/data-exports/${dataExportId}`;
        openDownload(url, `data-export-${dataExportId}-download-started`)
            .pipe(switchMap(() => this.http.put<void>(`${url}/mark-as-downloaded`, null)))
            .subscribe();
    }

    canRequestDataExport(): Observable<boolean> {
        return this.http.get<boolean>(`api/core/data-exports/can-request`);
    }

    canDownloadAnyDataExport(): Observable<DataExport> {
        return this.http.get<DataExport>(`api/core/data-exports/can-download`);
    }
    canDownloadSpecificDataExport(dataExportId: number): Observable<boolean> {
        return this.http.get<boolean>(`api/core/data-exports/${dataExportId}/can-download`);
    }

    requestDataExportForAnotherUser(login: string): Observable<DataExport> {
        return this.http.post<DataExport>(`api/admin/data-exports/${login}`, {});
    }
}
