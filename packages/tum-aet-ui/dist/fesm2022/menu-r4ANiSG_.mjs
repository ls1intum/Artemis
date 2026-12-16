import * as i0 from "@angular/core";
import { ChangeDetectionStrategy, Component, DestroyRef, Directive, ElementRef, InjectionToken, Injector, Renderer2, ViewContainerRef, booleanAttribute, contentChildren, effect, inject, input, output, signal, untracked } from "@angular/core";
import { TemplatePortal } from "@angular/cdk/portal";
import { STANDARD_DROPDOWN_BELOW_POSITIONS, createFlexibleConnectedPositionStrategy, createOverlayRef, createRepositionScrollStrategy } from "@angular/cdk/overlay";
import { Directionality } from "@angular/cdk/bidi";
import { Menu, MenuItem, MenuTrigger } from "@angular/aria/menu";
let nextMenuGroupId = 0;
var TumAetUiMenuGroupComponent = class TumAetUiMenuGroupComponent {
	label = input.required(...ngDevMode ? [{ debugName: "label" }] : /* istanbul ignore next */ []);
	labelId = `tumaet-ui-menu-group-label-${nextMenuGroupId++}`;
	static ɵfac = i0.ɵɵngDeclareFactory({
		minVersion: "12.0.0",
		version: "22.3.2",
		ngImport: i0,
		type: TumAetUiMenuGroupComponent,
		deps: [],
		target: i0.ɵɵFactoryTarget.Component
	});
	static ɵcmp = i0.ɵɵngDeclareComponent({
		minVersion: "17.1.0",
		version: "22.3.2",
		type: TumAetUiMenuGroupComponent,
		isStandalone: true,
		selector: "tumaet-ui-menu-group",
		inputs: { label: {
			classPropertyName: "label",
			publicName: "label",
			isSignal: true,
			isRequired: true,
			transformFunction: null
		} },
		host: {
			attributes: { "role": "group" },
			properties: { "attr.aria-labelledby": "labelId" },
			classAttribute: "tumaet-ui-menu-group tumaet:flex tumaet:flex-col"
		},
		ngImport: i0,
		template: `
        <div class="tumaet-ui-menu-group-label tumaet:leading-tight tumaet:font-medium tumaet:whitespace-nowrap tumaet:text-muted" [id]="labelId">
            {{ label() }}
        </div>
        <ng-content />
    `,
		isInline: true,
		styles: ["@layer tumaet-ui{.tumaet-ui-menu-group-label{padding:var(--tumaet-ui-menu-group-label-padding, calc(var(--tumaet-ui-spacing) * 2) calc(var(--tumaet-ui-spacing) * 3));font-size:var(--tumaet-ui-menu-group-label-font-size, var(--tumaet-ui-font-size-sm))}}\n"],
		changeDetection: i0.ChangeDetectionStrategy.OnPush
	});
};
i0.ɵɵngDeclareClassMetadata({
	minVersion: "12.0.0",
	version: "22.3.2",
	ngImport: i0,
	type: TumAetUiMenuGroupComponent,
	decorators: [{
		type: Component,
		args: [{
			selector: "tumaet-ui-menu-group",
			template: `
        <div class="tumaet-ui-menu-group-label tumaet:leading-tight tumaet:font-medium tumaet:whitespace-nowrap tumaet:text-muted" [id]="labelId">
            {{ label() }}
        </div>
        <ng-content />
    `,
			host: {
				role: "group",
				class: "tumaet-ui-menu-group tumaet:flex tumaet:flex-col",
				"[attr.aria-labelledby]": "labelId"
			},
			changeDetection: ChangeDetectionStrategy.OnPush,
			styles: ["@layer tumaet-ui{.tumaet-ui-menu-group-label{padding:var(--tumaet-ui-menu-group-label-padding, calc(var(--tumaet-ui-spacing) * 2) calc(var(--tumaet-ui-spacing) * 3));font-size:var(--tumaet-ui-menu-group-label-font-size, var(--tumaet-ui-font-size-sm))}}\n"]
		}]
	}],
	propDecorators: { label: [{
		type: i0.Input,
		args: [{
			isSignal: true,
			alias: "label",
			required: true
		}]
	}] }
});
var TumAetUiMenuItemDirective = class TumAetUiMenuItemDirective {
	menuItem = inject(MenuItem);
	element = inject(ElementRef).nativeElement;
	triggered = output();
	isActive() {
		return this.menuItem.active();
	}
	contains(target) {
		return target instanceof Node && this.element.contains(target);
	}
	syncSearchTerm() {
		this.menuItem.searchTerm.set(this.element.textContent?.trim() ?? "");
	}
	emitTriggered() {
		this.triggered.emit();
	}
	onEnter(event) {
		if (this.element instanceof HTMLAnchorElement && this.element.hasAttribute("href") && !this.menuItem.disabled()) event.stopPropagation();
	}
	static ɵfac = i0.ɵɵngDeclareFactory({
		minVersion: "12.0.0",
		version: "22.3.2",
		ngImport: i0,
		type: TumAetUiMenuItemDirective,
		deps: [],
		target: i0.ɵɵFactoryTarget.Directive
	});
	static ɵdir = i0.ɵɵngDeclareDirective({
		minVersion: "14.0.0",
		version: "22.3.2",
		type: TumAetUiMenuItemDirective,
		isStandalone: true,
		selector: "[tumAetUiMenuItem]",
		outputs: { triggered: "triggered" },
		host: {
			attributes: { "ngMenuItem": "" },
			listeners: { "keydown.enter": "onEnter($event)" },
			classAttribute: "tumaet-ui-menu-item tumaet:flex tumaet:cursor-pointer tumaet:items-center tumaet:gap-2 tumaet:border-0 tumaet:bg-transparent tumaet:px-3 tumaet:py-2 tumaet:text-start tumaet:text-base tumaet:text-text tumaet:no-underline tumaet:hover:bg-hover-background tumaet:hover:text-text-hover tumaet:focus-visible:bg-highlight-focus-background tumaet:focus-visible:text-highlight tumaet:focus-visible:outline-none tumaet:aria-disabled:pointer-events-none tumaet:aria-disabled:cursor-default tumaet:aria-disabled:text-disabled"
		},
		hostDirectives: [{
			directive: MenuItem,
			inputs: ["disabled", "disabled"]
		}],
		ngImport: i0
	});
};
i0.ɵɵngDeclareClassMetadata({
	minVersion: "12.0.0",
	version: "22.3.2",
	ngImport: i0,
	type: TumAetUiMenuItemDirective,
	decorators: [{
		type: Directive,
		args: [{
			selector: "[tumAetUiMenuItem]",
			hostDirectives: [{
				directive: MenuItem,
				inputs: ["disabled"]
			}],
			host: {
				ngMenuItem: "",
				class: "tumaet-ui-menu-item tumaet:flex tumaet:cursor-pointer tumaet:items-center tumaet:gap-2 tumaet:border-0 tumaet:bg-transparent tumaet:px-3 tumaet:py-2 tumaet:text-start tumaet:text-base tumaet:text-text tumaet:no-underline tumaet:hover:bg-hover-background tumaet:hover:text-text-hover tumaet:focus-visible:bg-highlight-focus-background tumaet:focus-visible:text-highlight tumaet:focus-visible:outline-none tumaet:aria-disabled:pointer-events-none tumaet:aria-disabled:cursor-default tumaet:aria-disabled:text-disabled",
				"(keydown.enter)": "onEnter($event)"
			}
		}]
	}],
	propDecorators: { triggered: [{
		type: i0.Output,
		args: ["triggered"]
	}] }
});
const TUM_AET_UI_MENU_TRIGGER = new InjectionToken("TUM_AET_UI_MENU_TRIGGER");
var TumAetUiMenuTriggerDirective = class TumAetUiMenuTriggerDirective extends MenuTrigger {
	injector = inject(Injector);
	viewContainerRef = inject(ViewContainerRef);
	directionality = inject(Directionality, { optional: true });
	softDisabled = input(false, {
		...ngDevMode ? { debugName: "softDisabled" } : /* istanbul ignore next */ {},
		transform: booleanAttribute
	});
	menuTemplate = input.required({
		...ngDevMode ? { debugName: "menuTemplate" } : /* istanbul ignore next */ {},
		alias: "tumAetUiMenuTrigger"
	});
	tumAetUiMenuPosition = input(void 0, ...ngDevMode ? [{ debugName: "tumAetUiMenuPosition" }] : /* istanbul ignore next */ []);
	menuOpened = output();
	menuClosed = output();
	renderedMenu = signal(void 0, ...ngDevMode ? [{ debugName: "renderedMenu" }] : /* istanbul ignore next */ []);
	menu = this.renderedMenu.asReadonly();
	overlayRef;
	constructor() {
		super();
		const handleKeydown = this._pattern.onKeydown.bind(this._pattern);
		this._pattern.onKeydown = (event) => {
			if (event.key !== "Escape" || this.expanded()) handleKeydown(event);
		};
		effect(() => {
			const expanded = this.expanded();
			untracked(() => expanded ? this.attachOverlay() : this.detachOverlay());
		});
		inject(DestroyRef).onDestroy(() => this.overlayRef?.dispose());
	}
	attachMenu(menu) {
		this.renderedMenu.set(menu);
		return () => {
			if (this.renderedMenu() === menu) this.renderedMenu.set(void 0);
		};
	}
	closeAndFocus() {
		this.close();
		this.element.focus();
	}
	attachOverlay() {
		if (this.overlayRef?.hasAttached()) return;
		const positionStrategy = createFlexibleConnectedPositionStrategy(this.injector, this.element).withLockedPosition().withFlexibleDimensions(false).withPositions(this.tumAetUiMenuPosition() ?? STANDARD_DROPDOWN_BELOW_POSITIONS);
		if (this.overlayRef) this.overlayRef.updatePositionStrategy(positionStrategy);
		else this.overlayRef = createOverlayRef(this.injector, {
			positionStrategy,
			scrollStrategy: createRepositionScrollStrategy(this.injector),
			direction: this.directionality ?? void 0
		});
		const menuInjector = Injector.create({
			parent: this.injector,
			providers: [{
				provide: TUM_AET_UI_MENU_TRIGGER,
				useValue: this
			}]
		});
		this.overlayRef.attach(new TemplatePortal(this.menuTemplate(), this.viewContainerRef, void 0, menuInjector));
		this.menuOpened.emit();
	}
	detachOverlay() {
		if (this.overlayRef?.hasAttached()) {
			this.overlayRef.detach();
			this.menuClosed.emit();
		}
	}
	static ɵfac = i0.ɵɵngDeclareFactory({
		minVersion: "12.0.0",
		version: "22.3.2",
		ngImport: i0,
		type: TumAetUiMenuTriggerDirective,
		deps: [],
		target: i0.ɵɵFactoryTarget.Directive
	});
	static ɵdir = i0.ɵɵngDeclareDirective({
		minVersion: "17.1.0",
		version: "22.3.2",
		type: TumAetUiMenuTriggerDirective,
		isStandalone: true,
		selector: "[tumAetUiMenuTrigger]",
		inputs: {
			softDisabled: {
				classPropertyName: "softDisabled",
				publicName: "softDisabled",
				isSignal: true,
				isRequired: false,
				transformFunction: null
			},
			menuTemplate: {
				classPropertyName: "menuTemplate",
				publicName: "tumAetUiMenuTrigger",
				isSignal: true,
				isRequired: true,
				transformFunction: null
			},
			tumAetUiMenuPosition: {
				classPropertyName: "tumAetUiMenuPosition",
				publicName: "tumAetUiMenuPosition",
				isSignal: true,
				isRequired: false,
				transformFunction: null
			}
		},
		outputs: {
			menuOpened: "menuOpened",
			menuClosed: "menuClosed"
		},
		host: { properties: { "attr.aria-haspopup": "\"menu\"" } },
		usesInheritance: true,
		ngImport: i0
	});
};
i0.ɵɵngDeclareClassMetadata({
	minVersion: "12.0.0",
	version: "22.3.2",
	ngImport: i0,
	type: TumAetUiMenuTriggerDirective,
	decorators: [{
		type: Directive,
		args: [{
			selector: "[tumAetUiMenuTrigger]",
			host: { "[attr.aria-haspopup]": "\"menu\"" }
		}]
	}],
	ctorParameters: () => [],
	propDecorators: {
		softDisabled: [{
			type: i0.Input,
			args: [{
				isSignal: true,
				alias: "softDisabled",
				required: false
			}]
		}],
		menuTemplate: [{
			type: i0.Input,
			args: [{
				isSignal: true,
				alias: "tumAetUiMenuTrigger",
				required: true
			}]
		}],
		tumAetUiMenuPosition: [{
			type: i0.Input,
			args: [{
				isSignal: true,
				alias: "tumAetUiMenuPosition",
				required: false
			}]
		}],
		menuOpened: [{
			type: i0.Output,
			args: ["menuOpened"]
		}],
		menuClosed: [{
			type: i0.Output,
			args: ["menuClosed"]
		}]
	}
});
var TumAetUiMenuSeparatorComponent = class TumAetUiMenuSeparatorComponent {
	static ɵfac = i0.ɵɵngDeclareFactory({
		minVersion: "12.0.0",
		version: "22.3.2",
		ngImport: i0,
		type: TumAetUiMenuSeparatorComponent,
		deps: [],
		target: i0.ɵɵFactoryTarget.Component
	});
	static ɵcmp = i0.ɵɵngDeclareComponent({
		minVersion: "14.0.0",
		version: "22.3.2",
		type: TumAetUiMenuSeparatorComponent,
		isStandalone: true,
		selector: "tumaet-ui-menu-separator",
		host: {
			attributes: { "role": "separator" },
			classAttribute: "tumaet-ui-menu-separator tumaet:my-1 tumaet:block tumaet:shrink-0 tumaet:border-0 tumaet:border-t tumaet:border-solid tumaet:border-border"
		},
		ngImport: i0,
		template: "",
		isInline: true,
		changeDetection: i0.ChangeDetectionStrategy.OnPush
	});
};
i0.ɵɵngDeclareClassMetadata({
	minVersion: "12.0.0",
	version: "22.3.2",
	ngImport: i0,
	type: TumAetUiMenuSeparatorComponent,
	decorators: [{
		type: Component,
		args: [{
			selector: "tumaet-ui-menu-separator",
			template: "",
			host: {
				role: "separator",
				class: "tumaet-ui-menu-separator tumaet:my-1 tumaet:block tumaet:shrink-0 tumaet:border-0 tumaet:border-t tumaet:border-solid tumaet:border-border"
			},
			changeDetection: ChangeDetectionStrategy.OnPush
		}]
	}]
});
var TumAetUiMenuComponent = class TumAetUiMenuComponent {
	menu = inject(Menu);
	trigger = inject(TUM_AET_UI_MENU_TRIGGER, { optional: true });
	items = contentChildren(TumAetUiMenuItemDirective, {
		...ngDevMode ? { debugName: "items" } : /* istanbul ignore next */ {},
		descendants: true
	});
	pendingItem;
	constructor() {
		const element = inject(ElementRef).nativeElement;
		const renderer = inject(Renderer2);
		const detach = this.trigger?.attachMenu(this.menu);
		const noteTarget = (event) => {
			if (event instanceof KeyboardEvent) {
				this.pendingItem = this.items().find((item) => item.isActive());
				if (event.key.length === 1) this.items().forEach((item) => item.syncSearchTerm());
			} else this.pendingItem = this.items().find((item) => item.contains(event.target));
		};
		const removeListeners = [renderer.listen(element, "click", noteTarget, { capture: true }), renderer.listen(element, "keydown", noteTarget, { capture: true })];
		this.menu.itemSelected.subscribe(() => {
			const item = this.pendingItem;
			this.pendingItem = void 0;
			item?.emitTriggered();
		});
		inject(DestroyRef).onDestroy(() => {
			detach?.();
			removeListeners.forEach((remove) => remove());
		});
	}
	onKeydown(event) {
		if (event.key === "Tab" && !event.altKey && !event.ctrlKey && !event.metaKey) this.trigger?.closeAndFocus();
	}
	static ɵfac = i0.ɵɵngDeclareFactory({
		minVersion: "12.0.0",
		version: "22.3.2",
		ngImport: i0,
		type: TumAetUiMenuComponent,
		deps: [],
		target: i0.ɵɵFactoryTarget.Component
	});
	static ɵcmp = i0.ɵɵngDeclareComponent({
		minVersion: "17.2.0",
		version: "22.3.2",
		type: TumAetUiMenuComponent,
		isStandalone: true,
		selector: "tumaet-ui-menu",
		host: {
			attributes: { "ngMenu": "" },
			listeners: { "keydown": "onKeydown($event)" },
			classAttribute: "tumaet-ui-menu tumaet:flex tumaet:min-w-48 tumaet:flex-col tumaet:rounded-md tumaet:border tumaet:border-border tumaet:bg-overlay-background tumaet:py-1 tumaet:text-text tumaet:shadow-md"
		},
		queries: [{
			propertyName: "items",
			predicate: TumAetUiMenuItemDirective,
			descendants: true,
			isSignal: true
		}],
		hostDirectives: [{ directive: Menu }],
		ngImport: i0,
		template: "<ng-content />",
		isInline: true,
		styles: ["@layer tumaet-ui{:host{box-sizing:border-box;max-height:inherit;overflow:auto}:host:focus-visible{outline:none}}\n"],
		changeDetection: i0.ChangeDetectionStrategy.OnPush
	});
};
i0.ɵɵngDeclareClassMetadata({
	minVersion: "12.0.0",
	version: "22.3.2",
	ngImport: i0,
	type: TumAetUiMenuComponent,
	decorators: [{
		type: Component,
		args: [{
			selector: "tumaet-ui-menu",
			template: "<ng-content />",
			hostDirectives: [Menu],
			host: {
				ngMenu: "",
				class: "tumaet-ui-menu tumaet:flex tumaet:min-w-48 tumaet:flex-col tumaet:rounded-md tumaet:border tumaet:border-border tumaet:bg-overlay-background tumaet:py-1 tumaet:text-text tumaet:shadow-md",
				"(keydown)": "onKeydown($event)"
			},
			changeDetection: ChangeDetectionStrategy.OnPush,
			styles: ["@layer tumaet-ui{:host{box-sizing:border-box;max-height:inherit;overflow:auto}:host:focus-visible{outline:none}}\n"]
		}]
	}],
	ctorParameters: () => [],
	propDecorators: { items: [{
		type: i0.ContentChildren,
		args: [i0.forwardRef(() => TumAetUiMenuItemDirective), {
			descendants: true,
			isSignal: true
		}]
	}] }
});
export { TumAetUiMenuGroupComponent as a, TumAetUiMenuItemDirective as i, TumAetUiMenuSeparatorComponent as n, TumAetUiMenuTriggerDirective as r, TumAetUiMenuComponent as t };

//# sourceMappingURL=menu-r4ANiSG_.mjs.map