import * as i0 from "@angular/core";
import { ChangeDetectionStrategy, Component, input } from "@angular/core";
var TumAetUiCardComponent = class TumAetUiCardComponent {
	header = input(...ngDevMode ? [void 0, { debugName: "header" }] : /* istanbul ignore next */ []);
	subheader = input(...ngDevMode ? [void 0, { debugName: "subheader" }] : /* istanbul ignore next */ []);
	static ɵfac = i0.ɵɵngDeclareFactory({
		minVersion: "12.0.0",
		version: "22.3.2",
		ngImport: i0,
		type: TumAetUiCardComponent,
		deps: [],
		target: i0.ɵɵFactoryTarget.Component
	});
	static ɵcmp = i0.ɵɵngDeclareComponent({
		minVersion: "17.0.0",
		version: "22.3.2",
		type: TumAetUiCardComponent,
		isStandalone: true,
		selector: "tumaet-ui-card",
		inputs: {
			header: {
				classPropertyName: "header",
				publicName: "header",
				isSignal: true,
				isRequired: false,
				transformFunction: null
			},
			subheader: {
				classPropertyName: "subheader",
				publicName: "subheader",
				isSignal: true,
				isRequired: false,
				transformFunction: null
			}
		},
		host: { classAttribute: "tumaet-ui-card tumaet:flex tumaet:flex-col tumaet:rounded-xl tumaet:shadow-sm tumaet:bg-overlay-background tumaet:text-text" },
		ngImport: i0,
		template: "<ng-content select=\"[tumAetUiCardHeader]\" />\n<div class=\"tumaet-ui-card-body tumaet:flex tumaet:flex-col tumaet:gap-2 tumaet:p-5\">\n    @if (header() || subheader()) {\n        <div class=\"tumaet-ui-card-caption tumaet:flex tumaet:flex-col tumaet:gap-2\">\n            @if (header()) {\n                <div class=\"tumaet-ui-card-title tumaet:text-xl tumaet:font-medium\">{{ header() }}</div>\n            }\n            @if (subheader()) {\n                <div class=\"tumaet-ui-card-subtitle tumaet:text-muted\">{{ subheader() }}</div>\n            }\n        </div>\n    }\n    <div class=\"tumaet-ui-card-content\">\n        <ng-content />\n    </div>\n    <ng-content select=\"[tumAetUiCardFooter]\" />\n</div>\n",
		changeDetection: i0.ChangeDetectionStrategy.OnPush
	});
};
i0.ɵɵngDeclareClassMetadata({
	minVersion: "12.0.0",
	version: "22.3.2",
	ngImport: i0,
	type: TumAetUiCardComponent,
	decorators: [{
		type: Component,
		args: [{
			selector: "tumaet-ui-card",
			host: { class: "tumaet-ui-card tumaet:flex tumaet:flex-col tumaet:rounded-xl tumaet:shadow-sm tumaet:bg-overlay-background tumaet:text-text" },
			changeDetection: ChangeDetectionStrategy.OnPush,
			template: "<ng-content select=\"[tumAetUiCardHeader]\" />\n<div class=\"tumaet-ui-card-body tumaet:flex tumaet:flex-col tumaet:gap-2 tumaet:p-5\">\n    @if (header() || subheader()) {\n        <div class=\"tumaet-ui-card-caption tumaet:flex tumaet:flex-col tumaet:gap-2\">\n            @if (header()) {\n                <div class=\"tumaet-ui-card-title tumaet:text-xl tumaet:font-medium\">{{ header() }}</div>\n            }\n            @if (subheader()) {\n                <div class=\"tumaet-ui-card-subtitle tumaet:text-muted\">{{ subheader() }}</div>\n            }\n        </div>\n    }\n    <div class=\"tumaet-ui-card-content\">\n        <ng-content />\n    </div>\n    <ng-content select=\"[tumAetUiCardFooter]\" />\n</div>\n"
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
		subheader: [{
			type: i0.Input,
			args: [{
				isSignal: true,
				alias: "subheader",
				required: false
			}]
		}]
	}
});
export { TumAetUiCardComponent as t };

//# sourceMappingURL=card-CsfJabka.mjs.map