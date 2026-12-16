import * as i0 from "@angular/core";
/**
 * Frame shared by every data table: a sticky toolbar of 40px by default, a body that is the only part that scrolls
 * (with the 30px column header of `table[tumAetUiTable]` stuck to its top) and a sticky footer of at most 40px.
 *
 * ```html
 * <tumaet-ui-table-layout [loading]="loading()">
 *     <div tumAetUiTableToolbar>search, filters, actions</div>
 *     <table tumAetUiTable>…</table>
 *     <tumaet-ui-paginator tumAetUiTableFooter … />
 * </tumaet-ui-table-layout>
 * ```
 *
 * Empty: bind `empty` to "no rows and not loading" and the body shows a centered empty state under the column header. Set
 * `emptyTitle` and `emptyDescription` (translation keys) for the page's wording and project actions such as "Create" with
 * `[tumAetUiTableEmptyActions]`.
 *
 * Do not wrap a slotted node in `@if`: with preserved whitespace Angular no longer projects it (NG8011). Set `[hidden]` on
 * the node instead, or put the `@if` inside it.
 *
 * Height: the frame is as tall as its table, but never taller than the space left below it in its scroll container, so a
 * long table keeps toolbar and footer in view whatever sits above it. The frame measures its own position and follows
 * resizes. Where that cannot work (several frames stacked on one page, or a container without a definite height), set
 * `--table-layout-offset` (the height of everything around the table, a CSS length) on the frame or an ancestor to
 * switch to a viewport based cap, or give the frame a height with `fill` when a parent already provides one.
 */
declare class TumAetUiTableLayoutComponent {
  private readonly host;
  private readonly destroyRef;
  /** Dims the body and shows a spinner while the consumer loads rows. */
  readonly loading: import("@angular/core").InputSignalWithTransform<boolean, unknown>;
  /** Takes the height of a flex-column parent instead of sizing to the table. */
  readonly fill: import("@angular/core").InputSignalWithTransform<boolean, unknown>;
  /** Shows the empty state in the body, under the column header, instead of leaving it blank. Bind it to "no rows and not loading". */
  readonly empty: import("@angular/core").InputSignalWithTransform<boolean, unknown>;
  /** Translation key of the empty state heading. */
  readonly emptyTitle: import("@angular/core").InputSignal<string>;
  /** Optional translation key of a sentence below the heading, for example how to add the first entry. */
  readonly emptyDescription: import("@angular/core").InputSignal<string | undefined>;
  private readonly measuredHeight;
  protected readonly maxHeight: import("@angular/core").Signal<string | null>;
  constructor();
  /** An explicit offset, set by the page on the frame or an ancestor, keeps the viewport based cap of the stylesheet. */
  private hasExplicitOffset;
  private observeAvailableHeight;
  /** Height from the top of the frame, as laid out without scrolling, to the bottom of its scroll container. */
  private availableHeight;
  static ɵfac: i0.ɵɵFactoryDeclaration<TumAetUiTableLayoutComponent, never>;
  static ɵcmp: i0.ɵɵComponentDeclaration<TumAetUiTableLayoutComponent, "tumaet-ui-table-layout", never, {
    "loading": {
      "alias": "loading";
      "required": false;
      "isSignal": true;
    };
    "fill": {
      "alias": "fill";
      "required": false;
      "isSignal": true;
    };
    "empty": {
      "alias": "empty";
      "required": false;
      "isSignal": true;
    };
    "emptyTitle": {
      "alias": "emptyTitle";
      "required": false;
      "isSignal": true;
    };
    "emptyDescription": {
      "alias": "emptyDescription";
      "required": false;
      "isSignal": true;
    };
  }, {}, never, ["[tumAetUiTableToolbar]", "*", "[tumAetUiTableEmptyActions]", "[tumAetUiTableFooter]"], true, never>;
}
export { TumAetUiTableLayoutComponent as t };