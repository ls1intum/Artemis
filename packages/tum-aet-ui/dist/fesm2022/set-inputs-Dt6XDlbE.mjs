import { reflectComponentType } from "@angular/core";
function setInputs(ref, values) {
	const declaredInputs = (ref.componentType ? reflectComponentType(ref.componentType)?.inputs : void 0) ?? [];
	for (const [name, value] of Object.entries(values)) {
		const publicName = declaredInputs.find((input) => input.propName === name)?.templateName ?? name;
		ref.setInput(publicName, value);
	}
}
export { setInputs as t };

//# sourceMappingURL=set-inputs-Dt6XDlbE.mjs.map