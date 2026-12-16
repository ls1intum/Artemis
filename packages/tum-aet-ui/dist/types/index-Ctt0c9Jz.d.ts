import * as i0 from "@angular/core";
/**
 * Turns the interactive element of a {@link TumAetUiListItemDirective} into the row itself, so the whole row is
 * the click and focus target rather than just the text inside it.
 *
 * Apply it to an `<a>` for navigation — the element stays a real link, so `routerLink` and opening in a new
 * tab keep working — or to a `<button>` for an action:
 *
 * ```html
 * <li tumAetUiListItem>
 *     <a tumAetUiListItemAction routerLink="account" routerLinkActive #link="routerLinkActive" [active]="link.isActive">
 *         Account information
 *     </a>
 * </li>
 * ```
 */
declare class TumAetUiListItemActionDirective {
  /** Marks this row as the one currently shown, which sets `aria-current="page"`. */
  readonly active: import("@angular/core").InputSignalWithTransform<boolean, unknown>;
  protected readonly hostClasses: import("@angular/core").Signal<string>;
  static ɵfac: i0.ɵɵFactoryDeclaration<TumAetUiListItemActionDirective, never>;
  static ɵdir: i0.ɵɵDirectiveDeclaration<TumAetUiListItemActionDirective, "a[tumAetUiListItemAction], button[tumAetUiListItemAction]", never, {
    "active": {
      "alias": "active";
      "required": false;
      "isSignal": true;
    };
  }, {}, never, never, true, never>;
}
/**
 * A single row of a {@link TumAetUiListComponent}.
 *
 * Applied to a real `<li>` so the list keeps its native semantics. Put a `[tumAetUiListItemAction]` link or
 * button inside for a row that navigates or acts; leave it out for a plain content row.
 */
declare class TumAetUiListItemDirective {
  /** Places content in a horizontal row instead of a vertical stack. */
  readonly inline: import("@angular/core").InputSignalWithTransform<boolean, unknown>;
  private readonly action;
  protected readonly hostClasses: import("@angular/core").Signal<string>;
  static ɵfac: i0.ɵɵFactoryDeclaration<TumAetUiListItemDirective, never>;
  static ɵdir: i0.ɵɵDirectiveDeclaration<TumAetUiListItemDirective, "li[tumAetUiListItem]", never, {
    "inline": {
      "alias": "inline";
      "required": false;
      "isSignal": true;
    };
  }, {}, ["action"], never, true, never>;
}
/**
 * Bordered, vertically stacked list of {@link TumAetUiListItemDirective} entries, for a settings section, a
 * navigation column, or a short record of label / value rows.
 *
 * The list owns the outer border and radius and the rows own the divider between them, so a host never has
 * to reach for a border colour of its own:
 *
 * ```html
 * <tumaet-ui-list ariaLabel="User settings">
 *     <li tumAetUiListItem>
 *         <a tumAetUiListItemAction routerLink="account" routerLinkActive #link="routerLinkActive" [active]="link.isActive">
 *             Account information
 *         </a>
 *     </li>
 *     <li tumAetUiListItem>Joined Artemis in 2021</li>
 * </tumaet-ui-list>
 * ```
 *
 * Use `tumaet-ui-table` instead when the content is tabular and needs sorting, selection, or column headers.
 */
declare class TumAetUiListComponent {
  /** Accessible name for the list. Set it when the list has no visible heading beside it. */
  readonly ariaLabel: import("@angular/core").InputSignal<string | undefined>;
  /** Id of the visible heading that names the list. Prefer this over `ariaLabel` when a heading exists. */
  readonly ariaLabelledBy: import("@angular/core").InputSignal<string | undefined>;
  static ɵfac: i0.ɵɵFactoryDeclaration<TumAetUiListComponent, never>;
  static ɵcmp: i0.ɵɵComponentDeclaration<TumAetUiListComponent, "tumaet-ui-list", never, {
    "ariaLabel": {
      "alias": "ariaLabel";
      "required": false;
      "isSignal": true;
    };
    "ariaLabelledBy": {
      "alias": "ariaLabelledBy";
      "required": false;
      "isSignal": true;
    };
  }, {}, never, ["*"], true, never>;
}
export { TumAetUiListItemDirective as n, TumAetUiListItemActionDirective as r, TumAetUiListComponent as t };