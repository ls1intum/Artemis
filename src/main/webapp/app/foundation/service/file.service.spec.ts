import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { provideHttpClient } from '@angular/common/http';
import { beforeEach, describe, expect, it, vi } from 'vitest';
import { ProgrammingLanguage, ProjectType } from 'app/programming/shared/entities/programming-exercise.model';
import { FileService } from 'app/foundation/service/file.service';

describe('FileService', () => {
    const firstUniqueFileName = 'someOtherUniqueFileName';
    const secondUniqueFileName = 'someUniqueFileName';

    let fileService: FileService;
    let httpMock: HttpTestingController;
    let getUniqueFileNameSpy: ReturnType<typeof vi.spyOn>;

    beforeEach(() => {
        TestBed.configureTestingModule({
            providers: [provideHttpClient(), provideHttpClientTesting(), FileService],
        });
        fileService = TestBed.inject(FileService);
        httpMock = TestBed.inject(HttpTestingController);
        getUniqueFileNameSpy = vi.spyOn(fileService, 'getUniqueFileName');
    });

    describe('getFile', () => {
        it('should return a file', async () => {
            const filePath = 'path/test.png';
            const blob = new Blob(['123456789']);

            const filePromise = fileService.getFile(filePath);
            const req = httpMock.expectOne({
                url: `api/core/files/${filePath}`,
                method: 'GET',
            });
            req.flush(blob);

            const file = await filePromise;

            expect(file.size).toEqual(blob.size);
            expect(getUniqueFileNameSpy).toHaveBeenCalledOnce();
            expect(getUniqueFileNameSpy).toHaveBeenCalledWith('png', undefined);
        });

        it('should return a file with unique name', async () => {
            const filePath = 'path/test.png';
            const blob = new Blob(['123456789']);
            const existingFileNames = new Map<string, { file: File; path?: string }>([
                [secondUniqueFileName + '.png', { file: new File([], secondUniqueFileName) }],
                [firstUniqueFileName + '.png', { file: new File([], firstUniqueFileName) }],
            ]);

            const filePromise = fileService.getFile(filePath, existingFileNames);
            const req = httpMock.expectOne({
                url: `api/core/files/${filePath}`,
                method: 'GET',
            });
            req.flush(blob);

            const file = await filePromise;

            expect(file.size).toEqual(blob.size);
            expect(getUniqueFileNameSpy).toHaveBeenCalledOnce();
            expect(getUniqueFileNameSpy).toHaveBeenCalledWith('png', existingFileNames);
        });
    });

    describe('getBlobFromUrl', () => {
        it('should fetch a blob from an absolute URL', () => {
            const fileUrl = 'api/core/files/path/to/file.pdf';
            const blob = new Blob(['pdf-content'], { type: 'application/pdf' });

            fileService.getBlobFromUrl(fileUrl).subscribe((response) => {
                expect(response).toEqual(blob);
            });

            const req = httpMock.expectOne({
                url: fileUrl,
                method: 'GET',
            });
            expect(req.request.responseType).toBe('blob');
            req.flush(blob);
        });
    });

    describe('getTemplateFile', () => {
        it('should fetch the template file without project type', () => {
            const language = ProgrammingLanguage.JAVA;
            const expectedUrl = `api/core/files/templates/JAVA`;
            const response = 'template content';

            fileService.getTemplateFile(language).subscribe((data) => {
                expect(data).toEqual(response);
            });

            const req = httpMock.expectOne({
                url: expectedUrl,
                method: 'GET',
            });
            expect(req.request.responseType).toBe('text');
            req.flush(response);
        });

        it('should fetch the template file with project type', () => {
            const language = ProgrammingLanguage.JAVA;
            const projectType = ProjectType.PLAIN_MAVEN;
            const expectedUrl = `api/core/files/templates/JAVA/PLAIN_MAVEN`;
            const response = 'template content';

            fileService.getTemplateFile(language, projectType).subscribe((data) => {
                expect(data).toEqual(response);
            });

            const req = httpMock.expectOne({
                url: expectedUrl,
                method: 'GET',
            });
            expect(req.request.responseType).toBe('text');
            req.flush(response);
        });
    });

    describe('downloadMergedFile', () => {
        it('should download the merged PDF file', () => {
            const lectureId = 123;
            const expectedUrl = `api/core/files/attachments/lectures/${lectureId}/merge-pdf?markAsCompleted=false`;
            const blobResponse = new Blob(['PDF content'], { type: 'application/pdf' });

            fileService.downloadMergedFile(lectureId).subscribe((response) => {
                expect(response.body).toEqual(blobResponse);
                expect(response.status).toBe(200);
            });

            const req = httpMock.expectOne({
                url: expectedUrl,
                method: 'GET',
            });
            expect(req.request.responseType).toBe('blob');
            req.flush(blobResponse, { status: 200, statusText: 'OK' });
        });
    });

    describe('completeUnitsOfMergedFile', () => {
        it('should mark the units of the merged PDF file as completed', () => {
            fileService.completeUnitsOfMergedFile(123).subscribe();

            httpMock.expectOne({ url: 'api/core/files/attachments/lectures/123/merge-pdf/completion', method: 'PUT' }).flush(null);
        });
    });

    describe('getTemplateCodeOfConduct', () => {
        it('should fetch the template code of conduct', () => {
            const expectedUrl = `api/core/files/templates/code-of-conduct`;
            const response = 'code of conduct content';

            fileService.getTemplateCodeOfConduct().subscribe((data) => {
                expect(data.body).toEqual(response);
            });

            const req = httpMock.expectOne({
                url: expectedUrl,
                method: 'GET',
            });
            expect(req.request.responseType).toBe('text');
            req.flush(response);
        });
    });

    describe('downloadFile', () => {
        it('should open a new window with the normalized URL', () => {
            const downloadUrl = 'http://example.com/files/some file name.txt';
            const encodedUrl = 'http://example.com/files/some%20file%20name.txt';
            const newWindowMock = { location: { href: '' } } as Window;

            vi.spyOn(window, 'open').mockReturnValue(newWindowMock);

            const newWindow = fileService.downloadFile(downloadUrl);
            expect(newWindow).not.toBeNull();
            expect(newWindow!.location.href).toBe(encodedUrl);
        });
    });

    describe('downloadFileByAttachmentName', () => {
        it('should open a new window with the normalized URL and attachment name', () => {
            const downloadUrl = 'http://example.com/files/attachment.txt';
            const downloadName = 'newAttachment';
            const encodedUrl = 'http://example.com/files/newAttachment.txt';
            const newWindowMock = { location: { href: '' } } as Window;

            vi.spyOn(window, 'open').mockReturnValue(newWindowMock);

            const newWindow = fileService.downloadFileByAttachmentName(downloadUrl, downloadName);
            expect(newWindow).not.toBeNull();
            expect(newWindow!.location.href).toBe(encodedUrl);
        });

        it('should download the file through a link when the browser opens no new window', () => {
            vi.spyOn(window, 'open').mockReturnValue(null);
            const clickedLinks: HTMLAnchorElement[] = [];
            vi.spyOn(HTMLAnchorElement.prototype, 'click').mockImplementation(function (this: HTMLAnchorElement) {
                clickedLinks.push(this);
            });

            const newWindow = fileService.downloadFileByAttachmentName('http://example.com/files/attachment.pdf', 'Lecture Slides', 4);

            expect(newWindow).toBeNull();
            expect(clickedLinks).toHaveLength(1);
            expect(clickedLinks[0].href).toBe('http://example.com/files/Lecture%20Slides.pdf?version=4');
            expect(clickedLinks[0].hasAttribute('download')).toBe(true);
        });

        it('should include the attachment version in the download URL', () => {
            const downloadUrl = 'http://example.com/files/attachment.pdf';
            const newWindowMock = { location: { href: '' } } as Window;

            vi.spyOn(window, 'open').mockReturnValue(newWindowMock);

            fileService.downloadFileByAttachmentName(downloadUrl, 'Lecture Slides', 4);

            expect(newWindowMock.location.href).toBe('http://example.com/files/Lecture%20Slides.pdf?version=4');
        });

        it('should keep a colon in the attachment name', () => {
            const newWindowMock = { location: { href: '' } } as Window;
            vi.spyOn(window, 'open').mockReturnValue(newWindowMock);

            fileService.downloadFileByAttachmentName('http://example.com/files/attachment.pdf', 'Slide Set 4: Memory', 1);

            expect(newWindowMock.location.href).toBe('http://example.com/files/Slide%20Set%204%3A%20Memory.pdf?version=1');
        });

        it.each(['Memory/uP I', 'Memory\\uP I', '100% done', 'a;b', '../../etc/passwd', '..\\..\\secret'])(
            'should not put a character into the URL that the server rejects or reads as a path segment: %s',
            (downloadName) => {
                const newWindowMock = { location: { href: '' } } as Window;
                vi.spyOn(window, 'open').mockReturnValue(newWindowMock);

                fileService.downloadFileByAttachmentName('http://example.com/files/student/attachment.pdf', downloadName, 1);

                const url = new URL(newWindowMock.location.href);
                // the name stays one path segment below the unchanged directory and carries no encoded slash, backslash, percent sign or semicolon
                expect(url.pathname).toMatch(/^\/files\/student\/[^/]+\.pdf$/);
                expect(url.pathname).not.toMatch(/%(2f|5c|25|3b)/i);
                expect(url.pathname).not.toContain('..%2F');
                expect(url.search).toBe('?version=1');
            },
        );
    });

    describe('addAttachmentVersionToUrl', () => {
        it('should preserve existing query parameters', () => {
            expect(fileService.addAttachmentVersionToUrl('http://example.com/attachment.pdf?download=true', 4)).toBe('http://example.com/attachment.pdf?download=true&version=4');
        });

        it('should leave the URL unchanged when no version is available', () => {
            expect(fileService.addAttachmentVersionToUrl('http://example.com/attachment.pdf')).toBe('http://example.com/attachment.pdf');
            expect(fileService.addAttachmentVersionToUrl('http://example.com/attachment.pdf', null)).toBe('http://example.com/attachment.pdf');
        });
    });

    describe('replaceAttachmentPrefixAndUnderscores', () => {
        it('should replace the prefix and underscores in a file name', () => {
            const fileName = 'AttachmentUnit_2023-01-01T00-00-00-000_some_file_name';
            const expected = 'some file name';

            const result = fileService.replaceAttachmentPrefixAndUnderscores(fileName);
            expect(result).toBe(expected);
        });
    });

    describe('createStudentLink', () => {
        it('should return the student version of the given link', () => {
            const link = 'http://example.com/course/attachment/file.pdf';
            const expectedStudentLink = 'http://example.com/course/attachment/student/file.pdf';

            const result = fileService.createStudentLink(link);
            expect(result).toBe(expectedStudentLink);
        });

        it('should leave a link under the lecture attachment path alone', () => {
            const link = 'attachments/lecture/42/slides.pdf';

            const result = fileService.createStudentLink(link);
            expect(result).toBe(link);
        });
    });
});
