import { t as TumAetUiDialogComponent } from "./tumaet-ui-dialog.component-BVRjArdo.mjs";
import { t as setInputs } from "./set-inputs-Dt6XDlbE.mjs";
import * as i0 from "@angular/core";
import { ApplicationRef, ChangeDetectionStrategy, Component, EnvironmentInjector, Injector, Service, createComponent, inject } from "@angular/core";
import { DOCUMENT, NgComponentOutlet } from "@angular/common";
import { Subject } from "rxjs";
var TumAetUiDialogConfig = class {
	options;
	constructor(options) {
		this.options = options;
	}
	get data() {
		return this.options.data;
	}
	get header() {
		return this.options.header;
	}
};
var TumAetUiDialogRef = class {
	dispose;
	updateInputs;
	closeEvents = new Subject();
	dismissEvents = new Subject();
	onClose = this.closeEvents.asObservable();
	closed = this.onClose;
	dismissed = this.dismissEvents.asObservable();
	result;
	componentInstance;
	resolveResult;
	rejectResult;
	settled = false;
	constructor(dispose, updateInputs) {
		this.dispose = dispose;
		this.updateInputs = updateInputs;
		this.result = new Promise((resolve, reject) => {
			this.resolveResult = resolve;
			this.rejectResult = reject;
		});
	}
	setInputs(values) {
		if (!this.settled) this.updateInputs(values);
	}
	close(value) {
		this.finish(value, false);
	}
	dismiss(reason = "dismissed") {
		this.finish(void 0, true, reason);
	}
	finish(value, dismissed, reason) {
		if (this.settled) return;
		this.settled = true;
		this.dispose();
		this.result.catch(() => {});
		if (dismissed) {
			this.rejectResult(reason);
			this.dismissEvents.next(reason);
		} else this.resolveResult(value);
		this.closeEvents.next(value);
		this.closeEvents.complete();
		this.dismissEvents.complete();
	}
};
var TumAetUiDynamicDialogHostComponent = class TumAetUiDynamicDialogHostComponent {
	options = inject(TumAetUiDialogConfig).options;
	ref = inject(TumAetUiDialogRef);
	static ɵfac = i0.ɵɵngDeclareFactory({
		minVersion: "12.0.0",
		version: "22.3.2",
		ngImport: i0,
		type: TumAetUiDynamicDialogHostComponent,
		deps: [],
		target: i0.ɵɵFactoryTarget.Component
	});
	static ɵcmp = i0.ɵɵngDeclareComponent({
		minVersion: "17.0.0",
		version: "22.3.2",
		type: TumAetUiDynamicDialogHostComponent,
		isStandalone: true,
		selector: "tumaet-ui-dynamic-dialog-host",
		ngImport: i0,
		template: `
        <tumaet-ui-dialog
            [visible]="true"
            [header]="options.header"
            [ariaLabel]="options.ariaLabel"
            [size]="options.size ?? 'medium'"
            [showHeader]="options.showHeader ?? true"
            [closable]="options.closable ?? true"
            [closeOnEscape]="options.closeOnEscape ?? true"
            [dismissableMask]="options.dismissableMask ?? false"
            [autoFocus]="options.autoFocus ?? 'dialog'"
            [contentPadding]="options.contentPadding ?? 'default'"
            (hidden)="ref.dismiss()"
        >
            <ng-template #header>
                @if (options.templates?.header; as header) {
                    <ng-container [ngComponentOutlet]="header" />
                } @else {
                    {{ options.header }}
                }
            </ng-template>
            <ng-content />
            @if (options.templates?.footer; as footerComponent) {
                <ng-template #footer><ng-container [ngComponentOutlet]="footerComponent" /></ng-template>
            }
        </tumaet-ui-dialog>
    `,
		isInline: true,
		dependencies: [{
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
		}, {
			kind: "directive",
			type: NgComponentOutlet,
			selector: "[ngComponentOutlet]",
			inputs: [
				"ngComponentOutlet",
				"ngComponentOutletInputs",
				"ngComponentOutletInjector",
				"ngComponentOutletEnvironmentInjector",
				"ngComponentOutletContent",
				"ngComponentOutletNgModule"
			],
			exportAs: ["ngComponentOutlet"]
		}],
		changeDetection: i0.ChangeDetectionStrategy.OnPush
	});
};
i0.ɵɵngDeclareClassMetadata({
	minVersion: "12.0.0",
	version: "22.3.2",
	ngImport: i0,
	type: TumAetUiDynamicDialogHostComponent,
	decorators: [{
		type: Component,
		args: [{
			selector: "tumaet-ui-dynamic-dialog-host",
			template: `
        <tumaet-ui-dialog
            [visible]="true"
            [header]="options.header"
            [ariaLabel]="options.ariaLabel"
            [size]="options.size ?? 'medium'"
            [showHeader]="options.showHeader ?? true"
            [closable]="options.closable ?? true"
            [closeOnEscape]="options.closeOnEscape ?? true"
            [dismissableMask]="options.dismissableMask ?? false"
            [autoFocus]="options.autoFocus ?? 'dialog'"
            [contentPadding]="options.contentPadding ?? 'default'"
            (hidden)="ref.dismiss()"
        >
            <ng-template #header>
                @if (options.templates?.header; as header) {
                    <ng-container [ngComponentOutlet]="header" />
                } @else {
                    {{ options.header }}
                }
            </ng-template>
            <ng-content />
            @if (options.templates?.footer; as footerComponent) {
                <ng-template #footer><ng-container [ngComponentOutlet]="footerComponent" /></ng-template>
            }
        </tumaet-ui-dialog>
    `,
			imports: [TumAetUiDialogComponent, NgComponentOutlet],
			changeDetection: ChangeDetectionStrategy.OnPush
		}]
	}]
});
var TumAetUiDialogService = class TumAetUiDialogService {
	applicationRef = inject(ApplicationRef);
	environmentInjector = inject(EnvironmentInjector);
	injector = inject(Injector);
	document = inject(DOCUMENT);
	openDialogs = /* @__PURE__ */ new Set();
	open(component, options = {}) {
		if (!(options.showHeader !== false && (options.header?.trim() || options.templates?.header)) && !options.ariaLabel?.trim()) throw new Error("A programmatic dialog requires an accessible name through header, a header template, or ariaLabel");
		let content;
		let host;
		const ref = new TumAetUiDialogRef(() => {
			this.openDialogs.delete(ref);
			if (host) {
				this.applicationRef.detachView(host.hostView);
				host.destroy();
				host.location.nativeElement.remove();
			}
			if (content) {
				this.applicationRef.detachView(content.hostView);
				content.destroy();
			}
			dialogInjector.destroy();
		}, (values) => {
			if (content) this.applyInputs(content, values);
		});
		const dialogInjector = Injector.create({
			parent: this.injector,
			providers: [{
				provide: TumAetUiDialogRef,
				useValue: ref
			}, {
				provide: TumAetUiDialogConfig,
				useValue: new TumAetUiDialogConfig(options)
			}]
		});
		try {
			content = createComponent(component, {
				environmentInjector: this.environmentInjector,
				elementInjector: dialogInjector
			});
			if (options.inputValues) this.applyInputs(content, options.inputValues);
			ref.componentInstance = content.instance;
			host = createComponent(TumAetUiDynamicDialogHostComponent, {
				environmentInjector: this.environmentInjector,
				elementInjector: dialogInjector,
				projectableNodes: [[content.location.nativeElement]]
			});
			this.document.body.appendChild(host.location.nativeElement);
			this.applicationRef.attachView(content.hostView);
			this.applicationRef.attachView(host.hostView);
			this.openDialogs.add(ref);
			content.changeDetectorRef.detectChanges();
			host.changeDetectorRef.detectChanges();
			return ref;
		} catch (error) {
			ref.dismiss(error);
			throw error;
		}
	}
	applyInputs(ref, values) {
		setInputs(ref, values);
	}
	hasOpenDialogs() {
		return this.openDialogs.size > 0;
	}
	closeAll() {
		for (const ref of [...this.openDialogs]) ref.dismiss();
	}
	ngOnDestroy() {
		this.closeAll();
	}
	static ɵfac = i0.ɵɵngDeclareFactory({
		minVersion: "12.0.0",
		version: "22.3.2",
		ngImport: i0,
		type: TumAetUiDialogService,
		deps: [],
		target: i0.ɵɵFactoryTarget.Service
	});
	static ɵprov = i0.ɵɵngDeclareService({
		minVersion: "22.0.0",
		version: "22.3.2",
		ngImport: i0,
		type: TumAetUiDialogService
	});
};
i0.ɵɵngDeclareClassMetadata({
	minVersion: "12.0.0",
	version: "22.3.2",
	ngImport: i0,
	type: TumAetUiDialogService,
	decorators: [{ type: Service }]
});
export { TumAetUiDialogConfig as n, TumAetUiDialogRef as r, TumAetUiDialogService as t };

//# sourceMappingURL=dialog-BtVt64tz.mjs.map