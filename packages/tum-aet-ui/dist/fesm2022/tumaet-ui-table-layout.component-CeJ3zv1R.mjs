import { t as TumAetUiEmptyStateComponent } from "./tumaet-ui-empty-state.component-a91e2Iuc.mjs";
import { t as TumAetUiTranslatePipe } from "./tumaet-ui-translate.pipe-CijVwMvA.mjs";
import { t as TumAetUiProgressSpinnerComponent } from "./tumaet-ui-progress-spinner.component-BQCQYM6u.mjs";
import * as i0 from "@angular/core";
import { ChangeDetectionStrategy, Component, DestroyRef, ElementRef, afterNextRender, booleanAttribute, computed, inject, input, signal } from "@angular/core";
const MIN_HEIGHT_PX = 320;
const BOTTOM_GAP_PX = 12;
const OFFSET_PROPERTY = "--table-layout-offset";
function scrollParent(element) {
	for (let parent = element.parentElement; parent; parent = parent.parentElement) {
		const overflowY = getComputedStyle(parent).overflowY;
		if (overflowY === "auto" || overflowY === "scroll") return parent;
	}
}
var TumAetUiTableLayoutComponent = class TumAetUiTableLayoutComponent {
	host = inject(ElementRef).nativeElement;
	destroyRef = inject(DestroyRef);
	loading = input(false, {
		...ngDevMode ? { debugName: "loading" } : /* istanbul ignore next */ {},
		transform: booleanAttribute
	});
	fill = input(false, {
		...ngDevMode ? { debugName: "fill" } : /* istanbul ignore next */ {},
		transform: booleanAttribute
	});
	empty = input(false, {
		...ngDevMode ? { debugName: "empty" } : /* istanbul ignore next */ {},
		transform: booleanAttribute
	});
	emptyTitle = input("tumAetUi.table.empty", ...ngDevMode ? [{ debugName: "emptyTitle" }] : /* istanbul ignore next */ []);
	emptyDescription = input(void 0, ...ngDevMode ? [{ debugName: "emptyDescription" }] : /* istanbul ignore next */ []);
	measuredHeight = signal(void 0, ...ngDevMode ? [{ debugName: "measuredHeight" }] : /* istanbul ignore next */ []);
	maxHeight = computed(() => {
		const measured = this.measuredHeight();
		return measured === void 0 || this.fill() ? null : `${Math.max(MIN_HEIGHT_PX, measured)}px`;
	}, ...ngDevMode ? [{ debugName: "maxHeight" }] : /* istanbul ignore next */ []);
	constructor() {
		afterNextRender(() => this.observeAvailableHeight());
	}
	hasExplicitOffset() {
		return getComputedStyle(this.host).getPropertyValue(OFFSET_PROPERTY).trim() !== "";
	}
	observeAvailableHeight() {
		if (typeof ResizeObserver === "undefined") return;
		const container = scrollParent(this.host);
		const measure = () => this.measuredHeight.set(this.hasExplicitOffset() ? void 0 : this.availableHeight(container));
		const observer = new ResizeObserver(measure);
		observer.observe(container ?? document.documentElement);
		if (this.host.parentElement) observer.observe(this.host.parentElement);
		this.destroyRef.onDestroy(() => observer.disconnect());
		measure();
	}
	availableHeight(container) {
		const top = this.host.getBoundingClientRect().top;
		if (container) return Math.floor(container.clientHeight - (top - container.getBoundingClientRect().top + container.scrollTop) - BOTTOM_GAP_PX);
		return Math.floor(window.innerHeight - (top + window.scrollY) - BOTTOM_GAP_PX);
	}
	static ɵfac = i0.ɵɵngDeclareFactory({
		minVersion: "12.0.0",
		version: "22.3.2",
		ngImport: i0,
		type: TumAetUiTableLayoutComponent,
		deps: [],
		target: i0.ɵɵFactoryTarget.Component
	});
	static ɵcmp = i0.ɵɵngDeclareComponent({
		minVersion: "17.0.0",
		version: "22.3.2",
		type: TumAetUiTableLayoutComponent,
		isStandalone: true,
		selector: "tumaet-ui-table-layout",
		inputs: {
			loading: {
				classPropertyName: "loading",
				publicName: "loading",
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
			empty: {
				classPropertyName: "empty",
				publicName: "empty",
				isSignal: true,
				isRequired: false,
				transformFunction: null
			},
			emptyTitle: {
				classPropertyName: "emptyTitle",
				publicName: "emptyTitle",
				isSignal: true,
				isRequired: false,
				transformFunction: null
			},
			emptyDescription: {
				classPropertyName: "emptyDescription",
				publicName: "emptyDescription",
				isSignal: true,
				isRequired: false,
				transformFunction: null
			}
		},
		host: { properties: {
			"class.tumaet-ui-table-layout-fill": "fill()",
			"attr.aria-busy": "loading() ? 'true' : null",
			"style.max-height": "maxHeight()"
		} },
		ngImport: i0,
		template: "<div class=\"tumaet-ui-table-layout-toolbar\" data-testid=\"table-toolbar\">\n    <ng-content select=\"[tumAetUiTableToolbar]\" />\n</div>\n<div class=\"tumaet-ui-table-layout-body\" data-testid=\"table-scroll-body\">\n    <ng-content />\n    @if (empty()) {\n        <div class=\"tumaet-ui-table-layout-empty\" data-testid=\"table-empty\">\n            @let description = emptyDescription();\n            <tumaet-ui-empty-state variant=\"plain\" [title]=\"emptyTitle() | tumAetUiTranslate\" [description]=\"description ? (description | tumAetUiTranslate) : undefined\">\n                <div tumAetUiEmptyStateActions>\n                    <ng-content select=\"[tumAetUiTableEmptyActions]\" />\n                </div>\n            </tumaet-ui-empty-state>\n        </div>\n    }\n    @if (loading()) {\n        <div class=\"tumaet-ui-table-layout-loading\" aria-hidden=\"true\">\n            <tumaet-ui-progress-spinner />\n        </div>\n    }\n</div>\n<ng-content select=\"[tumAetUiTableFooter]\" />\n",
		styles: ["@layer tumaet-ui{:host{display:flex;flex-direction:column;min-height:0;max-height:max(14rem,100dvh - var(--table-layout-offset, 12rem));overflow:hidden;background-color:var(--tumaet-ui-content-background)}:host(.tumaet-ui-table-layout-fill){flex:1 1 0%;height:100%;max-height:none}.tumaet-ui-table-layout-toolbar{display:flex;flex:none;align-items:center;gap:.5rem;height:2.5rem;margin-bottom:.5rem;padding:0 .125rem;white-space:nowrap;overflow-x:auto;overflow-y:hidden;scrollbar-width:none}.tumaet-ui-table-layout-toolbar:not(:has(>:not([hidden]))){display:none}.tumaet-ui-table-layout-body{position:relative;flex:1 1 auto;min-height:7rem;overflow:auto}.tumaet-ui-table-layout-empty{position:sticky;left:0;display:flex;box-sizing:border-box;width:100%;justify-content:center;padding:1.5rem 1rem}.tumaet-ui-table-layout-loading{position:absolute;inset:0;z-index:20;display:flex;align-items:center;justify-content:center;background-color:color-mix(in srgb,var(--tumaet-ui-content-background) 60%,transparent)}}\n"],
		dependencies: [
			{
				kind: "component",
				type: TumAetUiEmptyStateComponent,
				selector: "tumaet-ui-empty-state",
				inputs: [
					"icon",
					"variant",
					"title",
					"description"
				]
			},
			{
				kind: "component",
				type: TumAetUiProgressSpinnerComponent,
				selector: "tumaet-ui-progress-spinner",
				inputs: ["ariaLabel"]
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
	type: TumAetUiTableLayoutComponent,
	decorators: [{
		type: Component,
		args: [{
			selector: "tumaet-ui-table-layout",
			imports: [
				TumAetUiEmptyStateComponent,
				TumAetUiProgressSpinnerComponent,
				TumAetUiTranslatePipe
			],
			host: {
				"[class.tumaet-ui-table-layout-fill]": "fill()",
				"[attr.aria-busy]": "loading() ? 'true' : null",
				"[style.max-height]": "maxHeight()"
			},
			changeDetection: ChangeDetectionStrategy.OnPush,
			template: "<div class=\"tumaet-ui-table-layout-toolbar\" data-testid=\"table-toolbar\">\n    <ng-content select=\"[tumAetUiTableToolbar]\" />\n</div>\n<div class=\"tumaet-ui-table-layout-body\" data-testid=\"table-scroll-body\">\n    <ng-content />\n    @if (empty()) {\n        <div class=\"tumaet-ui-table-layout-empty\" data-testid=\"table-empty\">\n            @let description = emptyDescription();\n            <tumaet-ui-empty-state variant=\"plain\" [title]=\"emptyTitle() | tumAetUiTranslate\" [description]=\"description ? (description | tumAetUiTranslate) : undefined\">\n                <div tumAetUiEmptyStateActions>\n                    <ng-content select=\"[tumAetUiTableEmptyActions]\" />\n                </div>\n            </tumaet-ui-empty-state>\n        </div>\n    }\n    @if (loading()) {\n        <div class=\"tumaet-ui-table-layout-loading\" aria-hidden=\"true\">\n            <tumaet-ui-progress-spinner />\n        </div>\n    }\n</div>\n<ng-content select=\"[tumAetUiTableFooter]\" />\n",
			styles: ["@layer tumaet-ui{:host{display:flex;flex-direction:column;min-height:0;max-height:max(14rem,100dvh - var(--table-layout-offset, 12rem));overflow:hidden;background-color:var(--tumaet-ui-content-background)}:host(.tumaet-ui-table-layout-fill){flex:1 1 0%;height:100%;max-height:none}.tumaet-ui-table-layout-toolbar{display:flex;flex:none;align-items:center;gap:.5rem;height:2.5rem;margin-bottom:.5rem;padding:0 .125rem;white-space:nowrap;overflow-x:auto;overflow-y:hidden;scrollbar-width:none}.tumaet-ui-table-layout-toolbar:not(:has(>:not([hidden]))){display:none}.tumaet-ui-table-layout-body{position:relative;flex:1 1 auto;min-height:7rem;overflow:auto}.tumaet-ui-table-layout-empty{position:sticky;left:0;display:flex;box-sizing:border-box;width:100%;justify-content:center;padding:1.5rem 1rem}.tumaet-ui-table-layout-loading{position:absolute;inset:0;z-index:20;display:flex;align-items:center;justify-content:center;background-color:color-mix(in srgb,var(--tumaet-ui-content-background) 60%,transparent)}}\n"]
		}]
	}],
	ctorParameters: () => [],
	propDecorators: {
		loading: [{
			type: i0.Input,
			args: [{
				isSignal: true,
				alias: "loading",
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
		empty: [{
			type: i0.Input,
			args: [{
				isSignal: true,
				alias: "empty",
				required: false
			}]
		}],
		emptyTitle: [{
			type: i0.Input,
			args: [{
				isSignal: true,
				alias: "emptyTitle",
				required: false
			}]
		}],
		emptyDescription: [{
			type: i0.Input,
			args: [{
				isSignal: true,
				alias: "emptyDescription",
				required: false
			}]
		}]
	}
});
export { TumAetUiTableLayoutComponent as t };

//# sourceMappingURL=tumaet-ui-table-layout.component-CeJ3zv1R.mjs.map