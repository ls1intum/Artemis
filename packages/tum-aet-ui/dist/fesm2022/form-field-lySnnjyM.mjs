import { t as TUM_AET_UI_FORM_FIELD } from "./tumaet-ui-form-field.token-DvLv3qGF.mjs";
import * as i0 from "@angular/core";
import { ChangeDetectionStrategy, Component, booleanAttribute, computed, inject, input, signal } from "@angular/core";
import { DOCUMENT } from "@angular/common";
let nextFormFieldId = 0;
const LABELABLE_ELEMENTS = "button, input, meter, output, progress, select, textarea";
var TumAetUiFormFieldComponent = class TumAetUiFormFieldComponent {
	document = inject(DOCUMENT);
	label = input("", ...ngDevMode ? [{ debugName: "label" }] : /* istanbul ignore next */ []);
	controlId = input(...ngDevMode ? [void 0, { debugName: "controlId" }] : /* istanbul ignore next */ []);
	required = input(false, {
		...ngDevMode ? { debugName: "required" } : /* istanbul ignore next */ {},
		transform: booleanAttribute
	});
	hint = input(...ngDevMode ? [void 0, { debugName: "hint" }] : /* istanbul ignore next */ []);
	invalid = input(false, {
		...ngDevMode ? { debugName: "invalid" } : /* istanbul ignore next */ {},
		transform: booleanAttribute
	});
	error = input(...ngDevMode ? [void 0, { debugName: "error" }] : /* istanbul ignore next */ []);
	reportedControlId = signal(void 0, ...ngDevMode ? [{ debugName: "reportedControlId" }] : /* istanbul ignore next */ []);
	fieldId = nextFormFieldId++;
	generatedControlId = `tumaet-ui-form-field-${this.fieldId}-control`;
	hintId = `tumaet-ui-form-field-${this.fieldId}-hint`;
	errorId = `tumaet-ui-form-field-${this.fieldId}-error`;
	explicitControlId = this.controlId;
	labelId = signal(`tumaet-ui-form-field-${this.fieldId}-label`).asReadonly();
	labelTargetId = computed(() => this.controlId() ?? this.reportedControlId() ?? this.generatedControlId, ...ngDevMode ? [{ debugName: "labelTargetId" }] : /* istanbul ignore next */ []);
	adoptControlId(id) {
		this.reportedControlId.set(id);
	}
	onClick(event) {
		if (!(event.target instanceof Element) || event.target.closest(".tumaet-ui-form-field-label") === null) return;
		const target = this.document.getElementById(this.labelTargetId());
		if (target && !target.matches(LABELABLE_ELEMENTS)) target.focus();
	}
	showHint = computed(() => !!this.hint()?.trim() && !this.invalid(), ...ngDevMode ? [{ debugName: "showHint" }] : /* istanbul ignore next */ []);
	describedBy = computed(() => {
		if (this.invalid()) return this.errorId;
		return this.showHint() ? this.hintId : void 0;
	}, ...ngDevMode ? [{ debugName: "describedBy" }] : /* istanbul ignore next */ []);
	static ɵfac = i0.ɵɵngDeclareFactory({
		minVersion: "12.0.0",
		version: "22.3.2",
		ngImport: i0,
		type: TumAetUiFormFieldComponent,
		deps: [],
		target: i0.ɵɵFactoryTarget.Component
	});
	static ɵcmp = i0.ɵɵngDeclareComponent({
		minVersion: "17.0.0",
		version: "22.3.2",
		type: TumAetUiFormFieldComponent,
		isStandalone: true,
		selector: "tumaet-ui-form-field",
		inputs: {
			label: {
				classPropertyName: "label",
				publicName: "label",
				isSignal: true,
				isRequired: false,
				transformFunction: null
			},
			controlId: {
				classPropertyName: "controlId",
				publicName: "controlId",
				isSignal: true,
				isRequired: false,
				transformFunction: null
			},
			required: {
				classPropertyName: "required",
				publicName: "required",
				isSignal: true,
				isRequired: false,
				transformFunction: null
			},
			hint: {
				classPropertyName: "hint",
				publicName: "hint",
				isSignal: true,
				isRequired: false,
				transformFunction: null
			},
			invalid: {
				classPropertyName: "invalid",
				publicName: "invalid",
				isSignal: true,
				isRequired: false,
				transformFunction: null
			},
			error: {
				classPropertyName: "error",
				publicName: "error",
				isSignal: true,
				isRequired: false,
				transformFunction: null
			}
		},
		host: {
			listeners: { "click": "onClick($event)" },
			classAttribute: "tumaet-ui-form-field"
		},
		providers: [{
			provide: TUM_AET_UI_FORM_FIELD,
			useExisting: TumAetUiFormFieldComponent
		}],
		ngImport: i0,
		template: "<label [id]=\"labelId()\" class=\"tumaet-ui-form-field-label tumaet:flex tumaet:items-center tumaet:gap-1 tumaet:text-sm tumaet:font-medium tumaet:text-text\" [for]=\"labelTargetId()\">\n    {{ label() }}<ng-content select=\"[tumAetUiFormFieldLabel]\" />\n    @if (required()) {\n        <span class=\"tumaet-ui-form-field-required tumaet:text-state-danger\" aria-hidden=\"true\">*</span>\n    }\n</label>\n<div class=\"tumaet-ui-form-field-control\">\n    <ng-content />\n</div>\n@if (showHint()) {\n    <span [id]=\"hintId\" class=\"tumaet-ui-form-field-hint tumaet:text-sm tumaet:text-muted\">{{ hint() }}</span>\n}\n<div [id]=\"errorId\" class=\"tumaet-ui-form-field-error tumaet:text-sm tumaet:text-state-danger\" role=\"alert\" [hidden]=\"!invalid()\">\n    {{ error() }}<ng-content select=\"[tumAetUiFormFieldError]\" />\n</div>\n",
		styles: ["@layer tumaet-ui{:host{display:flex;flex-direction:column;gap:calc(var(--tumaet-ui-spacing) * 1.5)}.tumaet-ui-form-field-label{min-width:0}.tumaet-ui-form-field-control{display:flex;flex-direction:column;min-width:0}[hidden]{display:none}}\n"],
		changeDetection: i0.ChangeDetectionStrategy.OnPush
	});
};
i0.ɵɵngDeclareClassMetadata({
	minVersion: "12.0.0",
	version: "22.3.2",
	ngImport: i0,
	type: TumAetUiFormFieldComponent,
	decorators: [{
		type: Component,
		args: [{
			selector: "tumaet-ui-form-field",
			host: {
				class: "tumaet-ui-form-field",
				"(click)": "onClick($event)"
			},
			providers: [{
				provide: TUM_AET_UI_FORM_FIELD,
				useExisting: TumAetUiFormFieldComponent
			}],
			changeDetection: ChangeDetectionStrategy.OnPush,
			template: "<label [id]=\"labelId()\" class=\"tumaet-ui-form-field-label tumaet:flex tumaet:items-center tumaet:gap-1 tumaet:text-sm tumaet:font-medium tumaet:text-text\" [for]=\"labelTargetId()\">\n    {{ label() }}<ng-content select=\"[tumAetUiFormFieldLabel]\" />\n    @if (required()) {\n        <span class=\"tumaet-ui-form-field-required tumaet:text-state-danger\" aria-hidden=\"true\">*</span>\n    }\n</label>\n<div class=\"tumaet-ui-form-field-control\">\n    <ng-content />\n</div>\n@if (showHint()) {\n    <span [id]=\"hintId\" class=\"tumaet-ui-form-field-hint tumaet:text-sm tumaet:text-muted\">{{ hint() }}</span>\n}\n<div [id]=\"errorId\" class=\"tumaet-ui-form-field-error tumaet:text-sm tumaet:text-state-danger\" role=\"alert\" [hidden]=\"!invalid()\">\n    {{ error() }}<ng-content select=\"[tumAetUiFormFieldError]\" />\n</div>\n",
			styles: ["@layer tumaet-ui{:host{display:flex;flex-direction:column;gap:calc(var(--tumaet-ui-spacing) * 1.5)}.tumaet-ui-form-field-label{min-width:0}.tumaet-ui-form-field-control{display:flex;flex-direction:column;min-width:0}[hidden]{display:none}}\n"]
		}]
	}],
	propDecorators: {
		label: [{
			type: i0.Input,
			args: [{
				isSignal: true,
				alias: "label",
				required: false
			}]
		}],
		controlId: [{
			type: i0.Input,
			args: [{
				isSignal: true,
				alias: "controlId",
				required: false
			}]
		}],
		required: [{
			type: i0.Input,
			args: [{
				isSignal: true,
				alias: "required",
				required: false
			}]
		}],
		hint: [{
			type: i0.Input,
			args: [{
				isSignal: true,
				alias: "hint",
				required: false
			}]
		}],
		invalid: [{
			type: i0.Input,
			args: [{
				isSignal: true,
				alias: "invalid",
				required: false
			}]
		}],
		error: [{
			type: i0.Input,
			args: [{
				isSignal: true,
				alias: "error",
				required: false
			}]
		}]
	}
});
export { TumAetUiFormFieldComponent as t };

//# sourceMappingURL=form-field-lySnnjyM.mjs.map