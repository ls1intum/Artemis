import * as i0 from "@angular/core";
import { ChangeDetectionStrategy, Component, Directive, booleanAttribute, computed, contentChild, input } from "@angular/core";
const BASE$1 = "tumaet-ui-list-item-action tumaet:flex tumaet:w-full tumaet:items-center tumaet:gap-2 tumaet:border-0 tumaet:px-4 tumaet:py-3 tumaet:text-start tumaet:text-base tumaet:no-underline tumaet:focus-visible:outline tumaet:focus-visible:outline-2 tumaet:focus-visible:outline-focus tumaet:focus-visible:-outline-offset-2";
const INACTIVE = "tumaet:cursor-pointer tumaet:bg-transparent tumaet:text-text tumaet:hover:bg-hover-background tumaet:hover:text-text-hover";
const ACTIVE = "tumaet:cursor-pointer tumaet:bg-highlight-background tumaet:font-medium tumaet:text-highlight";
var TumAetUiListItemActionDirective = class TumAetUiListItemActionDirective {
	active = input(false, {
		...ngDevMode ? { debugName: "active" } : /* istanbul ignore next */ {},
		transform: booleanAttribute
	});
	hostClasses = computed(() => `${BASE$1} ${this.active() ? ACTIVE : INACTIVE}`, ...ngDevMode ? [{ debugName: "hostClasses" }] : /* istanbul ignore next */ []);
	static ɵfac = i0.ɵɵngDeclareFactory({
		minVersion: "12.0.0",
		version: "22.3.2",
		ngImport: i0,
		type: TumAetUiListItemActionDirective,
		deps: [],
		target: i0.ɵɵFactoryTarget.Directive
	});
	static ɵdir = i0.ɵɵngDeclareDirective({
		minVersion: "17.1.0",
		version: "22.3.2",
		type: TumAetUiListItemActionDirective,
		isStandalone: true,
		selector: "a[tumAetUiListItemAction], button[tumAetUiListItemAction]",
		inputs: { active: {
			classPropertyName: "active",
			publicName: "active",
			isSignal: true,
			isRequired: false,
			transformFunction: null
		} },
		host: { properties: {
			"class": "hostClasses()",
			"attr.aria-current": "active() ? \"page\" : null"
		} },
		ngImport: i0
	});
};
i0.ɵɵngDeclareClassMetadata({
	minVersion: "12.0.0",
	version: "22.3.2",
	ngImport: i0,
	type: TumAetUiListItemActionDirective,
	decorators: [{
		type: Directive,
		args: [{
			selector: "a[tumAetUiListItemAction], button[tumAetUiListItemAction]",
			host: {
				"[class]": "hostClasses()",
				"[attr.aria-current]": "active() ? \"page\" : null"
			}
		}]
	}],
	propDecorators: { active: [{
		type: i0.Input,
		args: [{
			isSignal: true,
			alias: "active",
			required: false
		}]
	}] }
});
const BASE = "tumaet-ui-list-item tumaet:flex tumaet:min-w-0 tumaet:border-t tumaet:border-border tumaet:text-text tumaet:first:border-t-0";
const STACKED = "tumaet:flex-col";
const INLINE = "tumaet:flex-row tumaet:items-center tumaet:justify-between tumaet:gap-3";
const OWN_PADDING = "tumaet:px-4 tumaet:py-3";
var TumAetUiListItemDirective = class TumAetUiListItemDirective {
	inline = input(false, {
		...ngDevMode ? { debugName: "inline" } : /* istanbul ignore next */ {},
		transform: booleanAttribute
	});
	action = contentChild(TumAetUiListItemActionDirective, ...ngDevMode ? [{ debugName: "action" }] : /* istanbul ignore next */ []);
	hostClasses = computed(() => {
		const direction = this.inline() ? INLINE : STACKED;
		return this.action() ? `${BASE} ${direction}` : `${BASE} ${direction} ${OWN_PADDING}`;
	}, ...ngDevMode ? [{ debugName: "hostClasses" }] : /* istanbul ignore next */ []);
	static ɵfac = i0.ɵɵngDeclareFactory({
		minVersion: "12.0.0",
		version: "22.3.2",
		ngImport: i0,
		type: TumAetUiListItemDirective,
		deps: [],
		target: i0.ɵɵFactoryTarget.Directive
	});
	static ɵdir = i0.ɵɵngDeclareDirective({
		minVersion: "17.2.0",
		version: "22.3.2",
		type: TumAetUiListItemDirective,
		isStandalone: true,
		selector: "li[tumAetUiListItem]",
		inputs: { inline: {
			classPropertyName: "inline",
			publicName: "inline",
			isSignal: true,
			isRequired: false,
			transformFunction: null
		} },
		host: { properties: { "class": "hostClasses()" } },
		queries: [{
			propertyName: "action",
			first: true,
			predicate: TumAetUiListItemActionDirective,
			descendants: true,
			isSignal: true
		}],
		ngImport: i0
	});
};
i0.ɵɵngDeclareClassMetadata({
	minVersion: "12.0.0",
	version: "22.3.2",
	ngImport: i0,
	type: TumAetUiListItemDirective,
	decorators: [{
		type: Directive,
		args: [{
			selector: "li[tumAetUiListItem]",
			host: { "[class]": "hostClasses()" }
		}]
	}],
	propDecorators: {
		inline: [{
			type: i0.Input,
			args: [{
				isSignal: true,
				alias: "inline",
				required: false
			}]
		}],
		action: [{
			type: i0.ContentChild,
			args: [i0.forwardRef(() => TumAetUiListItemActionDirective), { isSignal: true }]
		}]
	}
});
var TumAetUiListComponent = class TumAetUiListComponent {
	ariaLabel = input(...ngDevMode ? [void 0, { debugName: "ariaLabel" }] : /* istanbul ignore next */ []);
	ariaLabelledBy = input(...ngDevMode ? [void 0, { debugName: "ariaLabelledBy" }] : /* istanbul ignore next */ []);
	static ɵfac = i0.ɵɵngDeclareFactory({
		minVersion: "12.0.0",
		version: "22.3.2",
		ngImport: i0,
		type: TumAetUiListComponent,
		deps: [],
		target: i0.ɵɵFactoryTarget.Component
	});
	static ɵcmp = i0.ɵɵngDeclareComponent({
		minVersion: "17.1.0",
		version: "22.3.2",
		type: TumAetUiListComponent,
		isStandalone: true,
		selector: "tumaet-ui-list",
		inputs: {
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
		host: { classAttribute: "tumaet-ui-list" },
		ngImport: i0,
		template: "<ul\n    role=\"list\"\n    class=\"tumaet-ui-list-items tumaet:m-0 tumaet:flex tumaet:list-none tumaet:flex-col tumaet:p-0\"\n    [attr.aria-label]=\"ariaLabel()\"\n    [attr.aria-labelledby]=\"ariaLabelledBy()\"\n>\n    <ng-content />\n</ul>\n",
		styles: ["@layer tumaet-ui{:host{display:block}.tumaet-ui-list-items{border:1px solid var(--tumaet-ui-border-color);border-radius:var(--tumaet-ui-radius-md);overflow:hidden}}\n"],
		changeDetection: i0.ChangeDetectionStrategy.OnPush
	});
};
i0.ɵɵngDeclareClassMetadata({
	minVersion: "12.0.0",
	version: "22.3.2",
	ngImport: i0,
	type: TumAetUiListComponent,
	decorators: [{
		type: Component,
		args: [{
			selector: "tumaet-ui-list",
			host: { class: "tumaet-ui-list" },
			changeDetection: ChangeDetectionStrategy.OnPush,
			template: "<ul\n    role=\"list\"\n    class=\"tumaet-ui-list-items tumaet:m-0 tumaet:flex tumaet:list-none tumaet:flex-col tumaet:p-0\"\n    [attr.aria-label]=\"ariaLabel()\"\n    [attr.aria-labelledby]=\"ariaLabelledBy()\"\n>\n    <ng-content />\n</ul>\n",
			styles: ["@layer tumaet-ui{:host{display:block}.tumaet-ui-list-items{border:1px solid var(--tumaet-ui-border-color);border-radius:var(--tumaet-ui-radius-md);overflow:hidden}}\n"]
		}]
	}],
	propDecorators: {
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
		}]
	}
});
export { TumAetUiListItemDirective as n, TumAetUiListItemActionDirective as r, TumAetUiListComponent as t };

//# sourceMappingURL=list-CKLd3d3S.mjs.map