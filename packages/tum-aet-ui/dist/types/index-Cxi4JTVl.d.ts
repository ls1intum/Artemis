import * as i0 from "@angular/core";
import { OnDestroy, OnInit, Signal } from "@angular/core";
import * as i1 from "@angular/aria/tabs";
import { Tab } from "@angular/aria/tabs";
/**
 * Scrollable tab list with an animated selection indicator.
 *
 * An Angular Aria tab list: it owns the `tablist` role and the keyboard model. The arrow keys move between tabs, following
 * the text direction and wrapping at either end, Home and End jump to the first and last tab, and focusing a tab selects
 * it. The list keeps the selection on an enabled tab: when the bound value matches no tab, or its tab is disabled or
 * removed, it selects the first enabled tab instead.
 */
declare class TumAetUiTabListComponent implements OnDestroy {
  private readonly tabsService;
  private readonly tabList;
  private readonly elementRef;
  /**
   * The rendered tabs, in the order they are shown, for placing the indicator. Only their element and selection are
   * read: the query reports a tab declared inside `@if` or `@for` before its `value` binding has been applied.
   */
  private readonly renderedTabs;
  private resizeObserver?;
  protected readonly indicatorPosition: import("@angular/core").WritableSignal<{
    offset: number;
    width: number;
    animate: boolean;
  }>;
  protected readonly indicatorTransform: import("@angular/core").Signal<string>;
  private indicatorReady;
  constructor();
  ngOnDestroy(): void;
  /**
   * Scrolls a focused tab fully into the list. Aria moves focus with `focus()`, which leaves a tab that is already
   * partly visible where it is, so in a narrow, scrolling list the tab the keyboard reached could stay cut off.
   */
  protected revealFocusedTab(event: FocusEvent): void;
  private updateIndicator;
  private observeLayout;
  static ɵfac: i0.ɵɵFactoryDeclaration<TumAetUiTabListComponent, never>;
  static ɵcmp: i0.ɵɵComponentDeclaration<TumAetUiTabListComponent, "tumaet-ui-tab-list", never, {}, {}, ["renderedTabs"], ["*"], true, [{
    directive: typeof i1.TabList;
    inputs: {};
    outputs: {};
  }]>;
}
/**
 * Content panel shown when its value matches the containing tabs value.
 *
 * The panel element inside is an Angular Aria tab panel: it owns the `tabpanel` role and `aria-labelledby`, and renders
 * the projected content only while its tab is selected. A panel whose value matches no tab stays hidden unless its value
 * is the active one, as before; aria on its own would show it, because it only hides a panel whose tab is unselected.
 */
declare class TumAetUiTabPanelComponent implements OnInit, OnDestroy {
  private readonly tabsService;
  private removeFromTabs?;
  /** Value that associates this panel with a tab. */
  readonly value: import("@angular/core").InputSignal<string | number>;
  /** Keep inactive content in the DOM. */
  readonly preserveContent: import("@angular/core").InputSignalWithTransform<boolean, unknown>;
  /** Fill a bounded parent's height, including the internal ARIA panel. The consumer retains scrolling policy. */
  readonly fill: import("@angular/core").InputSignalWithTransform<boolean, unknown>;
  protected readonly key: import("@angular/core").Signal<string>;
  protected readonly active: import("@angular/core").Signal<boolean>;
  ngOnInit(): void;
  ngOnDestroy(): void;
  static ɵfac: i0.ɵɵFactoryDeclaration<TumAetUiTabPanelComponent, never>;
  static ɵcmp: i0.ɵɵComponentDeclaration<TumAetUiTabPanelComponent, "tumaet-ui-tab-panel", never, {
    "value": {
      "alias": "value";
      "required": true;
      "isSignal": true;
    };
    "preserveContent": {
      "alias": "preserveContent";
      "required": false;
      "isSignal": true;
    };
    "fill": {
      "alias": "fill";
      "required": false;
      "isSignal": true;
    };
  }, {}, never, ["*"], true, never>;
}
/** Layout container for the panels in a tabs composition. */
declare class TumAetUiTabPanelsComponent {
  static ɵfac: i0.ɵɵFactoryDeclaration<TumAetUiTabPanelsComponent, never>;
  static ɵcmp: i0.ɵɵComponentDeclaration<TumAetUiTabPanelsComponent, "tumaet-ui-tab-panels", never, {}, {}, never, ["*"], true, never>;
}
/**
 * Selectable tab associated with the panel that has the same value.
 *
 * An Angular Aria tab: it owns the `tab` role, `aria-selected`, `aria-controls`, `aria-disabled`, and the roving
 * `tabindex`. A disabled tab stays focusable with the arrow keys and is announced as unavailable, but cannot be selected.
 */
declare class TumAetUiTabComponent extends Tab implements OnInit, OnDestroy {
  private readonly tabsService;
  private removeFromTabs?;
  /** Value that associates this tab with a tab panel. */
  readonly tabValue: import("@angular/core").InputSignal<string | number>;
  /**
   * The key aria identifies this tab by: `tabValue` passed through {@link tabKey}, so `1` and `'1'` stay two tabs.
   *
   * Aria keys a tab by the string in its `value` input, while this tab accepts numbers as well. Overriding `value` with
   * a wider input type would break the type of the aria class for every consumer that checks library types, so this
   * override keeps aria's type and moves the input to an internal name that nobody binds; the tab sets it itself.
   *
   * The override relies on how aria reads the input. Aria builds its tab pattern in a field initializer from a copy of
   * `this`, which still holds aria's own, never bound `value` input, and reads `value` only lazily through
   * `this.value()`, in the tab and panel maps and when looking up the selected tab. If an aria update starts reading
   * `value` from that copy, the tabs lose their panels and selection.
   */
  readonly value: import("@angular/core").ModelSignal<string>;
  constructor();
  protected readonly hostClasses: import("@angular/core").Signal<string>;
  ngOnInit(): void;
  ngOnDestroy(): void;
  static ɵfac: i0.ɵɵFactoryDeclaration<TumAetUiTabComponent, never>;
  static ɵcmp: i0.ɵɵComponentDeclaration<TumAetUiTabComponent, "tumaet-ui-tab", never, {
    "tabValue": {
      "alias": "value";
      "required": true;
      "isSignal": true;
    };
    "value": {
      "alias": "tumAetUiTabKey";
      "required": false;
      "isSignal": true;
    };
  }, {
    "value": "tumAetUiTabKeyChange";
  }, never, ["*"], true, never>;
}
type TumAetUiTabValue = number | string | undefined;
/** A panel as its tabs container tracks it. */
interface TumAetUiTabsPanelEntry {
  readonly key: Signal<string>;
}
/** A tab as its tabs container tracks it. */
interface TumAetUiTabsTabEntry extends TumAetUiTabsPanelEntry {
  readonly element: HTMLElement;
  readonly disabled: Signal<boolean>;
  readonly selected: Signal<boolean>;
}
/** Selection state shared by one `tumaet-ui-tabs` and the tabs and panels inside it. */
declare class TumAetUiTabsService {
  private readonly source;
  private onSelect;
  private readonly tabSet;
  private readonly panelSet;
  /** The value of the selected tab, as bound on `tumaet-ui-tabs`. */
  readonly active: Signal<TumAetUiTabValue>;
  /**
   * The tabs in document order, which is also the order the keyboard moves through them. Sorted on every call, because
   * `@for` reorders tabs by moving their elements rather than by recreating them.
   */
  orderedTabs(): TumAetUiTabsTabEntry[];
  /**
   * Keys of the tabs that have no panel. A tab list without panels is a supported way to switch a view the host renders
   * itself; the container gives each such tab an empty, hidden placeholder panel, which only keeps aria from reporting
   * a missing panel in development mode.
   */
  readonly keysWithoutPanel: Signal<string[]>;
  register(value: Signal<TumAetUiTabValue>, onSelect: (value: TumAetUiTabValue) => void): void;
  select(value: TumAetUiTabValue): void;
  /**
   * Tracks a tab from its `ngOnInit`, once Angular has applied its bindings: a content query reports a tab declared
   * inside `@if` or `@for` before that, and reading its required `value` then throws NG0950.
   *
   * @returns the function that stops tracking it
   */
  addTab(tab: TumAetUiTabsTabEntry): () => void;
  /** Tracks a panel from its `ngOnInit`, for the same reason as {@link addTab}. */
  addPanel(panel: TumAetUiTabsPanelEntry): () => void;
  private track;
  static ɵfac: i0.ɵɵFactoryDeclaration<TumAetUiTabsService, never>;
  static ɵprov: i0.ɵɵInjectableDeclaration<any>;
}
/**
 * Coordinates an accessible tab list with its associated tab panels.
 *
 * Built on the Angular Aria tabs: `tumaet-ui-tab-list` is the aria tab list, every `tumaet-ui-tab` an aria tab, and every
 * `tumaet-ui-tab-panel` holds an aria tab panel. The panels are optional. Without them the tab list switches a view the host
 * renders itself, bound to `value`.
 */
declare class TumAetUiTabsComponent {
  protected readonly tabsService: TumAetUiTabsService;
  /** Value shared by the active tab and tab panel. */
  readonly value: import("@angular/core").ModelSignal<string | number | undefined>;
  constructor();
  static ɵfac: i0.ɵɵFactoryDeclaration<TumAetUiTabsComponent, never>;
  static ɵcmp: i0.ɵɵComponentDeclaration<TumAetUiTabsComponent, "tumaet-ui-tabs", never, {
    "value": {
      "alias": "value";
      "required": false;
      "isSignal": true;
    };
  }, {
    "value": "valueChange";
  }, never, ["*"], true, [{
    directive: typeof i1.Tabs;
    inputs: {};
    outputs: {};
  }]>;
}
export { TumAetUiTabPanelComponent as a, TumAetUiTabPanelsComponent as i, TumAetUiTabValue as n, TumAetUiTabListComponent as o, TumAetUiTabComponent as r, TumAetUiTabsComponent as t };