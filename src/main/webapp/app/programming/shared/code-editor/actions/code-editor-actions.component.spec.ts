import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { Component, signal, viewChild } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { ProfileService } from 'app/core/layouts/profiles/shared/profile.service';
import { By } from '@angular/platform-browser';
import { LocalStorageService } from 'app/foundation/service/local-storage.service';
import { SessionStorageService } from 'app/foundation/service/session-storage.service';
import { Observable, Subject, of } from 'rxjs';
import { isEqual as _isEqual } from 'lodash-es';
import {
    CodeEditorRepositoryFileService,
    CodeEditorRepositoryService,
    ConnectionError,
    FileCommitError,
} from 'app/programming/shared/code-editor/services/code-editor-repository.service';
import { MockProfileService } from 'test/helpers/mocks/service/mock-profile.service';
import { CodeEditorConflictStateService } from 'app/programming/shared/code-editor/services/code-editor-conflict-state.service';
import { CodeEditorActionsComponent } from 'app/programming/shared/code-editor/actions/code-editor-actions.component';
import { MockCodeEditorConflictStateService } from 'test/helpers/mocks/service/mock-code-editor-conflict-state.service';
import { MockCodeEditorRepositoryFileService } from 'test/helpers/mocks/service/mock-code-editor-repository-file.service';
import { MockCodeEditorRepositoryService } from 'test/helpers/mocks/service/mock-code-editor-repository.service';
import { CommitState, EditorState, FileSubmission, FileSubmissionError, GitConflictState, RepositoryError } from 'app/programming/shared/code-editor/model/code-editor.model';
import { MockTranslateService, TranslatePipeMock } from 'test/helpers/mocks/service/mock-translate.service';
import { FeatureToggleDirective } from 'app/foundation/feature-toggle/feature-toggle.directive';
import { TumAetUiDialogService } from '@tumaet/ui-angular/dialog';
import { MockDialogService } from 'test/helpers/mocks/service/mock-dialog.service';
import { TranslateService } from '@ngx-translate/core';
import { HttpErrorResponse, provideHttpClient } from '@angular/common/http';
import { provideHttpClientTesting } from '@angular/common/http/testing';
import { MockActivatedRoute } from 'test/helpers/mocks/activated-route/mock-activated-route';
import { ActivatedRoute } from '@angular/router';
import dayjs from 'dayjs/esm';
import { AlertService } from 'app/foundation/service/alert.service';
import { ProgrammingExercise } from 'app/programming/shared/entities/programming-exercise.model';
import { ProgrammingExerciseStudentParticipation } from 'app/exercise/shared/entities/participation/programming-exercise-student-participation.model';

/** Binds the actions through a template like CodeEditorContainerComponent, so saved files reach the input only on change detection. */
@Component({
    template: `<jhi-code-editor-actions
        [unsavedFiles]="files()"
        [disableAutoSave]="true"
        [(editorState)]="editorState"
        [(commitState)]="commitState"
        (onSavedFiles)="onSavedFiles($event)"
    />`,
    imports: [CodeEditorActionsComponent],
})
class SaveBeforeSwitchingHostComponent {
    readonly actions = viewChild.required(CodeEditorActionsComponent);
    readonly files = signal<Record<string, string>>({ 'file.txt': 'edited content' });
    editorState = EditorState.UNSAVED_CHANGES;
    commitState = CommitState.UNCOMMITTED_CHANGES;

    onSavedFiles(submission: FileSubmission) {
        this.files.set(Object.fromEntries(Object.entries(this.files()).filter(([fileName]) => submission[fileName])));
    }
}

// Cartesian product helper function
const cartesianConcatHelper = (a: any[], b: any[]): any[][] => ([] as any[][]).concat(...a.map((a2) => b.map((b2) => ([] as any[]).concat(a2, b2))));

/**
 * Returns the cartesian product for all arrays provided to the function.
 * Type of the arrays does not matter, it will just return the combinations without any type information.
 * Implementation taken from here: https://gist.github.com/ssippe/1f92625532eef28be6974f898efb23ef.
 * @param a an array
 * @param b another array
 * @param c rest of arrays
 */
const cartesianProduct = (a: any[], b: any[], ...c: any[][]): any[] => {
    if (!b || b.length === 0) {
        return a;
    }
    const [b2, ...c2] = c;
    const fab = cartesianConcatHelper(a, b);
    return cartesianProduct(fab, b2, ...c2);
};

describe('CodeEditorActionsComponent', () => {
    let comp: CodeEditorActionsComponent;
    let fixture: ComponentFixture<CodeEditorActionsComponent>;
    let codeEditorRepositoryFileService: CodeEditorRepositoryFileService;
    let codeEditorRepositoryService: CodeEditorRepositoryService;
    let updateFilesStub: ReturnType<typeof vi.spyOn>;
    let updateFileContentStub: ReturnType<typeof vi.spyOn>;
    let getRestResourceUrlStub: ReturnType<typeof vi.spyOn>;
    let commitStub: ReturnType<typeof vi.spyOn>;
    let pullStub: ReturnType<typeof vi.spyOn>;
    let resetRepositoryStub: ReturnType<typeof vi.spyOn>;
    let dialogService: TumAetUiDialogService;
    let conflictStateService: CodeEditorConflictStateService;

    beforeEach(() => {
        TestBed.configureTestingModule({
            imports: [CodeEditorActionsComponent, TranslatePipeMock, FeatureToggleDirective],
            providers: [
                { provide: CodeEditorRepositoryService, useClass: MockCodeEditorRepositoryService },
                { provide: CodeEditorRepositoryFileService, useClass: MockCodeEditorRepositoryFileService },
                { provide: CodeEditorConflictStateService, useClass: MockCodeEditorConflictStateService },
                { provide: TumAetUiDialogService, useClass: MockDialogService },
                LocalStorageService,
                SessionStorageService,
                { provide: TranslateService, useClass: MockTranslateService },
                { provide: ProfileService, useClass: MockProfileService },
                { provide: ActivatedRoute, useValue: new MockActivatedRoute({ id: 123 }) },
                provideHttpClient(),
                provideHttpClientTesting(),
            ],
        }).compileComponents();
        fixture = TestBed.createComponent(CodeEditorActionsComponent);
        comp = fixture.componentInstance;
        // unsavedFiles is now `input.required<>()` and editorState/commitState are `model.required<>()`.
        // Seed sensible defaults so tests that don't explicitly bind them don't trigger a
        // required-input validation error on first read.
        fixture.componentRef.setInput('unsavedFiles', {});
        fixture.componentRef.setInput('editorState', EditorState.CLEAN);
        fixture.componentRef.setInput('commitState', CommitState.UNDEFINED);
        codeEditorRepositoryFileService = TestBed.inject(CodeEditorRepositoryFileService);
        updateFilesStub = vi.spyOn(codeEditorRepositoryFileService, 'updateFiles');
        updateFileContentStub = vi.spyOn(codeEditorRepositoryFileService, 'updateFileContent');
        getRestResourceUrlStub = vi.spyOn(codeEditorRepositoryFileService, 'getRestResourceUrl');
        codeEditorRepositoryService = TestBed.inject(CodeEditorRepositoryService);
        commitStub = vi.spyOn(codeEditorRepositoryService, 'commit');
        pullStub = vi.spyOn(codeEditorRepositoryService, 'pull');
        resetRepositoryStub = vi.spyOn(codeEditorRepositoryService, 'resetRepository');
        dialogService = TestBed.inject(TumAetUiDialogService);
        conflictStateService = TestBed.inject(CodeEditorConflictStateService);
    });

    afterEach(() => {
        vi.useRealTimers();
        vi.restoreAllMocks();
    });

    describe('repository link', () => {
        const setRouteParams = (params: Record<string, number | string>) => {
            (TestBed.inject(ActivatedRoute) as unknown as MockActivatedRoute).setParameters(params);
            comp.ngOnInit();
        };

        it('should link the repository of a repository id', () => {
            setRouteParams({ courseId: 1, exerciseId: 2, repositoryType: 'TEMPLATE', repositoryId: 3 });

            expect(comp.repositoryLink()).toEqual(['/course-management', '1', 'programming-exercises', '2', 'repository', 'TEMPLATE', '3']);
        });

        it('should link the repository of the participation of a student opened from the participations page', () => {
            setRouteParams({ courseId: 1, exerciseId: 2, participationId: 3 });

            expect(comp.repositoryLink()).toEqual(['/course-management', '1', 'programming-exercises', '2', 'repository', 'USER', '3']);
        });

        it('should link the repository of an exam exercise with the exercise group before the exam in the right place', () => {
            setRouteParams({ courseId: 1, examId: 4, exerciseGroupId: 5, exerciseId: 2, participationId: 3 });

            expect(comp.repositoryLink()).toEqual(['/course-management', '1', 'exams', '4', 'exercise-groups', '5', 'programming-exercises', '2', 'repository', 'USER', '3']);
        });
    });

    it('should show refresh and submit button without any inputs', () => {
        fixture.detectChanges();
        const submitButton = fixture.debugElement.query(By.css('#submit_button'));
        const refreshButton = fixture.debugElement.query(By.css('#refresh_button'));
        expect(submitButton).not.toBeNull();
        expect(refreshButton).not.toBeNull();
    });

    const enableCommitButtonCombinations = cartesianProduct([EditorState.UNSAVED_CHANGES, EditorState.CLEAN], [CommitState.UNCOMMITTED_CHANGES, CommitState.CLEAN], [false, true]);
    const enableRefreshButtonCombinations = cartesianProduct(
        [EditorState.CLEAN, EditorState.UNSAVED_CHANGES],
        [CommitState.COULD_NOT_BE_RETRIEVED, CommitState.CLEAN, CommitState.UNCOMMITTED_CHANGES, CommitState.UNDEFINED],
        [false, true],
    );

    cartesianProduct(
        Object.keys(EditorState),
        Object.keys(CommitState).filter((commitState) => commitState !== CommitState.CONFLICT),
        [true, false],
    ).map((combination: [EditorState, CommitState, boolean]) => {
        const enableCommitButton = enableCommitButtonCombinations.some((c: [EditorState, CommitState, boolean]) => _isEqual(combination, c));
        const enableRefreshButton = enableRefreshButtonCombinations.some((c: [EditorState, CommitState, boolean]) => _isEqual(combination, c));
        return it(`Should
            ${enableCommitButton ? 'Enable commit button' : 'Disable commit button'} and
            ${enableRefreshButton ? 'Enable refresh buttton' : 'Disable refresh button'}
            for this state combination: EditorState.${combination[0]} / CommitState.${combination[1]} / ${combination[2] ? 'is building' : 'is not building'}
        `, () => {
            const [editorState, commitState, isBuilding] = combination;
            comp.editorState.set(editorState);
            comp.commitState.set(commitState);
            comp.isBuilding.set(isBuilding);
            fixture.detectChanges();
            const commitButton = fixture.debugElement.query(By.css('#submit_button'));
            const refreshButton = fixture.debugElement.query(By.css('#refresh_button'));

            expect(!commitButton.nativeElement.disabled).toEqual(enableCommitButton);
            expect(!refreshButton.nativeElement.disabled).toEqual(enableRefreshButton);
        });
    });

    it('should NOT update ui when building', () => {
        comp.editorState.set(EditorState.UNSAVED_CHANGES);
        comp.commitState.set(CommitState.COMMITTING);
        fixture.detectChanges();
        const commitButton = fixture.debugElement.query(By.css('#submit_button'));
        const commitButtonFeedbackBeforeStartBuild = commitButton.nativeElement.innerHTML;
        comp.isBuilding.set(true);
        fixture.detectChanges();
        const commitButtonFeedbackAfterStartBuild = commitButton.nativeElement.innerHTML;
        expect(commitButtonFeedbackAfterStartBuild).toEqual(commitButtonFeedbackBeforeStartBuild);
    });

    it('should call repositoryFileService to save unsavedFiles and emit result on success', () => {
        const unsavedFiles = { fileName: 'lorem ipsum fileContent lorem ipsum' };
        const savedFilesResult: { [fileName: string]: null } = { fileName: null };
        const onSavedFilesSpy = vi.spyOn(comp.onSavedFiles, 'emit');
        const saveObservable = new Subject<typeof savedFilesResult>();
        comp.editorState.set(EditorState.UNSAVED_CHANGES);
        comp.isBuilding.set(false);
        fixture.componentRef.setInput('unsavedFiles', unsavedFiles);
        fixture.detectChanges();

        updateFilesStub.mockReturnValue(saveObservable);

        comp.onSave();

        // wait for save result
        expect(comp.editorState()).toEqual(EditorState.SAVING);

        fixture.detectChanges();

        // receive result for save
        saveObservable.next(savedFilesResult);
        saveObservable.complete();
        expect(comp.editorState()).toEqual(EditorState.SAVING);
        expect(updateFilesStub).toHaveBeenNthCalledWith(1, [{ fileName: 'fileName', fileContent: unsavedFiles.fileName }], false, 'api/programming/participations/1/repository');
        expect(onSavedFilesSpy).toHaveBeenCalledWith(savedFilesResult);

        fixture.detectChanges();
    });

    it('should not report a file as saved when its content changed during the request', () => {
        const saveObservable = new Subject<{ fileName: null }>();
        const onSavedFilesSpy = vi.spyOn(comp.onSavedFiles, 'emit');
        comp.editorState.set(EditorState.UNSAVED_CHANGES);
        fixture.componentRef.setInput('unsavedFiles', { fileName: 'content being saved' });
        fixture.detectChanges();
        updateFilesStub.mockReturnValue(saveObservable);

        comp.onSave();
        fixture.componentRef.setInput('unsavedFiles', { fileName: 'newer collaborative edit' });
        fixture.detectChanges();
        saveObservable.next({ fileName: null });
        saveObservable.complete();

        expect(onSavedFilesSpy).not.toHaveBeenCalled();
    });

    it('should save three 7 MiB files in batches and commit only with the last batch', () => {
        const largeFileContent = 'a'.repeat(7 * 1024 * 1024);
        const unsavedFiles = {
            'first.txt': largeFileContent,
            'second.txt': largeFileContent,
            'third.txt': largeFileContent,
        };
        const firstBatchResponse = new Subject<FileSubmission>();
        const onSavedFilesSpy = vi.spyOn(comp.onSavedFiles, 'emit');
        fixture.componentRef.setInput('unsavedFiles', unsavedFiles);
        comp.editorState.set(EditorState.UNSAVED_CHANGES);
        updateFilesStub.mockReturnValueOnce(firstBatchResponse).mockReturnValueOnce(of({ 'third.txt': undefined }));

        comp.saveChangedFiles(true).subscribe();

        const allFileUpdates = Object.entries(unsavedFiles).map(([fileName, fileContent]) => ({ fileName, fileContent }));
        expect(new TextEncoder().encode(JSON.stringify(allFileUpdates)).length).toBeGreaterThan(20 * 1024 * 1024);
        const firstBatch = [
            { fileName: 'first.txt', fileContent: largeFileContent },
            { fileName: 'second.txt', fileContent: largeFileContent },
        ];
        expect(updateFilesStub).toHaveBeenCalledOnce();
        expect(updateFilesStub).toHaveBeenCalledWith(firstBatch, false, 'api/programming/participations/1/repository');
        expect(new TextEncoder().encode(JSON.stringify(firstBatch)).length).toBeLessThan(20 * 1024 * 1024);

        firstBatchResponse.next({ 'first.txt': undefined, 'second.txt': undefined });
        firstBatchResponse.complete();

        const secondBatch = [{ fileName: 'third.txt', fileContent: largeFileContent }];
        expect(updateFilesStub).toHaveBeenCalledTimes(2);
        expect(updateFilesStub).toHaveBeenLastCalledWith(secondBatch, true, 'api/programming/participations/1/repository');
        expect(new TextEncoder().encode(JSON.stringify(secondBatch)).length).toBeLessThan(20 * 1024 * 1024);
        expect(onSavedFilesSpy).toHaveBeenCalledWith({ 'first.txt': undefined, 'second.txt': undefined, 'third.txt': undefined });
    });

    it.each([false, true])('should keep using the original repository and ignore stale results (failure: %s)', (failure) => {
        const largeFileContent = 'a'.repeat(7 * 1024 * 1024);
        const firstBatchResponse = new Subject<FileSubmission>();
        const onSavedFilesSpy = vi.spyOn(comp.onSavedFiles, 'emit');
        const onErrorSpy = vi.spyOn(comp.onError, 'emit');
        fixture.componentRef.setInput('unsavedFiles', {
            'first.txt': largeFileContent,
            'second.txt': largeFileContent,
            'third.txt': largeFileContent,
        });
        getRestResourceUrlStub.mockReturnValue('api/programming/participations/1/repository');
        updateFilesStub.mockReturnValueOnce(firstBatchResponse).mockReturnValueOnce(of({ 'third.txt': undefined }));

        comp.saveChangedFiles(true).subscribe();
        getRestResourceUrlStub.mockReturnValue('api/programming/participations/2/repository');
        comp.editorState.set(EditorState.UNSAVED_CHANGES);
        if (failure) {
            firstBatchResponse.error(new Error('old repository failed'));
        } else {
            firstBatchResponse.next({ 'first.txt': undefined, 'second.txt': undefined });
            firstBatchResponse.complete();
        }

        expect(updateFilesStub).toHaveBeenCalledTimes(failure ? 1 : 2);
        expect(updateFilesStub.mock.calls[0][2]).toBe('api/programming/participations/1/repository');
        if (!failure) {
            expect(updateFilesStub.mock.calls[1][2]).toBe('api/programming/participations/1/repository');
        }
        expect(onSavedFilesSpy).not.toHaveBeenCalled();
        expect(onErrorSpy).not.toHaveBeenCalled();
        expect(comp.editorState()).toBe(EditorState.UNSAVED_CHANGES);
    });

    it('should not start a second save while the first save is in progress', () => {
        const saveResponse = new Subject<FileSubmission>();
        fixture.componentRef.setInput('unsavedFiles', { 'file.txt': 'older content' });
        comp.editorState.set(EditorState.UNSAVED_CHANGES);
        updateFilesStub.mockReturnValue(saveResponse);

        comp.saveChangedFiles().subscribe();
        fixture.componentRef.setInput('unsavedFiles', { 'file.txt': 'newer content' });
        // The parent resets this state through its unsavedFiles setter when editing during a request.
        comp.editorState.set(EditorState.UNSAVED_CHANGES);
        comp.saveChangedFiles().subscribe();
        comp.commit();

        expect(updateFilesStub).toHaveBeenCalledExactlyOnceWith([{ fileName: 'file.txt', fileContent: 'older content' }], false, 'api/programming/participations/1/repository');
        expect(commitStub).not.toHaveBeenCalled();
        saveResponse.next({ 'file.txt': null });
        saveResponse.complete();
        updateFilesStub.mockReturnValue(of({ 'file.txt': null }));
        comp.saveChangedFiles().subscribe();
        expect(updateFilesStub).toHaveBeenCalledTimes(2);
        expect(updateFilesStub.mock.calls[1][0]).toEqual([{ fileName: 'file.txt', fileContent: 'newer content' }]);
    });

    it('should flush edits made during an active save before allowing a repository switch', async () => {
        const activeSave = new Subject<FileSubmission>();
        const newerSave = new Subject<FileSubmission>();
        fixture.componentRef.setInput('unsavedFiles', { 'file.txt': 'older content' });
        updateFilesStub.mockReturnValueOnce(activeSave).mockReturnValueOnce(newerSave);
        comp.onSavedFiles.subscribe(() => fixture.componentRef.setInput('unsavedFiles', {}));
        comp.onSave();
        fixture.componentRef.setInput('unsavedFiles', { 'file.txt': 'newer content' });
        comp.editorState.set(EditorState.UNSAVED_CHANGES);
        const stepCompleted = vi.fn();
        const awaitingActiveSave = comp.saveBeforeSwitching().then(stepCompleted);
        expect(stepCompleted).not.toHaveBeenCalled();
        activeSave.next({ 'file.txt': null });
        activeSave.complete();
        await awaitingActiveSave;
        expect(updateFilesStub).toHaveBeenCalledOnce();
        // The caller repeats the step while edits remain.
        const savingNewerEdits = comp.saveBeforeSwitching().then(stepCompleted);
        expect(updateFilesStub).toHaveBeenCalledTimes(2);
        expect(updateFilesStub.mock.calls[1][0]).toEqual([{ fileName: 'file.txt', fileContent: 'newer content' }]);
        expect(updateFilesStub.mock.calls[1][2]).toBe('api/programming/participations/1/repository');
        expect(stepCompleted).toHaveBeenCalledOnce();
        newerSave.next({ 'file.txt': null });
        newerSave.complete();
        await savingNewerEdits;
        expect(stepCompleted).toHaveBeenCalledTimes(2);
    });

    it('should upload unchanged files once before a switch although the bound input updates only on change detection', async () => {
        TestBed.resetTestingModule();
        TestBed.configureTestingModule({
            imports: [SaveBeforeSwitchingHostComponent],
            providers: [
                { provide: CodeEditorRepositoryService, useClass: MockCodeEditorRepositoryService },
                { provide: CodeEditorRepositoryFileService, useClass: MockCodeEditorRepositoryFileService },
                { provide: CodeEditorConflictStateService, useClass: MockCodeEditorConflictStateService },
                { provide: TumAetUiDialogService, useClass: MockDialogService },
                LocalStorageService,
                SessionStorageService,
                { provide: TranslateService, useClass: MockTranslateService },
                { provide: ProfileService, useClass: MockProfileService },
                { provide: ActivatedRoute, useValue: new MockActivatedRoute({ id: 123 }) },
                provideHttpClient(),
                provideHttpClientTesting(),
            ],
        });
        const hostFixture = TestBed.createComponent(SaveBeforeSwitchingHostComponent);
        await hostFixture.whenStable();
        const updateFiles = vi.spyOn(TestBed.inject(CodeEditorRepositoryFileService), 'updateFiles').mockImplementation(() => {
            // Answer in a later task, as HttpClient does, so no change detection runs before the save resolves.
            const response = new Subject<FileSubmission>();
            setTimeout(() => {
                response.next({ 'file.txt': undefined });
                response.complete();
            });
            return response;
        });

        await hostFixture.componentInstance.actions().saveBeforeSwitching();

        expect(updateFiles).toHaveBeenCalledExactlyOnceWith([{ fileName: 'file.txt', fileContent: 'edited content' }], false, 'api/programming/participations/1/repository');
        await hostFixture.whenStable();
        expect(hostFixture.componentInstance.files()).toEqual({});
    });

    it('suspends autosave while discard awaits navigation and resumes after cancellation', () => {
        vi.useFakeTimers();
        try {
            fixture.componentRef.setInput('unsavedFiles', { 'file.txt': 'keep if cancelled' });
            fixture.detectChanges();
            updateFilesStub.mockReturnValue(of({ 'file.txt': null }));
            comp.setDiscardPending(true);
            comp.commit();
            vi.advanceTimersByTime(30_000);
            expect(updateFilesStub).not.toHaveBeenCalled();
            comp.setDiscardPending(false);
            vi.advanceTimersByTime(30_000);
            expect(updateFilesStub).toHaveBeenCalledExactlyOnceWith(
                [{ fileName: 'file.txt', fileContent: 'keep if cancelled' }],
                false,
                'api/programming/participations/1/repository',
            );
            fixture.destroy();
        } finally {
            vi.useRealTimers();
        }
    });

    it('should preserve a successful file named __proto__ in the aggregated result', () => {
        const unsavedFiles = Object.fromEntries([['__proto__', 'content']]);
        const saveResponse = Object.fromEntries([['__proto__', null]]);
        const onSavedFilesSpy = vi.spyOn(comp.onSavedFiles, 'emit');
        fixture.componentRef.setInput('unsavedFiles', unsavedFiles);
        comp.editorState.set(EditorState.UNSAVED_CHANGES);
        updateFilesStub.mockReturnValue(of(saveResponse));

        comp.saveChangedFiles().subscribe();

        const emittedSubmission = onSavedFilesSpy.mock.calls[0][0];
        expect(Object.hasOwn(emittedSubmission, '__proto__')).toBe(true);
        expect(emittedSubmission['__proto__']).toBeNull();
    });

    it.each([false, true])('should report earlier saved files after a later HTTP failure without clearing newer edits (edited: %s)', (edited) => {
        const content = 'a'.repeat(7 * 1024 * 1024);
        const laterResponse = new Subject<FileSubmission>();
        const onSavedFilesSpy = vi.spyOn(comp.onSavedFiles, 'emit');
        const onErrorSpy = vi.spyOn(comp.onError, 'emit');
        fixture.componentRef.setInput('unsavedFiles', { 'first.txt': content, 'second.txt': content, 'third.txt': content });
        updateFilesStub.mockReturnValueOnce(of({ 'first.txt': null, 'second.txt': null })).mockReturnValueOnce(laterResponse);
        comp.onSave();
        if (edited) {
            fixture.componentRef.setInput('unsavedFiles', { 'first.txt': 'newer edit', 'second.txt': content, 'third.txt': content });
        }
        laterResponse.error(new Error('connection lost'));

        expect(onSavedFilesSpy).toHaveBeenCalledExactlyOnceWith(edited ? { 'second.txt': null } : { 'first.txt': null, 'second.txt': null });
        expect(onErrorSpy).toHaveBeenCalledExactlyOnceWith('saveFailed');
        expect(comp.editorState()).toBe(EditorState.UNSAVED_CHANGES);
    });

    it.each([false, true])('should report uploaded files without completing the commit after a commit failure (edited: %s)', (edited) => {
        const response = new Subject<FileSubmission>();
        const onSavedFilesSpy = vi.spyOn(comp.onSavedFiles, 'emit');
        const onCommitSpy = vi.spyOn(comp.onCommit, 'emit');
        const onErrorSpy = vi.spyOn(comp.onError, 'emit');
        fixture.componentRef.setInput('unsavedFiles', { 'first.txt': 'original', 'second.txt': 'content' });
        updateFilesStub.mockReturnValue(response);
        comp.commit();
        if (edited) {
            fixture.componentRef.setInput('unsavedFiles', { 'first.txt': 'newer edit', 'second.txt': 'content' });
        }
        const cause = new HttpErrorResponse({ status: 400, error: { detail: 'submitAfterDueDate' } });
        response.error(new FileCommitError({ 'first.txt': null, 'second.txt': null }, cause));

        expect(onSavedFilesSpy).toHaveBeenCalledExactlyOnceWith(edited ? { 'second.txt': null } : { 'first.txt': null, 'second.txt': null });
        expect(onCommitSpy).not.toHaveBeenCalled();
        expect(comp.isBuilding()).toBe(false);
        expect(comp.commitState()).toBe(CommitState.UNCOMMITTED_CHANGES);
        expect(comp.editorState()).toBe(edited ? EditorState.UNSAVED_CHANGES : EditorState.CLEAN);
        expect(onErrorSpy.mock.calls.map(([error]) => error)).toEqual(['saveFailed', 'submitFailed', 'submitAfterDueDate']);
    });

    it('should stop before the final committing batch when an earlier file update reports an error', () => {
        const largeFileContent = 'a'.repeat(7 * 1024 * 1024);
        const firstBatchResponse = new Subject<FileSubmission>();
        const onSavedFilesSpy = vi.spyOn(comp.onSavedFiles, 'emit');
        const onCommitSpy = vi.spyOn(comp.onCommit, 'emit');
        fixture.componentRef.setInput('unsavedFiles', {
            'first.txt': largeFileContent,
            'second.txt': largeFileContent,
            'third.txt': largeFileContent,
        });
        comp.commitState.set(CommitState.UNCOMMITTED_CHANGES);
        comp.editorState.set(EditorState.UNSAVED_CHANGES);
        updateFilesStub.mockReturnValue(firstBatchResponse);

        comp.commit();
        firstBatchResponse.next({ 'first.txt': null, 'second.txt': 'save failed' });
        firstBatchResponse.complete();

        expect(updateFilesStub).toHaveBeenCalledOnce();
        expect(updateFilesStub.mock.calls[0][1]).toBe(false);
        expect(onSavedFilesSpy).toHaveBeenCalledWith({ 'first.txt': null, 'second.txt': 'save failed' });
        expect(onCommitSpy).not.toHaveBeenCalled();
        expect(comp.isBuilding()).toBe(false);
        expect(comp.commitState()).toBe(CommitState.UNCOMMITTED_CHANGES);
    });

    it.each([true, false])('should report an oversized file without blocking valid files (valid file present: %s)', (withValidFile) => {
        const files: Record<string, string> = { 'oversized.txt': 'a'.repeat(10 * 1024 * 1024 + 1) };
        if (withValidFile) files['small.txt'] = 'valid content';
        fixture.componentRef.setInput('unsavedFiles', files);
        comp.commitState.set(CommitState.UNCOMMITTED_CHANGES);
        const onSavedFilesSpy = vi.spyOn(comp.onSavedFiles, 'emit');
        const onCommitSpy = vi.spyOn(comp.onCommit, 'emit');
        updateFilesStub.mockReturnValue(of({ 'small.txt': null }));

        comp.commit();

        expect(updateFilesStub).toHaveBeenCalledTimes(withValidFile ? 1 : 0);
        if (withValidFile) {
            expect(updateFilesStub).toHaveBeenCalledWith([{ fileName: 'small.txt', fileContent: 'valid content' }], false, 'api/programming/participations/1/repository');
        }
        expect(onSavedFilesSpy).toHaveBeenCalledOnce();
        const result = onSavedFilesSpy.mock.calls[0][0];
        expect(result['oversized.txt']).toBe('The file exceeds the size limit of 10485760 bytes.');
        if (withValidFile) expect(result['small.txt']).toBeNull();
        expect(updateFileContentStub).not.toHaveBeenCalled();
        expect(commitStub).not.toHaveBeenCalled();
        expect(onCommitSpy).not.toHaveBeenCalled();
    });

    it('should stop batched saving for a checkout conflict without a file name', () => {
        const largeFileContent = 'a'.repeat(7 * 1024 * 1024);
        const firstBatchResponse = new Subject<FileSubmission | FileSubmissionError>();
        const onErrorSpy = vi.spyOn(comp.onError, 'emit');
        fixture.componentRef.setInput('unsavedFiles', {
            'first.txt': largeFileContent,
            'second.txt': largeFileContent,
            'third.txt': largeFileContent,
        });
        comp.editorState.set(EditorState.UNSAVED_CHANGES);
        updateFilesStub.mockReturnValue(firstBatchResponse);

        comp.saveChangedFiles(true).subscribe({ error: () => {} });
        firstBatchResponse.next({ error: RepositoryError.CHECKOUT_CONFLICT, participationId: 1 });

        expect(updateFilesStub).toHaveBeenCalledOnce();
        expect(onErrorSpy).toHaveBeenCalledWith('saveFailed');
    });

    it('should delegate escaped file content to the shared bounded upload path', () => {
        const escapedFileContent = '\u0001'.repeat(4 * 1024 * 1024);
        const fileUpdates = [{ fileName: 'escaped.txt', fileContent: escapedFileContent }];
        fixture.componentRef.setInput('unsavedFiles', { 'escaped.txt': escapedFileContent });
        updateFilesStub.mockReturnValue(of({ 'escaped.txt': null }));

        comp.saveChangedFiles(true).subscribe();

        expect(new TextEncoder().encode(escapedFileContent).length).toBeLessThan(10 * 1024 * 1024);
        expect(new TextEncoder().encode(JSON.stringify(fileUpdates)).length).toBeGreaterThan(20 * 1024 * 1024);
        expect(updateFilesStub).toHaveBeenCalledExactlyOnceWith(fileUpdates, true, 'api/programming/participations/1/repository');
    });

    it('should continue saving after a successful file named error', () => {
        const largeFileContent = 'a'.repeat(7 * 1024 * 1024);
        const firstBatchResponse = new Subject<FileSubmission>();
        const onSavedFilesSpy = vi.spyOn(comp.onSavedFiles, 'emit');
        fixture.componentRef.setInput('unsavedFiles', {
            error: largeFileContent,
            'second.txt': largeFileContent,
            'third.txt': largeFileContent,
        });
        updateFilesStub.mockReturnValueOnce(firstBatchResponse).mockReturnValueOnce(of({ 'third.txt': undefined }));

        comp.saveChangedFiles(true).subscribe();
        firstBatchResponse.next({ error: null, 'second.txt': undefined });
        firstBatchResponse.complete();

        expect(updateFilesStub).toHaveBeenCalledTimes(2);
        expect(updateFilesStub.mock.calls[1][0]).toEqual([{ fileName: 'third.txt', fileContent: largeFileContent }]);
        expect(onSavedFilesSpy).toHaveBeenCalledWith({ error: null, 'second.txt': undefined, 'third.txt': undefined });
    });

    it('should call repositoryFileService to save unsavedFiles and emit an error on failure', () => {
        const unsavedFiles = { fileName: 'lorem ipsum fileContent lorem ipsum' };
        const errorResponse = { error: 'fatalError' };
        const onErrorSpy = vi.spyOn(comp.onError, 'emit');
        const saveObservable = new Subject<typeof errorResponse>();
        comp.editorState.set(EditorState.UNSAVED_CHANGES);
        comp.isBuilding.set(false);
        fixture.componentRef.setInput('unsavedFiles', unsavedFiles);
        fixture.detectChanges();

        updateFilesStub.mockReturnValue(saveObservable);

        comp.onSave();

        // waiting for save result
        expect(updateFilesStub).toHaveBeenNthCalledWith(1, [{ fileName: 'fileName', fileContent: unsavedFiles.fileName }], false, 'api/programming/participations/1/repository');
        expect(comp.editorState()).toEqual(EditorState.SAVING);

        fixture.detectChanges();

        // receive error for save
        saveObservable.error(errorResponse);
        expect(onErrorSpy).toHaveBeenCalledWith('saveFailed');
        expect(comp.editorState()).toEqual(EditorState.UNSAVED_CHANGES);
        fixture.detectChanges();
    });

    it('should commit if no unsaved changes exist and update its state on response', () => {
        const commitObservable = new Subject<null>();
        comp.commitState.set(CommitState.UNCOMMITTED_CHANGES);
        comp.editorState.set(EditorState.CLEAN);
        comp.isBuilding.set(false);
        fixture.componentRef.setInput('unsavedFiles', {});
        fixture.detectChanges();

        commitStub.mockReturnValue(commitObservable);

        const commitButton = fixture.debugElement.query(By.css('#submit_button'));
        expect(commitButton.nativeElement.disabled).toBe(false);

        // start commit, wait for result
        commitButton.nativeElement.click();
        expect(commitStub).toHaveBeenNthCalledWith(1);
        expect(comp.isBuilding()).toBe(false);
        expect(comp.commitState()).toEqual(CommitState.COMMITTING);

        fixture.detectChanges();
        expect(commitButton.nativeElement.disabled).toBe(true);

        // commit result mockReturnValue
        commitObservable.next(null);
        expect(comp.isBuilding()).toBe(true);
        expect(comp.commitState()).toEqual(CommitState.CLEAN);

        fixture.detectChanges();
        expect(commitButton.nativeElement.disabled).toBe(false);
    });

    it('should commit if no unsaved changes exist and emit an error on error response', () => {
        const commitObservable = new Subject<void>();
        const onErrorSpy = vi.spyOn(comp.onError, 'emit');
        comp.commitState.set(CommitState.UNCOMMITTED_CHANGES);
        comp.editorState.set(EditorState.CLEAN);
        comp.isBuilding.set(false);
        fixture.componentRef.setInput('unsavedFiles', {});
        fixture.detectChanges();

        commitStub.mockReturnValue(commitObservable);

        const commitButton = fixture.debugElement.query(By.css('#submit_button'));
        expect(commitButton.nativeElement.disabled).toBe(false);

        // start commit, wait for result
        commitButton.nativeElement.click();
        expect(commitStub).toHaveBeenNthCalledWith(1);
        expect(comp.isBuilding()).toBe(false);
        expect(comp.commitState()).toEqual(CommitState.COMMITTING);

        fixture.detectChanges();
        expect(commitButton.nativeElement.disabled).toBe(true);

        // commit result mockReturnValue an error
        commitObservable.error('error!');
        expect(comp.isBuilding()).toBe(false);
        expect(comp.commitState()).toEqual(CommitState.UNCOMMITTED_CHANGES);
        expect(onErrorSpy).toHaveBeenNthCalledWith(1, 'submitFailed');

        fixture.detectChanges();
        expect(commitButton.nativeElement.disabled).toBe(false);
    });

    it('should emit different error messages on different error responses', () => {
        let commitObservable = new Subject<void>();
        const onErrorSpy = vi.spyOn(comp.onError, 'emit');
        comp.commitState.set(CommitState.UNCOMMITTED_CHANGES);
        fixture.detectChanges();

        commitStub.mockReturnValue(commitObservable);

        const commitButton = fixture.debugElement.query(By.css('#submit_button'));

        commitButton.nativeElement.click();
        commitObservable.error({ error: { detail: 'submitBeforeStartDate' } });
        expect(onErrorSpy).toHaveBeenNthCalledWith(1, 'submitFailed');
        expect(onErrorSpy).toHaveBeenNthCalledWith(2, 'submitBeforeStartDate');

        commitObservable = new Subject<void>();
        commitStub.mockReturnValue(commitObservable);
        commitButton.nativeElement.click();
        commitObservable.error({ error: { detail: 'submitAfterDueDate' } });
        expect(onErrorSpy).toHaveBeenNthCalledWith(4, 'submitAfterDueDate');

        commitObservable = new Subject<void>();
        commitStub.mockReturnValue(commitObservable);
        commitButton.nativeElement.click();
        commitObservable.error({ error: { detail: 'submitAfterReachingSubmissionLimit' } });
        expect(onErrorSpy).toHaveBeenNthCalledWith(6, 'submitAfterReachingSubmissionLimit');
    });

    describe('commit with a build time window', () => {
        const windowStart = dayjs('2026-10-01T10:00:00Z');
        const windowEnd = dayjs('2026-10-01T12:00:00Z');

        const commitAt = (now: dayjs.Dayjs, options: { isAtLeastEditor?: boolean } = {}) => {
            vi.useFakeTimers();
            vi.setSystemTime(now.toDate());
            const exercise = new ProgrammingExercise(undefined, undefined);
            exercise.isAtLeastEditor = options.isAtLeastEditor ?? false;
            exercise.buildConfig!.advancedSettings = { buildTimeWindow: { start: windowStart, end: windowEnd } };
            const participation = new ProgrammingExerciseStudentParticipation();
            participation.exercise = exercise;
            fixture.componentRef.setInput('participation', participation);
            comp.commitState.set(CommitState.UNCOMMITTED_CHANGES);
            comp.editorState.set(EditorState.CLEAN);
            comp.isBuilding.set(false);
            fixture.detectChanges();
            commitStub.mockReturnValue(of(null));
            comp.commit();
        };

        afterEach(() => {
            vi.useRealTimers();
        });

        it.each([
            ['before', windowStart.subtract(1, 'minute')],
            ['after', windowEnd.add(1, 'minute')],
        ])('should tell that the commit was not built and not show a build %s the window', (_, now) => {
            const infoSpy = vi.spyOn(TestBed.inject(AlertService), 'info');

            commitAt(now);

            expect(infoSpy).toHaveBeenCalledExactlyOnceWith('artemisApp.editor.committedOutsideBuildWindow');
            expect(comp.isBuilding()).toBe(false);
            expect(comp.commitState()).toBe(CommitState.CLEAN);
        });

        it('should expect a build inside the window', () => {
            const infoSpy = vi.spyOn(TestBed.inject(AlertService), 'info');

            commitAt(windowStart.add(1, 'minute'));

            expect(infoSpy).not.toHaveBeenCalled();
            expect(comp.isBuilding()).toBe(true);
        });

        it('should expect a build for editors and instructors outside the window', () => {
            const infoSpy = vi.spyOn(TestBed.inject(AlertService), 'info');

            commitAt(windowEnd.add(1, 'day'), { isAtLeastEditor: true });

            expect(infoSpy).not.toHaveBeenCalled();
            expect(comp.isBuilding()).toBe(true);
        });
    });

    it('should not commit if unsavedFiles exist, instead should save files with commit set to true', async () => {
        const unsavedFiles = { fileName: 'lorem ipsum fileContent lorem ipsum' };
        const saveObservable = new Subject<null>();
        const saveChangedFilesStub = vi.spyOn(comp, 'saveChangedFiles');
        comp.commitState.set(CommitState.UNCOMMITTED_CHANGES);
        comp.editorState.set(EditorState.UNSAVED_CHANGES);
        comp.isBuilding.set(false);

        fixture.componentRef.setInput('unsavedFiles', unsavedFiles);
        fixture.detectChanges();

        saveChangedFilesStub.mockReturnValue(saveObservable as unknown as Observable<FileSubmission | undefined>);

        const commitButton = fixture.debugElement.query(By.css('#submit_button'));
        expect(commitButton.nativeElement.disabled).toBe(false);

        // unsaved changes exist, needs to save files first
        commitButton.nativeElement.click();

        expect(commitStub).not.toHaveBeenCalled();
        expect(saveChangedFilesStub).toHaveBeenCalledOnce();
        expect(comp.commitState()).toEqual(CommitState.COMMITTING);

        // save + commit completed
        saveObservable.next(null);
        expect(comp.commitState()).toEqual(CommitState.COMMITTING);

        // editorState SAVING -> CLEAN drives a setTimeout(0) commit completion; flush the macrotask.
        comp.editorState.set(EditorState.SAVING);
        fixture.detectChanges();
        comp.editorState.set(EditorState.CLEAN);
        fixture.detectChanges();
        await new Promise((resolve) => setTimeout(resolve, 0));

        expect(comp.isBuilding()).toBe(true);
        expect(comp.commitState()).toEqual(CommitState.CLEAN);

        fixture.detectChanges();
        expect(commitButton.nativeElement.disabled).toBe(false);

        fixture.destroy();
    });

    it.each([false, true])('should retain saved files and newer edits when the commit is rate-limited (edited: %s)', (edited) => {
        const unsavedFiles = { 'src/Main.java': 'class Main {}' };
        const saveObservable = new Subject<FileSubmission>();
        const onSavedFilesSpy = vi.spyOn(comp.onSavedFiles, 'emit');
        const onErrorSpy = vi.spyOn(comp.onError, 'emit');
        comp.commitState.set(CommitState.UNCOMMITTED_CHANGES);
        comp.editorState.set(EditorState.UNSAVED_CHANGES);
        comp.isBuilding.set(false);
        fixture.componentRef.setInput('unsavedFiles', unsavedFiles);
        fixture.detectChanges();
        updateFilesStub.mockReturnValue(saveObservable);

        fixture.debugElement.query(By.css('#submit_button')).nativeElement.click();
        expect(updateFilesStub).toHaveBeenCalledWith([{ fileName: 'src/Main.java', fileContent: 'class Main {}' }], true, codeEditorRepositoryFileService.getRestResourceUrl());

        if (edited) {
            fixture.componentRef.setInput('unsavedFiles', { 'src/Main.java': 'class Main { int value; }' });
        }
        saveObservable.error(new FileCommitError({ 'src/Main.java': undefined }, new HttpErrorResponse({ status: 429 })));

        if (edited) {
            expect(onSavedFilesSpy).not.toHaveBeenCalled();
        } else {
            expect(onSavedFilesSpy).toHaveBeenCalledExactlyOnceWith({ 'src/Main.java': undefined });
        }
        expect(comp.editorState()).toEqual(edited ? EditorState.UNSAVED_CHANGES : EditorState.CLEAN);
        expect(onErrorSpy).toHaveBeenCalledExactlyOnceWith('commitLimitReached');
        expect(comp.commitState()).toEqual(CommitState.UNCOMMITTED_CHANGES);
        expect(comp.isBuilding()).toBe(false);
    });

    it('should report a refused commit without unsaved files', () => {
        const commitObservable = new Subject<void>();
        const onErrorSpy = vi.spyOn(comp.onError, 'emit');
        comp.commitState.set(CommitState.UNCOMMITTED_CHANGES);
        comp.editorState.set(EditorState.CLEAN);
        fixture.componentRef.setInput('unsavedFiles', {});
        fixture.detectChanges();
        commitStub.mockReturnValue(commitObservable);

        fixture.debugElement.query(By.css('#submit_button')).nativeElement.click();
        commitObservable.error(new HttpErrorResponse({ status: 429 }));

        expect(onErrorSpy).toHaveBeenCalledExactlyOnceWith('commitLimitReached');
        expect(comp.commitState()).toEqual(CommitState.UNCOMMITTED_CHANGES);
    });

    it.each([true, false])('should autosave unsaved files after 30 seconds if autosave is not disabled', async (disableAutoSave: boolean) => {
        vi.useFakeTimers();
        const unsavedFiles = { fileName: 'lorem ipsum fileContent lorem ipsum' };
        const savedFilesResult: { [fileName: string]: null } = { fileName: null };
        const saveObservable = new Subject<typeof savedFilesResult>();
        comp.editorState.set(EditorState.UNSAVED_CHANGES);
        comp.isBuilding.set(false);
        fixture.componentRef.setInput('unsavedFiles', unsavedFiles);
        fixture.componentRef.setInput('disableAutoSave', disableAutoSave);

        const saveChangedFilesSpy = vi.spyOn(comp, 'saveChangedFiles');
        fixture.detectChanges();

        updateFilesStub.mockReturnValue(saveObservable);

        vi.advanceTimersByTime(1000 * 31);

        // receive result for save
        if (disableAutoSave) {
            expect(saveChangedFilesSpy).not.toHaveBeenCalled();
            expect(comp.editorState()).toEqual(EditorState.UNSAVED_CHANGES);
        } else {
            expect(saveChangedFilesSpy).toHaveBeenCalledOnce();
            expect(saveChangedFilesSpy).toHaveBeenCalledWith();
            saveObservable.next(savedFilesResult);
            expect(comp.editorState()).toEqual(EditorState.SAVING);
        }

        vi.useRealTimers();
        fixture.detectChanges();
        fixture.destroy();
    });

    it('should save on destroy', () => {
        const unsavedFiles = { fileName: 'lorem ipsum fileContent lorem ipsum' };
        const savedFilesResult: { [fileName: string]: null } = { fileName: null };
        const saveObservable = new Subject<typeof savedFilesResult>();
        comp.editorState.set(EditorState.UNSAVED_CHANGES);
        comp.isBuilding.set(false);
        fixture.componentRef.setInput('unsavedFiles', unsavedFiles);
        fixture.detectChanges();

        updateFilesStub.mockReturnValue(saveObservable);

        // receive result for save
        saveObservable.next(savedFilesResult);

        fixture.detectChanges();
        fixture.destroy();

        expect(updateFilesStub).toHaveBeenCalledWith([{ fileName: 'fileName', fileContent: unsavedFiles.fileName }], false, 'api/programming/participations/1/repository');
    });

    it.each([false, true])('should save the final edits to the original repository after destruction during an autosave (active save fails: %s)', (fails) => {
        const activeSave = new Subject<FileSubmission>();
        const finalSave = new Subject<FileSubmission>();
        const onSavedFilesSpy = vi.spyOn(comp.onSavedFiles, 'emit');
        const onErrorSpy = vi.spyOn(comp.onError, 'emit');
        fixture.componentRef.setInput('unsavedFiles', { 'file.txt': 'older content' });
        updateFilesStub.mockReturnValueOnce(activeSave).mockReturnValueOnce(finalSave);
        comp.onSave();
        fixture.componentRef.setInput('unsavedFiles', { 'file.txt': 'final edit', 'new.txt': 'new file' });
        fixture.destroy();
        if (fails) {
            getRestResourceUrlStub.mockReturnValue('api/programming/participations/2/repository');
        }
        expect(updateFilesStub).toHaveBeenCalledOnce();
        if (fails) {
            activeSave.error(new Error('save failed'));
        } else {
            activeSave.next({ 'file.txt': null });
            activeSave.complete();
        }
        expect(updateFilesStub).toHaveBeenCalledTimes(2);
        expect(updateFilesStub).toHaveBeenLastCalledWith(
            [
                { fileName: 'file.txt', fileContent: 'final edit' },
                { fileName: 'new.txt', fileContent: 'new file' },
            ],
            false,
            'api/programming/participations/1/repository',
        );
        finalSave.next({ 'file.txt': null, 'new.txt': null });
        finalSave.complete();
        expect(onSavedFilesSpy).not.toHaveBeenCalled();
        expect(onErrorSpy).not.toHaveBeenCalled();
    });

    describe('when actions are disabled', () => {
        beforeEach(() => {
            fixture.componentRef.setInput('disableActions', true);
            fixture.componentRef.setInput('unsavedFiles', { fileName: 'dirty content' });
            comp.editorState.set(EditorState.UNSAVED_CHANGES);
            comp.commitState.set(CommitState.UNCOMMITTED_CHANGES);
        });

        it('should not save dirty files directly', () => {
            const nextSpy = vi.fn();
            const onSavedFilesSpy = vi.spyOn(comp.onSavedFiles, 'emit');

            comp.saveChangedFiles(true).subscribe(nextSpy);

            expect(updateFilesStub).not.toHaveBeenCalled();
            expect(nextSpy).not.toHaveBeenCalled();
            expect(onSavedFilesSpy).not.toHaveBeenCalled();
            expect(comp.editorState()).toBe(EditorState.UNSAVED_CHANGES);
        });

        it('should not save dirty files through onSave', () => {
            const saveChangedFilesSpy = vi.spyOn(comp, 'saveChangedFiles');

            comp.onSave();

            expect(saveChangedFilesSpy).not.toHaveBeenCalled();
            expect(updateFilesStub).not.toHaveBeenCalled();
        });

        it('should not autosave dirty files', () => {
            vi.useFakeTimers();
            const saveChangedFilesSpy = vi.spyOn(comp, 'saveChangedFiles');
            fixture.detectChanges();

            vi.advanceTimersByTime(1000 * 31);

            expect(saveChangedFilesSpy).not.toHaveBeenCalled();
            expect(updateFilesStub).not.toHaveBeenCalled();
            expect(comp.editorState()).toBe(EditorState.UNSAVED_CHANGES);
            vi.useRealTimers();
        });

        it('should not save dirty files on destroy', () => {
            const saveChangedFilesSpy = vi.spyOn(comp, 'saveChangedFiles');
            fixture.detectChanges();

            fixture.destroy();

            expect(saveChangedFilesSpy).not.toHaveBeenCalled();
            expect(updateFilesStub).not.toHaveBeenCalled();
            expect(comp.editorState()).toBe(EditorState.UNSAVED_CHANGES);
        });

        it.each([
            ['dirty files', { fileName: 'dirty content' }],
            ['a clean working tree', {}],
        ])('should not submit with %s', (_description, unsavedFiles) => {
            const onCommitSpy = vi.spyOn(comp.onCommit, 'emit');
            fixture.componentRef.setInput('unsavedFiles', unsavedFiles);

            comp.commit();

            expect(updateFilesStub).not.toHaveBeenCalled();
            expect(commitStub).not.toHaveBeenCalled();
            expect(onCommitSpy).not.toHaveBeenCalled();
            expect(comp.commitState()).toBe(CommitState.UNCOMMITTED_CHANGES);
            expect(comp.isBuilding()).toBe(false);
        });

        it('should not open the reset dialog or mutate the repository', () => {
            const openStub = vi.spyOn(dialogService, 'open');

            comp.resetRepository();

            expect(openStub).not.toHaveBeenCalled();
            expect(resetRepositoryStub).not.toHaveBeenCalled();
        });

        it('should not refresh dirty files through user actions', () => {
            const openStub = vi.spyOn(dialogService, 'open');
            const refreshResult = vi.fn();

            comp.onRefresh();
            comp.executeRefresh().subscribe(refreshResult);

            expect(openStub).not.toHaveBeenCalled();
            expect(pullStub).not.toHaveBeenCalled();
            expect(refreshResult).not.toHaveBeenCalled();
            expect(comp.editorState()).toBe(EditorState.UNSAVED_CHANGES);
        });
    });

    it('should not reset the repository if actions become disabled while the confirmation dialog is open', () => {
        const onClose = new Subject<boolean | undefined>();
        vi.spyOn(dialogService, 'open').mockReturnValue({ onClose, close: vi.fn() } as any);

        comp.resetRepository();
        fixture.componentRef.setInput('disableActions', true);
        onClose.next(true);

        expect(resetRepositoryStub).not.toHaveBeenCalled();
    });

    it('should not refresh if actions become disabled while the confirmation dialog is open', () => {
        const onClose = new Subject<boolean | undefined>();
        vi.spyOn(dialogService, 'open').mockReturnValue({ onClose, close: vi.fn() } as any);
        const executeRefreshStub = vi.spyOn(comp, 'executeRefresh').mockReturnValue(of(false));
        comp.editorState.set(EditorState.UNSAVED_CHANGES);

        comp.onRefresh();
        fixture.componentRef.setInput('disableActions', true);
        onClose.next(true);

        expect(executeRefreshStub).not.toHaveBeenCalled();
        expect(pullStub).not.toHaveBeenCalled();
        expect(comp.editorState()).toBe(EditorState.UNSAVED_CHANGES);
    });

    it('should open refresh confirmation modal and execute refresh on confirmation', () => {
        const onClose = new Subject<boolean | undefined>();
        const openStub = vi.spyOn(dialogService, 'open').mockReturnValue({ onClose, close: vi.fn() } as any);
        const executeRefreshStub = vi.spyOn(comp, 'executeRefresh').mockReturnValue(of(true));
        comp.editorState.set(EditorState.UNSAVED_CHANGES);

        comp.onRefresh();
        onClose.next(true);

        expect(openStub).toHaveBeenCalled();
        expect(executeRefreshStub).toHaveBeenCalledOnce();
    });

    it('should not execute refresh if the refresh confirmation modal is dismissed', () => {
        const onClose = new Subject<boolean | undefined>();
        vi.spyOn(dialogService, 'open').mockReturnValue({ onClose, close: vi.fn() } as any);
        const executeRefreshStub = vi.spyOn(comp, 'executeRefresh').mockReturnValue(of(false));
        comp.editorState.set(EditorState.UNSAVED_CHANGES);

        comp.onRefresh();
        onClose.next(undefined);

        expect(executeRefreshStub).not.toHaveBeenCalled();
    });

    it('should execute refresh directly when editor is clean', () => {
        const openStub = vi.spyOn(dialogService, 'open');
        const executeRefreshStub = vi.spyOn(comp, 'executeRefresh').mockReturnValue(of(true));
        comp.editorState.set(EditorState.CLEAN);

        comp.onRefresh();

        expect(openStub).not.toHaveBeenCalled();
        expect(executeRefreshStub).toHaveBeenCalledOnce();
    });

    it('should execute refresh and set clean state on successful pull', () => {
        const pullObservable = new Subject<void>();
        const refreshFilesEmitStub = vi.spyOn(comp.onRefreshFiles, 'emit');
        const refreshResult = vi.fn();
        pullStub.mockReturnValue(pullObservable);

        comp.executeRefresh().subscribe(refreshResult);
        expect(comp.editorState()).toEqual(EditorState.REFRESHING);

        pullObservable.next();

        expect(refreshFilesEmitStub).toHaveBeenCalledOnce();
        expect(comp.editorState()).toEqual(EditorState.CLEAN);
        expect(refreshResult).toHaveBeenCalledExactlyOnceWith(true);
    });

    it('should emit internet-disconnected refresh error on pull failure', () => {
        const pullObservable = new Subject<void>();
        const onErrorStub = vi.spyOn(comp.onError, 'emit');
        pullStub.mockReturnValue(pullObservable);

        comp.executeRefresh().subscribe();
        pullObservable.error(new ConnectionError());

        expect(comp.editorState()).toEqual(EditorState.UNSAVED_CHANGES);
        expect(onErrorStub).toHaveBeenCalledWith('refreshFailedInternetDisconnected');
    });

    it('should emit generic refresh error on pull failure', () => {
        const pullObservable = new Subject<void>();
        const onErrorStub = vi.spyOn(comp.onError, 'emit');
        const refreshResult = vi.fn();
        pullStub.mockReturnValue(pullObservable);

        comp.executeRefresh().subscribe(refreshResult);
        pullObservable.error(new Error('something'));

        expect(comp.editorState()).toEqual(EditorState.UNSAVED_CHANGES);
        expect(onErrorStub).toHaveBeenCalledWith('refreshFailed');
        expect(refreshResult).toHaveBeenCalledExactlyOnceWith(false);
    });

    it('should reset repository and refresh after modal confirmation', () => {
        const onClose = new Subject<boolean | undefined>();
        const resetObservable = new Subject<void>();
        const openStub = vi.spyOn(dialogService, 'open').mockReturnValue({ onClose, close: vi.fn() } as any);
        const executeRefreshStub = vi.spyOn(comp, 'executeRefresh').mockReturnValue(of(true));
        const notifyConflictStateStub = vi.spyOn(conflictStateService, 'notifyConflictState');
        resetRepositoryStub.mockReturnValue(resetObservable);

        comp.resetRepository();
        onClose.next(true);
        resetObservable.next();

        expect(openStub).toHaveBeenCalled();
        expect(resetRepositoryStub).toHaveBeenCalledOnce();
        expect(notifyConflictStateStub).toHaveBeenCalledWith(GitConflictState.OK);
        expect(executeRefreshStub).toHaveBeenCalledOnce();
    });

    it('should send only one reset request while a reset is in flight', () => {
        const onClose = new Subject<boolean | undefined>();
        const resetObservable = new Subject<void>();
        const openStub = vi.spyOn(dialogService, 'open').mockReturnValue({ onClose, close: vi.fn() } as any);
        vi.spyOn(comp, 'executeRefresh').mockReturnValue(of(true));
        resetRepositoryStub.mockReturnValue(resetObservable);

        comp.resetRepository();
        // e.g. a double click on the submit button of the dialog
        onClose.next(true);
        onClose.next(true);

        expect(resetRepositoryStub).toHaveBeenCalledOnce();
        expect(comp.isResolvingConflict()).toBe(true);

        // opening the dialog again is ignored while the reset runs
        comp.resetRepository();
        expect(openStub).toHaveBeenCalledOnce();

        resetObservable.error(new Error('reset failed'));
        expect(comp.isResolvingConflict()).toBe(false);

        const onCloseAfterError = new Subject<boolean | undefined>();
        openStub.mockReturnValue({ onClose: onCloseAfterError, close: vi.fn() } as any);
        resetRepositoryStub.mockReturnValue(of(undefined));
        comp.resetRepository();
        onCloseAfterError.next(true);
        expect(resetRepositoryStub).toHaveBeenCalledTimes(2);
    });

    it('should not reset repository when the modal is dismissed', () => {
        const onClose = new Subject<boolean | undefined>();
        vi.spyOn(dialogService, 'open').mockReturnValue({ onClose, close: vi.fn() } as any);

        comp.resetRepository();
        onClose.next(undefined);

        expect(resetRepositoryStub).not.toHaveBeenCalled();
    });

    it('should emit reset error when repository reset fails', () => {
        const onClose = new Subject<boolean | undefined>();
        const resetObservable = new Subject<void>();
        const onErrorStub = vi.spyOn(comp.onError, 'emit');
        vi.spyOn(dialogService, 'open').mockReturnValue({ onClose, close: vi.fn() } as any);
        resetRepositoryStub.mockReturnValue(resetObservable);

        comp.resetRepository();
        onClose.next(true);
        resetObservable.error(new Error('reset failed'));

        expect(onErrorStub).toHaveBeenCalledWith('resetFailed');
    });

    // Guard: when editorState transitions SAVING -> CLEAN while commitState is COMMITTING, the deferred
    // cascade finalizes the commit. The commitState guard is re-evaluated INSIDE the setTimeout, so a
    // concurrent move out of COMMITTING is respected and commitState is NOT clobbered.
    it('should re-read commitState inside the deferred cascade so a concurrent move out of COMMITTING is respected', async () => {
        comp.commitState.set(CommitState.COMMITTING);
        comp.editorState.set(EditorState.SAVING);
        fixture.detectChanges();

        // editorState transitions SAVING -> CLEAN (e.g. saveChangedFiles completed). This schedules a
        // setTimeout that will finalize the commit. Before the macrotask fires, the parent moves
        // commitState to UNDEFINED (e.g. file-browser raised a CHECKOUT_CONFLICT / reset).
        comp.editorState.set(EditorState.CLEAN);
        fixture.detectChanges();
        comp.commitState.set(CommitState.UNDEFINED);
        fixture.detectChanges();

        await new Promise((resolve) => setTimeout(resolve, 0));

        // The deferred branch must guard on the CURRENT commitState, not the value at scheduling time.
        // Therefore commitState stays UNDEFINED — NOT clobbered to CLEAN.
        expect(comp.commitState()).toEqual(CommitState.UNDEFINED);
    });
});
