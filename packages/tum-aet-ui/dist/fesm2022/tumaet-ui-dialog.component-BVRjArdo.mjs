import { t as TumAetUiTranslatePipe } from "./tumaet-ui-translate.pipe-CijVwMvA.mjs";
import * as i0 from "@angular/core";
import { ChangeDetectionStrategy, Component, TemplateRef, ViewContainerRef, booleanAttribute, computed, contentChild, effect, inject, input, model, output, viewChild } from "@angular/core";
import { FaIconComponent } from "@fortawesome/angular-fontawesome";
import { faXmark } from "@fortawesome/free-solid-svg-icons";
import { NgTemplateOutlet } from "@angular/common";
import { Overlay } from "@angular/cdk/overlay";
import { Dialog } from "@angular/cdk/dialog";
const DIALOG_SIZE_CLASSES = {
	small: "tumaet:w-[min(32rem,90dvw)]",
	medium: "tumaet:w-[min(48rem,90dvw)]",
	large: "tumaet:w-[min(72rem,90dvw)]",
	full: "tumaet:h-[90dvh] tumaet:w-[90dvw]"
};
let nextDialogId = 0;
let openDialogCount = 0;
let previousRootOverflow = "";
let previousRootPaddingRight = "";
function lockPageScroll() {
	if (openDialogCount++ > 0) return;
	const root = document.documentElement;
	previousRootOverflow = root.style.overflow;
	previousRootPaddingRight = root.style.paddingRight;
	const scrollbarWidth = window.innerWidth - root.clientWidth;
	root.style.overflow = "hidden";
	if (scrollbarWidth > 0) root.style.paddingRight = `${scrollbarWidth}px`;
}
function unlockPageScroll() {
	if (openDialogCount === 0 || --openDialogCount > 0) return;
	const root = document.documentElement;
	root.style.overflow = previousRootOverflow;
	root.style.paddingRight = previousRootPaddingRight;
}
var TumAetUiDialogComponent = class TumAetUiDialogComponent {
	dialog = inject(Dialog);
	overlay = inject(Overlay);
	viewContainerRef = inject(ViewContainerRef);
	visible = model(false, ...ngDevMode ? [{ debugName: "visible" }] : /* istanbul ignore next */ []);
	header = input(...ngDevMode ? [void 0, { debugName: "header" }] : /* istanbul ignore next */ []);
	showHeader = input(true, {
		...ngDevMode ? { debugName: "showHeader" } : /* istanbul ignore next */ {},
		transform: booleanAttribute
	});
	closable = input(true, {
		...ngDevMode ? { debugName: "closable" } : /* istanbul ignore next */ {},
		transform: booleanAttribute
	});
	closeOnEscape = input(true, {
		...ngDevMode ? { debugName: "closeOnEscape" } : /* istanbul ignore next */ {},
		transform: booleanAttribute
	});
	dismissableMask = input(false, {
		...ngDevMode ? { debugName: "dismissableMask" } : /* istanbul ignore next */ {},
		transform: booleanAttribute
	});
	size = input(...ngDevMode ? [void 0, { debugName: "size" }] : /* istanbul ignore next */ []);
	contentPadding = input("default", ...ngDevMode ? [{ debugName: "contentPadding" }] : /* istanbul ignore next */ []);
	ariaLabel = input(...ngDevMode ? [void 0, { debugName: "ariaLabel" }] : /* istanbul ignore next */ []);
	closeButtonAriaLabel = input(...ngDevMode ? [void 0, { debugName: "closeButtonAriaLabel" }] : /* istanbul ignore next */ []);
	role = input("dialog", ...ngDevMode ? [{ debugName: "role" }] : /* istanbul ignore next */ []);
	ariaDescribedBy = input(...ngDevMode ? [void 0, { debugName: "ariaDescribedBy" }] : /* istanbul ignore next */ []);
	autoFocus = input("first-tabbable", ...ngDevMode ? [{ debugName: "autoFocus" }] : /* istanbul ignore next */ []);
	shown = output();
	hidden = output();
	panel = viewChild.required("panel", {
		...ngDevMode ? { debugName: "panel" } : /* istanbul ignore next */ {},
		read: TemplateRef
	});
	headerTemplate = contentChild("header", {
		...ngDevMode ? { debugName: "headerTemplate" } : /* istanbul ignore next */ {},
		read: TemplateRef
	});
	footerTemplate = contentChild("footer", {
		...ngDevMode ? { debugName: "footerTemplate" } : /* istanbul ignore next */ {},
		read: TemplateRef
	});
	titleId = `tumaet-ui-dialog-title-${nextDialogId++}`;
	faXmark = faXmark;
	labelledBy = computed(() => this.showHeader() && (this.header()?.trim() || this.headerTemplate()) ? this.titleId : void 0, ...ngDevMode ? [{ debugName: "labelledBy" }] : /* istanbul ignore next */ []);
	sizeClasses = computed(() => {
		const size = this.size();
		return size ? DIALOG_SIZE_CLASSES[size] : "";
	}, ...ngDevMode ? [{ debugName: "sizeClasses" }] : /* istanbul ignore next */ []);
	dialogRef;
	visibilitySync = effect(() => {
		if (this.visible()) this.open();
		else this.dialogRef?.close();
	}, ...ngDevMode ? [{ debugName: "visibilitySync" }] : /* istanbul ignore next */ []);
	close() {
		this.visible.set(false);
	}
	open() {
		if (this.dialogRef) return;
		const ariaLabel = this.ariaLabel()?.trim();
		const labelledBy = this.labelledBy();
		if (!ariaLabel && !labelledBy) throw new Error("tumaet-ui-dialog requires a visible header, a header template, or ariaLabel");
		const ref = this.dialog.open(this.panel(), {
			panelClass: "tumaet-ui-overlay",
			viewContainerRef: this.viewContainerRef,
			scrollStrategy: this.overlay.scrollStrategies.noop(),
			hasBackdrop: true,
			backdropClass: "cdk-overlay-dark-backdrop",
			disableClose: true,
			ariaModal: true,
			role: this.role(),
			ariaLabel: ariaLabel ?? null,
			ariaLabelledBy: labelledBy ?? null,
			ariaDescribedBy: this.ariaDescribedBy() ?? null,
			restoreFocus: true,
			autoFocus: this.autoFocus()
		});
		this.dialogRef = ref;
		lockPageScroll();
		ref.backdropClick.subscribe(() => {
			if (this.dismissableMask()) this.close();
		});
		ref.keydownEvents.subscribe((event) => {
			if (event.key === "Escape" && this.closeOnEscape()) {
				event.preventDefault();
				this.close();
			}
		});
		ref.closed.subscribe(() => {
			unlockPageScroll();
			if (this.dialogRef !== ref) return;
			this.dialogRef = void 0;
			if (this.visible()) this.visible.set(false);
			this.hidden.emit();
		});
		this.shown.emit();
	}
	ngOnDestroy() {
		this.visibilitySync.destroy();
		const ref = this.dialogRef;
		this.dialogRef = void 0;
		ref?.close();
	}
	static ɵfac = i0.ɵɵngDeclareFactory({
		minVersion: "12.0.0",
		version: "22.3.2",
		ngImport: i0,
		type: TumAetUiDialogComponent,
		deps: [],
		target: i0.ɵɵFactoryTarget.Component
	});
	static ɵcmp = i0.ɵɵngDeclareComponent({
		minVersion: "17.0.0",
		version: "22.3.2",
		type: TumAetUiDialogComponent,
		isStandalone: true,
		selector: "tumaet-ui-dialog",
		inputs: {
			visible: {
				classPropertyName: "visible",
				publicName: "visible",
				isSignal: true,
				isRequired: false,
				transformFunction: null
			},
			header: {
				classPropertyName: "header",
				publicName: "header",
				isSignal: true,
				isRequired: false,
				transformFunction: null
			},
			showHeader: {
				classPropertyName: "showHeader",
				publicName: "showHeader",
				isSignal: true,
				isRequired: false,
				transformFunction: null
			},
			closable: {
				classPropertyName: "closable",
				publicName: "closable",
				isSignal: true,
				isRequired: false,
				transformFunction: null
			},
			closeOnEscape: {
				classPropertyName: "closeOnEscape",
				publicName: "closeOnEscape",
				isSignal: true,
				isRequired: false,
				transformFunction: null
			},
			dismissableMask: {
				classPropertyName: "dismissableMask",
				publicName: "dismissableMask",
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
			contentPadding: {
				classPropertyName: "contentPadding",
				publicName: "contentPadding",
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
			closeButtonAriaLabel: {
				classPropertyName: "closeButtonAriaLabel",
				publicName: "closeButtonAriaLabel",
				isSignal: true,
				isRequired: false,
				transformFunction: null
			},
			role: {
				classPropertyName: "role",
				publicName: "role",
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
			autoFocus: {
				classPropertyName: "autoFocus",
				publicName: "autoFocus",
				isSignal: true,
				isRequired: false,
				transformFunction: null
			}
		},
		outputs: {
			visible: "visibleChange",
			shown: "shown",
			hidden: "hidden"
		},
		queries: [{
			propertyName: "headerTemplate",
			first: true,
			predicate: ["header"],
			descendants: true,
			read: TemplateRef,
			isSignal: true
		}, {
			propertyName: "footerTemplate",
			first: true,
			predicate: ["footer"],
			descendants: true,
			read: TemplateRef,
			isSignal: true
		}],
		viewQueries: [{
			propertyName: "panel",
			first: true,
			predicate: ["panel"],
			descendants: true,
			read: TemplateRef,
			isSignal: true
		}],
		ngImport: i0,
		template: "<ng-template #panel>\n    <div\n        class=\"tumaet-ui-dialog tumaet:flex tumaet:max-h-[90dvh] tumaet:max-w-[90dvw] tumaet:flex-col tumaet:overflow-hidden tumaet:rounded-xl tumaet:border tumaet:border-border tumaet:bg-overlay-background tumaet:text-text tumaet:shadow-xl\"\n        [class]=\"sizeClasses()\"\n    >\n        @if (showHeader()) {\n            <div class=\"tumaet-ui-dialog-header tumaet:flex tumaet:shrink-0 tumaet:items-center tumaet:justify-between tumaet:gap-2 tumaet:p-4\">\n                <div [id]=\"titleId\" class=\"tumaet-ui-dialog-title tumaet:text-xl tumaet:font-semibold\">\n                    @if (headerTemplate(); as headerTpl) {\n                        <ng-container [ngTemplateOutlet]=\"headerTpl\" />\n                    } @else {\n                        {{ header() }}\n                    }\n                </div>\n                @if (closable()) {\n                    <button\n                        type=\"button\"\n                        class=\"tumaet-ui-dialog-close tumaet:inline-flex tumaet:h-8 tumaet:w-8 tumaet:shrink-0 tumaet:cursor-pointer tumaet:appearance-none tumaet:items-center tumaet:justify-center tumaet:rounded-full tumaet:border-0 tumaet:bg-transparent tumaet:text-muted tumaet:transition-colors tumaet:hover:bg-hover-background\"\n                        [attr.aria-label]=\"closeButtonAriaLabel() ?? ('tumAetUi.dialog.close' | tumAetUiTranslate)\"\n                        (click)=\"close()\"\n                    >\n                        <fa-icon [icon]=\"faXmark\" />\n                    </button>\n                }\n            </div>\n        }\n\n        <div\n            class=\"tumaet-ui-dialog-content tumaet:grow tumaet:overflow-y-auto\"\n            [class.tumaet:px-4]=\"contentPadding() === 'default'\"\n            [class.tumaet:pb-4]=\"contentPadding() === 'default'\"\n        >\n            <ng-content />\n        </div>\n\n        @if (footerTemplate(); as footerTpl) {\n            <div class=\"tumaet-ui-dialog-footer tumaet:flex tumaet:shrink-0 tumaet:justify-end tumaet:gap-2 tumaet:px-4 tumaet:pb-4\">\n                <ng-container [ngTemplateOutlet]=\"footerTpl\" />\n            </div>\n        }\n    </div>\n</ng-template>\n",
		dependencies: [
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
	type: TumAetUiDialogComponent,
	decorators: [{
		type: Component,
		args: [{
			selector: "tumaet-ui-dialog",
			imports: [
				NgTemplateOutlet,
				FaIconComponent,
				TumAetUiTranslatePipe
			],
			changeDetection: ChangeDetectionStrategy.OnPush,
			template: "<ng-template #panel>\n    <div\n        class=\"tumaet-ui-dialog tumaet:flex tumaet:max-h-[90dvh] tumaet:max-w-[90dvw] tumaet:flex-col tumaet:overflow-hidden tumaet:rounded-xl tumaet:border tumaet:border-border tumaet:bg-overlay-background tumaet:text-text tumaet:shadow-xl\"\n        [class]=\"sizeClasses()\"\n    >\n        @if (showHeader()) {\n            <div class=\"tumaet-ui-dialog-header tumaet:flex tumaet:shrink-0 tumaet:items-center tumaet:justify-between tumaet:gap-2 tumaet:p-4\">\n                <div [id]=\"titleId\" class=\"tumaet-ui-dialog-title tumaet:text-xl tumaet:font-semibold\">\n                    @if (headerTemplate(); as headerTpl) {\n                        <ng-container [ngTemplateOutlet]=\"headerTpl\" />\n                    } @else {\n                        {{ header() }}\n                    }\n                </div>\n                @if (closable()) {\n                    <button\n                        type=\"button\"\n                        class=\"tumaet-ui-dialog-close tumaet:inline-flex tumaet:h-8 tumaet:w-8 tumaet:shrink-0 tumaet:cursor-pointer tumaet:appearance-none tumaet:items-center tumaet:justify-center tumaet:rounded-full tumaet:border-0 tumaet:bg-transparent tumaet:text-muted tumaet:transition-colors tumaet:hover:bg-hover-background\"\n                        [attr.aria-label]=\"closeButtonAriaLabel() ?? ('tumAetUi.dialog.close' | tumAetUiTranslate)\"\n                        (click)=\"close()\"\n                    >\n                        <fa-icon [icon]=\"faXmark\" />\n                    </button>\n                }\n            </div>\n        }\n\n        <div\n            class=\"tumaet-ui-dialog-content tumaet:grow tumaet:overflow-y-auto\"\n            [class.tumaet:px-4]=\"contentPadding() === 'default'\"\n            [class.tumaet:pb-4]=\"contentPadding() === 'default'\"\n        >\n            <ng-content />\n        </div>\n\n        @if (footerTemplate(); as footerTpl) {\n            <div class=\"tumaet-ui-dialog-footer tumaet:flex tumaet:shrink-0 tumaet:justify-end tumaet:gap-2 tumaet:px-4 tumaet:pb-4\">\n                <ng-container [ngTemplateOutlet]=\"footerTpl\" />\n            </div>\n        }\n    </div>\n</ng-template>\n"
		}]
	}],
	propDecorators: {
		visible: [{
			type: i0.Input,
			args: [{
				isSignal: true,
				alias: "visible",
				required: false
			}]
		}, {
			type: i0.Output,
			args: ["visibleChange"]
		}],
		header: [{
			type: i0.Input,
			args: [{
				isSignal: true,
				alias: "header",
				required: false
			}]
		}],
		showHeader: [{
			type: i0.Input,
			args: [{
				isSignal: true,
				alias: "showHeader",
				required: false
			}]
		}],
		closable: [{
			type: i0.Input,
			args: [{
				isSignal: true,
				alias: "closable",
				required: false
			}]
		}],
		closeOnEscape: [{
			type: i0.Input,
			args: [{
				isSignal: true,
				alias: "closeOnEscape",
				required: false
			}]
		}],
		dismissableMask: [{
			type: i0.Input,
			args: [{
				isSignal: true,
				alias: "dismissableMask",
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
		contentPadding: [{
			type: i0.Input,
			args: [{
				isSignal: true,
				alias: "contentPadding",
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
		closeButtonAriaLabel: [{
			type: i0.Input,
			args: [{
				isSignal: true,
				alias: "closeButtonAriaLabel",
				required: false
			}]
		}],
		role: [{
			type: i0.Input,
			args: [{
				isSignal: true,
				alias: "role",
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
		autoFocus: [{
			type: i0.Input,
			args: [{
				isSignal: true,
				alias: "autoFocus",
				required: false
			}]
		}],
		shown: [{
			type: i0.Output,
			args: ["shown"]
		}],
		hidden: [{
			type: i0.Output,
			args: ["hidden"]
		}],
		panel: [{
			type: i0.ViewChild,
			args: ["panel", {
				read: TemplateRef,
				isSignal: true
			}]
		}],
		headerTemplate: [{
			type: i0.ContentChild,
			args: ["header", {
				read: TemplateRef,
				isSignal: true
			}]
		}],
		footerTemplate: [{
			type: i0.ContentChild,
			args: ["footer", {
				read: TemplateRef,
				isSignal: true
			}]
		}]
	}
});
export { TumAetUiDialogComponent as t };

//# sourceMappingURL=tumaet-ui-dialog.component-BVRjArdo.mjs.map