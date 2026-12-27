import {
    AfterContentInit,
    AfterViewInit,
    ChangeDetectionStrategy,
    Component,
    ElementRef,
    Injector,
    OnDestroy,
    ViewContainerRef,
    afterNextRender,
    computed,
    effect,
    inject,
    input,
    output,
    signal,
    untracked,
    viewChild,
} from '@angular/core';
import { toSignal } from '@angular/core/rxjs-interop';
import { MonacoEditorComponent } from 'app/editor/monaco-editor/monaco-editor.component';
import { MonacoEditorMode } from 'app/editor/monaco-editor/model/monaco-editor.types';
import { LineChange } from 'app/programming/shared/utils/diff.utils';
import { TextEditorAction, TextStyleTextEditorAction } from 'app/editor/monaco-editor/model/actions/text-editor-action.model';
import { BoldAction } from 'app/editor/monaco-editor/model/actions/bold.action';
import { ItalicAction } from 'app/editor/monaco-editor/model/actions/italic.action';
import { TumAetUiPopoverComponent, TumAetUiPopoverTriggerDirective } from '@tumaet/ui-angular/popover';
import { TumAetUiTabComponent, TumAetUiTabListComponent, TumAetUiTabsComponent } from '@tumaet/ui-angular/tabs';
import { TumAetUiTagComponent } from '@tumaet/ui-angular/tag';
import { TumAetUiTooltipDirective } from '@tumaet/ui-angular/tooltip';
import { UnderlineAction } from 'app/editor/monaco-editor/model/actions/underline.action';
import { QuoteAction } from 'app/editor/monaco-editor/model/actions/quote.action';
import { CodeAction } from 'app/editor/monaco-editor/model/actions/code.action';
import { CodeBlockAction } from 'app/editor/monaco-editor/model/actions/code-block.action';
import { UrlAction } from 'app/editor/monaco-editor/model/actions/url.action';
import { AttachmentAction } from 'app/editor/monaco-editor/model/actions/attachment.action';
import { BulletedListAction } from 'app/editor/monaco-editor/model/actions/bulleted-list.action';
import { StrikethroughAction } from 'app/editor/monaco-editor/model/actions/strikethrough.action';
import { OrderedListAction } from 'app/editor/monaco-editor/model/actions/ordered-list.action';
import { faChevronLeft } from '@fortawesome/free-solid-svg-icons/faChevronLeft';
import { faEllipsis } from '@fortawesome/free-solid-svg-icons/faEllipsis';
import { faEye } from '@fortawesome/free-solid-svg-icons/faEye';
import { faGripLines } from '@fortawesome/free-solid-svg-icons/faGripLines';
import { faObjectGroup } from '@fortawesome/free-solid-svg-icons/faObjectGroup';
import { faPen } from '@fortawesome/free-solid-svg-icons/faPen';
import { faQuestionCircle } from '@fortawesome/free-solid-svg-icons/faQuestionCircle';
import { faSpinner } from '@fortawesome/free-solid-svg-icons/faSpinner';
import { ExerciseStatementStylesDirective } from 'app/foundation/directives/exercise-statement-styles.directive';
import { AlertService, AlertType } from 'app/foundation/service/alert.service';
import { TextEditorActionGroup } from 'app/editor/monaco-editor/model/actions/text-editor-action-group.model';
import { HeadingAction } from 'app/editor/monaco-editor/model/actions/heading.action';
import { FullscreenAction } from 'app/editor/monaco-editor/model/actions/fullscreen.action';
import { ColorAction } from 'app/editor/monaco-editor/model/actions/color.action';
import { CdkDrag, CdkDragMove, Point } from '@angular/cdk/drag-drop';
import { TextEditorDomainAction } from 'app/editor/monaco-editor/model/actions/text-editor-domain-action.model';
import { TextEditorDomainActionWithOptions } from 'app/editor/monaco-editor/model/actions/text-editor-domain-action-with-options.model';
import { MonacoEditorOptionPreset } from 'app/editor/monaco-editor/model/monaco-editor-option-preset.model';
import { Subscription, from, of, switchMap, timer } from 'rxjs';
import { MarkdownRenderService } from 'app/foundation/service/markdown-render.service';
import type { ProblemStatementRenderService } from 'app/exercise/services/problem-statement-render.service';
import { DomSanitizer, SafeHtml } from '@angular/platform-browser';
import { ActivatedRouteSnapshot, Router } from '@angular/router';
import { ArtemisMarkdownService } from 'app/foundation/service/markdown.service';
import { parseMarkdownForDomainActions } from 'app/editor/markdown-editor/monaco/markdown-editor-parsing.helper';
import { DEFAULT_MARKDOWN_EDITOR_OPTIONS } from 'app/editor/monaco-editor/monaco-editor-option.helper';
import { UPLOAD_MARKDOWN_FILE_EXTENSIONS } from 'app/foundation/constants/file-extensions.constants';
import { TranslateDirective } from 'app/foundation/language/translate.directive';
import { NgClass, NgTemplateOutlet } from '@angular/common';
import { FaIconComponent } from '@fortawesome/angular-fontawesome';
import { ArtemisTranslatePipe } from 'app/foundation/pipes/artemis-translate.pipe';
import { TranslateService } from '@ngx-translate/core';
import { ArtemisIntelligenceService } from 'app/hyperion/editor/artemis-intelligence/artemis-intelligence.service';
import { FileUploadResponse, FileUploaderService } from 'app/foundation/service/file-uploader.service';
import { facArtemisIntelligence } from 'app/foundation/icons/icons';
import { CommentThread, CommentThreadLocationType, ReviewThreadLocation } from 'app/exercise/shared/entities/review/comment-thread.model';
import { ReviewCommentWidgetManager } from 'app/exercise/review/review-comment-widget-manager';
import { ExerciseReviewCommentService } from 'app/exercise/review/exercise-review-comment.service';
import { EditorSelectionWithPosition, InstructionSelectionPosition } from 'app/hyperion/problem-statement/problem-statement.utils';
import { generateUuid } from 'app/foundation/util/crypto.utils';

/** Cached selection with Monaco-compatible data used by scroll re-positioning. */
type CachedSelectionWithText = InstructionSelectionPosition & { selectedText: string };

export enum MarkdownEditorHeight {
    INLINE = 125,
    SMALL = 300,
    MEDIUM = 500,
    LARGE = 1000,
    EXTRA_LARGE = 1500,
}

interface MarkdownActionsByGroup {
    style: TextStyleTextEditorAction[];
    standard: TextEditorAction[];
    header: HeadingAction[];
    color?: ColorAction;
    domain: {
        withoutOptions: TextEditorDomainAction[];
        withOptions: TextEditorDomainActionWithOptions[];
    };
    // AI assistance in the editor
    artemisIntelligence: TextEditorAction[];
    meta: TextEditorAction[];
}

export type TextWithDomainAction = { text: string; action?: TextEditorDomainAction };

/**
 * The offset (in px) that is subtracted from the editor's width to prevent it from obscuring the border.
 * This consists of the width of the borders on each side (1px each) and one extra pixel to prevent the editor
 * from covering the border while shrinking.
 */
const BORDER_WIDTH_OFFSET = 3;
const BORDER_HEIGHT_OFFSET = 2;
/** The height (in px) that is left for the text in a frame, below the toolbar. */
const MIN_TEXT_HEIGHT_IN_FRAME = 160;
/** The width (in px) of a framed editor below which the toolbar shows only the essential buttons, as on a phone. */
const COMPACT_TOOLBAR_MAX_WIDTH = 560;
const PROBLEM_STATEMENT_FILE_PATH = 'problem_statement.md';
const REVIEW_COMMENT_HOVER_BUTTON_CLASS = 'monaco-add-review-comment-button';

/** Vertical offset (in px) applied below the selection end position for the floating action button. */
const FLOATING_BUTTON_VERTICAL_OFFSET = 5;

/** Identifiers for the editor tabs. Exposed as static fields on the component and as the active-tab signal value. */
const TAB_EDIT_ID = 'editor_edit';
const TAB_PREVIEW_ID = 'editor_preview';
const TAB_VISUAL_ID = 'editor_visual';

@Component({
    selector: 'jhi-markdown-editor-monaco',
    templateUrl: './markdown-editor-monaco.component.html',
    styleUrls: ['./markdown-editor-monaco.component.css'],
    changeDetection: ChangeDetectionStrategy.OnPush,
    imports: [
        ExerciseStatementStylesDirective,
        TumAetUiTabsComponent,
        TumAetUiTabListComponent,
        TumAetUiTabComponent,
        TranslateDirective,
        NgClass,
        MonacoEditorComponent,
        FaIconComponent,
        TumAetUiTooltipDirective,
        NgTemplateOutlet,
        TumAetUiPopoverComponent,
        TumAetUiPopoverTriggerDirective,
        CdkDrag,
        ArtemisTranslatePipe,
        TumAetUiTagComponent,
    ],
})
export class MarkdownEditorMonacoComponent implements AfterContentInit, AfterViewInit, OnDestroy {
    private readonly statementSanitizer = inject(DomSanitizer);
    private readonly alertService = inject(AlertService);
    private readonly translateService = inject(TranslateService);
    private readonly fileUploaderService = inject(FileUploaderService);
    private readonly artemisMarkdown = inject(ArtemisMarkdownService);
    private readonly markdownRenderer = inject(MarkdownRenderService);
    protected readonly artemisIntelligenceService = inject(ArtemisIntelligenceService); // used in template
    private readonly viewContainerRef = inject(ViewContainerRef);
    private readonly exerciseReviewCommentService = inject(ExerciseReviewCommentService);
    private readonly injector = inject(Injector);
    private readonly router = inject(Router);

    readonly monacoEditor = viewChild(MonacoEditorComponent);
    readonly fullElement = viewChild.required<ElementRef<HTMLDivElement>>('fullElement');
    readonly wrapper = viewChild.required<ElementRef<HTMLDivElement>>('wrapper');
    readonly fileUploadFooter = viewChild<ElementRef<HTMLDivElement>>('fileUploadFooter');
    readonly fileUploadInput = viewChild<ElementRef<HTMLInputElement>>('fileUploadInput');
    readonly resizePlaceholder = viewChild<ElementRef<HTMLDivElement>>('resizePlaceholder');
    readonly actionPalette = viewChild<ElementRef<HTMLElement>>('actionPalette');
    readonly diffHeader = viewChild<ElementRef<HTMLDivElement>>('diffHeader');

    /**
     * The incoming markdown content. Supports one-way `[markdown]` and two-way `[(markdown)]` bindings (the latter
     * pairs with the {@link markdownChange} output). Changes to this input are synced into the editor via an effect.
     * To read or imperatively change the live content, use {@link currentMarkdown} / {@link setMarkdown}.
     */
    readonly markdown = input<string>();
    /** Emitted whenever the user edits the content in the editor (not for programmatic/binding updates). */
    readonly markdownChange = output<string>();
    // A parent can acknowledge a debounced edit after Monaco has already accepted more keystrokes.
    // That acknowledgement must not replace the live model with the older emitted snapshot.
    private pendingMarkdownEcho: string | undefined;

    /**
     * The live markdown content. Updated by the {@link markdown} input binding, by user edits ({@link onTextChanged}),
     * and by imperative {@link setMarkdown} calls. Replaces the former private `_markdown` field.
     */
    readonly currentMarkdown = signal<string | undefined>(undefined);

    readonly enableFileUpload = input<boolean>(true);
    /**
     * The course the edited text belongs to. The server authorizes file uploads by the role of the user in this course.
     * Defaults to the course of the current route (the closest route with a `courseId` parameter).
     */
    readonly courseId = input<number>();
    readonly enableResize = input<boolean>(true);
    readonly showPreviewButton = input<boolean>(true);
    readonly showVisualButton = input<boolean>(false);
    readonly showDefaultPreview = input<boolean>(true);
    /** Only exercise forms supply this service. Other Markdown editors need no rendering dependencies. */
    readonly statementPreviewRenderer = input<ProblemStatementRenderService>();
    readonly useDefaultMarkdownEditorOptions = input<boolean>(true);
    readonly showEditButton = input<boolean>(true);

    /**
     * If set to true, the editor will grow and shrink to fit its content. However, the height will still be constrained by {@link resizableMinHeight} and {@link resizableMaxHeight}.
     * In particular, an empty editor will have the height of {@link resizableMinHeight} upon initialization, no matter what value {@link initialEditorHeight} has.
     */
    readonly linkEditorHeightToContentHeight = input<boolean>(false);

    /**
     * The initial height the editor should have.
     */
    readonly initialEditorHeight = input<MarkdownEditorHeight>(MarkdownEditorHeight.SMALL);

    /**
     * If true, the editor height is managed externally by the parent container.
     * The editor will try to grow to fill the available space rather than managing its own height.
     * Use this when embedding the editor in a container that controls layout (e.g., code editor view).
     */
    readonly externalHeight = input<boolean>(false);

    readonly resizableMaxHeight = input<MarkdownEditorHeight>(MarkdownEditorHeight.LARGE);
    readonly resizableMinHeight = input<MarkdownEditorHeight>(MarkdownEditorHeight.SMALL);

    readonly defaultActions = input<TextEditorAction[]>([
        new BoldAction(),
        new ItalicAction(),
        new UnderlineAction(),
        new StrikethroughAction(),
        new QuoteAction(),
        new CodeAction(),
        new CodeBlockAction('java'),
        new UrlAction(),
        new AttachmentAction(),
        new OrderedListAction(),
        new BulletedListAction(),
    ]);

    readonly headerActions = input<TextEditorActionGroup<HeadingAction> | undefined>(
        new TextEditorActionGroup<HeadingAction>(
            'artemisApp.multipleChoiceQuestion.editor.style',
            [1, 2, 3].map((level) => new HeadingAction(level)),
            undefined,
        ),
    );

    readonly colorAction = input<ColorAction | undefined>(new ColorAction());
    readonly domainActions = input<TextEditorDomainAction[]>([]);
    readonly artemisIntelligenceActions = input<TextEditorAction[]>([]);
    /** Hides the menu with the AI actions. The actions are only read once, so removing them later has no effect. */
    readonly showArtemisIntelligence = input(true);
    readonly metaActions = input<TextEditorAction[]>([new FullscreenAction()]);

    readonly enableExerciseReviewComments = input<boolean>(false);
    readonly showLocationWarning = input<boolean>(false);

    /**
     * The id of an element that describes the editor's content (for example a form validation error),
     * forwarded to the inner Monaco textarea as `aria-describedby`. Only the textarea is a tab stop
     * and screen readers announce `aria-describedby` from the focused control, so setting the attribute
     * on the host wrapper would not reach the editing control.
     */
    readonly ariaDescribedBy = input<string | undefined>(undefined);

    /** Forwards `aria-invalid` to the inner Monaco textarea. */
    readonly ariaInvalid = input<boolean>(false);

    readonly isAiLoading = input<boolean>(false);
    readonly showMarkdownInfoText = input<boolean>(true);
    /**
     * Shows the editor as a field of a form: one frame around the toolbar, the text and a single row for the attachments, the Markdown help
     * and what is projected as `editorStatus`.
     */
    readonly framed = input(false);
    /** Whether the editor is read-only */
    readonly isReadOnly = input<boolean>(false);

    readonly mode = input<MonacoEditorMode>('normal');

    readonly renderSideBySide = input<boolean>(true);

    /** Emits diff line change information when in diff mode */
    readonly diffLineChange = output<{ ready: boolean; lineChange: LineChange }>();

    readonly onPreviewSelect = output<void>();
    readonly onEditSelect = output<void>();
    readonly onBlurEditor = output<void>();
    readonly textWithDomainActionsFound = output<TextWithDomainAction[]>();
    readonly onDefaultPreviewHtmlChanged = output<SafeHtml | undefined>();
    readonly onLeaveVisualTab = output<void>();

    readonly onAddReviewComment = output<{ lineNumber: number; fileName: string }>();
    readonly onNavigateToReviewCommentLocation = output<ReviewThreadLocation>();
    readonly onApplyInlineFix = output<{ threadId: number }>();

    /** Emits when user selects lines in the editor (includes selectedText, position, and column info for inline refinement) */
    readonly onSelectionChange = output<EditorSelectionWithPosition | undefined>();

    private previewSubscription?: Subscription;
    private previewedMarkdown?: string;
    readonly defaultPreviewHtml = signal<SafeHtml | undefined>(undefined);
    /** The id of the currently active tab. */
    readonly activeTab = signal<string>(TAB_EDIT_ID);
    readonly inPreviewMode = signal<boolean>(false);
    readonly inVisualMode = signal<boolean>(false);
    readonly inEditMode = signal<boolean>(true);
    /** Tracks whether the visual content has been activated at least once. It is rendered on first activation and kept in the DOM afterwards. */
    protected readonly visualTabActivated = signal<boolean>(false);
    readonly uniqueMarkdownEditorId = signal<string>(undefined!);
    resizeObserver?: ResizeObserver;
    /** Disposable for the selection change listener */
    private selectionChangeDisposable?: { dispose: () => void };
    /** Disposable for the scroll change listener used to hide the inline refinement button on editor scroll */
    private scrollChangeDisposable?: { dispose: () => void };
    /** Cached model selection used to re-compute screen position after scroll */
    private cachedSelection?: CachedSelectionWithText;
    /** Window scroll handler reference, stored so it can be removed in ngOnDestroy. */
    private windowScrollHandler?: () => void;
    /** Reactive translated label for the "Your Original" diff-pane header (updates on language change). */
    protected readonly diffOriginalLabel = toSignal(this.translateService.stream('artemisApp.programmingExercise.problemStatement.diffView.originalLabel'), { initialValue: '' });
    /** Reactive translated label for the "AI Suggestion" diff-pane header (updates on language change). */
    protected readonly diffSuggestionLabel = toSignal(this.translateService.stream('artemisApp.programmingExercise.problemStatement.diffView.suggestionLabel'), {
        initialValue: '',
    });
    /** Reactive translated hint text for the unified diff view (updates on language change). */
    protected readonly diffUnifiedHint = toSignal(this.translateService.stream('artemisApp.programmingExercise.problemStatement.diffView.unifiedHint'), { initialValue: '' });
    /** Pixel width of the original (left) pane in the diff editor, used to align header labels with the sash. */
    protected readonly diffOriginalPaneWidth = signal<number | undefined>(undefined);
    readonly targetWrapperHeight = signal<number | undefined>(undefined);
    readonly minWrapperHeight = signal<number | undefined>(undefined);
    readonly isResizing = signal<boolean>(false);
    /**
     * The actions to display in the editor, grouped by type. Snapshotted once in {@link ngAfterContentInit} from the
     * action inputs, intentionally kept in lock-step with the one-time action registration in {@link ngAfterViewInit}:
     * the toolbar only ever shows actions that are actually registered on the editor, so a button can never trigger
     * an unregistered action.
     */
    readonly displayedActions = signal<MarkdownActionsByGroup>({
        style: [],
        standard: [],
        header: [],
        color: undefined,
        domain: { withoutOptions: [], withOptions: [] },
        artemisIntelligence: [],
        meta: [],
    });

    /** Whether a framed editor is so narrow that the toolbar shows the essential buttons and the tabs as icons. */
    protected readonly compactToolbar = signal(false);
    /** Whether the compact toolbar shows all buttons, in one line that scrolls. */
    protected readonly toolbarExpanded = signal(false);
    protected readonly toolbarToggleLabel = computed(() => 'artemisApp.markdownEditor.' + (this.toolbarExpanded() ? 'fewerOptions' : 'moreOptions'));
    protected readonly toolbarActionsId = computed(() => 'markdown-toolbar-' + this.uniqueMarkdownEditorId());
    protected readonly toolbarActions = computed<MarkdownActionsByGroup>(() => {
        const actions = this.displayedActions();
        if (!this.compactToolbar() || this.toolbarExpanded()) {
            return actions;
        }
        return {
            style: actions.style.filter((action) => [BoldAction, ItalicAction, BulletedListAction].some((essential) => action instanceof essential)),
            standard: [],
            header: [],
            color: undefined,
            domain: { withoutOptions: [], withOptions: [] },
            artemisIntelligence: [],
            meta: [],
        };
    });

    /**
     * Color mapping from hex codes to CSS class names.
     */
    readonly colorToClassMap = new Map<string, string>([
        ['#ca2024', 'red'],
        ['#3ea119', 'green'],
        ['#ffffff', 'white'],
        ['#000000', 'black'],
        ['#fffa5c', 'yellow'],
        ['#0d3cc2', 'blue'],
        ['#b05db8', 'lila'],
        ['#d86b1f', 'orange'],
    ]);

    readonly colors: string[] = [...this.colorToClassMap.keys()];
    allowedFileExtensions = signal<string>(UPLOAD_MARKDOWN_FILE_EXTENSIONS.map((ext) => `.${ext}`).join(', ')).asReadonly();

    static readonly TAB_EDIT = TAB_EDIT_ID;
    static readonly TAB_PREVIEW = TAB_PREVIEW_ID;
    static readonly TAB_VISUAL = TAB_VISUAL_ID;
    // Icons
    protected readonly faQuestionCircle = faQuestionCircle;
    protected readonly faSpinner = faSpinner;
    protected readonly faChevronLeft = faChevronLeft;
    protected readonly faEllipsis = faEllipsis;
    protected readonly faEye = faEye;
    protected readonly faGripLines = faGripLines;
    protected readonly faObjectGroup = faObjectGroup;
    protected readonly faPen = faPen;
    protected readonly facArtemisIntelligence = facArtemisIntelligence;
    // We cannot reference these static fields in the template, so we expose them here.
    protected readonly TAB_EDIT = MarkdownEditorMonacoComponent.TAB_EDIT;
    protected readonly TAB_PREVIEW = MarkdownEditorMonacoComponent.TAB_PREVIEW;
    protected readonly TAB_VISUAL = MarkdownEditorMonacoComponent.TAB_VISUAL;

    // Lazy manager creation must invalidate draft checks made before it exists.
    private readonly reviewCommentManagerValue = signal<ReviewCommentWidgetManager | undefined>(undefined);

    private get reviewCommentManager(): ReviewCommentWidgetManager | undefined {
        return this.reviewCommentManagerValue();
    }

    private set reviewCommentManager(manager: ReviewCommentWidgetManager | undefined) {
        this.reviewCommentManagerValue.set(manager);
    }

    constructor() {
        this.uniqueMarkdownEditorId.set('markdown-editor-' + generateUuid());

        // Keep the live content and the Monaco editor in sync with the markdown input. This mirrors the previous
        // `set markdown(...)` side effect: an incoming binding value updates the editor (where `setText` guards
        // against redundant updates) WITHOUT emitting markdownChange. The editor is read
        // untracked so this only reacts to input changes, not to the editor first becoming available (initial content
        // is set in {@link ngAfterViewInit}).
        effect(() => {
            const value = this.markdown();
            if (value !== undefined && value === this.pendingMarkdownEcho) {
                this.pendingMarkdownEcho = undefined;
                return;
            }
            this.pendingMarkdownEcho = undefined;
            this.currentMarkdown.set(value);
            untracked(() => this.applyMarkdownToEditor(value));
        });

        effect(() => {
            this.enableExerciseReviewComments();
            this.exerciseReviewCommentService.threads();
            this.renderEditorWidgets();
            this.updateReviewCommentButton();
        });

        effect(() => {
            this.showLocationWarning();
            const threads = this.exerciseReviewCommentService.threads();
            this.reviewCommentManager?.updateDraftInputs();
            this.reviewCommentManager?.tryUpdateThreadInputs(threads);
        });

        // Forward `aria-describedby` / `aria-invalid` to the inner Monaco textarea once it exists so screen readers
        // announce the described content (such as a form validation error) when focus lands on the editing control.
        effect(() => {
            // Depend on the signals so the sync re-runs when either input changes; the sync method reads them again
            // so a direct call from the mode-change callback (where the new diff-mode textarea has just appeared)
            // picks up the current values too.
            this.ariaDescribedBy();
            this.ariaInvalid();
            this.monacoEditor();
            this.syncAriaAttributes();
        });

        // Adjust editor dimensions when mode changes (e.g. entering/leaving diff mode).
        // Skip the initial run: the editor is already laid out by ngAfterViewInit, and an
        // extra layout() call in tests triggers Monaco's monospace-font-assumption scheduler.
        let lastObservedMode: MonacoEditorMode | undefined;
        effect(() => {
            const currentMode = this.mode();
            if (lastObservedMode !== undefined && lastObservedMode !== currentMode) {
                untracked(() => {
                    afterNextRender(
                        () => {
                            if (this.monacoEditor()) {
                                this.adjustEditorDimensions();
                                // Mode changes do not touch the ARIA inputs, so the aria effect does not re-run; a diff
                                // editor materialised here needs the current values pushed into its new textarea.
                                this.syncAriaAttributes();
                            }
                        },
                        { injector: this.injector },
                    );
                });
            }
            lastObservedMode = currentMode;
        });
    }

    /**
     * Pushes the current `ariaDescribedBy` / `ariaInvalid` inputs into the active Monaco editor's accessible
     * editing control (the element that actually receives focus and that screen readers describe). Safe to call
     * before the editor exists; it just no-ops in that case. Monaco uses an input `<textarea>` on older builds
     * and a `div.native-edit-context` (role=textbox, backed by the EditContext API) on newer ones; the sync
     * covers whichever the active editor currently renders so Chromium users get the same wiring as the textarea
     * path.
     */
    private syncAriaAttributes(): void {
        const target = this.monacoEditor()?.getActiveEditor()?.getDomNode()?.querySelector<HTMLElement>('textarea, .native-edit-context');
        if (target) {
            this.applyAriaAttributesToTextarea(target, this.ariaDescribedBy(), this.ariaInvalid());
        }
    }

    /**
     * Renders review comment widgets inside the editor.
     */
    protected renderEditorWidgets() {
        // Bail out until the editor is ready
        if (!this.monacoEditor()) {
            return;
        }

        if (this.enableExerciseReviewComments()) {
            // Avoid tracking UI-only signals (e.g. showLocationWarning) as rerender dependencies.
            untracked(() => this.getReviewCommentManager()?.renderWidgets());
        } else {
            this.reviewCommentManager?.disposeAll();
            this.monacoEditor()!.clearLineDecorationsHoverButton();
        }
    }

    ngAfterContentInit(): void {
        // Affects the template - done in this method to avoid ExpressionChangedAfterItHasBeenCheckedErrors.
        this.targetWrapperHeight.set(!this.externalHeight() ? this.initialEditorHeight().valueOf() : undefined);
        this.minWrapperHeight.set(this.getMinWrapperHeight());
        // Snapshot the displayed actions once, in lock-step with the registration performed in ngAfterViewInit.
        this.displayedActions.set(this.buildDisplayedActions());
    }

    filterDisplayedActions<T extends TextEditorAction>(actions: T[]): T[] {
        return actions.filter((action) => !action.hideInEditor);
    }

    filterDisplayedAction<T extends TextEditorAction>(action?: T): T | undefined {
        return action?.hideInEditor ? undefined : action;
    }

    /**
     * Groups the action inputs (filtering out actions hidden in the editor) into the structure consumed by the
     * toolbar template. Computed once at init so the displayed toolbar matches the registered action set.
     */
    private buildDisplayedActions(): MarkdownActionsByGroup {
        const domainActions = this.domainActions();
        return {
            style: this.filterDisplayedActions(this.defaultActions()).filter((action) => action instanceof TextStyleTextEditorAction),
            standard: this.filterDisplayedActions(this.defaultActions()).filter((action) => !(action instanceof TextStyleTextEditorAction)),
            header: this.filterDisplayedActions(this.headerActions()?.actions ?? []),
            color: this.filterDisplayedAction(this.colorAction()),
            domain: {
                withoutOptions: this.filterDisplayedActions(domainActions.filter((action) => !(action instanceof TextEditorDomainActionWithOptions))),
                withOptions: this.filterDisplayedActions(domainActions.filter((action) => action instanceof TextEditorDomainActionWithOptions)),
            },
            artemisIntelligence: this.filterDisplayedActions(this.artemisIntelligenceActions() ?? []),
            meta: this.filterDisplayedActions(this.metaActions()),
        };
    }

    ngAfterViewInit(): void {
        this.adjustEditorDimensions();
        this.monacoEditor()!.setWordWrap(true);
        // Use the live content (covers an imperative setMarkdown() made before the editor was ready) and fall back to the input.
        this.monacoEditor()!.changeModel('markdown-content.custom-md', this.currentMarkdown() ?? this.markdown() ?? '', 'custom-md');
        this.resizeObserver = new ResizeObserver(() => {
            this.adjustEditorDimensions();
        });
        this.resizeObserver.observe(this.wrapper().nativeElement);
        // Prevents the file upload footer from disappearing when switching between preview and editor.
        if (this.fileUploadFooter()?.nativeElement) {
            this.resizeObserver.observe(this.fileUploadFooter()!.nativeElement);
        }
        if (this.actionPalette()?.nativeElement) {
            this.resizeObserver.observe(this.actionPalette()!.nativeElement);
        }
        [
            this.defaultActions(),
            this.headerActions()?.actions ?? [],
            this.domainActions(),
            ...(this.colorAction() ? [this.colorAction()!] : []),
            ...this.artemisIntelligenceActions(),
            this.metaActions(),
        ]
            .flat()
            .forEach((action) => {
                if (action instanceof FullscreenAction) {
                    // We include the full element if the initial height is set to 'external' so the editor is resized to fill the screen, and in a frame to keep its last row.
                    action.element = this.isHeightManagedExternally() || this.framed() ? this.fullElement().nativeElement : this.wrapper().nativeElement;
                } else if (this.enableFileUpload() && action instanceof AttachmentAction) {
                    action.setUploadCallback(this.embedFiles.bind(this));
                    action.setOpenFileDialogCallback(this.openFilePicker.bind(this));
                }
                this.monacoEditor()!.registerAction(action);
            });

        if (this.useDefaultMarkdownEditorOptions()) {
            this.monacoEditor()!.applyOptionPreset(DEFAULT_MARKDOWN_EDITOR_OPTIONS);
        }

        // Set up selection change listener for inline comments/refinement.
        this.selectionChangeDisposable = this.monacoEditor()!.onSelectionChange((selection) => {
            if (selection) {
                // Get selected text for inline refinement
                const model = this.monacoEditor()!.getModel();
                const selectedText = model ? model.getValueInRange(selection) : '';

                // Only emit if there's actual text selected (not just cursor movement)
                if (selectedText.trim().length === 0) {
                    this.cachedSelection = undefined;
                    this.onSelectionChange.emit(undefined);
                    return;
                }

                // Cache the selection so scroll events can re-compute position
                this.cachedSelection = {
                    startLine: selection.startLineNumber,
                    endLine: selection.endLineNumber,
                    startColumn: selection.startColumn,
                    endColumn: selection.endColumn,
                    selectedText,
                };

                this.emitSelectionWithScreenPosition();
            } else {
                this.cachedSelection = undefined;
                this.onSelectionChange.emit(undefined);
            }
        });

        // Hide the inline refinement button whenever any scroll occurs (editor-internal or page).
        const hideOnScroll = () => {
            this.cachedSelection = undefined;
            this.onSelectionChange.emit(undefined);
        };
        this.scrollChangeDisposable = this.monacoEditor()!.onScrollChange(hideOnScroll);
        this.windowScrollHandler = hideOnScroll;
        window.addEventListener('scroll', hideOnScroll, { passive: true, capture: true });
    }

    /**
     * Computes the screen position from the cached selection and emits the selection event.
     * If the selection end is scrolled off-screen (coords are null), emits undefined to hide the button.
     */
    private emitSelectionWithScreenPosition(): void {
        if (!this.cachedSelection) {
            return;
        }

        const endPosition = { lineNumber: this.cachedSelection.endLine, column: this.cachedSelection.endColumn };
        const coords = this.monacoEditor()!.getScrolledVisiblePosition(endPosition);
        const editorDom = this.monacoEditor()!.getDomNode();

        if (!coords || !editorDom) {
            this.onSelectionChange.emit(undefined);
            return;
        }

        const editorRect = editorDom.getBoundingClientRect();
        const screenPosition = {
            top: editorRect.top + coords.top + coords.height + FLOATING_BUTTON_VERTICAL_OFFSET,
            left: editorRect.left + coords.left,
        };

        this.onSelectionChange.emit({
            startLine: this.cachedSelection.startLine,
            endLine: this.cachedSelection.endLine,
            startColumn: this.cachedSelection.startColumn,
            endColumn: this.cachedSelection.endColumn,
            selectedText: this.cachedSelection.selectedText,
            screenPosition,
        });
    }

    /**
     * Constrains the drag position of the resize handle.
     * @param pointerPosition The current mouse position while dragging.
     */
    constrainDragPosition = (pointerPosition: Point): Point => {
        // We do not want to drag past the minimum or maximum height.
        // x is not used, so we can ignore it.
        const minY = this.wrapper().nativeElement.getBoundingClientRect().top + this.getMinWrapperHeight();
        const maxY = this.wrapper().nativeElement.getBoundingClientRect().top + this.resizableMaxHeight();
        return {
            x: pointerPosition.x,
            y: Math.min(maxY, Math.max(minY, pointerPosition.y)),
        };
    };

    ngOnDestroy(): void {
        this.previewSubscription?.unsubscribe();
        this.resizeObserver?.disconnect();
        this.selectionChangeDisposable?.dispose();
        this.scrollChangeDisposable?.dispose();
        if (this.windowScrollHandler) {
            window.removeEventListener('scroll', this.windowScrollHandler, { capture: true });
            this.windowScrollHandler = undefined;
        }
        this.cachedSelection = undefined;
        this.reviewCommentManager?.disposeAll();
        this.monacoEditor()?.clearLineDecorationsHoverButton();
    }

    onTextChanged(event: { text: string; fileName: string }): void {
        // A user edit updates the live content, re-applies it to the editor, and notifies
        // bound parents via markdownChange. Programmatic updates go through the input effect / setMarkdown and do NOT
        // emit, preserving the legacy distinction between binding updates and user edits.
        this.currentMarkdown.set(event.text);
        this.applyMarkdownToEditor(event.text);
        this.pendingMarkdownEcho = event.text;
        this.markdownChange.emit(event.text);
    }

    /**
     * Emits a user edit that is still inside the textChanged debounce window as {@link markdownChange} right away.
     * Call this before reading the bound value for an immediate action such as submitting a message.
     */
    flushPendingTextChange(): void {
        this.monacoEditor()?.flushPendingTextChange();
    }

    /**
     * Imperatively sets the markdown content (live value + editor), WITHOUT emitting markdownChange. This mirrors the
     * legacy `editor.markdown = value` input setter and is intended for consumers holding a reference to this editor.
     * @param value The markdown content to apply.
     */
    setMarkdown(value: string | undefined): void {
        this.currentMarkdown.set(value);
        this.applyMarkdownToEditor(value);
    }

    /**
     * Pushes the given content into the Monaco editor if it is available. setText guards against redundant updates.
     * @param value The content to apply.
     */
    private applyMarkdownToEditor(value: string | undefined): void {
        this.monacoEditor()?.setText(value ?? '');
    }

    /**
     * Applies the given accessibility attributes to Monaco's accessible editing control (either the inner
     * `<textarea>` or the newer `div.native-edit-context` role=textbox element) so screen readers reach them
     * when focus is on that control. The host wrapper would be ignored. Exposed for direct unit testing
     * because the hosting effect depends on Monaco having been initialized.
     */
    applyAriaAttributesToTextarea(target: HTMLElement, describedBy: string | undefined, invalid: boolean): void {
        if (describedBy) {
            target.setAttribute('aria-describedby', describedBy);
        } else {
            target.removeAttribute('aria-describedby');
        }
        target.setAttribute('aria-invalid', invalid ? 'true' : 'false');
    }

    /**
     * Called when the user moves the resize handle.
     * @param event The drag event caused by the user moving the resize handle.
     */
    onResizeMoved(event: CdkDragMove) {
        // This prevents the element from escaping its boundaries when being dragged. This is necessary because
        event.source.reset();
        // The editor's bottom edge becomes the top edge of the handle.
        this.targetWrapperHeight.set(
            event.pointerPosition.y - this.wrapper().nativeElement.getBoundingClientRect().top - this.getElementClientHeight(this.resizePlaceholder()) / 2,
        );
    }

    /**
     * Adjusts the height of the element when the content height changes.
     * @param newContentHeight The new height of the content in the editor.
     */
    onContentHeightChanged(newContentHeight: number | undefined): void {
        // Upon switching back from the preview tab, the file upload footer will briefly have a height of 0. We ignore this case to avoid an incorrect height.
        if (this.linkEditorHeightToContentHeight() && !(this.fileUploadFooter() && this.getElementClientHeight(this.fileUploadFooter()) === 0)) {
            const totalHeight = (newContentHeight ?? 0) + this.getElementClientHeight(this.fileUploadFooter()) + this.getElementClientHeight(this.actionPalette());
            // Clamp the height so it is between the minimum and maximum height.
            this.targetWrapperHeight.set(Math.max(this.getMinWrapperHeight(), Math.min(this.resizableMaxHeight(), totalHeight)));
        }
    }

    /**
     * Computes the minimum height of the toolbar and the text together. In a frame it grows with the toolbar, so that the text never disappears.
     */
    private getMinWrapperHeight(): number {
        const minHeight = this.resizableMinHeight().valueOf();
        return this.framed() ? Math.max(minHeight, this.getElementClientHeight(this.actionPalette()) + MIN_TEXT_HEIGHT_IN_FRAME) : minHeight;
    }

    /**
     * Computes the height of the editor based on the other elements displayed. We compute this directly to avoid layout issues with the Monaco editor.
     * The height of the editor is the height of the wrapper (or the full element, if the height is external) minus the height of the file upload footer and the action palette.
     */
    getEditorHeight(): number {
        // We always use the wrapper height, as it is correctly sized by the flexbox layout in all cases (external or internal height).
        const elementHeight = this.getElementClientHeight(this.wrapper());
        const fileUploadFooterHeight = this.getElementClientHeight(this.fileUploadFooter());
        const actionPaletteHeight = this.getElementClientHeight(this.actionPalette());
        const diffHeaderHeight = this.getElementClientHeight(this.diffHeader());
        return Math.max(0, elementHeight - fileUploadFooterHeight - actionPaletteHeight - diffHeaderHeight - BORDER_HEIGHT_OFFSET);
    }

    /**
     * Get the client height of the given element. If no element is provided, 0 is returned.
     * @param element The element to get the client height of.
     */
    getElementClientHeight(element?: ElementRef): number {
        return element?.nativeElement?.clientHeight ?? 0;
    }

    /**
     * Computes the width the editor can take up. To prevent the editor from obscuring the border, we subtract a fixed offset.
     */
    getEditorWidth(): number {
        return this.wrapper().nativeElement.clientWidth - BORDER_WIDTH_OFFSET;
    }

    /** An editor that has no width yet, as in a hidden part of the page, does not count as narrow. */
    private isNarrow(): boolean {
        const width = this.wrapper().nativeElement.clientWidth;
        return width > 0 && width < COMPACT_TOOLBAR_MAX_WIDTH;
    }

    /**
     * Adjust the dimensions of the editor to fit the available space.
     */
    adjustEditorDimensions(): void {
        this.compactToolbar.set(this.framed() && this.isNarrow());
        this.minWrapperHeight.set(this.getMinWrapperHeight());
        this.onContentHeightChanged(this.monacoEditor()!.getContentHeight());
        const editorHeight = this.getEditorHeight();
        this.monacoEditor()!.layoutWithFixedSize(this.getEditorWidth(), editorHeight);
        // Prevents an issue with line wraps in the editor
        this.monacoEditor()!.layout();
    }

    /**
     * Called when a nav tab is shown. Adjusts editor dimensions and focuses the editor if the edit tab is active.
     */
    onTabShown(): void {
        if (this.inEditMode()) {
            this.adjustEditorDimensions();
            this.monacoEditor()!.focus();
        }
    }

    /**
     * Called when the user changes the active tab. Tracks the active tab and the resulting mode, emits the
     * appropriate selection events, parses the markdown when leaving the edit/visual tab, and re-lays out and
     * focuses the editor once the edit tab has been rendered.
     * @param nextId The id of the newly activated tab.
     */
    onTabChange(nextId: string | number | undefined): void {
        const previousId = this.activeTab();
        const newId = `${nextId}`;
        if (previousId === newId) {
            return;
        }
        this.activeTab.set(newId);
        this.inPreviewMode.set(newId === this.TAB_PREVIEW);
        this.inVisualMode.set(newId === this.TAB_VISUAL);
        this.inEditMode.set(newId === this.TAB_EDIT);
        if (newId === this.TAB_VISUAL) {
            this.visualTabActivated.set(true);
        }

        if (this.inEditMode()) {
            this.onEditSelect.emit();
        } else if (this.inPreviewMode()) {
            this.onPreviewSelect.emit();
        }
        this.updateReviewCommentButton();

        // Some components need to know when the user leaves the visual tab, as it might make changes to the underlying data.
        if (previousId === this.TAB_VISUAL) {
            this.onLeaveVisualTab.emit();
        }

        // Parse the markdown when switching away from the edit tab or from visual to preview mode, as the visual mode may make changes to the markdown.
        if (previousId === this.TAB_EDIT || (previousId === this.TAB_VISUAL && this.inPreviewMode())) {
            // Preview must read Monaco synchronously because textChanged is debounced.
            this.flushLiveMarkdownAndParse();
        }

        // Mirror ngbNav's `(shown)` event: re-layout and focus the editor once the edit tab content is visible.
        if (this.inEditMode()) {
            afterNextRender(() => this.onTabShown(), { injector: this.injector });
        }
    }

    onDiffChanged(event: { ready: boolean; lineChange: LineChange }): void {
        this.diffLineChange.emit(event);
    }

    onDiffOriginalPaneLayoutChanged(originalWidth: number): void {
        this.diffOriginalPaneWidth.set(originalWidth);
    }

    /**
     * Reads Monaco's live buffer into {@link currentMarkdown} (user edits may still be inside the
     * textChanged debounce window), then runs {@link parseMarkdown}.
     */
    flushLiveMarkdownAndParse(domainActionsToCheck: TextEditorDomainAction[] = this.domainActions()): void {
        const liveMarkdown = this.monacoEditor()?.getText();
        if (liveMarkdown !== undefined) {
            this.currentMarkdown.set(liveMarkdown);
        }
        this.parseMarkdown(domainActionsToCheck);
    }

    parseMarkdown(domainActionsToCheck: TextEditorDomainAction[] = this.domainActions()): void {
        const markdown = this.currentMarkdown();
        this.previewSubscription?.unsubscribe();
        if (this.showDefaultPreview()) {
            const renderer = this.statementPreviewRenderer();
            const serverPreview = markdown && (renderer ?? this.markdownRenderer).enabled();
            // The formatted preview of the same text stays until the server answers. The class shows a new text as Markdown only if that takes long.
            if (serverPreview && markdown !== this.previewedMarkdown) {
                const pending = document.createElement('pre');
                pending.className = 'statement-source';
                pending.textContent = markdown;
                this.defaultPreviewHtml.set(pending.outerHTML);
            }
            const render = serverPreview ? timer(600).pipe(switchMap(() => (renderer ? renderer.render(markdown) : from(this.markdownRenderer.render(markdown))))) : of(undefined);
            this.previewSubscription = render.subscribe((html) => {
                // The services sanitize the HTML of the server with DOMPurify.
                this.defaultPreviewHtml.set(html === undefined ? this.artemisMarkdown.safeHtmlForMarkdown(markdown) : this.statementSanitizer.bypassSecurityTrustHtml(html)); // NOSONAR // nosemgrep
                this.previewedMarkdown = markdown;
                this.onDefaultPreviewHtmlChanged.emit(this.defaultPreviewHtml());
            });
        }
        if (domainActionsToCheck.length && markdown) {
            this.textWithDomainActionsFound.emit(parseMarkdownForDomainActions(markdown, domainActionsToCheck));
        }
    }

    /**
     * Called when the user selects a file to upload.
     * @param event The change event of the file input that contains the files to upload.
     */
    onFileUpload(event: Event): void {
        const inputElement = event.target as HTMLInputElement;
        if (inputElement.files && inputElement.files.length >= 1) {
            this.embedFiles(Array.from(inputElement.files), inputElement);
        }
    }

    /**
     * Opens the file picker dialog to allow the user to select files for upload.
     */
    openFilePicker(): void {
        this.fileUploadInput()?.nativeElement.click();
    }

    /**
     * Called when the user drops files into the editor.
     * @param event The drag event that contains the files.
     */
    onFileDrop(event: DragEvent): void {
        event.preventDefault();
        if (event.dataTransfer?.files.length) {
            this.embedFiles(Array.from(event.dataTransfer.files));
        }
    }

    /**
     * Embed the given files into the editor by uploading them and inserting the appropriate markdown.
     * For PDFs, a link to the file is inserted. For other files, the file is embedded as an image.
     * @param files The files to embed.
     * @param inputElement The input element that contains the files. If provided, the input element will be reset.
     */
    embedFiles(files: File[], inputElement?: HTMLInputElement): void {
        if (!this.enableFileUpload()) {
            return;
        }
        files.forEach((file) => {
            void this.fileUploaderService
                .uploadMarkdownFile(file, this.courseId() ?? this.courseIdFromRoute())
                .then(
                    (response) => this.processFileUploadResponse(response, file),
                    (error) => {
                        this.alertService.addAlert({
                            type: AlertType.DANGER,
                            message: error.message,
                            disableTranslation: true,
                        });
                    },
                )
                .then(() => this.resetInputElement(inputElement));
        });
    }

    /**
     * Determines the course id of the current route by walking the active route tree from the root to the deepest child.
     * @return the id of the closest route segment with a numeric `courseId` parameter, or undefined if the page has no course
     */
    private courseIdFromRoute(): number | undefined {
        let courseId: number | undefined;
        let route: ActivatedRouteSnapshot | null = this.router.routerState.snapshot.root;
        while (route) {
            const parameter = Number(route.params['courseId']);
            if (Number.isInteger(parameter) && parameter > 0) {
                courseId = parameter;
            }
            route = route.firstChild;
        }
        return courseId;
    }

    private processFileUploadResponse(response: FileUploadResponse, file: File): void {
        const extension = file.name.split('.').last()?.toLocaleLowerCase();

        const attachmentAction: AttachmentAction | undefined = this.defaultActions().find((action) => action instanceof AttachmentAction);
        const urlAction: UrlAction | undefined = this.defaultActions().find((action) => action instanceof UrlAction);
        if (!attachmentAction || !urlAction || !response.path) {
            throw new Error('Cannot process file upload.');
        }
        const payload = { text: file.name, url: response.path };
        if (extension !== 'pdf') {
            // Embedded image
            attachmentAction?.executeInCurrentEditor(payload);
        } else {
            // For PDFs, just link to the file
            urlAction?.executeInCurrentEditor(payload);
        }
    }

    private resetInputElement(inputElement?: HTMLInputElement): void {
        if (inputElement) {
            inputElement.value = '';
        }
    }

    /**
     * Callback when a color is selected in the color picker.
     * @param color The hex code of the selected color.
     */
    onSelectColor(color: string): void {
        const colorName = this.colorToClassMap.get(color);
        if (colorName) {
            this.colorAction()?.executeInCurrentEditor({ color: colorName });
        }
    }

    /**
     * Runs the action that was chosen in a toolbar popover and closes the popover. Once it is gone, the popover hands
     * focus back to the button that opened it, which would override the focus the action gave the editor, so the
     * editor takes focus again after that. Dismissing the popover without a choice keeps the focus on the button.
     * @param popover The popover that contains the chosen item.
     * @param run Applies the chosen item to the editor.
     */
    protected runFromPopover(popover: TumAetUiPopoverComponent, run: () => void): void {
        if (popover.isOpen()) {
            const subscription = popover.closed.subscribe(() => {
                subscription.unsubscribe();
                this.monacoEditor()?.focus();
            });
        }
        run();
        popover.close();
    }

    /**
     * Check if the editor height is managed externally. This determines if the editor should grow to fill available space, rather than managing its own height.
     * @private
     */
    private isHeightManagedExternally(): boolean {
        return this.externalHeight();
    }

    /**
     * Applies the given option preset to the Monaco editor.
     * @param preset The preset to apply.
     */
    applyOptionPreset(preset: MonacoEditorOptionPreset): void {
        this.monacoEditor()!.applyOptionPreset(preset);
    }

    private updateReviewCommentButton(): void {
        if (!this.enableExerciseReviewComments() && !this.reviewCommentManager) {
            return;
        }
        this.getReviewCommentManager()?.updateHoverButton();
    }

    clearReviewCommentDrafts(): void {
        this.reviewCommentManager?.clearDrafts();
    }

    hasReviewCommentDrafts(): boolean {
        return this.reviewCommentManager?.hasDrafts() ?? false;
    }

    private getReviewCommentManager(): ReviewCommentWidgetManager | undefined {
        if (!this.monacoEditor()) {
            return undefined;
        }
        if (!this.reviewCommentManager) {
            this.reviewCommentManager = new ReviewCommentWidgetManager(this.monacoEditor()!, this.viewContainerRef, {
                hoverButtonClass: REVIEW_COMMENT_HOVER_BUTTON_CLASS,
                shouldShowHoverButton: () => this.enableExerciseReviewComments() && this.inEditMode(),
                canSubmit: () => this.inEditMode() && !this.showLocationWarning(),
                getDraftFileName: () => PROBLEM_STATEMENT_FILE_PATH,
                getDraftContext: () => ({
                    targetType: CommentThreadLocationType.PROBLEM_STATEMENT,
                }),
                getThreads: () => this.exerciseReviewCommentService.threads(),
                filterThread: (thread) => this.isProblemStatementThread(thread),
                getThreadLine: (thread) => this.getProblemStatementThreadLine(thread),
                onAdd: (payload) => this.onAddReviewComment.emit(payload),
                onApplyInlineFix: ({ thread }) => this.onApplyInlineFix.emit({ threadId: thread.id }),
                onNavigateToLocation: (location) => this.onNavigateToReviewCommentLocation.emit(location),
                showLocationWarning: () => this.showLocationWarning(),
            });
        }
        return this.reviewCommentManager;
    }

    private isProblemStatementThread(thread: CommentThread): boolean {
        return thread.targetType === CommentThreadLocationType.PROBLEM_STATEMENT;
    }

    private getProblemStatementThreadLine(thread: CommentThread): number {
        return (thread.lineNumber ?? thread.initialLineNumber ?? 1) - 1;
    }

    /**
     * Gets the current selection in the editor.
     * @returns The current selection or undefined.
     */
    getSelection(): { startLine: number; endLine: number; startColumn: number; endColumn: number } | undefined {
        if (!this.monacoEditor()) {
            return undefined;
        }
        const sel = this.monacoEditor()!.getSelection();
        if (!sel) {
            return undefined;
        }
        return {
            startLine: sel.startLineNumber,
            endLine: sel.endLineNumber,
            startColumn: sel.startColumn,
            endColumn: sel.endColumn,
        };
    }

    /**
     * Applies new content to the right (modified) side of the diff editor.
     * In live-synced mode, changes sync immediately as the model is shared.
     * @param content The new content to apply.
     */
    applyDiffContent(content: string): void {
        this.monacoEditor()?.applyDiffContent(content);
    }

    /**
     * Applies the refined content to the editor in diff mode.
     * Alias for applyDiffContent for semantic clarity in refinement workflows.
     * @param refined The new content to show in the modified editor.
     */
    applyRefinedContent(refined: string): void {
        this.applyDiffContent(refined);
    }

    /**
     * Reverts all changes in the diff editor
     * by restoring the snapshot taken when diff mode was entered.
     */
    revertAll(): void {
        this.monacoEditor()?.revertAll();
    }
}
