import { Service, inject } from '@angular/core';
import { MAX_FILE_SIZE, MAX_FILE_SIZE_COMMUNICATION } from 'app/foundation/constants/input.constants';
import { Observable, lastValueFrom } from 'rxjs';
import { UPLOAD_MARKDOWN_FILE_EXTENSIONS } from 'app/foundation/constants/file-extensions.constants';
import { AdminFileApi } from 'app/openapi/api/admin-file-api';
import { FileApi } from 'app/openapi/api/file-api';
import { FileUploadResponse } from 'app/openapi/model/file-upload-response';

@Service()
export class FileUploaderService {
    private readonly fileApi = inject(FileApi);
    private readonly adminFileApi = inject(AdminFileApi);
    readonly acceptedMarkdownFileExtensions = UPLOAD_MARKDOWN_FILE_EXTENSIONS;

    /**
     * Uploads a file for the markdown editor to the server.
     * @param file The file to upload
     * @param courseId The ID of the course the markdown belongs to, the server requires at least the tutor role in it; omitted for the editors of the administration
     * @return A promise with the response from the server or an error
     */
    uploadMarkdownFile(file: File, courseId?: number): Promise<FileUploadResponse> {
        // An editor outside of a course is part of the administration, which has its own endpoint that only administrators may call.
        return this.uploadFile(file, MAX_FILE_SIZE, () => (courseId ? this.fileApi.saveMarkdownFile(courseId, file) : this.adminFileApi.saveMarkdownFile(file)));
    }

    /**
     * Uploads a file for the markdown editor in the current conversation.
     * @param file The file to upload
     * @param courseId The course ID
     * @param conversationId The conversation ID
     * @return A promise with the response from the server or an error
     */
    uploadMarkdownFileInCurrentConversation(file: File, courseId: number | undefined, conversationId: number | undefined): Promise<FileUploadResponse> {
        if (!courseId || !conversationId) {
            return Promise.reject(new Error('No course or conversation available for the file upload.'));
        }
        return this.uploadFile(file, MAX_FILE_SIZE_COMMUNICATION, () => this.fileApi.saveMarkdownFileForConversation(courseId, conversationId, file));
    }

    /**
     * Validates the file extension.
     * @param file The file to validate
     * @return true if the file extension is valid, false otherwise
     */
    private validateFileExtension(file: File): boolean {
        const fileExtension = file.name.split('.').pop()!.toLocaleLowerCase();
        return this.acceptedMarkdownFileExtensions.includes(fileExtension);
    }

    /**
     * Uploads a file after checking its type and its size.
     * @param file The file to upload
     * @param maxSize The maximum allowed file size
     * @param upload Creates the request that sends the file, only called for a file that passes the checks
     * @return A promise with the response from the server or an error
     */
    private uploadFile(file: File, maxSize: number, upload: () => Observable<FileUploadResponse>): Promise<FileUploadResponse> {
        if (!this.validateFileExtension(file)) {
            return Promise.reject(
                new Error(`Unsupported file type! Only the following file extensions are allowed: ${this.acceptedMarkdownFileExtensions.map((ext) => `.${ext}`).join(', ')}.`),
            );
        }

        if (file.size > maxSize) {
            return Promise.reject(new Error(`File is too big! Maximum allowed file size: ${maxSize / (1024 * 1024)} MB.`));
        }

        return lastValueFrom(upload());
    }
}
