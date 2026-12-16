import * as i0 from "@angular/core";
import { ChangeDetectionStrategy, Component, ElementRef, Injectable, afterRenderEffect, booleanAttribute, computed, contentChildren, effect, inject, input, model, signal, untracked } from "@angular/core";
import { Tab, TabContent, TabList, TabPanel, Tabs } from "@angular/aria/tabs";
function tabKey(value) {
	return `${typeof value === "number" ? "number" : "string"}:${value}`;
}
function tabValue(key) {
	const separator = key.indexOf(":");
	const value = key.slice(separator + 1);
	return key.slice(0, separator) === "number" ? Number(value) : value;
}
var TumAetUiTabsService = class TumAetUiTabsService {
	source = signal(signal(void 0), ...ngDevMode ? [{ debugName: "source" }] : /* istanbul ignore next */ []);
	onSelect = () => {};
	tabSet = signal(/* @__PURE__ */ new Set(), ...ngDevMode ? [{ debugName: "tabSet" }] : /* istanbul ignore next */ []);
	panelSet = signal(/* @__PURE__ */ new Set(), ...ngDevMode ? [{ debugName: "panelSet" }] : /* istanbul ignore next */ []);
	active = computed(() => this.source()(), ...ngDevMode ? [{ debugName: "active" }] : /* istanbul ignore next */ []);
	orderedTabs() {
		return [...this.tabSet()].sort((first, second) => first.element.compareDocumentPosition(second.element) & Node.DOCUMENT_POSITION_FOLLOWING ? -1 : 1);
	}
	keysWithoutPanel = computed(() => {
		const panelKeys = new Set([...this.panelSet()].map((panel) => panel.key()));
		return [...this.tabSet()].map((tab) => tab.key()).filter((key) => !panelKeys.has(key));
	}, ...ngDevMode ? [{ debugName: "keysWithoutPanel" }] : /* istanbul ignore next */ []);
	register(value, onSelect) {
		this.source.set(value);
		this.onSelect = onSelect;
	}
	select(value) {
		this.onSelect(value);
	}
	addTab(tab) {
		return this.track(this.tabSet, tab);
	}
	addPanel(panel) {
		return this.track(this.panelSet, panel);
	}
	track(members, member) {
		members.update((current) => new Set(current).add(member));
		return () => members.update((current) => {
			const remaining = new Set(current);
			remaining.delete(member);
			return remaining;
		});
	}
	static ɵfac = i0.ɵɵngDeclareFactory({
		minVersion: "12.0.0",
		version: "22.3.2",
		ngImport: i0,
		type: TumAetUiTabsService,
		deps: [],
		target: i0.ɵɵFactoryTarget.Injectable
	});
	static ɵprov = i0.ɵɵngDeclareInjectable({
		minVersion: "12.0.0",
		version: "22.3.2",
		ngImport: i0,
		type: TumAetUiTabsService
	});
};
i0.ɵɵngDeclareClassMetadata({
	minVersion: "12.0.0",
	version: "22.3.2",
	ngImport: i0,
	type: TumAetUiTabsService,
	decorators: [{ type: Injectable }]
});
var TumAetUiTabComponent = class TumAetUiTabComponent extends Tab {
	tabsService = inject(TumAetUiTabsService);
	removeFromTabs;
	tabValue = input.required({
		...ngDevMode ? { debugName: "tabValue" } : /* istanbul ignore next */ {},
		alias: "value"
	});
	value = model("", {
		...ngDevMode ? { debugName: "value" } : /* istanbul ignore next */ {},
		alias: "tumAetUiTabKey"
	});
	constructor() {
		super();
		effect(() => {
			const key = tabKey(this.tabValue());
			untracked(() => this.value.set(key));
		});
	}
	hostClasses = computed(() => {
		return `tumaet-ui-tab tumaet:focus-visible:outline tumaet:focus-visible:outline-2 tumaet:focus-visible:outline-focus ${this.selected() ? "tumaet:text-accent" : "tumaet:text-muted tumaet:hover:text-text"} ${this.disabled() ? "tumaet-ui-tab-disabled" : ""}`.trim();
	}, ...ngDevMode ? [{ debugName: "hostClasses" }] : /* istanbul ignore next */ []);
	ngOnInit() {
		this.value.set(tabKey(this.tabValue()));
		super.ngOnInit();
		this.removeFromTabs = this.tabsService.addTab({
			key: this.value,
			element: this.element,
			disabled: this.disabled,
			selected: this.selected
		});
	}
	ngOnDestroy() {
		this.removeFromTabs?.();
		super.ngOnDestroy();
	}
	static ɵfac = i0.ɵɵngDeclareFactory({
		minVersion: "12.0.0",
		version: "22.3.2",
		ngImport: i0,
		type: TumAetUiTabComponent,
		deps: [],
		target: i0.ɵɵFactoryTarget.Component
	});
	static ɵcmp = i0.ɵɵngDeclareComponent({
		minVersion: "17.1.0",
		version: "22.3.2",
		type: TumAetUiTabComponent,
		isStandalone: true,
		selector: "tumaet-ui-tab",
		inputs: {
			tabValue: {
				classPropertyName: "tabValue",
				publicName: "value",
				isSignal: true,
				isRequired: true,
				transformFunction: null
			},
			value: {
				classPropertyName: "value",
				publicName: "tumAetUiTabKey",
				isSignal: true,
				isRequired: false,
				transformFunction: null
			}
		},
		outputs: { value: "tumAetUiTabKeyChange" },
		host: {
			attributes: { "ngTab": "" },
			properties: { "class": "hostClasses()" }
		},
		usesInheritance: true,
		ngImport: i0,
		template: "<ng-content />",
		isInline: true,
		styles: ["@layer tumaet-ui{:host{display:inline-flex;align-items:center;position:relative;flex-shrink:0;gap:calc(var(--tumaet-ui-spacing) * 2);padding:calc(var(--tumaet-ui-spacing) * 4) calc(var(--tumaet-ui-spacing) * 4.5);font-weight:600;white-space:nowrap;cursor:pointer;-webkit-user-select:none;user-select:none;background:transparent;outline-color:transparent;transition:color .2s,background .2s,outline-color .2s}:host.tumaet-ui-tab-disabled{opacity:.6;cursor:default;pointer-events:none}}\n"],
		changeDetection: i0.ChangeDetectionStrategy.OnPush
	});
};
i0.ɵɵngDeclareClassMetadata({
	minVersion: "12.0.0",
	version: "22.3.2",
	ngImport: i0,
	type: TumAetUiTabComponent,
	decorators: [{
		type: Component,
		args: [{
			selector: "tumaet-ui-tab",
			template: "<ng-content />",
			host: {
				ngTab: "",
				"[class]": "hostClasses()"
			},
			changeDetection: ChangeDetectionStrategy.OnPush,
			styles: ["@layer tumaet-ui{:host{display:inline-flex;align-items:center;position:relative;flex-shrink:0;gap:calc(var(--tumaet-ui-spacing) * 2);padding:calc(var(--tumaet-ui-spacing) * 4) calc(var(--tumaet-ui-spacing) * 4.5);font-weight:600;white-space:nowrap;cursor:pointer;-webkit-user-select:none;user-select:none;background:transparent;outline-color:transparent;transition:color .2s,background .2s,outline-color .2s}:host.tumaet-ui-tab-disabled{opacity:.6;cursor:default;pointer-events:none}}\n"]
		}]
	}],
	ctorParameters: () => [],
	propDecorators: {
		tabValue: [{
			type: i0.Input,
			args: [{
				isSignal: true,
				alias: "value",
				required: true
			}]
		}],
		value: [{
			type: i0.Input,
			args: [{
				isSignal: true,
				alias: "tumAetUiTabKey",
				required: false
			}]
		}, {
			type: i0.Output,
			args: ["tumAetUiTabKeyChange"]
		}]
	}
});
var TumAetUiTabListComponent = class TumAetUiTabListComponent {
	tabsService = inject(TumAetUiTabsService);
	tabList = inject(TabList);
	elementRef = inject(ElementRef);
	renderedTabs = contentChildren(TumAetUiTabComponent, {
		...ngDevMode ? { debugName: "renderedTabs" } : /* istanbul ignore next */ {},
		descendants: true
	});
	resizeObserver;
	indicatorPosition = signal({
		offset: 0,
		width: 0,
		animate: false
	}, ...ngDevMode ? [{ debugName: "indicatorPosition" }] : /* istanbul ignore next */ []);
	indicatorTransform = computed(() => `translateX(${this.indicatorPosition().offset}px)`, ...ngDevMode ? [{ debugName: "indicatorTransform" }] : /* istanbul ignore next */ []);
	indicatorReady = false;
	constructor() {
		effect(() => {
			const active = this.tabsService.active();
			const key = active === void 0 ? void 0 : tabKey(active);
			untracked(() => {
				if (this.tabList.selectedTab() !== key) this.tabList.selectedTab.set(key);
			});
		});
		afterRenderEffect(() => {
			const tabs = this.tabsService.orderedTabs();
			const selected = tabs.find((tab) => tab.selected() && !tab.disabled()) ?? tabs.find((tab) => !tab.disabled());
			if (selected) {
				const value = tabValue(selected.key());
				untracked(() => {
					if (this.tabsService.active() !== value) this.tabsService.select(value);
				});
			}
		});
		afterRenderEffect(() => {
			const tabs = this.renderedTabs();
			this.updateIndicator(tabs.find((tab) => tab.selected()));
			this.observeLayout(tabs);
		});
	}
	ngOnDestroy() {
		this.resizeObserver?.disconnect();
	}
	revealFocusedTab(event) {
		this.renderedTabs().find((candidate) => candidate.element === event.target)?.element.scrollIntoView?.({
			block: "nearest",
			inline: "nearest"
		});
	}
	updateIndicator(active) {
		const width = active?.element.offsetWidth ?? 0;
		this.indicatorPosition.set({
			offset: active?.element.offsetLeft ?? 0,
			width,
			animate: this.indicatorReady
		});
		this.indicatorReady ||= width > 0;
	}
	observeLayout(tabs) {
		if (typeof ResizeObserver === "undefined") return;
		this.resizeObserver?.disconnect();
		this.resizeObserver = new ResizeObserver(() => this.updateIndicator(this.renderedTabs().find((tab) => tab.selected())));
		this.resizeObserver.observe(this.elementRef.nativeElement);
		tabs.forEach((tab) => this.resizeObserver.observe(tab.element));
	}
	static ɵfac = i0.ɵɵngDeclareFactory({
		minVersion: "12.0.0",
		version: "22.3.2",
		ngImport: i0,
		type: TumAetUiTabListComponent,
		deps: [],
		target: i0.ɵɵFactoryTarget.Component
	});
	static ɵcmp = i0.ɵɵngDeclareComponent({
		minVersion: "17.2.0",
		version: "22.3.2",
		type: TumAetUiTabListComponent,
		isStandalone: true,
		selector: "tumaet-ui-tab-list",
		host: {
			listeners: { "focusin": "revealFocusedTab($event)" },
			classAttribute: "tumaet-ui-tab-list tumaet:relative tumaet:flex tumaet:w-full tumaet:min-w-0 tumaet:max-w-full tumaet:overflow-x-auto tumaet:border-b tumaet:border-border"
		},
		queries: [{
			propertyName: "renderedTabs",
			predicate: TumAetUiTabComponent,
			descendants: true,
			isSignal: true
		}],
		hostDirectives: [{ directive: TabList }],
		ngImport: i0,
		template: "<ng-content />\n<span\n    class=\"tumaet-ui-tab-indicator\"\n    [class.tumaet-ui-tab-indicator-animated]=\"indicatorPosition().animate\"\n    aria-hidden=\"true\"\n    [style.width.px]=\"indicatorPosition().width\"\n    [style.transform]=\"indicatorTransform()\"\n></span>\n",
		styles: ["@layer tumaet-ui{:host{scrollbar-width:thin}.tumaet-ui-tab-indicator{position:absolute;inset-block-end:0;left:0;height:2px;background:var(--tumaet-ui-primary-color);pointer-events:none}.tumaet-ui-tab-indicator-animated{transition:width .25s cubic-bezier(.35,0,.25,1),transform .25s cubic-bezier(.35,0,.25,1)}@media(prefers-reduced-motion:reduce){.tumaet-ui-tab-indicator{transition:none}}}\n"],
		changeDetection: i0.ChangeDetectionStrategy.OnPush
	});
};
i0.ɵɵngDeclareClassMetadata({
	minVersion: "12.0.0",
	version: "22.3.2",
	ngImport: i0,
	type: TumAetUiTabListComponent,
	decorators: [{
		type: Component,
		args: [{
			selector: "tumaet-ui-tab-list",
			hostDirectives: [TabList],
			host: {
				class: "tumaet-ui-tab-list tumaet:relative tumaet:flex tumaet:w-full tumaet:min-w-0 tumaet:max-w-full tumaet:overflow-x-auto tumaet:border-b tumaet:border-border",
				"(focusin)": "revealFocusedTab($event)"
			},
			changeDetection: ChangeDetectionStrategy.OnPush,
			template: "<ng-content />\n<span\n    class=\"tumaet-ui-tab-indicator\"\n    [class.tumaet-ui-tab-indicator-animated]=\"indicatorPosition().animate\"\n    aria-hidden=\"true\"\n    [style.width.px]=\"indicatorPosition().width\"\n    [style.transform]=\"indicatorTransform()\"\n></span>\n",
			styles: ["@layer tumaet-ui{:host{scrollbar-width:thin}.tumaet-ui-tab-indicator{position:absolute;inset-block-end:0;left:0;height:2px;background:var(--tumaet-ui-primary-color);pointer-events:none}.tumaet-ui-tab-indicator-animated{transition:width .25s cubic-bezier(.35,0,.25,1),transform .25s cubic-bezier(.35,0,.25,1)}@media(prefers-reduced-motion:reduce){.tumaet-ui-tab-indicator{transition:none}}}\n"]
		}]
	}],
	ctorParameters: () => [],
	propDecorators: { renderedTabs: [{
		type: i0.ContentChildren,
		args: [i0.forwardRef(() => TumAetUiTabComponent), {
			descendants: true,
			isSignal: true
		}]
	}] }
});
var TumAetUiTabPanelComponent = class TumAetUiTabPanelComponent {
	tabsService = inject(TumAetUiTabsService);
	removeFromTabs;
	value = input.required(...ngDevMode ? [{ debugName: "value" }] : /* istanbul ignore next */ []);
	preserveContent = input(false, {
		...ngDevMode ? { debugName: "preserveContent" } : /* istanbul ignore next */ {},
		transform: booleanAttribute
	});
	fill = input(false, {
		...ngDevMode ? { debugName: "fill" } : /* istanbul ignore next */ {},
		transform: booleanAttribute
	});
	key = computed(() => tabKey(this.value()), ...ngDevMode ? [{ debugName: "key" }] : /* istanbul ignore next */ []);
	active = computed(() => this.tabsService.active() === this.value(), ...ngDevMode ? [{ debugName: "active" }] : /* istanbul ignore next */ []);
	ngOnInit() {
		this.removeFromTabs = this.tabsService.addPanel({ key: this.key });
	}
	ngOnDestroy() {
		this.removeFromTabs?.();
	}
	static ɵfac = i0.ɵɵngDeclareFactory({
		minVersion: "12.0.0",
		version: "22.3.2",
		ngImport: i0,
		type: TumAetUiTabPanelComponent,
		deps: [],
		target: i0.ɵɵFactoryTarget.Component
	});
	static ɵcmp = i0.ɵɵngDeclareComponent({
		minVersion: "17.0.0",
		version: "22.3.2",
		type: TumAetUiTabPanelComponent,
		isStandalone: true,
		selector: "tumaet-ui-tab-panel",
		inputs: {
			value: {
				classPropertyName: "value",
				publicName: "value",
				isSignal: true,
				isRequired: true,
				transformFunction: null
			},
			preserveContent: {
				classPropertyName: "preserveContent",
				publicName: "preserveContent",
				isSignal: true,
				isRequired: false,
				transformFunction: null
			},
			fill: {
				classPropertyName: "fill",
				publicName: "fill",
				isSignal: true,
				isRequired: false,
				transformFunction: null
			}
		},
		host: {
			properties: {
				"class.tumaet-ui-tab-panel-fill": "fill()",
				"hidden": "!active()",
				"attr.inert": "active() ? null : \"\"",
				"attr.data-state": "active() ? 'active' : 'inactive'"
			},
			classAttribute: "tumaet-ui-tab-panel tumaet:block"
		},
		ngImport: i0,
		template: `
        <div
            ngTabPanel
            #panel="ngTabPanel"
            class="tumaet-ui-tab-panel-content tumaet:focus-visible:outline tumaet:focus-visible:outline-2 tumaet:focus-visible:outline-focus"
            [value]="key()"
            [preserveContent]="preserveContent()"
            [hidden]="!panel.visible() || !active()"
        >
            <ng-template ngTabContent>
                @if (active() || preserveContent()) {
                    <ng-content />
                }
            </ng-template>
        </div>
    `,
		isInline: true,
		styles: ["@layer tumaet-ui{:host(.tumaet-ui-tab-panel-fill){height:100%;min-height:0}:host(.tumaet-ui-tab-panel-fill)>.tumaet-ui-tab-panel-content{height:100%;min-height:0}}\n"],
		dependencies: [{
			kind: "directive",
			type: TabPanel,
			selector: "[ngTabPanel]",
			inputs: ["id", "value"],
			exportAs: ["ngTabPanel"]
		}, {
			kind: "directive",
			type: TabContent,
			selector: "ng-template[ngTabContent]",
			exportAs: ["ngTabContent"]
		}],
		changeDetection: i0.ChangeDetectionStrategy.OnPush
	});
};
i0.ɵɵngDeclareClassMetadata({
	minVersion: "12.0.0",
	version: "22.3.2",
	ngImport: i0,
	type: TumAetUiTabPanelComponent,
	decorators: [{
		type: Component,
		args: [{
			selector: "tumaet-ui-tab-panel",
			imports: [TabPanel, TabContent],
			template: `
        <div
            ngTabPanel
            #panel="ngTabPanel"
            class="tumaet-ui-tab-panel-content tumaet:focus-visible:outline tumaet:focus-visible:outline-2 tumaet:focus-visible:outline-focus"
            [value]="key()"
            [preserveContent]="preserveContent()"
            [hidden]="!panel.visible() || !active()"
        >
            <ng-template ngTabContent>
                @if (active() || preserveContent()) {
                    <ng-content />
                }
            </ng-template>
        </div>
    `,
			host: {
				"[class.tumaet-ui-tab-panel-fill]": "fill()",
				class: "tumaet-ui-tab-panel tumaet:block",
				"[hidden]": "!active()",
				"[attr.inert]": "active() ? null : \"\"",
				"[attr.data-state]": "active() ? 'active' : 'inactive'"
			},
			changeDetection: ChangeDetectionStrategy.OnPush,
			styles: ["@layer tumaet-ui{:host(.tumaet-ui-tab-panel-fill){height:100%;min-height:0}:host(.tumaet-ui-tab-panel-fill)>.tumaet-ui-tab-panel-content{height:100%;min-height:0}}\n"]
		}]
	}],
	propDecorators: {
		value: [{
			type: i0.Input,
			args: [{
				isSignal: true,
				alias: "value",
				required: true
			}]
		}],
		preserveContent: [{
			type: i0.Input,
			args: [{
				isSignal: true,
				alias: "preserveContent",
				required: false
			}]
		}],
		fill: [{
			type: i0.Input,
			args: [{
				isSignal: true,
				alias: "fill",
				required: false
			}]
		}]
	}
});
var TumAetUiTabPanelsComponent = class TumAetUiTabPanelsComponent {
	static ɵfac = i0.ɵɵngDeclareFactory({
		minVersion: "12.0.0",
		version: "22.3.2",
		ngImport: i0,
		type: TumAetUiTabPanelsComponent,
		deps: [],
		target: i0.ɵɵFactoryTarget.Component
	});
	static ɵcmp = i0.ɵɵngDeclareComponent({
		minVersion: "14.0.0",
		version: "22.3.2",
		type: TumAetUiTabPanelsComponent,
		isStandalone: true,
		selector: "tumaet-ui-tab-panels",
		host: { classAttribute: "tumaet-ui-tab-panels" },
		ngImport: i0,
		template: "<ng-content />",
		isInline: true,
		styles: ["@layer tumaet-ui{:host{display:block;padding:calc(var(--tumaet-ui-spacing) * 3.5) calc(var(--tumaet-ui-spacing) * 4.5) calc(var(--tumaet-ui-spacing) * 4.5)}}\n"],
		changeDetection: i0.ChangeDetectionStrategy.OnPush
	});
};
i0.ɵɵngDeclareClassMetadata({
	minVersion: "12.0.0",
	version: "22.3.2",
	ngImport: i0,
	type: TumAetUiTabPanelsComponent,
	decorators: [{
		type: Component,
		args: [{
			selector: "tumaet-ui-tab-panels",
			template: "<ng-content />",
			host: { class: "tumaet-ui-tab-panels" },
			changeDetection: ChangeDetectionStrategy.OnPush,
			styles: ["@layer tumaet-ui{:host{display:block;padding:calc(var(--tumaet-ui-spacing) * 3.5) calc(var(--tumaet-ui-spacing) * 4.5) calc(var(--tumaet-ui-spacing) * 4.5)}}\n"]
		}]
	}]
});
var TumAetUiTabsComponent = class TumAetUiTabsComponent {
	tabsService = inject(TumAetUiTabsService);
	value = model(...ngDevMode ? [void 0, { debugName: "value" }] : /* istanbul ignore next */ []);
	constructor() {
		this.tabsService.register(this.value, (selected) => this.value.set(selected));
	}
	static ɵfac = i0.ɵɵngDeclareFactory({
		minVersion: "12.0.0",
		version: "22.3.2",
		ngImport: i0,
		type: TumAetUiTabsComponent,
		deps: [],
		target: i0.ɵɵFactoryTarget.Component
	});
	static ɵcmp = i0.ɵɵngDeclareComponent({
		minVersion: "17.0.0",
		version: "22.3.2",
		type: TumAetUiTabsComponent,
		isStandalone: true,
		selector: "tumaet-ui-tabs",
		inputs: { value: {
			classPropertyName: "value",
			publicName: "value",
			isSignal: true,
			isRequired: false,
			transformFunction: null
		} },
		outputs: { value: "valueChange" },
		host: {
			attributes: { "ngTabs": "" },
			classAttribute: "tumaet-ui-tabs tumaet:flex tumaet:w-full tumaet:min-w-0 tumaet:max-w-full tumaet:flex-col"
		},
		providers: [TumAetUiTabsService],
		hostDirectives: [{ directive: Tabs }],
		ngImport: i0,
		template: `
        <ng-content />
        @for (key of tabsService.keysWithoutPanel(); track key) {
            <div ngTabPanel [value]="key" hidden><ng-template ngTabContent /></div>
        }
    `,
		isInline: true,
		dependencies: [{
			kind: "directive",
			type: TabPanel,
			selector: "[ngTabPanel]",
			inputs: ["id", "value"],
			exportAs: ["ngTabPanel"]
		}, {
			kind: "directive",
			type: TabContent,
			selector: "ng-template[ngTabContent]",
			exportAs: ["ngTabContent"]
		}],
		changeDetection: i0.ChangeDetectionStrategy.OnPush
	});
};
i0.ɵɵngDeclareClassMetadata({
	minVersion: "12.0.0",
	version: "22.3.2",
	ngImport: i0,
	type: TumAetUiTabsComponent,
	decorators: [{
		type: Component,
		args: [{
			selector: "tumaet-ui-tabs",
			imports: [TabPanel, TabContent],
			template: `
        <ng-content />
        @for (key of tabsService.keysWithoutPanel(); track key) {
            <div ngTabPanel [value]="key" hidden><ng-template ngTabContent /></div>
        }
    `,
			hostDirectives: [Tabs],
			host: {
				ngTabs: "",
				class: "tumaet-ui-tabs tumaet:flex tumaet:w-full tumaet:min-w-0 tumaet:max-w-full tumaet:flex-col"
			},
			providers: [TumAetUiTabsService],
			changeDetection: ChangeDetectionStrategy.OnPush
		}]
	}],
	ctorParameters: () => [],
	propDecorators: { value: [{
		type: i0.Input,
		args: [{
			isSignal: true,
			alias: "value",
			required: false
		}]
	}, {
		type: i0.Output,
		args: ["valueChange"]
	}] }
});
export { TumAetUiTabComponent as a, TumAetUiTabListComponent as i, TumAetUiTabPanelsComponent as n, TumAetUiTabPanelComponent as r, TumAetUiTabsComponent as t };

//# sourceMappingURL=tabs-uYy4xx0g.mjs.map