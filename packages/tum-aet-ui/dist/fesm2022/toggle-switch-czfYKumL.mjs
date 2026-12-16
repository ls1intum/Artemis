import * as i0 from "@angular/core";
import { ChangeDetectionStrategy, Component, HostAttributeToken, booleanAttribute, computed, forwardRef, inject, input, output, signal, viewChild } from "@angular/core";
import { NG_VALUE_ACCESSOR } from "@angular/forms";
var TumAetUiToggleSwitchComponent = class TumAetUiToggleSwitchComponent {
	hostAriaLabel = inject(new HostAttributeToken("aria-label"), { optional: true });
	hostAriaLabelledBy = inject(new HostAttributeToken("aria-labelledby"), { optional: true });
	disabled = input(false, {
		...ngDevMode ? { debugName: "disabled" } : /* istanbul ignore next */ {},
		transform: booleanAttribute
	});
	inputId = input(...ngDevMode ? [void 0, { debugName: "inputId" }] : /* istanbul ignore next */ []);
	ariaLabel = input(...ngDevMode ? [void 0, { debugName: "ariaLabel" }] : /* istanbul ignore next */ []);
	ariaLabelledBy = input(...ngDevMode ? [void 0, { debugName: "ariaLabelledBy" }] : /* istanbul ignore next */ []);
	changed = output();
	checked = signal(false, ...ngDevMode ? [{ debugName: "checked" }] : /* istanbul ignore next */ []);
	nativeInput = viewChild("nativeInput", ...ngDevMode ? [{ debugName: "nativeInput" }] : /* istanbul ignore next */ []);
	cvaDisabled = signal(false, ...ngDevMode ? [{ debugName: "cvaDisabled" }] : /* istanbul ignore next */ []);
	effectiveDisabled = computed(() => this.disabled() || this.cvaDisabled(), ...ngDevMode ? [{ debugName: "effectiveDisabled" }] : /* istanbul ignore next */ []);
	effectiveAriaLabel = computed(() => this.ariaLabel() ?? this.hostAriaLabel, ...ngDevMode ? [{ debugName: "effectiveAriaLabel" }] : /* istanbul ignore next */ []);
	effectiveAriaLabelledBy = computed(() => this.ariaLabelledBy() ?? this.hostAriaLabelledBy, ...ngDevMode ? [{ debugName: "effectiveAriaLabelledBy" }] : /* istanbul ignore next */ []);
	onChange = () => {};
	onTouched = () => {};
	hostClasses = computed(() => {
		return `${this.checked() ? "tumaet:bg-primary" : "tumaet:bg-control-border"} ${this.effectiveDisabled() ? "tumaet:opacity-60" : ""}`.trim();
	}, ...ngDevMode ? [{ debugName: "hostClasses" }] : /* istanbul ignore next */ []);
	onInputChange(event) {
		const next = event.target.checked;
		this.checked.set(next);
		this.onChange(next);
		this.onTouched();
		this.changed.emit(next);
	}
	onInputBlur() {
		this.onTouched();
	}
	writeValue(value) {
		this.checked.set(!!value);
		const nativeInput = this.nativeInput()?.nativeElement;
		if (nativeInput) nativeInput.checked = !!value;
	}
	registerOnChange(fn) {
		this.onChange = fn;
	}
	registerOnTouched(fn) {
		this.onTouched = fn;
	}
	setDisabledState(isDisabled) {
		this.cvaDisabled.set(isDisabled);
	}
	static ɵfac = i0.ɵɵngDeclareFactory({
		minVersion: "12.0.0",
		version: "22.3.2",
		ngImport: i0,
		type: TumAetUiToggleSwitchComponent,
		deps: [],
		target: i0.ɵɵFactoryTarget.Component
	});
	static ɵcmp = i0.ɵɵngDeclareComponent({
		minVersion: "17.2.0",
		version: "22.3.2",
		type: TumAetUiToggleSwitchComponent,
		isStandalone: true,
		selector: "tumaet-ui-toggle-switch",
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
			ariaLabel: {
				classPropertyName: "ariaLabel",
				publicName: "ariaLabel",
				isSignal: true,
				isRequired: false,
				transformFunction: null
			},
			ariaLabelledBy: {
				classPropertyName: "ariaLabelledBy",
				publicName: "ariaLabelledBy",
				isSignal: true,
				isRequired: false,
				transformFunction: null
			}
		},
		outputs: { changed: "changed" },
		host: {
			properties: {
				"class": "hostClasses()",
				"attr.data-checked": "checked()",
				"attr.data-disabled": "effectiveDisabled() || null"
			},
			classAttribute: "tumaet-ui-toggle-switch"
		},
		providers: [{
			provide: NG_VALUE_ACCESSOR,
			useExisting: forwardRef(() => TumAetUiToggleSwitchComponent),
			multi: true
		}],
		viewQueries: [{
			propertyName: "nativeInput",
			first: true,
			predicate: ["nativeInput"],
			descendants: true,
			isSignal: true
		}],
		ngImport: i0,
		template: "<input\n    #nativeInput\n    type=\"checkbox\"\n    role=\"switch\"\n    class=\"tumaet-ui-toggle-switch-input\"\n    [id]=\"inputId()\"\n    [checked]=\"checked()\"\n    [disabled]=\"effectiveDisabled()\"\n    [attr.aria-label]=\"effectiveAriaLabel()\"\n    [attr.aria-labelledby]=\"effectiveAriaLabelledBy()\"\n    (change)=\"onInputChange($event)\"\n    (blur)=\"onInputBlur()\"\n/>\n<span class=\"tumaet-ui-toggle-switch-handle tumaet:bg-content-background\" aria-hidden=\"true\"></span>\n",
		styles: ["@layer tumaet-ui{:host{display:inline-block;position:relative;box-sizing:border-box;width:calc(var(--tumaet-ui-spacing) * 10);height:calc(var(--tumaet-ui-spacing) * 6);flex-shrink:0;border:1px solid transparent;border-radius:30px;cursor:pointer;vertical-align:middle;outline-color:transparent;transition:background-color .2s,border-color .2s,box-shadow .2s,outline-color .2s}:host([data-disabled=\"true\"]){cursor:default}:host(:has(.tumaet-ui-toggle-switch-input:focus-visible)){outline:2px solid var(--tumaet-ui-focus-color);outline-offset:2px}.tumaet-ui-toggle-switch-input{position:absolute;z-index:1;inset:0;width:100%;height:100%;margin:0;opacity:0;cursor:pointer}.tumaet-ui-toggle-switch-input:disabled{cursor:default}.tumaet-ui-toggle-switch-handle{position:absolute;top:50%;width:calc(var(--tumaet-ui-spacing) * 4);height:calc(var(--tumaet-ui-spacing) * 4);margin-block-start:calc(var(--tumaet-ui-spacing) * -2);inset-inline-start:var(--tumaet-ui-spacing);border-radius:50%;transition:background-color .2s,inset-inline-start .2s}:host([data-checked=\"true\"]) .tumaet-ui-toggle-switch-handle{inset-inline-start:calc(var(--tumaet-ui-spacing) * 5)}@media(prefers-reduced-motion:reduce){.tumaet-ui-toggle-switch-handle{transition-property:background-color}}@media(forced-colors:active){.tumaet-ui-toggle-switch-input{appearance:auto;opacity:1}.tumaet-ui-toggle-switch-handle{display:none}}}\n"],
		changeDetection: i0.ChangeDetectionStrategy.OnPush
	});
};
i0.ɵɵngDeclareClassMetadata({
	minVersion: "12.0.0",
	version: "22.3.2",
	ngImport: i0,
	type: TumAetUiToggleSwitchComponent,
	decorators: [{
		type: Component,
		args: [{
			selector: "tumaet-ui-toggle-switch",
			host: {
				class: "tumaet-ui-toggle-switch",
				"[class]": "hostClasses()",
				"[attr.data-checked]": "checked()",
				"[attr.data-disabled]": "effectiveDisabled() || null"
			},
			providers: [{
				provide: NG_VALUE_ACCESSOR,
				useExisting: forwardRef(() => TumAetUiToggleSwitchComponent),
				multi: true
			}],
			changeDetection: ChangeDetectionStrategy.OnPush,
			template: "<input\n    #nativeInput\n    type=\"checkbox\"\n    role=\"switch\"\n    class=\"tumaet-ui-toggle-switch-input\"\n    [id]=\"inputId()\"\n    [checked]=\"checked()\"\n    [disabled]=\"effectiveDisabled()\"\n    [attr.aria-label]=\"effectiveAriaLabel()\"\n    [attr.aria-labelledby]=\"effectiveAriaLabelledBy()\"\n    (change)=\"onInputChange($event)\"\n    (blur)=\"onInputBlur()\"\n/>\n<span class=\"tumaet-ui-toggle-switch-handle tumaet:bg-content-background\" aria-hidden=\"true\"></span>\n",
			styles: ["@layer tumaet-ui{:host{display:inline-block;position:relative;box-sizing:border-box;width:calc(var(--tumaet-ui-spacing) * 10);height:calc(var(--tumaet-ui-spacing) * 6);flex-shrink:0;border:1px solid transparent;border-radius:30px;cursor:pointer;vertical-align:middle;outline-color:transparent;transition:background-color .2s,border-color .2s,box-shadow .2s,outline-color .2s}:host([data-disabled=\"true\"]){cursor:default}:host(:has(.tumaet-ui-toggle-switch-input:focus-visible)){outline:2px solid var(--tumaet-ui-focus-color);outline-offset:2px}.tumaet-ui-toggle-switch-input{position:absolute;z-index:1;inset:0;width:100%;height:100%;margin:0;opacity:0;cursor:pointer}.tumaet-ui-toggle-switch-input:disabled{cursor:default}.tumaet-ui-toggle-switch-handle{position:absolute;top:50%;width:calc(var(--tumaet-ui-spacing) * 4);height:calc(var(--tumaet-ui-spacing) * 4);margin-block-start:calc(var(--tumaet-ui-spacing) * -2);inset-inline-start:var(--tumaet-ui-spacing);border-radius:50%;transition:background-color .2s,inset-inline-start .2s}:host([data-checked=\"true\"]) .tumaet-ui-toggle-switch-handle{inset-inline-start:calc(var(--tumaet-ui-spacing) * 5)}@media(prefers-reduced-motion:reduce){.tumaet-ui-toggle-switch-handle{transition-property:background-color}}@media(forced-colors:active){.tumaet-ui-toggle-switch-input{appearance:auto;opacity:1}.tumaet-ui-toggle-switch-handle{display:none}}}\n"]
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
		ariaLabel: [{
			type: i0.Input,
			args: [{
				isSignal: true,
				alias: "ariaLabel",
				required: false
			}]
		}],
		ariaLabelledBy: [{
			type: i0.Input,
			args: [{
				isSignal: true,
				alias: "ariaLabelledBy",
				required: false
			}]
		}],
		changed: [{
			type: i0.Output,
			args: ["changed"]
		}],
		nativeInput: [{
			type: i0.ViewChild,
			args: ["nativeInput", { isSignal: true }]
		}]
	}
});
export { TumAetUiToggleSwitchComponent as t };

//# sourceMappingURL=toggle-switch-czfYKumL.mjs.map