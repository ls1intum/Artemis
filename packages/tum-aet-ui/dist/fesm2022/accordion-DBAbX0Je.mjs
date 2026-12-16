import * as i0 from "@angular/core";
import { ChangeDetectionStrategy, Component, DestroyRef, booleanAttribute, effect, inject, input, model, numberAttribute, untracked } from "@angular/core";
import { AccordionGroup, AccordionPanel, AccordionTrigger } from "@angular/aria/accordion";
import { FaIconComponent } from "@fortawesome/angular-fontawesome";
import { faChevronDown } from "@fortawesome/free-solid-svg-icons";
var TumAetUiAccordionComponent = class TumAetUiAccordionComponent {
	multiExpandable = input(false, {
		...ngDevMode ? { debugName: "multiExpandable" } : /* istanbul ignore next */ {},
		transform: booleanAttribute
	});
	panels = /* @__PURE__ */ new Set();
	constructor() {
		effect(() => {
			if (!this.multiExpandable()) untracked(() => {
				const firstOpen = [...this.panels].find((panel) => panel.expanded());
				if (firstOpen) this.panelOpened(firstOpen);
			});
		});
	}
	register(panel) {
		this.panels.add(panel);
		return () => this.panels.delete(panel);
	}
	panelOpened(opened) {
		if (this.multiExpandable()) return;
		for (const panel of this.panels) if (panel !== opened) panel.expanded.set(false);
	}
	static ɵfac = i0.ɵɵngDeclareFactory({
		minVersion: "12.0.0",
		version: "22.3.2",
		ngImport: i0,
		type: TumAetUiAccordionComponent,
		deps: [],
		target: i0.ɵɵFactoryTarget.Component
	});
	static ɵcmp = i0.ɵɵngDeclareComponent({
		minVersion: "17.1.0",
		version: "22.3.2",
		type: TumAetUiAccordionComponent,
		isStandalone: true,
		selector: "tumaet-ui-accordion",
		inputs: { multiExpandable: {
			classPropertyName: "multiExpandable",
			publicName: "multiExpandable",
			isSignal: true,
			isRequired: false,
			transformFunction: null
		} },
		host: {
			attributes: { "ngAccordionGroup": "" },
			classAttribute: "tumaet-ui-accordion tumaet:flex tumaet:flex-col tumaet:gap-2"
		},
		hostDirectives: [{
			directive: AccordionGroup,
			inputs: [
				"disabled",
				"disabled",
				"wrap",
				"wrap"
			]
		}],
		ngImport: i0,
		template: "<ng-content />",
		isInline: true,
		changeDetection: i0.ChangeDetectionStrategy.OnPush
	});
};
i0.ɵɵngDeclareClassMetadata({
	minVersion: "12.0.0",
	version: "22.3.2",
	ngImport: i0,
	type: TumAetUiAccordionComponent,
	decorators: [{
		type: Component,
		args: [{
			selector: "tumaet-ui-accordion",
			template: "<ng-content />",
			hostDirectives: [{
				directive: AccordionGroup,
				inputs: ["disabled", "wrap"]
			}],
			host: {
				ngAccordionGroup: "",
				class: "tumaet-ui-accordion tumaet:flex tumaet:flex-col tumaet:gap-2"
			},
			changeDetection: ChangeDetectionStrategy.OnPush
		}]
	}],
	ctorParameters: () => [],
	propDecorators: { multiExpandable: [{
		type: i0.Input,
		args: [{
			isSignal: true,
			alias: "multiExpandable",
			required: false
		}]
	}] }
});
var TumAetUiAccordionPanelComponent = class TumAetUiAccordionPanelComponent {
	accordion = inject(TumAetUiAccordionComponent, { optional: true });
	header = input("", ...ngDevMode ? [{ debugName: "header" }] : /* istanbul ignore next */ []);
	expanded = model(false, ...ngDevMode ? [{ debugName: "expanded" }] : /* istanbul ignore next */ []);
	disabled = input(false, {
		...ngDevMode ? { debugName: "disabled" } : /* istanbul ignore next */ {},
		transform: booleanAttribute
	});
	headingLevel = input(3, {
		...ngDevMode ? { debugName: "headingLevel" } : /* istanbul ignore next */ {},
		transform: numberAttribute
	});
	faChevronDown = faChevronDown;
	constructor() {
		const accordion = this.accordion;
		if (accordion) {
			inject(DestroyRef).onDestroy(accordion.register(this));
			effect(() => {
				if (this.expanded()) untracked(() => accordion.panelOpened(this));
			});
		}
	}
	static ɵfac = i0.ɵɵngDeclareFactory({
		minVersion: "12.0.0",
		version: "22.3.2",
		ngImport: i0,
		type: TumAetUiAccordionPanelComponent,
		deps: [],
		target: i0.ɵɵFactoryTarget.Component
	});
	static ɵcmp = i0.ɵɵngDeclareComponent({
		minVersion: "17.1.0",
		version: "22.3.2",
		type: TumAetUiAccordionPanelComponent,
		isStandalone: true,
		selector: "tumaet-ui-accordion-panel",
		inputs: {
			header: {
				classPropertyName: "header",
				publicName: "header",
				isSignal: true,
				isRequired: false,
				transformFunction: null
			},
			expanded: {
				classPropertyName: "expanded",
				publicName: "expanded",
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
			headingLevel: {
				classPropertyName: "headingLevel",
				publicName: "headingLevel",
				isSignal: true,
				isRequired: false,
				transformFunction: null
			}
		},
		outputs: { expanded: "expandedChange" },
		host: {
			properties: { "attr.data-expanded": "expanded()" },
			classAttribute: "tumaet-ui-accordion-panel tumaet:block tumaet:rounded-md tumaet:border tumaet:border-border tumaet:bg-content-background tumaet:text-text"
		},
		ngImport: i0,
		template: "<div class=\"tumaet-ui-accordion-heading\" role=\"heading\" [attr.aria-level]=\"headingLevel()\">\n    <button type=\"button\" class=\"tumaet-ui-accordion-header\" ngAccordionTrigger [panel]=\"panel\" [disabled]=\"disabled()\" [(expanded)]=\"expanded\">\n        <span class=\"tumaet-ui-accordion-header-label\">{{ header() }}<ng-content select=\"[tumAetUiAccordionHeader]\" /></span>\n        <fa-icon class=\"tumaet-ui-accordion-icon\" [icon]=\"faChevronDown\" aria-hidden=\"true\" />\n    </button>\n</div>\n<div class=\"tumaet-ui-accordion-region\" ngAccordionPanel #panel=\"ngAccordionPanel\">\n    <div class=\"tumaet-ui-accordion-region-inner\">\n        <div class=\"tumaet-ui-accordion-content\">\n            <ng-content />\n        </div>\n    </div>\n</div>\n",
		styles: ["@layer tumaet-ui{:host{overflow:clip}.tumaet-ui-accordion-header{display:flex;align-items:center;justify-content:space-between;gap:calc(var(--tumaet-ui-spacing) * 4);width:100%;padding:var(--tumaet-ui-accordion-header-padding, calc(var(--tumaet-ui-spacing) * 3) calc(var(--tumaet-ui-spacing) * 4));border:0;background:transparent;color:inherit;font:inherit;text-align:start;cursor:pointer}.tumaet-ui-accordion-header:focus-visible{outline:2px solid var(--tumaet-ui-focus-color);outline-offset:-2px}.tumaet-ui-accordion-header[aria-disabled=true]{color:var(--tumaet-ui-disabled-color);cursor:default}.tumaet-ui-accordion-header-label{min-width:0}.tumaet-ui-accordion-icon{flex-shrink:0;font-size:var(--tumaet-ui-accordion-icon-size, var(--tumaet-ui-font-size-sm));color:var(--tumaet-ui-accordion-icon-color, var(--tumaet-ui-muted-color));transition:transform .2s ease}:host([data-expanded=\"true\"]) .tumaet-ui-accordion-icon{transform:rotate(180deg)}.tumaet-ui-accordion-region{display:grid;grid-template-rows:0fr;visibility:hidden;transition:grid-template-rows .2s ease,visibility .2s}:host([data-expanded=\"true\"]) .tumaet-ui-accordion-region{grid-template-rows:1fr;visibility:visible}.tumaet-ui-accordion-region-inner{min-height:0;overflow:hidden}.tumaet-ui-accordion-content{padding:var(--tumaet-ui-accordion-content-padding, 0 calc(var(--tumaet-ui-spacing) * 4) calc(var(--tumaet-ui-spacing) * 4))}@media(prefers-reduced-motion:reduce){.tumaet-ui-accordion-region,.tumaet-ui-accordion-icon{transition:none}}}\n"],
		dependencies: [
			{
				kind: "directive",
				type: AccordionTrigger,
				selector: "[ngAccordionTrigger]",
				inputs: [
					"panel",
					"id",
					"disabled",
					"expanded"
				],
				outputs: ["expandedChange"],
				exportAs: ["ngAccordionTrigger"]
			},
			{
				kind: "directive",
				type: AccordionPanel,
				selector: "[ngAccordionPanel]",
				inputs: ["id"],
				exportAs: ["ngAccordionPanel"]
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
			}
		],
		changeDetection: i0.ChangeDetectionStrategy.OnPush
	});
};
i0.ɵɵngDeclareClassMetadata({
	minVersion: "12.0.0",
	version: "22.3.2",
	ngImport: i0,
	type: TumAetUiAccordionPanelComponent,
	decorators: [{
		type: Component,
		args: [{
			selector: "tumaet-ui-accordion-panel",
			imports: [
				AccordionTrigger,
				AccordionPanel,
				FaIconComponent
			],
			host: {
				class: "tumaet-ui-accordion-panel tumaet:block tumaet:rounded-md tumaet:border tumaet:border-border tumaet:bg-content-background tumaet:text-text",
				"[attr.data-expanded]": "expanded()"
			},
			changeDetection: ChangeDetectionStrategy.OnPush,
			template: "<div class=\"tumaet-ui-accordion-heading\" role=\"heading\" [attr.aria-level]=\"headingLevel()\">\n    <button type=\"button\" class=\"tumaet-ui-accordion-header\" ngAccordionTrigger [panel]=\"panel\" [disabled]=\"disabled()\" [(expanded)]=\"expanded\">\n        <span class=\"tumaet-ui-accordion-header-label\">{{ header() }}<ng-content select=\"[tumAetUiAccordionHeader]\" /></span>\n        <fa-icon class=\"tumaet-ui-accordion-icon\" [icon]=\"faChevronDown\" aria-hidden=\"true\" />\n    </button>\n</div>\n<div class=\"tumaet-ui-accordion-region\" ngAccordionPanel #panel=\"ngAccordionPanel\">\n    <div class=\"tumaet-ui-accordion-region-inner\">\n        <div class=\"tumaet-ui-accordion-content\">\n            <ng-content />\n        </div>\n    </div>\n</div>\n",
			styles: ["@layer tumaet-ui{:host{overflow:clip}.tumaet-ui-accordion-header{display:flex;align-items:center;justify-content:space-between;gap:calc(var(--tumaet-ui-spacing) * 4);width:100%;padding:var(--tumaet-ui-accordion-header-padding, calc(var(--tumaet-ui-spacing) * 3) calc(var(--tumaet-ui-spacing) * 4));border:0;background:transparent;color:inherit;font:inherit;text-align:start;cursor:pointer}.tumaet-ui-accordion-header:focus-visible{outline:2px solid var(--tumaet-ui-focus-color);outline-offset:-2px}.tumaet-ui-accordion-header[aria-disabled=true]{color:var(--tumaet-ui-disabled-color);cursor:default}.tumaet-ui-accordion-header-label{min-width:0}.tumaet-ui-accordion-icon{flex-shrink:0;font-size:var(--tumaet-ui-accordion-icon-size, var(--tumaet-ui-font-size-sm));color:var(--tumaet-ui-accordion-icon-color, var(--tumaet-ui-muted-color));transition:transform .2s ease}:host([data-expanded=\"true\"]) .tumaet-ui-accordion-icon{transform:rotate(180deg)}.tumaet-ui-accordion-region{display:grid;grid-template-rows:0fr;visibility:hidden;transition:grid-template-rows .2s ease,visibility .2s}:host([data-expanded=\"true\"]) .tumaet-ui-accordion-region{grid-template-rows:1fr;visibility:visible}.tumaet-ui-accordion-region-inner{min-height:0;overflow:hidden}.tumaet-ui-accordion-content{padding:var(--tumaet-ui-accordion-content-padding, 0 calc(var(--tumaet-ui-spacing) * 4) calc(var(--tumaet-ui-spacing) * 4))}@media(prefers-reduced-motion:reduce){.tumaet-ui-accordion-region,.tumaet-ui-accordion-icon{transition:none}}}\n"]
		}]
	}],
	ctorParameters: () => [],
	propDecorators: {
		header: [{
			type: i0.Input,
			args: [{
				isSignal: true,
				alias: "header",
				required: false
			}]
		}],
		expanded: [{
			type: i0.Input,
			args: [{
				isSignal: true,
				alias: "expanded",
				required: false
			}]
		}, {
			type: i0.Output,
			args: ["expandedChange"]
		}],
		disabled: [{
			type: i0.Input,
			args: [{
				isSignal: true,
				alias: "disabled",
				required: false
			}]
		}],
		headingLevel: [{
			type: i0.Input,
			args: [{
				isSignal: true,
				alias: "headingLevel",
				required: false
			}]
		}]
	}
});
export { TumAetUiAccordionComponent as n, TumAetUiAccordionPanelComponent as t };

//# sourceMappingURL=accordion-DBAbX0Je.mjs.map