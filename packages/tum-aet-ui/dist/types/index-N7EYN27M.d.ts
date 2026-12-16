import * as i0 from "@angular/core";
import { InputSignal, TemplateRef } from "@angular/core";
import * as i1 from "@angular/aria/menu";
import { Menu, MenuTrigger } from "@angular/aria/menu";
import { ConnectedPosition } from "@angular/cdk/overlay";
/**
 * A set of related entries in a {@link TumAetUiMenuComponent} under a visible label.
 *
 * The group is announced with its label when focus enters it. The label is text, not an entry: the arrow keys, Home,
 * End and typeahead move between the entries only, across groups.
 *
 * ```html
 * <tumaet-ui-menu>
 *     <button tumAetUiMenuItem>Settings</button>
 *     <tumaet-ui-menu-separator />
 *     <tumaet-ui-menu-group label="Language">
 *         <button tumAetUiMenuItem>English</button>
 *         <button tumAetUiMenuItem>Deutsch</button>
 *     </tumaet-ui-menu-group>
 * </tumaet-ui-menu>
 * ```
 *
 * The label follows `--tumaet-ui-menu-group-label-padding` and `--tumaet-ui-menu-group-label-font-size`, set on the group
 * or an ancestor, so a menu with its own entry size can align the label with its entries.
 *
 * Nested groups are not supported.
 */
declare class TumAetUiMenuGroupComponent {
  /** Text shown above the entries; it also names the group for assistive technology. */
  readonly label: import("@angular/core").InputSignal<string>;
  protected readonly labelId: string;
  static ɵfac: i0.ɵɵFactoryDeclaration<TumAetUiMenuGroupComponent, never>;
  static ɵcmp: i0.ɵɵComponentDeclaration<TumAetUiMenuGroupComponent, "tumaet-ui-menu-group", never, {
    "label": {
      "alias": "label";
      "required": true;
      "isSignal": true;
    };
  }, {}, never, ["*"], true, never>;
}
/**
 * A single command or navigation entry inside a {@link TumAetUiMenuComponent}.
 *
 * Apply it to a `<button>` for an action, or to an `<a>` for navigation so the entry keeps native link
 * behaviour such as opening in a new tab. The Angular Aria menu item owns the `role`, the roving `tabindex`, and
 * `aria-disabled`; the menu closes once an entry runs and then emits `triggered`.
 *
 * `disabled` takes a boolean binding, `[disabled]="true"`. A disabled entry stays focusable, so it can be discovered
 * with the arrow keys and is announced as unavailable, but it cannot be chosen.
 */
declare class TumAetUiMenuItemDirective {
  private readonly menuItem;
  private readonly element;
  /** Emits when the entry is chosen with a click, Enter, or Space; never while it is disabled. */
  readonly triggered: import("@angular/core").OutputEmitterRef<void>;
  /** @internal Whether this is the entry aria moves focus to and chooses from the keyboard. */
  isActive(): boolean;
  /** @internal Whether the event target lies inside this entry. */
  contains(target: EventTarget | null): boolean;
  /** @internal Copies the rendered label into the search term aria's typeahead matches against. */
  syncSearchTerm(): void;
  /** @internal Emits `triggered` once the menu has chosen this entry. */
  emitTriggered(): void;
  protected onEnter(event: Event): void;
  static ɵfac: i0.ɵɵFactoryDeclaration<TumAetUiMenuItemDirective, never>;
  static ɵdir: i0.ɵɵDirectiveDeclaration<TumAetUiMenuItemDirective, "[tumAetUiMenuItem]", never, {}, {
    "triggered": "triggered";
  }, never, never, true, [{
    directive: typeof i1.MenuItem;
    inputs: {
      "disabled": "disabled";
    };
    outputs: {};
  }]>;
}
/**
 * Opens a {@link TumAetUiMenuComponent} from the element it sits on, which is normally a button.
 *
 * Point it at the `ng-template` that holds the menu: `<button [tumAetUiMenuTrigger]="actions">`. The Angular Aria menu
 * trigger owns `aria-expanded` / `aria-controls`, opening on click, Enter, Space, or ArrowDown (ArrowUp focuses the
 * last entry), closing on Escape or when focus leaves the menu, and returning focus to the trigger. This directive
 * renders the template in a CDK overlay while the trigger is expanded.
 *
 * `disabled` disables the trigger natively, like the `disabled` attribute of a button: it cannot be focused or clicked,
 * and `tumAetUiButton` shows it as disabled.
 *
 * Aria opens the menu from Enter and Space on keydown and cancels the key, so a keyboard user produces no `click` on
 * the trigger. React to the menu with `menuOpened` and to a chosen entry with its `triggered` output, never with a
 * `(click)` handler on the trigger, which only mouse users would reach.
 *
 * The class extends the aria trigger, which reads its inputs lazily through `this`, for example `this.menu()` inside
 * its computed signals and effects. The `menu` and `softDisabled` overrides below only take effect because aria keeps
 * doing that; if an aria update captures them at construction instead, the menu no longer opens.
 */
declare class TumAetUiMenuTriggerDirective extends MenuTrigger<unknown> {
  private readonly injector;
  private readonly viewContainerRef;
  private readonly directionality;
  /**
   * Aria soft-disables a trigger by default, which keeps it focusable and drops the native `disabled` attribute. A
   * menu button in Artemis is an ordinary button, so `disabled` keeps its native meaning.
   */
  readonly softDisabled: import("@angular/core").InputSignalWithTransform<boolean, unknown>;
  /** The `ng-template` holding the `tumaet-ui-menu` to open. */
  readonly menuTemplate: InputSignal<TemplateRef<unknown>>;
  /** Overlay positions to try, in order; defaults to below the trigger, aligned to its start edge. */
  readonly tumAetUiMenuPosition: InputSignal<ConnectedPosition[] | undefined>;
  /** Emits when the menu opens. */
  readonly menuOpened: import("@angular/core").OutputEmitterRef<void>;
  /** Emits when the menu closes. */
  readonly menuClosed: import("@angular/core").OutputEmitterRef<void>;
  /**
   * The menu rendered from the template while the trigger is expanded.
   *
   * Aria wires a trigger to its menu through the `menu` input, but here the menu only exists once the template has
   * been rendered into the overlay, and a directive cannot bind an input of the class it extends. The rendered menu
   * registers itself instead (see `attachMenu`), and aria reads it from this signal, which it only ever calls.
   */
  private readonly renderedMenu;
  /**
   * The menu aria operates on. Do not bind `[menu]` on the trigger: the name stays an input inherited from aria, and
   * the template type check accepts the binding, but it throws at runtime, because the trigger always takes its menu
   * from the template it points at. Narrowing the input so the check rejects it would break the override of aria's type.
   */
  readonly menu: InputSignal<Menu<unknown> | undefined>;
  private overlayRef?;
  constructor();
  /**
   * Registers the menu rendered from the template, and returns the function that withdraws it again.
   *
   * @internal Called by `tumaet-ui-menu`; not part of the public API.
   */
  attachMenu(menu: Menu<unknown>): () => void;
  /**
   * Closes the menu and moves focus back to the trigger.
   *
   * @internal Called by `tumaet-ui-menu` when Tab leaves it, so focus continues from the trigger instead of from the
   * overlay at the end of the document.
   */
  closeAndFocus(): void;
  private attachOverlay;
  private detachOverlay;
  static ɵfac: i0.ɵɵFactoryDeclaration<TumAetUiMenuTriggerDirective, never>;
  static ɵdir: i0.ɵɵDirectiveDeclaration<TumAetUiMenuTriggerDirective, "[tumAetUiMenuTrigger]", never, {
    "softDisabled": {
      "alias": "softDisabled";
      "required": false;
      "isSignal": true;
    };
    "menuTemplate": {
      "alias": "tumAetUiMenuTrigger";
      "required": true;
      "isSignal": true;
    };
    "tumAetUiMenuPosition": {
      "alias": "tumAetUiMenuPosition";
      "required": false;
      "isSignal": true;
    };
  }, {
    "menuOpened": "menuOpened";
    "menuClosed": "menuClosed";
  }, never, never, true, never>;
}
/**
 * A line between two sets of entries in a {@link TumAetUiMenuComponent}.
 *
 * It is announced as a separator and is not an entry: the arrow keys, Home, End and typeahead skip it.
 *
 * ```html
 * <tumaet-ui-menu>
 *     <button tumAetUiMenuItem>Settings</button>
 *     <tumaet-ui-menu-separator />
 *     <button tumAetUiMenuItem>Sign out</button>
 * </tumaet-ui-menu>
 * ```
 */
declare class TumAetUiMenuSeparatorComponent {
  static ɵfac: i0.ɵɵFactoryDeclaration<TumAetUiMenuSeparatorComponent, never>;
  static ɵcmp: i0.ɵɵComponentDeclaration<TumAetUiMenuSeparatorComponent, "tumaet-ui-menu-separator", never, {}, {}, never, never, true, never>;
}
/**
 * Menu surface for a list of actions, opened by {@link TumAetUiMenuTriggerDirective} and filled with
 * `[tumAetUiMenuItem]` entries.
 *
 * The roles, roving focus, arrow-key and Home/End navigation, typeahead, and closing on Escape or once an entry runs
 * come from the Angular Aria menu; this component owns the surface styling. Declare it inside the `ng-template` the
 * trigger points at, so nothing renders until the menu opens:
 *
 * ```html
 * <button [tumAetUiMenuTrigger]="actions">Actions</button>
 * <ng-template #actions>
 *     <tumaet-ui-menu>
 *         <a tumAetUiMenuItem routerLink="./students">Add students</a>
 *         <button tumAetUiMenuItem (triggered)="archive()">Archive</button>
 *     </tumaet-ui-menu>
 * </ng-template>
 * ```
 *
 * Structure a longer menu with `tumaet-ui-menu-separator` between sets of entries and `tumaet-ui-menu-group` for a set
 * with a visible label; neither is an entry, so keyboard navigation and typeahead pass over them.
 *
 * Use `tumaet-ui-popover` instead for rich or non-action content: a menu is for commands and navigation.
 */
declare class TumAetUiMenuComponent {
  private readonly menu;
  private readonly trigger;
  private readonly items;
  /** The entry aria chooses if the event being dispatched selects one. */
  private pendingItem?;
  constructor();
  protected onKeydown(event: KeyboardEvent): void;
  static ɵfac: i0.ɵɵFactoryDeclaration<TumAetUiMenuComponent, never>;
  static ɵcmp: i0.ɵɵComponentDeclaration<TumAetUiMenuComponent, "tumaet-ui-menu", never, {}, {}, ["items"], ["*"], true, [{
    directive: typeof i1.Menu;
    inputs: {};
    outputs: {};
  }]>;
}
export { TumAetUiMenuGroupComponent as a, TumAetUiMenuItemDirective as i, TumAetUiMenuSeparatorComponent as n, TumAetUiMenuTriggerDirective as r, TumAetUiMenuComponent as t };