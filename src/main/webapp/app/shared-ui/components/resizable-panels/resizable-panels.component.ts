import {
    AfterViewInit,
    Component,
    Directive,
    ElementRef,
    Injector,
    OnDestroy,
    TemplateRef,
    afterNextRender,
    computed,
    contentChildren,
    effect,
    inject,
    input,
    output,
    signal,
    untracked,
} from '@angular/core';
import { DOCUMENT } from '@angular/common';
import { IconProp } from '@fortawesome/fontawesome-svg-core';
import { faChevronRight } from '@fortawesome/free-solid-svg-icons/faChevronRight';
import { FaIconComponent } from '@fortawesome/angular-fontawesome';
import { NgTemplateOutlet } from '@angular/common';
import { CdkScrollable } from '@angular/cdk/scrolling';
import { CdkConnectedOverlay, CdkOverlayOrigin, ConnectedPosition } from '@angular/cdk/overlay';
import { faXmark } from '@fortawesome/free-solid-svg-icons/faXmark';
import { TumAetUiSplitterComponent } from '@tumaet/ui-angular/splitter';
import { TumAetUiTabComponent, TumAetUiTabListComponent, TumAetUiTabPanelComponent, TumAetUiTabPanelsComponent, TumAetUiTabsComponent } from '@tumaet/ui-angular/tabs';
import { TranslateDirective } from 'app/foundation/language/translate.directive';
import { ArtemisTranslatePipe } from 'app/foundation/pipes/artemis-translate.pipe';
import { parseJson } from 'app/foundation/util/json.util';

/** A piece of a notice: plain text, or a bold label that stands in for something the bubble cannot show. */
export interface PanelNoticePart {
    text: string;
    bold?: boolean;
}

/** Content of a notice bubble: its pieces in reading order. */
export type PanelNotice = readonly PanelNoticePart[];

@Directive({ selector: 'ng-template[jhiPanel]' })
export class PanelDirective {
    readonly templateRef = inject(TemplateRef);
    /** The panels component this panel is projected into; a panel is always declared inside one. */
    private readonly container = inject(ResizablePanelsComponent);

    readonly label = input.required<string>();
    readonly icon = input<IconProp>();
    readonly iconTemplate = input<TemplateRef<unknown>>();
    /**
     * Keeps the right panels collapsed while it is true on any of them, and opens them when it turns false. Despite the name it is a live
     * state, not only the initial one. It stops having an effect for a ResizablePanels instance as soon as the user has collapsed or
     * expanded the right panel there, by hand or by dragging, so a user choice always wins over it.
     */
    readonly startsCollapsed = input(false);
    /** Number shown as a badge on the tab of this panel, for example unread messages. Nothing is shown for 0. */
    readonly badge = input(0);
    /**
     * Short text shown in a bubble next to the icon of this panel while the right side is collapsed. Clicking the bubble opens the panel.
     * The owner clears it, for example after a few seconds or when {@link visible} turns true.
     */
    readonly notice = input<PanelNotice>();
    /** Emits when the user closes the bubble of {@link notice}. */
    readonly noticeDismiss = output<void>();

    /** Whether the content of this panel is currently shown to the user. */
    readonly visible = computed(() => this.container.isPanelVisible(this));
}

@Component({
    selector: 'jhi-resizable-panels',
    templateUrl: './resizable-panels.component.html',
    styleUrls: ['./resizable-panels.component.css'],
    imports: [
        CdkScrollable,
        CdkConnectedOverlay,
        CdkOverlayOrigin,
        FaIconComponent,
        NgTemplateOutlet,
        TumAetUiSplitterComponent,
        TumAetUiTabsComponent,
        TumAetUiTabListComponent,
        TumAetUiTabComponent,
        TumAetUiTabPanelsComponent,
        TumAetUiTabPanelComponent,
        TranslateDirective,
        ArtemisTranslatePipe,
    ],
})
export class ResizablePanelsComponent implements AfterViewInit, OnDestroy {
    private readonly elementRef = inject<ElementRef<HTMLElement>>(ElementRef);
    private readonly document = inject(DOCUMENT);
    private readonly injector = inject(Injector);

    /** Width in px below which the split collapses into a single tabbed panel */
    readonly collapseBelowPx = input(768);
    /** Use the viewport width for the responsive breakpoint instead of this component's content width. */
    readonly useViewportWidthForCollapse = input(false);
    /**
     * Persists split sizes under this localStorage key across reloads. Without a key, sizes stay in memory.
     */
    readonly storageKey = input<string | undefined>(undefined);
    /** Persists whether the secondary panel is collapsed under this localStorage key. */
    readonly collapsedStateStorageKey = input<string | undefined>(undefined);
    /**
     * Drag-to-collapse threshold (percent). When the right panel is dragged narrower than this, it snaps shut
     * (and the icon rail / collapse buttons reopen it). Restores the split.js `snapOffset` behaviour that the
     * migration dropped. Set to 0 to disable drag-to-collapse.
     */
    readonly collapseSnapPercent = input(12);
    /** Removes the standard content gutter around the primary panel for full-bleed editors or canvases. */
    readonly flushLeftPanel = input(false);
    /**
     * Smallest width (percent) the left panel keeps, so dragging the slider cannot squeeze it away. The right panel
     * needs no such bound, as dragging it narrow collapses it (see {@link collapseSnapPercent}). 0 leaves it unbounded.
     */
    readonly leftMinSizePercent = input(0);
    /**
     * Smallest width (px) the left panel keeps, for content that needs a fixed room whatever the size of the split. It is turned
     * into a share of the split's current width, and the larger of it and {@link leftMinSizePercent} applies. 0 leaves it unbounded.
     */
    readonly leftMinWidthPx = input(0);
    /** Width of the split, which {@link leftMinWidthPx} is a share of; only measured when that minimum is set. */
    private readonly hostWidth = signal(0);
    /**
     * The left minimum, capped so the right panel can still be dragged as wide again as {@link collapseSnapPercent}.
     * A larger minimum would leave every permitted drag below the threshold, so each drag would close the right panel.
     */
    protected readonly effectiveLeftMinSizePercent = computed(() => {
        // The splitter takes its percentages of the space without the gutter
        const availableWidth = this.hostWidth() - ResizablePanelsComponent.GUTTER_SIZE;
        const minSize = Math.max(this.leftMinSizePercent(), availableWidth > 0 ? (this.leftMinWidthPx() / availableWidth) * 100 : 0);
        const snap = this.collapseSnapPercent();
        return snap > 0 ? Math.max(0, Math.min(minSize, 100 - 2 * snap)) : minSize;
    });

    /**
     * Gutter size (px) of the splitter: the grey divider between the two panels, so it matches `--spacing-divider`,
     * the width every other divider in the shells uses. The template binds `gutterSize` below, so the value the
     * splitter renders and the value the flex-basis arithmetic assumes cannot drift apart.
     */
    private static readonly GUTTER_SIZE = 6;
    protected readonly gutterSize = ResizablePanelsComponent.GUTTER_SIZE;
    /** Split (percent) used when reopening without a usable saved size. */
    private static readonly DEFAULT_SIZES = [65, 35];

    readonly panels = contentChildren(PanelDirective);
    readonly leftPanel = computed(() => this.panels()[0]);
    readonly rightPanels = computed(() => this.panels().slice(1));

    private readonly _activeRightIndex = signal(0);
    readonly activeRightIndex = this._activeRightIndex.asReadonly();

    private readonly _activeSingleIndex = signal(0);
    readonly activeSingleIndex = this._activeSingleIndex.asReadonly();

    private readonly _isNarrow = signal(false);
    readonly isNarrow = this._isNarrow.asReadonly();

    private readonly _isRightPanelCollapsed = signal(false);
    readonly isRightPanelCollapsed = this._isRightPanelCollapsed.asReadonly();

    /** In narrow (combined) mode the tab header is only useful when there is more than one panel to switch between. */
    readonly showCombinedTabHeader = computed(() => this.panels().length > 1);

    /**
     * Split sizes (in percent) of the two splitter panels, persisted across mode switches.
     * Updated on resizeEnd; fed to the splitter via {@link panelSizesForSplitter}.
     */
    readonly savedSizes = signal<number[] | undefined>(undefined);

    /** The notice of a hidden panel, for the polite live region. */
    readonly announcedNotice = computed(() => {
        const notice = this.panels()
            .find((panel) => panel.notice() && !panel.visible())
            ?.notice();
        return notice?.map((part) => part.text).join(' ') ?? '';
    });

    /**
     * The splitter refuses every drag that leaves the left panel below its minimum, so a split below it would freeze the slider and is
     * widened here. The remembered split stays as the user chose it, for when the minimum takes a smaller share again.
     */
    readonly panelSizesForSplitter = computed(() => this.withLeftMinSize(this.savedSizes() ?? ResizablePanelsComponent.DEFAULT_SIZES));

    private resizeObserver?: ResizeObserver;
    private hostWidthObserver?: ResizeObserver;
    /** Whether the keyboard focus is inside a notice bubble, which is removed when it closes. */
    private noticeHasFocus = false;
    private rightPanelCollapseChangedByUser = false;
    private readonly storedRightPanelCollapsed = signal<boolean | undefined>(undefined);
    private restoredCollapseStateStorageKey: string | undefined;
    private hasRestoredCollapseStateStorageKey = false;

    protected readonly faChevronRight = faChevronRight;
    protected readonly faXmark = faXmark;

    /**
     * The collapsed rail sits at the right edge, so its bubble opens to the left of the tab and hangs down from its top edge, with the tail
     * (18 px wide) reaching from the top corner of the bubble to the icon.
     */
    protected readonly railNoticePositions: ConnectedPosition[] = [{ originX: 'start', originY: 'top', overlayX: 'end', overlayY: 'top', offsetX: -22, offsetY: 10 }];
    /**
     * Below an expanded tab, the bubble opens towards the left, where there is always room as the panels sit at the right edge. The tail
     * sits 20 px from the right edge of the bubble (see the stylesheet), so the bubble is shifted by that much to put it under the tab.
     */
    protected readonly tabNoticePositions: ConnectedPosition[] = [{ originX: 'center', originY: 'bottom', overlayX: 'end', overlayY: 'top', offsetX: 20, offsetY: 12 }];

    constructor() {
        // Clamp _activeRightIndex when rightPanels shrinks.
        effect(() => {
            const len = this.rightPanels().length;
            untracked(() => {
                if (this._activeRightIndex() >= len) {
                    this._activeRightIndex.set(Math.max(0, len - 1));
                }
            });
        });

        // Clamp _activeSingleIndex when panels shrinks.
        effect(() => {
            const len = this.panels().length;
            untracked(() => {
                if (this._activeSingleIndex() >= len) {
                    this._activeSingleIndex.set(Math.max(0, len - 1));
                }
            });
        });

        // Restore a saved preference when its key changes. When there is no saved preference, use the
        // projected panel's requested start state unless the user has already changed it in this instance.
        effect(() => {
            const startsCollapsed = this.rightPanels().some((panel) => panel.startsCollapsed());
            const storageKey = this.collapsedStateStorageKey();
            if (!this.hasRestoredCollapseStateStorageKey || this.restoredCollapseStateStorageKey !== storageKey) {
                untracked(() => {
                    this.hasRestoredCollapseStateStorageKey = true;
                    this.restoredCollapseStateStorageKey = storageKey;
                    this.rightPanelCollapseChangedByUser = false;
                    this.storedRightPanelCollapsed.set(this.readCollapsedState(storageKey));
                });
            }
            const storedCollapsedState = this.storedRightPanelCollapsed();
            untracked(() => {
                if (this.rightPanelCollapseChangedByUser) {
                    return;
                }
                const collapse = storedCollapsedState ?? startsCollapsed;
                if (collapse === this._isRightPanelCollapsed()) {
                    return;
                }
                // The change does not come from the user, so keep the focus from being lost with the element that had it,
                // as the manual collapse and expand do.
                const restoreFocusSelector = collapse
                    ? this.focusIsInRightPanel()
                        ? '[data-testid="collapsed-panel-tab"]'
                        : undefined
                    : this.focusIsInCollapsedRail()
                      ? '[role="tab"][aria-selected="true"]'
                      : undefined;
                this._isRightPanelCollapsed.set(collapse);
                if (restoreFocusSelector) {
                    this.focusAfterRender(restoreFocusSelector);
                }
            });
        });
    }

    ngAfterViewInit(): void {
        this.seedSavedSizesFromStorage();
        const observedElement = this.useViewportWidthForCollapse() ? this.document.documentElement : this.elementRef.nativeElement;
        this.resizeObserver = new ResizeObserver((entries) => {
            const narrow = entries[0].contentRect.width < this.collapseBelowPx();
            if (narrow && !this._isNarrow()) {
                this.moveFocusFromNoticeToCombinedTab();
            }
            this._isNarrow.set(narrow);
        });
        this.resizeObserver.observe(observedElement);
        if (this.leftMinWidthPx() > 0) {
            this.hostWidthObserver = new ResizeObserver((entries) => this.hostWidth.set(entries[0].contentRect.width));
            this.hostWidthObserver.observe(this.elementRef.nativeElement);
        }
    }

    ngOnDestroy(): void {
        this.resizeObserver?.disconnect();
        this.hostWidthObserver?.disconnect();
    }

    /** Restores compatible persisted sizes, ignoring malformed, unavailable or degenerate storage. */
    private seedSavedSizesFromStorage(): void {
        const key = this.storageKey();
        if (!key) {
            return;
        }
        try {
            const raw = this.document.defaultView?.localStorage.getItem(key);
            if (!raw) {
                return;
            }
            // Retains the existing JSON array format.
            const parsed = parseJson<number[]>(raw);
            // Only seed a usable split: two finite numbers, a positive left, and a right above the collapse
            // threshold. A near-zero/degenerate stored value (external tampering, legacy data) is ignored so the
            // initial render never restores a jammed sliver (restoreUsableSplit only runs on expand, not on seed).
            if (
                Array.isArray(parsed) &&
                parsed.length === 2 &&
                parsed.every((size) => typeof size === 'number' && Number.isFinite(size)) &&
                parsed[0] > 0 &&
                parsed[1] > this.collapseSnapPercent()
            ) {
                this.savedSizes.set(parsed);
            }
        } catch {
            // Malformed or unavailable storage (private mode / no window); the in-memory default applies.
        }
    }

    /** The split itself when its left panel keeps {@link leftMinSizePercent}, otherwise the split widened to it. */
    private withLeftMinSize(sizes: number[]): number[] {
        const leftMinSize = this.effectiveLeftMinSizePercent();
        return sizes[0] >= leftMinSize ? sizes : [leftMinSize, 100 - leftMinSize];
    }

    /** {@link DEFAULT_SIZES}, widened to {@link leftMinSizePercent}. */
    private defaultSizes(): number[] {
        return this.withLeftMinSize(ResizablePanelsComponent.DEFAULT_SIZES);
    }

    setActiveRight(value: string | number | undefined): void {
        if (value !== undefined) {
            this._activeRightIndex.set(Number(value));
        }
    }

    private focusIsInRightPanel(): boolean {
        const active = this.document.activeElement;
        return (
            !!this.elementRef.nativeElement.querySelector('[data-testid="right-panel-content"]')?.contains(active) ||
            active === this.elementRef.nativeElement.querySelector('[role="separator"]')
        );
    }

    private focusIsInCollapsedRail(): boolean {
        return !!this.elementRef.nativeElement.querySelector('.collapsed-right-panel')?.contains(this.document.activeElement);
    }

    expandRightPanel(index?: number): void {
        const restoreFocus = this.focusIsInCollapsedRail();
        if (index !== undefined) {
            this._activeRightIndex.set(index);
        }
        this.rightPanelCollapseChangedByUser = true;
        this._isRightPanelCollapsed.set(false);
        this.persistCollapsedState(false);
        this.restoreUsableSplit();
        if (restoreFocus) {
            this.focusAfterRender('[role="tab"][aria-selected="true"]');
        }
    }

    private restoreUsableSplit(): void {
        const current = this.savedSizes();
        this.savedSizes.set(current && (current[1] ?? 0) > this.collapseSnapPercent() ? [...current] : [...this.defaultSizes()]);
    }

    collapseRightPanel(): void {
        const restoreFocus = this.focusIsInRightPanel();
        this.rightPanelCollapseChangedByUser = true;
        this._isRightPanelCollapsed.set(true);
        this.persistCollapsedState(true);
        if (restoreFocus) {
            this.focusAfterRender('[data-testid="collapsed-panel-tab"]');
        }
    }

    private readCollapsedState(key: string | undefined): boolean | undefined {
        if (!key) {
            return undefined;
        }
        try {
            const storedState = this.document.defaultView?.localStorage.getItem(key);
            if (storedState === 'true') {
                return true;
            }
            if (storedState === 'false') {
                return false;
            }
        } catch {
            // localStorage may be unavailable (private mode / no window); the panel start state applies.
        }
        return undefined;
    }

    private persistCollapsedState(isCollapsed: boolean): void {
        this.storedRightPanelCollapsed.set(isCollapsed);
        const key = this.collapsedStateStorageKey();
        if (!key) {
            return;
        }
        try {
            this.document.defaultView?.localStorage.setItem(key, String(isCollapsed));
        } catch {
            // localStorage may be unavailable (private mode / no window); the in-memory state still applies.
        }
    }

    private focusAfterRender(selector: string): void {
        afterNextRender(() => this.elementRef.nativeElement.querySelector<HTMLElement>(selector)?.focus(), { injector: this.injector });
    }

    /** Remembers usable sizes and snaps narrow secondary panels shut without losing their reopen width. */
    onResizeEnd(rawSizes: (number | string)[]): void {
        const sizes = rawSizes.map(Number);
        if (sizes.some((size) => !Number.isFinite(size))) {
            return;
        }
        const rightSize = sizes[1] ?? 0;
        if (this.collapseSnapPercent() > 0 && rightSize <= this.collapseSnapPercent()) {
            // A snap never replaces the usable reopen width.
            const remembered = this.savedSizes();
            const reopenSizes = remembered && (remembered[1] ?? 0) > this.collapseSnapPercent() ? [...remembered] : [...this.defaultSizes()];
            this.savedSizes.set(reopenSizes);
            this.persistSizes(reopenSizes);
            this.collapseRightPanel();
            return;
        }
        this.savedSizes.set([...sizes]);
        this.persistSizes(sizes);
    }

    /** Retains the existing localStorage format for previously saved layouts. */
    private persistSizes(sizes: number[]): void {
        const key = this.storageKey();
        if (!key) {
            return;
        }
        try {
            // Retains the existing JSON array format under the storage key.
            this.document.defaultView?.localStorage.setItem(key, JSON.stringify(sizes));
        } catch {
            // localStorage may be unavailable (private mode / no window); the in-memory savedSizes still applies.
        }
    }

    /**
     * Whether the content of the given panel is shown: in the split, the left panel always and a right panel while it is the active tab
     * of the expanded right side; in the combined layout, the active tab.
     */
    isPanelVisible(panel: PanelDirective): boolean {
        // A panel that is not among the panels (index -1) matches none of the checks below.
        const index = this.panels().indexOf(panel);
        if (this.isNarrow() || this.rightPanels().length === 0) {
            return index === this.activeSingleIndex();
        }
        return index === 0 || (!this.isRightPanelCollapsed() && index - 1 === this.activeRightIndex());
    }

    /** Opens the panel of a clicked notice bubble and moves the focus, which was in the now removed bubble, to its tab. */
    protected openFromNotice(index: number): void {
        this.noticeHasFocus = false;
        this.expandRightPanel(index);
        this.focusAfterRender('[role="tab"][aria-selected="true"]');
    }

    protected onNoticeFocusIn(): void {
        this.noticeHasFocus = true;
    }

    /** Only a move to another element leaves the bubble; a bubble that is being removed reports no target, so Chrome's late focusout is ignored. */
    protected onNoticeFocusOut(event: FocusEvent): void {
        if (event.relatedTarget) {
            this.noticeHasFocus = false;
        }
    }

    /**
     * A bubble that closes while it has the focus takes the focus with it, so give the focus to the tab it pointed at, or to the panel's
     * icon in the rail when the right side was collapsed meanwhile and the tab is hidden.
     */
    protected onNoticeDetached(origin: CdkOverlayOrigin, index: number): void {
        if (!this.noticeHasFocus) {
            return;
        }
        this.noticeHasFocus = false;
        const active = this.document.activeElement;
        if (active && active !== this.document.body) {
            return;
        }
        const originElement = origin.elementRef.nativeElement as HTMLElement;
        if (originElement.isConnected && !originElement.closest('[inert]')) {
            originElement.focus();
            return;
        }
        afterNextRender(() => this.elementRef.nativeElement.querySelectorAll<HTMLElement>('[data-testid="collapsed-panel-tab"]')[index]?.focus(), {
            injector: this.injector,
        });
    }

    /**
     * The narrow layout replaces the split, bubbles included, and a bubble removed this way reports no detach. So a bubble that has the
     * focus hands it to its panel's tab in the combined layout, where the left panel comes first.
     */
    private moveFocusFromNoticeToCombinedTab(): void {
        const notice = this.document.activeElement?.closest<HTMLElement>('[data-testid="panel-notice"]');
        if (!notice) {
            return;
        }
        this.noticeHasFocus = false;
        const index = Number(notice.dataset.panelIndex);
        afterNextRender(() => this.elementRef.nativeElement.querySelectorAll<HTMLElement>('[role="tab"]')[index + 1]?.focus(), { injector: this.injector });
    }

    setActiveSingle(value: string | number | undefined): void {
        if (value !== undefined) {
            this._activeSingleIndex.set(Number(value));
        }
    }
}
