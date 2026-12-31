import enforceSignalApis from './enforce-signal-apis.mjs';
import enforceCleanupOnDestroy from './enforce-cleanup-on-destroy.mjs';
import preferSignalReactivityOverNgOnChanges from './prefer-signal-reactivity-over-ngonchanges.mjs';
import preferSignalTemplateState from './prefer-signal-template-state.mjs';
import noRawTailwindColorPalette from './no-raw-tailwind-color-palette.mjs';
import noBootstrapClasses from './no-bootstrap-classes.mjs';
import noBootstrapClassesInCode from './no-bootstrap-classes-in-code.mjs';
import noPrimengComponentClasses from './no-primeng-component-classes.mjs';
import requireChartAccessibleName from './require-chart-accessible-name.mjs';
import noNavigationInEffect from './no-navigation-in-effect.mjs';
import noNavigationInGuardOrResolver from './no-navigation-in-guard-or-resolver.mjs';
import noAsUnknownCast from './no-as-unknown-cast.mjs';
import noAsAnyCast from './no-as-any-cast.mjs';
import noBrowserMarkdownRenderer from './no-browser-markdown-renderer.mjs';
import noComponentRefSetInput from './no-component-ref-set-input.mjs';
import preferDeepClone from './prefer-deep-clone.mjs';
import noBindInTemplateBinding from './no-bind-in-template-binding.mjs';
import enforceButtonIntent from './enforce-button-intent.mjs';
import enforceTextAndButtonSizes from './enforce-text-and-button-sizes.mjs';
import sharingModuleBoundary from './sharing-module-boundary.mjs';
import noMonacoAddCommand from './no-monaco-add-command.mjs';

export default {
    rules: {
        'sharing-module-boundary': sharingModuleBoundary,
        'enforce-signal-apis': enforceSignalApis,
        'enforce-cleanup-on-destroy': enforceCleanupOnDestroy,
        'prefer-signal-reactivity-over-ngonchanges': preferSignalReactivityOverNgOnChanges,
        'prefer-signal-template-state': preferSignalTemplateState,
        'no-raw-tailwind-color-palette': noRawTailwindColorPalette,
        'no-bootstrap-classes': noBootstrapClasses,
        'no-bootstrap-classes-in-code': noBootstrapClassesInCode,
        'no-primeng-component-classes': noPrimengComponentClasses,
        'require-chart-accessible-name': requireChartAccessibleName,
        'no-navigation-in-effect': noNavigationInEffect,
        'no-navigation-in-guard-or-resolver': noNavigationInGuardOrResolver,
        'no-as-unknown-cast': noAsUnknownCast,
        'no-as-any-cast': noAsAnyCast,
        'no-browser-markdown-renderer': noBrowserMarkdownRenderer,
        'no-component-ref-set-input': noComponentRefSetInput,
        'prefer-deep-clone': preferDeepClone,
        'no-bind-in-template-binding': noBindInTemplateBinding,
        'enforce-button-intent': enforceButtonIntent,
        'enforce-text-and-button-sizes': enforceTextAndButtonSizes,
        'no-monaco-add-command': noMonacoAddCommand,
    },
};
