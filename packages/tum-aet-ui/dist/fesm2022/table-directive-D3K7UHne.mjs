import * as i0 from "@angular/core";
import { ChangeDetectionStrategy, Component, Directive, booleanAttribute, computed, inject, input, numberAttribute, output } from "@angular/core";
import { FaIconComponent } from "@fortawesome/angular-fontawesome";
import { faSort, faSortDown, faSortUp } from "@fortawesome/free-solid-svg-icons";
import { NgTemplateOutlet } from "@angular/common";
import * as i1 from "@angular/cdk/scrolling";
import { ScrollingModule } from "@angular/cdk/scrolling";
const SIZE_PADDING = {
	small: "tumaet:[&>thead_th]:px-2 tumaet:[&_tbody_td]:px-2 tumaet:[&_tbody_td]:py-1.5",
	normal: "tumaet:[&>thead_th]:px-4 tumaet:[&_tbody_td]:px-4 tumaet:[&_tbody_td]:py-3",
	large: "tumaet:[&>thead_th]:px-5 tumaet:[&_tbody_td]:px-5 tumaet:[&_tbody_td]:py-4"
};
const HEADER_CLASSES = "tumaet:[&>thead_th]:h-[30px] tumaet:[&>thead_th]:py-0 tumaet:[&>thead_th]:text-start tumaet:[&>thead_th]:font-semibold tumaet:[&>thead_th]:whitespace-nowrap tumaet:[&>thead_th]:sticky tumaet:[&>thead_th]:top-0 tumaet:[&>thead_th]:z-10 tumaet:[&>thead_th]:bg-table-header tumaet:[&>thead_th]:text-text tumaet:[&>thead_th]:border-b tumaet:[&>thead_th]:border-border";
const BODY_CLASSES = "tumaet:[&_tbody_td]:text-text tumaet:[&_tbody_td]:border-b tumaet:[&_tbody_td]:border-border tumaet:[&_tbody_th]:border-b tumaet:[&_tbody_th]:border-border tumaet:[&:has(>tfoot)>tbody:last-of-type>tr:last-child>td]:border-b-0 tumaet:[&:has(>tfoot)>tbody:last-of-type>tr:last-child>th]:border-b-0 tumaet:[&_tfoot_td]:border-t-2 tumaet:[&_tfoot_td]:border-border tumaet:[&_tfoot_th]:border-t-2 tumaet:[&_tfoot_th]:border-border";
const STRIPED_CLASSES = "tumaet:[&_tbody_tr:nth-child(odd)]:bg-table-striped-background";
const HOVER_CLASSES = "tumaet:[&_tbody_tr:hover]:bg-hover-background";
var TumAetUiTableDirective = class TumAetUiTableDirective {
	size = input("normal", ...ngDevMode ? [{ debugName: "size" }] : /* istanbul ignore next */ []);
	striped = input(false, {
		...ngDevMode ? { debugName: "striped" } : /* istanbul ignore next */ {},
		transform: booleanAttribute
	});
	rowHover = input(false, {
		...ngDevMode ? { debugName: "rowHover" } : /* istanbul ignore next */ {},
		transform: booleanAttribute
	});
	sortField = input(void 0, ...ngDevMode ? [{ debugName: "sortField" }] : /* istanbul ignore next */ []);
	sortOrder = input(1, {
		...ngDevMode ? { debugName: "sortOrder" } : /* istanbul ignore next */ {},
		transform: numberAttribute
	});
	defaultSortOrder = input(1, {
		...ngDevMode ? { debugName: "defaultSortOrder" } : /* istanbul ignore next */ {},
		transform: numberAttribute
	});
	sortChange = output();
	hostClasses = computed(() => {
		const parts = [
			"tumaet-ui-table tumaet:w-full tumaet:border-separate tumaet:border-spacing-0 tumaet:text-sm",
			SIZE_PADDING[this.size()],
			HEADER_CLASSES,
			BODY_CLASSES
		];
		if (this.striped()) parts.push(STRIPED_CLASSES);
		if (this.rowHover()) parts.push(HOVER_CLASSES);
		return parts.join(" ");
	}, ...ngDevMode ? [{ debugName: "hostClasses" }] : /* istanbul ignore next */ []);
	requestSort(field) {
		const order = this.sortField() === field ? this.sortOrder() * -1 : this.defaultSortOrder();
		this.sortChange.emit({
			field,
			order
		});
	}
	static ɵfac = i0.ɵɵngDeclareFactory({
		minVersion: "12.0.0",
		version: "22.3.2",
		ngImport: i0,
		type: TumAetUiTableDirective,
		deps: [],
		target: i0.ɵɵFactoryTarget.Directive
	});
	static ɵdir = i0.ɵɵngDeclareDirective({
		minVersion: "17.1.0",
		version: "22.3.2",
		type: TumAetUiTableDirective,
		isStandalone: true,
		selector: "table[tumAetUiTable]",
		inputs: {
			size: {
				classPropertyName: "size",
				publicName: "size",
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
			rowHover: {
				classPropertyName: "rowHover",
				publicName: "rowHover",
				isSignal: true,
				isRequired: false,
				transformFunction: null
			},
			sortField: {
				classPropertyName: "sortField",
				publicName: "sortField",
				isSignal: true,
				isRequired: false,
				transformFunction: null
			},
			sortOrder: {
				classPropertyName: "sortOrder",
				publicName: "sortOrder",
				isSignal: true,
				isRequired: false,
				transformFunction: null
			},
			defaultSortOrder: {
				classPropertyName: "defaultSortOrder",
				publicName: "defaultSortOrder",
				isSignal: true,
				isRequired: false,
				transformFunction: null
			}
		},
		outputs: { sortChange: "sortChange" },
		host: { properties: { "class": "hostClasses()" } },
		ngImport: i0
	});
};
i0.ɵɵngDeclareClassMetadata({
	minVersion: "12.0.0",
	version: "22.3.2",
	ngImport: i0,
	type: TumAetUiTableDirective,
	decorators: [{
		type: Directive,
		args: [{
			selector: "table[tumAetUiTable]",
			host: { "[class]": "hostClasses()" }
		}]
	}],
	propDecorators: {
		size: [{
			type: i0.Input,
			args: [{
				isSignal: true,
				alias: "size",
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
		rowHover: [{
			type: i0.Input,
			args: [{
				isSignal: true,
				alias: "rowHover",
				required: false
			}]
		}],
		sortField: [{
			type: i0.Input,
			args: [{
				isSignal: true,
				alias: "sortField",
				required: false
			}]
		}],
		sortOrder: [{
			type: i0.Input,
			args: [{
				isSignal: true,
				alias: "sortOrder",
				required: false
			}]
		}],
		defaultSortOrder: [{
			type: i0.Input,
			args: [{
				isSignal: true,
				alias: "defaultSortOrder",
				required: false
			}]
		}],
		sortChange: [{
			type: i0.Output,
			args: ["sortChange"]
		}]
	}
});
var TumAetUiTableSortableColumnComponent = class TumAetUiTableSortableColumnComponent {
	table = inject(TumAetUiTableDirective);
	field = input.required({
		...ngDevMode ? { debugName: "field" } : /* istanbul ignore next */ {},
		alias: "tumAetUiSortableColumn"
	});
	disabled = input(false, {
		...ngDevMode ? { debugName: "disabled" } : /* istanbul ignore next */ {},
		transform: booleanAttribute
	});
	direction = computed(() => {
		if (this.table.sortField() !== this.field()) return "none";
		const order = this.table.sortOrder();
		if (order === 0) return "none";
		return order < 0 ? "desc" : "asc";
	}, ...ngDevMode ? [{ debugName: "direction" }] : /* istanbul ignore next */ []);
	ariaSort = computed(() => {
		switch (this.direction()) {
			case "asc": return "ascending";
			case "desc": return "descending";
			default: return "none";
		}
	}, ...ngDevMode ? [{ debugName: "ariaSort" }] : /* istanbul ignore next */ []);
	sortIcon = computed(() => {
		switch (this.direction()) {
			case "asc": return faSortUp;
			case "desc": return faSortDown;
			default: return faSort;
		}
	}, ...ngDevMode ? [{ debugName: "sortIcon" }] : /* istanbul ignore next */ []);
	hostClasses = computed(() => this.disabled() ? "" : "tumaet:cursor-pointer tumaet:select-none tumaet:hover:bg-table-header-hover", ...ngDevMode ? [{ debugName: "hostClasses" }] : /* istanbul ignore next */ []);
	onActivate() {
		this.table.requestSort(this.field());
	}
	onHostClick(event) {
		if (!this.disabled() && !event.target?.closest("button")) this.onActivate();
	}
	static ɵfac = i0.ɵɵngDeclareFactory({
		minVersion: "12.0.0",
		version: "22.3.2",
		ngImport: i0,
		type: TumAetUiTableSortableColumnComponent,
		deps: [],
		target: i0.ɵɵFactoryTarget.Component
	});
	static ɵcmp = i0.ɵɵngDeclareComponent({
		minVersion: "17.1.0",
		version: "22.3.2",
		type: TumAetUiTableSortableColumnComponent,
		isStandalone: true,
		selector: "th[tumAetUiSortableColumn]",
		inputs: {
			field: {
				classPropertyName: "field",
				publicName: "tumAetUiSortableColumn",
				isSignal: true,
				isRequired: true,
				transformFunction: null
			},
			disabled: {
				classPropertyName: "disabled",
				publicName: "disabled",
				isSignal: true,
				isRequired: false,
				transformFunction: null
			}
		},
		host: {
			listeners: { "click": "onHostClick($event)" },
			properties: {
				"class": "hostClasses()",
				"attr.aria-sort": "ariaSort()"
			}
		},
		ngImport: i0,
		template: "<button type=\"button\" class=\"tumaet-ui-sort-button\" [disabled]=\"disabled()\" (click)=\"onActivate()\">\n    <ng-content />\n    <fa-icon [icon]=\"sortIcon()\" class=\"tumaet-ui-sort-icon tumaet:text-muted\" aria-hidden=\"true\" />\n</button>\n",
		styles: ["@layer tumaet-ui{:host{white-space:nowrap}.tumaet-ui-sort-button{display:flex;align-items:center;width:100%;padding:0;border:0;background:transparent;color:inherit;font:inherit;text-align:inherit;cursor:pointer}.tumaet-ui-sort-button:disabled{cursor:default}.tumaet-ui-sort-icon{display:inline-flex;align-items:center;justify-content:center;width:calc(var(--tumaet-ui-spacing) * 3.5);height:calc(var(--tumaet-ui-spacing) * 3.5);margin-inline-start:calc(var(--tumaet-ui-spacing) * 2);line-height:1;flex-shrink:0}}\n"],
		dependencies: [{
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
		}],
		changeDetection: i0.ChangeDetectionStrategy.OnPush
	});
};
i0.ɵɵngDeclareClassMetadata({
	minVersion: "12.0.0",
	version: "22.3.2",
	ngImport: i0,
	type: TumAetUiTableSortableColumnComponent,
	decorators: [{
		type: Component,
		args: [{
			selector: "th[tumAetUiSortableColumn]",
			imports: [FaIconComponent],
			host: {
				"[class]": "hostClasses()",
				"[attr.aria-sort]": "ariaSort()",
				"(click)": "onHostClick($event)"
			},
			changeDetection: ChangeDetectionStrategy.OnPush,
			template: "<button type=\"button\" class=\"tumaet-ui-sort-button\" [disabled]=\"disabled()\" (click)=\"onActivate()\">\n    <ng-content />\n    <fa-icon [icon]=\"sortIcon()\" class=\"tumaet-ui-sort-icon tumaet:text-muted\" aria-hidden=\"true\" />\n</button>\n",
			styles: ["@layer tumaet-ui{:host{white-space:nowrap}.tumaet-ui-sort-button{display:flex;align-items:center;width:100%;padding:0;border:0;background:transparent;color:inherit;font:inherit;text-align:inherit;cursor:pointer}.tumaet-ui-sort-button:disabled{cursor:default}.tumaet-ui-sort-icon{display:inline-flex;align-items:center;justify-content:center;width:calc(var(--tumaet-ui-spacing) * 3.5);height:calc(var(--tumaet-ui-spacing) * 3.5);margin-inline-start:calc(var(--tumaet-ui-spacing) * 2);line-height:1;flex-shrink:0}}\n"]
		}]
	}],
	propDecorators: {
		field: [{
			type: i0.Input,
			args: [{
				isSignal: true,
				alias: "tumAetUiSortableColumn",
				required: true
			}]
		}],
		disabled: [{
			type: i0.Input,
			args: [{
				isSignal: true,
				alias: "disabled",
				required: false
			}]
		}]
	}
});
const HEADER_PADDING = {
	small: "tumaet:px-2 tumaet:py-1.5",
	normal: "tumaet:px-4 tumaet:py-3",
	large: "tumaet:px-5 tumaet:py-4"
};
var TumAetUiTableVirtualScrollComponent = class TumAetUiTableVirtualScrollComponent {
	items = input.required(...ngDevMode ? [{ debugName: "items" }] : /* istanbul ignore next */ []);
	itemSize = input.required(...ngDevMode ? [{ debugName: "itemSize" }] : /* istanbul ignore next */ []);
	rowTemplate = input.required(...ngDevMode ? [{ debugName: "rowTemplate" }] : /* istanbul ignore next */ []);
	size = input("normal", ...ngDevMode ? [{ debugName: "size" }] : /* istanbul ignore next */ []);
	striped = input(false, {
		...ngDevMode ? { debugName: "striped" } : /* istanbul ignore next */ {},
		transform: booleanAttribute
	});
	rowHover = input(false, {
		...ngDevMode ? { debugName: "rowHover" } : /* istanbul ignore next */ {},
		transform: booleanAttribute
	});
	scrollHeight = input("flex", ...ngDevMode ? [{ debugName: "scrollHeight" }] : /* istanbul ignore next */ []);
	minWidth = input(void 0, ...ngDevMode ? [{ debugName: "minWidth" }] : /* istanbul ignore next */ []);
	trackBy = input(void 0, ...ngDevMode ? [{ debugName: "trackBy" }] : /* istanbul ignore next */ []);
	ariaDescribedBy = input(void 0, ...ngDevMode ? [{ debugName: "ariaDescribedBy" }] : /* istanbul ignore next */ []);
	isFlexHeight = computed(() => this.scrollHeight() === "flex", ...ngDevMode ? [{ debugName: "isFlexHeight" }] : /* istanbul ignore next */ []);
	viewportHeight = computed(() => this.isFlexHeight() ? void 0 : this.scrollHeight(), ...ngDevMode ? [{ debugName: "viewportHeight" }] : /* istanbul ignore next */ []);
	effectiveTrackBy = computed(() => this.trackBy() ?? ((_, item) => item), ...ngDevMode ? [{ debugName: "effectiveTrackBy" }] : /* istanbul ignore next */ []);
	headerClasses = computed(() => {
		return `tumaet-ui-vs-header tumaet:box-border tumaet:flex tumaet:text-sm tumaet:font-semibold tumaet:text-text tumaet:bg-table-header tumaet:border-b tumaet:border-border ${HEADER_PADDING[this.size()]}`;
	}, ...ngDevMode ? [{ debugName: "headerClasses" }] : /* istanbul ignore next */ []);
	rowClasses = computed(() => {
		return `tumaet-ui-vs-row tumaet:box-border tumaet:flex tumaet:items-center tumaet:text-sm tumaet:text-text tumaet:border-b tumaet:border-border${this.rowHover() ? " tumaet:hover:bg-hover-background" : ""} ${HEADER_PADDING[this.size()]}`;
	}, ...ngDevMode ? [{ debugName: "rowClasses" }] : /* istanbul ignore next */ []);
	stripeClass(index) {
		return this.striped() && index % 2 === 0 ? " tumaet:bg-table-striped-background" : "";
	}
	static ɵfac = i0.ɵɵngDeclareFactory({
		minVersion: "12.0.0",
		version: "22.3.2",
		ngImport: i0,
		type: TumAetUiTableVirtualScrollComponent,
		deps: [],
		target: i0.ɵɵFactoryTarget.Component
	});
	static ɵcmp = i0.ɵɵngDeclareComponent({
		minVersion: "17.1.0",
		version: "22.3.2",
		type: TumAetUiTableVirtualScrollComponent,
		isStandalone: true,
		selector: "tumaet-ui-table-virtual-scroll",
		inputs: {
			items: {
				classPropertyName: "items",
				publicName: "items",
				isSignal: true,
				isRequired: true,
				transformFunction: null
			},
			itemSize: {
				classPropertyName: "itemSize",
				publicName: "itemSize",
				isSignal: true,
				isRequired: true,
				transformFunction: null
			},
			rowTemplate: {
				classPropertyName: "rowTemplate",
				publicName: "rowTemplate",
				isSignal: true,
				isRequired: true,
				transformFunction: null
			},
			size: {
				classPropertyName: "size",
				publicName: "size",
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
			rowHover: {
				classPropertyName: "rowHover",
				publicName: "rowHover",
				isSignal: true,
				isRequired: false,
				transformFunction: null
			},
			scrollHeight: {
				classPropertyName: "scrollHeight",
				publicName: "scrollHeight",
				isSignal: true,
				isRequired: false,
				transformFunction: null
			},
			minWidth: {
				classPropertyName: "minWidth",
				publicName: "minWidth",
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
			ariaDescribedBy: {
				classPropertyName: "ariaDescribedBy",
				publicName: "ariaDescribedBy",
				isSignal: true,
				isRequired: false,
				transformFunction: null
			}
		},
		ngImport: i0,
		template: "<div\n    role=\"table\"\n    class=\"tumaet-ui-vs-table tumaet:flex tumaet:min-h-0 tumaet:flex-col\"\n    [style.flex]=\"isFlexHeight() ? '1 1 0%' : null\"\n    [style.min-width]=\"minWidth()\"\n    [attr.aria-describedby]=\"ariaDescribedBy()\"\n    [attr.aria-rowcount]=\"items().length + 1\"\n>\n    <div role=\"row\" aria-rowindex=\"1\" [class]=\"headerClasses()\">\n        <ng-content />\n    </div>\n\n    <cdk-virtual-scroll-viewport\n        [itemSize]=\"itemSize()\"\n        class=\"tumaet-ui-vs-viewport\"\n        [style.flex]=\"isFlexHeight() ? '1 1 0%' : null\"\n        [style.min-height]=\"isFlexHeight() ? 0 : null\"\n        [style.height]=\"viewportHeight()\"\n        role=\"rowgroup\"\n        tabindex=\"0\"\n    >\n        <div\n            *cdkVirtualFor=\"let item of items(); let i = index; trackBy: effectiveTrackBy()\"\n            role=\"row\"\n            [attr.aria-rowindex]=\"i + 2\"\n            [class]=\"rowClasses() + stripeClass(i)\"\n            [style.height.px]=\"itemSize()\"\n        >\n            <ng-container [ngTemplateOutlet]=\"rowTemplate()\" [ngTemplateOutletContext]=\"{ $implicit: item, index: i }\" />\n        </div>\n    </cdk-virtual-scroll-viewport>\n</div>\n",
		styles: ["@layer tumaet-ui{:host{display:flex;flex-direction:column;width:100%;max-width:100%;height:100%;min-height:0;min-width:0;overflow-x:auto}.tumaet-ui-vs-viewport{width:100%}}\n"],
		dependencies: [
			{
				kind: "ngmodule",
				type: ScrollingModule
			},
			{
				kind: "directive",
				type: i1.CdkFixedSizeVirtualScroll,
				selector: "cdk-virtual-scroll-viewport[itemSize]",
				inputs: [
					"itemSize",
					"minBufferPx",
					"maxBufferPx"
				]
			},
			{
				kind: "directive",
				type: i1.CdkVirtualForOf,
				selector: "[cdkVirtualFor][cdkVirtualForOf]",
				inputs: [
					"cdkVirtualForOf",
					"cdkVirtualForTrackBy",
					"cdkVirtualForTemplate",
					"cdkVirtualForTemplateCacheSize"
				]
			},
			{
				kind: "component",
				type: i1.CdkVirtualScrollViewport,
				selector: "cdk-virtual-scroll-viewport",
				inputs: ["orientation", "appendOnly"],
				outputs: ["scrolledIndexChange"]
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
			}
		],
		changeDetection: i0.ChangeDetectionStrategy.OnPush
	});
};
i0.ɵɵngDeclareClassMetadata({
	minVersion: "12.0.0",
	version: "22.3.2",
	ngImport: i0,
	type: TumAetUiTableVirtualScrollComponent,
	decorators: [{
		type: Component,
		args: [{
			selector: "tumaet-ui-table-virtual-scroll",
			imports: [ScrollingModule, NgTemplateOutlet],
			changeDetection: ChangeDetectionStrategy.OnPush,
			template: "<div\n    role=\"table\"\n    class=\"tumaet-ui-vs-table tumaet:flex tumaet:min-h-0 tumaet:flex-col\"\n    [style.flex]=\"isFlexHeight() ? '1 1 0%' : null\"\n    [style.min-width]=\"minWidth()\"\n    [attr.aria-describedby]=\"ariaDescribedBy()\"\n    [attr.aria-rowcount]=\"items().length + 1\"\n>\n    <div role=\"row\" aria-rowindex=\"1\" [class]=\"headerClasses()\">\n        <ng-content />\n    </div>\n\n    <cdk-virtual-scroll-viewport\n        [itemSize]=\"itemSize()\"\n        class=\"tumaet-ui-vs-viewport\"\n        [style.flex]=\"isFlexHeight() ? '1 1 0%' : null\"\n        [style.min-height]=\"isFlexHeight() ? 0 : null\"\n        [style.height]=\"viewportHeight()\"\n        role=\"rowgroup\"\n        tabindex=\"0\"\n    >\n        <div\n            *cdkVirtualFor=\"let item of items(); let i = index; trackBy: effectiveTrackBy()\"\n            role=\"row\"\n            [attr.aria-rowindex]=\"i + 2\"\n            [class]=\"rowClasses() + stripeClass(i)\"\n            [style.height.px]=\"itemSize()\"\n        >\n            <ng-container [ngTemplateOutlet]=\"rowTemplate()\" [ngTemplateOutletContext]=\"{ $implicit: item, index: i }\" />\n        </div>\n    </cdk-virtual-scroll-viewport>\n</div>\n",
			styles: ["@layer tumaet-ui{:host{display:flex;flex-direction:column;width:100%;max-width:100%;height:100%;min-height:0;min-width:0;overflow-x:auto}.tumaet-ui-vs-viewport{width:100%}}\n"]
		}]
	}],
	propDecorators: {
		items: [{
			type: i0.Input,
			args: [{
				isSignal: true,
				alias: "items",
				required: true
			}]
		}],
		itemSize: [{
			type: i0.Input,
			args: [{
				isSignal: true,
				alias: "itemSize",
				required: true
			}]
		}],
		rowTemplate: [{
			type: i0.Input,
			args: [{
				isSignal: true,
				alias: "rowTemplate",
				required: true
			}]
		}],
		size: [{
			type: i0.Input,
			args: [{
				isSignal: true,
				alias: "size",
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
		rowHover: [{
			type: i0.Input,
			args: [{
				isSignal: true,
				alias: "rowHover",
				required: false
			}]
		}],
		scrollHeight: [{
			type: i0.Input,
			args: [{
				isSignal: true,
				alias: "scrollHeight",
				required: false
			}]
		}],
		minWidth: [{
			type: i0.Input,
			args: [{
				isSignal: true,
				alias: "minWidth",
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
		ariaDescribedBy: [{
			type: i0.Input,
			args: [{
				isSignal: true,
				alias: "ariaDescribedBy",
				required: false
			}]
		}]
	}
});
export { TumAetUiTableSortableColumnComponent as n, TumAetUiTableDirective as r, TumAetUiTableVirtualScrollComponent as t };

//# sourceMappingURL=table-directive-D3K7UHne.mjs.map