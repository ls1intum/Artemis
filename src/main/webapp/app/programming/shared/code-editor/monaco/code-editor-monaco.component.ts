import {
    ChangeDetectionStrategy,
    Component,
    Injector,
    OnDestroy,
    ViewContainerRef,
    ViewEncapsulation,
    afterNextRender,
    computed,
    effect,
    inject,
    input,
    linkedSignal,
    output,
    signal,
    untracked,
    viewChild,
    viewChildren,
} from '@angular/core';
import { DOCUMENT } from '@angular/common';
import { HttpErrorResponse } from '@angular/common/http';
import { RepositoryFileService } from 'app/programming/shared/services/repository.service';
import { MonacoEditorComponent } from 'app/editor/monaco-editor/monaco-editor.component';
import { LocalStorageService } from 'app/foundation/service/local-storage.service';
import { Subscription, firstValueFrom, take, timeout } from 'rxjs';
import { GradingCriterion } from 'app/exercise/structured-grading-criterion/grading-criterion.model';
import { Feedback } from 'app/assessment/shared/entities/feedback.model';
import { Course } from 'app/course/shared/entities/course.model';
import { CodeEditorTutorAssessmentInlineFeedbackComponent } from 'app/programming/manage/assess/code-editor-tutor-assessment-inline-feedback/code-editor-tutor-assessment-inline-feedback.component';
import { fromPairs, pickBy } from 'lodash-es';
import { MonacoEditorLineHighlight } from 'app/editor/monaco-editor/model/monaco-editor-line-highlight.model';
import { Disposable } from 'app/editor/monaco-editor/model/actions/monaco-editor.util';
import { FileTypeService } from 'app/programming/shared/services/file-type.service';
import { EditorPosition } from 'app/editor/monaco-editor/model/actions/monaco-editor.util';
import { CodeEditorHeaderComponent } from 'app/programming/manage/code-editor/header/code-editor-header.component';
import { TranslateDirective } from 'app/foundation/language/translate.directive';
import { CodeEditorRepositoryFileService, ConnectionError } from 'app/programming/shared/code-editor/services/code-editor-repository.service';
import { CommitState, CreateFileChange, DeleteFileChange, EditorState, FileChange, FileType, RenameFileChange, RepositoryType } from '../model/code-editor.model';
import { CodeEditorFileService } from 'app/programming/shared/code-editor/services/code-editor-file.service';
import { ReviewCommentWidgetManager } from 'app/exercise/review/review-comment-widget-manager';
import { ExerciseReviewCommentService } from 'app/exercise/review/exercise-review-comment.service';
import { CommentThread, ReviewThreadLocation } from 'app/exercise/shared/entities/review/comment-thread.model';
import {
    getFirstCommentByCreatedDateThenId,
    isReviewCommentsSupportedRepository,
    mapRepositoryToThreadLocationType,
    matchesSelectedRepository,
} from 'app/exercise/review/review-comment-utils';
import { CommentType } from 'app/exercise/shared/entities/review/comment.model';
import { CodeEditorFileSyncService } from 'app/exercise/synchronization/services/code-editor-file-sync.service';
import { parseJson } from 'app/foundation/util/json.util';
import { cloneWith } from 'app/foundation/util/deep-clone.util';

type FileSession = { [fileName: string]: { code: string; cursor: EditorPosition; scrollTop: number; loadingError: boolean } };
export type Annotation = { fileName: string; row: number; column: number; text: string; type: string; timestamp: number; hash?: string };
@Component({
    selector: 'jhi-code-editor-monaco',
    templateUrl: './code-editor-monaco.component.html',
    styleUrls: ['./code-editor-monaco.component.css'],
    encapsulation: ViewEncapsulation.None,
    imports: [MonacoEditorComponent, CodeEditorHeaderComponent, CodeEditorTutorAssessmentInlineFeedbackComponent, TranslateDirective],
    providers: [RepositoryFileService],
    changeDetection: ChangeDetectionStrategy.OnPush,
})
export class CodeEditorMonacoComponent implements OnDestroy {
    static readonly CLASS_DIFF_LINE_HIGHLIGHT = 'monaco-diff-line-highlight';
    static readonly CLASS_FEEDBACK_HOVER_BUTTON = 'monaco-add-feedback-button';
    static readonly CLASS_FEEDBACK_RANGE_MARGIN = 'monaco-feedback-range-margin';
    private static readonly FEEDBACK_RANGE_HIGHLIGHT_PREFIX = 'feedback-range-';
    static readonly CLASS_REVIEW_COMMENT_HOVER_BUTTON = 'monaco-add-review-comment-button';
    static readonly FILE_TIMEOUT = 10000;
    private readonly repositoryFileService = inject(CodeEditorRepositoryFileService);
    private readonly fileService = inject(CodeEditorFileService);
    private readonly localStorageService = inject(LocalStorageService);
    private readonly fileTypeService = inject(FileTypeService);
    private readonly injector = inject(Injector);
    private readonly viewContainerRef = inject(ViewContainerRef);
    private readonly exerciseReviewCommentService = inject(ExerciseReviewCommentService);
    private readonly document = inject(DOCUMENT);

    protected readonly Feedback = Feedback;
    protected readonly CommitState = CommitState;

    readonly editor = viewChild.required<MonacoEditorComponent>('editor');
    readonly inlineFeedbackComponents = viewChildren(CodeEditorTutorAssessmentInlineFeedbackComponent);
    readonly commitState = input.required<CommitState>();
    readonly editorState = input.required<EditorState>();
    readonly course = input<Course>();
    readonly feedbacks = input<Feedback[]>([]);
    readonly readOnlyManualFeedback = input<boolean>(false);
    readonly highlightDifferences = input<boolean>(false);
    readonly isTutorAssessment = input<boolean>(false);
    /** The full hash of the commit to show. If set, files are read from exactly this commit instead of the working copy on the server. */
    readonly commitId = input<string | undefined>(undefined);
    readonly disableActions = input<boolean>(false);
    readonly selectedFile = input<string>();
    readonly gradingCriteria = input<GradingCriterion[]>([]);
    readonly selectedRepository = input<RepositoryType>();
    readonly sessionId = input.required<number | string>();
    readonly buildAnnotations = input<Annotation[]>([]);
    readonly enableExerciseReviewComments = input<boolean>(false);
    readonly selectedAuxiliaryRepositoryId = input<number | undefined>();
    readonly fileSyncService = input<CodeEditorFileSyncService | undefined>();
    readonly secondaryHeader = input<boolean>(false);

    readonly onError = output<string>();
    readonly onFileContentChange = output<{ fileName: string; text: string }>();
    readonly onUpdateFeedback = output<Feedback[]>();
    readonly onFileLoad = output<string>();
    readonly onHighlightLines = output<MonacoEditorLineHighlight[]>();
    readonly onAddReviewComment = output<{ lineNumber: number; fileName: string }>();
    readonly onNavigateToReviewCommentLocation = output<ReviewThreadLocation>();
    readonly onSavedFiles = output<{ [fileName: string]: string | undefined }>();
    readonly onInlineFixCommitted = output<void>();
    readonly onEditorLoaded = output<void>();

    readonly loadingCount = signal<number>(0);
    readonly newFeedbackLines = signal<number[]>([]);
    /**
     * The last line (0-based) of each new card that references more than its start line, keyed by its start line in
     * {@link newFeedbackLines}. Written together with that signal, so the template reads it in step.
     */
    private readonly newFeedbackLineEnds = new Map<number, number>();
    /**
     * The feedback a new card added to the assessment with its first change, by line. The card stays among the new cards
     * until it is closed, so it keeps its component and the field the tutor is typing in.
     */
    readonly newCardFeedback = signal<ReadonlyMap<number, Feedback>>(new Map());
    readonly binaryFileSelected = signal<boolean>(false);
    readonly imagePreviewUrl = signal<string | undefined>(undefined);
    readonly imagePreviewError = signal<boolean>(false);
    readonly fileSession = signal<FileSession>({});
    readonly selectedFileAwaitingInitialSync = signal<boolean>(false);
    readonly editorLocked = computed<boolean>(
        () =>
            this.disableActions() ||
            this.isTutorAssessment() ||
            this.commitState() === CommitState.CONFLICT ||
            !this.selectedFile() ||
            !!this.fileSession()[this.selectedFile()!]?.loadingError ||
            this.selectedFileAwaitingInitialSync(),
    );

    readonly feedbackInternal = linkedSignal<Feedback[]>(() => this.feedbacks());
    private readonly feedbackWidgetKeys = new WeakMap<Feedback, string>();
    private nextFeedbackWidgetKey = 0;

    /** Feedback without a database ID still needs a distinct card and widget, even on the same line. */
    protected getFeedbackKey(feedback: Feedback): string {
        let key = this.feedbackWidgetKeys.get(feedback);
        if (!key) {
            key = feedback.id !== undefined ? 'feedback-' + feedback.id : 'feedback-unsaved-' + this.nextFeedbackWidgetKey++;
            this.feedbackWidgetKeys.set(feedback, key);
        }
        return key;
    }

    // Lazy manager creation must invalidate draft checks made before it exists.
    private readonly reviewCommentManagerValue = signal<ReviewCommentWidgetManager | undefined>(undefined);

    private get reviewCommentManager(): ReviewCommentWidgetManager | undefined {
        return this.reviewCommentManagerValue();
    }

    private set reviewCommentManager(manager: ReviewCommentWidgetManager | undefined) {
        this.reviewCommentManagerValue.set(manager);
    }

    /**
     * The feedback objects themselves (same references as in {@link feedbackInternal}, not clones) - the template
     * derives `line` per item via {@link getFeedbackLine} instead of baking it into a copy. Cloning here would hand
     * the inline feedback editor a new `feedback` object identity on every keystroke (this recomputes on every
     * `feedbackInternal` write, i.e. on every character typed once a feedback commits live instead of on save).
     */
    readonly feedbackForSelectedFile = computed<Feedback[]>(() => this.filterFeedbackForSelectedFile(this.feedbackInternal()));

    /** The feedback of the selected file that has its own card, leaving out the feedback of open new cards. */
    readonly storedFeedbackForSelectedFile = computed<Feedback[]>(() => {
        const newCardFeedback = new Set(this.newCardFeedback().values());
        return this.feedbackForSelectedFile().filter((feedback) => !newCardFeedback.has(feedback));
    });

    /** The 0-based editor line a referenced feedback belongs to; -1 for the (unreachable, since {@link filterFeedbackForSelectedFile} requires a line) fallback case. */
    protected getFeedbackLine = (feedback: Feedback): number => {
        return Feedback.getReferenceLine(feedback) ?? -1;
    };

    annotationsArray: Array<Annotation> = [];
    private addFeedbackKeydownListener?: Disposable;
    private renderScheduled = false;
    private renderFocusLine?: number;
    private reviewRenderScheduled = false;
    private reviewRenderAnimationFrameId?: number;
    private pendingReviewRenderFile?: string;
    // Tracks the most-recently-requested file for the cascade so a slow load for an earlier file
    // does not run follow-up work (feedback widgets, review widgets, etc.) against the now-current file.
    private fileLoadGeneration = 0;
    private fileSyncReadySubscription?: Subscription;
    private fileSyncStateReplacedSubscription?: Subscription;
    private dirtySignalContentToSuppress = new Map<string, string>();
    private dirtySignalSuppressedDuringInitialSync = new Set<string>();

    // Consolidated snapshot of previous tracked-input values for the cascade effect.
    // `hasObservedFeedbacksInput` guards against the `feedbacks` default `[]` reference firing
    // the feedbacks branch on first run for parents that do not bind the input.
    private previousInputs: {
        editorState?: EditorState;
        commitState?: CommitState;
        selectedFile?: string;
        feedbacks?: Feedback[];
        hasObservedFeedbacksInput: boolean;
    } = { hasObservedFeedbacksInput: false };

    constructor() {
        effect(() => {
            const editorState = this.editorState();
            const commitState = this.commitState();
            const selectedFile = this.selectedFile();
            const feedbacks = this.feedbacks();

            let prev: typeof this.previousInputs;
            untracked(() => {
                prev = this.previousInputs;
                this.previousInputs = {
                    editorState,
                    commitState,
                    selectedFile,
                    feedbacks,
                    hasObservedFeedbacksInput: true,
                };
            });

            const selectedFileChanged = selectedFile !== prev!.selectedFile;
            // Compare by element identity, not array identity: a keystroke in the inline feedback editor
            // round-trips the same feedback objects back through the parent's `onUpdateFeedback` (see
            // updateFeedback() below), which re-wraps them in a new array every time. Treating that as a
            // "real" change would tear down and rebuild every widget - including the focused one - per keystroke.
            const feedbacksChanged =
                prev!.hasObservedFeedbacksInput && (feedbacks.length !== prev!.feedbacks?.length || feedbacks.some((feedback, index) => feedback !== prev!.feedbacks?.[index]));
            const editorWasRefreshed = prev!.editorState === EditorState.REFRESHING && editorState === EditorState.CLEAN;
            const editorWasReset = prev!.commitState !== undefined && prev!.commitState !== CommitState.UNDEFINED && commitState === CommitState.UNDEFINED;
            const prevSelectedFile = prev!.selectedFile;

            untracked(() => {
                void this.handleInputChangeCascade({
                    editorWasRefreshed,
                    editorWasReset,
                    selectedFileChanged,
                    feedbacksChanged,
                    prevSelectedFile,
                });
            });
        });

        effect(() => {
            const annotations = this.buildAnnotations();
            untracked(() => this.setBuildAnnotations(annotations));
        });

        effect(() => {
            this.renderFeedbackWidgets();
        });

        effect(() => {
            const reviewCommentsEnabled = this.enableExerciseReviewComments() && isReviewCommentsSupportedRepository(this.selectedRepository());
            // Track threads & aux repo selection to retrigger the render scheduling.
            this.exerciseReviewCommentService.threads();
            this.selectedAuxiliaryRepositoryId();
            if (reviewCommentsEnabled) {
                this.scheduleReviewCommentRenderForSelectedFile();
            } else {
                this.pendingReviewRenderFile = undefined;
                this.reviewCommentManager?.disposeAll();
            }
        });

        effect(() => {
            const syncService = this.fileSyncService();
            this.fileSyncReadySubscription?.unsubscribe();
            this.fileSyncReadySubscription = undefined;
            this.fileSyncStateReplacedSubscription?.unsubscribe();
            this.fileSyncStateReplacedSubscription = undefined;
            if (!syncService) {
                this.selectedFileAwaitingInitialSync.set(false);
                return;
            }
            this.fileSyncReadySubscription = syncService.initialSyncFinalized$.subscribe((event) => this.onFileInitialSyncFinalized(event));
            this.fileSyncStateReplacedSubscription = syncService.stateReplaced$.subscribe(({ filePath, text }) => this.onFileSyncStateReplaced(filePath, text.toJSON()));
        });

        effect(() => {
            this.updateEditorInteractionMode();
        });

        effect(() => {
            this.commitState();
            this.reviewCommentManager?.updateDraftInputs();
            const threads = this.exerciseReviewCommentService.threads();
            this.reviewCommentManager?.tryUpdateThreadInputs(threads);
        });
    }

    private async handleInputChangeCascade({
        editorWasRefreshed,
        editorWasReset,
        selectedFileChanged,
        feedbacksChanged,
        prevSelectedFile,
    }: {
        editorWasRefreshed: boolean;
        editorWasReset: boolean;
        selectedFileChanged: boolean;
        feedbacksChanged: boolean;
        prevSelectedFile: string | undefined;
    }): Promise<void> {
        const selectedFile = this.selectedFile();
        if (editorWasRefreshed || editorWasReset) {
            this.fileSession.set({});
            this.editor().reset();
            this.onEditorLoaded.emit();
        }
        if ((selectedFileChanged && selectedFile) || (editorWasRefreshed && selectedFile)) {
            if (prevSelectedFile && this.fileSession()[prevSelectedFile]) {
                this.fileSession()[prevSelectedFile].scrollTop = this.editor().getScrollTop();
            }
            const loadGeneration = ++this.fileLoadGeneration;
            await this.selectFileInEditor(selectedFile, loadGeneration);
            if (this.fileLoadGeneration !== loadGeneration || this.selectedFile() !== selectedFile) {
                return;
            }
            this.setBuildAnnotations(this.annotationsArray);
            this.closeNewCards(() => true);
            this.renderFeedbackWidgets();
            // changeModel() disposes line-decoration hover buttons; re-apply for the active mode.
            this.updateEditorInteractionMode();
            this.beginSelectedFileInitialSyncGuard();
            this.onFileLoad.emit(selectedFile);
            this.pendingReviewRenderFile = selectedFile;
            this.tryRenderPendingReviewCommentWidgets(selectedFile);
        } else if (selectedFileChanged && !selectedFile) {
            this.fileLoadGeneration++;
            this.selectedFileAwaitingInitialSync.set(false);
        }

        if (feedbacksChanged) {
            // A new card whose feedback the parent replaced, for example with the saved result, has a card of its own now.
            const feedbacks = new Set(this.feedbackInternal());
            this.closeNewCards((line) => {
                const feedback = this.newCardFeedback().get(line);
                return feedback !== undefined && !feedbacks.has(feedback);
            });
            this.renderFeedbackWidgets();
        }

        this.editor().layout();
    }

    ngOnDestroy(): void {
        this.disposeAddFeedbackShortcut();
        this.reviewCommentManager?.disposeAll();
        this.fileSyncReadySubscription?.unsubscribe();
        this.fileSyncStateReplacedSubscription?.unsubscribe();
        this.revokeImagePreview();
        if (this.reviewRenderAnimationFrameId !== undefined) {
            window.cancelAnimationFrame(this.reviewRenderAnimationFrameId);
        }
    }

    async selectFileInEditor(fileName: string | undefined, loadGeneration = ++this.fileLoadGeneration): Promise<void> {
        this.revokeImagePreview();
        if (!fileName) {
            return;
        }
        this.loadingCount.set(this.loadingCount() + 1);
        try {
            // Images are fetched as binary blobs and rendered directly; the text-based code path would corrupt them on UTF-8 decoding.
            if (this.fileTypeService.isImageFile(fileName)) {
                await this.loadImagePreview(fileName, loadGeneration);
                return;
            }

            if (!this.fileSession()[fileName] || this.fileSession()[fileName].loadingError) {
                let fileContent = '';
                let loadingError = false;
                try {
                    fileContent = await firstValueFrom(
                        this.repositoryFileService.getFile(fileName, undefined, this.commitId()).pipe(timeout(CodeEditorMonacoComponent.FILE_TIMEOUT)),
                    ).then((fileObj) => fileObj.fileContent);
                } catch (error) {
                    if (this.fileLoadGeneration !== loadGeneration || this.selectedFile() !== fileName) return;
                    loadingError = true;
                    const message = error instanceof Error || error instanceof HttpErrorResponse ? error.message : String(error);
                    if (message === ConnectionError.message) {
                        this.onError.emit('loadingFailed' + message);
                    } else {
                        this.onError.emit('loadingFailed');
                    }
                }
                if (this.fileLoadGeneration !== loadGeneration || this.selectedFile() !== fileName) return;
                this.fileSession.set(
                    cloneWith(this.fileSession(), { [fileName]: { code: fileContent, loadingError: loadingError, scrollTop: 0, cursor: { column: 0, lineNumber: 0 } } }),
                );
            }

            // File fetch is async; if the user switched files while it was in flight, ignore the result
            // entirely — otherwise a slow (binary) load would set binaryFileSelected and hide Monaco for the
            // now-selected file.
            if (this.fileLoadGeneration !== loadGeneration || this.selectedFile() !== fileName) {
                return;
            }
            const code = this.fileSession()[fileName].code;
            this.binaryFileSelected.set(this.fileTypeService.isBinaryContent(code));
            if (!this.binaryFileSelected()) {
                this.switchToSelectedFile(fileName, code);
            }
        } finally {
            this.loadingCount.set(this.loadingCount() - 1);
        }
    }

    private async loadImagePreview(fileName: string, loadGeneration: number): Promise<void> {
        this.binaryFileSelected.set(false);
        this.imagePreviewError.set(false);
        try {
            const blob = await firstValueFrom(this.repositoryFileService.getFileAsBlob(fileName, undefined, this.commitId()).pipe(timeout(CodeEditorMonacoComponent.FILE_TIMEOUT)));
            // The user may have switched files while the request was in flight.
            if (this.fileLoadGeneration !== loadGeneration || this.selectedFile() !== fileName) {
                return;
            }
            const mimeType = this.fileTypeService.getImageMimeType(fileName);
            const typedBlob = mimeType ? new Blob([blob], { type: mimeType }) : blob;
            // Release the previous preview before publishing the current response.
            const previousUrl = this.imagePreviewUrl();
            if (previousUrl) {
                URL.revokeObjectURL(previousUrl);
            }
            this.imagePreviewUrl.set(URL.createObjectURL(typedBlob));
        } catch (error) {
            // The user may have switched files while the request was in flight; don't clobber the new file's state.
            if (this.fileLoadGeneration !== loadGeneration || this.selectedFile() !== fileName) {
                return;
            }
            this.imagePreviewError.set(true);
            const message = error instanceof Error || error instanceof HttpErrorResponse ? error.message : String(error);
            if (message === ConnectionError.message) {
                this.onError.emit('loadingFailed' + message);
            } else {
                this.onError.emit('loadingFailed');
            }
        }
    }

    private revokeImagePreview(): void {
        const previousUrl = this.imagePreviewUrl();
        if (previousUrl) {
            URL.revokeObjectURL(previousUrl);
        }
        this.imagePreviewUrl.set(undefined);
        this.imagePreviewError.set(false);
    }

    switchToSelectedFile(selectedFileName: string, code: string): void {
        this.editor().changeModel(selectedFileName, code);
        this.editor().setPosition(this.fileSession()[selectedFileName].cursor);
        this.editor().setScrollTop(this.fileSession()[this.selectedFile()!].scrollTop ?? 0);
    }

    onFileTextChanged(event: { text: string; fileName: string }): void {
        const { text, fileName } = event;
        // Apply text change to the specific file it belongs to, not the currently selected file
        if (fileName && this.fileSession()[fileName]) {
            const previousText = this.fileSession()[fileName].code;
            const previousScrollTop = this.fileSession()[fileName].scrollTop;

            if (previousText !== text) {
                this.fileSession.set(
                    cloneWith(this.fileSession(), {
                        [fileName]: {
                            code: text,
                            loadingError: false,
                            scrollTop: previousScrollTop,
                            cursor: fileName === this.selectedFile() ? this.editor().getPosition() : this.fileSession()[fileName].cursor,
                        },
                    }),
                );

                if (!this.shouldSuppressDirtySignal(fileName, text)) {
                    this.onFileContentChange.emit({ fileName, text });
                }
            }
        }
    }

    getText(): string {
        return this.editor().getText();
    }

    getNumberOfLines(): number {
        return this.editor().getNumberOfLines();
    }

    highlightLines(startLine: number, endLine: number) {
        this.editor().highlightLines(startLine, endLine, CodeEditorMonacoComponent.CLASS_DIFF_LINE_HIGHLIGHT);
        this.onHighlightLines.emit(this.getLineHighlights());
    }

    setupAddFeedbackButton(): void {
        this.editor().setLineDecorationsHoverButton(CodeEditorMonacoComponent.CLASS_FEEDBACK_HOVER_BUTTON, (lineNumber) => this.addNewFeedback(lineNumber));
    }

    setupAddReviewCommentButton(): void {
        this.getReviewCommentManager().updateHoverButton();
    }

    /**
     * Applies editor hover-button and shortcut behavior for the currently active mode.
     * Needs to be re-applied after model changes because Monaco disposes editor decorations/widgets.
     */
    private updateEditorInteractionMode(): void {
        const isTutorFeedbackMode = this.isTutorAssessment() && !this.readOnlyManualFeedback();
        const reviewCommentsEnabled = this.enableExerciseReviewComments() && isReviewCommentsSupportedRepository(this.selectedRepository());
        const selectedFile = this.selectedFile();

        if (!selectedFile) {
            this.disposeAddFeedbackShortcut();
            return;
        }

        if (isTutorFeedbackMode) {
            this.setupAddFeedbackButton();
            this.setupAddFeedbackShortcut();
        } else if (reviewCommentsEnabled) {
            this.setupAddReviewCommentButton();
            this.disposeAddFeedbackShortcut();
        } else {
            this.editor().clearLineDecorationsHoverButton();
            this.disposeAddFeedbackShortcut();
        }
    }

    /**
     * Registers a keyboard shortcut to add a new inline feedback at the current cursor line when pressing the '+' key.
     * Includes Numpad '+' and Shift+'=' across layouts. Active only when tutor can edit manual feedback.
     */
    private setupAddFeedbackShortcut(): void {
        this.disposeAddFeedbackShortcut();
        this.addFeedbackKeydownListener = this.editor().onKeyDown((event) => {
            const browserEvent = event?.browserEvent as KeyboardEvent | undefined;
            const code = browserEvent?.code;
            const key = browserEvent?.key;
            const isPlus = key === '+' || code === 'NumpadAdd';
            if (!isPlus) {
                return;
            }
            if (!this.isTutorAssessment() || this.readOnlyManualFeedback()) {
                return;
            }
            // Prevent Monaco from handling typing (avoids read-only message)
            event.preventDefault?.();
            const position = this.editor().getPosition();
            if (position?.lineNumber) {
                this.addNewFeedback(position.lineNumber);
            }
        });
    }

    private disposeAddFeedbackShortcut(): void {
        this.addFeedbackKeydownListener?.dispose();
        this.addFeedbackKeydownListener = undefined;
    }

    /**
     * Opens a new feedback on the given line. A line can hold several feedbacks, but only one new card at a time. When
     * the tutor selected several lines that include the clicked one, the feedback references that range.
     * The widget of the new feedback is rendered and its text field focused.
     * @param lineNumber The (1-based) line whose add button was clicked.
     */
    addNewFeedback(lineNumber: number): void {
        const lineNumberZeroBased = lineNumber - 1;
        const range = this.getSelectedLineRange(lineNumber);
        const startLine = range ? range.start - 1 : lineNumberZeroBased;
        // A new card on the clicked line or on the start of the selection keeps its own range.
        if (this.readOnlyManualFeedback() || this.newFeedbackLines().includes(lineNumberZeroBased) || this.newFeedbackLines().includes(startLine)) {
            return;
        }
        if (range) {
            this.newFeedbackLineEnds.set(startLine, range.end - 1);
        }
        this.newFeedbackLines.set([...this.newFeedbackLines(), startLine]);
        this.renderFeedbackWidgets(startLine);
    }

    /**
     * The (1-based) lines of the editor selection, if it spans several lines and includes the given line. A selection
     * dragged to the start of the following line does not include that line.
     */
    private getSelectedLineRange(lineNumber: number): { start: number; end: number } | undefined {
        const selection = this.editor().getSelection();
        if (!selection) {
            return undefined;
        }
        const start = selection.startLineNumber;
        const end = selection.endColumn === 1 && selection.endLineNumber > start ? selection.endLineNumber - 1 : selection.endLineNumber;
        return end > start && lineNumber >= start && lineNumber <= end ? { start, end } : undefined;
    }

    /** The last line (0-based) of the new, unsaved feedback starting at the given line, if it spans several lines. */
    newFeedbackLineEnd(line: number): number | undefined {
        return this.newFeedbackLineEnds.get(line);
    }

    /**
     * Reports the edits inline cards are still holding back for their debounce, for example before the assessment is saved.
     * @returns whether any card reported an edit
     */
    flushInlineFeedback(): boolean {
        return this.inlineFeedbackComponents().filter((component) => component.flushPendingCommit()).length > 0;
    }

    /** Removes the new cards of the lines that match; a feedback such a card already added stays in the assessment. */
    private closeNewCards(matches: (line: number) => boolean): void {
        const lines = this.newFeedbackLines().filter(matches);
        if (lines.length === 0) {
            return;
        }
        this.newFeedbackLines.set(this.newFeedbackLines().filter((line) => !lines.includes(line)));
        const newCardFeedback = new Map(this.newCardFeedback());
        lines.forEach((line) => {
            newCardFeedback.delete(line);
            this.newFeedbackLineEnds.delete(line);
        });
        this.newCardFeedback.set(newCardFeedback);
    }

    /**
     * Updates a feedback of the assessment. Manual feedback reaches this while the tutor types, debounced by its card. The
     * card keeps its widget, so nothing is re-rendered.
     * @param feedback The feedback item to save.
     * @param originalFeedback The bound item whose edit emitted this feedback, which may be a working copy.
     */
    updateFeedback(feedback: Feedback, originalFeedback = feedback) {
        const existingFeedbackIndex = this.feedbackInternal().findIndex((f) => f === originalFeedback || (feedback.id !== undefined && f.id === feedback.id));
        if (existingFeedbackIndex === -1) {
            // The feedback left the assessment while its card still had an edit to report, so it stays out.
            return;
        }
        const feedbackArray = [...this.feedbackInternal()];
        // Automatic feedback emits a working copy. Keep its card and focused input when that copy is committed.
        this.feedbackWidgetKeys.set(feedback, this.getFeedbackKey(feedbackArray[existingFeedbackIndex]));
        feedbackArray[existingFeedbackIndex] = feedback;
        this.feedbackInternal.set(feedbackArray);
        this.onUpdateFeedback.emit(this.feedbackInternal());
    }

    /**
     * Adds the feedback of a new card with its first change and updates it with the later ones. The card keeps its
     * component among the new cards until it is closed, so the tutor keeps typing in the same fields.
     * @param feedback The feedback the new card reported.
     * @param line The line of the new card.
     */
    updateNewCardFeedback(feedback: Feedback, line: number) {
        if (this.newCardFeedback().get(line) === feedback) {
            this.updateFeedback(feedback);
        } else if (this.newFeedbackLines().includes(line) && !this.newCardFeedback().has(line) && !this.feedbackInternal().includes(feedback)) {
            this.feedbackInternal.set([...this.feedbackInternal(), feedback]);
            this.newCardFeedback.set(new Map(this.newCardFeedback()).set(line, feedback));
            this.onUpdateFeedback.emit(this.feedbackInternal());
        }
    }

    /**
     * Closes the new card of a line. A feedback it added to the assessment gets a card of its own, collapsed.
     * @param line The line the card belongs to.
     */
    cancelFeedback(line: number) {
        if (this.newFeedbackLines().includes(line)) {
            this.closeNewCards((newLine) => newLine === line);
            this.renderFeedbackWidgets();
        }
    }

    /**
     * Removes an existing feedback item and renders the updated state.
     * @param feedback The feedback to remove.
     * @param originalFeedback The bound item when the editor emits a working copy.
     */
    deleteFeedback(feedback: Feedback, originalFeedback = feedback) {
        this.feedbackInternal.set(this.feedbackInternal().filter((f) => f !== originalFeedback && !(feedback.id !== undefined && f.id === feedback.id)));
        this.closeNewCards((line) => this.newCardFeedback().get(line) === originalFeedback);
        this.onUpdateFeedback.emit(this.feedbackInternal());
        this.renderFeedbackWidgets();
    }

    /**
     * Renders the current state of feedback in the editor.
     * @param lineOfWidgetToFocus The line number of the widget whose text area should be focused.
     * @protected
     */
    protected renderFeedbackWidgets(lineOfWidgetToFocus?: number) {
        if (lineOfWidgetToFocus !== undefined) {
            this.renderFocusLine = lineOfWidgetToFocus;
        }
        if (this.renderScheduled) {
            return;
        }
        this.renderScheduled = true;
        // Run after the next render so the inline feedback nodes (driven by the feedback signals) exist in the DOM.
        // Invariant: every caller must first write a notifying feedback signal (newFeedbackLines/feedbackInternal)
        // so a render is actually pending; otherwise renderScheduled would latch.
        afterNextRender(
            () => {
                this.renderScheduled = false;
                // Re-adding a widget detaches its node, which takes the focus from a field the tutor is typing in.
                const focus = this.captureInlineFeedbackFocus();
                this.editor().disposeWidgetsByPrefix('feedback-');
                this.editor().disposeLineHighlightsByPrefix(CodeEditorMonacoComponent.FEEDBACK_RANGE_HIGHLIGHT_PREFIX);
                const storedFeedback = this.storedFeedbackForSelectedFile();
                storedFeedback.forEach((feedback) => this.addLineWidgetWithFeedback(feedback));

                // New, unsaved feedback has no associated object yet.
                for (const line of this.newFeedbackLines()) {
                    const feedbackNode = this.getNewInlineFeedbackNode(line);
                    if (!feedbackNode) {
                        throw new Error('No new feedback node found at line ' + line);
                    }
                    // Above its first line, like stored feedback (0-based `line` is the 1-based Monaco line above it)
                    this.editor().addLineWidget(line, 'feedback-new-' + line, feedbackNode, true);
                }

                // Mark the lines each feedback refers to, a single one or a range, as its widget sits above them. Only the
                // margin is marked, so the highlight of changed lines stays readable; a range is also named as text.
                const ranges = [
                    ...storedFeedback.map((feedback) => Feedback.getReferenceLineRange(feedback)),
                    ...this.newFeedbackLines().map((line) => ({ start: line, end: this.newFeedbackLineEnd(line) ?? line })),
                ];
                ranges.forEach((range, index) => {
                    if (range) {
                        this.editor().highlightLines(
                            range.start + 1,
                            range.end + 1,
                            undefined,
                            CodeEditorMonacoComponent.CLASS_FEEDBACK_RANGE_MARGIN,
                            `${CodeEditorMonacoComponent.FEEDBACK_RANGE_HIGHLIGHT_PREFIX}${index}`,
                        );
                    }
                });

                const focusLine = this.renderFocusLine;
                this.renderFocusLine = undefined;
                if (focusLine !== undefined) {
                    // The inline feedback editor renders its description field through jhi-unified-feedback, which
                    // identifies the textarea by class rather than by a (non-reusable) id.
                    this.getNewInlineFeedbackNode(focusLine)?.querySelector<HTMLTextAreaElement>('.unified-feedback-detail-input')?.focus();
                } else {
                    focus?.restore();
                }
            },
            { injector: this.injector },
        );
    }

    private renderReviewCommentWidgets(): void {
        if (!this.enableExerciseReviewComments() || !this.selectedFile() || !isReviewCommentsSupportedRepository(this.selectedRepository())) {
            return;
        }
        if (this.reviewRenderScheduled) {
            return;
        }
        this.reviewRenderScheduled = true;
        this.reviewRenderAnimationFrameId = requestAnimationFrame(() => {
            this.reviewRenderScheduled = false;
            this.getReviewCommentManager().renderWidgets();
        });
    }

    public scheduleReviewCommentRenderForSelectedFile(): void {
        if (!this.enableExerciseReviewComments() || !this.selectedFile() || !isReviewCommentsSupportedRepository(this.selectedRepository())) {
            this.pendingReviewRenderFile = undefined;
            return;
        }
        this.pendingReviewRenderFile = this.selectedFile();
        this.tryRenderPendingReviewCommentWidgets(this.selectedFile()!);
    }

    private tryRenderPendingReviewCommentWidgets(filePath: string): void {
        if (this.pendingReviewRenderFile !== filePath || this.selectedFile() !== filePath) {
            return;
        }
        if (!this.enableExerciseReviewComments() || !isReviewCommentsSupportedRepository(this.selectedRepository())) {
            this.pendingReviewRenderFile = undefined;
            return;
        }
        if (!this.isReviewCommentRenderReady(filePath)) {
            return;
        }
        this.pendingReviewRenderFile = undefined;
        this.renderReviewCommentWidgets();
    }

    /**
     * Handles late leader replacement for an already opened file.
     *
     * The replacement updates model content via the binding and must not be interpreted as a
     * local user edit, so only the matching dirty signal for this file is suppressed.
     */
    private onFileSyncStateReplaced(filePath: string, replacementContent: string, contentDivergedFromBaseline?: boolean): void {
        const normalizedReplacement = replacementContent.replaceAll('\r\n', '\n');
        const persistedFallback = this.fileSession()[filePath]?.code.replaceAll('\r\n', '\n');
        if (contentDivergedFromBaseline ?? (persistedFallback !== undefined && persistedFallback !== normalizedReplacement)) {
            this.emitDirtySignalFromInitialSync(filePath, normalizedReplacement);
        }
        if (this.selectedFile() === filePath) {
            this.dirtySignalContentToSuppress.set(filePath, normalizedReplacement);
            this.dirtySignalSuppressedDuringInitialSync.delete(filePath);
            this.selectedFileAwaitingInitialSync.set(false);
        }
        if (!this.enableExerciseReviewComments() || !isReviewCommentsSupportedRepository(this.selectedRepository()) || this.selectedFile() !== filePath) {
            return;
        }
        this.pendingReviewRenderFile = filePath;
        this.tryRenderPendingReviewCommentWidgets(filePath);
    }

    /**
     * Handles the explicit "initial sync finalized" event for a file.
     *
     * During bootstrap, one hydration-related model update is still suppressed. If the finalized
     * shared content diverged from the initial fallback server content, we then emit an explicit
     * dirty signal so the parent container marks the file as unsubmitted.
     */
    private onFileInitialSyncFinalized({
        filePath,
        contentDivergedFromFallback,
        finalContent,
    }: {
        filePath: string;
        contentDivergedFromFallback: boolean;
        finalContent: string;
    }): void {
        const isSelectedFile = this.selectedFile() === filePath;
        // During file bootstrap we clear the model and then hydrate from synced Yjs content.
        // The clear step is suppressed while awaitingInitialSync=true; suppress one additional
        // post-finalize change so hydration does not mark the file as locally dirty.
        if (isSelectedFile && this.dirtySignalSuppressedDuringInitialSync.has(filePath)) {
            this.dirtySignalSuppressedDuringInitialSync.delete(filePath);
            this.dirtySignalContentToSuppress.set(filePath, finalContent.replaceAll('\r\n', '\n'));
        }
        if (isSelectedFile) {
            this.selectedFileAwaitingInitialSync.set(false);
        }
        // If finalized shared content diverged from the initial server fallback, we surface this
        // as unsubmitted work in this window as well.
        if (contentDivergedFromFallback) {
            this.emitDirtySignalFromInitialSync(filePath, finalContent);
        }
        this.tryRenderPendingReviewCommentWidgets(filePath);
    }

    /**
     * Puts the selected Monaco file into a temporary read-only mode while collaborative
     * initial sync bootstraps. This avoids local user edits during the short unstable window
     * before we know the finalized shared content.
     */
    private beginSelectedFileInitialSyncGuard(): void {
        const syncService = this.fileSyncService();
        const selectedFile = this.selectedFile();
        if (!selectedFile || !syncService?.isInitialized()) {
            this.selectedFileAwaitingInitialSync.set(false);
            return;
        }
        if (syncService.isFileOpen(selectedFile)) {
            this.selectedFileAwaitingInitialSync.set(syncService.isFileAwaitingInitialSync(selectedFile));
            return;
        }
        // The file is about to be opened via onFileLoad; lock until initial sync finalizes.
        this.selectedFileAwaitingInitialSync.set(true);
    }

    /**
     * Emits a dirty signal after initial sync divergence was detected.
     *
     * Also updates cached file-session text so local editor state stays aligned with the content
     * emitted to the parent container.
     */
    private emitDirtySignalFromInitialSync(filePath: string, syncedContent: string): void {
        const fileSession = this.fileSession();
        const fileState = fileSession[filePath];
        if (fileState && fileState.code !== syncedContent) {
            this.fileSession.set(cloneWith(fileSession, { [filePath]: cloneWith(fileState, { code: syncedContent }) }));
        }
        this.onFileContentChange.emit({ fileName: filePath, text: syncedContent });
    }

    /**
     * Decides whether the current text-change event should be treated as local dirty input.
     *
     * Suppresses:
     * - the matching change after state replacement/finalize handoff,
     * - any change while initial sync is still pending.
     */
    private shouldSuppressDirtySignal(filePath: string, content: string): boolean {
        const contentToSuppress = this.dirtySignalContentToSuppress.get(filePath);
        if (contentToSuppress !== undefined) {
            this.dirtySignalContentToSuppress.delete(filePath);
            if (contentToSuppress === content) {
                return true;
            }
        }
        const syncService = this.fileSyncService();
        if (!syncService?.isInitialized() || !syncService.isFileOpen(filePath)) {
            return false;
        }
        const awaitingInitialSync = syncService.isFileAwaitingInitialSync(filePath);
        if (awaitingInitialSync) {
            this.dirtySignalSuppressedDuringInitialSync.add(filePath);
        }
        return awaitingInitialSync;
    }

    private isReviewCommentRenderReady(filePath: string): boolean {
        const syncService = this.fileSyncService();
        if (!syncService || !syncService.isInitialized()) {
            return true;
        }
        if (!syncService.isFileOpen(filePath)) {
            return false;
        }
        return !syncService.isFileAwaitingInitialSync(filePath);
    }

    private getReviewCommentManager(): ReviewCommentWidgetManager {
        if (!this.reviewCommentManager) {
            this.reviewCommentManager = new ReviewCommentWidgetManager(this.editor(), this.viewContainerRef, {
                hoverButtonClass: CodeEditorMonacoComponent.CLASS_REVIEW_COMMENT_HOVER_BUTTON,
                shouldShowHoverButton: () => this.enableExerciseReviewComments() && isReviewCommentsSupportedRepository(this.selectedRepository()),
                canSubmit: () => this.commitState() !== CommitState.UNCOMMITTED_CHANGES,
                getDraftFileName: () => this.selectedFile(),
                getDraftContext: (payload) => {
                    const repositoryType = this.selectedRepository();
                    if (!repositoryType) {
                        return undefined;
                    }
                    const targetType = mapRepositoryToThreadLocationType(repositoryType);
                    if (!targetType) {
                        return undefined;
                    }
                    return {
                        targetType,
                        filePath: payload.fileName,
                        auxiliaryRepositoryId: repositoryType === RepositoryType.AUXILIARY ? this.selectedAuxiliaryRepositoryId() : undefined,
                    };
                },
                getThreads: () => this.exerciseReviewCommentService.threads(),
                filterThread: (thread) =>
                    this.getThreadFilePath(thread) === this.selectedFile() && matchesSelectedRepository(thread, this.selectedRepository(), this.selectedAuxiliaryRepositoryId()),
                getThreadLine: (thread) => this.getReviewThreadLine(thread),
                onAdd: (payload) => this.onAddReviewComment.emit(payload),
                onApplyInlineFix: ({ thread }) => this.persistInlineFixApplication(thread),
                onNavigateToLocation: (location) => this.onNavigateToReviewCommentLocation.emit(location),
                showLocationWarning: () => this.commitState() === CommitState.UNCOMMITTED_CHANGES,
            });
        }
        return this.reviewCommentManager;
    }

    private getThreadFilePath(thread: CommentThread): string | undefined {
        return thread.filePath ?? thread.initialFilePath;
    }

    private getReviewThreadLine(thread: CommentThread): number {
        return (thread.lineNumber ?? thread.initialLineNumber ?? 1) - 1;
    }

    private persistInlineFixApplication(thread: CommentThread): void {
        const commentId = this.getConsistencyCommentId(thread);
        const fileName = this.selectedFile();
        if (!commentId || !fileName) {
            return;
        }

        const currentText = this.editor().getText();
        this.repositoryFileService
            .updateFiles([{ fileName, fileContent: currentText }], true)
            .pipe(take(1))
            .subscribe({
                next: (saveResult) => {
                    if ('error' in saveResult) {
                        this.onError.emit('saveFailed');
                        return;
                    }
                    if (this.fileSession()[fileName]?.code === currentText) {
                        this.onSavedFiles.emit({ [fileName]: undefined });
                    }
                    this.onInlineFixCommitted.emit();
                    this.exerciseReviewCommentService.markInlineFixAppliedInContext(commentId);
                },
                error: (error: Error) => {
                    if (error.message === ConnectionError.message) {
                        this.onError.emit('saveFailed' + error.message);
                    } else {
                        this.onError.emit('saveFailed');
                    }
                },
            });
    }

    private getConsistencyCommentId(thread: CommentThread): number | undefined {
        const firstComment = getFirstCommentByCreatedDateThenId(thread.comments);
        if (!firstComment || firstComment.type !== CommentType.CONSISTENCY_CHECK) {
            return undefined;
        }
        return firstComment.id;
    }

    clearReviewCommentDrafts(): void {
        this.reviewCommentManager?.clearDrafts();
    }

    hasReviewCommentDrafts(): boolean {
        return this.reviewCommentManager?.hasDrafts() ?? false;
    }

    /**
     * Retrieves the feedback node currently rendered at the specified line and throws an error if it is not available.
     * @param line The line (0-based) for which to retrieve the feedback node.
     */
    getInlineFeedbackNodeOrElseThrow(line: number, feedback?: Feedback): HTMLElement {
        const element = this.getInlineFeedbackNode(line, feedback);
        if (!element) {
            throw new Error('No feedback node found at line ' + line);
        }
        return element;
    }

    /**
     * Retrieves the feedback node currently rendered at the specified line, or undefined if it is not available.
     * @param line The line (0-based) for which to retrieve the feedback node.
     */
    getInlineFeedbackNode(line: number, feedback?: Feedback): HTMLElement | undefined {
        return this.inlineFeedbackComponents().find((comp) => comp.codeLine() === line && (feedback === undefined || (comp.feedback() === feedback && !comp.newCard())))?.elementRef
            ?.nativeElement;
    }

    /** The node of the new card at the line. A stored feedback on the same line has its own card. */
    private getNewInlineFeedbackNode(line: number): HTMLElement | undefined {
        return this.inlineFeedbackComponents().find((component) => component.codeLine() === line && component.newCard())?.elementRef.nativeElement;
    }

    /** Remembers the inline card field that has the focus, with its selection, so it can get both back once its widget is re-added. */
    private captureInlineFeedbackFocus(): { restore: () => void } | undefined {
        const element = this.document.activeElement;
        if (!(element instanceof HTMLElement) || !this.inlineFeedbackComponents().some((component) => component.elementRef.nativeElement.contains(element))) {
            return undefined;
        }
        const field = element instanceof HTMLInputElement || element instanceof HTMLTextAreaElement ? element : undefined;
        const selection = field ? { start: field.selectionStart, end: field.selectionEnd, direction: field.selectionDirection ?? undefined } : undefined;
        return {
            restore: () => {
                if (!element.isConnected || this.document.activeElement === element) {
                    return;
                }
                element.focus({ preventScroll: true });
                if (field && selection?.start !== null && selection?.start !== undefined && selection.end !== null) {
                    field.setSelectionRange(selection.start, selection.end, selection.direction);
                }
            },
        };
    }

    private addLineWidgetWithFeedback(feedback: Feedback): void {
        const range = Feedback.getReferenceLineRange(feedback);
        if (!range) {
            throw new Error('No line found for feedback ' + feedback.id);
        }
        const feedbackNode = this.getInlineFeedbackNodeOrElseThrow(range.start, feedback);
        // A feedback sits above the first line it refers to, so the lines of one spanning several stay together below it.
        // Feedback lines are 0-based while Monaco's are 1-based, so the Monaco line above the first line is `range.start`.
        // Monaco stacks the widgets of one line in the order they are added.
        const afterLine = range.start;
        this.editor().addLineWidget(afterLine, this.getFeedbackKey(feedback) + '-line-' + afterLine, feedbackNode, true);
    }

    /**
     * Returns the feedbacks that refer to a line of the currently selected file, or an empty array if no file is selected.
     * A feedback whose line cannot be resolved is left out: it has no line to render a widget at, and letting it through
     * would abort {@link renderFeedbackWidgets} before the inline feedback after it in the file is placed.
     * @param feedbacks The feedbacks to filter.
     */
    filterFeedbackForSelectedFile(feedbacks: Feedback[]): Feedback[] {
        if (!this.selectedFile()) {
            return [];
        }
        return feedbacks.filter((feedback) => Feedback.getReferenceFilePath(feedback) === this.selectedFile() && Feedback.getReferenceLine(feedback) !== undefined);
    }

    /**
     * Updates the state of the fileSession based on a change made to the files themselves (not the content).
     * - If a file was renamed, references to it are updated to use its new name.
     * - If a file was deleted, references to it are removed.
     * - If a file was created, a new reference is created.
     * Afterwards, the build annotations are updated to reflect this new change.
     * @param fileChange The change made: renaming, deleting, or creating a file.
     */
    async onFileChange(fileChange: FileChange) {
        if (fileChange instanceof RenameFileChange) {
            this.fileSession.set(this.fileService.updateFileReferences(this.fileSession(), fileChange));
            for (const annotation of this.annotationsArray) {
                if (annotation.fileName === fileChange.oldFileName) {
                    annotation.fileName = fileChange.newFileName;
                }
            }
            this.storeAnnotations([fileChange.newFileName]);
        } else if (fileChange instanceof DeleteFileChange) {
            // Skip DeleteFileChange for PROBLEM_STATEMENT files
            if (fileChange.fileType === FileType.PROBLEM_STATEMENT) {
                return;
            }
            this.fileSession.set(this.fileService.updateFileReferences(this.fileSession(), fileChange));
            this.storeAnnotations([fileChange.fileName]);
        } else if (fileChange instanceof CreateFileChange && fileChange.fileType === FileType.FILE) {
            this.fileSession.set(cloneWith(this.fileSession(), { [fileChange.fileName]: { code: '', cursor: { lineNumber: 0, column: 0 }, scrollTop: 0, loadingError: false } }));
        }
        this.setBuildAnnotations(this.annotationsArray);
    }

    /**
     * Saves the updated annotations to local storage
     * @param savedFiles
     */
    storeAnnotations(savedFiles: string[]) {
        const toUpdate = fromPairs(this.annotationsArray.filter((a) => savedFiles.includes(a.fileName)).map((a) => [a.hash, a]));
        const toKeep = pickBy(this.loadAnnotations(), (a) => !savedFiles.includes(a.fileName));

        this.localStorageService.store(
            'annotations-' + this.sessionId(),
            // toUpdate is built fresh by fromPairs above, so nothing else aliases it and it can be applied as overrides.
            JSON.stringify(cloneWith(toKeep, toUpdate)),
        );
    }

    /**
     * Loads annotations from local storage
     */
    loadAnnotations() {
        return parseJson<{ [hash: string]: Annotation }>(this.localStorageService.retrieve<string>('annotations-' + this.sessionId()) || '{}');
    }

    setBuildAnnotations(buildAnnotations: Annotation[]): void {
        if (buildAnnotations.length > 0 && this.selectedFile()) {
            const sessionAnnotations = this.loadAnnotations();
            this.annotationsArray = buildAnnotations.map((a) => {
                const hash = a.fileName + a.row + a.column + a.text;
                if (sessionAnnotations[hash] == undefined || sessionAnnotations[hash].timestamp < a.timestamp) {
                    return cloneWith(a, { hash });
                } else {
                    return sessionAnnotations[hash];
                }
            });
        } else {
            this.annotationsArray = buildAnnotations;
        }
        this.editor().setAnnotations(
            buildAnnotations.filter((buildAnnotation) => buildAnnotation.fileName === this.selectedFile()),
            this.commitState() === CommitState.UNCOMMITTED_CHANGES,
        );
    }

    getLineHighlights(): MonacoEditorLineHighlight[] {
        return this.editor().getLineHighlights();
    }
}
