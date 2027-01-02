import { HttpClient } from '@angular/common/http';
import { Service, inject } from '@angular/core';
import { Observable, map, switchMap } from 'rxjs';
import dayjs from 'dayjs/esm';
import { DataExport } from 'app/admin/admin-data-exports/data-export.model';
import { convertDateStringFromServer } from 'app/foundation/util/date.utils';
import { openDownload } from 'app/foundation/util/download.util';
import { DataExportApi } from 'app/openapi/api/data-export-api';
import { DataExport as DataExportFromServer } from 'app/openapi/model/data-export';
import { DataExportState } from 'app/openapi/model/data-export-state';

/** An export of the user's own data. Every field is absent if the user has never requested one. */
export interface OwnDataExport {
    /** Only present if the export can be downloaded or was just requested. */
    id?: number;
    dataExportState?: DataExportState;
    createdDate?: dayjs.Dayjs;
    nextRequestDate?: dayjs.Dayjs;
}

@Service()
export class DataExportService {
    private readonly http = inject(HttpClient);
    private readonly dataExportApi = inject(DataExportApi);

    requestDataExport(): Observable<OwnDataExport> {
        return this.dataExportApi.requestDataExport().pipe(map(convertDataExportFromServer));
    }

    /**
     * Opens the download in a new window, so that the browser streams the file to the disk. When the server sends the file, a second request stores that the user
     * downloaded the export.
     */
    downloadDataExport(dataExportId: number) {
        const url = `api/core/data-exports/${dataExportId}`;
        openDownload(url, `data-export-${dataExportId}-download-started`)
            .pipe(switchMap(() => this.dataExportApi.markDataExportAsDownloaded(dataExportId)))
            .subscribe();
    }

    canDownloadAnyDataExport(): Observable<OwnDataExport> {
        return this.dataExportApi.canDownloadAnyExport().pipe(map(convertDataExportFromServer));
    }

    requestDataExportForAnotherUser(login: string): Observable<DataExport> {
        return this.http.post<DataExport>(`api/admin/data-exports/${login}`, {});
    }
}

function convertDataExportFromServer(dataExport: DataExportFromServer): OwnDataExport {
    return {
        id: dataExport.id,
        dataExportState: dataExport.dataExportState,
        createdDate: convertDateStringFromServer(dataExport.createdDate),
        nextRequestDate: convertDateStringFromServer(dataExport.nextRequestDate),
    };
}
