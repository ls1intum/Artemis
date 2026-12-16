import * as i0 from "@angular/core";
import { ChangeDetectionStrategy, Component, booleanAttribute, computed, input, output } from "@angular/core";
import { FaIconComponent } from "@fortawesome/angular-fontawesome";
import { faSpinner } from "@fortawesome/free-solid-svg-icons";
const BASE = "tumaet-ui-btn tumaet:inline-flex tumaet:appearance-none tumaet:items-center tumaet:justify-center tumaet:gap-2 tumaet:rounded-md tumaet:border tumaet:font-normal tumaet:transition-colors tumaet:focus-visible:outline-none tumaet:disabled:opacity-60 tumaet:disabled:pointer-events-none";
const SOLID = {
	primary: "tumaet:bg-button-primary tumaet:text-button-primary-contrast tumaet:border-button-primary",
	secondary: "tumaet:bg-button-secondary tumaet:text-button-secondary-contrast tumaet:border-button-secondary",
	success: "tumaet:bg-button-success tumaet:text-button-success-contrast tumaet:border-button-success",
	info: "tumaet:bg-button-info tumaet:text-button-info-contrast tumaet:border-button-info",
	warn: "tumaet:bg-button-warn tumaet:text-button-warn-contrast tumaet:border-button-warn",
	danger: "tumaet:bg-button-danger tumaet:text-button-danger-contrast tumaet:border-button-danger",
	contrast: "tumaet:bg-button-contrast tumaet:text-button-contrast-contrast tumaet:border-button-contrast"
};
const OUTLINED = {
	primary: "tumaet:bg-transparent tumaet:text-button-primary-foreground tumaet:border-button-primary",
	secondary: "tumaet:bg-transparent tumaet:text-button-secondary-foreground tumaet:border-button-secondary-border",
	success: "tumaet:bg-transparent tumaet:text-button-success-foreground tumaet:border-button-success",
	info: "tumaet:bg-transparent tumaet:text-button-info-foreground tumaet:border-button-info",
	warn: "tumaet:bg-transparent tumaet:text-button-warn-foreground tumaet:border-button-warn",
	danger: "tumaet:bg-transparent tumaet:text-button-danger-foreground tumaet:border-button-danger",
	contrast: "tumaet:bg-transparent tumaet:text-button-contrast-foreground tumaet:border-button-contrast"
};
const TEXT = {
	primary: "tumaet:bg-transparent tumaet:text-button-primary-foreground tumaet:border-transparent",
	secondary: "tumaet:bg-transparent tumaet:text-button-secondary-foreground tumaet:border-transparent",
	success: "tumaet:bg-transparent tumaet:text-button-success-foreground tumaet:border-transparent",
	info: "tumaet:bg-transparent tumaet:text-button-info-foreground tumaet:border-transparent",
	warn: "tumaet:bg-transparent tumaet:text-button-warn-foreground tumaet:border-transparent",
	danger: "tumaet:bg-transparent tumaet:text-button-danger-foreground tumaet:border-transparent",
	contrast: "tumaet:bg-transparent tumaet:text-button-contrast-foreground tumaet:border-transparent"
};
const SIZE = {
	small: "tumaet:text-sm tumaet:px-2.5 tumaet:py-1.5",
	default: "tumaet:text-base tumaet:px-3 tumaet:py-2",
	large: "tumaet:text-lg tumaet:px-4 tumaet:py-2.5"
};
const VARIANTS = {
	solid: SOLID,
	outlined: OUTLINED,
	text: TEXT
};
function tumAetUiButtonClasses(options) {
	return `${BASE} ${VARIANTS[options.variant][options.severity]} ${SIZE[options.size]}`;
}
var TumAetUiButtonComponent = class TumAetUiButtonComponent {
	severity = input("primary", ...ngDevMode ? [{ debugName: "severity" }] : /* istanbul ignore next */ []);
	size = input("default", ...ngDevMode ? [{ debugName: "size" }] : /* istanbul ignore next */ []);
	variant = input("solid", ...ngDevMode ? [{ debugName: "variant" }] : /* istanbul ignore next */ []);
	disabled = input(false, {
		...ngDevMode ? { debugName: "disabled" } : /* istanbul ignore next */ {},
		transform: booleanAttribute
	});
	rounded = input(false, {
		...ngDevMode ? { debugName: "rounded" } : /* istanbul ignore next */ {},
		transform: booleanAttribute
	});
	loading = input(false, {
		...ngDevMode ? { debugName: "loading" } : /* istanbul ignore next */ {},
		transform: booleanAttribute
	});
	icon = input(void 0, ...ngDevMode ? [{ debugName: "icon" }] : /* istanbul ignore next */ []);
	type = input("button", ...ngDevMode ? [{ debugName: "type" }] : /* istanbul ignore next */ []);
	ariaLabel = input(void 0, ...ngDevMode ? [{ debugName: "ariaLabel" }] : /* istanbul ignore next */ []);
	ariaExpanded = input(void 0, ...ngDevMode ? [{ debugName: "ariaExpanded" }] : /* istanbul ignore next */ []);
	ariaPressed = input(void 0, ...ngDevMode ? [{ debugName: "ariaPressed" }] : /* istanbul ignore next */ []);
	ariaControls = input(void 0, ...ngDevMode ? [{ debugName: "ariaControls" }] : /* istanbul ignore next */ []);
	ariaDescribedBy = input(void 0, ...ngDevMode ? [{ debugName: "ariaDescribedBy" }] : /* istanbul ignore next */ []);
	clicked = output();
	faSpinner = faSpinner;
	isDisabled = computed(() => this.disabled() || this.loading(), ...ngDevMode ? [{ debugName: "isDisabled" }] : /* istanbul ignore next */ []);
	buttonClasses = computed(() => {
		const rounded = this.rounded() ? "tumaet-ui-btn-rounded" : "";
		return `${tumAetUiButtonClasses({
			severity: this.severity(),
			size: this.size(),
			variant: this.variant()
		})} ${rounded}`.trim();
	}, ...ngDevMode ? [{ debugName: "buttonClasses" }] : /* istanbul ignore next */ []);
	onClick(event) {
		this.clicked.emit(event);
	}
	static ɵfac = i0.ɵɵngDeclareFactory({
		minVersion: "12.0.0",
		version: "22.3.2",
		ngImport: i0,
		type: TumAetUiButtonComponent,
		deps: [],
		target: i0.ɵɵFactoryTarget.Component
	});
	static ɵcmp = i0.ɵɵngDeclareComponent({
		minVersion: "17.0.0",
		version: "22.3.2",
		type: TumAetUiButtonComponent,
		isStandalone: true,
		selector: "tumaet-ui-button",
		inputs: {
			severity: {
				classPropertyName: "severity",
				publicName: "severity",
				isSignal: true,
				isRequired: false,
				transformFunction: null
			},
			size: {
				classPropertyName: "size",
				publicName: "size",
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
			disabled: {
				classPropertyName: "disabled",
				publicName: "disabled",
				isSignal: true,
				isRequired: false,
				transformFunction: null
			},
			rounded: {
				classPropertyName: "rounded",
				publicName: "rounded",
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
			icon: {
				classPropertyName: "icon",
				publicName: "icon",
				isSignal: true,
				isRequired: false,
				transformFunction: null
			},
			type: {
				classPropertyName: "type",
				publicName: "type",
				isSignal: true,
				isRequired: false,
				transformFunction: null
			},
			ariaLabel: {
				classPropertyName: "ariaLabel",
				publicName: "ariaLabel",
				isSignal: true,
				isRequired: false,
				transformFunction: null
			},
			ariaExpanded: {
				classPropertyName: "ariaExpanded",
				publicName: "ariaExpanded",
				isSignal: true,
				isRequired: false,
				transformFunction: null
			},
			ariaPressed: {
				classPropertyName: "ariaPressed",
				publicName: "ariaPressed",
				isSignal: true,
				isRequired: false,
				transformFunction: null
			},
			ariaControls: {
				classPropertyName: "ariaControls",
				publicName: "ariaControls",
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
		outputs: { clicked: "clicked" },
		ngImport: i0,
		template: "<button\n    [type]=\"type()\"\n    [class]=\"buttonClasses()\"\n    [disabled]=\"isDisabled()\"\n    [attr.aria-busy]=\"loading() ? 'true' : null\"\n    [attr.aria-label]=\"ariaLabel()\"\n    [attr.aria-expanded]=\"ariaExpanded()\"\n    [attr.aria-pressed]=\"ariaPressed()\"\n    [attr.aria-controls]=\"ariaControls()\"\n    [attr.aria-describedby]=\"ariaDescribedBy()\"\n    (click)=\"onClick($event)\"\n>\n    @if (loading()) {\n        <fa-icon [icon]=\"faSpinner\" class=\"tumaet:animate-spin tumaet:motion-reduce:animate-none\" />\n    } @else if (icon(); as buttonIcon) {\n        <fa-icon [icon]=\"buttonIcon\" />\n    }\n    <ng-content />\n</button>\n",
		styles: ["@layer tumaet-ui{:host{display:inline-flex}.tumaet-ui-btn.tumaet-ui-btn-rounded{border-radius:9999px}}\n"],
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
	type: TumAetUiButtonComponent,
	decorators: [{
		type: Component,
		args: [{
			selector: "tumaet-ui-button",
			imports: [FaIconComponent],
			changeDetection: ChangeDetectionStrategy.OnPush,
			template: "<button\n    [type]=\"type()\"\n    [class]=\"buttonClasses()\"\n    [disabled]=\"isDisabled()\"\n    [attr.aria-busy]=\"loading() ? 'true' : null\"\n    [attr.aria-label]=\"ariaLabel()\"\n    [attr.aria-expanded]=\"ariaExpanded()\"\n    [attr.aria-pressed]=\"ariaPressed()\"\n    [attr.aria-controls]=\"ariaControls()\"\n    [attr.aria-describedby]=\"ariaDescribedBy()\"\n    (click)=\"onClick($event)\"\n>\n    @if (loading()) {\n        <fa-icon [icon]=\"faSpinner\" class=\"tumaet:animate-spin tumaet:motion-reduce:animate-none\" />\n    } @else if (icon(); as buttonIcon) {\n        <fa-icon [icon]=\"buttonIcon\" />\n    }\n    <ng-content />\n</button>\n",
			styles: ["@layer tumaet-ui{:host{display:inline-flex}.tumaet-ui-btn.tumaet-ui-btn-rounded{border-radius:9999px}}\n"]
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
		size: [{
			type: i0.Input,
			args: [{
				isSignal: true,
				alias: "size",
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
		disabled: [{
			type: i0.Input,
			args: [{
				isSignal: true,
				alias: "disabled",
				required: false
			}]
		}],
		rounded: [{
			type: i0.Input,
			args: [{
				isSignal: true,
				alias: "rounded",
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
		icon: [{
			type: i0.Input,
			args: [{
				isSignal: true,
				alias: "icon",
				required: false
			}]
		}],
		type: [{
			type: i0.Input,
			args: [{
				isSignal: true,
				alias: "type",
				required: false
			}]
		}],
		ariaLabel: [{
			type: i0.Input,
			args: [{
				isSignal: true,
				alias: "ariaLabel",
				required: false
			}]
		}],
		ariaExpanded: [{
			type: i0.Input,
			args: [{
				isSignal: true,
				alias: "ariaExpanded",
				required: false
			}]
		}],
		ariaPressed: [{
			type: i0.Input,
			args: [{
				isSignal: true,
				alias: "ariaPressed",
				required: false
			}]
		}],
		ariaControls: [{
			type: i0.Input,
			args: [{
				isSignal: true,
				alias: "ariaControls",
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
		}],
		clicked: [{
			type: i0.Output,
			args: ["clicked"]
		}]
	}
});
export { tumAetUiButtonClasses as n, TumAetUiButtonComponent as t };

//# sourceMappingURL=tumaet-ui-button.component-9ctr-s53.mjs.map