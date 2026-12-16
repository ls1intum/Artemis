import * as i0 from "@angular/core";
import { TemplateRef, TrackByFunction } from "@angular/core";
import { IconDefinition } from "@fortawesome/fontawesome-svg-core";
interface ColumnDef<T> {
  /** Top-level property or nested path such as `owner.name` or `items[0].label`. */
  field?: (keyof T & string) | (string & {});
  header?: string;
  headerKey?: string;
  /** Translation key for a hint explaining a column whose heading alone is ambiguous, shown behind a help icon. */
  headerTooltip?: string;
  /**
   * Minimum width as any CSS length. Prefer `rem` so a column sized to hold text grows with the reader's font.
   *
   * This is a floor, never a cap: the column claims the width whether or not its cells fill it, and the table can
   * only take the space back from a column that declares none. Set it where a cell would otherwise collapse to
   * nothing, not as a guess at how wide the content wants to be — auto layout already sizes a column to its content
   * and shares out whatever is left. Floors summing past the available width push the table into its scroller.
   */
  width?: string;
  sort?: boolean;
  hideBelow?: 'sm' | 'md' | 'lg' | 'xl' | '2xl';
  templateRef?: CellTemplateRef<T>;
}
interface CellRendererParams<T> {
  data: T;
  col: ColumnDef<T>;
  value: unknown;
  rowIndex: number;
}
type CellTemplateRef<T> = TemplateRef<{
  $implicit: CellRendererParams<T>;
}>;
type TumAetUiSortDirection = 'asc' | 'desc';
interface TumAetUiSortState {
  field: string;
  direction: TumAetUiSortDirection;
}
interface TumAetUiTableQueryEvent {
  pageIndex: number;
  pageSize: number;
  sort?: TumAetUiSortState;
  searchTerm?: string;
}
/** Server-driven table whose consumer owns rows and responds to query changes. */
declare class TumAetUiTableComponent<T> {
  private readonly destroyRef;
  /** Columns displayed in declaration order. Nested field paths use lodash path syntax. */
  readonly columns: import("@angular/core").InputSignal<ColumnDef<T>[]>;
  /** Rows for the current page. Sorting and filtering are not applied locally. */
  readonly rows: import("@angular/core").InputSignal<T[]>;
  readonly totalRecords: import("@angular/core").InputSignalWithTransform<number, unknown>;
  readonly loading: import("@angular/core").InputSignalWithTransform<boolean, unknown>;
  /** Optional action template receiving the row as its implicit value. */
  readonly rowActions: import("@angular/core").InputSignal<TemplateRef<{
    $implicit: T;
  }> | undefined>;
  /** Predicate identifying rows to highlight. */
  readonly rowHighlighted: import("@angular/core").InputSignal<((row: T) => boolean) | undefined>;
  /** Identity function forwarded to the CDK table. */
  readonly trackBy: import("@angular/core").InputSignal<TrackByFunction<T> | undefined>;
  readonly striped: import("@angular/core").InputSignalWithTransform<boolean, unknown>;
  /** Takes the height of a flex-column parent instead of sizing to its rows; see `tumaet-ui-table-layout`. */
  readonly fill: import("@angular/core").InputSignalWithTransform<boolean, unknown>;
  readonly showSearch: import("@angular/core").InputSignalWithTransform<boolean, unknown>;
  readonly searchPlaceholder: import("@angular/core").InputSignal<string>;
  readonly emptyMessage: import("@angular/core").InputSignal<string>;
  readonly pageSize: import("@angular/core").InputSignalWithTransform<number, unknown>;
  readonly pageSizeOptions: import("@angular/core").InputSignal<number[]>;
  readonly showRowsPerPage: import("@angular/core").InputSignalWithTransform<boolean, unknown>;
  readonly showCurrentPageReport: import("@angular/core").InputSignalWithTransform<boolean, unknown>;
  readonly initialSortField: import("@angular/core").InputSignal<string | undefined>;
  readonly initialSortDirection: import("@angular/core").InputSignal<TumAetUiSortDirection>;
  /** Requests a zero-based page with the active page size, sort, and search term. */
  readonly dataRequest: import("@angular/core").OutputEmitterRef<TumAetUiTableQueryEvent>;
  protected readonly ACTIONS_COLUMN = "__tum_ui_actions__";
  protected readonly faCircleQuestion: IconDefinition;
  protected readonly faMagnifyingGlass: IconDefinition;
  protected readonly faSort: IconDefinition;
  protected readonly faSortDown: IconDefinition;
  protected readonly faSortUp: IconDefinition;
  private readonly cdkTable;
  private readonly page;
  private readonly pageSizeState;
  private readonly sortState;
  private readonly searchTerm;
  private searchTimer?;
  protected readonly effectivePageSize: import("@angular/core").Signal<number>;
  protected readonly currentPage: import("@angular/core").Signal<number>;
  protected readonly effectiveTrackBy: import("@angular/core").Signal<TrackByFunction<T>>;
  protected readonly displayedColumns: import("@angular/core").Signal<string[]>;
  protected readonly tableClasses: import("@angular/core").Signal<"tumaet:w-full tumaet:border-separate tumaet:border-spacing-0 tumaet:text-sm" | "tumaet:w-full tumaet:border-separate tumaet:border-spacing-0 tumaet:text-sm tumaet:[&_tbody_tr:nth-child(odd)]:bg-table-striped-background">;
  constructor();
  /** Jump back to the first page and re-request. For consumers that own filtering themselves (`showSearch` off). */
  resetPage(): void;
  protected columnName(col: ColumnDef<T>, index: number): string;
  protected resolveValue(row: T, col: ColumnDef<T>): unknown;
  protected cellParams(row: T, col: ColumnDef<T>, rowIndex: number): CellRendererParams<T>;
  protected columnVisibilityClasses(col: ColumnDef<T>): string;
  /** Headers are 30px high, so they never wrap: a long heading widens its column instead. */
  protected headerCellClasses(col: ColumnDef<T>): string;
  protected ariaSortFor(col: ColumnDef<T>): 'ascending' | 'descending' | 'none' | undefined;
  protected sortDirection(col: ColumnDef<T>): 'none' | TumAetUiSortDirection;
  protected sortIcon(col: ColumnDef<T>): IconDefinition;
  protected onSortClick(col: ColumnDef<T>): void;
  protected onSearchInput(value: string): void;
  protected onPageChange(page: number): void;
  protected onPageSizeChange(size: number): void;
  private emitDataRequest;
  static ɵfac: i0.ɵɵFactoryDeclaration<TumAetUiTableComponent<any>, never>;
  static ɵcmp: i0.ɵɵComponentDeclaration<TumAetUiTableComponent<any>, "tumaet-ui-table", never, {
    "columns": {
      "alias": "columns";
      "required": true;
      "isSignal": true;
    };
    "rows": {
      "alias": "rows";
      "required": true;
      "isSignal": true;
    };
    "totalRecords": {
      "alias": "totalRecords";
      "required": false;
      "isSignal": true;
    };
    "loading": {
      "alias": "loading";
      "required": false;
      "isSignal": true;
    };
    "rowActions": {
      "alias": "rowActions";
      "required": false;
      "isSignal": true;
    };
    "rowHighlighted": {
      "alias": "rowHighlighted";
      "required": false;
      "isSignal": true;
    };
    "trackBy": {
      "alias": "trackBy";
      "required": false;
      "isSignal": true;
    };
    "striped": {
      "alias": "striped";
      "required": false;
      "isSignal": true;
    };
    "fill": {
      "alias": "fill";
      "required": false;
      "isSignal": true;
    };
    "showSearch": {
      "alias": "showSearch";
      "required": false;
      "isSignal": true;
    };
    "searchPlaceholder": {
      "alias": "searchPlaceholder";
      "required": false;
      "isSignal": true;
    };
    "emptyMessage": {
      "alias": "emptyMessage";
      "required": false;
      "isSignal": true;
    };
    "pageSize": {
      "alias": "pageSize";
      "required": false;
      "isSignal": true;
    };
    "pageSizeOptions": {
      "alias": "pageSizeOptions";
      "required": false;
      "isSignal": true;
    };
    "showRowsPerPage": {
      "alias": "showRowsPerPage";
      "required": false;
      "isSignal": true;
    };
    "showCurrentPageReport": {
      "alias": "showCurrentPageReport";
      "required": false;
      "isSignal": true;
    };
    "initialSortField": {
      "alias": "initialSortField";
      "required": false;
      "isSignal": true;
    };
    "initialSortDirection": {
      "alias": "initialSortDirection";
      "required": false;
      "isSignal": true;
    };
  }, {
    "dataRequest": "dataRequest";
  }, never, ["[tumAetUiTableToolbar]"], true, never>;
}
export { TumAetUiSortDirection as a, ColumnDef as i, CellRendererParams as n, TumAetUiSortState as o, CellTemplateRef as r, TumAetUiTableQueryEvent as s, TumAetUiTableComponent as t };