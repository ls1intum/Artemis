import { t as TUM_AET_UI_TRANSLATOR } from "./tumaet-ui-translations-CLGnB06W.mjs";
import * as i0 from "@angular/core";
import { ChangeDetectionStrategy, Component, computed, inject, input, linkedSignal } from "@angular/core";
var TumAetUiAvatarComponent = class TumAetUiAvatarComponent {
	translator = inject(TUM_AET_UI_TRANSLATOR);
	name = input.required(...ngDevMode ? [{ debugName: "name" }] : /* istanbul ignore next */ []);
	imageUrl = input(...ngDevMode ? [void 0, { debugName: "imageUrl" }] : /* istanbul ignore next */ []);
	size = input("default", ...ngDevMode ? [{ debugName: "size" }] : /* istanbul ignore next */ []);
	decorative = input(false, ...ngDevMode ? [{ debugName: "decorative" }] : /* istanbul ignore next */ []);
	failed = linkedSignal({
		...ngDevMode ? { debugName: "failed" } : /* istanbul ignore next */ {},
		source: this.imageUrl,
		computation: () => false
	});
	accessibleName = computed(() => {
		this.translator.translationChanges?.();
		return this.name().trim() || this.translator.translate("tumAetUi.avatar.unknown");
	}, ...ngDevMode ? [{ debugName: "accessibleName" }] : /* istanbul ignore next */ []);
	initials = computed(() => {
		const graphemes = (text) => Array.from(new Intl.Segmenter(void 0, { granularity: "grapheme" }).segment(text), (part) => part.segment);
		const words = this.name().trim().split(/\s+/).map((word) => graphemes(word).filter((part) => /\p{L}/u.test(part))).filter((letters) => letters.length);
		if (!words.length) return "?";
		return (words.length > 1 ? [words[0][0], words[words.length - 1][0]] : words[0].slice(0, 2)).join("").toLocaleUpperCase();
	}, ...ngDevMode ? [{ debugName: "initials" }] : /* istanbul ignore next */ []);
	static ɵfac = i0.ɵɵngDeclareFactory({
		minVersion: "12.0.0",
		version: "22.3.2",
		ngImport: i0,
		type: TumAetUiAvatarComponent,
		deps: [],
		target: i0.ɵɵFactoryTarget.Component
	});
	static ɵcmp = i0.ɵɵngDeclareComponent({
		minVersion: "17.0.0",
		version: "22.3.2",
		type: TumAetUiAvatarComponent,
		isStandalone: true,
		selector: "tumaet-ui-avatar",
		inputs: {
			name: {
				classPropertyName: "name",
				publicName: "name",
				isSignal: true,
				isRequired: true,
				transformFunction: null
			},
			imageUrl: {
				classPropertyName: "imageUrl",
				publicName: "imageUrl",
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
			decorative: {
				classPropertyName: "decorative",
				publicName: "decorative",
				isSignal: true,
				isRequired: false,
				transformFunction: null
			}
		},
		host: { properties: {
			"attr.role": "decorative() ? null : \"img\"",
			"attr.aria-label": "decorative() ? null : accessibleName()",
			"attr.aria-hidden": "decorative() ? \"true\" : null",
			"attr.data-size": "size()"
		} },
		ngImport: i0,
		template: "@if (imageUrl() && !failed()) {\n    <img [src]=\"imageUrl()\" alt=\"\" loading=\"lazy\" decoding=\"async\" (error)=\"failed.set(true)\" />\n} @else {\n    <span aria-hidden=\"true\">{{ initials() }}</span>\n}\n",
		styles: ["@layer tumaet-ui{:host{display:inline-flex;align-items:center;justify-content:center;flex:0 0 auto;width:2.25rem;height:2.25rem;overflow:hidden;border-radius:50%;background:var(--tumaet-ui-hover-background);color:var(--tumaet-ui-text-color);font-size:.875rem;font-weight:600}:host([data-size=\"small\"]){width:1.75rem;height:1.75rem;font-size:.75rem}:host([data-size=\"large\"]){width:3rem;height:3rem;font-size:1rem}img{width:100%;height:100%;object-fit:cover}}\n"],
		changeDetection: i0.ChangeDetectionStrategy.OnPush
	});
};
i0.ɵɵngDeclareClassMetadata({
	minVersion: "12.0.0",
	version: "22.3.2",
	ngImport: i0,
	type: TumAetUiAvatarComponent,
	decorators: [{
		type: Component,
		args: [{
			selector: "tumaet-ui-avatar",
			changeDetection: ChangeDetectionStrategy.OnPush,
			host: {
				"[attr.role]": "decorative() ? null : \"img\"",
				"[attr.aria-label]": "decorative() ? null : accessibleName()",
				"[attr.aria-hidden]": "decorative() ? \"true\" : null",
				"[attr.data-size]": "size()"
			},
			template: "@if (imageUrl() && !failed()) {\n    <img [src]=\"imageUrl()\" alt=\"\" loading=\"lazy\" decoding=\"async\" (error)=\"failed.set(true)\" />\n} @else {\n    <span aria-hidden=\"true\">{{ initials() }}</span>\n}\n",
			styles: ["@layer tumaet-ui{:host{display:inline-flex;align-items:center;justify-content:center;flex:0 0 auto;width:2.25rem;height:2.25rem;overflow:hidden;border-radius:50%;background:var(--tumaet-ui-hover-background);color:var(--tumaet-ui-text-color);font-size:.875rem;font-weight:600}:host([data-size=\"small\"]){width:1.75rem;height:1.75rem;font-size:.75rem}:host([data-size=\"large\"]){width:3rem;height:3rem;font-size:1rem}img{width:100%;height:100%;object-fit:cover}}\n"]
		}]
	}],
	propDecorators: {
		name: [{
			type: i0.Input,
			args: [{
				isSignal: true,
				alias: "name",
				required: true
			}]
		}],
		imageUrl: [{
			type: i0.Input,
			args: [{
				isSignal: true,
				alias: "imageUrl",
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
		decorative: [{
			type: i0.Input,
			args: [{
				isSignal: true,
				alias: "decorative",
				required: false
			}]
		}]
	}
});
export { TumAetUiAvatarComponent as t };

//# sourceMappingURL=avatar-DB6wZ8uz.mjs.map