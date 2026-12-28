import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { CodeEditorContainerComponent, CollapsableCodeEditorElement } from 'app/programming/manage/code-editor/container/code-editor-container.component';
import {
    CommitState,
    CreateFileChange,
    DeleteFileChange,
    EditorState,
    FileBadgeType,
    FileType,
    PROBLEM_STATEMENT_IDENTIFIER,
    RenameFileChange,
    RepositoryType,
} from 'app/programming/shared/code-editor/model/code-editor.model';
import { AlertService } from 'app/foundation/service/alert.service';
import { TranslateService } from '@ngx-translate/core';
import { MockTranslateService } from 'test/helpers/mocks/service/mock-translate.service';
import { Feedback } from 'app/assessment/shared/entities/feedback.model';
import { ConnectionError } from 'app/programming/shared/code-editor/services/code-editor-repository.service';
import { CodeEditorFileService } from 'app/programming/shared/code-editor/services/code-editor-file.service';
import { Participation } from 'app/exercise/shared/entities/participation/participation.model';
import { Submission } from 'app/exercise/shared/entities/submission/submission.model';
import { AssessmentType } from 'app/assessment/shared/entities/assessment-type.model';
import { Result } from 'app/exercise/shared/entities/result/result.model';
import { editor } from 'monaco-editor';
import { ExerciseReviewCommentService } from 'app/exercise/review/exercise-review-comment.service';
import { CommentThreadLocationType } from 'app/exercise/shared/entities/review/comment-thread.model';
import { WritableSignal, computed, signal } from '@angular/core';
import { Subject } from 'rxjs';
import { ExerciseEditorSyncEventType, FileCreatedEvent, FileDeletedEvent, FileRenamedEvent } from 'app/exercise/synchronization/services/exercise-editor-sync.service';
import { CodeEditorFileSyncService } from 'app/exercise/synchronization/services/code-editor-file-sync.service';

class MockFileService {
    updateFileReferences = vi.fn((refs) => refs);
    updateFileReference = vi.fn((file) => file);
}

const fileTreeChange$ = new Subject<FileCreatedEvent | FileDeletedEvent | FileRenamedEvent>();

describe('CodeEditorContainerComponent', () => {
    let component: CodeEditorContainerComponent;
    let fixture: ComponentFixture<CodeEditorContainerComponent>;
    let alertService: AlertService;
    let fileService: MockFileService;
    let reviewCommentService: { threads: WritableSignal<any[]> };
    let monacoEditorStub: any;
    let gridStub: any;
    let fileBrowserStub: any;

    beforeEach(async () => {
        reviewCommentService = {
            threads: signal([]),
        };
        await TestBed.configureTestingModule({
            imports: [CodeEditorContainerComponent],
            providers: [
                { provide: TranslateService, useClass: MockTranslateService },
                { provide: AlertService, useValue: { error: vi.fn() } as any },
                { provide: CodeEditorFileService, useClass: MockFileService },
                { provide: ExerciseReviewCommentService, useValue: reviewCommentService },
            ],
        })
            .overrideComponent(CodeEditorContainerComponent, {
                set: { template: '' },
            })
            .compileComponents();

        fixture = TestBed.createComponent(CodeEditorContainerComponent);
        component = fixture.componentInstance;
        alertService = TestBed.inject(AlertService);
        fileService = TestBed.inject(CodeEditorFileService) as unknown as MockFileService;

        fixture.componentRef.setInput('participation', {} as Participation);

        // grid, fileBrowser and monacoEditor are now viewChild() signals; in the template-less
        // spec they never resolve, so we stub them by reassigning the signal with a callable.
        monacoEditorStub = {
            flushInlineFeedback: vi.fn(),
            onFileChange: vi.fn(),
            storeAnnotations: vi.fn(),
            getText: vi.fn().mockReturnValue('content'),
            getNumberOfLines: vi.fn().mockReturnValue(3),
            highlightLines: vi.fn(),
            editor: vi.fn().mockReturnValue({ revealLine: vi.fn() }),
        };
        gridStub = { toggleCollapse: vi.fn(), expandBottomPanel: vi.fn(), buildOutputIsCollapsed: vi.fn().mockReturnValue(false) };
        (component as any).monacoEditor = () => monacoEditorStub;
        (component as any).grid = () => gridStub;
    });

    afterEach(() => vi.clearAllMocks());

    it('should switch files freely and pass a flush on to the inline feedback', () => {
        fixture.componentRef.setInput('isTutorAssessment', true);
        fixture.detectChanges();
        component.selectedFile = 'Current.java';

        component.selectedFile = 'Next.java';
        monacoEditorStub.flushInlineFeedback.mockReturnValueOnce(true);

        expect(component.flushInlineFeedback()).toBe(true);
        expect(component.selectedFile).toBe('Next.java');
        expect(alertService.error).not.toHaveBeenCalled();
        expect(monacoEditorStub.flushInlineFeedback).toHaveBeenCalledOnce();
        expect(component.flushInlineFeedback()).toBe(false);
    });

    it('should initialize defaults', () => {
        expect(component.editorState).toBe(EditorState.CLEAN);
        expect(component.commitState).toBe(CommitState.UNDEFINED);
        expect(component.unsavedFiles).toEqual({});
        expect(component.isProblemStatementVisible()).toBe(true);
    });

    it('updates a cached cleanliness guard after loading, edits, saves and refreshes', () => {
        const clean = computed(() => component.canDeactivate() && component.hasCleanRepositoryState());
        expect(clean()).toBe(false);
        component.commitState = CommitState.CLEAN;
        expect(clean()).toBe(true);
        component.onFileContentChange({ fileName: 'App.java', text: 'unsaved' });
        expect(clean()).toBe(false);
        component.commitState = CommitState.CLEAN;
        expect(clean()).toBe(false);
        component.unsavedFiles = {};
        expect(clean()).toBe(true);
        component.commitState = CommitState.UNCOMMITTED_CHANGES;
        expect(clean()).toBe(false);
        component.onRefreshFiles();
        expect(clean()).toBe(true);
        component.initializeProperties();
        expect(clean()).toBe(false);
    });

    it('should update file badges from all referenced feedback, not only Athena suggestions', () => {
        fixture.componentRef.setInput('referencedFeedback', [
            { text: 'FeedbackSuggestion:accepted:1', reference: 'file:src/main/App.java_line:3' } as Feedback,
            { text: 'FeedbackSuggestion:accepted:2', reference: 'file:src/main/App.java_line:10' } as Feedback,
            { text: 'FeedbackSuggestion:accepted:3', reference: 'file:src/Other.java_line:5' } as Feedback,
            // Regular (non-suggestion) feedback must also be counted: the badge's own tooltip is "Number of
            // feedback in this file/folder", not suggestion-specific.
            { text: 'Regular manual feedback', reference: 'file:src/Other.java_line:9' } as Feedback,
        ]);
        fixture.detectChanges();

        expect(Object.keys(component.fileBadges())).toEqual(expect.arrayContaining(['src/main/App.java', 'src/Other.java']));
        expect(component.fileBadges()['src/main/App.java'][0].type).toBe(FileBadgeType.FEEDBACK_SUGGESTION);
        expect(component.fileBadges()['src/main/App.java'][0].count).toBe(2);
        expect(component.fileBadges()['src/Other.java'][0].count).toBe(2);
    });

    it('should show official and newest Athena feedback and count both in file badges when opening a submission', () => {
        const officialFeedback = { id: 1, reference: 'file:src/main/App.java_line:3' } as Feedback;
        const athenaFeedback = { id: 2, reference: 'file:src/main/App.java_line:10' } as Feedback;
        fixture.componentRef.setInput('participation', {
            submissions: [
                {
                    results: [
                        {
                            assessmentType: AssessmentType.AUTOMATIC,
                            feedbacks: [officialFeedback],
                        },
                        { id: 2, assessmentType: AssessmentType.AUTOMATIC_ATHENA, feedbacks: [{ id: 3, reference: 'file:src/Old.java_line:5' }] },
                        { id: 4, assessmentType: AssessmentType.AUTOMATIC_ATHENA, feedbacks: [athenaFeedback] },
                        { id: 3, assessmentType: AssessmentType.AUTOMATIC_ATHENA, feedbacks: [{ id: 4, reference: 'file:src/Old.java_line:8' }] },
                    ],
                },
            ],
        } as Participation);
        fixture.detectChanges();

        expect(component.feedbackForSubmission()).toEqual([officialFeedback, athenaFeedback]);
        expect(component.fileBadges()['src/main/App.java'][0].count).toBe(2);
        expect(component.fileBadges()['src/Old.java']).toBeUndefined();
    });

    it('should count only active review thread badges per file (one badge count per thread)', () => {
        reviewCommentService.threads.set([
            {
                id: 1,
                exerciseId: 10,
                targetType: CommentThreadLocationType.TEMPLATE_REPO,
                filePath: 'src/main/App.java',
                initialLineNumber: 2,
                outdated: false,
                resolved: false,
                comments: [{ id: 11 }, { id: 12 }],
            },
            {
                id: 2,
                exerciseId: 10,
                targetType: CommentThreadLocationType.TEMPLATE_REPO,
                filePath: 'src/main/App.java',
                initialLineNumber: 8,
                outdated: false,
                resolved: false,
                comments: [{ id: 13 }],
            },
            {
                id: 22,
                exerciseId: 10,
                targetType: CommentThreadLocationType.TEMPLATE_REPO,
                filePath: 'src/main/App.java',
                initialLineNumber: 9,
                outdated: false,
                resolved: true,
                comments: [{ id: 130 }],
            },
            {
                id: 23,
                exerciseId: 10,
                targetType: CommentThreadLocationType.TEMPLATE_REPO,
                filePath: 'src/main/App.java',
                initialLineNumber: 10,
                outdated: true,
                resolved: false,
                comments: [{ id: 131 }],
            },
            {
                id: 3,
                exerciseId: 10,
                targetType: CommentThreadLocationType.SOLUTION_REPO,
                filePath: 'src/main/App.java',
                initialLineNumber: 9,
                outdated: false,
                resolved: false,
                comments: [{ id: 14 }],
            },
            {
                id: 4,
                exerciseId: 10,
                targetType: CommentThreadLocationType.TEMPLATE_REPO,
                filePath: 'src/main/Other.java',
                initialLineNumber: 10,
                outdated: false,
                resolved: false,
                comments: [{ id: 15 }],
            },
            {
                id: 5,
                exerciseId: 10,
                targetType: CommentThreadLocationType.PROBLEM_STATEMENT,
                initialLineNumber: 1,
                outdated: false,
                resolved: false,
                comments: [{ id: 16 }],
            },
        ] as any);

        fixture.componentRef.setInput('enableExerciseReviewComments', true);
        fixture.componentRef.setInput('selectedRepository', RepositoryType.TEMPLATE);
        fixture.detectChanges();

        const appBadges = component.fileBadges()['src/main/App.java'];
        const reviewThreadBadge = appBadges.find((badge) => badge.type === FileBadgeType.REVIEW_COMMENT);
        expect(reviewThreadBadge?.count).toBe(2);

        const otherBadges = component.fileBadges()['src/main/Other.java'];
        expect(otherBadges.find((badge) => badge.type === FileBadgeType.REVIEW_COMMENT)?.count).toBe(1);

        const problemStatementBadges = component.fileBadges()[PROBLEM_STATEMENT_IDENTIFIER];
        expect(problemStatementBadges.find((badge) => badge.type === FileBadgeType.REVIEW_COMMENT)?.count).toBe(1);
    });

    it('should filter auxiliary review thread badges by selected auxiliary repository', () => {
        reviewCommentService.threads.set([
            {
                id: 1,
                exerciseId: 10,
                targetType: CommentThreadLocationType.AUXILIARY_REPO,
                auxiliaryRepositoryId: 20,
                filePath: 'src/main/Aux.java',
                initialLineNumber: 2,
                outdated: false,
                resolved: false,
                comments: [{ id: 11 }],
            },
            {
                id: 2,
                exerciseId: 10,
                targetType: CommentThreadLocationType.AUXILIARY_REPO,
                auxiliaryRepositoryId: 30,
                filePath: 'src/main/Aux.java',
                initialLineNumber: 8,
                outdated: false,
                resolved: false,
                comments: [{ id: 12 }],
            },
        ] as any);

        fixture.componentRef.setInput('enableExerciseReviewComments', true);
        fixture.componentRef.setInput('selectedRepository', RepositoryType.AUXILIARY);
        fixture.componentRef.setInput('selectedAuxiliaryRepositoryId', 20);
        fixture.detectChanges();

        const badges = component.fileBadges()['src/main/Aux.java'];
        expect(badges.find((badge) => badge.type === FileBadgeType.REVIEW_COMMENT)?.count).toBe(1);
    });

    it('should reactively update review thread badges when threads signal changes after initial render', () => {
        fixture.componentRef.setInput('enableExerciseReviewComments', true);
        fixture.componentRef.setInput('selectedRepository', RepositoryType.TEMPLATE);
        fixture.detectChanges();

        expect(component.fileBadges()['src/main/App.java']).toBeUndefined();

        reviewCommentService.threads.set([
            {
                id: 1,
                exerciseId: 10,
                targetType: CommentThreadLocationType.TEMPLATE_REPO,
                filePath: 'src/main/App.java',
                initialLineNumber: 2,
                outdated: false,
                resolved: false,
                comments: [{ id: 11 }],
            },
        ] as any);
        fixture.detectChanges();

        let badges = component.fileBadges()['src/main/App.java'];
        expect(badges.find((badge) => badge.type === FileBadgeType.REVIEW_COMMENT)?.count).toBe(1);

        reviewCommentService.threads.set([]);
        fixture.detectChanges();

        badges = component.fileBadges()['src/main/App.java'];
        expect(badges).toBeUndefined();
    });

    it('should adjust editor and commit states based on unsaved files', () => {
        component.unsavedFiles = { 'src/File.java': 'content' };

        expect(component.editorState).toBe(EditorState.UNSAVED_CHANGES);
        expect(component.commitState).toBe(CommitState.UNCOMMITTED_CHANGES);

        component.editorState = EditorState.SAVING;
        component.unsavedFiles = {};
        expect(component.editorState).toBe(EditorState.CLEAN);
        expect(component.commitState).toBe(CommitState.UNCOMMITTED_CHANGES);

        component.editorState = EditorState.UNSAVED_CHANGES;
        component.unsavedFiles = {};
        expect(component.editorState).toBe(EditorState.CLEAN);
    });

    it('should handle new file creation', () => {
        const onFileChanged = vi.fn();
        component.onFileChanged.subscribe(onFileChanged);

        component.onFileChange([[], new CreateFileChange(FileType.FILE, 'src/main/App.java'), false]);

        expect(component.selectedFile).toBe('src/main/App.java');
        expect(component.commitState).toBe(CommitState.UNCOMMITTED_CHANGES);
        expect(onFileChanged).toHaveBeenCalled();
        expect(monacoEditorStub.onFileChange).toHaveBeenCalled();
    });

    it('should update references on rename and mark unsaved state', () => {
        component.unsavedFiles = { 'old/File.java': 'x' };
        component.selectedFile = 'old/File.java';
        const onFileChanged = vi.fn();
        component.onFileChanged.subscribe(onFileChanged);
        fileService.updateFileReferences.mockReturnValue({ 'new/File.java': 'x' });
        fileService.updateFileReference.mockReturnValue('new/File.java');

        component.onFileChange([[], new RenameFileChange(FileType.FILE, 'old/File.java', 'new/File.java'), false]);

        expect(fileService.updateFileReferences).toHaveBeenCalled();
        expect(component.unsavedFiles).toEqual({ 'new/File.java': 'x' });
        expect(component.selectedFile).toBe('new/File.java');
        expect(component.commitState).toBe(CommitState.UNCOMMITTED_CHANGES);
        expect(onFileChanged).toHaveBeenCalled();
    });

    it('should reset editor state when deletions clear unsaved files', () => {
        component.editorState = EditorState.UNSAVED_CHANGES;
        component.unsavedFiles = { 'old/File.java': 'x' };
        fileService.updateFileReferences.mockReturnValue({});

        component.onFileChange([[], new DeleteFileChange(FileType.FILE, 'old/File.java'), false]);

        expect(component.unsavedFiles).toEqual({});
        expect(component.editorState).toBe(EditorState.CLEAN);
    });

    it('should update unsaved files and notify on content change', () => {
        const onFileChanged = vi.fn();
        component.onFileChanged.subscribe(onFileChanged);

        component.onFileContentChange({ fileName: 'src/main/App.java', text: 'new content' });

        expect(component.unsavedFiles['src/main/App.java']).toBe('new content');
        expect(onFileChanged).toHaveBeenCalled();
    });

    it('should not mark file unsaved while initial file sync is pending', () => {
        const onFileChanged = vi.fn();
        component.onFileChanged.subscribe(onFileChanged);
        fixture.componentRef.setInput('fileSyncService', {
            fileTreeChange$: fileTreeChange$.asObservable(),
            isInitialized: vi.fn(() => true),
            isFileOpen: vi.fn(() => true),
            isFileAwaitingInitialSync: vi.fn(() => true),
        } as any);
        fixture.detectChanges();

        component.onFileContentChange({ fileName: 'src/main/App.java', text: 'synced content' });

        expect(component.unsavedFiles['src/main/App.java']).toBeUndefined();
        expect(onFileChanged).not.toHaveBeenCalled();
    });

    it('should mark file unsaved after initial file sync finished', () => {
        const onFileChanged = vi.fn();
        component.onFileChanged.subscribe(onFileChanged);
        fixture.componentRef.setInput('fileSyncService', {
            fileTreeChange$: fileTreeChange$.asObservable(),
            isInitialized: vi.fn(() => true),
            isFileOpen: vi.fn(() => true),
            isFileAwaitingInitialSync: vi.fn(() => false),
        } as any);
        fixture.detectChanges();

        component.onFileContentChange({ fileName: 'src/main/App.java', text: 'changed after sync' });

        expect(component.unsavedFiles['src/main/App.java']).toBe('changed after sync');
        expect(onFileChanged).toHaveBeenCalled();
    });

    it('should clear unsaved files after refresh', () => {
        const commitStateChanged = vi.fn();
        component.onCommitStateChange.subscribe(commitStateChanged);
        component.unsavedFiles = { 'src/main/App.java': 'x' };

        component.onRefreshFiles();

        expect(component.unsavedFiles).toEqual({});
        expect(component.commitState).toBe(CommitState.CLEAN);
        expect(commitStateChanged).toHaveBeenCalledWith(CommitState.CLEAN);
    });

    it('should keep only files with errors after saving and show alert', () => {
        component.unsavedFiles = { 'a.java': 'x', 'b.java': 'y' };

        component.onSavedFiles({ 'a.java': undefined, 'b.java': 'error' });

        expect(component.unsavedFiles).toEqual({ 'b.java': 'y' });
        expect(alertService.error).toHaveBeenCalledWith('artemisApp.editor.errors.saveFailed', { connectionIssue: '' });
        expect(monacoEditorStub.storeAnnotations).toHaveBeenCalledWith(['a.java']);
    });

    it('should keep the oversized edit and name the rejected file after a partial save', () => {
        const content = 'line\n'.repeat(5000);
        component.unsavedFiles = { 'Main.java': 'edited', 'New.java': content };
        component.editorState = EditorState.SAVING;

        component.onSavedFiles({ 'Main.java': undefined, 'New.java': 'onlineEditorFileLineLimitExceeded' });

        expect(component.unsavedFiles).toEqual({ 'New.java': content });
        expect(component.editorState).toBe(EditorState.UNSAVED_CHANGES);
        expect(alertService.error).toHaveBeenCalledExactlyOnceWith('error.onlineEditorFileLineLimitExceeded', { fileName: 'New.java', maxLines: 5000 });
        expect(monacoEditorStub.storeAnnotations).toHaveBeenCalledWith(['Main.java']);
    });

    it('should set commit state to clean and emit events after inline-fix commit when no unsaved files remain', () => {
        component.unsavedFiles = {};
        component.commitState = CommitState.UNCOMMITTED_CHANGES;
        const commitStateSpy = vi.fn();
        const commitSpy = vi.fn();
        component.onCommitStateChange.subscribe(commitStateSpy);
        component.onCommit.subscribe(commitSpy);

        component.onInlineFixCommitted();

        expect(component.commitState).toBe(CommitState.CLEAN);
        expect(commitStateSpy).toHaveBeenCalledWith(CommitState.CLEAN);
        expect(commitSpy).toHaveBeenCalled();
    });

    it('should keep uncommitted state after inline-fix commit when new unsaved files exist', () => {
        component.unsavedFiles = { 'src/main/App.java': 'local changes' };
        component.commitState = CommitState.UNCOMMITTED_CHANGES;
        const commitStateSpy = vi.fn();
        component.onCommitStateChange.subscribe(commitStateSpy);

        component.onInlineFixCommitted();

        expect(component.commitState).toBe(CommitState.UNCOMMITTED_CHANGES);
        expect(commitStateSpy).toHaveBeenCalledWith(CommitState.UNCOMMITTED_CHANGES);
    });

    it('should forward annotations and compute error files', () => {
        component.onAnnotations([{ fileName: 'A.java', type: 'warning' } as any, { fileName: 'B.java', type: 'error' } as any, { fileName: 'B.java', type: 'error' } as any]);

        expect(component.errorFiles()).toEqual(['B.java']);
        expect(component.annotations()).toHaveLength(3);
    });

    it('should propagate error messages and include connection details', () => {
        const translate = TestBed.inject(TranslateService);
        const instantSpy = vi.spyOn(translate, 'instant');

        component.onError(`test${ConnectionError.message}`);

        expect(instantSpy).toHaveBeenCalledWith(`artemisApp.editor.errors.${ConnectionError.message}`);
        expect(alertService.error).toHaveBeenCalledWith('artemisApp.editor.errors.test', {
            connectionIssue: `artemisApp.editor.errors.${ConnectionError.message}`,
        });
    });

    it('should delegate monaco helpers', () => {
        expect(component.getText()).toBe('content');
        expect(component.getNumberOfLines()).toBe(3);

        component.highlightLines(1, 3);
        expect(monacoEditorStub.highlightLines).toHaveBeenCalledWith(1, 3);
    });

    it('should toggle collapsable elements', () => {
        const event = { type: 'click' } as any;

        component.onToggleCollapse(event, CollapsableCodeEditorElement.BuildOutput);

        expect(gridStub.toggleCollapse).toHaveBeenCalledWith(event, CollapsableCodeEditorElement.BuildOutput);
    });

    it('should expose feedbacks for submission when inline feedback is enabled', () => {
        const feedback = { id: 1 } as Feedback;
        fixture.componentRef.setInput('participation', {
            submissions: [{ results: [{ feedbacks: [feedback] } as Result] } as Submission],
        } as Participation);

        expect(component.feedbackForSubmission()).toEqual([feedback]);

        fixture.componentRef.setInput('showInlineFeedback', false);
        fixture.detectChanges();
        expect(component.feedbackForSubmission()).toEqual([]);
    });

    it('should guard deactivation when unsaved files exist', () => {
        const event = { preventDefault: vi.fn() } as any;

        component.unsavedFiles = { 'src/main/App.java': 'x' };
        expect(component.canDeactivate()).toBe(false);
        expect(component.unloadNotification(event)).toBe('pendingChanges');
        expect(event.preventDefault).toHaveBeenCalled();

        component.unsavedFiles = {};
        event.preventDefault.mockClear();
        expect(component.unloadNotification(event)).toBe(true);
        expect(event.preventDefault).not.toHaveBeenCalled();
    });

    it('should bypass the unload warning once after an explicit discard confirmation', () => {
        const event = { preventDefault: vi.fn() } as any;
        component.unsavedFiles = { 'src/main/App.java': 'x' };

        component.allowNextUnloadWithoutConfirmation();

        expect(component.unloadNotification(event)).toBe(true);
        expect(event.preventDefault).not.toHaveBeenCalled();
        expect(component.unloadNotification(event)).toBe('pendingChanges');
        expect(event.preventDefault).toHaveBeenCalledOnce();
    });

    it.each(Object.values(CommitState))('should report whether %s is a verified clean repository state', (commitState) => {
        component.commitState = commitState;
        expect(component.hasCleanRepositoryState()).toBe(commitState === CommitState.CLEAN);
    });

    it('jumpToLine should call monaco revealLine with Immediate scroll type', () => {
        const ed = monacoEditorStub.editor();
        const revealSpy = vi.spyOn(ed, 'revealLine');

        component.jumpToLine(12);

        expect(revealSpy).toHaveBeenCalledWith(12, editor.ScrollType.Immediate);
    });

    it('fileLoad should emit onFileLoad', () => {
        const spy = vi.fn();
        component.onFileLoad.subscribe(spy);

        component.fileLoad('src/main/App.java');

        expect(spy).toHaveBeenCalledWith('src/main/App.java');
    });

    describe('remote file tree sync events', () => {
        let mockSyncService: Partial<CodeEditorFileSyncService>;

        beforeEach(() => {
            mockSyncService = { fileTreeChange$: fileTreeChange$.asObservable() } as any;
        });

        /**
         * Helper: sets the fileSyncService input, runs detectChanges (which triggers the effect
         * and leaves the fileBrowser viewChild unresolved because the template is ''), then
         * re-assigns the fileBrowser signal stub so the subscription handler can delegate to it.
         */
        function activateSyncService(syncService: Partial<CodeEditorFileSyncService>) {
            fixture.componentRef.setInput('fileSyncService', syncService);
            fixture.detectChanges();
            // viewChild() is unresolved in template-less tests; re-assign the signal after detectChanges
            fileBrowserStub = { handleFileChange: vi.fn() };
            (component as any).fileBrowser = () => fileBrowserStub;
        }

        it('should subscribe to fileTreeChange$ when fileSyncService is set', () => {
            activateSyncService(mockSyncService);

            fileTreeChange$.next({
                eventType: ExerciseEditorSyncEventType.FILE_CREATED,
                target: 0 as any,
                filePath: 'src/New.java',
                fileType: 'FILE',
                timestamp: 1,
            });

            expect(fileBrowserStub.handleFileChange).toHaveBeenCalledWith(new CreateFileChange(FileType.FILE, 'src/New.java'), true);
        });

        it('should handle remote FILE_DELETED by delegating to fileBrowser', () => {
            activateSyncService(mockSyncService);

            fileTreeChange$.next({
                eventType: ExerciseEditorSyncEventType.FILE_DELETED,
                target: 0 as any,
                filePath: 'src/Old.java',
                fileType: 'FILE',
                timestamp: 1,
            });

            expect(fileBrowserStub.handleFileChange).toHaveBeenCalledWith(new DeleteFileChange(FileType.FILE, 'src/Old.java'), true);
        });

        it('should handle remote FILE_RENAMED by delegating to fileBrowser', () => {
            activateSyncService(mockSyncService);

            fileTreeChange$.next({
                eventType: ExerciseEditorSyncEventType.FILE_RENAMED,
                target: 0 as any,
                oldPath: 'src/Old.java',
                newPath: 'src/New.java',
                fileType: 'FILE',
                timestamp: 1,
            });

            expect(fileBrowserStub.handleFileChange).toHaveBeenCalledWith(new RenameFileChange(FileType.FILE, 'src/Old.java', 'src/New.java'), true);
        });

        it('should map FOLDER fileType correctly', () => {
            activateSyncService(mockSyncService);

            fileTreeChange$.next({
                eventType: ExerciseEditorSyncEventType.FILE_CREATED,
                target: 0 as any,
                filePath: 'src/newpkg',
                fileType: 'FOLDER',
                timestamp: 1,
            });

            expect(fileBrowserStub.handleFileChange).toHaveBeenCalledWith(new CreateFileChange(FileType.FOLDER, 'src/newpkg'), true);
        });

        it('should unsubscribe from previous sync service when a new one is set', () => {
            activateSyncService(mockSyncService);

            const newFileTreeChange$ = new Subject<FileCreatedEvent | FileDeletedEvent | FileRenamedEvent>();
            const newMockSyncService = { fileTreeChange$: newFileTreeChange$.asObservable() } as any;
            activateSyncService(newMockSyncService);

            // Old stream should no longer trigger handler
            fileTreeChange$.next({
                eventType: ExerciseEditorSyncEventType.FILE_CREATED,
                target: 0 as any,
                filePath: 'old-stream.java',
                fileType: 'FILE',
                timestamp: 1,
            });
            expect(fileBrowserStub.handleFileChange).not.toHaveBeenCalled();

            // New stream should work
            newFileTreeChange$.next({
                eventType: ExerciseEditorSyncEventType.FILE_CREATED,
                target: 0 as any,
                filePath: 'new-stream.java',
                fileType: 'FILE',
                timestamp: 1,
            });
            expect(fileBrowserStub.handleFileChange).toHaveBeenCalledWith(new CreateFileChange(FileType.FILE, 'new-stream.java'), true);
        });
    });

    describe('remote file-create does not hijack local selection', () => {
        function activateSyncService(syncService: Partial<CodeEditorFileSyncService>) {
            fixture.componentRef.setInput('fileSyncService', syncService);
            fixture.detectChanges();
            fileBrowserStub = { handleFileChange: vi.fn() };
            (component as any).fileBrowser = () => fileBrowserStub;
        }

        it('remote FILE_CREATED does not change selectedFile', () => {
            activateSyncService({ fileTreeChange$: fileTreeChange$.asObservable() } as any);
            component.selectedFile = 'existing.java';

            component.onFileChange([[], new CreateFileChange(FileType.FILE, 'src/Remote.java'), true]);

            expect(component.selectedFile).toBe('existing.java');
        });

        it('remote FILE_CREATED still sets commitState to UNCOMMITTED_CHANGES', () => {
            activateSyncService({ fileTreeChange$: fileTreeChange$.asObservable() } as any);
            component.commitState = CommitState.CLEAN;

            component.onFileChange([[], new CreateFileChange(FileType.FILE, 'src/Remote.java'), true]);

            expect(component.commitState).toBe(CommitState.UNCOMMITTED_CHANGES);
        });

        it('local FILE_CREATED still selects the new file', () => {
            activateSyncService({ fileTreeChange$: fileTreeChange$.asObservable() } as any);
            component.selectedFile = 'existing.java';

            component.onFileChange([[], new CreateFileChange(FileType.FILE, 'src/Local.java'), false]);

            expect(component.selectedFile).toBe('src/Local.java');
        });
    });
});
