import * as i0 from "@angular/core";
/** Controlled, single-line paginator (at most 40px high) using zero-based page indexes. Meant for the footer of a table layout. */
declare class TumAetUiPaginatorComponent {
  private readonly directionality;
  private readonly destroyRef;
  private readonly direction;
  readonly ariaLabel: import("@angular/core").InputSignal<string | undefined>;
  /** Total records in the consumer-owned result set. */
  readonly totalRecords: import("@angular/core").InputSignalWithTransform<number, unknown>;
  /** Zero-based active page index. */
  readonly page: import("@angular/core").InputSignalWithTransform<number, unknown>;
  /** Controlled number of records per page. */
  readonly pageSize: import("@angular/core").InputSignalWithTransform<number, unknown>;
  readonly pageSizeOptions: import("@angular/core").InputSignal<number[]>;
  readonly disabled: import("@angular/core").InputSignalWithTransform<boolean, unknown>;
  readonly showCurrentPageReport: import("@angular/core").InputSignalWithTransform<boolean, unknown>;
  /** Keeps the page-size select available in narrow tables where the rows themselves can scroll. */
  readonly compactPageSize: import("@angular/core").InputSignalWithTransform<boolean, unknown>;
  readonly showRowsPerPage: import("@angular/core").InputSignalWithTransform<boolean, unknown>;
  /** Requests a zero-based page without mutating `page`. */
  readonly pageChange: import("@angular/core").OutputEmitterRef<number>;
  /** Requests a page size without mutating `pageSize`. */
  readonly pageSizeChange: import("@angular/core").OutputEmitterRef<number>;
  protected readonly firstPageIcon: import("@angular/core").Signal<import("@fortawesome/fontawesome-svg-core").IconDefinition>;
  protected readonly previousPageIcon: import("@angular/core").Signal<import("@fortawesome/fontawesome-svg-core").IconDefinition>;
  protected readonly nextPageIcon: import("@angular/core").Signal<import("@fortawesome/fontawesome-svg-core").IconDefinition>;
  protected readonly lastPageIcon: import("@angular/core").Signal<import("@fortawesome/fontawesome-svg-core").IconDefinition>;
  protected readonly pageSizeIcon: import("@fortawesome/fontawesome-svg-core").IconDefinition;
  protected readonly navButtonClasses = "tumaet:inline-flex tumaet:h-7 tumaet:min-w-7 tumaet:shrink-0 tumaet:cursor-pointer tumaet:appearance-none tumaet:items-center tumaet:justify-center tumaet:rounded-md tumaet:border-0 tumaet:bg-transparent tumaet:px-1.5 tumaet:text-xs tumaet:tabular-nums tumaet:text-text tumaet:transition-colors tumaet:hover:bg-hover-background tumaet:disabled:pointer-events-none tumaet:disabled:opacity-40";
  protected readonly selectedPageClasses: string;
  protected readonly totalPages: import("@angular/core").Signal<number>;
  protected readonly clampedPage: import("@angular/core").Signal<number>;
  protected readonly isFirst: import("@angular/core").Signal<boolean>;
  protected readonly isLast: import("@angular/core").Signal<boolean>;
  protected readonly rangeBegin: import("@angular/core").Signal<number>;
  protected readonly rangeEnd: import("@angular/core").Signal<number>;
  protected readonly visiblePages: import("@angular/core").Signal<number[]>;
  constructor();
  protected goToPage(target: number): void;
  protected goToFirst(): void;
  protected goToPrevious(): void;
  protected goToNext(): void;
  protected goToLast(): void;
  protected onPageSizeChange(value: number): void;
  static ɵfac: i0.ɵɵFactoryDeclaration<TumAetUiPaginatorComponent, never>;
  static ɵcmp: i0.ɵɵComponentDeclaration<TumAetUiPaginatorComponent, "tumaet-ui-paginator", never, {
    "ariaLabel": {
      "alias": "ariaLabel";
      "required": false;
      "isSignal": true;
    };
    "totalRecords": {
      "alias": "totalRecords";
      "required": false;
      "isSignal": true;
    };
    "page": {
      "alias": "page";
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
    "disabled": {
      "alias": "disabled";
      "required": false;
      "isSignal": true;
    };
    "showCurrentPageReport": {
      "alias": "showCurrentPageReport";
      "required": false;
      "isSignal": true;
    };
    "compactPageSize": {
      "alias": "compactPageSize";
      "required": false;
      "isSignal": true;
    };
    "showRowsPerPage": {
      "alias": "showRowsPerPage";
      "required": false;
      "isSignal": true;
    };
  }, {
    "pageChange": "pageChange";
    "pageSizeChange": "pageSizeChange";
  }, never, never, true, never>;
}
export { TumAetUiPaginatorComponent as t };