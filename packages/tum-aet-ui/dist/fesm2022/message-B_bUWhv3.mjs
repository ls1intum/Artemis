import { t as TumAetUiTranslatePipe } from "./tumaet-ui-translate.pipe-CijVwMvA.mjs";
import * as i0 from "@angular/core";
import { ChangeDetectionStrategy, Component, booleanAttribute, computed, input, output } from "@angular/core";
import { FaIconComponent } from "@fortawesome/angular-fontawesome";
import { faXmark } from "@fortawesome/free-solid-svg-icons";
const MESSAGE_BASE = "tumaet-ui-message";
const MESSAGE_SEVERITY = {
	info: "",
	success: "",
	warn: "",
	error: "",
	secondary: "tumaet:bg-hover-background tumaet:text-text tumaet:outline-border",
	contrast: "tumaet:bg-contrast-background tumaet:text-contrast tumaet:outline-contrast-background"
};
var TumAetUiMessageComponent = class TumAetUiMessageComponent {
	severity = input("info", ...ngDevMode ? [{ debugName: "severity" }] : /* istanbul ignore next */ []);
	text = input(...ngDevMode ? [void 0, { debugName: "text" }] : /* istanbul ignore next */ []);
	icon = input(...ngDevMode ? [void 0, { debugName: "icon" }] : /* istanbul ignore next */ []);
	dismissible = input(false, {
		...ngDevMode ? { debugName: "dismissible" } : /* istanbul ignore next */ {},
		transform: booleanAttribute
	});
	dismissButtonAriaLabel = input(...ngDevMode ? [void 0, { debugName: "dismissButtonAriaLabel" }] : /* istanbul ignore next */ []);
	dismissed = output();
	faXmark = faXmark;
	messageRole = computed(() => this.severity() === "error" ? "alert" : "status", ...ngDevMode ? [{ debugName: "messageRole" }] : /* istanbul ignore next */ []);
	hostClasses = computed(() => `${MESSAGE_BASE} ${MESSAGE_SEVERITY[this.severity()]}`.trim(), ...ngDevMode ? [{ debugName: "hostClasses" }] : /* istanbul ignore next */ []);
	static ɵfac = i0.ɵɵngDeclareFactory({
		minVersion: "12.0.0",
		version: "22.3.2",
		ngImport: i0,
		type: TumAetUiMessageComponent,
		deps: [],
		target: i0.ɵɵFactoryTarget.Component
	});
	static ɵcmp = i0.ɵɵngDeclareComponent({
		minVersion: "17.0.0",
		version: "22.3.2",
		type: TumAetUiMessageComponent,
		isStandalone: true,
		selector: "tumaet-ui-message",
		inputs: {
			severity: {
				classPropertyName: "severity",
				publicName: "severity",
				isSignal: true,
				isRequired: false,
				transformFunction: null
			},
			text: {
				classPropertyName: "text",
				publicName: "text",
				isSignal: true,
				isRequired: false,
				transformFunction: null
			},
			icon: {
				classPropertyName: "icon",
				publicName: "icon",
				isSignal: true,
				isRequired: false,
				transformFunction: null
			},
			dismissible: {
				classPropertyName: "dismissible",
				publicName: "dismissible",
				isSignal: true,
				isRequired: false,
				transformFunction: null
			},
			dismissButtonAriaLabel: {
				classPropertyName: "dismissButtonAriaLabel",
				publicName: "dismissButtonAriaLabel",
				isSignal: true,
				isRequired: false,
				transformFunction: null
			}
		},
		outputs: { dismissed: "dismissed" },
		host: { properties: {
			"attr.role": "messageRole()",
			"class": "hostClasses()",
			"attr.data-severity": "severity()"
		} },
		ngImport: i0,
		template: "<div class=\"tumaet-ui-message-content\">\n    @if (icon(); as messageIcon) {\n        <fa-icon [icon]=\"messageIcon\" class=\"tumaet-ui-message-icon\" />\n    }\n    @if (text(); as messageText) {\n        <span class=\"tumaet-ui-message-text\">{{ messageText }}</span>\n    } @else {\n        <span class=\"tumaet-ui-message-text\"><ng-content /></span>\n    }\n    @if (dismissible()) {\n        <button\n            type=\"button\"\n            class=\"tumaet-ui-message-dismiss\"\n            [attr.aria-label]=\"dismissButtonAriaLabel() ?? ('tumAetUi.message.dismiss' | tumAetUiTranslate)\"\n            (click)=\"dismissed.emit()\"\n        >\n            <fa-icon [icon]=\"faXmark\" />\n        </button>\n    }\n</div>\n",
		styles: ["@layer tumaet-ui{:host{display:grid;grid-template-rows:1fr;border-radius:var(--tumaet-ui-radius-md);outline-width:1px;outline-style:solid;outline-offset:-1px;font-size:var(--tumaet-ui-font-size-base);font-weight:500}.tumaet-ui-message-content{display:flex;align-items:center;min-height:0;padding:calc(var(--tumaet-ui-spacing) * 2) calc(var(--tumaet-ui-spacing) * 3);gap:calc(var(--tumaet-ui-spacing) * 2)}.tumaet-ui-message-icon{flex-shrink:0;font-size:var(--tumaet-ui-font-size-lg)}.tumaet-ui-message-dismiss{display:inline-flex;flex-shrink:0;align-items:center;justify-content:center;width:2rem;height:2rem;margin-inline-start:auto;padding:0;border:0;border-radius:9999px;background:transparent;color:inherit;cursor:pointer;appearance:none;transition:background-color .15s}.tumaet-ui-message-dismiss:hover{background:color-mix(in srgb,currentcolor 12%,transparent)}.tumaet-ui-message-dismiss:focus-visible{outline:2px solid var(--tumaet-ui-focus-color);outline-offset:2px}:host[data-severity=info]{background:color-mix(in srgb,var(--tumaet-ui-state-info) 10%,var(--tumaet-ui-content-background));outline-color:color-mix(in srgb,var(--tumaet-ui-state-info) 40%,var(--tumaet-ui-content-background));color:var(--tumaet-ui-state-info-foreground);box-shadow:0 4px 8px color-mix(in srgb,var(--tumaet-ui-state-info),transparent 96%)}:host[data-severity=success]{background:color-mix(in srgb,var(--tumaet-ui-state-success) 10%,var(--tumaet-ui-content-background));outline-color:color-mix(in srgb,var(--tumaet-ui-state-success) 40%,var(--tumaet-ui-content-background));color:var(--tumaet-ui-state-success-foreground);box-shadow:0 4px 8px color-mix(in srgb,var(--tumaet-ui-state-success),transparent 96%)}:host[data-severity=warn]{background:color-mix(in srgb,var(--tumaet-ui-state-warning) 10%,var(--tumaet-ui-content-background));outline-color:color-mix(in srgb,var(--tumaet-ui-state-warning) 40%,var(--tumaet-ui-content-background));color:var(--tumaet-ui-state-warning-foreground);box-shadow:0 4px 8px color-mix(in srgb,var(--tumaet-ui-state-warning),transparent 96%)}:host[data-severity=error]{background:color-mix(in srgb,var(--tumaet-ui-state-danger) 10%,var(--tumaet-ui-content-background));outline-color:color-mix(in srgb,var(--tumaet-ui-state-danger) 40%,var(--tumaet-ui-content-background));color:var(--tumaet-ui-state-danger-foreground);box-shadow:0 4px 8px color-mix(in srgb,var(--tumaet-ui-state-danger),transparent 96%)}}\n"],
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
		}, {
			kind: "pipe",
			type: TumAetUiTranslatePipe,
			name: "tumAetUiTranslate"
		}],
		changeDetection: i0.ChangeDetectionStrategy.OnPush
	});
};
i0.ɵɵngDeclareClassMetadata({
	minVersion: "12.0.0",
	version: "22.3.2",
	ngImport: i0,
	type: TumAetUiMessageComponent,
	decorators: [{
		type: Component,
		args: [{
			selector: "tumaet-ui-message",
			imports: [FaIconComponent, TumAetUiTranslatePipe],
			host: {
				"[attr.role]": "messageRole()",
				"[class]": "hostClasses()",
				"[attr.data-severity]": "severity()"
			},
			changeDetection: ChangeDetectionStrategy.OnPush,
			template: "<div class=\"tumaet-ui-message-content\">\n    @if (icon(); as messageIcon) {\n        <fa-icon [icon]=\"messageIcon\" class=\"tumaet-ui-message-icon\" />\n    }\n    @if (text(); as messageText) {\n        <span class=\"tumaet-ui-message-text\">{{ messageText }}</span>\n    } @else {\n        <span class=\"tumaet-ui-message-text\"><ng-content /></span>\n    }\n    @if (dismissible()) {\n        <button\n            type=\"button\"\n            class=\"tumaet-ui-message-dismiss\"\n            [attr.aria-label]=\"dismissButtonAriaLabel() ?? ('tumAetUi.message.dismiss' | tumAetUiTranslate)\"\n            (click)=\"dismissed.emit()\"\n        >\n            <fa-icon [icon]=\"faXmark\" />\n        </button>\n    }\n</div>\n",
			styles: ["@layer tumaet-ui{:host{display:grid;grid-template-rows:1fr;border-radius:var(--tumaet-ui-radius-md);outline-width:1px;outline-style:solid;outline-offset:-1px;font-size:var(--tumaet-ui-font-size-base);font-weight:500}.tumaet-ui-message-content{display:flex;align-items:center;min-height:0;padding:calc(var(--tumaet-ui-spacing) * 2) calc(var(--tumaet-ui-spacing) * 3);gap:calc(var(--tumaet-ui-spacing) * 2)}.tumaet-ui-message-icon{flex-shrink:0;font-size:var(--tumaet-ui-font-size-lg)}.tumaet-ui-message-dismiss{display:inline-flex;flex-shrink:0;align-items:center;justify-content:center;width:2rem;height:2rem;margin-inline-start:auto;padding:0;border:0;border-radius:9999px;background:transparent;color:inherit;cursor:pointer;appearance:none;transition:background-color .15s}.tumaet-ui-message-dismiss:hover{background:color-mix(in srgb,currentcolor 12%,transparent)}.tumaet-ui-message-dismiss:focus-visible{outline:2px solid var(--tumaet-ui-focus-color);outline-offset:2px}:host[data-severity=info]{background:color-mix(in srgb,var(--tumaet-ui-state-info) 10%,var(--tumaet-ui-content-background));outline-color:color-mix(in srgb,var(--tumaet-ui-state-info) 40%,var(--tumaet-ui-content-background));color:var(--tumaet-ui-state-info-foreground);box-shadow:0 4px 8px color-mix(in srgb,var(--tumaet-ui-state-info),transparent 96%)}:host[data-severity=success]{background:color-mix(in srgb,var(--tumaet-ui-state-success) 10%,var(--tumaet-ui-content-background));outline-color:color-mix(in srgb,var(--tumaet-ui-state-success) 40%,var(--tumaet-ui-content-background));color:var(--tumaet-ui-state-success-foreground);box-shadow:0 4px 8px color-mix(in srgb,var(--tumaet-ui-state-success),transparent 96%)}:host[data-severity=warn]{background:color-mix(in srgb,var(--tumaet-ui-state-warning) 10%,var(--tumaet-ui-content-background));outline-color:color-mix(in srgb,var(--tumaet-ui-state-warning) 40%,var(--tumaet-ui-content-background));color:var(--tumaet-ui-state-warning-foreground);box-shadow:0 4px 8px color-mix(in srgb,var(--tumaet-ui-state-warning),transparent 96%)}:host[data-severity=error]{background:color-mix(in srgb,var(--tumaet-ui-state-danger) 10%,var(--tumaet-ui-content-background));outline-color:color-mix(in srgb,var(--tumaet-ui-state-danger) 40%,var(--tumaet-ui-content-background));color:var(--tumaet-ui-state-danger-foreground);box-shadow:0 4px 8px color-mix(in srgb,var(--tumaet-ui-state-danger),transparent 96%)}}\n"]
		}]
	}],
	propDecorators: {
		severity: [{
			type: i0.Input,
			args: [{
				isSignal: true,
				alias: "severity",
				required: false
			}]
		}],
		text: [{
			type: i0.Input,
			args: [{
				isSignal: true,
				alias: "text",
				required: false
			}]
		}],
		icon: [{
			type: i0.Input,
			args: [{
				isSignal: true,
				alias: "icon",
				required: false
			}]
		}],
		dismissible: [{
			type: i0.Input,
			args: [{
				isSignal: true,
				alias: "dismissible",
				required: false
			}]
		}],
		dismissButtonAriaLabel: [{
			type: i0.Input,
			args: [{
				isSignal: true,
				alias: "dismissButtonAriaLabel",
				required: false
			}]
		}],
		dismissed: [{
			type: i0.Output,
			args: ["dismissed"]
		}]
	}
});
export { TumAetUiMessageComponent as t };

//# sourceMappingURL=message-B_bUWhv3.mjs.map