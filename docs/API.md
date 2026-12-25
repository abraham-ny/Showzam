# Backend API, version 1

`GET  {exec}?v=1&action=config`
`POST {exec}` with `Content-Type: application/json`, at most 8000 characters:

```json
{ "v": 1, "action": "identify", "installationId": "<uuid>", "payload": {} }
```

Apps Script always answers HTTP 200. The real result is in the envelope: `{"ok":true,"status":200,"data":"<upstream body as a string>"}`.

| action | payload | upstream |
|---|---|---|
| identify | `{"lines":[1..8 strings, 3..200 chars]}` | Wyzie `POST /identify` |
| quote | `{"q":"line"}` | Wyzie `GET /quote` |
| tmdb | `{"path":"movie/603","query":{}}` (allow-listed paths) | TMDB v3 |
| telemetry | `{"appVersion":"1.0.0","events":[{eventId,type,timestamp,metadata}]}` | none |

`config` returns `data.config` (flags, minimum version, update threshold), `providers`, `affiliates`, `announcements` and `clips`.

Status values: 400 bad request, 401 key not configured, 402 daily budget used, 413 too large, 429 rate limited, 500 error, 503 busy.

## Release manifest
`release-manifest.json`, attached to each GitHub release: `latestVersion`, `versionCode`, `publishedAt`, `minimumSupportedVersion` (a versionCode), `mandatory`, `downloadUrl`, `releaseNotes`.
