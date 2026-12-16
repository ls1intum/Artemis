import { t as OptionControl } from "./option-control-BeNHpT0d.mjs";
import { t as TumAetUiOverlayService } from "./tumaet-ui-overlay.service-Ip0kpAGg.mjs";
import { t as TumAetUiTranslatePipe } from "./tumaet-ui-translate.pipe-CijVwMvA.mjs";
import { t as TUM_AET_UI_FORM_FIELD } from "./tumaet-ui-form-field.token-DvLv3qGF.mjs";
import * as i0 from "@angular/core";
import { ChangeDetectionStrategy, Component, DestroyRef, Injector, TemplateRef, ViewContainerRef, computed, contentChild, effect, forwardRef, inject, input, output, signal, viewChild } from "@angular/core";
import { FaIconComponent } from "@fortawesome/angular-fontawesome";
import { faCheck, faChevronDown } from "@fortawesome/free-solid-svg-icons";
import { NG_VALUE_ACCESSOR } from "@angular/forms";
import { DOCUMENT, NgTemplateOutlet } from "@angular/common";
import { TemplatePortal } from "@angular/cdk/portal";
import { ListKeyManager } from "@angular/cdk/a11y";
const TRIGGER_SIZE = {
	small: "tumaet:min-h-8 tumaet:py-1 tumaet:ps-2.5 tumaet:text-sm",
	default: "tumaet:min-h-10 tumaet:py-1.5 tumaet:ps-3 tumaet:text-base",
	large: "tumaet:min-h-12 tumaet:py-2 tumaet:ps-3.5 tumaet:text-lg"
};
const MIN_PANEL_WIDTH_PX = 192;
let nextMultiSelectId = 0;
var TumAetUiMultiSelectComponent = class TumAetUiMultiSelectComponent extends OptionControl {
	overlayService = inject(TumAetUiOverlayService);
	viewContainerRef = inject(ViewContainerRef);
	destroyRef = inject(DestroyRef);
	document = inject(DOCUMENT);
	injector = inject(Injector);
	formField = inject(TUM_AET_UI_FORM_FIELD, { optional: true });
	size = input(...ngDevMode ? [void 0, { debugName: "size" }] : /* istanbul ignore next */ []);
	variant = input("default", ...ngDevMode ? [{ debugName: "variant" }] : /* istanbul ignore next */ []);
	maxSelectedLabels = input(3, ...ngDevMode ? [{ debugName: "maxSelectedLabels" }] : /* istanbul ignore next */ []);
	inputId = input(...ngDevMode ? [void 0, { debugName: "inputId" }] : /* istanbul ignore next */ []);
	name = input(...ngDevMode ? [void 0, { debugName: "name" }] : /* istanbul ignore next */ []);
	ariaLabel = input(...ngDevMode ? [void 0, { debugName: "ariaLabel" }] : /* istanbul ignore next */ []);
	emptyMessage = input(...ngDevMode ? [void 0, { debugName: "emptyMessage" }] : /* istanbul ignore next */ []);
	selectionChange = output();
	optionTemplate = contentChild("option", ...ngDevMode ? [{ debugName: "optionTemplate" }] : /* istanbul ignore next */ []);
	selectedItemsTemplate = contentChild("selectedItems", ...ngDevMode ? [{ debugName: "selectedItemsTemplate" }] : /* istanbul ignore next */ []);
	faChevronDown = faChevronDown;
	faCheck = faCheck;
	fallbackInputId = `tumaet-ui-multi-select-${nextMultiSelectId++}`;
	resolvedInputId = computed(() => this.formField?.explicitControlId() ?? this.inputId() ?? this.formField?.labelTargetId() ?? this.fallbackInputId, ...ngDevMode ? [{ debugName: "resolvedInputId" }] : /* istanbul ignore next */ []);
	labelledBy = computed(() => this.ariaLabel() ? null : this.formField?.labelId() ?? null, ...ngDevMode ? [{ debugName: "labelledBy" }] : /* istanbul ignore next */ []);
	describedBy = computed(() => this.formField?.describedBy() ?? null, ...ngDevMode ? [{ debugName: "describedBy" }] : /* istanbul ignore next */ []);
	isInvalid = computed(() => this.formField?.invalid() ?? false, ...ngDevMode ? [{ debugName: "isInvalid" }] : /* istanbul ignore next */ []);
	listboxId = `tumaet-ui-multi-select-listbox-${nextMultiSelectId++}`;
	trigger = viewChild.required("trigger", ...ngDevMode ? [{ debugName: "trigger" }] : /* istanbul ignore next */ []);
	panel = viewChild.required("panel", {
		...ngDevMode ? { debugName: "panel" } : /* istanbul ignore next */ {},
		read: TemplateRef
	});
	overlayRef;
	isOpen = signal(false, ...ngDevMode ? [{ debugName: "isOpen" }] : /* istanbul ignore next */ []);
	activeIndex = signal(-1, ...ngDevMode ? [{ debugName: "activeIndex" }] : /* istanbul ignore next */ []);
	selectedValues = signal([], ...ngDevMode ? [{ debugName: "selectedValues" }] : /* istanbul ignore next */ []);
	disabledByForm = signal(false, ...ngDevMode ? [{ debugName: "disabledByForm" }] : /* istanbul ignore next */ []);
	onChangeCallback = () => {};
	onTouchedCallback = () => {};
	isDisabled = computed(() => this.disabled() || this.disabledByForm(), ...ngDevMode ? [{ debugName: "isDisabled" }] : /* istanbul ignore next */ []);
	selectedOptions = computed(() => this.options().filter((option) => this.isSelected(option)), ...ngDevMode ? [{ debugName: "selectedOptions" }] : /* istanbul ignore next */ []);
	hasSelection = computed(() => this.selectedOptions().length > 0, ...ngDevMode ? [{ debugName: "hasSelection" }] : /* istanbul ignore next */ []);
	summaryLabels = computed(() => this.selectedOptions().map((option) => this.label(option)), ...ngDevMode ? [{ debugName: "summaryLabels" }] : /* istanbul ignore next */ []);
	showCount = computed(() => this.summaryLabels().length > this.maxSelectedLabels(), ...ngDevMode ? [{ debugName: "showCount" }] : /* istanbul ignore next */ []);
	summaryText = computed(() => this.summaryLabels().join(", "), ...ngDevMode ? [{ debugName: "summaryText" }] : /* istanbul ignore next */ []);
	activeOptionId = computed(() => this.activeIndex() >= 0 ? this.optionId(this.activeIndex()) : void 0, ...ngDevMode ? [{ debugName: "activeOptionId" }] : /* istanbul ignore next */ []);
	triggerClasses = computed(() => this.buildTriggerClasses(), ...ngDevMode ? [{ debugName: "triggerClasses" }] : /* istanbul ignore next */ []);
	chevronClasses = computed(() => this.variant() === "outlined" && !this.isDisabled() ? "tumaet:text-accent" : "tumaet:text-muted", ...ngDevMode ? [{ debugName: "chevronClasses" }] : /* istanbul ignore next */ []);
	keyManagerOptions = computed(() => this.options().map((option) => ({ getLabel: () => this.label(option) })), ...ngDevMode ? [{ debugName: "keyManagerOptions" }] : /* istanbul ignore next */ []);
	keyManager = new ListKeyManager(this.keyManagerOptions, this.injector).withVerticalOrientation().withHomeAndEnd();
	constructor() {
		super();
		effect(() => {
			const ownId = this.inputId();
			if (ownId) this.formField?.adoptControlId(ownId);
		});
		this.destroyRef.onDestroy(() => {
			this.overlayRef?.dispose();
			this.keyManager.destroy();
		});
		this.keyManager.change.subscribe((index) => {
			this.activeIndex.set(index);
			this.scrollOptionIntoView(index);
		});
		effect(() => {
			if (this.isDisabled()) this.close();
		});
	}
	writeValue(value) {
		this.selectedValues.set(Array.isArray(value) ? value : []);
	}
	registerOnChange(fn) {
		this.onChangeCallback = fn;
	}
	registerOnTouched(fn) {
		this.onTouchedCallback = fn;
	}
	setDisabledState(isDisabled) {
		this.disabledByForm.set(isDisabled);
	}
	isSelected(option) {
		const value = this.resolveValue(option);
		return this.selectedValues().some((selected) => Object.is(selected, value));
	}
	optionId(index) {
		return `${this.listboxId}-option-${index}`;
	}
	toggle() {
		if (this.isDisabled()) return;
		if (this.isOpen()) this.close();
		else this.open();
	}
	open() {
		if (this.isOpen() || this.isDisabled()) return;
		const firstSelected = this.options().findIndex((option) => this.isSelected(option));
		const initialIndex = firstSelected >= 0 ? firstSelected : this.options().length > 0 ? 0 : -1;
		this.keyManager.setActiveItem(initialIndex);
		const origin = this.trigger();
		this.overlayRef = this.overlayService.createConnectedOverlay(origin, "bottom", {
			hasBackdrop: true,
			minWidthFromOrigin: true,
			minWidth: MIN_PANEL_WIDTH_PX
		});
		this.overlayRef.attach(new TemplatePortal(this.panel(), this.viewContainerRef));
		this.scrollOptionIntoView(initialIndex);
		this.overlayRef.backdropClick().subscribe(() => this.close());
		this.overlayRef.keydownEvents().subscribe((event) => {
			if (event.key === "Escape") this.close();
		});
		this.isOpen.set(true);
	}
	close(restoreFocus = true) {
		if (!this.isOpen()) return;
		this.overlayRef?.dispose();
		this.overlayRef = void 0;
		this.isOpen.set(false);
		this.onTouchedCallback();
		if (restoreFocus && !this.isDisabled()) this.trigger().nativeElement.focus();
	}
	onTriggerFocusOut(event) {
		const next = event.relatedTarget;
		const trigger = this.trigger().nativeElement;
		if (this.isOpen() || next instanceof Node && trigger.contains(next)) return;
		this.onTouchedCallback();
	}
	toggleOption(option) {
		const value = this.resolveValue(option);
		const next = this.isSelected(option) ? this.selectedValues().filter((selected) => !Object.is(selected, value)) : [...this.selectedValues(), value];
		this.selectedValues.set(next);
		this.onChangeCallback([...next]);
		this.selectionChange.emit([...next]);
	}
	setActive(index) {
		this.keyManager.setActiveItem(index);
	}
	onTriggerKeydown(event) {
		if (this.isDisabled() || event.target !== event.currentTarget) return;
		if (!this.isOpen()) {
			if ([
				"Enter",
				" ",
				"Spacebar",
				"ArrowDown",
				"ArrowUp"
			].includes(event.key)) {
				event.preventDefault();
				this.open();
			}
			return;
		}
		const count = this.options().length;
		switch (event.key) {
			case "Enter":
			case " ":
			case "Spacebar":
				event.preventDefault();
				if (this.activeIndex() >= 0 && this.activeIndex() < count) this.toggleOption(this.options()[this.activeIndex()]);
				break;
			case "Escape":
				this.close();
				break;
			case "Tab":
				this.close(false);
				break;
			default: this.keyManager.onKeydown(event);
		}
	}
	scrollOptionIntoView(index) {
		this.document.getElementById(this.optionId(index))?.scrollIntoView?.({ block: "nearest" });
	}
	buildTriggerClasses() {
		const base = "tumaet-ui-multi-select-trigger tumaet:box-border tumaet:flex tumaet:w-full tumaet:items-center tumaet:gap-2 tumaet:border tumaet:pe-10 tumaet:text-start tumaet:transition-colors";
		const size = TRIGGER_SIZE[this.size() ?? "default"];
		let state;
		if (this.isDisabled()) state = "tumaet:cursor-default tumaet:bg-disabled-background tumaet:text-disabled tumaet:border-control-border";
		else if (this.isInvalid()) state = "tumaet:cursor-pointer tumaet:bg-control-background tumaet:text-text tumaet:border-state-danger";
		else if (this.variant() === "outlined") state = "tumaet:cursor-pointer tumaet:bg-transparent tumaet:text-accent tumaet:border-primary";
		else if (this.isOpen()) state = "tumaet:cursor-pointer tumaet:bg-control-background tumaet:text-text tumaet:border-primary";
		else state = "tumaet:cursor-pointer tumaet:bg-control-background tumaet:text-text tumaet:border-control-border tumaet:hover:border-control-border-hover";
		return `${base} ${size} ${state}`;
	}
	optionClasses(index) {
		return `tumaet-ui-multi-select-option tumaet:flex tumaet:cursor-pointer tumaet:items-center tumaet:gap-2 tumaet:px-3 tumaet:py-2 tumaet:text-text tumaet:hover:bg-hover-background tumaet:hover:text-text-hover${this.activeIndex() === index ? " tumaet:bg-highlight-focus-background tumaet:text-highlight" : ""}`;
	}
	boxClasses(option) {
		return this.isSelected(option) ? "tumaet:bg-primary tumaet:border-primary tumaet:text-primary-contrast" : "tumaet:bg-control-background tumaet:border-control-border";
	}
	static ɵfac = i0.ɵɵngDeclareFactory({
		minVersion: "12.0.0",
		version: "22.3.2",
		ngImport: i0,
		type: TumAetUiMultiSelectComponent,
		deps: [],
		target: i0.ɵɵFactoryTarget.Component
	});
	static ɵcmp = i0.ɵɵngDeclareComponent({
		minVersion: "17.0.0",
		version: "22.3.2",
		type: TumAetUiMultiSelectComponent,
		isStandalone: true,
		selector: "tumaet-ui-multi-select",
		inputs: {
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
			maxSelectedLabels: {
				classPropertyName: "maxSelectedLabels",
				publicName: "maxSelectedLabels",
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
			emptyMessage: {
				classPropertyName: "emptyMessage",
				publicName: "emptyMessage",
				isSignal: true,
				isRequired: false,
				transformFunction: null
			}
		},
		outputs: { selectionChange: "selectionChange" },
		host: { classAttribute: "tumaet-ui-multi-select" },
		providers: [{
			provide: NG_VALUE_ACCESSOR,
			useExisting: forwardRef(() => TumAetUiMultiSelectComponent),
			multi: true
		}],
		queries: [{
			propertyName: "optionTemplate",
			first: true,
			predicate: ["option"],
			descendants: true,
			isSignal: true
		}, {
			propertyName: "selectedItemsTemplate",
			first: true,
			predicate: ["selectedItems"],
			descendants: true,
			isSignal: true
		}],
		viewQueries: [{
			propertyName: "trigger",
			first: true,
			predicate: ["trigger"],
			descendants: true,
			isSignal: true
		}, {
			propertyName: "panel",
			first: true,
			predicate: ["panel"],
			descendants: true,
			read: TemplateRef,
			isSignal: true
		}],
		usesInheritance: true,
		ngImport: i0,
		template: "<div class=\"tumaet:relative tumaet:inline-flex tumaet:w-full\">\n    <div\n        #trigger\n        [id]=\"resolvedInputId()\"\n        [class]=\"triggerClasses()\"\n        [attr.name]=\"name()\"\n        role=\"combobox\"\n        aria-haspopup=\"listbox\"\n        aria-autocomplete=\"none\"\n        [attr.aria-disabled]=\"isDisabled() ? 'true' : null\"\n        [attr.tabindex]=\"isDisabled() ? -1 : 0\"\n        [attr.aria-expanded]=\"isOpen() ? 'true' : 'false'\"\n        [attr.aria-controls]=\"isOpen() ? listboxId : null\"\n        [attr.aria-activedescendant]=\"isOpen() ? activeOptionId() : null\"\n        [attr.aria-label]=\"ariaLabel()\"\n        [attr.aria-labelledby]=\"labelledBy()\"\n        [attr.aria-describedby]=\"describedBy()\"\n        [attr.aria-invalid]=\"isInvalid() ? 'true' : null\"\n        [attr.aria-required]=\"required() ? 'true' : null\"\n        (click)=\"toggle()\"\n        (keydown)=\"onTriggerKeydown($event)\"\n        (focusout)=\"onTriggerFocusOut($event)\"\n    >\n        @if (selectedItemsTemplate(); as template) {\n            <ng-container [ngTemplateOutlet]=\"template\" [ngTemplateOutletContext]=\"{ $implicit: selectedOptions() }\" />\n            @if (!hasSelection() && placeholder()) {\n                <span class=\"tumaet:flex-1 tumaet:truncate tumaet:text-muted\">{{ placeholder() }}</span>\n            }\n        } @else if (!hasSelection()) {\n            <span class=\"tumaet:flex-1 tumaet:truncate tumaet:text-muted\">{{ placeholder() }}</span>\n        } @else if (showCount()) {\n            <span class=\"tumaet:flex-1 tumaet:truncate\">{{ 'tumAetUi.multiSelect.selected' | tumAetUiTranslate: { count: selectedOptions().length } }}</span>\n        } @else {\n            <span class=\"tumaet:flex-1 tumaet:truncate\">{{ summaryText() }}</span>\n        }\n    </div>\n    <span\n        class=\"tumaet:pointer-events-none tumaet:absolute tumaet:inset-y-0 tumaet:end-0 tumaet:flex tumaet:w-10 tumaet:items-center tumaet:justify-center\"\n        [class]=\"chevronClasses()\"\n    >\n        <fa-icon [icon]=\"faChevronDown\" />\n    </span>\n</div>\n\n<ng-template #panel>\n    <div\n        class=\"tumaet-ui-multi-select-panel tumaet:box-border tumaet:w-full tumaet:rounded-md tumaet:border tumaet:border-border tumaet:bg-overlay-background tumaet:text-text tumaet:shadow-md\"\n    >\n        <ul\n            [id]=\"listboxId\"\n            role=\"listbox\"\n            aria-multiselectable=\"true\"\n            [attr.aria-label]=\"ariaLabel()\"\n            class=\"tumaet:m-0 tumaet:flex tumaet:max-h-60 tumaet:list-none tumaet:flex-col tumaet:gap-0.5 tumaet:overflow-y-auto tumaet:p-1 tumaet:outline-none\"\n        >\n            @for (option of options(); track $index; let i = $index) {\n                <li\n                    [id]=\"optionId(i)\"\n                    role=\"option\"\n                    [attr.aria-selected]=\"isSelected(option) ? 'true' : 'false'\"\n                    [class]=\"optionClasses(i)\"\n                    tabindex=\"-1\"\n                    (mousedown)=\"$event.preventDefault()\"\n                    (click)=\"toggleOption(option)\"\n                    (keydown.enter)=\"toggleOption(option)\"\n                    (mouseenter)=\"setActive(i)\"\n                >\n                    <span\n                        class=\"tumaet:flex tumaet:size-4 tumaet:shrink-0 tumaet:items-center tumaet:justify-center tumaet:rounded-sm tumaet:border tumaet:text-xs\"\n                        [class]=\"boxClasses(option)\"\n                        aria-hidden=\"true\"\n                    >\n                        @if (isSelected(option)) {\n                            <fa-icon [icon]=\"faCheck\" />\n                        }\n                    </span>\n                    @if (optionTemplate(); as template) {\n                        <ng-container [ngTemplateOutlet]=\"template\" [ngTemplateOutletContext]=\"{ $implicit: option, selected: isSelected(option) }\" />\n                    } @else {\n                        <span class=\"tumaet:flex-1 tumaet:truncate\">{{ label(option) }}</span>\n                    }\n                </li>\n            } @empty {\n                <li role=\"option\" aria-selected=\"false\" aria-disabled=\"true\" class=\"tumaet:px-3 tumaet:py-2 tumaet:text-muted\">\n                    {{ emptyMessage() ?? ('tumAetUi.select.empty' | tumAetUiTranslate) }}\n                </li>\n            }\n        </ul>\n    </div>\n</ng-template>\n",
		styles: ["@layer tumaet-ui{:host{display:inline-flex;max-width:100%}.tumaet-ui-multi-select-trigger{border-radius:var(--tumaet-ui-radius-md)}.tumaet-ui-multi-select-trigger:focus-visible{outline:2px solid var(--tumaet-ui-focus-color);outline-offset:2px}}\n"],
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
				type: NgTemplateOutlet,
				selector: "[ngTemplateOutlet]",
				inputs: [
					"ngTemplateOutletContext",
					"ngTemplateOutlet",
					"ngTemplateOutletInjector"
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
	type: TumAetUiMultiSelectComponent,
	decorators: [{
		type: Component,
		args: [{
			selector: "tumaet-ui-multi-select",
			imports: [
				FaIconComponent,
				NgTemplateOutlet,
				TumAetUiTranslatePipe
			],
			host: { class: "tumaet-ui-multi-select" },
			providers: [{
				provide: NG_VALUE_ACCESSOR,
				useExisting: forwardRef(() => TumAetUiMultiSelectComponent),
				multi: true
			}],
			changeDetection: ChangeDetectionStrategy.OnPush,
			template: "<div class=\"tumaet:relative tumaet:inline-flex tumaet:w-full\">\n    <div\n        #trigger\n        [id]=\"resolvedInputId()\"\n        [class]=\"triggerClasses()\"\n        [attr.name]=\"name()\"\n        role=\"combobox\"\n        aria-haspopup=\"listbox\"\n        aria-autocomplete=\"none\"\n        [attr.aria-disabled]=\"isDisabled() ? 'true' : null\"\n        [attr.tabindex]=\"isDisabled() ? -1 : 0\"\n        [attr.aria-expanded]=\"isOpen() ? 'true' : 'false'\"\n        [attr.aria-controls]=\"isOpen() ? listboxId : null\"\n        [attr.aria-activedescendant]=\"isOpen() ? activeOptionId() : null\"\n        [attr.aria-label]=\"ariaLabel()\"\n        [attr.aria-labelledby]=\"labelledBy()\"\n        [attr.aria-describedby]=\"describedBy()\"\n        [attr.aria-invalid]=\"isInvalid() ? 'true' : null\"\n        [attr.aria-required]=\"required() ? 'true' : null\"\n        (click)=\"toggle()\"\n        (keydown)=\"onTriggerKeydown($event)\"\n        (focusout)=\"onTriggerFocusOut($event)\"\n    >\n        @if (selectedItemsTemplate(); as template) {\n            <ng-container [ngTemplateOutlet]=\"template\" [ngTemplateOutletContext]=\"{ $implicit: selectedOptions() }\" />\n            @if (!hasSelection() && placeholder()) {\n                <span class=\"tumaet:flex-1 tumaet:truncate tumaet:text-muted\">{{ placeholder() }}</span>\n            }\n        } @else if (!hasSelection()) {\n            <span class=\"tumaet:flex-1 tumaet:truncate tumaet:text-muted\">{{ placeholder() }}</span>\n        } @else if (showCount()) {\n            <span class=\"tumaet:flex-1 tumaet:truncate\">{{ 'tumAetUi.multiSelect.selected' | tumAetUiTranslate: { count: selectedOptions().length } }}</span>\n        } @else {\n            <span class=\"tumaet:flex-1 tumaet:truncate\">{{ summaryText() }}</span>\n        }\n    </div>\n    <span\n        class=\"tumaet:pointer-events-none tumaet:absolute tumaet:inset-y-0 tumaet:end-0 tumaet:flex tumaet:w-10 tumaet:items-center tumaet:justify-center\"\n        [class]=\"chevronClasses()\"\n    >\n        <fa-icon [icon]=\"faChevronDown\" />\n    </span>\n</div>\n\n<ng-template #panel>\n    <div\n        class=\"tumaet-ui-multi-select-panel tumaet:box-border tumaet:w-full tumaet:rounded-md tumaet:border tumaet:border-border tumaet:bg-overlay-background tumaet:text-text tumaet:shadow-md\"\n    >\n        <ul\n            [id]=\"listboxId\"\n            role=\"listbox\"\n            aria-multiselectable=\"true\"\n            [attr.aria-label]=\"ariaLabel()\"\n            class=\"tumaet:m-0 tumaet:flex tumaet:max-h-60 tumaet:list-none tumaet:flex-col tumaet:gap-0.5 tumaet:overflow-y-auto tumaet:p-1 tumaet:outline-none\"\n        >\n            @for (option of options(); track $index; let i = $index) {\n                <li\n                    [id]=\"optionId(i)\"\n                    role=\"option\"\n                    [attr.aria-selected]=\"isSelected(option) ? 'true' : 'false'\"\n                    [class]=\"optionClasses(i)\"\n                    tabindex=\"-1\"\n                    (mousedown)=\"$event.preventDefault()\"\n                    (click)=\"toggleOption(option)\"\n                    (keydown.enter)=\"toggleOption(option)\"\n                    (mouseenter)=\"setActive(i)\"\n                >\n                    <span\n                        class=\"tumaet:flex tumaet:size-4 tumaet:shrink-0 tumaet:items-center tumaet:justify-center tumaet:rounded-sm tumaet:border tumaet:text-xs\"\n                        [class]=\"boxClasses(option)\"\n                        aria-hidden=\"true\"\n                    >\n                        @if (isSelected(option)) {\n                            <fa-icon [icon]=\"faCheck\" />\n                        }\n                    </span>\n                    @if (optionTemplate(); as template) {\n                        <ng-container [ngTemplateOutlet]=\"template\" [ngTemplateOutletContext]=\"{ $implicit: option, selected: isSelected(option) }\" />\n                    } @else {\n                        <span class=\"tumaet:flex-1 tumaet:truncate\">{{ label(option) }}</span>\n                    }\n                </li>\n            } @empty {\n                <li role=\"option\" aria-selected=\"false\" aria-disabled=\"true\" class=\"tumaet:px-3 tumaet:py-2 tumaet:text-muted\">\n                    {{ emptyMessage() ?? ('tumAetUi.select.empty' | tumAetUiTranslate) }}\n                </li>\n            }\n        </ul>\n    </div>\n</ng-template>\n",
			styles: ["@layer tumaet-ui{:host{display:inline-flex;max-width:100%}.tumaet-ui-multi-select-trigger{border-radius:var(--tumaet-ui-radius-md)}.tumaet-ui-multi-select-trigger:focus-visible{outline:2px solid var(--tumaet-ui-focus-color);outline-offset:2px}}\n"]
		}]
	}],
	ctorParameters: () => [],
	propDecorators: {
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
		maxSelectedLabels: [{
			type: i0.Input,
			args: [{
				isSignal: true,
				alias: "maxSelectedLabels",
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
		emptyMessage: [{
			type: i0.Input,
			args: [{
				isSignal: true,
				alias: "emptyMessage",
				required: false
			}]
		}],
		selectionChange: [{
			type: i0.Output,
			args: ["selectionChange"]
		}],
		optionTemplate: [{
			type: i0.ContentChild,
			args: ["option", { isSignal: true }]
		}],
		selectedItemsTemplate: [{
			type: i0.ContentChild,
			args: ["selectedItems", { isSignal: true }]
		}],
		trigger: [{
			type: i0.ViewChild,
			args: ["trigger", { isSignal: true }]
		}],
		panel: [{
			type: i0.ViewChild,
			args: ["panel", {
				read: TemplateRef,
				isSignal: true
			}]
		}]
	}
});
export { TumAetUiMultiSelectComponent as t };

//# sourceMappingURL=multi-select-kuqP4FiH.mjs.map