---
name: client-conventions
description: Apply Artemis conventions when changing Angular application code or its TUM AET UI integration, migrating components, or fixing client lint violations.
---

# Artemis client conventions

Start with the component, its template and its co-located spec. Prefer standalone components.
For the relevant rules, open the matching section of the [client guide](../../documentation/docs/developer/guidelines/client-development.mdx).

- For a stale view, trace the write to the [signal the template reads](../../documentation/docs/developer/guidelines/client-development.mdx#zoneless-change-detection--signal-based-state).
- For a form, check [the control, validation and who owns the write](../../documentation/docs/developer/guidelines/client-development.mdx#forms).
- For a redirect, identify whether a [guard or resolver](../../documentation/docs/developer/guidelines/client-development.mdx#redirecting-from-guards-and-resolvers) makes the decision.
- For a migration, use the [before and after examples](reference/migration-recipes.md).

Run the [focused checks](../../documentation/docs/developer/guidelines/client-development.mdx#formatting-linting-and-type-checks)
for the affected files. Run `pnpm run lint` and `pnpm run prettier:check` for the full client.
Report the commands run and any browser behavior still unverified.

## Signal APIs in new and existing components

Use `input()` / `input.required()`, `output()`, `viewChild()` / `viewChild.required()`,
`viewChildren()`, `contentChild()` and `contentChildren()`. Use `signal()` and `computed()` for state,
`effect()` for external side effects and `inject()` for dependency injection.

The legacy decorators `@Input`, `@Output`, `@ViewChild`, `@ViewChildren`, `@ContentChild`, and
`@ContentChildren` are banned throughout the application, including co-located specs and test
helpers. `localRules/enforce-signal-apis` (`config/eslint/rules/enforce-signal-apis.mjs`) enforces this under
`src/main/webapp/app/` and `src/test/javascript/`. Use signal APIs when changing an existing
component; there is no unmigrated-module exception.

A `computed()`, `linkedSignal()`, `effect()` or `afterRenderEffect()` must read a signal, or it
never re-runs; a value that reads none is a constant and belongs in a plain `readonly` field
(`@angular-eslint/reactive-context-must-read-signal`, checked by `pnpm run type-check:client`).

Read a signal with `()` when checking its value; `@angular-eslint/no-uncalled-signals` catches
accidental checks of the signal function. Keep Angular lifecycle hooks synchronous. Delegate
work that awaits to a separate async method (`@angular-eslint/no-async-lifecycle-method`).
Do not repeat a declaration in a component's metadata arrays
(`@angular-eslint/no-duplicates-in-metadata-arrays`).

## Injection and services

Declare every `inject()` field before any other class member (`@angular-eslint/inject-at-top`).
Fields initialize in declaration order, so a getter called from an earlier initializer would read
`undefined` from a service declared further down.

Declare an application-wide service with `@Service()`, not `@Injectable({ providedIn: 'root' })`
(`@angular-eslint/prefer-service-decorator`, autofixable). `@Service()` rejects constructor
injection and cannot share a class with another Angular decorator. The rule still reports a `@Pipe`
that is also injected as a service, and its autofix then breaks `ng build` with NG1006 (Vitest
compiles JIT and does not notice), so keep `@Injectable` on such a pipe with a justified line-level
disable and do not autofix it. Other provider metadata also keeps `@Injectable`.

## Generated HTTP transport

Generated Observable APIs live in `src/main/webapp/app/openapi/api/*-api.ts`. GET resource
factories and their query parameter interfaces live in separate
`src/main/webapp/app/openapi/api/*-resources.ts` files. Import each from its matching file;
generation enables both `useHttpResource` and `separateResources`.
Create a component-owned resource once in its injection context so Angular cleans it up on
destruction. Keep Observable subscriptions when reads need independent failure handling and
cancellation. Change the server contract or generation inputs and regenerate; never edit generated
files by hand. See `documentation/docs/developer/openapi.mdx` for the generation commands.

## Checking access before a request

Ask `AccountService` before sending a request that needs more than a signed-in user, above all one
the client sends on its own (on sign-in, on page init, from the navbar): a refused request shows a
403 alert on the current page. Use its high-level methods such as `hasEditorAccess()` rather than
`hasAnyAuthorityDirect(IS_AT_LEAST_EDITOR)`, which counts an administrator whose session the server
does not grant the administrator rights. When no method fits, add one to `AccountService` and
`MockAccountService` instead of combining authorities, module features and passkey state in the
caller.

## `ngOnChanges` is banned

Use `computed()` or `effect()`. Enforced at error level by
`localRules/prefer-signal-reactivity-over-ngonchanges` (`config/eslint/rules/prefer-signal-reactivity-over-ngonchanges.mjs`)
across `src/main/webapp/app` and `src/test/javascript`, including specs
and undecorated base classes.

This is a consistency ban, not a correctness fix. Angular does call inherited `ngOnChanges` hooks
and does fire them for signal inputs, so existing uses are not dead code.

A genuinely unavoidable case, meaning you need `SimpleChanges.previousValue` or `isFirstChange()`,
or ordering before child initialisation, needs a detailed comment and a justified line-level
`eslint-disable-next-line`. `ngOnInit` and `ngOnDestroy` are unaffected.

## Template control flow

Use `@if`, `@for`, `@switch`. Never `*ngIf`, `*ngFor`, `*ngSwitch`.

Every `@switch` has a `@default` (`@angular-eslint/template/require-switch-default`). Use
`@default never;` when the cases cover the whole union or enum, so the strict template check
reports a missing case, and an empty `@default {}` otherwise. Both render nothing for an unmatched
value.

Bind styles with `[style.prop]`, `[style.prop.unit]` or `[style]`, never `[ngStyle]`
(`@angular-eslint/template/prefer-style-binding`); a constant is a static `style` attribute. Never
bind `outerHTML` (`@angular-eslint/template/no-outerhtml`).

Do not use `$any()` in templates (`@angular-eslint/template/no-any`). Prefer a typed template
reference for DOM input values and a typed component method for library event payloads.

## Images and keyboard order

Use `NgOptimizedImage` with `ngSrc` for images with known intrinsic dimensions or a positioned,
sized container for `fill`. Mark an image `priority` only when it is expected to be the largest
visible image on initial load. For arbitrary user images that must retain their intrinsic layout,
keep native `src` and use appropriate loading and decoding hints.

Give every `<img>` a useful, localized text alternative, or `alt=""` when the image is decorative
or already described next to it (`@angular-eslint/template/alt-text`). Keep keyboard focus in DOM
order; do not use a positive `tabindex` to reorder controls
(`@angular-eslint/template/no-positive-tabindex`). Move markup when the DOM order is wrong.

## Components created in code

Do not call `ComponentRef.setInput` in production code. It takes the input name as a plain string
and accepts any value, so a misspelled input only logs NG0303 at runtime (no exception) and the
component silently keeps its default. For a closed set of components, declare them in a template
with a `@switch`; the template compiler checks the inputs (`SidebarCardComponent`). When a
component has to be created in code, use `setInputs(ref, { ... })` from
`app/foundation/util/set-inputs.util`, which checks names and value types at compile time; a
value must have the declared type of its input, so `undefined` needs an input that allows it.
Inputs are named by class member, and an aliased input is set under its alias. When the component is chosen
from data, `switch` on the discriminant and pass component and data to one generic method
(`ExerciseDetailDirective.render`), because `InputSignal` is invariant and a lookup table cannot
tie a component to its data. `@tumaet/ui-angular/set-inputs` owns and exports the helper; the application utility re-exports the same implementation.

`localRules/no-component-ref-set-input` bans any use of the `setInput` member, also aliased or
destructured, at error level in production code of the application; specs are
exempt. The package helper, in the kit repository, is the only code that calls it. Pass `setInputs` a plain object and a ref to
one component type; a union of components is rejected.
`inputBinding`, `ngComponentOutlet` inputs and the `inputValues` of `TumAetUiDialogService` use
string names too and are no substitute; the rule does not cover them.

## Redirecting from guards and resolvers

A guard returns or emits `router.createUrlTree(...)`, or `new RedirectCommand(urlTree, options)`
when it needs `replaceUrl`, `skipLocationChange` or `state`. This also applies inside RxJS and
promise callbacks: return the redirect rather than throw it. The guards in one `canActivate`
array run together, and the first emitted result that is not `true`, in array order, wins.
A returned or emitted redirect waits for every guard ahead of it to return `true`; a thrown
`RedirectCommand` bypasses that ordering and can redirect before an earlier authority check
rejects the route.

A resolver returns or emits a `RedirectCommand`; a `UrlTree` returned from a resolver becomes
route data and does not redirect. Inside a resolver's RxJS operator or promise callback, it can
throw the `RedirectCommand` instead. The router cancels the running navigation with a redirect
that keeps its `replaceUrl` and `skipLocationChange`, and alerts shown before the throw still
appear.

Never call `router.navigate()` or `navigateByUrl()` in a guard or resolver. It cancels the running
navigation on the spot and starts a new one, so the original `replaceUrl` and
`skipLocationChange` are lost (Back then redirects forward again), a caller awaiting the original
navigation receives `false`, and the navigation still happens when another guard rejects the
route. A `return false` or `EMPTY` after the call changes nothing.

`localRules/no-navigation-in-guard-or-resolver` (`config/eslint/rules/no-navigation-in-guard-or-resolver.mjs`)
enforces this at error level under `src/main/webapp`. It follows the guard into nested callbacks,
into methods of its own class reached through `this`, and into functions of the same file. It is
file-local and does not resolve types, so it misses navigation in an injected service the guard
calls, a `Router` from a base-class field, `const router = this.router` or `injector.get(Router)`,
namespace imports, static helper calls and route objects without a marker key such as `path`.
Moving the call into a service silences the rule without fixing anything. A `catchError` after a
thrown redirect must rethrow what it does not handle.

In specs, use the real router (`TestBed.inject(Router)`, no `MockRouter`) and assert the result:
`router.serializeUrl(result as UrlTree)` for a returned redirect, or an `error` callback that
receives a `RedirectCommand` for a thrown one. Do not assert a `navigate` spy. For guard
combinations and browser history, route with `provideRouter(...)` and `provideLocationMocks()`
as in `src/main/webapp/app/localci/shared/localci-guard.spec.ts`.

## Form labels

Associate each visible form label with its native input using a matching `for` and `id`, or wrap
the input in the label. For a custom control, connect the label to the input inside the component,
not its host element. Use a heading or `span` for informational text that does not label a control;
give groups of controls an accessible group name. The
`@angular-eslint/template/label-has-associated-control` rule checks the label association, not
the element choice or group names, in TUM AET UI and the client template areas listed in
`eslint.config.mjs`.

## Points inputs

Enter points, bonus points and credits only with `jhi-points-input` (`PointsInputComponent`,
`app/shared-ui/tum-aet-ui-integration/points-input`), not with `<input type="number">`. It accepts `.` and `,` without grouping
and works with `ngModel`, `formControlName` and `formControl`. By default it accepts up to three decimal places.
For course precision, bind `[scoreAccuracy]` to the course's `accuracyOfScores` and handle `scorePrecision`.
Use `[previousValue]` only when the unchanged stored value may keep its precision. `[maxFractionDigits]`
limits typing without adding the validator. See [Points inputs](../../documentation/docs/developer/guidelines/client-development.mdx#points-inputs).

Bind `[min]` and `[max]` on the component (a native attribute does not validate
a custom control) and pass `inputId` for labels and E2E locators. In specs, type with `typeIntoInputNumber` from
`src/test/javascript/spec/helpers/input-number-test-helpers.ts`; the adapter writes a model value to its inner input
one microtask late, so await `fixture.whenStable()` before reading it. Percentages, durations and counts are not points.

## Copying objects

In production `src/main/webapp/app/**/*.ts`, use the wrappers in
`src/main/webapp/app/foundation/util/deep-clone.util.ts`:

- `deepClone(x)` detaches nested state while preserving supported prototypes.
- `cloneWith(x, { a, b })` deep-clones the source and applies overrides by reference.
- `hydrate(new Course(), dto)` gives a parsed DTO its prototype.

`config/eslint/rules/prefer-deep-clone.mjs` bans object spread, `Object.assign` and `structuredClone` in that
scope, even for plain objects; specs are exempt. `oxlint.config.mts` also restricts direct lodash
cloning imports. Array spread and object rest remain allowed.

Shallow copies share nested state; `structuredClone` loses custom prototypes such as `dayjs`.
Do not clone merely to notify a signal if nested identity must survive. For that case and the
child-input identity boundary, read the cloning section of `reference/migration-recipes.md`.

## Exercise update forms

The text, modeling, file upload, programming and quiz forms keep the exercise in an `ExerciseFormState`
(`src/main/webapp/app/exercise/util/exercise-form-state.ts`). It notifies on every write and keeps
the object, so what the form derives (footer reasons, status bar sections) is a `computed()`.

- Write only through the state: `[ngModel]="exercise.maxPoints"` with
  `(ngModelChange)="exerciseState.patch('maxPoints', $event)"`, never `[(ngModel)]="exercise.maxPoints"`;
  `exerciseState.update(...)` in code, also in HTTP callbacks.
- A child that writes a field the form derives state from emits `exerciseChange` with the same
  object; the form binds `[(exercise)]` to a setter that calls `set`, or
  `(exerciseChange)="exerciseState.set($event)"`.
- Derive validity from the model with `src/main/webapp/app/exercise/util/exercise-validation.util.ts`,
  never from `NgModel.valid` or `control.errors`, and never keep it in sync with a `valueChanges`
  subscription. A child exposes what only it knows as a signal (`isTitleDisallowed`, `invalidControlNames`).
- Do not copy the exercise per edit: a new reference re-runs what every child derives from it and
  re-creates rows tracked by identity.

Details: the _Exercise update forms_ subsection of
`documentation/docs/developer/guidelines/client-development.mdx`.

## Styling

### Colours, text sizes, buttons and corners

These are the same on every page, and CI fails on everything else. The colours with their meaning, a list of replacements and the
exceptions are in [Client Colors and Sizes](../../documentation/docs/developer/guidelines/client-colors-and-sizes.mdx). Read it before you
style something.

| | Write | Never write |
| --- | --- | --- |
| Colour | `text-muted-color`, `text-state-danger`, `bg-surface-raised`, `bg-(--primary-bg)`; in a stylesheet `var(--danger)`; a lighter variant with `color-mix()` | `#fff`, `rgb()`, `white`, `text-red-500`, `bg-white`, `text-(--danger)`, `--p-*`, `--bs-*`, names of other libraries such as `bg-muted` or `text-foreground`, a new variable with a colour |
| Text | Nothing: text has 14px, `h1` to `h3` have 18px, `h4` to `h6` 14px semibold. `text-xs` (12px) for secondary details; in a stylesheet `var(--text-xs)` | `text-base`, `text-xl`, `text-[13px]`, `font-size: 1rem`, `fontSize: 13` |
| Button | `<button tumAetUiButton severity="…">`, 32px high everywhere; `variant` for less emphasis; `size-8 p-0!` for a button with only an icon | `h-10`, `py-1`, `text-xs` or `size="small"` on a button; a `<button>` with its own border or background; a link with `bg-primary` |
| Corner | `rounded` (4px) for sidebars, title bars, footers, content panels and small labels; `rounded-lg` (8px) for cards, boxes, dialogs, buttons and inputs; in a stylesheet `var(--radius)` and `var(--radius-lg)`; `rounded-full` only for a circle or a pill of one line | `rounded-md`, `rounded-xl`, `rounded-[8px]`, `border-radius: 8px`, a new variable with a radius |
| Icon | `<fa-icon size="2x">` | `class="text-2xl"` |

- Choose a colour by its meaning and not by its look. The checks do not notice a wrong meaning.
- A `<button>` that looks like a link or a row of a list has the classes `border-0 bg-transparent`. A button that is lower on purpose, such as
  a link inside a sentence, needs `min-height: 0` in the stylesheet and a `data-button-size-reason` in the template.
- An element with a rendered document has the class `markdown-preview`.
- Do not add an exception (`data-button-size-reason`, a disable comment, an entry in `central-colors.spec.mjs` or `corner-radius.spec.mjs`) to make a check pass. It is only
  for something that is not a usual text or button. If a design needs another colour, size or corner, stop and ask.
- Check with `pnpm run lint`, `pnpm run stylelint` and `pnpm run test:rules`. For one file, use `pnpm exec eslint <file>` or
  `pnpm exec stylelint <file>`.

### Components, icons and buttons

Use TUM AET UI components and Tailwind v4 utilities. Import each component from its own entry point,
`@tumaet/ui-angular/<component>` (one of the `exports` of the installed package), never from the
package root `@tumaet/ui-angular`: the build splits code per file, so the root puts every component that any
route uses into the first download. The linter rejects the root and reads the entry points from the installed
package. Bootstrap, ng-bootstrap and PrimeNG are removed from the client; do not add them again.

Import each FontAwesome icon from its own module for the same reason,
`import { faTrash } from '@fortawesome/free-solid-svg-icons/faTrash'` (and `free-regular-svg-icons`), never from
the package root. The linter rejects the root; after a merge, `node supporting_scripts/client/migrate-fontawesome-imports.mjs`
rewrites it. The build maps the import to an ES module that `pnpm run prebuild` generates.

Choose button severity by the established action family and its context, following
[Button intent and hierarchy](../../documentation/docs/developer/guidelines/client-theming.mdx#button-intent-and-hierarchy).
Across the client, preserve blue workflow/navigation/Create/Save, yellow authoring/configuration, blue
(`info`) analytics/assessment, green preview/reference and positive execution/activation, red destructive/stop
or consequential bulk actions, and neutral utilities consistently across course lists, exam lists
and details. Use variants and grouping for
emphasis rather than changing an action's category. Equivalent utilities share a severity;
an exercise toolbar may contain several action families. Data transfer is a distinct functional
category: standalone import/export/download buttons, including report exports and dialog launchers,
use gray `secondary`; menu entries retain menu styling. Neutral `secondary` is an
enabled gray-toned utility style, independent of disabled state. Distinguish action colours from
status/validation feedback.
Let TUM AET UI choose the contrasting foreground; do not override button text or icon colours.

Button colors have one light/dark source: the Button palette blocks of the TUM AET UI theme, using
`--tumaet-ui-button-<severity>-background`, `-contrast` and `-foreground`; Artemis overrides a few of them in
`src/main/webapp/tailwind.css`. Keep button-only adjustments separate from status colors. Prefer native
`tumAetUiButton`; all buttons have the same size (see above). Attribute-selector components that already own a native button
host use `tumAetUiButtonClasses()` rather than attaching a second component to that element.
Trace reset/cancel/retry handlers: saved-work deletion/overrides stay danger, ordinary view refresh
is secondary, and persisted grading resets are danger. Conditional Create/Edit uses primary/warn;
ordinary Save stays primary. Selected-state colors are separate; use a solid semantic variant on a
colored selected row when text/outlined contrast would be insufficient. Remove local color
hover/foreground overrides when migrating. Run `pnpm run test:rules` after changing an Artemis token
override (`config/eslint/rules/tum-aet-ui-integration.spec.mjs` checks which tokens Artemis overrides,
`central-colors.spec.mjs` the contrast of its state colours) and retain
permission/feature/disabled/loading/submit behavior.

The client lint gate enforces `localRules/enforce-button-intent` in external and inline application
templates. Common labels (resolved through the English catalog) must match their action family;
native TUM buttons cannot override their palette with local color classes/styles. Use the component's
`ariaLabel` input when an icon-only `<tumaet-ui-button>` needs a name;
an `aria-label` on its wrapper does not name the native button. For an opaque action
label, declare `data-button-intent`; for a contextual exception, also declare a static
`data-button-intent-reason` describing the behavior. Preserve destructive cancellation/editing and
documented variant-authoring exceptions rather than recoloring them from their labels. Semantic
selection controls and a provably disabled green completion state remain distinct from actions.
Do not use a generic lint suppression. Unknown dynamic labels/severities still need behavioral
tests and review. Run `pnpm run test:rules` and `pnpm run lint` after changing this policy.

`localRules/no-raw-tailwind-color-palette` enforces the palette part across
`src/main/webapp/app/**/*.html`. Every module is in
`migratedModules` of `config/eslint/client-lint-settings.mjs`, and lint keeps the removed libraries out of them: it rejects
Bootstrap classes in external and inline templates (`localRules/no-bootstrap-classes`), Bootstrap class
names built in TypeScript (`localRules/no-bootstrap-classes-in-code`), PrimeNG root classes such as
`class="p-button"` (`localRules/no-primeng-component-classes`),
imports of PrimeNG, ng-bootstrap and Bootstrap (specs included), and, in Stylelint, `--bs-*` and `--p-*`
values, hex and `rgb()` colours, PrimeNG selectors and Bootstrap component selectors.
Add a new module to `migratedModules`, to the Stylelint override and to the `@source` list of
`tailwind.css`; `pnpm run test:rules` checks that the three agree.

Tailwind utilities are in the cascade layer `utilities`. The element defaults in
`src/main/webapp/content/css/base.css` (`p`, `h1` to `h6`, `ul`, `a`) are in the layer `base`, so a utility
overrides them without a modifier. The styles of TUM AET UI are in the layer `tumaet-ui`, between the two, so a
utility on a TUM AET UI component overrides the component, too. The stylesheets of the application components are not in a
layer and win over every utility, as does a style that a component sets inline: write the important modifier where a
utility has to override one of them (`mb-6!`). Bootstrap used the
spacing names with another scale for the steps 3 to 5 (16, 24 and 48px against Tailwind's 12, 16 and 20px); markup
from an old branch needs `mb-3` to `mb-4`, `mb-4` to `mb-6` and `mb-5` to `mb-12`. See _Spacing utilities_ in
`documentation/docs/developer/guidelines/client-development.mdx`.

Stylesheets are plain CSS; the client has no Sass. Write the full selector of every rule and do not nest
rules: the view encapsulation of Angular scopes a nested selector differently (`:host { &.open { … } }`
matches nothing), and Stylelint rejects it. Use the tokens of `content/css/themes/light.css` through
`var(--token)`; a token gets a value in `themes/dark.css` only if it differs in the dark theme. Share rules
between components with `styleUrls`, not with `@import`, and do not write vendor prefixes. After a change
to a global stylesheet, the tokens or many component stylesheets, compare the client before and after with
`supporting_scripts/client/style-comparison`
(`documentation/docs/developer/client-style-comparison.mdx`).

If TUM AET UI lacks a reusable capability, add or evolve a package component in the kit repository,
[ls1intum/tum-aet-ui-angular](https://github.com/ls1intum/tum-aet-ui-angular), around native HTML, Angular Aria
(`@angular/aria`, for composite widgets such as menus and tabs), or stable Angular CDK primitives, and keep
Artemis-specific composition in the application. Adopt the release with a version update of `@tumaet/ui-angular`:
one exact stable version in `package.json` (`config/eslint/rules/tum-aet-ui-dependency.spec.mjs` rejects ranges,
prereleases and `file:` or `workspace:` specifiers), and a translation for every new `tumAetUi.*` key in
`artemis-tumaet-ui-translator.ts`. Never add the kit source to this repository. See
`documentation/docs/developer/guidelines/tum-aet-ui-kit.mdx`.

## Data tables

A table that is the main content of a page or a large dialog sits in `tumaet-ui-table-layout`: a toolbar of at most
40px that never wraps, a body that is the only part that scrolls under a sticky 30px column header, and a footer of at
most 40px with `tumaet-ui-paginator`. Slot nodes (`tumAetUiTableToolbar`, `tumAetUiTableFooter`) must not sit directly
in an `@if` (NG8011): use `[hidden]`. See
[Data tables](../../documentation/docs/developer/guidelines/client-development.mdx#data-tables).

## Duplicate dependencies

The production client resolves each package to one version. `pnpm run check:duplicate-dependencies` (Client Code Style
job) fails on a second version. Align with `pnpm why <package>`, a bump or a scoped override in `pnpm-workspace.yaml`;
use `supporting_scripts/client/duplicate-dependencies-allowlist.json` only with a reason, and remove the entry as soon
as the duplicate is gone. Do not add a direct dependency that overlaps one we already ship. Details:
[Duplicate dependencies](../../documentation/docs/developer/guidelines/client-development.mdx#duplicate-dependencies).

## Tools fetched on demand

The scripts for knip and Lighthouse fetch an exact version with `pnpm dlx`.
Each declares its version as a constant under a `// renovate:` comment. Follow that pattern for a tool that only a
script uses instead of adding a dependency. Details:
[Tools fetched on demand](../../documentation/docs/developer/guidelines/client-development.mdx#tools-fetched-on-demand).

## Importing Apollon

The root `@tumaet/apollon` is the whole modeling editor (about 1.3 MB raw). Import `importDiagram`, `UMLDiagramType`,
`getAssessmentNameForArtemis`, the Y.Doc helpers and the `UMLModel` type from `@tumaet/apollon/model`.
`no-restricted-imports` rejects those values from the root. Only code that creates or renders an editor imports from the root.
A component that uses `ModelingEditorComponent` outside a `@defer` block loads the editor with every route that imports it.
Inside `@defer` the import is lazy only if the editor component is standalone and the file references it nowhere else, such as
in a query (`viewChild`) or in the class body. Details:
[Importing Apollon](../../documentation/docs/developer/guidelines/client-development.mdx#importing-apollon).

## Loading the diagram editor

A page that does not show a diagram must not download the Apollon editor (about 330 KB compressed). Put
`<jhi-modeling-editor>` and components that create it in `@defer (on idle)` (`on immediate` where it is needed at once), load
`ApollonEditor` with `import()` where code only sometimes needs it, and use `import type` for types. An exam
prefetches the deferred modeling submission when it starts (best effort: a failure is ignored and the block loads the chunk itself), and
every deferred block of an exam page has an `@error` block. Code that continues after an `import()` checks that its component still
exists. In a spec use `DeferBlockBehavior.Manual`. Details:
[Loading the diagram editor](../../documentation/docs/developer/guidelines/client-development.mdx#loading-the-diagram-editor).

## Other rules worth knowing

Prefer `undefined` over `null`. Aim for full type safety; `localRules/no-as-any-cast` and
`localRules/no-as-unknown-cast` block the usual escape hatches. Filenames are kebab-case.

Full guidance: `documentation/docs/developer/guidelines/client-development.mdx`.
