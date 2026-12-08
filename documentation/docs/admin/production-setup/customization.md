---
id: customization
title: Customization
sidebar_label: Customization
last_reviewed: 2026-12-04
---

You can define the following custom assets for Artemis to be used
instead of the TUM defaults:

* The logo next to the “Artemis” heading on the navbar → `${artemisRunDirectory}/public/images/logo.png`
* The favicon → `${artemisRunDirectory}/logo/favicon.svg`
* The contact email address in the `application-{dev,prod}.yml` configuration file under the key `info.contact`
* Set `info.operatorName` (the operating organization), `info.operatorAdminName` (the administrator), and `info.universityName` (the university or institution) in your configuration. Meaningful values are required on every production core node, even when telemetry is disabled; development servers and test servers (`info.testServer: true`) start without them. The `/about` page displays the values that are set. The optional `info.contact` supplies the contact email address. Artemis also uses this information for the [telemetry](/admin/telemetry) service; `sendAdminDetails` controls transmission of the administrator's name and contact, not their display on the About page.
* The maximal number of plagiarism results stored per plagiarism checks in the `application-{dev,prod}.yml` configuration file under the key `artemis.plagiarism-checks.plagiarism-results-limit`
* Seasonal decorations under the key `info.seasonalFeaturesEnabled` (default `false`). When it is `true`, the navbar shows the logo `public/images/logo-christmas.svg` from 24 to 26 December in the time zone of the browser. To set it with an environment variable, write the name without separators: `INFO_SEASONALFEATURESENABLED=true`. `INFO_SEASONAL_FEATURES_ENABLED` sets a different, nested property and has no effect. If you replaced the logo, replace `logo-christmas.svg` as well or leave the setting off. The client reads the setting from `management/info`, so a change takes effect after a restart of the core nodes and a reload of the page.
