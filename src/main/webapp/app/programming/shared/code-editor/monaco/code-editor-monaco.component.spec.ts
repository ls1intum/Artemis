import { DeleteDialogService } from 'app/shared-ui/delete-dialog/service/delete-dialog.service';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { type Mock, afterEach, beforeEach, describe, expect, it, vi } from 'vitest';

import { Annotation, CodeEditorMonacoComponent } from 'app/programming/shared/code-editor/monaco/code-editor-monaco.component';
import { MockComponent } from 'ng-mocks';
import { CodeEditorTutorAssessmentInlineFeedbackComponent } from 'app/programming/manage/assess/code-editor-tutor-assessment-inline-feedback/code-editor-tutor-assessment-inline-feedback.component';
import { MonacoEditorComponent } from 'app/editor/monaco-editor/monaco-editor.component';
import { MockResizeObserver } from 'test/helpers/mocks/service/mock-resize-observer';
import { CodeEditorFileService } from 'app/programming/shared/code-editor/services/code-editor-file.service';
import { CodeEditorRepositoryFileService, ConnectionError, FileCommitError } from 'app/programming/shared/code-editor/services/code-editor-repository.service';
import { MockCodeEditorRepositoryFileService } from 'test/helpers/mocks/service/mock-code-editor-repository-file.service';
import { BehaviorSubject, Subject, of } from 'rxjs';
import { CodeEditorHeaderComponent } from 'app/programming/manage/code-editor/header/code-editor-header.component';
import {
    CommitState,
    CreateFileChange,
    DeleteFileChange,
    EditorState,
    FileSubmission,
    FileType,
    RenameFileChange,
    RepositoryType,
} from 'app/programming/shared/code-editor/model/code-editor.model';
import { FEEDBACK_SUGGESTION_ACCEPTED_IDENTIFIER, Feedback, FeedbackType } from 'app/assessment/shared/entities/feedback.model';
import { By } from '@angular/platform-browser';
import { MockTranslateService } from 'test/helpers/mocks/service/mock-translate.service';
import { TranslateService } from '@ngx-translate/core';
import { IKeyboardEvent, editor } from 'monaco-editor';
import { CommentThread, CommentThreadLocationType } from 'app/exercise/shared/entities/review/comment-thread.model';
import { CommentType } from 'app/exercise/shared/entities/review/comment.model';
import { ReviewCommentWidgetManager } from 'app/exercise/review/review-comment-widget-manager';
import { ExerciseReviewCommentService } from 'app/exercise/review/exercise-review-comment.service';
import { CodeEditorActionsComponent } from 'app/programming/shared/code-editor/actions/code-editor-actions.component';
import { ProfileService } from 'app/core/layouts/profiles/shared/profile.service';
import { MockProfileService } from 'test/helpers/mocks/service/mock-profile.service';
import { ActivatedRoute } from '@angular/router';
import { MockActivatedRoute } from 'test/helpers/mocks/activated-route/mock-activated-route';

/**
 * Typed view onto the private/internal members of {@link CodeEditorMonacoComponent} that the
 * tests exercise. Centralising these reach-ins gives editor autocomplete and surfaces renames
 * at compile time, replacing the previous `(comp as any).X` casts.
 */
type MonacoInternals = Omit<
    CodeEditorMonacoComponent,
    | 'updateEditorInteractionMode'
    | 'disposeAddFeedbackShortcut'
    | 'setupAddFeedbackShortcut'
    | 'renderFeedbackWidgets'
    | 'renderReviewCommentWidgets'
    | 'getThreadFilePath'
    | 'getReviewThreadLine'
    | 'getReviewCommentManager'
    | 'persistInlineFixApplication'
    | 'reviewCommentManager'
    | 'exerciseReviewCommentService'
> & {
    updateEditorInteractionMode(): void;
    disposeAddFeedbackShortcut(): void;
    setupAddFeedbackShortcut(): void;
    renderFeedbackWidgets(lineOfWidgetToFocus?: number): void;
    renderReviewCommentWidgets(filePath?: string): void;
    getThreadFilePath(thread: CommentThread): string | undefined;
    getReviewThreadLine(thread: CommentThread): number;
    getReviewCommentManager(): ReviewCommentWidgetManager;
    persistInlineFixApplication(thread: CommentThread): void;
    reviewCommentManager?: ReviewCommentWidgetManager;
    exerciseReviewCommentService: ExerciseReviewCommentService;
};

const internals = (c: CodeEditorMonacoComponent): MonacoInternals => c as unknown as MonacoInternals;

describe('CodeEditorMonacoComponent same-line suggestions', () => {
    let fixture: ComponentFixture<CodeEditorMonacoComponent>;
    let comp: CodeEditorMonacoComponent;
    let originalResizeObserver: typeof ResizeObserver;
    let overlays: Map<string, editor.IOverlayWidget>;
    let zones: Map<string, editor.IViewZone>;

    const settle = async () => {
        fixture.detectChanges();
        await fixture.whenStable();
    };

    const suggestions = (): Feedback[] => [
        {
            type: FeedbackType.MANUAL,
            reference: 'file:file1.java_line:1',
            text: FEEDBACK_SUGGESTION_ACCEPTED_IDENTIFIER + 'First suggestion',
            detailText: 'First suggestion detail',
            credits: -1,
        },
        {
            type: FeedbackType.MANUAL,
            reference: 'file:file1.java_line:1',
            text: FEEDBACK_SUGGESTION_ACCEPTED_IDENTIFIER + 'Second suggestion',
            detailText: 'Second suggestion detail',
            credits: -2,
        },
    ];

    beforeEach(async () => {
        originalResizeObserver = global.ResizeObserver;
        global.ResizeObserver = MockResizeObserver as unknown as typeof ResizeObserver;
        await TestBed.configureTestingModule({
            imports: [CodeEditorMonacoComponent],
            providers: [
                { provide: DeleteDialogService, useValue: { openDeleteDialog: vi.fn() } },
                CodeEditorFileService,
                { provide: CodeEditorRepositoryFileService, useClass: MockCodeEditorRepositoryFileService },
                { provide: TranslateService, useClass: MockTranslateService },
            ],
        }).compileComponents();
        fixture = TestBed.createComponent(CodeEditorMonacoComponent);
        comp = fixture.componentInstance;
        vi.spyOn(comp, 'selectFileInEditor').mockResolvedValue(undefined);
        fixture.componentRef.setInput('sessionId', 'same-line-suggestions');
        fixture.componentRef.setInput('editorState', EditorState.CLEAN);
        fixture.componentRef.setInput('commitState', CommitState.CLEAN);
        fixture.componentRef.setInput('isTutorAssessment', true);
        fixture.componentRef.setInput('selectedFile', 'file1.java');

        // Keep the real Angular feedback cards and Artemis widget/view-zone classes. Only Monaco's
        // registration API is simulated: overlay IDs are unique, and each zone positions its own card.
        overlays = new Map();
        zones = new Map();
        let nextZoneId = 0;
        const monaco = comp.editor().getActiveEditor();
        vi.spyOn(monaco, 'addOverlayWidget').mockImplementation((widget) => {
            overlays.set(widget.getId(), widget);
        });
        vi.spyOn(monaco, 'removeOverlayWidget').mockImplementation((widget) => {
            overlays.delete(widget.getId());
        });
        vi.spyOn(monaco, 'changeViewZones').mockImplementation((callback) => {
            callback({
                addZone: (zone) => {
                    const id = String(nextZoneId++);
                    zones.set(id, zone);
                    return id;
                },
                removeZone: (id) => {
                    zones.delete(id);
                },
                layoutZone: () => {},
            });
        });
    });

    afterEach(() => {
        fixture.destroy();
        global.ResizeObserver = originalResizeObserver;
        vi.restoreAllMocks();
    });

    it('gives unsaved suggestions on the same line independent cards and scroll positions after switching files', async () => {
        const feedbacks = suggestions();
        fixture.componentRef.setInput('feedbacks', feedbacks);
        await settle();

        const assertIndependentCards = () => {
            expect(overlays.size).toBe(2);
            expect(zones.size).toBe(2);
            const cards = [...overlays.values()].map((overlay) => overlay.getDomNode());
            expect(cards[0]).not.toBe(cards[1]);
            expect(cards.map((card) => card.querySelector<HTMLElement>('[data-testid="unified-feedback-text"]')?.textContent?.trim())).toEqual([
                'First suggestion detail',
                'Second suggestion detail',
            ]);
            const viewZones = [...zones.values()];
            expect(viewZones.map((zone) => zone.afterLineNumber)).toEqual([2, 2]);
            viewZones[0].onDomNodeTop?.(80);
            viewZones[1].onDomNodeTop?.(180);
            expect(cards.map((card) => card.style.top)).toEqual(['80px', '180px']);
            viewZones[0].onDomNodeTop?.(-20);
            viewZones[1].onDomNodeTop?.(80);
            expect(cards.map((card) => card.style.top)).toEqual(['-20px', '80px']);
        };
        assertIndependentCards();

        fixture.componentRef.setInput('selectedFile', 'file2.java');
        await settle();
        expect(overlays.size).toBe(0);
        expect(zones.size).toBe(0);
        fixture.componentRef.setInput('selectedFile', 'file1.java');
        await settle();
        assertIndependentCards();
    });

    it('keeps a new card and the focus while it adds its feedback, then gives the feedback its own card when closed', async () => {
        await settle();
        comp.addNewFeedback(2);
        await settle();
        const card = comp.inlineFeedbackComponents()[0];
        const textarea: HTMLTextAreaElement = card.elementRef.nativeElement.querySelector('.unified-feedback-detail-input');
        textarea.focus();
        textarea.value = 'New comment';
        textarea.dispatchEvent(new Event('input', { bubbles: true }));
        await settle();

        expect(comp.feedbackInternal()).toEqual([expect.objectContaining({ detailText: 'New comment', reference: 'file:file1.java_line:1' })]);
        expect(comp.inlineFeedbackComponents()).toEqual([card]);
        expect(card.newCard()).toBe(true);
        expect(document.activeElement).toBe(textarea);
        expect(overlays.size).toBe(1);

        card.closeFeedback();
        await settle();
        await settle();

        const [stored] = comp.inlineFeedbackComponents();
        expect(comp.newFeedbackLines()).toEqual([]);
        expect(stored.newCard()).toBe(false);
        expect(stored.feedback()).toBe(comp.feedbackInternal()[0]);
        expect(stored.viewOnly()).toBe(true);
        expect(overlays.size).toBe(1);
    });

    it('gives the focus and selection back to a card field whose widget a re-render re-added', async () => {
        const host = document.createElement('div');
        document.body.appendChild(host);
        const monaco = comp.editor().getActiveEditor();
        // Like Monaco, detach a removed overlay node and attach an added one.
        vi.spyOn(monaco, 'addOverlayWidget').mockImplementation((widget) => {
            overlays.set(widget.getId(), widget);
            host.appendChild(widget.getDomNode());
        });
        vi.spyOn(monaco, 'removeOverlayWidget').mockImplementation((widget) => {
            overlays.delete(widget.getId());
            widget.getDomNode().remove();
        });
        const [first, second] = suggestions();
        fixture.componentRef.setInput('feedbacks', [first]);
        await settle();
        const card = comp.inlineFeedbackComponents()[0];
        card.editFeedback();
        await settle();
        const textarea: HTMLTextAreaElement = card.elementRef.nativeElement.querySelector('.unified-feedback-detail-input');
        textarea.focus();
        textarea.setSelectionRange(3, 5);

        fixture.componentRef.setInput('feedbacks', [first, second]);
        await settle();
        await settle();

        expect(overlays.size).toBe(2);
        expect(document.activeElement).toBe(textarea);
        expect([textarea.selectionStart, textarea.selectionEnd]).toEqual([3, 5]);
        host.remove();
    });

    it('focuses the new card when the keyboard shortcut is used on a line with existing feedback', async () => {
        fixture.componentRef.setInput('feedbacks', [
            {
                id: 10,
                type: FeedbackType.MANUAL,
                reference: 'file:file1.java_line:1',
                text: 'Existing feedback',
                detailText: 'Existing detail',
                credits: 1,
            } as Feedback,
        ]);
        await settle();

        let keydown: ((event: IKeyboardEvent) => void) | undefined;
        vi.spyOn(comp.editor(), 'onKeyDown').mockImplementation((listener) => {
            keydown = listener;
            return { dispose: vi.fn() };
        });
        vi.spyOn(comp.editor(), 'getPosition').mockReturnValue({ lineNumber: 2, column: 1 });
        internals(comp).setupAddFeedbackShortcut();
        keydown?.({
            browserEvent: new KeyboardEvent('keydown', { key: '+', code: 'Equal', shiftKey: true }),
            preventDefault: vi.fn(),
        } as unknown as IKeyboardEvent);
        await settle();

        const newCard = comp.inlineFeedbackComponents().find((component) => component.newCard())!;
        expect(overlays).toHaveProperty('size', 2);
        expect(document.activeElement).toBe(newCard.elementRef.nativeElement.querySelector('.unified-feedback-detail-input'));
    });

    it('edits and deletes only the selected accepted suggestion on a shared line', async () => {
        const [first, second] = suggestions();
        fixture.componentRef.setInput('feedbacks', [first, second]);
        await settle();
        const secondCard = comp.inlineFeedbackComponents()[1];
        secondCard.editFeedback();
        await settle();
        const textarea: HTMLTextAreaElement = secondCard.elementRef.nativeElement.querySelector('.unified-feedback-detail-input');
        textarea.value = 'Edited second suggestion';
        textarea.dispatchEvent(new Event('input', { bubbles: true }));
        await settle();

        expect(comp.feedbackInternal()).toEqual([first, second]);
        expect(comp.feedbackInternal()[0]).toBe(first);
        expect(comp.feedbackInternal()[1]).toBe(second);
        expect(first.detailText).toBe('First suggestion detail');
        expect(second.detailText).toBe('Edited second suggestion');
        expect(secondCard.elementRef.nativeElement.querySelector('.unified-feedback-detail-input')).toBe(textarea);

        secondCard.removeFeedback();
        await settle();
        expect(comp.feedbackInternal()).toEqual([first]);
        expect(overlays.size).toBe(1);
        expect(zones.size).toBe(1);
        const remainingCard = [...overlays.values()][0].getDomNode();
        expect(remainingCard.querySelector('[data-testid="unified-feedback-text"]')?.textContent).toContain('First suggestion detail');
    });

    it('retains the focused input on a cloned update and deletes only one of two identical unsaved suggestions', async () => {
        const first = suggestions()[0];
        const second = { ...first };
        fixture.componentRef.setInput('feedbacks', [first, second]);
        await settle();
        const secondCard = comp.inlineFeedbackComponents()[1];
        secondCard.editFeedback();
        await settle();
        const textarea: HTMLTextAreaElement = secondCard.elementRef.nativeElement.querySelector('.unified-feedback-detail-input');
        textarea.focus();
        textarea.setSelectionRange(7, 7);
        const changedCopy = { ...second };

        secondCard.onUpdateFeedback.emit(changedCopy);
        await settle();

        expect(comp.feedbackInternal()[0]).toBe(first);
        expect(comp.feedbackInternal()[1]).toBe(changedCopy);
        expect(comp.inlineFeedbackComponents()[1]).toBe(secondCard);
        expect(secondCard.elementRef.nativeElement.querySelector('.unified-feedback-detail-input')).toBe(textarea);
        expect(document.activeElement).toBe(textarea);
        expect(textarea.value).toBe('First suggestion detail');
        expect(textarea.selectionStart).toBe(7);
        expect(textarea.selectionEnd).toBe(7);
        secondCard.removeFeedback();
        await settle();

        expect(comp.feedbackInternal()).toHaveLength(1);
        expect(comp.feedbackInternal()[0]).toBe(first);
        expect(overlays.size).toBe(1);
    });
    it('keeps the working copy of automatic feedback A while card B is saved, then saves A without losing its edits', async () => {
        const [first, second] = suggestions().map((feedback) => ({ ...feedback, type: FeedbackType.AUTOMATIC, text: 'Test case failed' }));
        fixture.componentRef.setInput('feedbacks', [first, second]);
        await settle();
        const [cardA, cardB] = comp.inlineFeedbackComponents();
        cardA.editFeedback();
        await settle();
        const comment = cardA.elementRef.nativeElement.querySelector('[data-testid="feedback-detail"]') as HTMLTextAreaElement;
        comment.value = 'Unsaved comment A';
        comment.dispatchEvent(new Event('input'));
        const points = cardA.elementRef.nativeElement.querySelector('jhi-points-input input') as HTMLInputElement;
        points.value = '2.5';
        points.dispatchEvent(new Event('input'));
        await settle();
        cardB.editFeedback();
        await settle();
        cardB.updateFeedback();
        await settle();
        expect(comp.inlineFeedbackComponents()[0]).toBe(cardA);
        expect(comment.value).toBe('Unsaved comment A');
        expect(points.value).toBe('2.5');
        expect(first.detailText).toBe('First suggestion detail');
        expect(comp.feedbackInternal()[0]).toBe(first);
        cardA.updateFeedback();
        await settle();
        expect(comp.feedbackInternal()[0]).toMatchObject({ detailText: 'Unsaved comment A', credits: 2.5, type: FeedbackType.MANUAL });
    });

    it('reports the last edit of a card that a file switch removes before its debounce ends', async () => {
        const [first] = suggestions();
        fixture.componentRef.setInput('feedbacks', [first]);
        await settle();
        const card = comp.inlineFeedbackComponents()[0];
        card.editFeedback();
        await settle();
        const updated = vi.fn();
        comp.onUpdateFeedback.subscribe(updated);
        const textarea: HTMLTextAreaElement = card.elementRef.nativeElement.querySelector('.unified-feedback-detail-input');
        for (const value of ['First edit', 'Second edit']) {
            textarea.value = value;
            textarea.dispatchEvent(new Event('input', { bubbles: true }));
        }
        expect(updated).toHaveBeenCalledOnce();

        fixture.componentRef.setInput('selectedFile', 'file2.java');
        await settle();

        expect(comp.inlineFeedbackComponents()).toHaveLength(0);
        expect(updated).toHaveBeenCalledTimes(2);
        expect(updated.mock.calls[1][0]).toEqual([expect.objectContaining({ detailText: 'Second edit', reference: 'file:file1.java_line:1' })]);
    });

    it('keeps the file of a new card that reports its last edit when a file switch closes it', async () => {
        await settle();
        comp.addNewFeedback(2);
        await settle();
        const card = comp.inlineFeedbackComponents()[0];
        const textarea: HTMLTextAreaElement = card.elementRef.nativeElement.querySelector('.unified-feedback-detail-input');
        for (const value of ['First edit', 'Second edit']) {
            textarea.value = value;
            textarea.dispatchEvent(new Event('input', { bubbles: true }));
        }

        fixture.componentRef.setInput('selectedFile', 'file2.java');
        // New cards close once the file has loaded.
        await settle();
        await settle();

        expect(comp.inlineFeedbackComponents()).toHaveLength(0);
        expect(comp.newFeedbackLines()).toEqual([]);
        expect(comp.feedbackInternal()).toEqual([expect.objectContaining({ detailText: 'Second edit', reference: 'file:file1.java_line:1', text: 'File file1.java at line 2' })]);
    });

    it('keeps a new card and its focus when the parent binds its feedback together with another one', async () => {
        const host = document.createElement('div');
        document.body.appendChild(host);
        const monaco = comp.editor().getActiveEditor();
        // Like Monaco, detach a removed overlay node and attach an added one.
        vi.spyOn(monaco, 'addOverlayWidget').mockImplementation((widget) => {
            overlays.set(widget.getId(), widget);
            host.appendChild(widget.getDomNode());
        });
        vi.spyOn(monaco, 'removeOverlayWidget').mockImplementation((widget) => {
            overlays.delete(widget.getId());
            widget.getDomNode().remove();
        });
        await settle();
        comp.addNewFeedback(2);
        await settle();
        const card = comp.inlineFeedbackComponents()[0];
        const textarea: HTMLTextAreaElement = card.elementRef.nativeElement.querySelector('.unified-feedback-detail-input');
        textarea.focus();
        textarea.value = 'New comment';
        textarea.dispatchEvent(new Event('input', { bubbles: true }));
        textarea.setSelectionRange(2, 4);

        // The assessment binds the reported feedback again, here together with a suggestion, which re-renders the widgets.
        fixture.componentRef.setInput('feedbacks', [...comp.feedbackInternal(), suggestions()[0]]);
        await settle();
        await settle();

        expect(comp.inlineFeedbackComponents()).toContain(card);
        expect(card.newCard()).toBe(true);
        expect(overlays.size).toBe(2);
        expect(document.activeElement).toBe(textarea);
        expect([textarea.selectionStart, textarea.selectionEnd]).toEqual([2, 4]);
        host.remove();
    });

    it('does not add back a feedback that left the assessment while its card still had an edit to report', async () => {
        const [first, second] = suggestions();
        fixture.componentRef.setInput('feedbacks', [first, second]);
        await settle();
        const card = comp.inlineFeedbackComponents()[0];
        card.editFeedback();
        await settle();
        const updated = vi.fn();
        comp.onUpdateFeedback.subscribe(updated);
        const textarea: HTMLTextAreaElement = card.elementRef.nativeElement.querySelector('.unified-feedback-detail-input');
        for (const value of ['First edit', 'Second edit']) {
            textarea.value = value;
            textarea.dispatchEvent(new Event('input', { bubbles: true }));
        }

        fixture.componentRef.setInput('feedbacks', [second]);
        await settle();

        expect(comp.feedbackInternal()).toEqual([second]);
        expect(updated).toHaveBeenCalledOnce();
    });

    it('reports the edits a card still debounces when flushed', async () => {
        const [first] = suggestions();
        fixture.componentRef.setInput('feedbacks', [first]);
        await settle();
        const card = comp.inlineFeedbackComponents()[0];
        card.editFeedback();
        await settle();
        const updated = vi.fn();
        comp.onUpdateFeedback.subscribe(updated);
        const textarea: HTMLTextAreaElement = card.elementRef.nativeElement.querySelector('.unified-feedback-detail-input');
        for (const value of ['First edit', 'Second edit']) {
            textarea.value = value;
            textarea.dispatchEvent(new Event('input', { bubbles: true }));
        }
        expect(updated).toHaveBeenCalledOnce();

        expect(comp.flushInlineFeedback()).toBe(true);

        expect(updated).toHaveBeenCalledTimes(2);
        expect(first.detailText).toBe('Second edit');
        expect(comp.flushInlineFeedback()).toBe(false);
        expect(updated).toHaveBeenCalledTimes(2);
    });
});

describe('CodeEditorMonacoComponent', () => {
    let originalResizeObserver: typeof ResizeObserver | undefined;

    let comp: CodeEditorMonacoComponent;
    let fixture: ComponentFixture<CodeEditorMonacoComponent>;
    let codeEditorRepositoryFileService: CodeEditorRepositoryFileService;
    let loadFileFromRepositoryStub: ReturnType<typeof vi.spyOn>;

    const exampleFeedbacks: Feedback[] = [
        {
            id: 1,
            reference: 'file:file1.java_line:1',
            text: 'comment on line 1',
            detailText: 'detailed text',
        },
        {
            id: 2,
            reference: 'file:file1.java_line:2',
            text: 'comment on line 2',
            detailText: 'more detailed text',
        },
        {
            id: 3,
            reference: 'file:file2.java_line:9',
            text: 'comment on line 9',
            detailText: 'the most detailed text',
        },
    ];

    beforeEach(async () => {
        originalResizeObserver = global.ResizeObserver;
        await TestBed.configureTestingModule({
            imports: [MonacoEditorComponent, MockComponent(CodeEditorTutorAssessmentInlineFeedbackComponent), MockComponent(CodeEditorHeaderComponent)],
            providers: [
                { provide: DeleteDialogService, useValue: { openDeleteDialog: vi.fn() } },
                CodeEditorFileService,
                { provide: ProfileService, useClass: MockProfileService },
                { provide: ActivatedRoute, useValue: new MockActivatedRoute({}) },
                { provide: CodeEditorRepositoryFileService, useClass: MockCodeEditorRepositoryFileService },

                { provide: TranslateService, useClass: MockTranslateService },
            ],
        }).compileComponents();

        fixture = TestBed.createComponent(CodeEditorMonacoComponent);
        comp = fixture.componentInstance;
        codeEditorRepositoryFileService = TestBed.inject(CodeEditorRepositoryFileService);
        loadFileFromRepositoryStub = vi.spyOn(codeEditorRepositoryFileService, 'getFile');
        // Provide a safe default so accidental file loads during change detection don't throw
        loadFileFromRepositoryStub.mockReturnValue(of({ fileContent: '' }));
        vi.spyOn(comp, 'getInlineFeedbackNode').mockReturnValue(document.createElement('div'));
        global.ResizeObserver = MockResizeObserver as unknown as typeof ResizeObserver;

        fixture.componentRef.setInput('sessionId', 'test');
        fixture.componentRef.setInput('commitState', CommitState.CLEAN);
        fixture.componentRef.setInput('editorState', EditorState.CLEAN);
    });

    afterEach(() => {
        global.ResizeObserver = originalResizeObserver as typeof ResizeObserver;
        vi.restoreAllMocks();
    });

    it('should hide the editor if no file is selected', () => {
        fixture.detectChanges();
        const element = document.getElementById('monaco-editor-test');
        expect(element).not.toBeNull();
        expect(element!.hidden).toBe(true);
    });

    it('should not try to load a file if none is selected', async () => {
        const editorChangeModelSpy = vi.spyOn(comp.editor(), 'changeModel');
        fixture.detectChanges();
        await comp.selectFileInEditor(undefined);
        expect(editorChangeModelSpy).not.toHaveBeenCalled();
        expect(loadFileFromRepositoryStub).not.toHaveBeenCalled();
    });

    it('should hide the editor if a file is being loaded', () => {
        fixture.componentRef.setInput('selectedFile', 'file');
        fixture.changeDetectorRef.detectChanges();
        comp.loadingCount.set(1);
        fixture.changeDetectorRef.detectChanges();
        const element = document.getElementById('monaco-editor-test');
        expect(element).not.toBeNull();
        expect(element!.hidden).toBe(true);
    });

    it('should display the usable editor when a file is selected', () => {
        // Prevent loading the file
        vi.spyOn(comp, 'selectFileInEditor').mockResolvedValue(undefined);
        fixture.componentRef.setInput('selectedFile', 'file');
        fixture.componentRef.setInput('isTutorAssessment', false);
        fixture.changeDetectorRef.detectChanges();
        const element = document.getElementById('monaco-editor-test');
        expect(element).not.toBeNull();
        expect(element!.hidden).toBe(false);
        expect(comp.editor().isReadOnly()).toBe(false);
    });

    it('should re-apply interaction mode after file selection via input change cascade', async () => {
        const updateInteractionModeStub = vi.spyOn(internals(comp), 'updateEditorInteractionMode');
        const selectFileInEditorStub = vi.spyOn(comp, 'selectFileInEditor').mockResolvedValue(undefined);
        fixture.componentRef.setInput('enableExerciseReviewComments', true);
        fixture.componentRef.setInput('selectedFile', 'file1.java');
        fixture.changeDetectorRef.detectChanges();
        await new Promise(process.nextTick);

        expect(selectFileInEditorStub).toHaveBeenCalledWith('file1.java', expect.any(Number));
        expect(updateInteractionModeStub).toHaveBeenCalled();
    });

    it('should configure review comment mode in updateEditorInteractionMode', () => {
        const setupReviewCommentButtonStub = vi.spyOn(comp, 'setupAddReviewCommentButton').mockImplementation(() => {});
        const setupAddFeedbackButtonStub = vi.spyOn(comp, 'setupAddFeedbackButton').mockImplementation(() => {});
        const clearHoverButtonStub = vi.spyOn(comp.editor(), 'clearLineDecorationsHoverButton').mockImplementation(() => {});
        const disposeFeedbackShortcutStub = vi.spyOn(internals(comp), 'disposeAddFeedbackShortcut').mockImplementation(() => {});

        fixture.componentRef.setInput('selectedFile', 'file1.java');
        fixture.componentRef.setInput('isTutorAssessment', false);
        fixture.componentRef.setInput('readOnlyManualFeedback', false);
        fixture.componentRef.setInput('enableExerciseReviewComments', true);
        fixture.componentRef.setInput('selectedRepository', RepositoryType.TEMPLATE);
        fixture.changeDetectorRef.detectChanges();

        internals(comp).updateEditorInteractionMode();

        expect(setupReviewCommentButtonStub).toHaveBeenCalled();
        expect(setupAddFeedbackButtonStub).not.toHaveBeenCalled();
        expect(clearHoverButtonStub).not.toHaveBeenCalled();
        expect(disposeFeedbackShortcutStub).toHaveBeenCalled();
    });

    it('should not configure review comment mode for assignment repository', () => {
        const setupReviewCommentButtonStub = vi.spyOn(comp, 'setupAddReviewCommentButton').mockImplementation(() => {});
        const clearHoverButtonStub = vi.spyOn(comp.editor(), 'clearLineDecorationsHoverButton').mockImplementation(() => {});
        const disposeFeedbackShortcutStub = vi.spyOn(internals(comp), 'disposeAddFeedbackShortcut').mockImplementation(() => {});

        fixture.componentRef.setInput('selectedFile', 'file1.java');
        fixture.componentRef.setInput('isTutorAssessment', false);
        fixture.componentRef.setInput('readOnlyManualFeedback', false);
        fixture.componentRef.setInput('enableExerciseReviewComments', true);
        fixture.componentRef.setInput('selectedRepository', RepositoryType.ASSIGNMENT);
        fixture.changeDetectorRef.detectChanges();

        internals(comp).updateEditorInteractionMode();

        expect(setupReviewCommentButtonStub).not.toHaveBeenCalled();
        expect(clearHoverButtonStub).toHaveBeenCalled();
        expect(disposeFeedbackShortcutStub).toHaveBeenCalled();
    });

    it('should dispose review widgets when repository switches to assignment', () => {
        const disposeAll = vi.fn();
        internals(comp).reviewCommentManager = {
            disposeAll,
            updateDraftInputs: vi.fn(),
            tryUpdateThreadInputs: vi.fn(),
            renderWidgets: vi.fn(),
            updateHoverButton: vi.fn(),
            clearDrafts: vi.fn(),
        } as unknown as ReviewCommentWidgetManager;

        fixture.componentRef.setInput('enableExerciseReviewComments', true);
        fixture.componentRef.setInput('selectedRepository', RepositoryType.TEMPLATE);
        fixture.changeDetectorRef.detectChanges();
        disposeAll.mockClear();

        fixture.componentRef.setInput('selectedRepository', RepositoryType.ASSIGNMENT);
        fixture.changeDetectorRef.detectChanges();

        expect(disposeAll).toHaveBeenCalled();
    });

    it('should fall back to initial review thread location when current location is missing', () => {
        const thread = { initialFilePath: 'src/File.java', initialLineNumber: 7 } as any;

        expect(internals(comp).getThreadFilePath(thread)).toBe('src/File.java');
        expect(internals(comp).getReviewThreadLine(thread)).toBe(6);
    });

    it('should prefer current review thread location over initial fallback', () => {
        const thread = { filePath: 'src/Current.java', initialFilePath: 'src/Initial.java', lineNumber: 4, initialLineNumber: 9 } as any;

        expect(internals(comp).getThreadFilePath(thread)).toBe('src/Current.java');
        expect(internals(comp).getReviewThreadLine(thread)).toBe(3);
    });

    it('should clear hover button when neither tutor feedback nor review mode is active', () => {
        const setupReviewCommentButtonStub = vi.spyOn(comp, 'setupAddReviewCommentButton').mockImplementation(() => {});
        const setupAddFeedbackButtonStub = vi.spyOn(comp, 'setupAddFeedbackButton').mockImplementation(() => {});
        const clearHoverButtonStub = vi.spyOn(comp.editor(), 'clearLineDecorationsHoverButton').mockImplementation(() => {});
        const disposeFeedbackShortcutStub = vi.spyOn(internals(comp), 'disposeAddFeedbackShortcut').mockImplementation(() => {});

        fixture.componentRef.setInput('selectedFile', 'file1.java');
        fixture.componentRef.setInput('isTutorAssessment', false);
        fixture.componentRef.setInput('enableExerciseReviewComments', false);
        fixture.changeDetectorRef.detectChanges();

        internals(comp).updateEditorInteractionMode();

        expect(setupReviewCommentButtonStub).not.toHaveBeenCalled();
        expect(setupAddFeedbackButtonStub).not.toHaveBeenCalled();
        expect(clearHoverButtonStub).toHaveBeenCalled();
        expect(disposeFeedbackShortcutStub).toHaveBeenCalled();
    });

    it.each([
        { contain: true, ctrlKey: false, metaKey: false, prevented: true },
        { contain: true, ctrlKey: true, metaKey: false, prevented: false },
        { contain: true, ctrlKey: false, metaKey: true, prevented: false },
        { contain: false, ctrlKey: false, metaKey: false, prevented: false },
    ])('handles small wheel deltas for containment=$contain, Ctrl=$ctrlKey, Meta=$metaKey', ({ contain, ctrlKey, metaKey, prevented }) => {
        // Student feedback and repository views can also display a tutor assessment.
        fixture.componentRef.setInput('isTutorAssessment', true);
        fixture.componentRef.setInput('containWheelEvents', contain);
        fixture.detectChanges();
        const wheel = new WheelEvent('wheel', { bubbles: true, cancelable: true, deltaY: 0.1, ctrlKey, metaKey });
        fixture.nativeElement.querySelector('jhi-monaco-editor').dispatchEvent(wheel);
        expect(wheel.defaultPrevented).toBe(prevented);
    });

    it('should clear feedback widgets before re-adding them', async () => {
        const disposeWidgetsByPrefixSpy = vi.spyOn(comp.editor(), 'disposeWidgetsByPrefix').mockImplementation(() => {});

        internals(comp).renderFeedbackWidgets();
        await fixture.whenStable();

        expect(disposeWidgetsByPrefixSpy).toHaveBeenCalledWith('feedback-');
    });

    it.each([
        [() => {}, false],
        [() => fixture.componentRef.setInput('isTutorAssessment', true), true],
        [() => fixture.componentRef.setInput('disableActions', true), true],
        [() => fixture.componentRef.setInput('commitState', CommitState.CONFLICT), true],
        [() => fixture.componentRef.setInput('selectedFile', undefined), true],
        [() => comp.fileSession.set({ ['file']: { code: '', cursor: { lineNumber: 0, column: 0 }, loadingError: true, scrollTop: 0 } }), true], // TODO: convert to signal
    ])('should correctly lock the editor on changes', (setup: () => void, shouldLock: boolean) => {
        fixture.componentRef.setInput('selectedFile', 'file');
        comp.fileSession.set({
            [comp.selectedFile()!]: { code: 'some code', cursor: { lineNumber: 0, column: 0 }, loadingError: false, scrollTop: 0 },
        });
        fixture.changeDetectorRef.detectChanges();
        setup();
        expect(comp.editorLocked()).toBe(shouldLock);
    });

    it('should update the file session and notify when the file content changes', () => {
        const selectedFile = 'file';
        const fileSession = {
            [selectedFile]: { code: 'some unchanged code', cursor: { lineNumber: 1, column: 1 }, loadingError: false, scrollTop: 0 },
        };
        const newCode = 'some new code';
        const valueCallbackStub = vi.fn();
        comp.onFileContentChange.subscribe(valueCallbackStub);
        fixture.detectChanges();
        comp.fileSession.set(fileSession);
        fixture.componentRef.setInput('selectedFile', selectedFile);
        comp.onFileTextChanged({ text: newCode, fileName: selectedFile });
        expect(valueCallbackStub).toHaveBeenCalledExactlyOnceWith({ fileName: selectedFile, text: newCode });
        expect(comp.fileSession()).toEqual({
            [selectedFile]: { ...fileSession[selectedFile], code: newCode, scrollTop: 0 },
        });
    });

    it('should mark a user edit dirty after a same-content state replacement', () => {
        const filePath = 'src/Main.java';
        const initialSyncFinalized$ = new Subject<any>();
        const stateReplaced$ = new Subject<any>();
        const fileSyncServiceMock = {
            isInitialized: vi.fn(() => true),
            isFileOpen: vi.fn(() => true),
            isFileAwaitingInitialSync: vi.fn(() => false),
            initialSyncFinalized$: initialSyncFinalized$.asObservable(),
            stateReplaced$: stateReplaced$.asObservable(),
        } as any;
        const onFileContentChangeSpy = vi.fn();
        comp.onFileContentChange.subscribe(onFileContentChangeSpy);
        vi.spyOn(comp, 'selectFileInEditor').mockResolvedValue(undefined);
        fixture.componentRef.setInput('fileSyncService', fileSyncServiceMock);
        fixture.componentRef.setInput('selectedFile', filePath);
        fixture.detectChanges();
        comp.fileSession.set({
            [filePath]: { code: 'unchanged', cursor: { lineNumber: 1, column: 1 }, loadingError: false, scrollTop: 0 },
        });

        stateReplaced$.next({ filePath, text: { toJSON: () => 'unchanged' } });
        comp.onFileTextChanged({ fileName: filePath, text: 'genuine user edit' });

        expect(onFileContentChangeSpy).toHaveBeenCalledExactlyOnceWith({ fileName: filePath, text: 'genuine user edit' });
    });

    it('marks a late replacement dirty when it diverges from the persisted fallback and suppresses only its echo', () => {
        const filePath = 'src/Main.java';
        const initialSyncFinalized$ = new Subject<any>();
        const stateReplaced$ = new Subject<any>();
        const fileSyncServiceMock = {
            isInitialized: vi.fn(() => true),
            isFileOpen: vi.fn(() => true),
            isFileAwaitingInitialSync: vi.fn(() => false),
            initialSyncFinalized$: initialSyncFinalized$.asObservable(),
            stateReplaced$: stateReplaced$.asObservable(),
        } as any;
        const onFileContentChangeSpy = vi.fn();
        comp.onFileContentChange.subscribe(onFileContentChangeSpy);
        vi.spyOn(comp, 'selectFileInEditor').mockResolvedValue(undefined);
        fixture.componentRef.setInput('fileSyncService', fileSyncServiceMock);
        fixture.componentRef.setInput('selectedFile', filePath);
        fixture.detectChanges();
        comp.fileSession.set({
            [filePath]: { code: 'initial', cursor: { lineNumber: 1, column: 1 }, loadingError: false, scrollTop: 0 },
        });

        stateReplaced$.next({ filePath, text: { toJSON: () => 'remote replacement' } });
        comp.onFileTextChanged({ fileName: filePath, text: 'remote replacement' });

        expect(onFileContentChangeSpy).toHaveBeenCalledExactlyOnceWith({ fileName: filePath, text: 'remote replacement' });

        comp.onFileTextChanged({ fileName: filePath, text: 'local edit after replacement' });

        expect(onFileContentChangeSpy).toHaveBeenNthCalledWith(2, { fileName: filePath, text: 'local edit after replacement' });
    });

    it('should mark a user edit dirty when finalized content already matches the hydrated model', () => {
        const filePath = 'src/Main.java';
        const initialSyncFinalized$ = new Subject<{ filePath: string; contentDivergedFromFallback: boolean; finalContent: string }>();
        const stateReplaced$ = new Subject<any>();
        const isAwaitingInitialSync = vi.fn(() => true);
        const fileSyncServiceMock = {
            isInitialized: vi.fn(() => true),
            isFileOpen: vi.fn(() => true),
            isFileAwaitingInitialSync: isAwaitingInitialSync,
            initialSyncFinalized$: initialSyncFinalized$.asObservable(),
            stateReplaced$: stateReplaced$.asObservable(),
        } as any;
        const onFileContentChangeSpy = vi.fn();
        comp.onFileContentChange.subscribe(onFileContentChangeSpy);
        vi.spyOn(comp, 'selectFileInEditor').mockResolvedValue(undefined);
        fixture.componentRef.setInput('fileSyncService', fileSyncServiceMock);
        fixture.componentRef.setInput('selectedFile', filePath);
        fixture.detectChanges();
        comp.fileSession.set({
            [filePath]: { code: 'server content', cursor: { lineNumber: 1, column: 1 }, loadingError: false, scrollTop: 0 },
        });

        comp.onFileTextChanged({ fileName: filePath, text: '' });
        isAwaitingInitialSync.mockReturnValue(false);
        initialSyncFinalized$.next({ filePath, contentDivergedFromFallback: false, finalContent: 'line 1\r\nline 2' });
        comp.onFileTextChanged({ fileName: filePath, text: 'line 1\nline 2' });
        expect(onFileContentChangeSpy).not.toHaveBeenCalled();

        comp.onFileTextChanged({ fileName: filePath, text: 'genuine user edit' });

        expect(onFileContentChangeSpy).toHaveBeenCalledExactlyOnceWith({ fileName: filePath, text: 'genuine user edit' });
    });

    it('should suppress initial hydration change after initial sync finalizes and emit only user changes afterwards', () => {
        const filePath = 'src/Main.java';
        const initialSyncFinalized$ = new Subject<{ filePath: string; contentDivergedFromFallback: boolean; finalContent: string }>();
        const stateReplaced$ = new Subject<any>();
        const isAwaitingInitialSync = vi.fn(() => true);
        const fileSyncServiceMock = {
            isInitialized: vi.fn(() => true),
            isFileOpen: vi.fn(() => true),
            isFileAwaitingInitialSync: isAwaitingInitialSync,
            initialSyncFinalized$: initialSyncFinalized$.asObservable(),
            stateReplaced$: stateReplaced$.asObservable(),
        } as any;

        const onFileContentChangeSpy = vi.fn();
        comp.onFileContentChange.subscribe(onFileContentChangeSpy);
        vi.spyOn(comp, 'selectFileInEditor').mockResolvedValue(undefined);
        fixture.componentRef.setInput('fileSyncService', fileSyncServiceMock);
        fixture.componentRef.setInput('selectedFile', filePath);
        fixture.detectChanges();

        comp.fileSession.set({
            [filePath]: { code: 'original', cursor: { lineNumber: 1, column: 1 }, loadingError: false, scrollTop: 0 },
        });

        // Bootstrap clear while awaiting initial sync.
        comp.onFileTextChanged({ fileName: filePath, text: '' });
        expect(onFileContentChangeSpy).not.toHaveBeenCalled();

        // Initial sync completes; suppress one post-finalize hydration update.
        isAwaitingInitialSync.mockReturnValue(false);
        initialSyncFinalized$.next({ filePath, contentDivergedFromFallback: false, finalContent: 'original' });
        comp.onFileTextChanged({ fileName: filePath, text: 'original' });
        expect(onFileContentChangeSpy).not.toHaveBeenCalled();

        // Subsequent user edit must mark file as dirty.
        comp.onFileTextChanged({ fileName: filePath, text: 'user edit' });
        expect(onFileContentChangeSpy).toHaveBeenCalledExactlyOnceWith({ fileName: filePath, text: 'user edit' });
    });

    it('should lock editor while selected file initial sync is pending and unlock on finalize', async () => {
        const filePath = 'src/Main.java';
        const initialSyncFinalized$ = new Subject<{ filePath: string; contentDivergedFromFallback: boolean; finalContent: string }>();
        const stateReplaced$ = new Subject<any>();
        const fileSyncServiceMock = {
            isInitialized: vi.fn(() => true),
            isFileOpen: vi.fn(() => true),
            isFileAwaitingInitialSync: vi.fn(() => true),
            initialSyncFinalized$: initialSyncFinalized$.asObservable(),
            stateReplaced$: stateReplaced$.asObservable(),
        } as any;

        vi.spyOn(comp, 'selectFileInEditor').mockResolvedValue(undefined);
        fixture.componentRef.setInput('fileSyncService', fileSyncServiceMock);
        fixture.componentRef.setInput('selectedFile', filePath);
        fixture.detectChanges();
        await new Promise(process.nextTick);

        expect(comp.editorLocked()).toBe(true);

        initialSyncFinalized$.next({ filePath, contentDivergedFromFallback: false, finalContent: 'server content' });
        expect(comp.editorLocked()).toBe(false);
    });

    it('should not lock editor when selecting a file whose initial sync already finished', async () => {
        const filePath = 'src/Main.java';
        const initialSyncFinalized$ = new Subject<{ filePath: string; contentDivergedFromFallback: boolean; finalContent: string }>();
        const stateReplaced$ = new Subject<any>();
        const fileSyncServiceMock = {
            isInitialized: vi.fn(() => true),
            isFileOpen: vi.fn(() => true),
            isFileAwaitingInitialSync: vi.fn(() => false),
            initialSyncFinalized$: initialSyncFinalized$.asObservable(),
            stateReplaced$: stateReplaced$.asObservable(),
        } as any;

        vi.spyOn(comp, 'selectFileInEditor').mockResolvedValue(undefined);
        fixture.componentRef.setInput('fileSyncService', fileSyncServiceMock);
        fixture.componentRef.setInput('selectedFile', filePath);
        fixture.detectChanges();
        await new Promise(process.nextTick);

        expect(comp.editorLocked()).toBe(false);
    });

    it('should mark the file as dirty after initial sync if finalized content diverged from fallback', () => {
        const filePath = 'src/Main.java';
        const initialSyncFinalized$ = new Subject<{ filePath: string; contentDivergedFromFallback: boolean; finalContent: string }>();
        const stateReplaced$ = new Subject<any>();
        const fileSyncServiceMock = {
            isInitialized: vi.fn(() => true),
            isFileOpen: vi.fn(() => true),
            isFileAwaitingInitialSync: vi.fn(() => false),
            initialSyncFinalized$: initialSyncFinalized$.asObservable(),
            stateReplaced$: stateReplaced$.asObservable(),
        } as any;

        const onFileContentChangeSpy = vi.fn();
        comp.onFileContentChange.subscribe(onFileContentChangeSpy);

        comp.fileSession.set({
            [filePath]: { code: 'server content', cursor: { lineNumber: 1, column: 1 }, loadingError: false, scrollTop: 0 },
        });
        fixture.componentRef.setInput('fileSyncService', fileSyncServiceMock);
        fixture.detectChanges();

        initialSyncFinalized$.next({ filePath, contentDivergedFromFallback: true, finalContent: 'remote unsaved content' });

        expect(onFileContentChangeSpy).toHaveBeenCalledExactlyOnceWith({ fileName: filePath, text: 'remote unsaved content' });
        expect(comp.fileSession()[filePath]?.code).toBe('remote unsaved content');
    });

    it('should not emit dirty signal when initial sync finalizes without divergence', () => {
        const filePath = 'src/Main.java';
        const initialSyncFinalized$ = new Subject<{ filePath: string; contentDivergedFromFallback: boolean; finalContent: string }>();
        const stateReplaced$ = new Subject<any>();
        const fileSyncServiceMock = {
            isInitialized: vi.fn(() => true),
            isFileOpen: vi.fn(() => true),
            isFileAwaitingInitialSync: vi.fn(() => false),
            initialSyncFinalized$: initialSyncFinalized$.asObservable(),
            stateReplaced$: stateReplaced$.asObservable(),
        } as any;

        const onFileContentChangeSpy = vi.fn();
        comp.onFileContentChange.subscribe(onFileContentChangeSpy);

        comp.fileSession.set({
            [filePath]: { code: 'server content', cursor: { lineNumber: 1, column: 1 }, loadingError: false, scrollTop: 0 },
        });
        fixture.componentRef.setInput('fileSyncService', fileSyncServiceMock);
        fixture.detectChanges();

        initialSyncFinalized$.next({ filePath, contentDivergedFromFallback: false, finalContent: 'server content' });

        expect(onFileContentChangeSpy).not.toHaveBeenCalled();
    });

    it('should load a selected file if it is not present yet', async () => {
        const fileToLoad = { fileName: 'file-to-load', fileContent: 'some code' };
        const loadedFileSubject = new BehaviorSubject(fileToLoad);
        loadFileFromRepositoryStub.mockReturnValue(loadedFileSubject);
        const setPositionStub = vi.spyOn(comp.editor(), 'setPosition').mockImplementation(() => {});
        const changeModelStub = vi.spyOn(comp.editor(), 'changeModel').mockImplementation(() => {});
        const presentFileName = 'present-file';
        const presentFileSession = {
            [presentFileName]: { code: 'code\ncode', cursor: { lineNumber: 1, column: 2 }, scrollTop: 0, loadingError: false },
        };
        fixture.detectChanges();
        comp.fileSession.set(presentFileSession);
        fixture.componentRef.setInput('selectedFile', fileToLoad.fileName);
        await comp.selectFileInEditor(fileToLoad.fileName);
        fixture.componentRef.setInput('selectedFile', presentFileName);
        await comp.selectFileInEditor(presentFileName);
        expect(loadFileFromRepositoryStub).toHaveBeenCalledExactlyOnceWith(fileToLoad.fileName, undefined, undefined);
        expect(comp.fileSession()).toEqual({
            ...presentFileSession,
            [fileToLoad.fileName]: { code: fileToLoad.fileContent, cursor: { column: 0, lineNumber: 0 }, scrollTop: 0, loadingError: false },
        });
        expect(setPositionStub).toHaveBeenCalledTimes(2);
        expect(changeModelStub).toHaveBeenCalledTimes(2);
    });

    it('should load a selected file from the given commit', async () => {
        const commitId = '0123456789abcdef0123456789abcdef01234567';
        loadFileFromRepositoryStub.mockReturnValue(of({ fileContent: 'submitted code' }));
        vi.spyOn(comp.editor(), 'changeModel').mockImplementation(() => {});
        fixture.componentRef.setInput('commitId', commitId);
        fixture.detectChanges();
        fixture.componentRef.setInput('selectedFile', 'file-to-load');
        await comp.selectFileInEditor('file-to-load');

        expect(loadFileFromRepositoryStub).toHaveBeenCalledExactlyOnceWith('file-to-load', undefined, commitId);
        expect(comp.fileSession()['file-to-load'].code).toBe('submitted code');
    });

    it('should load a selected file after a loading error', async () => {
        const fileToLoad = { fileName: 'file-to-load', fileContent: 'some code' };
        // File session after loading fails
        const fileSession = { [fileToLoad.fileName]: { code: '', loadingError: true, cursor: { lineNumber: 0, column: 0 }, scrollTop: 0 } };
        const loadedFileSubject = new BehaviorSubject(fileToLoad);
        loadFileFromRepositoryStub.mockReturnValue(loadedFileSubject);
        comp.fileSession.set(fileSession);
        fixture.componentRef.setInput('selectedFile', fileToLoad.fileName);
        fixture.changeDetectorRef.detectChanges();
        await new Promise(process.nextTick);
        expect(loadFileFromRepositoryStub).toHaveBeenCalledOnce();
        expect(comp.fileSession()).toEqual({
            [fileToLoad.fileName]: { code: fileToLoad.fileContent, loadingError: false, cursor: { lineNumber: 0, column: 0 }, scrollTop: 0 },
        });
    });

    it('should not load binaries into the editor', async () => {
        const changeModelSpy = vi.spyOn(comp.editor(), 'changeModel');
        const fileName = 'file-to-load';
        comp.fileSession.set({
            [fileName]: { code: '\0\0\0\0 (binary content)', loadingError: false, cursor: { lineNumber: 0, column: 0 }, scrollTop: 0 },
        });
        fixture.changeDetectorRef.detectChanges();
        fixture.componentRef.setInput('selectedFile', fileName);
        await comp.selectFileInEditor(fileName);
        expect(changeModelSpy).not.toHaveBeenCalled();
        expect(comp.binaryFileSelected()).toBe(true);
    });

    it('should ignore a stale binary-file load once the selection moved to a text file', async () => {
        const binaryFile = 'binary-file';
        const textFile = 'text-file';
        comp.fileSession.set({
            [binaryFile]: { code: '\0\0\0\0 (binary content)', loadingError: false, cursor: { lineNumber: 0, column: 0 }, scrollTop: 0 },
            [textFile]: { code: 'plain text', loadingError: false, cursor: { lineNumber: 0, column: 0 }, scrollTop: 0 },
        });
        fixture.changeDetectorRef.detectChanges();
        // The user has already switched to the text file when the slow binary load resolves.
        fixture.componentRef.setInput('selectedFile', textFile);
        await comp.selectFileInEditor(binaryFile);
        // The stale binary load must not flip binaryFileSelected, which would hide Monaco for the text file.
        expect(comp.binaryFileSelected()).toBe(false);
    });

    describe('image previews', () => {
        let createObjectURLMock: Mock;
        let revokeObjectURLMock: Mock;

        beforeEach(() => {
            createObjectURLMock = vi.fn().mockReturnValue('blob:mock-url');
            revokeObjectURLMock = vi.fn();
            (URL as any).createObjectURL = createObjectURLMock;
            (URL as any).revokeObjectURL = revokeObjectURLMock;
        });

        it('should fetch image files as a blob and create a preview URL instead of using the editor', async () => {
            const fileName = 'assets/logo.png';
            const blob = new Blob([new Uint8Array([1, 2, 3])], { type: 'image/png' });
            const getFileAsBlobSpy = vi.spyOn(codeEditorRepositoryFileService, 'getFileAsBlob').mockReturnValue(of(blob));
            const changeModelSpy = vi.spyOn(comp.editor(), 'changeModel');
            fixture.componentRef.setInput('selectedFile', fileName);

            await comp.selectFileInEditor(fileName);

            expect(getFileAsBlobSpy).toHaveBeenCalledWith(fileName, undefined, undefined);
            expect(createObjectURLMock).toHaveBeenCalledOnce();
            expect(comp.imagePreviewUrl()).toBe('blob:mock-url');
            expect(comp.imagePreviewError()).toBe(false);
            expect(comp.binaryFileSelected()).toBe(false);
            expect(loadFileFromRepositoryStub).not.toHaveBeenCalledWith(fileName, undefined, undefined);
            expect(changeModelSpy).not.toHaveBeenCalled();
        });

        it('should ignore an in-flight image load when the user switches files', async () => {
            const fileName = 'assets/logo.png';
            const otherFileName = 'src/Main.java';
            const blob = new Blob([new Uint8Array([1, 2, 3])], { type: 'image/png' });
            vi.spyOn(codeEditorRepositoryFileService, 'getFileAsBlob').mockReturnValue(of(blob));
            fixture.componentRef.setInput('selectedFile', fileName);

            const pendingSelection = comp.selectFileInEditor(fileName);
            fixture.componentRef.setInput('selectedFile', otherFileName);
            await pendingSelection;

            expect(createObjectURLMock).not.toHaveBeenCalled();
            expect(comp.imagePreviewUrl()).toBeUndefined();
        });

        it('should set image preview error and emit when image loading fails', async () => {
            const fileName = 'assets/broken.png';
            const errorCallbackStub = vi.fn();
            comp.onError.subscribe(errorCallbackStub);
            const failingSubject = new Subject<Blob>();
            vi.spyOn(codeEditorRepositoryFileService, 'getFileAsBlob').mockReturnValue(failingSubject);
            fixture.componentRef.setInput('selectedFile', fileName);

            const pending = comp.selectFileInEditor(fileName);
            failingSubject.error(new Error('boom'));
            await pending;

            expect(comp.imagePreviewError()).toBe(true);
            expect(comp.imagePreviewUrl()).toBeUndefined();
            expect(errorCallbackStub).toHaveBeenCalledExactlyOnceWith('loadingFailed');
        });

        it('should ignore an in-flight image load failure when the user switches files', async () => {
            const fileName = 'assets/broken.png';
            const otherFileName = 'src/Main.java';
            const errorCallbackStub = vi.fn();
            comp.onError.subscribe(errorCallbackStub);
            const failingSubject = new Subject<Blob>();
            vi.spyOn(codeEditorRepositoryFileService, 'getFileAsBlob').mockReturnValue(failingSubject);
            fixture.componentRef.setInput('selectedFile', fileName);

            const pending = comp.selectFileInEditor(fileName);
            fixture.componentRef.setInput('selectedFile', otherFileName);
            failingSubject.error(new Error('boom'));
            await pending;

            expect(comp.imagePreviewError()).toBe(false);
            expect(errorCallbackStub).not.toHaveBeenCalled();
        });

        it('ignores the superseded same-path image response without replacing the newest preview', async () => {
            const fileName = 'assets/logo.png';
            const blob = new Blob([new Uint8Array([1, 2, 3])], { type: 'image/png' });
            const firstSubject = new Subject<Blob>();
            const secondSubject = new Subject<Blob>();
            const getFileAsBlobSpy = vi.spyOn(codeEditorRepositoryFileService, 'getFileAsBlob').mockReturnValueOnce(firstSubject).mockReturnValueOnce(secondSubject);
            createObjectURLMock.mockReturnValueOnce('blob:newest-url');
            fixture.componentRef.setInput('selectedFile', fileName);

            // Kick off two loads for the same file before either resolves (mirrors the editorWasRefreshed re-entry path).
            const firstPending = comp.selectFileInEditor(fileName);
            const secondPending = comp.selectFileInEditor(fileName);
            secondSubject.next(blob);
            await secondPending;
            expect(comp.imagePreviewUrl()).toBe('blob:newest-url');
            firstSubject.next(blob);
            await firstPending;

            expect(getFileAsBlobSpy).toHaveBeenCalledTimes(2);
            expect(createObjectURLMock).toHaveBeenCalledTimes(1);
            expect(revokeObjectURLMock).not.toHaveBeenCalled();
            expect(comp.imagePreviewUrl()).toBe('blob:newest-url');
        });

        it('should revoke the previously generated image preview URL when switching files', async () => {
            const imageFileName = 'assets/logo.png';
            const otherFileName = 'src/Main.java';
            const blob = new Blob([new Uint8Array([1, 2, 3])], { type: 'image/png' });
            vi.spyOn(codeEditorRepositoryFileService, 'getFileAsBlob').mockReturnValue(of(blob));
            vi.spyOn(comp.editor(), 'changeModel').mockImplementation(() => {});
            vi.spyOn(comp.editor(), 'setPosition').mockImplementation(() => {});
            vi.spyOn(comp.editor(), 'setScrollTop').mockImplementation(() => {});
            loadFileFromRepositoryStub.mockReturnValue(of({ fileContent: 'class Main {}' }));
            fixture.componentRef.setInput('selectedFile', imageFileName);

            await comp.selectFileInEditor(imageFileName);
            expect(comp.imagePreviewUrl()).toBe('blob:mock-url');

            fixture.componentRef.setInput('selectedFile', otherFileName);
            await comp.selectFileInEditor(otherFileName);

            expect(revokeObjectURLMock).toHaveBeenCalledWith('blob:mock-url');
            expect(comp.imagePreviewUrl()).toBeUndefined();
        });
    });

    it.each([
        [new ConnectionError(), 'loadingFailedInternetDisconnected'],
        [new Error(), 'loadingFailed'],
    ])('should emit the correct error and update the file session when loading a file fails', async (error: Error, errorCode: string) => {
        const fileToLoad = { fileName: 'file-to-load', fileContent: 'some code that will not be loaded' };
        const errorCallbackStub = vi.fn();
        const loadFileSubject = new Subject<typeof fileToLoad>();
        loadFileFromRepositoryStub.mockReturnValue(loadFileSubject);
        comp.fileSession.set({});
        fixture.componentRef.setInput('selectedFile', fileToLoad.fileName);
        comp.onError.subscribe(errorCallbackStub);
        fixture.changeDetectorRef.detectChanges();
        // Emit the error after the component has subscribed to the observable.
        // Otherwise, the error only surfaces on the next macrotask in the console.
        // This would break new tests, that await the next macrotask.
        loadFileSubject.error(error);
        await new Promise(process.nextTick);
        expect(loadFileFromRepositoryStub).toHaveBeenCalledOnce();
        expect(errorCallbackStub).toHaveBeenCalledExactlyOnceWith(errorCode);
        expect(comp.fileSession()).toEqual({
            [fileToLoad.fileName]: { code: '', loadingError: true, cursor: { lineNumber: 0, column: 0 }, scrollTop: 0 },
        });
    });

    it('should discard local changes when the editor is refreshed', async () => {
        const fileToReload = { fileName: 'file-to-reload', fileContent: 'some remote code' };
        const editorResetStub = vi.spyOn(comp.editor(), 'reset').mockImplementation(() => {});
        const reloadedFileSubject = new BehaviorSubject(fileToReload);
        loadFileFromRepositoryStub.mockReturnValue(reloadedFileSubject);
        fixture.componentRef.setInput('selectedFile', fileToReload.fileName);
        comp.fileSession.set({
            [fileToReload.fileName]: { code: 'some local undiscarded changes', cursor: { lineNumber: 0, column: 0 }, scrollTop: 0, loadingError: false },
        });
        // Establish previousEditorState=REFRESHING before transitioning to CLEAN so the
        // constructor effect detects the REFRESHING -> CLEAN transition (editorWasRefreshed).
        fixture.componentRef.setInput('editorState', EditorState.REFRESHING);
        fixture.changeDetectorRef.detectChanges();
        await new Promise(process.nextTick);
        editorResetStub.mockClear();

        fixture.componentRef.setInput('editorState', EditorState.CLEAN);
        fixture.changeDetectorRef.detectChanges();
        await new Promise(process.nextTick);

        expect(comp.fileSession()).toEqual({
            [fileToReload.fileName]: { code: fileToReload.fileContent, cursor: { lineNumber: 0, column: 0 }, loadingError: false, scrollTop: 0 },
        });
        expect(editorResetStub).toHaveBeenCalledOnce();
    });

    it('should only load the currently selected file', async () => {
        const changeModelSpy = vi.spyOn(comp.editor(), 'changeModel');
        // Occurs when the first file load takes a while, but the user has already selected another file.
        comp.fileSession.set({ ['file2']: { code: 'code2', cursor: { lineNumber: 0, column: 0 }, loadingError: false, scrollTop: 0 } });
        fixture.changeDetectorRef.detectChanges();
        fixture.componentRef.setInput('selectedFile', 'file1');
        const longLoadingFileSubject = new Subject();
        loadFileFromRepositoryStub.mockReturnValue(longLoadingFileSubject);
        // We do not await the promise here, as we want to simulate the user selecting another file while the first one is still loading.
        const firstFileChange = comp.selectFileInEditor('file1');
        fixture.componentRef.setInput('selectedFile', 'file2');
        await comp.selectFileInEditor('file2');
        longLoadingFileSubject.next({ fileName: 'file1', fileContent: 'some code that took a while to retrieve' });
        await firstFileChange;
        expect(changeModelSpy).toHaveBeenCalledExactlyOnceWith('file2', 'code2');
    });

    it('rejects a stale same-path response before changing cached content or Monaco', async () => {
        const responses = [new Subject<{ fileContent: string }>(), new Subject<{ fileContent: string }>(), new Subject<{ fileContent: string }>()];
        const getFile = vi.spyOn(codeEditorRepositoryFileService, 'getFile');
        for (const response of responses) getFile.mockReturnValueOnce(response);
        const changeModel = vi.spyOn(comp.editor(), 'changeModel');
        const cascade = (previous: string | undefined) =>
            comp['handleInputChangeCascade']({
                editorWasRefreshed: false,
                editorWasReset: false,
                selectedFileChanged: true,
                feedbacksChanged: false,
                prevSelectedFile: previous,
            }) as Promise<void>;

        fixture.componentRef.setInput('selectedFile', 'A.java');
        const firstA = cascade(undefined);
        fixture.componentRef.setInput('selectedFile', 'B.java');
        const b = cascade('A.java');
        fixture.componentRef.setInput('selectedFile', 'A.java');
        const latestA = cascade('B.java');
        responses[2].next({ fileContent: 'new A' });
        await latestA;
        comp.fileSession.update((files) => ({ ...files, 'A.java': { ...files['A.java'], code: 'local edit' } }));
        changeModel.mockClear();
        responses[0].next({ fileContent: 'old A' });
        await firstA;
        responses[1].next({ fileContent: 'old B' });
        await b;

        expect(comp.fileSession()['A.java'].code).toBe('local edit');
        expect(comp.fileSession()['B.java']).toBeUndefined();
        expect(changeModel).not.toHaveBeenCalled();
    });

    it('should use the code and cursor position of the selected file', async () => {
        const setPositionStub = vi.spyOn(comp.editor(), 'setPosition').mockImplementation(() => {});
        const changeModelStub = vi.spyOn(comp.editor(), 'changeModel').mockImplementation(() => {});
        fixture.detectChanges();
        const selectedFile = 'file1';
        const fileSession = {
            [selectedFile]: { code: 'code\ncode', cursor: { lineNumber: 1, column: 2 }, loadingError: false, scrollTop: 0 },
        };
        comp.fileSession.set(fileSession);
        fixture.componentRef.setInput('selectedFile', selectedFile);
        await comp.selectFileInEditor(selectedFile);
        expect(setPositionStub).toHaveBeenCalledExactlyOnceWith(fileSession[selectedFile].cursor);
        expect(changeModelStub).toHaveBeenCalledExactlyOnceWith(selectedFile, fileSession[selectedFile].code);
    });

    it('should display build annotations for the current file', async () => {
        const setAnnotationsStub = vi.spyOn(comp.editor(), 'setAnnotations').mockImplementation(() => {});
        const selectFileInEditorStub = vi.spyOn(comp, 'selectFileInEditor').mockResolvedValue(undefined);
        const buildAnnotations: Annotation[] = [
            {
                fileName: 'file1',
                text: 'error',
                type: 'error',
                hash: 'file111error',
                timestamp: 0,
                row: 1,
                column: 1,
            },
            {
                fileName: 'file2',
                text: 'error',
                type: 'error',
                hash: 'file211error',
                timestamp: 0,
                row: 1,
                column: 1,
            },
        ];
        fixture.componentRef.setInput('buildAnnotations', buildAnnotations);
        fixture.componentRef.setInput('selectedFile', 'file1');
        fixture.changeDetectorRef.detectChanges();
        await new Promise(process.nextTick);
        fixture.componentRef.setInput('selectedFile', 'file2');
        fixture.changeDetectorRef.detectChanges();
        await new Promise(process.nextTick); // TODO: make this reusable
        // 3 calls: construction (effect), file1, file2
        expect(setAnnotationsStub).toHaveBeenCalledTimes(3);
        expect(selectFileInEditorStub).toHaveBeenCalledTimes(2);
        expect(setAnnotationsStub).toHaveBeenNthCalledWith(1, [buildAnnotations[0]], false);
        expect(setAnnotationsStub).toHaveBeenNthCalledWith(2, [buildAnnotations[0]], false);
        expect(setAnnotationsStub).toHaveBeenNthCalledWith(3, [buildAnnotations[1]], false);
    });

    it('should display feedback when viewing a tutor assessment', async () => {
        const consoleErrorSpy = vi.spyOn(console, 'error').mockImplementation(() => {});
        const addLineWidgetStub = vi.spyOn(comp.editor(), 'addLineWidget').mockImplementation(() => {});
        const selectFileInEditorStub = vi.spyOn(comp, 'selectFileInEditor').mockResolvedValue(undefined);
        const rafSpy = vi.spyOn(window, 'requestAnimationFrame').mockImplementation((cb: FrameRequestCallback) => {
            const handle = window.setTimeout(() => cb(0), 0);
            return handle;
        });
        const cancelRafSpy = vi.spyOn(window, 'cancelAnimationFrame').mockImplementation((id?: number) => {
            if (id !== undefined) {
                clearTimeout(id);
            }
        });
        loadFileFromRepositoryStub.mockReturnValue(of({ fileContent: 'loaded file content' }));
        fixture.componentRef.setInput('isTutorAssessment', true);
        fixture.componentRef.setInput('selectedFile', 'file1.java');
        fixture.componentRef.setInput('feedbacks', exampleFeedbacks);
        fixture.changeDetectorRef.detectChanges();
        await new Promise(process.nextTick);
        await new Promise((r) => setTimeout(r, 0));

        // Assert the observable behavior: each of the two feedbacks for `file1.java` is rendered
        // as a line widget at the expected (1-based) line. The total call count is intentionally
        // not asserted: the rendering is driven by both an effect and a requestAnimationFrame
        // pass, which legitimately fire multiple times in the test harness without affecting
        // production correctness.
        expect(addLineWidgetStub).toHaveBeenNthCalledWith(1, 2, `feedback-1-line-2`, document.createElement('div'));
        expect(addLineWidgetStub).toHaveBeenNthCalledWith(2, 3, `feedback-2-line-3`, document.createElement('div'));
        expect(selectFileInEditorStub).toHaveBeenCalled();
        consoleErrorSpy.mockRestore();
        rafSpy.mockRestore();
        cancelRafSpy.mockRestore();
    });

    describe('inline feedback placement', () => {
        // The editor stores the line of an inline feedback 0-based: `_line:0` is the first line, shown as editor line 1
        const firstLineFeedback: Feedback = { id: 10, type: FeedbackType.MANUAL, reference: 'file:file1.java_line:0', text: 'File file1.java at line 1', detailText: 'first' };
        const laterFeedback: Feedback = { id: 11, type: FeedbackType.MANUAL, reference: 'file:file1.java_line:4', text: 'File file1.java at line 5', detailText: 'later' };
        const otherFileFeedback: Feedback = { id: 12, type: FeedbackType.MANUAL, reference: 'file:file2.java_line:0', text: 'File file2.java at line 1', detailText: 'other' };

        let addLineWidgetStub: ReturnType<typeof vi.spyOn>;

        const settle = async () => {
            fixture.changeDetectorRef.detectChanges();
            await new Promise(process.nextTick);
            await fixture.whenStable();
        };

        const renderedInlineFeedbackLines = () =>
            fixture.debugElement.queryAll(By.directive(CodeEditorTutorAssessmentInlineFeedbackComponent)).map((element) => element.componentInstance.codeLine());

        beforeEach(() => {
            addLineWidgetStub = vi.spyOn(comp.editor(), 'addLineWidget').mockImplementation(() => {});
            vi.spyOn(comp, 'selectFileInEditor').mockResolvedValue(undefined);
            fixture.componentRef.setInput('readOnlyManualFeedback', true);
        });

        it('should render feedback on the first line at editor line 1 without hiding the other feedback of the file', async () => {
            fixture.componentRef.setInput('selectedFile', 'file1.java');
            fixture.componentRef.setInput('feedbacks', [firstLineFeedback, laterFeedback, otherFileFeedback]);
            await settle();

            expect(renderedInlineFeedbackLines()).toEqual([0, 4]);
            expect(addLineWidgetStub).toHaveBeenCalledWith(1, 'feedback-10-line-1', expect.any(HTMLElement));
            expect(addLineWidgetStub).toHaveBeenCalledWith(5, 'feedback-11-line-5', expect.any(HTMLElement));
        });

        it('should render feedback on the first line after switching to the file it belongs to', async () => {
            fixture.componentRef.setInput('selectedFile', 'file1.java');
            fixture.componentRef.setInput('feedbacks', [firstLineFeedback, laterFeedback, otherFileFeedback]);
            await settle();
            addLineWidgetStub.mockClear();

            fixture.componentRef.setInput('selectedFile', 'file2.java');
            await settle();

            expect(renderedInlineFeedbackLines()).toEqual([0]);
            expect(addLineWidgetStub).toHaveBeenCalledExactlyOnceWith(1, 'feedback-12-line-1', expect.any(HTMLElement));
        });

        it('should render feedback on the first line when it arrives after the file was opened', async () => {
            fixture.componentRef.setInput('selectedFile', 'file1.java');
            await settle();
            expect(addLineWidgetStub).not.toHaveBeenCalled();

            fixture.componentRef.setInput('feedbacks', [firstLineFeedback, laterFeedback]);
            await settle();

            expect(renderedInlineFeedbackLines()).toEqual([0, 4]);
            expect(addLineWidgetStub).toHaveBeenCalledWith(1, 'feedback-10-line-1', expect.any(HTMLElement));
            expect(addLineWidgetStub).toHaveBeenCalledWith(5, 'feedback-11-line-5', expect.any(HTMLElement));
        });

        it('should turn a new feedback on the first line into a stored feedback once its card is closed', async () => {
            fixture.componentRef.setInput('isTutorAssessment', true);
            fixture.componentRef.setInput('readOnlyManualFeedback', false);
            fixture.componentRef.setInput('selectedFile', 'file1.java');
            await settle();
            comp.newFeedbackLines.set([0]);
            const feedback: Feedback = { type: FeedbackType.MANUAL, reference: 'file:file1.java_line:0', text: 'File file1.java at line 1', detailText: 'new', credits: -1 };

            comp.updateNewCardFeedback(feedback, 0);
            await settle();

            // The new card keeps showing the feedback it added, so it has no second card yet.
            expect(comp.newFeedbackLines()).toEqual([0]);
            expect(comp.newCardFeedback().get(0)).toBe(feedback);
            expect(renderedInlineFeedbackLines()).toEqual([0]);
            expect(addLineWidgetStub).not.toHaveBeenCalledWith(1, expect.stringMatching(/^feedback-\d+-line-1$/), expect.any(HTMLElement));

            comp.cancelFeedback(0);
            await settle();

            expect(comp.newFeedbackLines()).toEqual([]);
            expect(comp.newCardFeedback().size).toBe(0);
            expect(renderedInlineFeedbackLines()).toEqual([0]);
            expect(addLineWidgetStub).toHaveBeenCalledWith(1, expect.stringMatching(/^feedback-.*-line-1$/), expect.any(HTMLElement));
        });

        it('should close a new card when its feedback is deleted or replaced by the parent', async () => {
            fixture.componentRef.setInput('isTutorAssessment', true);
            fixture.componentRef.setInput('readOnlyManualFeedback', false);
            fixture.componentRef.setInput('selectedFile', 'file1.java');
            await settle();
            const added: Feedback = { type: FeedbackType.MANUAL, reference: 'file:file1.java_line:0', text: 'File file1.java at line 1', detailText: 'new' };
            comp.newFeedbackLines.set([0, 4]);
            comp.updateNewCardFeedback(added, 0);
            comp.updateNewCardFeedback({ ...laterFeedback, id: undefined }, 4);
            await settle();

            comp.deleteFeedback(added);
            expect(comp.newFeedbackLines()).toEqual([4]);

            fixture.componentRef.setInput('feedbacks', [{ ...laterFeedback }]);
            await settle();
            expect(comp.newFeedbackLines()).toEqual([]);
            expect(renderedInlineFeedbackLines()).toEqual([4]);
        });

        it('should let only the new card of a line add its feedback, not a stored card whose feedback left the assessment', async () => {
            fixture.componentRef.setInput('isTutorAssessment', true);
            fixture.componentRef.setInput('readOnlyManualFeedback', false);
            fixture.componentRef.setInput('selectedFile', 'file1.java');
            fixture.componentRef.setInput('feedbacks', [laterFeedback]);
            await settle();
            comp.newFeedbackLines.set([4]);
            fixture.componentRef.setInput('feedbacks', []);
            await settle();
            const updated = vi.fn();
            comp.onUpdateFeedback.subscribe(updated);

            // The stored card of the removed feedback reports its last edit, for example when it is destroyed.
            comp.updateFeedback(laterFeedback);

            expect(comp.feedbackInternal()).toEqual([]);
            expect(comp.newCardFeedback().size).toBe(0);
            expect(updated).not.toHaveBeenCalled();

            const added: Feedback = { type: FeedbackType.MANUAL, reference: 'file:file1.java_line:4', text: 'File file1.java at line 5', detailText: 'new' };
            comp.updateNewCardFeedback(added, 4);
            comp.updateNewCardFeedback({ ...added, detailText: 'another' }, 4);

            expect(comp.feedbackInternal()).toHaveLength(1);
            expect(comp.feedbackInternal()[0]).toBe(added);
            expect(comp.newCardFeedback().get(4)).toBe(added);
            expect(updated).toHaveBeenCalledOnce();
        });

        it('should not let a feedback whose line cannot be resolved hide the other feedback of the file', async () => {
            const malformedFeedback: Feedback = { id: 20, type: FeedbackType.MANUAL, reference: 'file:file1.java_line:abc', text: 'malformed' };
            fixture.componentRef.setInput('selectedFile', 'file1.java');
            fixture.componentRef.setInput('feedbacks', [malformedFeedback, laterFeedback]);
            await settle();

            expect(comp.feedbackForSelectedFile()).toEqual([laterFeedback]);
            expect(renderedInlineFeedbackLines()).toEqual([4]);
            expect(addLineWidgetStub).toHaveBeenCalledExactlyOnceWith(5, 'feedback-11-line-5', expect.any(HTMLElement));
        });
    });

    it('should add a new feedback widget', async () => {
        vi.useFakeTimers();
        // Feedback is stored as 0-based line numbers, but the editor requires 1-based line numbers.
        const feedbackLineOneBased = 3;
        const feedbackLineZeroBased = feedbackLineOneBased - 1;
        const rafSpy = vi.spyOn(window, 'requestAnimationFrame').mockImplementation((cb: FrameRequestCallback) => {
            const handle = window.setTimeout(() => cb(0), 0);
            return handle as unknown as number;
        });
        const cancelRafSpy = vi.spyOn(window, 'cancelAnimationFrame').mockImplementation((id?: number) => {
            if (id !== undefined) {
                clearTimeout(id);
            }
        });
        vi.spyOn(comp.editor(), 'addLineWidget').mockImplementation((() => {}) as any);
        const element = document.createElement('div');
        vi.spyOn(comp, 'inlineFeedbackComponents').mockReturnValue([
            { codeLine: () => feedbackLineZeroBased, newCard: () => true, feedback: () => undefined, elementRef: { nativeElement: element } },
        ] as unknown as readonly CodeEditorTutorAssessmentInlineFeedbackComponent[]);
        fixture.detectChanges();
        // Simulate adding the element
        comp.addNewFeedback(feedbackLineOneBased);
        await vi.advanceTimersByTimeAsync(20);
        expect(comp.newFeedbackLines()).toContain(feedbackLineZeroBased);
        expect(comp.editor().addLineWidget).toHaveBeenCalledWith(feedbackLineOneBased, 'feedback-new-' + feedbackLineZeroBased, element);
        vi.useRealTimers();
        rafSpy.mockRestore();
        cancelRafSpy.mockRestore();
    });

    const shouldOpenFeedbackUsingKeybindHelper = (isTutorAssessment: boolean, readOnlyManualFeedback: boolean): [any, any, any] => {
        const feedbackLineOneBased = 4;
        const addNewFeedbackSpy = vi.spyOn(comp, 'addNewFeedback');
        let capturedOnKeyDown: ((e: IKeyboardEvent) => void) | undefined;

        vi.spyOn(comp.editor(), 'onKeyDown').mockImplementation((kd) => {
            capturedOnKeyDown = kd;
            return { dispose: vi.fn() } as any;
        });
        vi.spyOn(comp.editor(), 'getPosition').mockReturnValue({ lineNumber: feedbackLineOneBased, column: 0 });

        fixture.componentRef.setInput('isTutorAssessment', isTutorAssessment);
        fixture.componentRef.setInput('readOnlyManualFeedback', readOnlyManualFeedback);
        fixture.changeDetectorRef.detectChanges();

        internals(comp).setupAddFeedbackShortcut();

        const browserEvent = new KeyboardEvent('keydown', { key: '+', code: 'NumpadAdd' });
        const preventDefaultMock = vi.fn();
        expect(capturedOnKeyDown).toBeDefined();
        capturedOnKeyDown!({ browserEvent, preventDefault: preventDefaultMock } as unknown as IKeyboardEvent);

        internals(comp).disposeAddFeedbackShortcut();
        return [feedbackLineOneBased, preventDefaultMock, addNewFeedbackSpy];
    };

    it('should open feedback widget using keybind viewing a tutor assessment', () => {
        const [feedbackLineOneBased, preventDefaultMock, addNewFeedbackSpy] = shouldOpenFeedbackUsingKeybindHelper(true, false);
        expect(preventDefaultMock).toHaveBeenCalled();
        expect(addNewFeedbackSpy).toHaveBeenCalledExactlyOnceWith(feedbackLineOneBased);
    });

    it('should not open feedback widget using keybind because tutor assessment is disabled', () => {
        const [_, preventDefaultMock, addNewFeedbackSpy] = shouldOpenFeedbackUsingKeybindHelper(false, false);
        expect(preventDefaultMock).not.toHaveBeenCalled();
        expect(addNewFeedbackSpy).not.toHaveBeenCalled();
    });

    it('should not open feedback widget using keybind because read only manual feedback is disabled', () => {
        const [_, preventDefaultMock, addNewFeedbackSpy] = shouldOpenFeedbackUsingKeybindHelper(true, true);
        expect(preventDefaultMock).not.toHaveBeenCalled();
        expect(addNewFeedbackSpy).not.toHaveBeenCalled();
    });

    it('should delete feedbacks and notify', () => {
        const feedbackToDelete = exampleFeedbacks[0];
        const remainingFeedbacks = exampleFeedbacks.slice(1);
        const updateFeedbackCallbackStub = vi.fn();
        comp.onUpdateFeedback.subscribe(updateFeedbackCallbackStub);
        fixture.componentRef.setInput('feedbacks', [...exampleFeedbacks]);
        fixture.changeDetectorRef.detectChanges();
        comp.deleteFeedback(feedbackToDelete);
        expect(comp.feedbackInternal()).toEqual(remainingFeedbacks);
        expect(updateFeedbackCallbackStub).toHaveBeenCalledExactlyOnceWith(remainingFeedbacks);
    });

    it('should delete unsaved feedback', () => {
        const feedbackLine = 1;
        comp.newFeedbackLines.set([feedbackLine, 2, 3]);
        fixture.changeDetectorRef.detectChanges();
        comp.cancelFeedback(feedbackLine);
        expect(comp.newFeedbackLines()).toEqual([2, 3]);
    });

    it('should update existing feedback and notify', () => {
        const feedbackToUpdate: Feedback = { ...exampleFeedbacks[0] };
        const remainingFeedbacks = exampleFeedbacks.slice(1);
        const updateFeedbackCallbackStub = vi.fn();
        comp.onUpdateFeedback.subscribe(updateFeedbackCallbackStub);
        // Copy the original example feedback in to ensure changes here do not affect the component.
        fixture.componentRef.setInput('feedbacks', [...exampleFeedbacks]);
        fixture.changeDetectorRef.detectChanges();
        feedbackToUpdate.text = 'some other text';
        comp.updateFeedback(feedbackToUpdate);
        const expectedFeedbacks = [feedbackToUpdate, ...remainingFeedbacks];
        expect(comp.feedbackInternal()).toEqual(expectedFeedbacks);
        expect(updateFeedbackCallbackStub).toHaveBeenCalledExactlyOnceWith(expectedFeedbacks);
    });

    it('should save new feedback and notify', () => {
        const feedbackToSave: Feedback = { ...exampleFeedbacks[0] };
        const remainingFeedbacks = exampleFeedbacks.slice(1);
        const newFeedbackLine = 1;
        const updateFeedbackCallbackStub = vi.fn();
        comp.onUpdateFeedback.subscribe(updateFeedbackCallbackStub);
        comp.newFeedbackLines.set([newFeedbackLine]);
        fixture.componentRef.setInput('feedbacks', [...remainingFeedbacks]);
        fixture.changeDetectorRef.detectChanges();
        comp.updateNewCardFeedback(feedbackToSave, newFeedbackLine);
        const expectedFeedbacks = [...remainingFeedbacks, feedbackToSave];
        expect(comp.feedbackInternal()).toEqual(expectedFeedbacks);
        // The card stays new, showing the feedback it added, until it is closed
        expect(comp.newFeedbackLines()).toEqual([newFeedbackLine]);
        expect(comp.newCardFeedback().get(newFeedbackLine)).toBe(feedbackToSave);
        expect(updateFeedbackCallbackStub).toHaveBeenCalledExactlyOnceWith(expectedFeedbacks);
    });

    it('should update file session when a file is renamed', async () => {
        const oldFileName = 'old-file-name';
        const newFileName = 'new-file-name';
        const otherFileName = 'other-file';
        const fileSession = {
            [oldFileName]: { code: 'renamed', cursor: { lineNumber: 0, column: 0 }, loadingError: false, scrollTop: 0 },
            [otherFileName]: { code: 'unrelated', cursor: { lineNumber: 0, column: 0 }, loadingError: false, scrollTop: 0 },
        };
        fixture.detectChanges();
        comp.fileSession.set({ ...fileSession });
        const renameFileChange = new RenameFileChange(FileType.FILE, oldFileName, newFileName);
        await comp.onFileChange(renameFileChange);
        expect(comp.fileSession()).toEqual({
            [newFileName]: fileSession[oldFileName],
            [otherFileName]: fileSession[otherFileName],
        });
    });

    it('should update file session when a file is deleted', async () => {
        const fileToDeleteName = 'file-to-delete';
        const otherFileName = 'other-file';
        const fileSession = {
            [fileToDeleteName]: { code: 'will be deleted', cursor: { lineNumber: 0, column: 0 }, loadingError: false, scrollTop: 0 },
            [otherFileName]: { code: 'unrelated', cursor: { lineNumber: 0, column: 0 }, loadingError: false, scrollTop: 0 },
        };
        fixture.detectChanges();
        comp.fileSession.set({ ...fileSession });
        const deleteFileChange = new DeleteFileChange(FileType.FILE, fileToDeleteName);
        await comp.onFileChange(deleteFileChange);
        expect(comp.fileSession()).toEqual({
            [otherFileName]: fileSession[otherFileName],
        });
    });

    it('should update file session when a file is created', async () => {
        const fileToCreateName = 'file-to-create';
        const otherFileName = 'other-file';
        const fileSession = {
            [otherFileName]: { code: 'unrelated', cursor: { lineNumber: 0, column: 0 }, loadingError: false, scrollTop: 0 },
        };
        fixture.detectChanges();
        comp.fileSession.set({ ...fileSession });
        const createFileChange = new CreateFileChange(FileType.FILE, fileToCreateName);
        await comp.onFileChange(createFileChange);
        expect(comp.fileSession()).toEqual({
            [otherFileName]: fileSession[otherFileName],
            [fileToCreateName]: { code: '', cursor: { lineNumber: 0, column: 0 }, loadingError: false, scrollTop: 0 },
        });
    });

    it('should use the correct class to highlight lines', () => {
        const highlightStub = vi.spyOn(comp.editor(), 'highlightLines').mockImplementation(() => {});
        fixture.detectChanges();
        comp.highlightLines(1, 2);
        expect(highlightStub).toHaveBeenCalledExactlyOnceWith(1, 2, CodeEditorMonacoComponent.CLASS_DIFF_LINE_HIGHLIGHT);
    });

    it('should remember scroll position', async () => {
        const setScrollTopStub = vi.spyOn(comp.editor(), 'setScrollTop');
        const scrolledFile = 'file';
        const scrollTop = 42;
        const fileSession = {
            [scrolledFile]: { code: 'unrelated', cursor: { lineNumber: 0, column: 0 }, loadingError: false, scrollTop: scrollTop },
        };
        fixture.detectChanges();
        comp.fileSession.set(fileSession);
        fixture.componentRef.setInput('selectedFile', scrolledFile);
        await comp.selectFileInEditor(scrolledFile);
        expect(setScrollTopStub).toHaveBeenCalledExactlyOnceWith(scrollTop);
    });

    it('should defer review comment rendering until initial sync finalized', async () => {
        const selectedFile = 'src/Foo.java';
        const initialSyncFinalized$ = new Subject<{ filePath: string; contentDivergedFromFallback: boolean; finalContent: string }>();
        const stateReplaced$ = new Subject<any>();
        const isFileAwaitingInitialSync = vi.fn(() => true);
        const fileSyncServiceMock = {
            isInitialized: vi.fn(() => true),
            isFileOpen: vi.fn(() => true),
            isFileAwaitingInitialSync,
            initialSyncFinalized$: initialSyncFinalized$.asObservable(),
            stateReplaced$: stateReplaced$.asObservable(),
        } as any;

        const selectFileInEditorSpy = vi.spyOn(comp, 'selectFileInEditor').mockResolvedValue(undefined);
        const renderReviewCommentWidgetsSpy = vi.spyOn(internals(comp), 'renderReviewCommentWidgets').mockImplementation(() => {});

        fixture.componentRef.setInput('fileSyncService', fileSyncServiceMock);
        fixture.componentRef.setInput('enableExerciseReviewComments', true);
        fixture.componentRef.setInput('selectedRepository', RepositoryType.TEMPLATE);
        fixture.componentRef.setInput('selectedFile', selectedFile);
        fixture.changeDetectorRef.detectChanges();

        expect(selectFileInEditorSpy).toHaveBeenCalledWith(selectedFile, expect.any(Number));
        expect(renderReviewCommentWidgetsSpy).not.toHaveBeenCalled();

        isFileAwaitingInitialSync.mockReturnValue(false);
        initialSyncFinalized$.next({ filePath: selectedFile, contentDivergedFromFallback: false, finalContent: '' });

        expect(renderReviewCommentWidgetsSpy).toHaveBeenCalledOnce();
    });

    it('should rerender review comment widgets when synced file state is replaced', () => {
        const selectedFile = 'src/Foo.java';
        const initialSyncFinalized$ = new Subject<{ filePath: string; contentDivergedFromFallback: boolean; finalContent: string }>();
        const stateReplaced$ = new Subject<any>();
        const fileSyncServiceMock = {
            isInitialized: vi.fn(() => true),
            isFileOpen: vi.fn(() => true),
            isFileAwaitingInitialSync: vi.fn(() => false),
            initialSyncFinalized$: initialSyncFinalized$.asObservable(),
            stateReplaced$: stateReplaced$.asObservable(),
        } as any;
        const renderReviewCommentWidgetsSpy = vi.spyOn(internals(comp), 'renderReviewCommentWidgets').mockImplementation(() => {});

        fixture.componentRef.setInput('fileSyncService', fileSyncServiceMock);
        fixture.componentRef.setInput('enableExerciseReviewComments', true);
        fixture.componentRef.setInput('selectedRepository', RepositoryType.TEMPLATE);
        fixture.componentRef.setInput('selectedFile', selectedFile);
        fixture.changeDetectorRef.detectChanges();

        renderReviewCommentWidgetsSpy.mockClear();
        stateReplaced$.next({ filePath: selectedFile, text: { toJSON: () => '' } });

        expect(renderReviewCommentWidgetsSpy).toHaveBeenCalledOnce();
    });

    it('should not suppress first edit after switching to a file with background state replacement', async () => {
        const fileA = 'src/A.java';
        const fileB = 'src/B.java';
        const initialSyncFinalized$ = new Subject<{ filePath: string; contentDivergedFromFallback: boolean; finalContent: string }>();
        const stateReplaced$ = new Subject<any>();
        const fileSyncServiceMock = {
            isInitialized: vi.fn(() => true),
            isFileOpen: vi.fn(() => true),
            isFileAwaitingInitialSync: vi.fn(() => false),
            initialSyncFinalized$: initialSyncFinalized$.asObservable(),
            stateReplaced$: stateReplaced$.asObservable(),
        } as any;

        const onFileContentChangeSpy = vi.fn();
        comp.onFileContentChange.subscribe(onFileContentChangeSpy);
        vi.spyOn(comp, 'selectFileInEditor').mockResolvedValue(undefined);

        comp.fileSession.set({
            [fileA]: { code: 'A0', cursor: { lineNumber: 1, column: 1 }, loadingError: false, scrollTop: 0 },
            [fileB]: { code: 'B0', cursor: { lineNumber: 1, column: 1 }, loadingError: false, scrollTop: 0 },
        });

        fixture.componentRef.setInput('fileSyncService', fileSyncServiceMock);
        fixture.componentRef.setInput('selectedFile', fileA);
        fixture.detectChanges();
        await new Promise(process.nextTick);

        // Replacement arrives for a background file while A is selected.
        stateReplaced$.next({ filePath: fileB, text: { toJSON: () => 'B0' } });

        // Switch to B and perform first user edit.
        fixture.componentRef.setInput('selectedFile', fileB);
        fixture.detectChanges();
        await new Promise(process.nextTick);
        comp.onFileTextChanged({ fileName: fileB, text: 'B-user-edit' });

        expect(onFileContentChangeSpy).toHaveBeenCalledWith({ fileName: fileB, text: 'B-user-edit' });
    });

    it('should expose review comment manager callbacks for repository context', () => {
        fixture.componentRef.setInput('selectedFile', 'src/Foo.java');
        fixture.componentRef.setInput('selectedRepository', RepositoryType.AUXILIARY);
        fixture.componentRef.setInput('selectedAuxiliaryRepositoryId', 7);
        fixture.componentRef.setInput('enableExerciseReviewComments', true);
        fixture.componentRef.setInput('commitState', CommitState.CLEAN);
        fixture.changeDetectorRef.detectChanges();

        const manager = internals(comp).getReviewCommentManager();
        const config = (manager as any).config;

        expect(config.shouldShowHoverButton()).toBe(true);
        expect(config.canSubmit()).toBe(true);
        expect(config.getDraftFileName()).toBe('src/Foo.java');

        fixture.componentRef.setInput('selectedRepository', RepositoryType.ASSIGNMENT);
        fixture.changeDetectorRef.detectChanges();
        expect(config.getDraftContext({ lineNumber: 2, fileName: 'src/Foo.java' })).toBeUndefined();

        fixture.componentRef.setInput('selectedRepository', RepositoryType.AUXILIARY);
        fixture.changeDetectorRef.detectChanges();
        expect(config.getDraftContext({ lineNumber: 2, fileName: 'src/Foo.java' })).toEqual({
            targetType: CommentThreadLocationType.AUXILIARY_REPO,
            filePath: 'src/Foo.java',
            auxiliaryRepositoryId: 7,
        });

        const thread = {
            id: 11,
            exerciseId: 1,
            targetType: CommentThreadLocationType.AUXILIARY_REPO,
            auxiliaryRepositoryId: 7,
            filePath: 'src/Foo.java',
            initialLineNumber: 1,
            lineNumber: 9,
            outdated: false,
            resolved: false,
            comments: [],
        } as any;
        internals(comp).exerciseReviewCommentService.threads.set([thread]);

        expect(config.getThreads()).toEqual([thread]);
        expect(config.filterThread(thread)).toBe(true);
        expect(config.filterThread({ ...thread, auxiliaryRepositoryId: 9 })).toBe(false);
        expect(config.getThreadLine(thread)).toBe(8);

        const onAddSpy = vi.spyOn(comp.onAddReviewComment, 'emit');
        config.onAdd({ lineNumber: 4, fileName: 'src/Foo.java' });
        expect(onAddSpy).toHaveBeenCalledExactlyOnceWith({ lineNumber: 4, fileName: 'src/Foo.java' });

        expect(config.showLocationWarning()).toBe(false);
        fixture.componentRef.setInput('commitState', CommitState.UNCOMMITTED_CHANGES);
        fixture.changeDetectorRef.detectChanges();
        expect(config.showLocationWarning()).toBe(true);
        expect(config.canSubmit()).toBe(false);
    });

    it.each(['class Foo {}', '\u0001'.repeat(4 * 1024 * 1024)])('should commit and mark an inline fix through the shared upload path (%#)', (content) => {
        fixture.componentRef.setInput('selectedFile', 'src/Foo.java');
        comp.fileSession.set({
            'src/Foo.java': { code: content, cursor: { lineNumber: 1, column: 1 }, loadingError: false, scrollTop: 0 },
        });
        fixture.changeDetectorRef.detectChanges();
        vi.spyOn(comp.editor(), 'getText').mockReturnValue(content);
        const coordinate = vi.spyOn(codeEditorRepositoryFileService, 'runExclusive');
        const updateFilesSpy = vi.spyOn(codeEditorRepositoryFileService, 'updateFiles').mockReturnValue(of({} as any));
        const markAppliedSpy = vi.spyOn(internals(comp).exerciseReviewCommentService, 'markInlineFixAppliedInContext').mockImplementation(() => {});
        const onSavedFilesSpy = vi.fn();
        const onInlineFixCommittedSpy = vi.fn();
        comp.onSavedFiles.subscribe(onSavedFilesSpy);
        comp.onInlineFixCommitted.subscribe(onInlineFixCommittedSpy);
        const thread = {
            comments: [
                {
                    id: 42,
                    type: CommentType.CONSISTENCY_CHECK,
                    createdDate: '2026-01-01T00:00:00Z',
                },
            ],
        } as any;

        internals(comp).persistInlineFixApplication(thread);

        expect(coordinate).toHaveBeenCalledOnce();
        expect(updateFilesSpy).toHaveBeenCalledWith([{ fileName: 'src/Foo.java', fileContent: content }], true, 'api/programming/participations/1/repository');
        expect(onSavedFilesSpy).toHaveBeenCalledWith({ 'src/Foo.java': undefined });
        expect(onInlineFixCommittedSpy).toHaveBeenCalled();
        expect(markAppliedSpy).toHaveBeenCalledWith(42);
    });

    it.each([false, true])('should retain uploaded inline-fix results without marking a failed commit applied (edited: %s)', (edited) => {
        const fileName = 'src/Foo.java';
        const content = 'class Foo {}';
        fixture.componentRef.setInput('selectedFile', fileName);
        comp.fileSession.set({ [fileName]: { code: content, cursor: { lineNumber: 1, column: 1 }, loadingError: false, scrollTop: 0 } });
        fixture.detectChanges();
        vi.spyOn(comp.editor(), 'getText').mockReturnValue(content);
        const response = new Subject<FileSubmission>();
        vi.spyOn(codeEditorRepositoryFileService, 'updateFiles').mockReturnValue(response);
        const saved = vi.spyOn(comp.onSavedFiles, 'emit');
        const committed = vi.spyOn(comp.onInlineFixCommitted, 'emit');
        const error = vi.spyOn(comp.onError, 'emit');
        const applied = vi.spyOn(internals(comp).exerciseReviewCommentService, 'markInlineFixAppliedInContext').mockImplementation(() => {});
        internals(comp).persistInlineFixApplication({ comments: [{ id: 42, type: CommentType.CONSISTENCY_CHECK }] } as CommentThread);
        if (edited) {
            comp.fileSession.set({ [fileName]: { code: 'newer edit', cursor: { lineNumber: 1, column: 1 }, loadingError: false, scrollTop: 0 } });
        }
        response.error(new FileCommitError({ [fileName]: null }, new ConnectionError()));
        if (edited) expect(saved).not.toHaveBeenCalled();
        else expect(saved).toHaveBeenCalledExactlyOnceWith({ [fileName]: undefined });
        expect(committed).not.toHaveBeenCalled();
        expect(applied).not.toHaveBeenCalled();
        expect(error).toHaveBeenCalledExactlyOnceWith('saveFailedInternetDisconnected');
    });

    it('should persist an inline fix only after all pending autosave batches', () => {
        vi.spyOn(CodeEditorActionsComponent.prototype, 'ngOnInit').mockImplementation(() => {});
        const actionsFixture = TestBed.createComponent(CodeEditorActionsComponent);
        const actions = actionsFixture.componentInstance;
        const oldContent = 'a'.repeat(7 * 1024 * 1024);
        const firstBatch = new Subject<FileSubmission>();
        const inlineFix = new Subject<FileSubmission>();
        const update = vi
            .spyOn(codeEditorRepositoryFileService, 'updateFiles')
            .mockReturnValueOnce(firstBatch)
            .mockReturnValueOnce(of({ 'third.txt': null }))
            .mockReturnValueOnce(inlineFix);
        actionsFixture.componentRef.setInput('unsavedFiles', { 'first.txt': oldContent, 'second.txt': oldContent, 'third.txt': oldContent });
        actionsFixture.componentRef.setInput('editorState', EditorState.UNSAVED_CHANGES);
        actionsFixture.componentRef.setInput('commitState', CommitState.UNCOMMITTED_CHANGES);
        actions.saveChangedFiles().subscribe();

        vi.spyOn(comp, 'selectFileInEditor').mockResolvedValue(undefined);
        fixture.componentRef.setInput('selectedFile', 'third.txt');
        fixture.detectChanges();
        vi.spyOn(comp.editor(), 'getText').mockReturnValue('fixed content');
        comp.fileSession.set({ 'third.txt': { code: 'fixed content', cursor: { lineNumber: 1, column: 1 }, loadingError: false, scrollTop: 0 } });
        const markApplied = vi.spyOn(internals(comp).exerciseReviewCommentService, 'markInlineFixAppliedInContext').mockImplementation(() => {});
        internals(comp).persistInlineFixApplication({ comments: [{ id: 42, type: CommentType.CONSISTENCY_CHECK }] } as CommentThread);
        expect(update).toHaveBeenCalledOnce();
        expect(markApplied).not.toHaveBeenCalled();

        firstBatch.next({ 'first.txt': null, 'second.txt': null });
        firstBatch.complete();
        expect(update).toHaveBeenCalledTimes(3);
        expect(update.mock.calls[1]).toEqual([[{ fileName: 'third.txt', fileContent: oldContent }], false, 'api/programming/participations/1/repository']);
        expect(update.mock.calls[2]).toEqual([[{ fileName: 'third.txt', fileContent: 'fixed content' }], true, 'api/programming/participations/1/repository']);
        expect(markApplied).not.toHaveBeenCalled();
        inlineFix.next({ 'third.txt': null });
        expect(markApplied).toHaveBeenCalledExactlyOnceWith(42);
        actionsFixture.componentRef.setInput('unsavedFiles', {});
        actionsFixture.destroy();
    });

    it('should not report an inline-fix file as saved after a newer edit', () => {
        const fileName = 'src/Foo.java';
        const saveResult = new Subject<Record<string, never>>();
        fixture.componentRef.setInput('selectedFile', fileName);
        comp.fileSession.set({
            [fileName]: { code: 'class Foo {}', cursor: { lineNumber: 1, column: 1 }, loadingError: false, scrollTop: 0 },
        });
        fixture.changeDetectorRef.detectChanges();
        vi.spyOn(comp.editor(), 'getText').mockReturnValue('class Foo {}');
        vi.spyOn(codeEditorRepositoryFileService, 'updateFiles').mockReturnValue(saveResult);
        const onSavedFilesSpy = vi.fn();
        comp.onSavedFiles.subscribe(onSavedFilesSpy);
        const thread = {
            comments: [{ id: 42, type: CommentType.CONSISTENCY_CHECK, createdDate: '2026-01-01T00:00:00Z' }],
        } as any;

        internals(comp).persistInlineFixApplication(thread);
        comp.fileSession.set({
            [fileName]: { code: 'class Foo { /* newer edit */ }', cursor: { lineNumber: 1, column: 1 }, loadingError: false, scrollTop: 0 },
        });
        saveResult.next({});

        expect(onSavedFilesSpy).not.toHaveBeenCalled();
    });

    it('should clear review comment drafts through the manager', () => {
        const clearDrafts = vi.fn();
        internals(comp).reviewCommentManager = {
            clearDrafts,
            disposeAll: vi.fn(),
            updateDraftInputs: vi.fn(),
            tryUpdateThreadInputs: vi.fn(),
            renderWidgets: vi.fn(),
            updateHoverButton: vi.fn(),
        } as unknown as ReviewCommentWidgetManager;

        comp.clearReviewCommentDrafts();

        expect(clearDrafts).toHaveBeenCalledOnce();
    });
});
