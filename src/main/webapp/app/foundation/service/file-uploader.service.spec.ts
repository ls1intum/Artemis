import { provideHttpClient } from '@angular/common/http';
import { TestBed } from '@angular/core/testing';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { beforeEach, describe, expect, it } from 'vitest';
import { MAX_FILE_SIZE, MAX_FILE_SIZE_COMMUNICATION } from '../constants/input.constants';
import { FileUploaderService } from 'app/foundation/service/file-uploader.service';

/** The form that the server reads: one part with the name file, which keeps the name of the file. */
function expectFormWithOnlyTheFile(body: unknown, file: File): void {
    expect(body).toBeInstanceOf(FormData);
    const parts = [...(body as FormData).entries()];
    expect(parts.map(([name]) => name)).toEqual(['file']);
    expect(parts[0][1]).toBeInstanceOf(File);
    expect(parts[0][1]).toMatchObject({ name: file.name, type: file.type, size: file.size });
}

describe('FileUploaderService', () => {
    let service: FileUploaderService;
    let httpMock: HttpTestingController;

    beforeEach(() => {
        TestBed.configureTestingModule({
            providers: [provideHttpClient(), provideHttpClientTesting()],
        });

        service = TestBed.inject(FileUploaderService);
        httpMock = TestBed.inject(HttpTestingController);
    });

    it('should upload a regular file for the markdown editor', async () => {
        const file = new File(['content'], 'my slides.pdf', { type: 'application/pdf' });
        const expectedResponse = { path: 'some-path' };
        const promise = service.uploadMarkdownFile(file, 3);

        const request = httpMock.expectOne({ method: 'POST', url: '/api/core/markdown-file-upload?courseId=3' });
        expectFormWithOnlyTheFile(request.request.body, file);
        request.flush(expectedResponse);

        httpMock.verify();
        await expect(promise).resolves.toEqual(expectedResponse);
    });

    it('should upload a regular file for communication', async () => {
        const file = new File(['content'], 'my slides.pdf', { type: 'application/pdf' });
        const expectedResponse = { path: 'some-path' };
        const promise = service.uploadMarkdownFileInCurrentConversation(file, 1, 2);

        const request = httpMock.expectOne({ method: 'POST', url: '/api/core/files/courses/1/conversations/2' });
        expectFormWithOnlyTheFile(request.request.body, file);
        request.flush(expectedResponse);

        httpMock.verify();
        await expect(promise).resolves.toEqual(expectedResponse);
    });

    it('should reject if the course for communication is not specified', async () => {
        const file = new File([''], 'test.pdf', { type: 'application/pdf' });
        await expect(service.uploadMarkdownFileInCurrentConversation(file, undefined, 2)).rejects.toThrow(Error);
    });

    it('should reject if the conversation for communication is not specified', async () => {
        const file = new File([''], 'test.pdf', { type: 'application/pdf' });
        await expect(service.uploadMarkdownFileInCurrentConversation(file, 1, undefined)).rejects.toThrow(Error);
    });

    it('should upload to the administration endpoint if the markdown file does not belong to a course', async () => {
        const file = new File(['content'], 'my slides.pdf', { type: 'application/pdf' });
        const expectedResponse = { path: 'some-path' };
        const promise = service.uploadMarkdownFile(file);

        const request = httpMock.expectOne({ method: 'POST', url: '/api/core/admin/markdown-file-upload' });
        expectFormWithOnlyTheFile(request.request.body, file);
        request.flush(expectedResponse);

        httpMock.verify();
        await expect(promise).resolves.toEqual(expectedResponse);
    });

    it('should reject files with unsupported extensions', async () => {
        const file = new File([''], 'test.docx', { type: 'application/vnd.openxmlformats-officedocument.wordprocessingml.document' });
        await expect(service.uploadMarkdownFile(file)).rejects.toThrow(Error);
    });

    it('should reject files that are too large (general)', async () => {
        const largeFile = new File([''], 'test.pdf', { type: 'application/pdf' });
        // Overwrite the size property to be larger than the maximum allowed size
        Object.defineProperty(largeFile, 'size', { value: MAX_FILE_SIZE + 1 });
        await expect(service.uploadMarkdownFile(largeFile)).rejects.toThrow(Error);
    });

    it('should reject files that are too large (communication)', async () => {
        const largeFile = new File([''], 'test.pdf', { type: 'application/pdf' });
        // Overwrite the size property to be larger than the maximum allowed size
        Object.defineProperty(largeFile, 'size', { value: MAX_FILE_SIZE_COMMUNICATION + 1 });
        await expect(service.uploadMarkdownFileInCurrentConversation(largeFile, 1, 2)).rejects.toThrow(Error);
    });
});
