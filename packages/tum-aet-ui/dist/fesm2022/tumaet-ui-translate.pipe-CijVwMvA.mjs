import { t as TUM_AET_UI_TRANSLATOR } from "./tumaet-ui-translations-CLGnB06W.mjs";
import * as i0 from "@angular/core";
import { Pipe, inject } from "@angular/core";
var TumAetUiTranslatePipe = class TumAetUiTranslatePipe {
	translator = inject(TUM_AET_UI_TRANSLATOR);
	transform(key, params) {
		if (!key) return "";
		this.translator.translationChanges?.();
		return this.translator.translate(key, params);
	}
	static ɵfac = i0.ɵɵngDeclareFactory({
		minVersion: "12.0.0",
		version: "22.3.2",
		ngImport: i0,
		type: TumAetUiTranslatePipe,
		deps: [],
		target: i0.ɵɵFactoryTarget.Pipe
	});
	static ɵpipe = i0.ɵɵngDeclarePipe({
		minVersion: "14.0.0",
		version: "22.3.2",
		ngImport: i0,
		type: TumAetUiTranslatePipe,
		isStandalone: true,
		name: "tumAetUiTranslate",
		pure: false
	});
};
i0.ɵɵngDeclareClassMetadata({
	minVersion: "12.0.0",
	version: "22.3.2",
	ngImport: i0,
	type: TumAetUiTranslatePipe,
	decorators: [{
		type: Pipe,
		args: [{
			name: "tumAetUiTranslate",
			pure: false
		}]
	}]
});
export { TumAetUiTranslatePipe as t };

//# sourceMappingURL=tumaet-ui-translate.pipe-CijVwMvA.mjs.map