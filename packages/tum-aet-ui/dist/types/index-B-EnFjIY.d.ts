import * as i0 from "@angular/core";
import { TemplateRef, TrackByFunction } from "@angular/core";
type TumAetUiSortDirection = 'asc' | 'desc' | 'none';
declare class TumAetUiTableSortableColumnComponent {
  private readonly table;
  readonly field: import("@angular/core").InputSignal<string>;
  readonly disabled: import("@angular/core").InputSignalWithTransform<boolean, unknown>;
  protected readonly direction: import("@angular/core").Signal<TumAetUiSortDirection>;
  protected readonly ariaSort: import("@angular/core").Signal<"none" | "ascending" | "descending">;
  protected readonly sortIcon: import("@angular/core").Signal<import("@fortawesome/fontawesome-svg-core").IconDefinition>;
  protected readonly hostClasses: import("@angular/core").Signal<"" | "tumaet:cursor-pointer tumaet:select-none tumaet:hover:bg-table-header-hover">;
  protected onActivate(): void;
  /** The whole header cell sorts, not only the label: a click on the button itself is handled by the button. */
  protected onHostClick(event: MouseEvent): void;
  static ɵfac: i0.ɵɵFactoryDeclaration<TumAetUiTableSortableColumnComponent, never>;
  static ɵcmp: i0.ɵɵComponentDeclaration<TumAetUiTableSortableColumnComponent, "th[tumAetUiSortableColumn]", never, {
    "field": {
      "alias": "tumAetUiSortableColumn";
      "required": true;
      "isSignal": true;
    };
    "disabled": {
      "alias": "disabled";
      "required": false;
      "isSignal": true;
    };
  }, {}, never, ["*"], true, never>;
}
type TumAetUiTableSize = 'small' | 'normal' | 'large';
interface TumAetUiTableSortEvent {
  field: string;
  order: number;
}
declare class TumAetUiTableDirective {
  readonly size: import("@angular/core").InputSignal<TumAetUiTableSize>;
  readonly striped: import("@angular/core").InputSignalWithTransform<boolean, unknown>;
  readonly rowHover: import("@angular/core").InputSignalWithTransform<boolean, unknown>;
  readonly sortField: import("@angular/core").InputSignal<string | undefined>;
  readonly sortOrder: import("@angular/core").InputSignalWithTransform<number, unknown>;
  readonly defaultSortOrder: import("@angular/core").InputSignalWithTransform<number, unknown>;
  readonly sortChange: import("@angular/core").OutputEmitterRef<TumAetUiTableSortEvent>;
  protected readonly hostClasses: import("@angular/core").Signal<string>;
  requestSort(field: string): void;
  static ɵfac: i0.ɵɵFactoryDeclaration<TumAetUiTableDirective, never>;
  static ɵdir: i0.ɵɵDirectiveDeclaration<TumAetUiTableDirective, "table[tumAetUiTable]", never, {
    "size": {
      "alias": "size";
      "required": false;
      "isSignal": true;
    };
    "striped": {
      "alias": "striped";
      "required": false;
      "isSignal": true;
    };
    "rowHover": {
      "alias": "rowHover";
      "required": false;
      "isSignal": true;
    };
    "sortField": {
      "alias": "sortField";
      "required": false;
      "isSignal": true;
    };
    "sortOrder": {
      "alias": "sortOrder";
      "required": false;
      "isSignal": true;
    };
    "defaultSortOrder": {
      "alias": "defaultSortOrder";
      "required": false;
      "isSignal": true;
    };
  }, {
    "sortChange": "sortChange";
  }, never, never, true, never>;
}
/** Fixed-row-height virtual table for large in-memory collections. */
declare class TumAetUiTableVirtualScrollComponent<T> {
  readonly items: import("@angular/core").InputSignal<readonly T[]>;
  /** Row height in CSS pixels used by the CDK fixed-size virtual-scroll strategy. */
  readonly itemSize: import("@angular/core").InputSignal<number>;
  readonly rowTemplate: import("@angular/core").InputSignal<TemplateRef<{
    $implicit: T;
    index: number;
  }>>;
  readonly size: import("@angular/core").InputSignal<TumAetUiTableSize>;
  readonly striped: import("@angular/core").InputSignalWithTransform<boolean, unknown>;
  readonly rowHover: import("@angular/core").InputSignalWithTransform<boolean, unknown>;
  readonly scrollHeight: import("@angular/core").InputSignal<string>;
  readonly minWidth: import("@angular/core").InputSignal<string | undefined>;
  readonly trackBy: import("@angular/core").InputSignal<TrackByFunction<T> | undefined>;
  readonly ariaDescribedBy: import("@angular/core").InputSignal<string | undefined>;
  protected readonly isFlexHeight: import("@angular/core").Signal<boolean>;
  protected readonly viewportHeight: import("@angular/core").Signal<string | undefined>;
  protected readonly effectiveTrackBy: import("@angular/core").Signal<TrackByFunction<T>>;
  protected readonly headerClasses: import("@angular/core").Signal<string>;
  protected readonly rowClasses: import("@angular/core").Signal<string>;
  protected stripeClass(index: number): string;
  static ɵfac: i0.ɵɵFactoryDeclaration<TumAetUiTableVirtualScrollComponent<any>, never>;
  static ɵcmp: i0.ɵɵComponentDeclaration<TumAetUiTableVirtualScrollComponent<any>, "tumaet-ui-table-virtual-scroll", never, {
    "items": {
      "alias": "items";
      "required": true;
      "isSignal": true;
    };
    "itemSize": {
      "alias": "itemSize";
      "required": true;
      "isSignal": true;
    };
    "rowTemplate": {
      "alias": "rowTemplate";
      "required": true;
      "isSignal": true;
    };
    "size": {
      "alias": "size";
      "required": false;
      "isSignal": true;
    };
    "striped": {
      "alias": "striped";
      "required": false;
      "isSignal": true;
    };
    "rowHover": {
      "alias": "rowHover";
      "required": false;
      "isSignal": true;
    };
    "scrollHeight": {
      "alias": "scrollHeight";
      "required": false;
      "isSignal": true;
    };
    "minWidth": {
      "alias": "minWidth";
      "required": false;
      "isSignal": true;
    };
    "trackBy": {
      "alias": "trackBy";
      "required": false;
      "isSignal": true;
    };
    "ariaDescribedBy": {
      "alias": "ariaDescribedBy";
      "required": false;
      "isSignal": true;
    };
  }, {}, never, ["*"], true, never>;
}
export { TumAetUiTableSortableColumnComponent as a, TumAetUiTableSortEvent as i, TumAetUiTableDirective as n, TumAetUiTableSize as r, TumAetUiTableVirtualScrollComponent as t };