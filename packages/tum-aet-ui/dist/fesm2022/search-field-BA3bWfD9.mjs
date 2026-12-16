import { t as TumAetUiInputDirective } from "./tumaet-ui-input.directive-BMdoTy0R.mjs";
import { t as TumAetUiTranslatePipe } from "./tumaet-ui-translate.pipe-CijVwMvA.mjs";
import * as i0 from "@angular/core";
import { ChangeDetectionStrategy, Component, booleanAttribute, computed, input, model, viewChild } from "@angular/core";
import { FaIconComponent } from "@fortawesome/angular-fontawesome";
import { faMagnifyingGlass, faXmark } from "@fortawesome/free-solid-svg-icons";
var TumAetUiSearchFieldComponent = class TumAetUiSearchFieldComponent {
	value = model("", ...ngDevMode ? [{ debugName: "value" }] : /* istanbul ignore next */ []);
	placeholder = input("tumAetUi.searchField.placeholder", ...ngDevMode ? [{ debugName: "placeholder" }] : /* istanbul ignore next */ []);
	ariaLabel = input(void 0, ...ngDevMode ? [{ debugName: "ariaLabel" }] : /* istanbul ignore next */ []);
	disabled = input(false, {
		...ngDevMode ? { debugName: "disabled" } : /* istanbul ignore next */ {},
		transform: booleanAttribute
	});
	size = input(void 0, ...ngDevMode ? [{ debugName: "size" }] : /* istanbul ignore next */ []);
	faMagnifyingGlass = faMagnifyingGlass;
	faXmark = faXmark;
	accessibleNameKey = computed(() => this.ariaLabel() ?? this.placeholder(), ...ngDevMode ? [{ debugName: "accessibleNameKey" }] : /* istanbul ignore next */ []);
	inputElement = viewChild.required("searchInput", ...ngDevMode ? [{ debugName: "inputElement" }] : /* istanbul ignore next */ []);
	onInput(term) {
		this.value.set(term);
	}
	clear() {
		this.value.set("");
		this.inputElement().nativeElement.focus();
	}
	static ɵfac = i0.ɵɵngDeclareFactory({
		minVersion: "12.0.0",
		version: "22.3.2",
		ngImport: i0,
		type: TumAetUiSearchFieldComponent,
		deps: [],
		target: i0.ɵɵFactoryTarget.Component
	});
	static ɵcmp = i0.ɵɵngDeclareComponent({
		minVersion: "17.0.0",
		version: "22.3.2",
		type: TumAetUiSearchFieldComponent,
		isStandalone: true,
		selector: "tumaet-ui-search-field",
		inputs: {
			value: {
				classPropertyName: "value",
				publicName: "value",
				isSignal: true,
				isRequired: false,
				transformFunction: null
			},
			placeholder: {
				classPropertyName: "placeholder",
				publicName: "placeholder",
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
			disabled: {
				classPropertyName: "disabled",
				publicName: "disabled",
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
			}
		},
		outputs: { value: "valueChange" },
		host: { classAttribute: "tumaet-ui-search-field" },
		viewQueries: [{
			propertyName: "inputElement",
			first: true,
			predicate: ["searchInput"],
			descendants: true,
			isSignal: true
		}],
		ngImport: i0,
		template: "<fa-icon [icon]=\"faMagnifyingGlass\" class=\"tumaet-ui-search-field-icon tumaet:text-muted\" aria-hidden=\"true\" />\n\n<input\n    #searchInput\n    tumAetUiInput\n    type=\"search\"\n    [tumAetUiInputSize]=\"size()\"\n    [value]=\"value()\"\n    [disabled]=\"disabled()\"\n    [placeholder]=\"placeholder() | tumAetUiTranslate\"\n    [attr.aria-label]=\"accessibleNameKey() | tumAetUiTranslate\"\n    (input)=\"onInput(searchInput.value)\"\n/>\n\n@if (value()) {\n    <button\n        type=\"button\"\n        class=\"tumaet-ui-search-field-clear tumaet:cursor-pointer tumaet:appearance-none tumaet:border-0 tumaet:bg-transparent tumaet:p-0 tumaet:text-muted tumaet:hover:text-text\"\n        [disabled]=\"disabled()\"\n        [attr.aria-label]=\"'tumAetUi.searchField.clear' | tumAetUiTranslate\"\n        (click)=\"clear()\"\n    >\n        <fa-icon [icon]=\"faXmark\" />\n    </button>\n}\n",
		styles: ["@layer tumaet-ui{:host{position:relative;display:block}.tumaet-ui-search-field-icon,.tumaet-ui-search-field-clear{position:absolute;top:50%;transform:translateY(-50%);line-height:1;z-index:1}.tumaet-ui-search-field-icon{inset-inline-start:calc(var(--tumaet-ui-spacing) * 3);pointer-events:none}.tumaet-ui-search-field-clear{inset-inline-end:calc(var(--tumaet-ui-spacing) * 2.5)}.tumaet-ui-input{width:100%;padding-inline-start:calc(var(--tumaet-ui-spacing) * 10);padding-inline-end:calc(var(--tumaet-ui-spacing) * 8)}.tumaet-ui-input::-webkit-search-cancel-button{display:none}}\n"],
		dependencies: [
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
			},
			{
				kind: "directive",
				type: TumAetUiInputDirective,
				selector: "input[tumAetUiInput], textarea[tumAetUiInput], textarea[tumAetUiTextarea]",
				inputs: [
					"tumAetUiInputSize",
					"tumAetUiInputInvalid",
					"tumAetUiInputId",
					"tumAetUiInputDescribedBy"
				]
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
	type: TumAetUiSearchFieldComponent,
	decorators: [{
		type: Component,
		args: [{
			selector: "tumaet-ui-search-field",
			imports: [
				FaIconComponent,
				TumAetUiInputDirective,
				TumAetUiTranslatePipe
			],
			host: { class: "tumaet-ui-search-field" },
			changeDetection: ChangeDetectionStrategy.OnPush,
			template: "<fa-icon [icon]=\"faMagnifyingGlass\" class=\"tumaet-ui-search-field-icon tumaet:text-muted\" aria-hidden=\"true\" />\n\n<input\n    #searchInput\n    tumAetUiInput\n    type=\"search\"\n    [tumAetUiInputSize]=\"size()\"\n    [value]=\"value()\"\n    [disabled]=\"disabled()\"\n    [placeholder]=\"placeholder() | tumAetUiTranslate\"\n    [attr.aria-label]=\"accessibleNameKey() | tumAetUiTranslate\"\n    (input)=\"onInput(searchInput.value)\"\n/>\n\n@if (value()) {\n    <button\n        type=\"button\"\n        class=\"tumaet-ui-search-field-clear tumaet:cursor-pointer tumaet:appearance-none tumaet:border-0 tumaet:bg-transparent tumaet:p-0 tumaet:text-muted tumaet:hover:text-text\"\n        [disabled]=\"disabled()\"\n        [attr.aria-label]=\"'tumAetUi.searchField.clear' | tumAetUiTranslate\"\n        (click)=\"clear()\"\n    >\n        <fa-icon [icon]=\"faXmark\" />\n    </button>\n}\n",
			styles: ["@layer tumaet-ui{:host{position:relative;display:block}.tumaet-ui-search-field-icon,.tumaet-ui-search-field-clear{position:absolute;top:50%;transform:translateY(-50%);line-height:1;z-index:1}.tumaet-ui-search-field-icon{inset-inline-start:calc(var(--tumaet-ui-spacing) * 3);pointer-events:none}.tumaet-ui-search-field-clear{inset-inline-end:calc(var(--tumaet-ui-spacing) * 2.5)}.tumaet-ui-input{width:100%;padding-inline-start:calc(var(--tumaet-ui-spacing) * 10);padding-inline-end:calc(var(--tumaet-ui-spacing) * 8)}.tumaet-ui-input::-webkit-search-cancel-button{display:none}}\n"]
		}]
	}],
	propDecorators: {
		value: [{
			type: i0.Input,
			args: [{
				isSignal: true,
				alias: "value",
				required: false
			}]
		}, {
			type: i0.Output,
			args: ["valueChange"]
		}],
		placeholder: [{
			type: i0.Input,
			args: [{
				isSignal: true,
				alias: "placeholder",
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
		disabled: [{
			type: i0.Input,
			args: [{
				isSignal: true,
				alias: "disabled",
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
		inputElement: [{
			type: i0.ViewChild,
			args: ["searchInput", { isSignal: true }]
		}]
	}
});
export { TumAetUiSearchFieldComponent as t };

//# sourceMappingURL=search-field-BA3bWfD9.mjs.map