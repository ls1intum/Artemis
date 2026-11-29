import { afterEach, beforeEach, describe, expect, it } from 'vitest';
import { TestBed } from '@angular/core/testing';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { provideHttpClient } from '@angular/common/http';
import { firstValueFrom } from 'rxjs';
import {
    CodeEditorBuildLogService,
    CodeEditorRepositoryFileService,
    CodeEditorRepositoryService,
    ConnectionError,
} from 'app/programming/shared/code-editor/services/code-editor-repository.service';
import { DomainService } from 'app/programming/shared/code-editor/services/code-editor-domain.service';
import { WebsocketService } from 'app/foundation/service/websocket.service';
import {
    CommitState,
    DomainChange,
    DomainType,
    FileType,
    GitConflictState,
    PROBLEM_STATEMENT_IDENTIFIER,
    RepositoryError,
} from 'app/programming/shared/code-editor/model/code-editor.model';

import { CodeEditorConflictStateService } from 'app/programming/shared/code-editor/services/code-editor-conflict-state.service';

describe('CodeEditorRepositoryFileService', () => {
    const commitId = '0123456789abcdef0123456789abcdef01234567';
    const participationUrl = 'api/programming/participations/42/repository';

    let service: CodeEditorRepositoryFileService;
    let httpTestingController: HttpTestingController;

    beforeEach(() => {
        TestBed.configureTestingModule({
            providers: [provideHttpClient(), provideHttpClientTesting(), { provide: WebsocketService, useValue: {} }],
        });
        TestBed.inject(DomainService).setDomain([DomainType.PARTICIPATION, { id: 42 }]);
        service = TestBed.inject(CodeEditorRepositoryFileService);
        httpTestingController = TestBed.inject(HttpTestingController);
    });

    afterEach(() => httpTestingController.verify());

    it('should read the files of the working copy if no commit is given', async () => {
        const result = firstValueFrom(service.getRepositoryContent());
        httpTestingController.expectOne({ method: 'GET', url: `${participationUrl}/files` }).flush({ 'a.txt': FileType.FILE });
        expect(await result).toEqual({ 'a.txt': FileType.FILE });
    });

    it('should read the files of the given commit', async () => {
        const result = firstValueFrom(service.getRepositoryContent(undefined, commitId));
        httpTestingController.expectOne({ method: 'GET', url: `${participationUrl}/commits/${commitId}/files` }).flush({ 'a.txt': FileType.FILE });
        expect(await result).toEqual({ 'a.txt': FileType.FILE });
    });

    it('should read the change information of the working copy if no commit is given', async () => {
        const result = firstValueFrom(service.getFilesWithInformationAboutChange());
        httpTestingController.expectOne({ method: 'GET', url: `${participationUrl}/files-change` }).flush({ 'a.txt': true });
        expect(await result).toEqual({ 'a.txt': true });
    });

    it('should read the change information of the given commit', async () => {
        const result = firstValueFrom(service.getFilesWithInformationAboutChange(undefined, commitId));
        httpTestingController.expectOne({ method: 'GET', url: `${participationUrl}/commits/${commitId}/files-change` }).flush({ 'a.txt': true });
        expect(await result).toEqual({ 'a.txt': true });
    });

    it('should read a file of the working copy if no commit is given', async () => {
        const result = firstValueFrom(service.getFile('a.txt'));
        const request = httpTestingController.expectOne((req) => req.method === 'GET' && req.url === `${participationUrl}/file`);
        expect(request.request.params.get('file')).toBe('a.txt');
        request.flush('working copy');
        expect(await result).toEqual({ fileContent: 'working copy' });
    });

    it('should read a file of the given commit', async () => {
        const result = firstValueFrom(service.getFile('a.txt', undefined, commitId));
        const request = httpTestingController.expectOne((req) => req.method === 'GET' && req.url === `${participationUrl}/commits/${commitId}/file`);
        expect(request.request.params.get('file')).toBe('a.txt');
        request.flush('submitted');
        expect(await result).toEqual({ fileContent: 'submitted' });
    });

    it('should read a file of the given commit as blob', async () => {
        const result = firstValueFrom(service.getFileAsBlob('image.png', undefined, commitId));
        const request = httpTestingController.expectOne((req) => req.method === 'GET' && req.url === `${participationUrl}/commits/${commitId}/file`);
        expect(request.request.responseType).toBe('blob');
        request.flush(new Blob(['x']));
        expect(await result).toBeInstanceOf(Blob);
    });

    it('should use the url of the given domain when reading a commit', async () => {
        const result = firstValueFrom(service.getRepositoryContent([DomainType.PARTICIPATION, { id: 7 }], commitId));
        httpTestingController.expectOne({ method: 'GET', url: `api/programming/participations/7/repository/commits/${commitId}/files` }).flush({});
        expect(await result).toEqual({});
    });

    it('keeps deferred paths distinct from empty template files and reads them from the template', async () => {
        const template: DomainChange = [DomainType.PARTICIPATION, { id: 7 }];
        const templateUrl = 'api/programming/participations/7/repository';
        const contents = firstValueFrom(service.getFilesWithContent(template));
        httpTestingController.expectOne({ method: 'GET', url: `${templateUrl}/files-content` }).flush({ 'large.txt': null, 'empty.txt': '' });
        expect(await contents).toEqual({ 'large.txt': null, 'empty.txt': '' });

        const preview = firstValueFrom(service.getFile('large.txt', template));
        httpTestingController.expectOne(`${templateUrl}/file?file=large.txt`).flush('Use Git to retrieve this file.', { status: 413, statusText: 'Content Too Large' });
        await expect(preview).rejects.toMatchObject({ status: 413 });
        const student = firstValueFrom(service.getFile('empty.txt'));
        httpTestingController.expectOne(`${participationUrl}/file?file=empty.txt`).flush('submission');
        expect(await student).toEqual({ fileContent: 'submission' });
    });

    it.each([0, 504])('exposes a connection error on an unavailable historical preview (HTTP %i)', async (status) => {
        const preview = firstValueFrom(service.getFile('Main.java', undefined, commitId));
        const request = httpTestingController.expectOne(`${participationUrl}/commits/${commitId}/file?file=Main.java`);
        request.error(new ProgressEvent('error'), { status, statusText: 'Unavailable' });
        await expect(preview).rejects.toBeInstanceOf(ConnectionError);
    });

    it('reads the selected participation through the plagiarism review endpoints', async () => {
        const compared: DomainChange = [DomainType.PARTICIPATION, { id: 7 }];
        const url = 'api/programming/participations/7/repository';
        const tree = firstValueFrom(service.getRepositoryContentForPlagiarismView(compared));
        httpTestingController.expectOne({ method: 'GET', url: `${url}/files-plagiarism-view` }).flush({ 'Main.java': FileType.FILE });
        expect(await tree).toEqual({ 'Main.java': FileType.FILE });
        const source = firstValueFrom(service.getFileForPlagiarismView('Main.java', compared));
        httpTestingController.expectOne(`${url}/file-plagiarism-view?file=Main.java`).flush('class Main {}');
        expect(await source).toEqual({ fileContent: 'class Main {}' });
    });

    it('excludes the problem statement from a committed batch save and delivers the result to its subscribers', async () => {
        const file = { fileName: 'Main.java', fileContent: 'class Main {}' };
        const save = service.updateFiles([file, { fileName: PROBLEM_STATEMENT_IDENTIFIER, fileContent: 'instructions' }], true);
        const notification = firstValueFrom(service.fileUpdateSubject);
        const result = firstValueFrom(save);
        const request = httpTestingController.expectOne({ method: 'PUT', url: `${participationUrl}/files?commit=yes` });
        expect(request.request.body).toEqual([file]);
        const response = { 'Main.java': 'class Main {}' };
        request.flush(response);
        expect(await result).toEqual(response);
        expect(await notification).toEqual(response);
    });

    it('reports a checkout conflict to batch subscribers and keeps the domain conflicted until resolved', async () => {
        const conflicts = TestBed.inject(CodeEditorConflictStateService);
        const states: GitConflictState[] = [];
        const subscription = conflicts.subscribeConflictState().subscribe((state) => states.push(state));
        const result = firstValueFrom(service.updateFiles([{ fileName: 'file', fileContent: 'local edit' }]));
        const notification = firstValueFrom(service.fileUpdateSubject);
        const failure = { error: RepositoryError.CHECKOUT_CONFLICT, participationId: 42, fileName: 'file' };
        httpTestingController.expectOne({ method: 'PUT', url: `${participationUrl}/files?commit=no` }).flush(failure);
        expect(await result).toEqual(failure);
        await expect(notification).rejects.toEqual(failure);
        expect(states).toEqual([GitConflictState.OK, GitConflictState.CHECKOUT_CONFLICT]);
        subscription.unsubscribe();
    });

    it('reports a conflicting commit and clears it after a reset and clean repository status', async () => {
        const repository = TestBed.inject(CodeEditorRepositoryService);
        const states: GitConflictState[] = [];
        const subscription = TestBed.inject(CodeEditorConflictStateService)
            .subscribeConflictState()
            .subscribe((state) => states.push(state));
        const commit = firstValueFrom(repository.commit());
        httpTestingController.expectOne({ method: 'POST', url: `${participationUrl}/commit` }).flush(null, { status: 409, statusText: 'Conflict' });
        await expect(commit).rejects.toMatchObject({ status: 409 });
        const conflicted = firstValueFrom(repository.getStatus());
        httpTestingController.expectOne(participationUrl).flush({ repositoryStatus: CommitState.CONFLICT });
        expect(await conflicted).toEqual({ repositoryStatus: CommitState.CONFLICT });
        expect(states).toEqual([GitConflictState.OK, GitConflictState.CHECKOUT_CONFLICT]);
        const reset = firstValueFrom(repository.resetRepository());
        httpTestingController.expectOne({ method: 'POST', url: `${participationUrl}/reset` }).flush(null);
        await reset;
        const clean = firstValueFrom(repository.getStatus());
        httpTestingController.expectOne(participationUrl).flush({ repositoryStatus: CommitState.CLEAN });
        await clean;
        expect(states).toEqual([GitConflictState.OK, GitConflictState.CHECKOUT_CONFLICT, GitConflictState.OK]);
        subscription.unsubscribe();
    });

    it('loads build logs for a participation and skips them after switching to an auxiliary repository', async () => {
        const logs = TestBed.inject(CodeEditorBuildLogService);
        const participation = firstValueFrom(logs.getBuildLogs());
        httpTestingController.expectOne({ method: 'GET', url: 'api/programming/participations/42/buildlogs' }).flush([{ log: 'compiled' }]);
        expect(await participation).toEqual([{ log: 'compiled' }]);
        TestBed.inject(DomainService).setDomain([DomainType.AUXILIARY_REPOSITORY, { id: 7 }]);
        expect(await firstValueFrom(logs.getBuildLogs())).toEqual([]);
    });
});

describe('CodeEditorRepositoryService pull routing', () => {
    it('uses POST for the selected repository', () => {
        TestBed.configureTestingModule({
            providers: [provideHttpClient(), provideHttpClientTesting(), { provide: WebsocketService, useValue: {} }],
        });
        const service = TestBed.inject(CodeEditorRepositoryService);
        const http = TestBed.inject(HttpTestingController);
        service.setDomain([DomainType.PARTICIPATION, { id: 12 }]);
        service.pull().subscribe();
        http.expectOne({ method: 'POST', url: 'api/programming/participations/12/repository/pull' }).flush(null);
        http.verify();
    });
});
