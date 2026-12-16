import { t as TumAetUiTranslatePipe } from "./tumaet-ui-translate.pipe-CijVwMvA.mjs";
import * as i0 from "@angular/core";
import { ChangeDetectionStrategy, Component, booleanAttribute, computed, input, output } from "@angular/core";
import { FaIconComponent } from "@fortawesome/angular-fontawesome";
import { faXmark } from "@fortawesome/free-solid-svg-icons";
var TumAetUiChipComponent = class TumAetUiChipComponent {
	label = input(...ngDevMode ? [void 0, { debugName: "label" }] : /* istanbul ignore next */ []);
	removable = input(false, {
		...ngDevMode ? { debugName: "removable" } : /* istanbul ignore next */ {},
		transform: booleanAttribute
	});
	size = input(...ngDevMode ? [void 0, { debugName: "size" }] : /* istanbul ignore next */ []);
	removeAriaLabel = input(...ngDevMode ? [void 0, { debugName: "removeAriaLabel" }] : /* istanbul ignore next */ []);
	removed = output();
	faXmark = faXmark;
	chipClasses = computed(() => {
		const small = this.size() === "small";
		return `tumaet:inline-flex tumaet:min-w-0 tumaet:max-w-full tumaet:items-center tumaet:rounded-2xl tumaet:bg-hover-background tumaet:text-text ${small ? "tumaet:gap-1 tumaet:text-sm" : "tumaet:gap-2 tumaet:text-base"} ${small ? this.removable() ? "tumaet:py-1 tumaet:ps-2 tumaet:pe-1" : "tumaet:px-2 tumaet:py-1" : this.removable() ? "tumaet:py-2 tumaet:ps-3 tumaet:pe-2" : "tumaet:px-3 tumaet:py-2"}`;
	}, ...ngDevMode ? [{ debugName: "chipClasses" }] : /* istanbul ignore next */ []);
	remove(event) {
		this.removed.emit(event);
	}
	onRemoveKeydown(event) {
		if (event.key === "Backspace" || event.key === "Delete") {
			event.preventDefault();
			this.remove(event);
		}
	}
	static ɵfac = i0.ɵɵngDeclareFactory({
		minVersion: "12.0.0",
		version: "22.3.2",
		ngImport: i0,
		type: TumAetUiChipComponent,
		deps: [],
		target: i0.ɵɵFactoryTarget.Component
	});
	static ɵcmp = i0.ɵɵngDeclareComponent({
		minVersion: "17.0.0",
		version: "22.3.2",
		type: TumAetUiChipComponent,
		isStandalone: true,
		selector: "tumaet-ui-chip",
		inputs: {
			label: {
				classPropertyName: "label",
				publicName: "label",
				isSignal: true,
				isRequired: false,
				transformFunction: null
			},
			removable: {
				classPropertyName: "removable",
				publicName: "removable",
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
			removeAriaLabel: {
				classPropertyName: "removeAriaLabel",
				publicName: "removeAriaLabel",
				isSignal: true,
				isRequired: false,
				transformFunction: null
			}
		},
		outputs: { removed: "removed" },
		ngImport: i0,
		template: "<span [class]=\"chipClasses()\">\n    @if (label(); as chipLabel) {\n        <span class=\"tumaet-ui-chip-label tumaet:min-w-0 tumaet:truncate\">{{ chipLabel }}</span>\n    } @else {\n        <span class=\"tumaet-ui-chip-label tumaet:min-w-0 tumaet:truncate\"><ng-content /></span>\n    }\n    @if (removable()) {\n        <button\n            type=\"button\"\n            class=\"tumaet-ui-chip-remove tumaet:inline-flex tumaet:shrink-0 tumaet:cursor-pointer tumaet:appearance-none tumaet:items-center tumaet:justify-center tumaet:border-0 tumaet:bg-transparent tumaet:p-0 tumaet:leading-none tumaet:text-inherit\"\n            [attr.aria-label]=\"removeAriaLabel() ?? ('tumAetUi.chip.remove' | tumAetUiTranslate)\"\n            (click)=\"remove($event)\"\n            (keydown)=\"onRemoveKeydown($event)\"\n        >\n            <fa-icon [icon]=\"faXmark\" />\n        </button>\n    }\n</span>\n",
		styles: ["@layer tumaet-ui{:host{display:inline-flex;max-width:100%}.tumaet-ui-chip-remove{border-radius:50%}.tumaet-ui-chip-remove:focus-visible{outline:2px solid var(--tumaet-ui-focus-color);outline-offset:1px}}\n"],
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
	type: TumAetUiChipComponent,
	decorators: [{
		type: Component,
		args: [{
			selector: "tumaet-ui-chip",
			imports: [FaIconComponent, TumAetUiTranslatePipe],
			changeDetection: ChangeDetectionStrategy.OnPush,
			template: "<span [class]=\"chipClasses()\">\n    @if (label(); as chipLabel) {\n        <span class=\"tumaet-ui-chip-label tumaet:min-w-0 tumaet:truncate\">{{ chipLabel }}</span>\n    } @else {\n        <span class=\"tumaet-ui-chip-label tumaet:min-w-0 tumaet:truncate\"><ng-content /></span>\n    }\n    @if (removable()) {\n        <button\n            type=\"button\"\n            class=\"tumaet-ui-chip-remove tumaet:inline-flex tumaet:shrink-0 tumaet:cursor-pointer tumaet:appearance-none tumaet:items-center tumaet:justify-center tumaet:border-0 tumaet:bg-transparent tumaet:p-0 tumaet:leading-none tumaet:text-inherit\"\n            [attr.aria-label]=\"removeAriaLabel() ?? ('tumAetUi.chip.remove' | tumAetUiTranslate)\"\n            (click)=\"remove($event)\"\n            (keydown)=\"onRemoveKeydown($event)\"\n        >\n            <fa-icon [icon]=\"faXmark\" />\n        </button>\n    }\n</span>\n",
			styles: ["@layer tumaet-ui{:host{display:inline-flex;max-width:100%}.tumaet-ui-chip-remove{border-radius:50%}.tumaet-ui-chip-remove:focus-visible{outline:2px solid var(--tumaet-ui-focus-color);outline-offset:1px}}\n"]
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
		removable: [{
			type: i0.Input,
			args: [{
				isSignal: true,
				alias: "removable",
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
		removeAriaLabel: [{
			type: i0.Input,
			args: [{
				isSignal: true,
				alias: "removeAriaLabel",
				required: false
			}]
		}],
		removed: [{
			type: i0.Output,
			args: ["removed"]
		}]
	}
});
export { TumAetUiChipComponent as t };

//# sourceMappingURL=tumaet-ui-chip.component-oZdevcbf.mjs.map