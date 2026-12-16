import { t as TumAetUiDialogComponent } from "./tumaet-ui-dialog.component-BVRjArdo.mjs";
import { t as TumAetUiButtonComponent } from "./tumaet-ui-button.component-9ctr-s53.mjs";
import * as i0 from "@angular/core";
import { ChangeDetectionStrategy, Component, Injectable, computed, inject, input, signal } from "@angular/core";
import { FaIconComponent } from "@fortawesome/angular-fontawesome";
var TumAetUiConfirmationService = class TumAetUiConfirmationService {
	requests = signal(/* @__PURE__ */ new Map(), ...ngDevMode ? [{ debugName: "requests" }] : /* istanbul ignore next */ []);
	request(key) {
		return this.requests().get(key);
	}
	confirm(request) {
		const next = new Map(this.requests());
		next.set(request.key, request);
		this.requests.set(next);
	}
	close(key) {
		const next = new Map(this.requests());
		next.delete(key);
		this.requests.set(next);
	}
	static ɵfac = i0.ɵɵngDeclareFactory({
		minVersion: "12.0.0",
		version: "22.3.2",
		ngImport: i0,
		type: TumAetUiConfirmationService,
		deps: [],
		target: i0.ɵɵFactoryTarget.Injectable
	});
	static ɵprov = i0.ɵɵngDeclareInjectable({
		minVersion: "12.0.0",
		version: "22.3.2",
		ngImport: i0,
		type: TumAetUiConfirmationService
	});
};
i0.ɵɵngDeclareClassMetadata({
	minVersion: "12.0.0",
	version: "22.3.2",
	ngImport: i0,
	type: TumAetUiConfirmationService,
	decorators: [{ type: Injectable }]
});
let nextConfirmDialogId = 0;
var TumAetUiConfirmDialogComponent = class TumAetUiConfirmDialogComponent {
	confirmationService = inject(TumAetUiConfirmationService);
	key = input(...ngDevMode ? [void 0, { debugName: "key" }] : /* istanbul ignore next */ []);
	messageId = `tumaet-ui-confirm-dialog-message-${nextConfirmDialogId++}`;
	request = computed(() => this.confirmationService.request(this.key()), ...ngDevMode ? [{ debugName: "request" }] : /* istanbul ignore next */ []);
	visible = computed(() => this.request() !== void 0, ...ngDevMode ? [{ debugName: "visible" }] : /* istanbul ignore next */ []);
	accept() {
		const request = this.request();
		this.confirmationService.close(this.key());
		request?.accept();
	}
	reject() {
		const request = this.request();
		this.confirmationService.close(this.key());
		request?.reject?.();
	}
	onDialogHide() {
		const request = this.request();
		if (request) {
			this.confirmationService.close(this.key());
			request.reject?.();
		}
	}
	static ɵfac = i0.ɵɵngDeclareFactory({
		minVersion: "12.0.0",
		version: "22.3.2",
		ngImport: i0,
		type: TumAetUiConfirmDialogComponent,
		deps: [],
		target: i0.ɵɵFactoryTarget.Component
	});
	static ɵcmp = i0.ɵɵngDeclareComponent({
		minVersion: "17.0.0",
		version: "22.3.2",
		type: TumAetUiConfirmDialogComponent,
		isStandalone: true,
		selector: "tumaet-ui-confirm-dialog",
		inputs: { key: {
			classPropertyName: "key",
			publicName: "key",
			isSignal: true,
			isRequired: false,
			transformFunction: null
		} },
		ngImport: i0,
		template: "@if (request(); as req) {\n    <tumaet-ui-dialog [visible]=\"visible()\" [closable]=\"true\" [header]=\"req.header\" [role]=\"'alertdialog'\" [ariaDescribedBy]=\"messageId\" (hidden)=\"onDialogHide()\">\n        <div class=\"tumaet:flex tumaet:items-center tumaet:gap-4\">\n            @if (req.icon) {\n                <fa-icon [icon]=\"req.icon\" class=\"tumaet:size-8 tumaet:shrink-0 tumaet:text-2xl tumaet:text-muted\" />\n            }\n            <span [id]=\"messageId\" class=\"tumaet-ui-confirm-dialog-message tumaet:whitespace-pre-line\">{{ req.message }}</span>\n        </div>\n        <ng-template #footer>\n            <tumaet-ui-button [severity]=\"req.rejectSeverity ?? 'secondary'\" (clicked)=\"reject()\">{{ req.rejectLabel }}</tumaet-ui-button>\n            <tumaet-ui-button [severity]=\"req.acceptSeverity ?? 'primary'\" (clicked)=\"accept()\">{{ req.acceptLabel }}</tumaet-ui-button>\n        </ng-template>\n    </tumaet-ui-dialog>\n}\n",
		dependencies: [
			{
				kind: "component",
				type: TumAetUiDialogComponent,
				selector: "tumaet-ui-dialog",
				inputs: [
					"visible",
					"header",
					"showHeader",
					"closable",
					"closeOnEscape",
					"dismissableMask",
					"size",
					"contentPadding",
					"ariaLabel",
					"closeButtonAriaLabel",
					"role",
					"ariaDescribedBy",
					"autoFocus"
				],
				outputs: [
					"visibleChange",
					"shown",
					"hidden"
				]
			},
			{
				kind: "component",
				type: TumAetUiButtonComponent,
				selector: "tumaet-ui-button",
				inputs: [
					"severity",
					"size",
					"variant",
					"disabled",
					"rounded",
					"loading",
					"icon",
					"type",
					"ariaLabel",
					"ariaExpanded",
					"ariaPressed",
					"ariaControls",
					"ariaDescribedBy"
				],
				outputs: ["clicked"]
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
			}
		],
		changeDetection: i0.ChangeDetectionStrategy.OnPush
	});
};
i0.ɵɵngDeclareClassMetadata({
	minVersion: "12.0.0",
	version: "22.3.2",
	ngImport: i0,
	type: TumAetUiConfirmDialogComponent,
	decorators: [{
		type: Component,
		args: [{
			selector: "tumaet-ui-confirm-dialog",
			imports: [
				TumAetUiDialogComponent,
				TumAetUiButtonComponent,
				FaIconComponent
			],
			changeDetection: ChangeDetectionStrategy.OnPush,
			template: "@if (request(); as req) {\n    <tumaet-ui-dialog [visible]=\"visible()\" [closable]=\"true\" [header]=\"req.header\" [role]=\"'alertdialog'\" [ariaDescribedBy]=\"messageId\" (hidden)=\"onDialogHide()\">\n        <div class=\"tumaet:flex tumaet:items-center tumaet:gap-4\">\n            @if (req.icon) {\n                <fa-icon [icon]=\"req.icon\" class=\"tumaet:size-8 tumaet:shrink-0 tumaet:text-2xl tumaet:text-muted\" />\n            }\n            <span [id]=\"messageId\" class=\"tumaet-ui-confirm-dialog-message tumaet:whitespace-pre-line\">{{ req.message }}</span>\n        </div>\n        <ng-template #footer>\n            <tumaet-ui-button [severity]=\"req.rejectSeverity ?? 'secondary'\" (clicked)=\"reject()\">{{ req.rejectLabel }}</tumaet-ui-button>\n            <tumaet-ui-button [severity]=\"req.acceptSeverity ?? 'primary'\" (clicked)=\"accept()\">{{ req.acceptLabel }}</tumaet-ui-button>\n        </ng-template>\n    </tumaet-ui-dialog>\n}\n"
		}]
	}],
	propDecorators: { key: [{
		type: i0.Input,
		args: [{
			isSignal: true,
			alias: "key",
			required: false
		}]
	}] }
});
export { TumAetUiConfirmationService as n, TumAetUiConfirmDialogComponent as t };

//# sourceMappingURL=confirm-dialog-CdSwrNxm.mjs.map