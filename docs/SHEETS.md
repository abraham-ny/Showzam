# Google Sheets

`setup()` creates the tabs and headers.

- **Config** (`key`, `value`): `flag_clips`, `minimum_supported_version_code`, `update_threshold_days` (30 to 3650). Other keys are not sent to the app.
- **Providers**: `provider_id` is `wyzie`, `wyzie-quote`, `yarn` or `tmdb`. Edit `enabled`, `priority`, `daily_limit`. `identify` costs 2 units per line, so keep `wyzie` + `wyzie-quote` within your Wyzie allowance (free keys: 1,000 a day).
- **AffiliateServices**: `url_template` must be HTTPS; `{title}`, `{imdb}`, `{year}` allowed outside the host. `countries` such as `KE,UG`; `content_types` `MOVIE,TV`; `button_style` `filled` or `outline`; dates `yyyy-MM-dd`. `logo_url` is reserved and not shown.
- **Announcements**: title, message, dates, `enabled`. These also drive product and campaign notifications.
- **Clips**: `imdb_id`, direct HTTPS video `url`, `enabled`, `licence_note`. List only clips you are licensed to play.
- **Telemetry** / **AggregateStats**: written by the script. Add a daily time trigger for `aggregate` to roll up and trim.
