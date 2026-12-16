import { t as TumAetUiTranslatePipe } from "./tumaet-ui-translate.pipe-CijVwMvA.mjs";
import * as i0 from "@angular/core";
import { ChangeDetectionStrategy, Component, DestroyRef, booleanAttribute, computed, inject, input, numberAttribute, output, signal } from "@angular/core";
import { FaIconComponent } from "@fortawesome/angular-fontawesome";
import { faAngleLeft, faAngleRight, faAnglesLeft, faAnglesRight, faChevronDown } from "@fortawesome/free-solid-svg-icons";
import * as i1 from "@angular/forms";
import { FormsModule } from "@angular/forms";
import { Directionality } from "@angular/cdk/bidi";
const PAGE_LINK_SIZE = 3;
const NAV_BUTTON_CLASSES = "tumaet:inline-flex tumaet:h-7 tumaet:min-w-7 tumaet:shrink-0 tumaet:cursor-pointer tumaet:appearance-none tumaet:items-center tumaet:justify-center tumaet:rounded-md tumaet:border-0 tumaet:bg-transparent tumaet:px-1.5 tumaet:text-xs tumaet:tabular-nums tumaet:text-text tumaet:transition-colors tumaet:hover:bg-hover-background tumaet:disabled:pointer-events-none tumaet:disabled:opacity-40";
var TumAetUiPaginatorComponent = class TumAetUiPaginatorComponent {
	directionality = inject(Directionality);
	destroyRef = inject(DestroyRef);
	direction = signal(this.directionality.value, ...ngDevMode ? [{ debugName: "direction" }] : /* istanbul ignore next */ []);
	ariaLabel = input(...ngDevMode ? [void 0, { debugName: "ariaLabel" }] : /* istanbul ignore next */ []);
	totalRecords = input(0, {
		...ngDevMode ? { debugName: "totalRecords" } : /* istanbul ignore next */ {},
		transform: numberAttribute
	});
	page = input(0, {
		...ngDevMode ? { debugName: "page" } : /* istanbul ignore next */ {},
		transform: numberAttribute
	});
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
	disabled = input(false, {
		...ngDevMode ? { debugName: "disabled" } : /* istanbul ignore next */ {},
		transform: booleanAttribute
	});
	showCurrentPageReport = input(true, {
		...ngDevMode ? { debugName: "showCurrentPageReport" } : /* istanbul ignore next */ {},
		transform: booleanAttribute
	});
	compactPageSize = input(false, {
		...ngDevMode ? { debugName: "compactPageSize" } : /* istanbul ignore next */ {},
		transform: booleanAttribute
	});
	showRowsPerPage = input(true, {
		...ngDevMode ? { debugName: "showRowsPerPage" } : /* istanbul ignore next */ {},
		transform: booleanAttribute
	});
	pageChange = output();
	pageSizeChange = output();
	firstPageIcon = computed(() => this.direction() === "rtl" ? faAnglesRight : faAnglesLeft, ...ngDevMode ? [{ debugName: "firstPageIcon" }] : /* istanbul ignore next */ []);
	previousPageIcon = computed(() => this.direction() === "rtl" ? faAngleRight : faAngleLeft, ...ngDevMode ? [{ debugName: "previousPageIcon" }] : /* istanbul ignore next */ []);
	nextPageIcon = computed(() => this.direction() === "rtl" ? faAngleLeft : faAngleRight, ...ngDevMode ? [{ debugName: "nextPageIcon" }] : /* istanbul ignore next */ []);
	lastPageIcon = computed(() => this.direction() === "rtl" ? faAnglesLeft : faAnglesRight, ...ngDevMode ? [{ debugName: "lastPageIcon" }] : /* istanbul ignore next */ []);
	pageSizeIcon = faChevronDown;
	navButtonClasses = NAV_BUTTON_CLASSES;
	selectedPageClasses = NAV_BUTTON_CLASSES.replace("tumaet:bg-transparent", "tumaet:bg-primary/15").replace("tumaet:text-text", "tumaet:font-semibold tumaet:text-accent");
	totalPages = computed(() => Math.max(1, Math.ceil(this.totalRecords() / Math.max(1, this.pageSize()))), ...ngDevMode ? [{ debugName: "totalPages" }] : /* istanbul ignore next */ []);
	clampedPage = computed(() => Math.min(Math.max(0, this.page()), this.totalPages() - 1), ...ngDevMode ? [{ debugName: "clampedPage" }] : /* istanbul ignore next */ []);
	isFirst = computed(() => this.clampedPage() <= 0, ...ngDevMode ? [{ debugName: "isFirst" }] : /* istanbul ignore next */ []);
	isLast = computed(() => this.clampedPage() >= this.totalPages() - 1, ...ngDevMode ? [{ debugName: "isLast" }] : /* istanbul ignore next */ []);
	rangeBegin = computed(() => this.totalRecords() === 0 ? 0 : this.clampedPage() * this.pageSize() + 1, ...ngDevMode ? [{ debugName: "rangeBegin" }] : /* istanbul ignore next */ []);
	rangeEnd = computed(() => Math.min(this.totalRecords(), (this.clampedPage() + 1) * this.pageSize()), ...ngDevMode ? [{ debugName: "rangeEnd" }] : /* istanbul ignore next */ []);
	visiblePages = computed(() => {
		const total = this.totalPages();
		const size = Math.min(PAGE_LINK_SIZE, total);
		let start = Math.max(0, this.clampedPage() - Math.floor(size / 2));
		const end = Math.min(total, start + size);
		start = Math.max(0, end - size);
		return Array.from({ length: end - start }, (_, i) => start + i);
	}, ...ngDevMode ? [{ debugName: "visiblePages" }] : /* istanbul ignore next */ []);
	constructor() {
		const directionChanges = this.directionality.change.subscribe((direction) => this.direction.set(direction));
		this.destroyRef.onDestroy(() => directionChanges.unsubscribe());
	}
	goToPage(target) {
		if (!this.disabled() && target !== this.page() && target >= 0 && target < this.totalPages()) this.pageChange.emit(target);
	}
	goToFirst() {
		if (!this.disabled() && !this.isFirst()) this.pageChange.emit(0);
	}
	goToPrevious() {
		if (!this.disabled() && !this.isFirst()) this.pageChange.emit(this.clampedPage() - 1);
	}
	goToNext() {
		if (!this.disabled() && !this.isLast()) this.pageChange.emit(this.clampedPage() + 1);
	}
	goToLast() {
		if (!this.disabled() && !this.isLast()) this.pageChange.emit(this.totalPages() - 1);
	}
	onPageSizeChange(value) {
		this.pageSizeChange.emit(value);
	}
	static ɵfac = i0.ɵɵngDeclareFactory({
		minVersion: "12.0.0",
		version: "22.3.2",
		ngImport: i0,
		type: TumAetUiPaginatorComponent,
		deps: [],
		target: i0.ɵɵFactoryTarget.Component
	});
	static ɵcmp = i0.ɵɵngDeclareComponent({
		minVersion: "17.0.0",
		version: "22.3.2",
		type: TumAetUiPaginatorComponent,
		isStandalone: true,
		selector: "tumaet-ui-paginator",
		inputs: {
			ariaLabel: {
				classPropertyName: "ariaLabel",
				publicName: "ariaLabel",
				isSignal: true,
				isRequired: false,
				transformFunction: null
			},
			totalRecords: {
				classPropertyName: "totalRecords",
				publicName: "totalRecords",
				isSignal: true,
				isRequired: false,
				transformFunction: null
			},
			page: {
				classPropertyName: "page",
				publicName: "page",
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
			disabled: {
				classPropertyName: "disabled",
				publicName: "disabled",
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
			compactPageSize: {
				classPropertyName: "compactPageSize",
				publicName: "compactPageSize",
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
			}
		},
		outputs: {
			pageChange: "pageChange",
			pageSizeChange: "pageSizeChange"
		},
		ngImport: i0,
		template: "<!--\n    One line, at most 40px high. The nav is a size container, so the layout follows the width of the table it sits under\n    (dialogs included) instead of the viewport: the page-size select and page links go first, then the range text.\n-->\n<nav [attr.aria-label]=\"ariaLabel() ?? ('tumAetUi.paginator.ariaLabel' | tumAetUiTranslate)\" class=\"tumaet:@container tumaet:w-full\">\n    <div\n        class=\"tumaet:flex tumaet:h-10 tumaet:items-center tumaet:border-t tumaet:border-border tumaet:justify-between tumaet:gap-2 tumaet:px-2 tumaet:text-xs tumaet:whitespace-nowrap tumaet:text-muted\"\n    >\n        @if (showCurrentPageReport()) {\n            <span class=\"tumaet:min-w-0 tumaet:truncate tumaet:tabular-nums\" aria-live=\"polite\" data-testid=\"paginator-report\">\n                <span class=\"tumaet:hidden tumaet:@md:inline\">\n                    {{ 'tumAetUi.paginator.compactReport' | tumAetUiTranslate: { first: rangeBegin(), second: rangeEnd(), total: totalRecords() } }}\n                </span>\n                <span\n                    class=\"tumaet:@md:hidden\"\n                    [attr.aria-label]=\"'tumAetUi.paginator.compactReport' | tumAetUiTranslate: { first: rangeBegin(), second: rangeEnd(), total: totalRecords() }\"\n                    >{{ totalRecords() }}</span\n                >\n            </span>\n        } @else {\n            <span></span>\n        }\n\n        <div class=\"tumaet:flex tumaet:shrink-0 tumaet:items-center tumaet:gap-0.5\">\n            @if (showRowsPerPage()) {\n                <label class=\"tumaet:me-2 tumaet:items-center tumaet:gap-1.5\" [class]=\"compactPageSize() ? 'tumaet:flex' : 'tumaet:hidden tumaet:@xl:flex'\">\n                    <span class=\"tumaet:hidden tumaet:@2xl:inline\">{{ 'tumAetUi.paginator.rowsPerPage' | tumAetUiTranslate }}</span>\n                    <span class=\"tumaet:relative tumaet:inline-flex tumaet:items-center\">\n                        <select\n                            [attr.aria-label]=\"'tumAetUi.paginator.rowsPerPage' | tumAetUiTranslate\"\n                            class=\"tumaet:box-border tumaet:h-7 tumaet:cursor-pointer tumaet:appearance-none tumaet:rounded-md tumaet:border tumaet:border-control-border tumaet:bg-control-background tumaet:ps-2 tumaet:pe-6 tumaet:text-xs tumaet:text-text tumaet:focus-visible:outline tumaet:focus-visible:outline-2 tumaet:focus-visible:outline-focus tumaet:focus-visible:outline-offset-2\"\n                            [ngModel]=\"pageSize()\"\n                            [disabled]=\"disabled()\"\n                            (ngModelChange)=\"onPageSizeChange($event)\"\n                        >\n                            @for (option of pageSizeOptions(); track option) {\n                                <option [ngValue]=\"option\">{{ option }}</option>\n                            }\n                        </select>\n                        <fa-icon [icon]=\"pageSizeIcon\" aria-hidden=\"true\" class=\"tumaet:pointer-events-none tumaet:absolute tumaet:end-2 tumaet:text-[10px]\" />\n                    </span>\n                </label>\n            }\n\n            <button\n                type=\"button\"\n                [class]=\"navButtonClasses\"\n                [disabled]=\"disabled() || isFirst()\"\n                (click)=\"goToFirst()\"\n                [attr.aria-label]=\"'tumAetUi.paginator.first' | tumAetUiTranslate\"\n            >\n                <fa-icon [icon]=\"firstPageIcon()\" />\n            </button>\n            <button\n                type=\"button\"\n                [class]=\"navButtonClasses\"\n                [disabled]=\"disabled() || isFirst()\"\n                (click)=\"goToPrevious()\"\n                [attr.aria-label]=\"'tumAetUi.paginator.previous' | tumAetUiTranslate\"\n            >\n                <fa-icon [icon]=\"previousPageIcon()\" />\n            </button>\n\n            <span class=\"tumaet:hidden tumaet:items-center tumaet:gap-0.5 tumaet:@xl:inline-flex\">\n                @for (p of visiblePages(); track p) {\n                    <button\n                        type=\"button\"\n                        [class]=\"p === clampedPage() ? selectedPageClasses : navButtonClasses\"\n                        [disabled]=\"disabled()\"\n                        (click)=\"goToPage(p)\"\n                        [attr.aria-current]=\"p === clampedPage() ? 'page' : null\"\n                    >\n                        {{ p + 1 }}\n                    </button>\n                }\n            </span>\n            <span class=\"tumaet:px-1.5 tumaet:tabular-nums tumaet:@xl:hidden\" data-testid=\"paginator-page-of\">{{ clampedPage() + 1 }} / {{ totalPages() }}</span>\n\n            <button\n                type=\"button\"\n                [class]=\"navButtonClasses\"\n                [disabled]=\"disabled() || isLast()\"\n                (click)=\"goToNext()\"\n                [attr.aria-label]=\"'tumAetUi.paginator.next' | tumAetUiTranslate\"\n            >\n                <fa-icon [icon]=\"nextPageIcon()\" />\n            </button>\n            <button\n                type=\"button\"\n                [class]=\"navButtonClasses\"\n                [disabled]=\"disabled() || isLast()\"\n                (click)=\"goToLast()\"\n                [attr.aria-label]=\"'tumAetUi.paginator.last' | tumAetUiTranslate\"\n            >\n                <fa-icon [icon]=\"lastPageIcon()\" />\n            </button>\n        </div>\n    </div>\n</nav>\n",
		dependencies: [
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
				kind: "ngmodule",
				type: FormsModule
			},
			{
				kind: "directive",
				type: i1.NgSelectOption,
				selector: "option",
				inputs: ["ngValue", "value"]
			},
			{
				kind: "directive",
				type: i1.ɵNgSelectMultipleOption,
				selector: "option",
				inputs: ["ngValue", "value"]
			},
			{
				kind: "directive",
				type: i1.SelectControlValueAccessor,
				selector: "select:not([multiple]):not([ngNoCva])[formControlName],select:not([multiple]):not([ngNoCva])[formControl],select:not([multiple]):not([ngNoCva])[ngModel]",
				inputs: ["compareWith"]
			},
			{
				kind: "directive",
				type: i1.NgControlStatus,
				selector: "[formControlName],[ngModel],[formControl]"
			},
			{
				kind: "directive",
				type: i1.NgModel,
				selector: "[ngModel]:not([formControlName]):not([formControl])",
				inputs: [
					"name",
					"disabled",
					"ngModel",
					"ngModelOptions"
				],
				outputs: ["ngModelChange"],
				exportAs: ["ngModel"]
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
	type: TumAetUiPaginatorComponent,
	decorators: [{
		type: Component,
		args: [{
			selector: "tumaet-ui-paginator",
			imports: [
				FaIconComponent,
				FormsModule,
				TumAetUiTranslatePipe
			],
			changeDetection: ChangeDetectionStrategy.OnPush,
			template: "<!--\n    One line, at most 40px high. The nav is a size container, so the layout follows the width of the table it sits under\n    (dialogs included) instead of the viewport: the page-size select and page links go first, then the range text.\n-->\n<nav [attr.aria-label]=\"ariaLabel() ?? ('tumAetUi.paginator.ariaLabel' | tumAetUiTranslate)\" class=\"tumaet:@container tumaet:w-full\">\n    <div\n        class=\"tumaet:flex tumaet:h-10 tumaet:items-center tumaet:border-t tumaet:border-border tumaet:justify-between tumaet:gap-2 tumaet:px-2 tumaet:text-xs tumaet:whitespace-nowrap tumaet:text-muted\"\n    >\n        @if (showCurrentPageReport()) {\n            <span class=\"tumaet:min-w-0 tumaet:truncate tumaet:tabular-nums\" aria-live=\"polite\" data-testid=\"paginator-report\">\n                <span class=\"tumaet:hidden tumaet:@md:inline\">\n                    {{ 'tumAetUi.paginator.compactReport' | tumAetUiTranslate: { first: rangeBegin(), second: rangeEnd(), total: totalRecords() } }}\n                </span>\n                <span\n                    class=\"tumaet:@md:hidden\"\n                    [attr.aria-label]=\"'tumAetUi.paginator.compactReport' | tumAetUiTranslate: { first: rangeBegin(), second: rangeEnd(), total: totalRecords() }\"\n                    >{{ totalRecords() }}</span\n                >\n            </span>\n        } @else {\n            <span></span>\n        }\n\n        <div class=\"tumaet:flex tumaet:shrink-0 tumaet:items-center tumaet:gap-0.5\">\n            @if (showRowsPerPage()) {\n                <label class=\"tumaet:me-2 tumaet:items-center tumaet:gap-1.5\" [class]=\"compactPageSize() ? 'tumaet:flex' : 'tumaet:hidden tumaet:@xl:flex'\">\n                    <span class=\"tumaet:hidden tumaet:@2xl:inline\">{{ 'tumAetUi.paginator.rowsPerPage' | tumAetUiTranslate }}</span>\n                    <span class=\"tumaet:relative tumaet:inline-flex tumaet:items-center\">\n                        <select\n                            [attr.aria-label]=\"'tumAetUi.paginator.rowsPerPage' | tumAetUiTranslate\"\n                            class=\"tumaet:box-border tumaet:h-7 tumaet:cursor-pointer tumaet:appearance-none tumaet:rounded-md tumaet:border tumaet:border-control-border tumaet:bg-control-background tumaet:ps-2 tumaet:pe-6 tumaet:text-xs tumaet:text-text tumaet:focus-visible:outline tumaet:focus-visible:outline-2 tumaet:focus-visible:outline-focus tumaet:focus-visible:outline-offset-2\"\n                            [ngModel]=\"pageSize()\"\n                            [disabled]=\"disabled()\"\n                            (ngModelChange)=\"onPageSizeChange($event)\"\n                        >\n                            @for (option of pageSizeOptions(); track option) {\n                                <option [ngValue]=\"option\">{{ option }}</option>\n                            }\n                        </select>\n                        <fa-icon [icon]=\"pageSizeIcon\" aria-hidden=\"true\" class=\"tumaet:pointer-events-none tumaet:absolute tumaet:end-2 tumaet:text-[10px]\" />\n                    </span>\n                </label>\n            }\n\n            <button\n                type=\"button\"\n                [class]=\"navButtonClasses\"\n                [disabled]=\"disabled() || isFirst()\"\n                (click)=\"goToFirst()\"\n                [attr.aria-label]=\"'tumAetUi.paginator.first' | tumAetUiTranslate\"\n            >\n                <fa-icon [icon]=\"firstPageIcon()\" />\n            </button>\n            <button\n                type=\"button\"\n                [class]=\"navButtonClasses\"\n                [disabled]=\"disabled() || isFirst()\"\n                (click)=\"goToPrevious()\"\n                [attr.aria-label]=\"'tumAetUi.paginator.previous' | tumAetUiTranslate\"\n            >\n                <fa-icon [icon]=\"previousPageIcon()\" />\n            </button>\n\n            <span class=\"tumaet:hidden tumaet:items-center tumaet:gap-0.5 tumaet:@xl:inline-flex\">\n                @for (p of visiblePages(); track p) {\n                    <button\n                        type=\"button\"\n                        [class]=\"p === clampedPage() ? selectedPageClasses : navButtonClasses\"\n                        [disabled]=\"disabled()\"\n                        (click)=\"goToPage(p)\"\n                        [attr.aria-current]=\"p === clampedPage() ? 'page' : null\"\n                    >\n                        {{ p + 1 }}\n                    </button>\n                }\n            </span>\n            <span class=\"tumaet:px-1.5 tumaet:tabular-nums tumaet:@xl:hidden\" data-testid=\"paginator-page-of\">{{ clampedPage() + 1 }} / {{ totalPages() }}</span>\n\n            <button\n                type=\"button\"\n                [class]=\"navButtonClasses\"\n                [disabled]=\"disabled() || isLast()\"\n                (click)=\"goToNext()\"\n                [attr.aria-label]=\"'tumAetUi.paginator.next' | tumAetUiTranslate\"\n            >\n                <fa-icon [icon]=\"nextPageIcon()\" />\n            </button>\n            <button\n                type=\"button\"\n                [class]=\"navButtonClasses\"\n                [disabled]=\"disabled() || isLast()\"\n                (click)=\"goToLast()\"\n                [attr.aria-label]=\"'tumAetUi.paginator.last' | tumAetUiTranslate\"\n            >\n                <fa-icon [icon]=\"lastPageIcon()\" />\n            </button>\n        </div>\n    </div>\n</nav>\n"
		}]
	}],
	ctorParameters: () => [],
	propDecorators: {
		ariaLabel: [{
			type: i0.Input,
			args: [{
				isSignal: true,
				alias: "ariaLabel",
				required: false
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
		page: [{
			type: i0.Input,
			args: [{
				isSignal: true,
				alias: "page",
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
		disabled: [{
			type: i0.Input,
			args: [{
				isSignal: true,
				alias: "disabled",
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
		compactPageSize: [{
			type: i0.Input,
			args: [{
				isSignal: true,
				alias: "compactPageSize",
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
		pageChange: [{
			type: i0.Output,
			args: ["pageChange"]
		}],
		pageSizeChange: [{
			type: i0.Output,
			args: ["pageSizeChange"]
		}]
	}
});
export { TumAetUiPaginatorComponent as t };

//# sourceMappingURL=tumaet-ui-paginator.component-If91hp2x.mjs.map