import { t as TUM_AET_UI_TRANSLATOR } from "./tumaet-ui-translations-CLGnB06W.mjs";
import * as i0 from "@angular/core";
import { ChangeDetectionStrategy, Component, booleanAttribute, computed, inject, input, model } from "@angular/core";
import { FaIconComponent } from "@fortawesome/angular-fontawesome";
import { faChevronDown, faChevronUp } from "@fortawesome/free-solid-svg-icons";
let nextPanelId = 0;
var TumAetUiPanelComponent = class TumAetUiPanelComponent {
	translator = inject(TUM_AET_UI_TRANSLATOR);
	header = input("", ...ngDevMode ? [{ debugName: "header" }] : /* istanbul ignore next */ []);
	toggleable = input(false, {
		...ngDevMode ? { debugName: "toggleable" } : /* istanbul ignore next */ {},
		transform: booleanAttribute
	});
	toggleAriaLabel = input(...ngDevMode ? [void 0, { debugName: "toggleAriaLabel" }] : /* istanbul ignore next */ []);
	collapsed = model(false, ...ngDevMode ? [{ debugName: "collapsed" }] : /* istanbul ignore next */ []);
	headerId = `tumaet-ui-panel-header-${nextPanelId}`;
	contentId = `tumaet-ui-panel-content-${nextPanelId++}`;
	faChevronDown = faChevronDown;
	faChevronUp = faChevronUp;
	isCollapsed = computed(() => this.toggleable() && this.collapsed(), ...ngDevMode ? [{ debugName: "isCollapsed" }] : /* istanbul ignore next */ []);
	toggleLabelledBy = computed(() => !this.toggleAriaLabel()?.trim() && this.header().trim() ? this.headerId : null, ...ngDevMode ? [{ debugName: "toggleLabelledBy" }] : /* istanbul ignore next */ []);
	toggleLabel = computed(() => {
		const customLabel = this.toggleAriaLabel()?.trim();
		if (customLabel) return customLabel;
		if (this.header().trim()) return null;
		return this.translator.translate(this.collapsed() ? "tumAetUi.panel.expand" : "tumAetUi.panel.collapse");
	}, ...ngDevMode ? [{ debugName: "toggleLabel" }] : /* istanbul ignore next */ []);
	toggle() {
		if (this.toggleable()) this.collapsed.update((collapsed) => !collapsed);
	}
	static ɵfac = i0.ɵɵngDeclareFactory({
		minVersion: "12.0.0",
		version: "22.3.2",
		ngImport: i0,
		type: TumAetUiPanelComponent,
		deps: [],
		target: i0.ɵɵFactoryTarget.Component
	});
	static ɵcmp = i0.ɵɵngDeclareComponent({
		minVersion: "17.0.0",
		version: "22.3.2",
		type: TumAetUiPanelComponent,
		isStandalone: true,
		selector: "tumaet-ui-panel",
		inputs: {
			header: {
				classPropertyName: "header",
				publicName: "header",
				isSignal: true,
				isRequired: false,
				transformFunction: null
			},
			toggleable: {
				classPropertyName: "toggleable",
				publicName: "toggleable",
				isSignal: true,
				isRequired: false,
				transformFunction: null
			},
			toggleAriaLabel: {
				classPropertyName: "toggleAriaLabel",
				publicName: "toggleAriaLabel",
				isSignal: true,
				isRequired: false,
				transformFunction: null
			},
			collapsed: {
				classPropertyName: "collapsed",
				publicName: "collapsed",
				isSignal: true,
				isRequired: false,
				transformFunction: null
			}
		},
		outputs: { collapsed: "collapsedChange" },
		host: {
			properties: { "attr.data-collapsed": "toggleable() && collapsed()" },
			classAttribute: "tumaet-ui-panel tumaet:border tumaet:border-border tumaet:rounded-md tumaet:bg-content-background tumaet:text-text"
		},
		ngImport: i0,
		template: "<div class=\"tumaet-ui-panel-header\" [class.tumaet-ui-panel-header-toggleable]=\"toggleable()\">\n    <span [id]=\"headerId\" class=\"tumaet-ui-panel-title\">{{ header() }}<ng-content select=\"[tumAetUiPanelHeader]\" /></span>\n    @if (toggleable()) {\n        <button\n            type=\"button\"\n            class=\"tumaet-ui-panel-toggler\"\n            [attr.aria-expanded]=\"!collapsed()\"\n            [attr.aria-controls]=\"contentId\"\n            [attr.aria-label]=\"toggleLabel()\"\n            [attr.aria-labelledby]=\"toggleLabelledBy()\"\n            (click)=\"toggle()\"\n        >\n            <fa-icon [icon]=\"collapsed() ? faChevronDown : faChevronUp\" />\n        </button>\n    }\n</div>\n<div\n    [id]=\"contentId\"\n    class=\"tumaet-ui-panel-content-container\"\n    [attr.role]=\"toggleable() && header().trim() ? 'region' : null\"\n    [attr.aria-labelledby]=\"toggleable() && header().trim() ? headerId : null\"\n    [attr.aria-hidden]=\"isCollapsed() ? 'true' : null\"\n    [attr.inert]=\"isCollapsed() ? '' : null\"\n>\n    <div class=\"tumaet-ui-panel-content-wrapper\">\n        <div class=\"tumaet-ui-panel-content\">\n            <ng-content />\n        </div>\n        <ng-content select=\"[tumAetUiPanelFooter]\" />\n    </div>\n</div>\n",
		styles: ["@layer tumaet-ui{:host{display:block}.tumaet-ui-panel-header{display:flex;justify-content:space-between;align-items:center;padding:calc(var(--tumaet-ui-spacing) * 4.5)}.tumaet-ui-panel-header-toggleable{padding:calc(var(--tumaet-ui-spacing) * 1.5) calc(var(--tumaet-ui-spacing) * 4.5)}.tumaet-ui-panel-title{line-height:1;font-weight:600;flex:1;min-width:0}.tumaet-ui-panel-toggler{display:inline-flex;align-items:center;justify-content:center;width:calc(var(--tumaet-ui-spacing) * 8);height:calc(var(--tumaet-ui-spacing) * 8);padding:0;border:0;border-radius:50%;background:transparent;color:inherit;cursor:pointer;transition:background-color .15s ease-in-out}.tumaet-ui-panel-toggler:hover{background-color:color-mix(in srgb,currentcolor 8%,transparent)}.tumaet-ui-panel-toggler:focus-visible{outline:2px solid var(--tumaet-ui-focus-color);outline-offset:1px}.tumaet-ui-panel-content-container{display:grid;grid-template-rows:1fr;transition:grid-template-rows .2s ease-in-out}:host([data-collapsed=\"true\"]) .tumaet-ui-panel-content-container{grid-template-rows:0fr}.tumaet-ui-panel-content-wrapper{min-height:0;overflow:hidden}.tumaet-ui-panel-content{padding:0 calc(var(--tumaet-ui-spacing) * 4.5) calc(var(--tumaet-ui-spacing) * 4.5)}@media(prefers-reduced-motion:reduce){.tumaet-ui-panel-content-container{transition:none}}}\n"],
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
	type: TumAetUiPanelComponent,
	decorators: [{
		type: Component,
		args: [{
			selector: "tumaet-ui-panel",
			imports: [FaIconComponent],
			host: {
				class: "tumaet-ui-panel tumaet:border tumaet:border-border tumaet:rounded-md tumaet:bg-content-background tumaet:text-text",
				"[attr.data-collapsed]": "toggleable() && collapsed()"
			},
			changeDetection: ChangeDetectionStrategy.OnPush,
			template: "<div class=\"tumaet-ui-panel-header\" [class.tumaet-ui-panel-header-toggleable]=\"toggleable()\">\n    <span [id]=\"headerId\" class=\"tumaet-ui-panel-title\">{{ header() }}<ng-content select=\"[tumAetUiPanelHeader]\" /></span>\n    @if (toggleable()) {\n        <button\n            type=\"button\"\n            class=\"tumaet-ui-panel-toggler\"\n            [attr.aria-expanded]=\"!collapsed()\"\n            [attr.aria-controls]=\"contentId\"\n            [attr.aria-label]=\"toggleLabel()\"\n            [attr.aria-labelledby]=\"toggleLabelledBy()\"\n            (click)=\"toggle()\"\n        >\n            <fa-icon [icon]=\"collapsed() ? faChevronDown : faChevronUp\" />\n        </button>\n    }\n</div>\n<div\n    [id]=\"contentId\"\n    class=\"tumaet-ui-panel-content-container\"\n    [attr.role]=\"toggleable() && header().trim() ? 'region' : null\"\n    [attr.aria-labelledby]=\"toggleable() && header().trim() ? headerId : null\"\n    [attr.aria-hidden]=\"isCollapsed() ? 'true' : null\"\n    [attr.inert]=\"isCollapsed() ? '' : null\"\n>\n    <div class=\"tumaet-ui-panel-content-wrapper\">\n        <div class=\"tumaet-ui-panel-content\">\n            <ng-content />\n        </div>\n        <ng-content select=\"[tumAetUiPanelFooter]\" />\n    </div>\n</div>\n",
			styles: ["@layer tumaet-ui{:host{display:block}.tumaet-ui-panel-header{display:flex;justify-content:space-between;align-items:center;padding:calc(var(--tumaet-ui-spacing) * 4.5)}.tumaet-ui-panel-header-toggleable{padding:calc(var(--tumaet-ui-spacing) * 1.5) calc(var(--tumaet-ui-spacing) * 4.5)}.tumaet-ui-panel-title{line-height:1;font-weight:600;flex:1;min-width:0}.tumaet-ui-panel-toggler{display:inline-flex;align-items:center;justify-content:center;width:calc(var(--tumaet-ui-spacing) * 8);height:calc(var(--tumaet-ui-spacing) * 8);padding:0;border:0;border-radius:50%;background:transparent;color:inherit;cursor:pointer;transition:background-color .15s ease-in-out}.tumaet-ui-panel-toggler:hover{background-color:color-mix(in srgb,currentcolor 8%,transparent)}.tumaet-ui-panel-toggler:focus-visible{outline:2px solid var(--tumaet-ui-focus-color);outline-offset:1px}.tumaet-ui-panel-content-container{display:grid;grid-template-rows:1fr;transition:grid-template-rows .2s ease-in-out}:host([data-collapsed=\"true\"]) .tumaet-ui-panel-content-container{grid-template-rows:0fr}.tumaet-ui-panel-content-wrapper{min-height:0;overflow:hidden}.tumaet-ui-panel-content{padding:0 calc(var(--tumaet-ui-spacing) * 4.5) calc(var(--tumaet-ui-spacing) * 4.5)}@media(prefers-reduced-motion:reduce){.tumaet-ui-panel-content-container{transition:none}}}\n"]
		}]
	}],
	propDecorators: {
		header: [{
			type: i0.Input,
			args: [{
				isSignal: true,
				alias: "header",
				required: false
			}]
		}],
		toggleable: [{
			type: i0.Input,
			args: [{
				isSignal: true,
				alias: "toggleable",
				required: false
			}]
		}],
		toggleAriaLabel: [{
			type: i0.Input,
			args: [{
				isSignal: true,
				alias: "toggleAriaLabel",
				required: false
			}]
		}],
		collapsed: [{
			type: i0.Input,
			args: [{
				isSignal: true,
				alias: "collapsed",
				required: false
			}]
		}, {
			type: i0.Output,
			args: ["collapsedChange"]
		}]
	}
});
export { TumAetUiPanelComponent as t };

//# sourceMappingURL=panel-eaG60QEL.mjs.map