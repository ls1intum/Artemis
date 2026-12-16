import { t as TumAetUiPaginatorComponent } from "./tumaet-ui-paginator.component-If91hp2x.mjs";
import { t as TumAetUiTableLayoutComponent } from "./tumaet-ui-table-layout.component-CeJ3zv1R.mjs";
import { t as TumAetUiTranslatePipe } from "./tumaet-ui-translate.pipe-CijVwMvA.mjs";
import { t as TumAetUiTooltipDirective } from "./tumaet-ui-tooltip.directive-Cce5u3JR.mjs";
import * as i0 from "@angular/core";
import { ChangeDetectionStrategy, Component, DestroyRef, afterNextRender, booleanAttribute, computed, effect, inject, input, numberAttribute, output, signal, untracked, viewChild } from "@angular/core";
import { FaIconComponent } from "@fortawesome/angular-fontawesome";
import { faCircleQuestion, faMagnifyingGlass, faSort, faSortDown, faSortUp } from "@fortawesome/free-solid-svg-icons";
import { NgTemplateOutlet } from "@angular/common";
import * as i1 from "@angular/cdk/table";
import { CdkTable, CdkTableModule } from "@angular/cdk/table";
import { get } from "lodash-es";
const ACTIONS_COLUMN = "__tum_ui_actions__";
const SEARCH_DEBOUNCE_MS = 300;
const HIDE_BELOW_CLASSES = {
	sm: "tumaet:hidden tumaet:sm:table-cell",
	md: "tumaet:hidden tumaet:md:table-cell",
	lg: "tumaet:hidden tumaet:lg:table-cell",
	xl: "tumaet:hidden tumaet:xl:table-cell",
	"2xl": "tumaet:hidden tumaet:2xl:table-cell"
};
var TumAetUiTableComponent = class TumAetUiTableComponent {
	destroyRef = inject(DestroyRef);
	columns = input.required(...ngDevMode ? [{ debugName: "columns" }] : /* istanbul ignore next */ []);
	rows = input.required(...ngDevMode ? [{ debugName: "rows" }] : /* istanbul ignore next */ []);
	totalRecords = input(0, {
		...ngDevMode ? { debugName: "totalRecords" } : /* istanbul ignore next */ {},
		transform: numberAttribute
	});
	loading = input(false, {
		...ngDevMode ? { debugName: "loading" } : /* istanbul ignore next */ {},
		transform: booleanAttribute
	});
	rowActions = input(void 0, ...ngDevMode ? [{ debugName: "rowActions" }] : /* istanbul ignore next */ []);
	rowHighlighted = input(void 0, ...ngDevMode ? [{ debugName: "rowHighlighted" }] : /* istanbul ignore next */ []);
	trackBy = input(void 0, ...ngDevMode ? [{ debugName: "trackBy" }] : /* istanbul ignore next */ []);
	striped = input(false, {
		...ngDevMode ? { debugName: "striped" } : /* istanbul ignore next */ {},
		transform: booleanAttribute
	});
	fill = input(false, {
		...ngDevMode ? { debugName: "fill" } : /* istanbul ignore next */ {},
		transform: booleanAttribute
	});
	showSearch = input(true, {
		...ngDevMode ? { debugName: "showSearch" } : /* istanbul ignore next */ {},
		transform: booleanAttribute
	});
	searchPlaceholder = input("tumAetUi.table.searchPlaceholder", ...ngDevMode ? [{ debugName: "searchPlaceholder" }] : /* istanbul ignore next */ []);
	emptyMessage = input("tumAetUi.table.noResults", ...ngDevMode ? [{ debugName: "emptyMessage" }] : /* istanbul ignore next */ []);
	pageSize = input(50, {
		...ngDevMode ? { debugName: "pageSize" } : /* istanbul ignore next */ {},
		transform: numberAttribute
	});
	pageSizeOptions = input([
		10,
		20,
		50,
		100,
		200
	], ...ngDevMode ? [{ debugName: "pageSizeOptions" }] : /* istanbul ignore next */ []);
	showRowsPerPage = input(true, {
		...ngDevMode ? { debugName: "showRowsPerPage" } : /* istanbul ignore next */ {},
		transform: booleanAttribute
	});
	showCurrentPageReport = input(true, {
		...ngDevMode ? { debugName: "showCurrentPageReport" } : /* istanbul ignore next */ {},
		transform: booleanAttribute
	});
	initialSortField = input(void 0, ...ngDevMode ? [{ debugName: "initialSortField" }] : /* istanbul ignore next */ []);
	initialSortDirection = input("asc", ...ngDevMode ? [{ debugName: "initialSortDirection" }] : /* istanbul ignore next */ []);
	dataRequest = output();
	ACTIONS_COLUMN = ACTIONS_COLUMN;
	faCircleQuestion = faCircleQuestion;
	faMagnifyingGlass = faMagnifyingGlass;
	faSort = faSort;
	faSortDown = faSortDown;
	faSortUp = faSortUp;
	cdkTable = viewChild(CdkTable, ...ngDevMode ? [{ debugName: "cdkTable" }] : /* istanbul ignore next */ []);
	page = signal(0, ...ngDevMode ? [{ debugName: "page" }] : /* istanbul ignore next */ []);
	pageSizeState = signal(void 0, ...ngDevMode ? [{ debugName: "pageSizeState" }] : /* istanbul ignore next */ []);
	sortState = signal(void 0, ...ngDevMode ? [{ debugName: "sortState" }] : /* istanbul ignore next */ []);
	searchTerm = signal("", ...ngDevMode ? [{ debugName: "searchTerm" }] : /* istanbul ignore next */ []);
	searchTimer;
	effectivePageSize = computed(() => this.pageSizeState() ?? this.pageSize(), ...ngDevMode ? [{ debugName: "effectivePageSize" }] : /* istanbul ignore next */ []);
	currentPage = computed(() => this.page(), ...ngDevMode ? [{ debugName: "currentPage" }] : /* istanbul ignore next */ []);
	effectiveTrackBy = computed(() => this.trackBy() ?? ((_, item) => item), ...ngDevMode ? [{ debugName: "effectiveTrackBy" }] : /* istanbul ignore next */ []);
	displayedColumns = computed(() => {
		const names = this.columns().map((col, index) => this.columnName(col, index));
		return this.rowActions() ? [...names, ACTIONS_COLUMN] : names;
	}, ...ngDevMode ? [{ debugName: "displayedColumns" }] : /* istanbul ignore next */ []);
	tableClasses = computed(() => {
		const base = "tumaet:w-full tumaet:border-separate tumaet:border-spacing-0 tumaet:text-sm";
		return this.striped() ? `${base} tumaet:[&_tbody_tr:nth-child(odd)]:bg-table-striped-background` : base;
	}, ...ngDevMode ? [{ debugName: "tableClasses" }] : /* istanbul ignore next */ []);
	constructor() {
		afterNextRender(() => {
			const field = this.initialSortField();
			if (field) this.sortState.set({
				field,
				direction: this.initialSortDirection()
			});
			this.emitDataRequest();
		});
		effect(() => {
			this.displayedColumns();
			this.cdkTable()?.renderRows();
		});
		effect(() => {
			const total = this.totalRecords();
			const rows = this.effectivePageSize();
			const lastPage = total > 0 ? Math.ceil(total / Math.max(1, rows)) - 1 : 0;
			if (this.page() > lastPage) untracked(() => {
				this.page.set(lastPage);
				this.emitDataRequest();
			});
		});
		this.destroyRef.onDestroy(() => clearTimeout(this.searchTimer));
	}
	resetPage() {
		if (this.page() === 0) return;
		this.page.set(0);
		this.emitDataRequest();
	}
	columnName(col, index) {
		return col.field ?? col.headerKey ?? col.header ?? `col-${index}`;
	}
	resolveValue(row, col) {
		return col.field ? get(row, col.field) : void 0;
	}
	cellParams(row, col, rowIndex) {
		return {
			data: row,
			col,
			value: this.resolveValue(row, col),
			rowIndex
		};
	}
	columnVisibilityClasses(col) {
		return col.hideBelow ? HIDE_BELOW_CLASSES[col.hideBelow] : "";
	}
	headerCellClasses(col) {
		return `${this.columnVisibilityClasses(col)} tumaet:whitespace-nowrap`.trim();
	}
	ariaSortFor(col) {
		if (!col.sort || !col.field) return;
		const sort = this.sortState();
		if (!sort || sort.field !== col.field) return "none";
		return sort.direction === "asc" ? "ascending" : "descending";
	}
	sortDirection(col) {
		const sort = this.sortState();
		if (!sort || sort.field !== col.field) return "none";
		return sort.direction;
	}
	sortIcon(col) {
		switch (this.sortDirection(col)) {
			case "asc": return this.faSortUp;
			case "desc": return this.faSortDown;
			default: return this.faSort;
		}
	}
	onSortClick(col) {
		if (!col.sort || !col.field) return;
		const current = this.sortState();
		this.sortState.set(current && current.field === col.field ? {
			field: col.field,
			direction: current.direction === "asc" ? "desc" : "asc"
		} : {
			field: col.field,
			direction: "asc"
		});
		this.page.set(0);
		this.emitDataRequest();
	}
	onSearchInput(value) {
		clearTimeout(this.searchTimer);
		this.searchTimer = setTimeout(() => {
			this.searchTerm.set(value);
			this.page.set(0);
			this.emitDataRequest();
		}, SEARCH_DEBOUNCE_MS);
	}
	onPageChange(page) {
		this.page.set(page);
		this.emitDataRequest();
	}
	onPageSizeChange(size) {
		this.pageSizeState.set(size);
		this.page.set(0);
		this.emitDataRequest();
	}
	emitDataRequest() {
		this.dataRequest.emit({
			pageIndex: this.page(),
			pageSize: this.effectivePageSize(),
			sort: this.sortState(),
			searchTerm: this.searchTerm().trim() || void 0
		});
	}
	static ɵfac = i0.ɵɵngDeclareFactory({
		minVersion: "12.0.0",
		version: "22.3.2",
		ngImport: i0,
		type: TumAetUiTableComponent,
		deps: [],
		target: i0.ɵɵFactoryTarget.Component
	});
	static ɵcmp = i0.ɵɵngDeclareComponent({
		minVersion: "17.0.0",
		version: "22.3.2",
		type: TumAetUiTableComponent,
		isStandalone: true,
		selector: "tumaet-ui-table",
		inputs: {
			columns: {
				classPropertyName: "columns",
				publicName: "columns",
				isSignal: true,
				isRequired: true,
				transformFunction: null
			},
			rows: {
				classPropertyName: "rows",
				publicName: "rows",
				isSignal: true,
				isRequired: true,
				transformFunction: null
			},
			totalRecords: {
				classPropertyName: "totalRecords",
				publicName: "totalRecords",
				isSignal: true,
				isRequired: false,
				transformFunction: null
			},
			loading: {
				classPropertyName: "loading",
				publicName: "loading",
				isSignal: true,
				isRequired: false,
				transformFunction: null
			},
			rowActions: {
				classPropertyName: "rowActions",
				publicName: "rowActions",
				isSignal: true,
				isRequired: false,
				transformFunction: null
			},
			rowHighlighted: {
				classPropertyName: "rowHighlighted",
				publicName: "rowHighlighted",
				isSignal: true,
				isRequired: false,
				transformFunction: null
			},
			trackBy: {
				classPropertyName: "trackBy",
				publicName: "trackBy",
				isSignal: true,
				isRequired: false,
				transformFunction: null
			},
			striped: {
				classPropertyName: "striped",
				publicName: "striped",
				isSignal: true,
				isRequired: false,
				transformFunction: null
			},
			fill: {
				classPropertyName: "fill",
				publicName: "fill",
				isSignal: true,
				isRequired: false,
				transformFunction: null
			},
			showSearch: {
				classPropertyName: "showSearch",
				publicName: "showSearch",
				isSignal: true,
				isRequired: false,
				transformFunction: null
			},
			searchPlaceholder: {
				classPropertyName: "searchPlaceholder",
				publicName: "searchPlaceholder",
				isSignal: true,
				isRequired: false,
				transformFunction: null
			},
			emptyMessage: {
				classPropertyName: "emptyMessage",
				publicName: "emptyMessage",
				isSignal: true,
				isRequired: false,
				transformFunction: null
			},
			pageSize: {
				classPropertyName: "pageSize",
				publicName: "pageSize",
				isSignal: true,
				isRequired: false,
				transformFunction: null
			},
			pageSizeOptions: {
				classPropertyName: "pageSizeOptions",
				publicName: "pageSizeOptions",
				isSignal: true,
				isRequired: false,
				transformFunction: null
			},
			showRowsPerPage: {
				classPropertyName: "showRowsPerPage",
				publicName: "showRowsPerPage",
				isSignal: true,
				isRequired: false,
				transformFunction: null
			},
			showCurrentPageReport: {
				classPropertyName: "showCurrentPageReport",
				publicName: "showCurrentPageReport",
				isSignal: true,
				isRequired: false,
				transformFunction: null
			},
			initialSortField: {
				classPropertyName: "initialSortField",
				publicName: "initialSortField",
				isSignal: true,
				isRequired: false,
				transformFunction: null
			},
			initialSortDirection: {
				classPropertyName: "initialSortDirection",
				publicName: "initialSortDirection",
				isSignal: true,
				isRequired: false,
				transformFunction: null
			}
		},
		outputs: { dataRequest: "dataRequest" },
		viewQueries: [{
			propertyName: "cdkTable",
			first: true,
			predicate: CdkTable,
			descendants: true,
			isSignal: true
		}],
		ngImport: i0,
		template: "<tumaet-ui-table-layout [loading]=\"loading()\" [fill]=\"fill()\" [empty]=\"rows().length === 0 && !loading()\" [emptyTitle]=\"emptyMessage()\">\n    <!-- Two siblings in the toolbar slot, so the frame can hide the toolbar when the search is off and the consumer projects nothing. -->\n    <div tumAetUiTableToolbar class=\"tumaet:relative tumaet:min-w-16 tumaet:max-w-lg tumaet:flex-1\" [hidden]=\"!showSearch()\">\n        <fa-icon\n            [icon]=\"faMagnifyingGlass\"\n            class=\"tumaet:pointer-events-none tumaet:absolute tumaet:start-2.5 tumaet:top-1/2 tumaet:-translate-y-1/2 tumaet:text-xs tumaet:text-muted\"\n        />\n        <input\n            #searchInput\n            type=\"search\"\n            [placeholder]=\"searchPlaceholder() | tumAetUiTranslate\"\n            [attr.aria-label]=\"searchPlaceholder() | tumAetUiTranslate\"\n            (input)=\"onSearchInput(searchInput.value)\"\n            class=\"tumaet:box-border tumaet:h-7 tumaet:w-full tumaet:rounded-md tumaet:border tumaet:border-control-border tumaet:bg-control-background tumaet:ps-8 tumaet:pe-2 tumaet:text-sm tumaet:text-text\"\n        />\n    </div>\n    <ng-content select=\"[tumAetUiTableToolbar]\" ngProjectAs=\"[tumAetUiTableToolbar]\" />\n\n    <table cdk-table [dataSource]=\"rows()\" [trackBy]=\"effectiveTrackBy()\" [class]=\"tableClasses()\">\n        @for (col of columns(); track columnName(col, $index)) {\n            <ng-container [cdkColumnDef]=\"columnName(col, $index)\">\n                <th\n                    cdk-header-cell\n                    *cdkHeaderCellDef\n                    scope=\"col\"\n                    [style.min-width]=\"col.width\"\n                    [attr.aria-sort]=\"ariaSortFor(col)\"\n                    [class]=\"headerCellClasses(col)\"\n                    class=\"tumaet:bg-table-header tumaet:h-[30px] tumaet:px-4 tumaet:py-0 tumaet:text-start tumaet:font-semibold tumaet:text-text\"\n                >\n                    <span class=\"tumaet:inline-flex tumaet:items-center tumaet:gap-1\">\n                        @if (col.sort && col.field) {\n                            <button\n                                type=\"button\"\n                                class=\"tumaet:inline-flex tumaet:cursor-pointer tumaet:appearance-none tumaet:items-center tumaet:gap-2 tumaet:border-0 tumaet:bg-transparent tumaet:p-0 tumaet:font-semibold tumaet:text-text tumaet:hover:text-accent\"\n                                (click)=\"onSortClick(col)\"\n                            >\n                                @if (col.headerKey) {\n                                    <span>{{ col.headerKey | tumAetUiTranslate }}</span>\n                                } @else {\n                                    <span>{{ col.header }}</span>\n                                }\n                                <fa-icon [icon]=\"sortIcon(col)\" class=\"tumaet:shrink-0 tumaet:text-muted\" />\n                            </button>\n                        } @else if (col.headerKey) {\n                            <span>{{ col.headerKey | tumAetUiTranslate }}</span>\n                        } @else {\n                            <span>{{ col.header }}</span>\n                        }\n                        @if (col.headerTooltip; as headerTooltip) {\n                            @let tooltipText = headerTooltip | tumAetUiTranslate;\n                            <button\n                                type=\"button\"\n                                class=\"tumaet:inline-flex tumaet:cursor-help tumaet:appearance-none tumaet:items-center tumaet:border-0 tumaet:bg-transparent tumaet:p-0 tumaet:text-muted\"\n                                [tumAetUiTooltip]=\"tooltipText\"\n                                [attr.aria-label]=\"tooltipText\"\n                            >\n                                <fa-icon [icon]=\"faCircleQuestion\" />\n                            </button>\n                        }\n                    </span>\n                </th>\n                <td cdk-cell *cdkCellDef=\"let row; let i = index\" [class]=\"columnVisibilityClasses(col)\" class=\"tumaet:border-border tumaet:px-4 tumaet:py-2 tumaet:text-text\">\n                    @if (col.templateRef) {\n                        <ng-container [ngTemplateOutlet]=\"col.templateRef\" [ngTemplateOutletContext]=\"{ $implicit: cellParams(row, col, i) }\" />\n                    } @else {\n                        {{ resolveValue(row, col) }}\n                    }\n                </td>\n            </ng-container>\n        }\n\n        @if (rowActions(); as actions) {\n            <ng-container [cdkColumnDef]=\"ACTIONS_COLUMN\">\n                <th cdk-header-cell *cdkHeaderCellDef scope=\"col\" class=\"tumaet:h-[30px] tumaet:bg-table-header tumaet:px-4 tumaet:py-0\">\n                    <span class=\"tumaet:sr-only\">{{ 'tumAetUi.table.actions' | tumAetUiTranslate }}</span>\n                </th>\n                <!-- Declares no width, so it is the one column auto layout can squeeze: nowrap keeps the controls on one line. -->\n                <td cdk-cell *cdkCellDef=\"let row\" class=\"tumaet:border-border tumaet:px-4 tumaet:py-2 tumaet:text-end tumaet:whitespace-nowrap\">\n                    <ng-container [ngTemplateOutlet]=\"actions\" [ngTemplateOutletContext]=\"{ $implicit: row }\" />\n                </td>\n            </ng-container>\n        }\n\n        <tr cdk-header-row *cdkHeaderRowDef=\"displayedColumns(); sticky: true\" class=\"tumaet:bg-table-header\"></tr>\n        <tr cdk-row *cdkRowDef=\"let row; columns: displayedColumns()\" [class.tumaet-ui-table-row-highlighted]=\"rowHighlighted()?.(row) ?? false\"></tr>\n    </table>\n\n    <tumaet-ui-paginator\n        tumAetUiTableFooter\n        [totalRecords]=\"totalRecords()\"\n        [page]=\"currentPage()\"\n        [pageSize]=\"effectivePageSize()\"\n        [pageSizeOptions]=\"pageSizeOptions()\"\n        [showRowsPerPage]=\"showRowsPerPage()\"\n        [showCurrentPageReport]=\"showCurrentPageReport()\"\n        [disabled]=\"loading()\"\n        (pageChange)=\"onPageChange($event)\"\n        (pageSizeChange)=\"onPageSizeChange($event)\"\n    />\n</tumaet-ui-table-layout>\n",
		styles: ["@layer tumaet-ui{:host{display:contents}.cdk-table{width:100%}.cdk-table td{border-bottom-width:1px;border-bottom-style:solid}.cdk-table tr:last-child td{border-bottom-width:0}.cdk-table tr.tumaet-ui-table-row-highlighted{background-color:var(--tumaet-ui-highlight-background);color:var(--tumaet-ui-highlight-color);font-weight:500}}\n"],
		dependencies: [
			{
				kind: "ngmodule",
				type: CdkTableModule
			},
			{
				kind: "component",
				type: i1.CdkTable,
				selector: "cdk-table, table[cdk-table]",
				inputs: [
					"trackBy",
					"dataSource",
					"multiTemplateDataRows",
					"fixedLayout",
					"recycleRows"
				],
				outputs: ["contentChanged"],
				exportAs: ["cdkTable"]
			},
			{
				kind: "directive",
				type: i1.CdkRowDef,
				selector: "[cdkRowDef]",
				inputs: ["cdkRowDefColumns", "cdkRowDefWhen"]
			},
			{
				kind: "directive",
				type: i1.CdkCellDef,
				selector: "[cdkCellDef]"
			},
			{
				kind: "directive",
				type: i1.CdkHeaderCellDef,
				selector: "[cdkHeaderCellDef]"
			},
			{
				kind: "directive",
				type: i1.CdkColumnDef,
				selector: "[cdkColumnDef]",
				inputs: [
					"cdkColumnDef",
					"sticky",
					"stickyEnd"
				]
			},
			{
				kind: "directive",
				type: i1.CdkCell,
				selector: "cdk-cell, td[cdk-cell]"
			},
			{
				kind: "component",
				type: i1.CdkRow,
				selector: "cdk-row, tr[cdk-row]"
			},
			{
				kind: "directive",
				type: i1.CdkHeaderCell,
				selector: "cdk-header-cell, th[cdk-header-cell]"
			},
			{
				kind: "component",
				type: i1.CdkHeaderRow,
				selector: "cdk-header-row, tr[cdk-header-row]"
			},
			{
				kind: "directive",
				type: i1.CdkHeaderRowDef,
				selector: "[cdkHeaderRowDef]",
				inputs: ["cdkHeaderRowDef", "cdkHeaderRowDefSticky"]
			},
			{
				kind: "directive",
				type: NgTemplateOutlet,
				selector: "[ngTemplateOutlet]",
				inputs: [
					"ngTemplateOutletContext",
					"ngTemplateOutlet",
					"ngTemplateOutletInjector"
				]
			},
			{
				kind: "component",
				type: FaIconComponent,
				selector: "fa-icon",
				inputs: [
					"icon",
					"title",
					"animation",
					"mask",
					"flip",
					"size",
					"pull",
					"border",
					"inverse",
					"symbol",
					"rotate",
					"fixedWidth",
					"transform",
					"a11yRole"
				],
				outputs: [
					"iconChange",
					"titleChange",
					"animationChange",
					"maskChange",
					"flipChange",
					"sizeChange",
					"pullChange",
					"borderChange",
					"inverseChange",
					"symbolChange",
					"rotateChange",
					"fixedWidthChange",
					"transformChange",
					"a11yRoleChange"
				]
			},
			{
				kind: "component",
				type: TumAetUiPaginatorComponent,
				selector: "tumaet-ui-paginator",
				inputs: [
					"ariaLabel",
					"totalRecords",
					"page",
					"pageSize",
					"pageSizeOptions",
					"disabled",
					"showCurrentPageReport",
					"compactPageSize",
					"showRowsPerPage"
				],
				outputs: ["pageChange", "pageSizeChange"]
			},
			{
				kind: "component",
				type: TumAetUiTableLayoutComponent,
				selector: "tumaet-ui-table-layout",
				inputs: [
					"loading",
					"fill",
					"empty",
					"emptyTitle",
					"emptyDescription"
				]
			},
			{
				kind: "directive",
				type: TumAetUiTooltipDirective,
				selector: "[tumAetUiTooltip]",
				inputs: [
					"tumAetUiTooltip",
					"tumAetUiTooltipPlacement",
					"tumAetUiTooltipDescribesHost",
					"showDelayMs",
					"hideDelayMs"
				]
			},
			{
				kind: "pipe",
				type: TumAetUiTranslatePipe,
				name: "tumAetUiTranslate"
			}
		],
		changeDetection: i0.ChangeDetectionStrategy.OnPush
	});
};
i0.ɵɵngDeclareClassMetadata({
	minVersion: "12.0.0",
	version: "22.3.2",
	ngImport: i0,
	type: TumAetUiTableComponent,
	decorators: [{
		type: Component,
		args: [{
			selector: "tumaet-ui-table",
			imports: [
				CdkTableModule,
				NgTemplateOutlet,
				FaIconComponent,
				TumAetUiTranslatePipe,
				TumAetUiPaginatorComponent,
				TumAetUiTableLayoutComponent,
				TumAetUiTooltipDirective
			],
			changeDetection: ChangeDetectionStrategy.OnPush,
			template: "<tumaet-ui-table-layout [loading]=\"loading()\" [fill]=\"fill()\" [empty]=\"rows().length === 0 && !loading()\" [emptyTitle]=\"emptyMessage()\">\n    <!-- Two siblings in the toolbar slot, so the frame can hide the toolbar when the search is off and the consumer projects nothing. -->\n    <div tumAetUiTableToolbar class=\"tumaet:relative tumaet:min-w-16 tumaet:max-w-lg tumaet:flex-1\" [hidden]=\"!showSearch()\">\n        <fa-icon\n            [icon]=\"faMagnifyingGlass\"\n            class=\"tumaet:pointer-events-none tumaet:absolute tumaet:start-2.5 tumaet:top-1/2 tumaet:-translate-y-1/2 tumaet:text-xs tumaet:text-muted\"\n        />\n        <input\n            #searchInput\n            type=\"search\"\n            [placeholder]=\"searchPlaceholder() | tumAetUiTranslate\"\n            [attr.aria-label]=\"searchPlaceholder() | tumAetUiTranslate\"\n            (input)=\"onSearchInput(searchInput.value)\"\n            class=\"tumaet:box-border tumaet:h-7 tumaet:w-full tumaet:rounded-md tumaet:border tumaet:border-control-border tumaet:bg-control-background tumaet:ps-8 tumaet:pe-2 tumaet:text-sm tumaet:text-text\"\n        />\n    </div>\n    <ng-content select=\"[tumAetUiTableToolbar]\" ngProjectAs=\"[tumAetUiTableToolbar]\" />\n\n    <table cdk-table [dataSource]=\"rows()\" [trackBy]=\"effectiveTrackBy()\" [class]=\"tableClasses()\">\n        @for (col of columns(); track columnName(col, $index)) {\n            <ng-container [cdkColumnDef]=\"columnName(col, $index)\">\n                <th\n                    cdk-header-cell\n                    *cdkHeaderCellDef\n                    scope=\"col\"\n                    [style.min-width]=\"col.width\"\n                    [attr.aria-sort]=\"ariaSortFor(col)\"\n                    [class]=\"headerCellClasses(col)\"\n                    class=\"tumaet:bg-table-header tumaet:h-[30px] tumaet:px-4 tumaet:py-0 tumaet:text-start tumaet:font-semibold tumaet:text-text\"\n                >\n                    <span class=\"tumaet:inline-flex tumaet:items-center tumaet:gap-1\">\n                        @if (col.sort && col.field) {\n                            <button\n                                type=\"button\"\n                                class=\"tumaet:inline-flex tumaet:cursor-pointer tumaet:appearance-none tumaet:items-center tumaet:gap-2 tumaet:border-0 tumaet:bg-transparent tumaet:p-0 tumaet:font-semibold tumaet:text-text tumaet:hover:text-accent\"\n                                (click)=\"onSortClick(col)\"\n                            >\n                                @if (col.headerKey) {\n                                    <span>{{ col.headerKey | tumAetUiTranslate }}</span>\n                                } @else {\n                                    <span>{{ col.header }}</span>\n                                }\n                                <fa-icon [icon]=\"sortIcon(col)\" class=\"tumaet:shrink-0 tumaet:text-muted\" />\n                            </button>\n                        } @else if (col.headerKey) {\n                            <span>{{ col.headerKey | tumAetUiTranslate }}</span>\n                        } @else {\n                            <span>{{ col.header }}</span>\n                        }\n                        @if (col.headerTooltip; as headerTooltip) {\n                            @let tooltipText = headerTooltip | tumAetUiTranslate;\n                            <button\n                                type=\"button\"\n                                class=\"tumaet:inline-flex tumaet:cursor-help tumaet:appearance-none tumaet:items-center tumaet:border-0 tumaet:bg-transparent tumaet:p-0 tumaet:text-muted\"\n                                [tumAetUiTooltip]=\"tooltipText\"\n                                [attr.aria-label]=\"tooltipText\"\n                            >\n                                <fa-icon [icon]=\"faCircleQuestion\" />\n                            </button>\n                        }\n                    </span>\n                </th>\n                <td cdk-cell *cdkCellDef=\"let row; let i = index\" [class]=\"columnVisibilityClasses(col)\" class=\"tumaet:border-border tumaet:px-4 tumaet:py-2 tumaet:text-text\">\n                    @if (col.templateRef) {\n                        <ng-container [ngTemplateOutlet]=\"col.templateRef\" [ngTemplateOutletContext]=\"{ $implicit: cellParams(row, col, i) }\" />\n                    } @else {\n                        {{ resolveValue(row, col) }}\n                    }\n                </td>\n            </ng-container>\n        }\n\n        @if (rowActions(); as actions) {\n            <ng-container [cdkColumnDef]=\"ACTIONS_COLUMN\">\n                <th cdk-header-cell *cdkHeaderCellDef scope=\"col\" class=\"tumaet:h-[30px] tumaet:bg-table-header tumaet:px-4 tumaet:py-0\">\n                    <span class=\"tumaet:sr-only\">{{ 'tumAetUi.table.actions' | tumAetUiTranslate }}</span>\n                </th>\n                <!-- Declares no width, so it is the one column auto layout can squeeze: nowrap keeps the controls on one line. -->\n                <td cdk-cell *cdkCellDef=\"let row\" class=\"tumaet:border-border tumaet:px-4 tumaet:py-2 tumaet:text-end tumaet:whitespace-nowrap\">\n                    <ng-container [ngTemplateOutlet]=\"actions\" [ngTemplateOutletContext]=\"{ $implicit: row }\" />\n                </td>\n            </ng-container>\n        }\n\n        <tr cdk-header-row *cdkHeaderRowDef=\"displayedColumns(); sticky: true\" class=\"tumaet:bg-table-header\"></tr>\n        <tr cdk-row *cdkRowDef=\"let row; columns: displayedColumns()\" [class.tumaet-ui-table-row-highlighted]=\"rowHighlighted()?.(row) ?? false\"></tr>\n    </table>\n\n    <tumaet-ui-paginator\n        tumAetUiTableFooter\n        [totalRecords]=\"totalRecords()\"\n        [page]=\"currentPage()\"\n        [pageSize]=\"effectivePageSize()\"\n        [pageSizeOptions]=\"pageSizeOptions()\"\n        [showRowsPerPage]=\"showRowsPerPage()\"\n        [showCurrentPageReport]=\"showCurrentPageReport()\"\n        [disabled]=\"loading()\"\n        (pageChange)=\"onPageChange($event)\"\n        (pageSizeChange)=\"onPageSizeChange($event)\"\n    />\n</tumaet-ui-table-layout>\n",
			styles: ["@layer tumaet-ui{:host{display:contents}.cdk-table{width:100%}.cdk-table td{border-bottom-width:1px;border-bottom-style:solid}.cdk-table tr:last-child td{border-bottom-width:0}.cdk-table tr.tumaet-ui-table-row-highlighted{background-color:var(--tumaet-ui-highlight-background);color:var(--tumaet-ui-highlight-color);font-weight:500}}\n"]
		}]
	}],
	ctorParameters: () => [],
	propDecorators: {
		columns: [{
			type: i0.Input,
			args: [{
				isSignal: true,
				alias: "columns",
				required: true
			}]
		}],
		rows: [{
			type: i0.Input,
			args: [{
				isSignal: true,
				alias: "rows",
				required: true
			}]
		}],
		totalRecords: [{
			type: i0.Input,
			args: [{
				isSignal: true,
				alias: "totalRecords",
				required: false
			}]
		}],
		loading: [{
			type: i0.Input,
			args: [{
				isSignal: true,
				alias: "loading",
				required: false
			}]
		}],
		rowActions: [{
			type: i0.Input,
			args: [{
				isSignal: true,
				alias: "rowActions",
				required: false
			}]
		}],
		rowHighlighted: [{
			type: i0.Input,
			args: [{
				isSignal: true,
				alias: "rowHighlighted",
				required: false
			}]
		}],
		trackBy: [{
			type: i0.Input,
			args: [{
				isSignal: true,
				alias: "trackBy",
				required: false
			}]
		}],
		striped: [{
			type: i0.Input,
			args: [{
				isSignal: true,
				alias: "striped",
				required: false
			}]
		}],
		fill: [{
			type: i0.Input,
			args: [{
				isSignal: true,
				alias: "fill",
				required: false
			}]
		}],
		showSearch: [{
			type: i0.Input,
			args: [{
				isSignal: true,
				alias: "showSearch",
				required: false
			}]
		}],
		searchPlaceholder: [{
			type: i0.Input,
			args: [{
				isSignal: true,
				alias: "searchPlaceholder",
				required: false
			}]
		}],
		emptyMessage: [{
			type: i0.Input,
			args: [{
				isSignal: true,
				alias: "emptyMessage",
				required: false
			}]
		}],
		pageSize: [{
			type: i0.Input,
			args: [{
				isSignal: true,
				alias: "pageSize",
				required: false
			}]
		}],
		pageSizeOptions: [{
			type: i0.Input,
			args: [{
				isSignal: true,
				alias: "pageSizeOptions",
				required: false
			}]
		}],
		showRowsPerPage: [{
			type: i0.Input,
			args: [{
				isSignal: true,
				alias: "showRowsPerPage",
				required: false
			}]
		}],
		showCurrentPageReport: [{
			type: i0.Input,
			args: [{
				isSignal: true,
				alias: "showCurrentPageReport",
				required: false
			}]
		}],
		initialSortField: [{
			type: i0.Input,
			args: [{
				isSignal: true,
				alias: "initialSortField",
				required: false
			}]
		}],
		initialSortDirection: [{
			type: i0.Input,
			args: [{
				isSignal: true,
				alias: "initialSortDirection",
				required: false
			}]
		}],
		dataRequest: [{
			type: i0.Output,
			args: ["dataRequest"]
		}],
		cdkTable: [{
			type: i0.ViewChild,
			args: [i0.forwardRef(() => CdkTable), { isSignal: true }]
		}]
	}
});
export { TumAetUiTableComponent as t };

//# sourceMappingURL=table-BxvD7V_n.mjs.map