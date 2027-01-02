# Pocket and PrintBench API v1

This comparison uses the contracts in PrintBench revision `ca6e6e2`. Paths below
are relative to `/api/v1`. Both native apps use the same endpoints. Pocket
builds independently and does not require the server checkout.

| Workshop task | Pocket coverage | Related API features outside this change |
| --- | --- | --- |
| Find a model | Quick matches from `/search/quick`, full model search, likes, model details, individual downloads and ZIP export. Browse `/collections`, `/creators` and `/tags`, then query `/models` by the selected ID. | Bulk library export |
| Organise models | Edit names and notes, like, import a shared link, upload a file, move or remove a model. Use PUT and DELETE on `/models/{publicId}/collections/{id}` for membership. | Extended metadata editing |
| Plan work | Workshop dashboard, repeat requests, status, due dates, printer assignments, requester choices and queue totals | Printer and account administration |
| Review prints | Log, edit, and view, add or remove photos. Use `/prints/{id}/photos` and its `thumb` variant for history cards. Filter `/prints` by `status`, `printerId` and `modelPublicId`. Read workshop or model totals from `/prints/stats`. | Deletion of print records, which returns filament to stock |
| Manage stock | Catalogue, filament details, archiving, spool creation and history. PATCH `/spools/{id}` for metadata, costs, empty weight and thresholds. POST measurements separately. View per-print grams and archive spools with DELETE. | Restoring archived spools |
| Check printers | Printer list, status, file sending with explicit start confirmation, maintenance instructions, record and undo | Printer connection setup |

## Behaviour to preserve

- File and archive requests use `GET /files/{id}/content` and `GET /models/{publicId}/archive`. The initial 302 must point back to the server. Signed requests and subsequent HTTPS storage redirects carry no API token.
- Uploads use an idempotent `POST /uploads`, then tus 1.0 with a signed URL, length, chunk offsets and HEAD recovery after a dropped connection. Check indexing with `GET /uploads/{id}`. The token needs `model:upload` and the library picker needs `library:read`.
- Offline browsing and widgets read local snapshots. Neither can issue mutations or start print jobs.
- Directory entries use IDs for filtering. A displayed name can change and
  two entries can have the same name. The corresponding read scope is `model:read`.
- Removing a membership requires `model:write` and permission to edit the
  collection. It leaves the model, files and other memberships intact.
- Removing a photo sends DELETE to `/prints/{id}/photos/{photoId}`. No release up to
  0.21 has that method. Pocket sends OPTIONS to the same path and offers removal
  only when `Allow` lists DELETE. Print rows carry no photos, so each visible
  card requests its own list.
- A retried photo upload reuses its idempotency key.
- Print totals require `print:read`. Only the model filter applies to the
  statistics endpoint, so Pocket hides totals while filtering by outcome or printer.
  A missing success rate means there are no successful or failed runs yet.
  A failed statistics request leaves history usable.
- Spool edits require `filament:write`. Clearing optional text sends null.
  The weight and inventory ledger are independent of those fields.

Instance settings, library scans, users, token administration, webhooks,
problem resolution, diagnostics and logs remain desktop tasks.
