---
id: customization
title: Customization
sidebar_label: Customization
last_reviewed: 2026-12-20
---

import Image, {ImageSize} from "../../../src/components/Image/Image";
import exerciseStatementStylesheetEditor from "./assets/customization/exercise-statement-stylesheet-editor.png";
import exerciseStatementStyles from "./assets/customization/exercise-statement-styles.png";

You can define the following custom assets for Artemis to be used
instead of the TUM defaults:

* The logo next to the “Artemis” heading on the navbar → `${artemisRunDirectory}/public/images/logo.png`
* The favicon → `${artemisRunDirectory}/logo/favicon.svg`
* The contact email address in the `application-{dev,prod}.yml` configuration file under the key `info.contact`.
  Artemis publishes this address at `/.well-known/security.txt` for vulnerability reports. If the setting is absent or blank, the file
  lists `artemis@xcit.tum.de`. Set a monitored local mailbox so researchers can reach the operators of your deployment directly.
  The fallback applies only to `security.txt` and leaves the administrator email settings unchanged.
* Set `info.operatorName` (the operating organization), `info.operatorAdminName` (the administrator), and `info.universityName` (the university or institution) in your configuration. Meaningful values are required on every production core node, even when telemetry is disabled; development servers and test servers (`info.testServer: true`) start without them. The `/about` page displays the values that are set. The optional `info.contact` supplies the contact email address. Artemis also uses this information for the [telemetry](/admin/telemetry) service; `sendAdminDetails` controls transmission of the administrator's name and contact, not their display on the About page.
* The maximal number of plagiarism results stored per plagiarism checks in the `application-{dev,prod}.yml` configuration file under the key `artemis.plagiarism-checks.plagiarism-results-limit`
* Seasonal decorations under the key `info.seasonalFeaturesEnabled` (default `false`). When it is `true`, the navbar shows the logo `public/images/logo-christmas.svg` from 24 to 26 December in the time zone of the browser. To set it with an environment variable, write the name without separators: `INFO_SEASONALFEATURESENABLED=true`. `INFO_SEASONAL_FEATURES_ENABLED` sets a different, nested property and has no effect. If you replaced the logo, replace `logo-christmas.svg` as well or leave the setting off. The client reads the setting from `management/info`, so a change takes effect after a restart of the core nodes and a reload of the page.

## Style exercise problem statements

Starting with Artemis 10.9, you can give existing exercise markup a shared appearance across your instance.
Artemis serves one deployment file, `${artemisRunDirectory}/public/exercise-statement.css`. You can
manage it through **Administration → Exercise styles** or provision it with tools such as
Ansible and Docker. The administration page reads the same file used by the exercise views. It shows the
current CSS, provides a preview, and saves edits when the Artemis process has write access.

<Image src={exerciseStatementStylesheetEditor} size={ImageSize.large}
       alt="Admin editor showing the CSS rule, the HTML to paste into a problem statement, and the rendered hint"
       caption="Using the exercise-hint class in a problem statement" />

For a deployment-managed file, create `./exercise-statement.css` on the Docker host and mount it
read-only. Admins can still view its contents in Artemis:

```yaml
volumes:
  - ./exercise-statement.css:/opt/artemis/public/exercise-statement.css:ro
```

If Ansible replaces files by renaming a temporary file, bind-mount the directory
(`./public:/opt/artemis/public:ro`) so the container sees the replacement. A single-file bind mount
continues to refer to the originally mounted file.

To allow edits in a container, use a writable mount and give the Artemis process write permission.
To start with an empty stylesheet, mount a writable `public/` directory. Artemis creates the CSS file
on the first save.

For a multi-core deployment, choose how to distribute edits across the cores:

* **Edit in Artemis:** Mount the same writable shared file or directory on every core. A save updates that file, and every core serves the change on the next page reload.
* **Edit in Ansible or Docker:** Distribute identical copies to every core and mount them read-only. Admins can inspect the deployed CSS and its preview on the administration page.

The editor detects changes made since you opened the file and keeps your draft if saving would overwrite
a newer revision. Coordinate edits with deployments that write the file concurrently. For an
Ansible-managed file, a read-only mount also prevents local edits from diverging from your playbook.

Artemis loads the file when a problem statement is first displayed and applies its selectors inside the
rendered statement, including the editor preview and exam view. Use ordinary CSS selectors, pseudo-elements
and conditional rules such as `@media`, `@supports` and `@container`. Global definitions such as
`@font-face` and `@keyframes` are discarded. For example, this rule styles an existing `<div class="exercise-hint">`:

```css
.exercise-hint {
    border-inline-start: 0.25rem solid currentColor;
    padding-inline-start: 0.75rem;
}

.exercise-hint::before {
    content: "ⓘ ";
}
```

<Image src={exerciseStatementStyles} size={ImageSize.large}
       alt="A student’s exercise instructions with a hint marked by a vertical border and an information symbol"
       caption="The exercise-hint class in the student view of a text exercise" />

The browser needs native CSS scope rules (`CSSScopeRule`) and constructable stylesheets
(`adoptedStyleSheets`). Older browsers display the default exercise formatting.

Limit write access to trusted administrators. The rules can change how students see exercise
content and its URLs can load resources. Put essential instructions in the problem statement text so
they are available when the stylesheet is absent. Use root-relative paths for local images.

If existing statements embed a shared `<style>` block, copy the CSS rules from that block into the
file once. The classes already present in the exercises then pick up the rules. Artemis reuses the loaded stylesheet when students switch exercises in the same tab.
Reload the Artemis page to pick up a saved or externally deployed change. Once you have checked the preview and student view, remove any reverse-proxy
rule that injects the old stylesheet globally. The default installation serves an empty stylesheet.
