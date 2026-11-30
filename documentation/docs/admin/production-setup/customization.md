---
id: customization
title: Customization
sidebar_label: Customization
last_reviewed: 2026-11-30
---

import Image, {ImageSize} from "../../../src/components/Image/Image";
import exerciseStatementStyles from "./assets/customization/exercise-statement-styles.png";

You can define the following custom assets for Artemis to be used
instead of the TUM defaults:

* The logo next to the “Artemis” heading on the navbar → `${artemisRunDirectory}/public/images/logo.png`
* The favicon → `${artemisRunDirectory}/logo/favicon.svg`
* The contact email address in the `application-{dev,prod}.yml` configuration file under the key `info.contact`
* Set `info.operatorName` (the operating organization), `info.operatorAdminName` (the administrator), and `info.universityName` (the university or institution) in your configuration. Meaningful values are required on every production core node, even when telemetry is disabled; development servers and test servers (`info.testServer: true`) start without them. The `/about` page displays the values that are set. The optional `info.contact` supplies the contact email address. Artemis also uses this information for the [telemetry](/admin/telemetry) service; `sendAdminDetails` controls transmission of the administrator's name and contact, not their display on the About page.
* The maximal number of plagiarism results stored per plagiarism checks in the `application-{dev,prod}.yml` configuration file under the key `artemis.plagiarism-checks.plagiarism-results-limit`

## Style exercise problem statements

Starting with Artemis 10.9, you can give existing exercise markup a shared appearance across your instance.
Place your CSS rules in `${artemisRunDirectory}/public/exercise-statement.css` on each core node. The
standard container mount for a single file is:

```yaml
volumes:
  - ./exercise-statement.css:/opt/artemis/public/exercise-statement.css:ro
```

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

Keep this file under deployment administrator control. Its rules can change how students see exercise
content and its URLs can load resources. Put essential instructions in the problem statement text so
they are available when the stylesheet is absent. Use root-relative paths for local images.

If existing statements embed a shared `<style>` block, copy the CSS rules from that block into the
file once. The classes already present in the exercises then pick up the rules. Reload the Artemis page
after replacing the file. Once you have checked the preview and student view, remove any reverse-proxy
rule that injects the old stylesheet globally. The default installation serves an empty stylesheet.
