import * as i0 from "@angular/core";
import { ChangeDetectionStrategy, Component, input } from "@angular/core";
import { FaIconComponent } from "@fortawesome/angular-fontawesome";
var TumAetUiEmptyStateComponent = class TumAetUiEmptyStateComponent {
	icon = input(...ngDevMode ? [void 0, { debugName: "icon" }] : /* istanbul ignore next */ []);
	variant = input("outlined", ...ngDevMode ? [{ debugName: "variant" }] : /* istanbul ignore next */ []);
	title = input.required(...ngDevMode ? [{ debugName: "title" }] : /* istanbul ignore next */ []);
	description = input(...ngDevMode ? [void 0, { debugName: "description" }] : /* istanbul ignore next */ []);
	static ɵfac = i0.ɵɵngDeclareFactory({
		minVersion: "12.0.0",
		version: "22.3.2",
		ngImport: i0,
		type: TumAetUiEmptyStateComponent,
		deps: [],
		target: i0.ɵɵFactoryTarget.Component
	});
	static ɵcmp = i0.ɵɵngDeclareComponent({
		minVersion: "17.0.0",
		version: "22.3.2",
		type: TumAetUiEmptyStateComponent,
		isStandalone: true,
		selector: "tumaet-ui-empty-state",
		inputs: {
			icon: {
				classPropertyName: "icon",
				publicName: "icon",
				isSignal: true,
				isRequired: false,
				transformFunction: null
			},
			variant: {
				classPropertyName: "variant",
				publicName: "variant",
				isSignal: true,
				isRequired: false,
				transformFunction: null
			},
			title: {
				classPropertyName: "title",
				publicName: "title",
				isSignal: true,
				isRequired: true,
				transformFunction: null
			},
			description: {
				classPropertyName: "description",
				publicName: "description",
				isSignal: true,
				isRequired: false,
				transformFunction: null
			}
		},
		host: {
			properties: { "attr.data-variant": "variant()" },
			classAttribute: "tumaet-ui-empty-state tumaet:flex tumaet:flex-col tumaet:items-center tumaet:text-center"
		},
		ngImport: i0,
		template: "@if (icon(); as emptyIcon) {\n    <div class=\"tumaet-ui-empty-state-icon tumaet:flex tumaet:shrink-0 tumaet:items-center tumaet:justify-center\" aria-hidden=\"true\">\n        <fa-icon [icon]=\"emptyIcon\" />\n    </div>\n}\n\n<h2 class=\"tumaet-ui-empty-state-title\">{{ title() }}</h2>\n\n@if (description(); as descriptionText) {\n    <p class=\"tumaet-ui-empty-state-description\">{{ descriptionText }}</p>\n}\n\n<div class=\"tumaet-ui-empty-state-actions tumaet:flex tumaet:flex-wrap tumaet:items-center tumaet:justify-center\">\n    <ng-content select=\"[tumAetUiEmptyStateActions]\" />\n</div>\n\n<div class=\"tumaet-ui-empty-state-documentation\">\n    <ng-content select=\"[tumAetUiEmptyStateDocumentation]\" />\n</div>\n",
		styles: ["@layer tumaet-ui{:host{min-width:0}.tumaet-ui-empty-state-icon{width:calc(var(--tumaet-ui-spacing) * 14);height:calc(var(--tumaet-ui-spacing) * 14);border:1px solid var(--tumaet-ui-control-border-color);border-radius:var(--tumaet-ui-radius-xl);background-color:var(--tumaet-ui-content-background);color:var(--tumaet-ui-primary-color);font-size:var(--tumaet-ui-font-size-lg)}:host([data-variant=\"solid\"]) .tumaet-ui-empty-state-icon{border-color:var(--tumaet-ui-primary-color);background-color:var(--tumaet-ui-primary-color);color:var(--tumaet-ui-primary-contrast-color)}:host([data-variant=\"plain\"]) .tumaet-ui-empty-state-icon{width:auto;height:auto;border:0;background-color:transparent}.tumaet-ui-empty-state-title{margin:calc(var(--tumaet-ui-spacing) * 4) 0 0;color:var(--tumaet-ui-text-color);font-size:var(--tumaet-ui-font-size-xl);font-weight:600;line-height:var(--tumaet-ui-line-height-xl)}.tumaet-ui-empty-state-description{max-width:40rem;margin:calc(var(--tumaet-ui-spacing) * 2) 0 0;color:var(--tumaet-ui-text-color);font-size:var(--tumaet-ui-font-size-base);line-height:var(--tumaet-ui-line-height-base)}.tumaet-ui-empty-state-actions{max-width:100%;gap:calc(var(--tumaet-ui-spacing) * 4);margin-block-start:calc(var(--tumaet-ui-spacing) * 4)}.tumaet-ui-empty-state-documentation{margin-block-start:calc(var(--tumaet-ui-spacing) * 4);color:var(--tumaet-ui-muted-color);font-size:var(--tumaet-ui-font-size-sm);line-height:var(--tumaet-ui-line-height-sm)}.tumaet-ui-empty-state-actions:empty,.tumaet-ui-empty-state-documentation:empty{display:none}}\n"],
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
	type: TumAetUiEmptyStateComponent,
	decorators: [{
		type: Component,
		args: [{
			selector: "tumaet-ui-empty-state",
			imports: [FaIconComponent],
			host: {
				class: "tumaet-ui-empty-state tumaet:flex tumaet:flex-col tumaet:items-center tumaet:text-center",
				"[attr.data-variant]": "variant()"
			},
			changeDetection: ChangeDetectionStrategy.OnPush,
			template: "@if (icon(); as emptyIcon) {\n    <div class=\"tumaet-ui-empty-state-icon tumaet:flex tumaet:shrink-0 tumaet:items-center tumaet:justify-center\" aria-hidden=\"true\">\n        <fa-icon [icon]=\"emptyIcon\" />\n    </div>\n}\n\n<h2 class=\"tumaet-ui-empty-state-title\">{{ title() }}</h2>\n\n@if (description(); as descriptionText) {\n    <p class=\"tumaet-ui-empty-state-description\">{{ descriptionText }}</p>\n}\n\n<div class=\"tumaet-ui-empty-state-actions tumaet:flex tumaet:flex-wrap tumaet:items-center tumaet:justify-center\">\n    <ng-content select=\"[tumAetUiEmptyStateActions]\" />\n</div>\n\n<div class=\"tumaet-ui-empty-state-documentation\">\n    <ng-content select=\"[tumAetUiEmptyStateDocumentation]\" />\n</div>\n",
			styles: ["@layer tumaet-ui{:host{min-width:0}.tumaet-ui-empty-state-icon{width:calc(var(--tumaet-ui-spacing) * 14);height:calc(var(--tumaet-ui-spacing) * 14);border:1px solid var(--tumaet-ui-control-border-color);border-radius:var(--tumaet-ui-radius-xl);background-color:var(--tumaet-ui-content-background);color:var(--tumaet-ui-primary-color);font-size:var(--tumaet-ui-font-size-lg)}:host([data-variant=\"solid\"]) .tumaet-ui-empty-state-icon{border-color:var(--tumaet-ui-primary-color);background-color:var(--tumaet-ui-primary-color);color:var(--tumaet-ui-primary-contrast-color)}:host([data-variant=\"plain\"]) .tumaet-ui-empty-state-icon{width:auto;height:auto;border:0;background-color:transparent}.tumaet-ui-empty-state-title{margin:calc(var(--tumaet-ui-spacing) * 4) 0 0;color:var(--tumaet-ui-text-color);font-size:var(--tumaet-ui-font-size-xl);font-weight:600;line-height:var(--tumaet-ui-line-height-xl)}.tumaet-ui-empty-state-description{max-width:40rem;margin:calc(var(--tumaet-ui-spacing) * 2) 0 0;color:var(--tumaet-ui-text-color);font-size:var(--tumaet-ui-font-size-base);line-height:var(--tumaet-ui-line-height-base)}.tumaet-ui-empty-state-actions{max-width:100%;gap:calc(var(--tumaet-ui-spacing) * 4);margin-block-start:calc(var(--tumaet-ui-spacing) * 4)}.tumaet-ui-empty-state-documentation{margin-block-start:calc(var(--tumaet-ui-spacing) * 4);color:var(--tumaet-ui-muted-color);font-size:var(--tumaet-ui-font-size-sm);line-height:var(--tumaet-ui-line-height-sm)}.tumaet-ui-empty-state-actions:empty,.tumaet-ui-empty-state-documentation:empty{display:none}}\n"]
		}]
	}],
	propDecorators: {
		icon: [{
			type: i0.Input,
			args: [{
				isSignal: true,
				alias: "icon",
				required: false
			}]
		}],
		variant: [{
			type: i0.Input,
			args: [{
				isSignal: true,
				alias: "variant",
				required: false
			}]
		}],
		title: [{
			type: i0.Input,
			args: [{
				isSignal: true,
				alias: "title",
				required: true
			}]
		}],
		description: [{
			type: i0.Input,
			args: [{
				isSignal: true,
				alias: "description",
				required: false
			}]
		}]
	}
});
export { TumAetUiEmptyStateComponent as t };

//# sourceMappingURL=tumaet-ui-empty-state.component-a91e2Iuc.mjs.map