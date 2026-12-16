import * as i0 from "@angular/core";
import { ChangeDetectionStrategy, Component, booleanAttribute, computed, forwardRef, input, model, output, signal } from "@angular/core";
import { FaIconComponent } from "@fortawesome/angular-fontawesome";
import { faCheck, faMinus } from "@fortawesome/free-solid-svg-icons";
import { NG_VALUE_ACCESSOR } from "@angular/forms";
var TumAetUiCheckboxComponent = class TumAetUiCheckboxComponent {
	disabled = input(false, {
		...ngDevMode ? { debugName: "disabled" } : /* istanbul ignore next */ {},
		transform: booleanAttribute
	});
	inputId = input(...ngDevMode ? [void 0, { debugName: "inputId" }] : /* istanbul ignore next */ []);
	name = input(...ngDevMode ? [void 0, { debugName: "name" }] : /* istanbul ignore next */ []);
	ariaLabel = input(...ngDevMode ? [void 0, { debugName: "ariaLabel" }] : /* istanbul ignore next */ []);
	ariaDescribedBy = input(...ngDevMode ? [void 0, { debugName: "ariaDescribedBy" }] : /* istanbul ignore next */ []);
	checked = model(false, ...ngDevMode ? [{ debugName: "checked" }] : /* istanbul ignore next */ []);
	indeterminate = input(false, {
		...ngDevMode ? { debugName: "indeterminate" } : /* istanbul ignore next */ {},
		transform: booleanAttribute
	});
	changed = output();
	faCheck = faCheck;
	faMinus = faMinus;
	showDash = computed(() => this.indeterminate(), ...ngDevMode ? [{ debugName: "showDash" }] : /* istanbul ignore next */ []);
	showTick = computed(() => this.checked() && !this.indeterminate(), ...ngDevMode ? [{ debugName: "showTick" }] : /* istanbul ignore next */ []);
	cvaDisabled = signal(false, ...ngDevMode ? [{ debugName: "cvaDisabled" }] : /* istanbul ignore next */ []);
	isDisabled = computed(() => this.disabled() || this.cvaDisabled(), ...ngDevMode ? [{ debugName: "isDisabled" }] : /* istanbul ignore next */ []);
	boxClasses = computed(() => {
		if (this.isDisabled()) return "tumaet:bg-disabled-background tumaet:border-control-border";
		if (this.checked() || this.indeterminate()) return "tumaet:bg-primary tumaet:border-primary";
		return "tumaet:bg-control-background tumaet:border-control-border";
	}, ...ngDevMode ? [{ debugName: "boxClasses" }] : /* istanbul ignore next */ []);
	iconClasses = computed(() => this.isDisabled() ? "tumaet:text-disabled" : "tumaet:text-primary-contrast", ...ngDevMode ? [{ debugName: "iconClasses" }] : /* istanbul ignore next */ []);
	onModelChange = () => {};
	onModelTouched = () => {};
	onInputChange(event) {
		const newChecked = event.target.checked;
		this.checked.set(newChecked);
		this.onModelChange(newChecked);
		this.onModelTouched();
		this.changed.emit({
			originalEvent: event,
			checked: newChecked
		});
	}
	onBlur() {
		this.onModelTouched();
	}
	writeValue(value) {
		this.checked.set(!!value);
	}
	registerOnChange(fn) {
		this.onModelChange = fn;
	}
	registerOnTouched(fn) {
		this.onModelTouched = fn;
	}
	setDisabledState(isDisabled) {
		this.cvaDisabled.set(isDisabled);
	}
	static ɵfac = i0.ɵɵngDeclareFactory({
		minVersion: "12.0.0",
		version: "22.3.2",
		ngImport: i0,
		type: TumAetUiCheckboxComponent,
		deps: [],
		target: i0.ɵɵFactoryTarget.Component
	});
	static ɵcmp = i0.ɵɵngDeclareComponent({
		minVersion: "17.0.0",
		version: "22.3.2",
		type: TumAetUiCheckboxComponent,
		isStandalone: true,
		selector: "tumaet-ui-checkbox",
		inputs: {
			disabled: {
				classPropertyName: "disabled",
				publicName: "disabled",
				isSignal: true,
				isRequired: false,
				transformFunction: null
			},
			inputId: {
				classPropertyName: "inputId",
				publicName: "inputId",
				isSignal: true,
				isRequired: false,
				transformFunction: null
			},
			name: {
				classPropertyName: "name",
				publicName: "name",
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
			ariaDescribedBy: {
				classPropertyName: "ariaDescribedBy",
				publicName: "ariaDescribedBy",
				isSignal: true,
				isRequired: false,
				transformFunction: null
			},
			checked: {
				classPropertyName: "checked",
				publicName: "checked",
				isSignal: true,
				isRequired: false,
				transformFunction: null
			},
			indeterminate: {
				classPropertyName: "indeterminate",
				publicName: "indeterminate",
				isSignal: true,
				isRequired: false,
				transformFunction: null
			}
		},
		outputs: {
			checked: "checkedChange",
			changed: "changed"
		},
		host: { classAttribute: "tumaet-ui-checkbox" },
		providers: [{
			provide: NG_VALUE_ACCESSOR,
			useExisting: forwardRef(() => TumAetUiCheckboxComponent),
			multi: true
		}],
		ngImport: i0,
		template: "<input\n    type=\"checkbox\"\n    class=\"tumaet-ui-checkbox-input\"\n    [id]=\"inputId()\"\n    [attr.name]=\"name()\"\n    [checked]=\"checked()\"\n    [indeterminate]=\"indeterminate()\"\n    [disabled]=\"isDisabled()\"\n    [attr.aria-label]=\"ariaLabel()\"\n    [attr.aria-describedby]=\"ariaDescribedBy()\"\n    (change)=\"onInputChange($event)\"\n    (blur)=\"onBlur()\"\n/>\n<div class=\"tumaet-ui-checkbox-box\" [class]=\"boxClasses()\" aria-hidden=\"true\">\n    @if (showDash()) {\n        <fa-icon [icon]=\"faMinus\" class=\"tumaet-ui-checkbox-icon\" [class]=\"iconClasses()\" />\n    } @else if (showTick()) {\n        <fa-icon [icon]=\"faCheck\" class=\"tumaet-ui-checkbox-icon\" [class]=\"iconClasses()\" />\n    }\n</div>\n",
		styles: ["@layer tumaet-ui{:host{position:relative;display:inline-flex;width:calc(var(--tumaet-ui-spacing, .25rem) * 5);height:calc(var(--tumaet-ui-spacing, .25rem) * 5);flex:0 0 auto;vertical-align:bottom;-webkit-user-select:none;user-select:none}.tumaet-ui-checkbox-input{position:absolute;inset:0;width:100%;height:100%;margin:0;padding:0;z-index:1;opacity:0;cursor:pointer;appearance:none}.tumaet-ui-checkbox-input:disabled{cursor:default}.tumaet-ui-checkbox-box{box-sizing:border-box;position:relative;display:flex;align-items:center;justify-content:center;width:100%;height:100%;border-width:1px;border-style:solid;border-radius:var(--tumaet-ui-radius-sm);box-shadow:0 0 transparent,0 0 transparent,0 1px 2px color-mix(in srgb,var(--tumaet-ui-text-color) 5%,transparent);transition:background .2s,border-color .2s,box-shadow .2s,outline-color .2s}.tumaet-ui-checkbox-box:after{content:\"\";position:absolute;inset:0;border-radius:inherit;background-color:transparent;pointer-events:none;transition:background-color .15s ease}.tumaet-ui-checkbox-icon{font-size:var(--tumaet-ui-font-size-sm);line-height:1}:host:has(.tumaet-ui-checkbox-input:hover:not(:disabled)) .tumaet-ui-checkbox-box:after{background-color:color-mix(in srgb,var(--tumaet-ui-text-color) 5%,transparent)}:host:has(.tumaet-ui-checkbox-input:focus-visible) .tumaet-ui-checkbox-box{outline:2px solid var(--tumaet-ui-focus-color);outline-offset:2px}@media(forced-colors:active){.tumaet-ui-checkbox-input{appearance:auto;opacity:1}.tumaet-ui-checkbox-box{display:none}}}\n"],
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
	type: TumAetUiCheckboxComponent,
	decorators: [{
		type: Component,
		args: [{
			selector: "tumaet-ui-checkbox",
			imports: [FaIconComponent],
			host: { class: "tumaet-ui-checkbox" },
			providers: [{
				provide: NG_VALUE_ACCESSOR,
				useExisting: forwardRef(() => TumAetUiCheckboxComponent),
				multi: true
			}],
			changeDetection: ChangeDetectionStrategy.OnPush,
			template: "<input\n    type=\"checkbox\"\n    class=\"tumaet-ui-checkbox-input\"\n    [id]=\"inputId()\"\n    [attr.name]=\"name()\"\n    [checked]=\"checked()\"\n    [indeterminate]=\"indeterminate()\"\n    [disabled]=\"isDisabled()\"\n    [attr.aria-label]=\"ariaLabel()\"\n    [attr.aria-describedby]=\"ariaDescribedBy()\"\n    (change)=\"onInputChange($event)\"\n    (blur)=\"onBlur()\"\n/>\n<div class=\"tumaet-ui-checkbox-box\" [class]=\"boxClasses()\" aria-hidden=\"true\">\n    @if (showDash()) {\n        <fa-icon [icon]=\"faMinus\" class=\"tumaet-ui-checkbox-icon\" [class]=\"iconClasses()\" />\n    } @else if (showTick()) {\n        <fa-icon [icon]=\"faCheck\" class=\"tumaet-ui-checkbox-icon\" [class]=\"iconClasses()\" />\n    }\n</div>\n",
			styles: ["@layer tumaet-ui{:host{position:relative;display:inline-flex;width:calc(var(--tumaet-ui-spacing, .25rem) * 5);height:calc(var(--tumaet-ui-spacing, .25rem) * 5);flex:0 0 auto;vertical-align:bottom;-webkit-user-select:none;user-select:none}.tumaet-ui-checkbox-input{position:absolute;inset:0;width:100%;height:100%;margin:0;padding:0;z-index:1;opacity:0;cursor:pointer;appearance:none}.tumaet-ui-checkbox-input:disabled{cursor:default}.tumaet-ui-checkbox-box{box-sizing:border-box;position:relative;display:flex;align-items:center;justify-content:center;width:100%;height:100%;border-width:1px;border-style:solid;border-radius:var(--tumaet-ui-radius-sm);box-shadow:0 0 transparent,0 0 transparent,0 1px 2px color-mix(in srgb,var(--tumaet-ui-text-color) 5%,transparent);transition:background .2s,border-color .2s,box-shadow .2s,outline-color .2s}.tumaet-ui-checkbox-box:after{content:\"\";position:absolute;inset:0;border-radius:inherit;background-color:transparent;pointer-events:none;transition:background-color .15s ease}.tumaet-ui-checkbox-icon{font-size:var(--tumaet-ui-font-size-sm);line-height:1}:host:has(.tumaet-ui-checkbox-input:hover:not(:disabled)) .tumaet-ui-checkbox-box:after{background-color:color-mix(in srgb,var(--tumaet-ui-text-color) 5%,transparent)}:host:has(.tumaet-ui-checkbox-input:focus-visible) .tumaet-ui-checkbox-box{outline:2px solid var(--tumaet-ui-focus-color);outline-offset:2px}@media(forced-colors:active){.tumaet-ui-checkbox-input{appearance:auto;opacity:1}.tumaet-ui-checkbox-box{display:none}}}\n"]
		}]
	}],
	propDecorators: {
		disabled: [{
			type: i0.Input,
			args: [{
				isSignal: true,
				alias: "disabled",
				required: false
			}]
		}],
		inputId: [{
			type: i0.Input,
			args: [{
				isSignal: true,
				alias: "inputId",
				required: false
			}]
		}],
		name: [{
			type: i0.Input,
			args: [{
				isSignal: true,
				alias: "name",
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
		ariaDescribedBy: [{
			type: i0.Input,
			args: [{
				isSignal: true,
				alias: "ariaDescribedBy",
				required: false
			}]
		}],
		checked: [{
			type: i0.Input,
			args: [{
				isSignal: true,
				alias: "checked",
				required: false
			}]
		}, {
			type: i0.Output,
			args: ["checkedChange"]
		}],
		indeterminate: [{
			type: i0.Input,
			args: [{
				isSignal: true,
				alias: "indeterminate",
				required: false
			}]
		}],
		changed: [{
			type: i0.Output,
			args: ["changed"]
		}]
	}
});
export { TumAetUiCheckboxComponent as t };

//# sourceMappingURL=checkbox-DMAo2mXZ.mjs.map