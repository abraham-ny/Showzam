# Google Sheets

`setup()` creates the tabs and headers.

## Admin panel
Add `Admin.gs` and an HTML file named `AdminPanel` to the Apps Script project, save, and reload the spreadsheet. A **Showzam** menu appears with **Admin panel**: provider switches and limits, app settings, affiliates, announcements, campaigns, clips and usage statistics, with input checks. It works only inside the spreadsheet, for its editors, and needs no new web deployment.

- **Config** (`key`, `value`): `flag_clips`, `minimum_supported_version_code`, `update_threshold_days` (30 to 3650). Other keys are not sent to the app.
- **Providers**: `provider_id` is `wyzie`, `wyzie-quote`, `yarn` or `tmdb`. Edit `enabled`, `priority`, `daily_limit`. `identify` costs 2 units per line, so keep `wyzie` + `wyzie-quote` within your Wyzie allowance (free keys: 1,000 a day).
- **AffiliateServices**: `url_template` must be HTTPS; `{title}`, `{imdb}`, `{year}` allowed outside the host. `countries` such as `KE,UG`; `content_types` `MOVIE,TV`; `button_style` `filled` or `outline`; dates `yyyy-MM-dd`. `logo_url` is an optional HTTPS image shown on the button.
- **Announcements**: title, message, dates, `enabled`. Shown inside the app.
- **Campaigns**: `campaign_id`, title, message, `category` (`product` or `recommendation`), dates, `enabled`. Each is notified once, to users who switched that category on.
- **Clips**: `imdb_id`, direct HTTPS video `url`, `enabled`, `licence_note`. List only clips you are licensed to play.
- **Telemetry** / **AggregateStats**: written by the script. Add a daily time trigger for `aggregate` to roll up and trim.
