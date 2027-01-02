import { HttpResponse } from '@angular/common/http';
import { ZipBuilder } from 'app/foundation/util/zip.util';
import { EMPTY, Observable, filter, map, take, timer } from 'rxjs';

const DOWNLOAD_CHECK_INTERVAL_MS = 500;
const MAX_DOWNLOAD_CHECKS = 240;

export function downloadZipFileFromResponse(response: HttpResponse<Blob>): void {
    if (response.body) {
        const zipFile = new Blob([response.body], { type: 'application/zip' });
        downloadFile(zipFile, response.headers.get('filename')!);
    }
}

/**
 * Make a file of given blob and allows user to download it from the browser.
 * @param blob data to be written in file.
 * @param filename suggested to the browser.
 */
export function downloadFile(blob: Blob, filename: string) {
    // Create an url and attach file to it,
    const url = window.URL.createObjectURL(blob);
    const anchor = document.createElement('a');
    anchor.href = url;
    anchor.download = filename;
    document.body.appendChild(anchor); // For FF
    // Click the url so that browser shows save file dialog,
    anchor.click();
    document.body.removeChild(anchor);
    window.URL.revokeObjectURL(url);
}

export function downloadStream(data: BlobPart | null, type: string, filename: string) {
    // The array element is intentionally passed through unchanged (callers supply an HttpResponse body that is typed
    // Blob | null); a null slips through to Blob exactly as before, so runtime behavior is preserved.
    const blob = new Blob([data as BlobPart], { type });
    downloadFile(blob, `${filename || 'file'}.pdf`);
}

export function downloadZipFromFilePromises(zip: ZipBuilder, filePromises: Promise<void | File>[], zipFileName: string) {
    void Promise.allSettled(filePromises).then(() => {
        zip.generateBlob()
            .then((zipBlob) => {
                downloadFile(zipBlob, `${zipFileName}.zip`);
            })
            .catch((error) => {
                throw new Error(`Failed to create Zip File`, error);
            });
    });
}

/**
 * Opens a file in a new window, so that the browser streams it to the disk. The page cannot see the response of such a request, so the server confirms it with a cookie.
 *
 * @param url the url of the file
 * @param startedCookie the name of the cookie that the server sets when it starts to send the file
 * @returns emits once when the server sends the file, and completes without a value if the browser blocks the window or the request fails
 */
export function openDownload(url: string, startedCookie: string): Observable<void> {
    document.cookie = `${startedCookie}=; Max-Age=0; Path=/`;
    if (!window.open(url, '_blank')) {
        return EMPTY;
    }
    return timer(DOWNLOAD_CHECK_INTERVAL_MS, DOWNLOAD_CHECK_INTERVAL_MS).pipe(
        take(MAX_DOWNLOAD_CHECKS),
        filter(() => document.cookie.split('; ').includes(`${startedCookie}=true`)),
        take(1),
        map(() => undefined),
    );
}
