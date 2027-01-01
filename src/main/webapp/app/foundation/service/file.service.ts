import { HttpClient, HttpResponse } from '@angular/common/http';
import { Service, inject } from '@angular/core';
import { lastValueFrom } from 'rxjs';
import { Observable } from 'rxjs';

import { ProgrammingLanguage, ProjectType } from 'app/programming/shared/entities/programming-exercise.model';
import { addPublicFilePrefix } from 'app/app.constants';
import { generateUuid } from 'app/foundation/util/crypto.utils';

/** Prefix of the link of a file stored under the lecture attachment path, as in attachments/lecture/{lectureId}/{filename}. */
const LECTURE_ATTACHMENT_LINK_PREFIX = 'attachments/lecture/';

@Service()
export class FileService {
    private http = inject(HttpClient);
    private resourceUrl = 'api/core/files';

    /**
     * Fetches the template file for the given programming language
     * @param {ProgrammingLanguage} language
     * @param {ProjectType} projectType (if available)
     * @returns json test file
     */
    getTemplateFile(language: ProgrammingLanguage, projectType?: ProjectType): Observable<string> {
        const urlParts: string[] = [language];
        if (projectType) {
            urlParts.push(projectType);
        }
        return this.http.get<string>(`${this.resourceUrl}/templates/` + urlParts.join('/'), { responseType: 'text' as 'json' });
    }

    /**
     * Fetches the file from the given path and returns it as a File object with a unique file name.
     * @param filePath path of the file (without API prefix)
     * @param mapOfFiles optional map to check if the generated file name already exists
     */
    async getFile(filePath: string, mapOfFiles?: Map<string, { path?: string; file: File }>): Promise<File> {
        const filePathUrl = addPublicFilePrefix(filePath)!;
        const blob = await lastValueFrom(this.http.get(filePathUrl, { responseType: 'blob' }));
        const file = new File([blob], this.getUniqueFileName(this.getExtension(filePath), mapOfFiles));
        return Promise.resolve(file);
    }

    /**
     * Fetches a file from a fully qualified URL and returns it as a Blob.
     *
     * @param fileUrl URL of the file to fetch
     */
    getBlobFromUrl(fileUrl: string): Observable<Blob> {
        return this.http.get(fileUrl, { responseType: 'blob' });
    }

    /**
     * Fetches the template code of conduct
     * @returns markdown file
     */
    getTemplateCodeOfConduct(): Observable<HttpResponse<string>> {
        return this.http.get<string>(`${this.resourceUrl}/templates/code-of-conduct`, { observe: 'response', responseType: 'text' as 'json' });
    }

    /**
     * Downloads the file from the provided downloadUrl.
     *
     * @param downloadUrl url that is stored in the attachment model
     */
    downloadFile(downloadUrl: string) {
        const downloadUrlComponents = downloadUrl.split('/');
        // take the last element
        const fileName = downloadUrlComponents.pop()!;
        const restOfUrl = downloadUrlComponents.join('/');
        const normalizedDownloadUrl = restOfUrl + '/' + encodeURIComponent(fileName);
        return this.openInNewWindow(normalizedDownloadUrl);
    }

    /**
     * Downloads the file from the provided downloadUrl and the attachment name
     *
     * @param downloadUrl url that is stored in the attachment model
     * @param downloadName the name given to the attachment
     * @param version attachment version used to invalidate cached downloads after a replacement
     */
    downloadFileByAttachmentName(downloadUrl: string, downloadName: string, version?: number) {
        const normalizedDownloadUrl = this.createAttachmentFileUrl(downloadUrl, downloadName, version);
        return this.openInNewWindow(normalizedDownloadUrl);
    }

    /**
     * Opens the url in a new window. A browser that does not open new windows, because of a pop-up blocker or because it is a view embedded in another
     * application, gives no window: then the file is downloaded through a link in the current page, which stays open.
     *
     * @param url the url of the file
     * @returns the new window, or null if the browser did not open one
     */
    private openInNewWindow(url: string): Window | null {
        const newWindow = window.open('about:blank');
        if (!newWindow) {
            const link = document.createElement('a');
            link.href = url;
            link.download = '';
            link.click();
            return null;
        }
        newWindow.location.href = url;
        return newWindow;
    }

    /**
     * Creates the URL to download a attachment file
     *
     * @param downloadUrl url that is stored in the attachment model
     * @param downloadName the name given to the attachment. It becomes the last path segment, which only suggests a file name for the routes of an attachment video unit,
     *                     and characters that cannot be part of a single path segment are replaced, see {@link toSingleSafeSegment}
     * @param version attachment version used to invalidate cached downloads after a replacement
     */
    createAttachmentFileUrl(downloadUrl: string, downloadName: string, version?: number) {
        const downloadUrlComponents = downloadUrl.split('/');
        // take the last element
        const extension = downloadUrlComponents.pop()!.split('.').pop();
        const restOfUrl = downloadUrlComponents.join('/');
        const attachmentUrl = restOfUrl + '/' + encodeURIComponent(toSingleSafeSegment(downloadName) + '.' + extension);
        return this.addAttachmentVersionToUrl(attachmentUrl, version);
    }

    /**
     * Adds the attachment version to a URL so replacements use a new browser cache entry.
     *
     * @param attachmentUrl attachment URL to version
     * @param version attachment version used to invalidate cached downloads after a replacement
     */
    addAttachmentVersionToUrl(attachmentUrl: string, version?: number | null): string {
        if (version === undefined || version === null) {
            return attachmentUrl;
        }
        const separator = attachmentUrl.includes('?') ? '&' : '?';
        return `${attachmentUrl}${separator}version=${version}`;
    }

    /**
     * Downloads the merged PDF file. Call completeUnitsOfMergedFile after the download.
     *
     * @param lectureId the id of the lecture
     */
    downloadMergedFile(lectureId: number): Observable<HttpResponse<Blob>> {
        return this.http.get(`${this.resourceUrl}/attachments/lectures/${lectureId}/merge-pdf`, {
            params: { markAsCompleted: false },
            observe: 'response',
            responseType: 'blob',
        });
    }

    /**
     * Marks the lecture units that are part of the merged PDF file as completed.
     *
     * @param lectureId the id of the lecture
     */
    completeUnitsOfMergedFile(lectureId: number): Observable<void> {
        return this.http.put<void>(`${this.resourceUrl}/attachments/lectures/${lectureId}/merge-pdf/completion`, null);
    }

    /**
     * Returns the file extension of the given filename.
     *
     * @param filename the filename
     */
    getExtension(filename: string): string {
        return filename.split('.').pop()!;
    }

    /**
     * Returns a unique file name with the given extension.
     *
     * @param extension the file extension to add
     * @param mapOfFiles optional map to check if the generated file name already exists
     */
    getUniqueFileName(extension: string, mapOfFiles?: Map<string, { path?: string; file: File }>): string {
        let name;
        do {
            name = generateUuid() + '.' + extension;
        } while (mapOfFiles && mapOfFiles.has(name));
        return name;
    }

    /**
     * Removes the prefix from the file name, and replaces underscore with spaces
     * @param link
     */
    replaceAttachmentPrefixAndUnderscores(link: string): string {
        return link.replace(/AttachmentUnit_\d{4}-\d{2}-\d{2}T\d{2}-\d{2}-\d{2}-\d{3}_/, '').replace(/_/g, ' ');
    }

    /**
     * Returns the student version of the given link.
     *
     * The lecture attachment route takes no student segment, so a link naming it is what a student downloads as it is.
     * The server no longer hands out such a link for an attachment video unit: it serves every unit's attachment under
     * the unit and resolves where the file actually lies on its side, see Attachment.fileLocation. The check is here
     * for a link a client was handed before the upgrade and still holds, the same reason the legacy request paths stay
     * mapped, see CoreLegacyFileRestPaths.
     *
     * @param link the file link
     */
    createStudentLink(link: string): string {
        if (link.startsWith(LECTURE_ATTACHMENT_LINK_PREFIX)) {
            return link;
        }
        const lastSlashIndex = link.lastIndexOf('/');
        return `${link.substring(0, lastSlashIndex)}/student${link.substring(lastSlashIndex)}`;
    }
}

/**
 * Makes an attachment name usable as the single last segment of a download URL.
 *
 * A slash or backslash would end the segment, and the server rejects the encoded forms %2F and %5C as well as %25 and %3B (percent sign and semicolon) with a 400 response before the
 * request reaches the file endpoint. The segment only suggests the file name of a download, so these characters are replaced rather than rejected. The routes of an attachment
 * video unit find the file by the id in the URL and ignore this segment. The legacy routes of a lecture attachment, files/attachments/lecture(s)/{lectureId}/{name}, look the
 * attachment up by the name in the segment, so a name with a replaced character finds nothing there. It could not be requested at all before, so that is not a regression.
 */
function toSingleSafeSegment(name: string): string {
    return name.replace(/[/\\%;]/g, '_');
}
