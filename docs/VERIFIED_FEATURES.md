# Pace & Reset — Verified Features (Illustrated)

**Commit under capture:** `f6e575b` on `feature/jwt-auth` (JWT build on top of the
verified demo baseline `ca-demo-m4` → `f7d8f12`).
**Environment:** Pixel 9 emulator, .NET API, Docker MySQL on host port 3307,
local Ollama `qwen3:4b`. Seeded demo accounts; identifiable test records created
during capture were removed afterwards and the demo data was restored.

All screenshots live in [`screenshots/`](screenshots/) and are linked with
relative paths below. Backend-only checks (JWT states, ownership, retry,
persistence) are shown as short **redacted** excerpts from live results on the
commit above — no passwords, full JWTs, signing keys, connection strings, or
real user data.

## Screenshot index

| # | File | Flow |
|---|------|------|
| 01 | [01_signin_clean.png](screenshots/01_signin_clean.png) | Clean Sign in screen |
| 02 | [02_signin_invalid.png](screenshots/02_signin_invalid.png) | Invalid login feedback |
| 03 | [03_overview_after_signin.png](screenshots/03_overview_after_signin.png) | Overview after sign-in |
| 06 | [06_overview_before_change.png](screenshots/06_overview_before_change.png) | Overview before a record change |
| 07 | [07_create_run_editor.png](screenshots/07_create_run_editor.png) | Run editor (distance + duration) |
| 08 | [08_create_sleep_editor.png](screenshots/08_create_sleep_editor.png) | Sleep editor (duration only) |
| 09 | [09_history_all_after_create.png](screenshots/09_history_all_after_create.png) | History (All) with saved records |
| 10 | [10_overview_after_change.png](screenshots/10_overview_after_change.png) | Overview after the change (refresh) |
| 11 | [11_history_filter_runs.png](screenshots/11_history_filter_runs.png) | History — Runs filter |
| 12 | [12_history_filter_sleep.png](screenshots/12_history_filter_sleep.png) | History — Sleep filter |
| 13 | [13_history_after_relaunch.png](screenshots/13_history_after_relaunch.png) | History after relaunch (persistence) |
| 14 | [14_update_history.png](screenshots/14_update_history.png) | Updated Run + Sleep values in History |
| 15 | [15_delete_confirm_dialog.png](screenshots/15_delete_confirm_dialog.png) | Delete confirmation dialog |
| 16 | [16_delete_history_after.png](screenshots/16_delete_history_after.png) | History after deletion |
| 17 | [17_goal_picker.png](screenshots/17_goal_picker.png) | Goal picker — all five options |
| 18 | [18_goal_saved_with_racedate.png](screenshots/18_goal_saved_with_racedate.png) | Saved goal with a race date |
| 19 | [19_goal_date_cleared.png](screenshots/19_goal_date_cleared.png) | Same goal after clearing the date |
| 20 | [20_assistant_reply.png](screenshots/20_assistant_reply.png) | Assistant — real Ollama reply |
| 21 | [21_assistant_retry_unavailable.png](screenshots/21_assistant_retry_unavailable.png) | Assistant unavailable/retry (question retained) |
| 22 | [22_assistant_retry_success.png](screenshots/22_assistant_retry_success.png) | Assistant — successful reply after retry |
| 23 | [23_signin_after_logout_reopen.png](screenshots/23_signin_after_logout_reopen.png) | Sign in again after logout + reopen |

## Verification table

| Feature | Screenshot or redacted evidence | What it verifies | Result |
|---------|--------------------------------|------------------|--------|
| Account — Sign in | [01](screenshots/01_signin_clean.png), [03](screenshots/03_overview_after_signin.png) | Clean sign-in form; valid login reaches Overview | Passed |
| Account — invalid login | [02](screenshots/02_signin_invalid.png) | Wrong password shows "Sign in failed" and stays on Sign in | Passed |
| Account — logout + reopen | [23](screenshots/23_signin_after_logout_reopen.png) | After logout + reopen the app returns to Sign in (session cleared) | Passed |
| Overview dashboard | [06](screenshots/06_overview_before_change.png) | Weekly distance, run count, average sleep, current goal, latest entry (Graphite Mint) | Passed |
| Overview refresh | [06](screenshots/06_overview_before_change.png) → [10](screenshots/10_overview_after_change.png) | Summary updates after a record change (12.70 km/2/6h40m → 17.70 km/3/6h57m) | Passed |
| Create Run | [07](screenshots/07_create_run_editor.png), [09](screenshots/09_history_all_after_create.png) | Run editor with distance + duration; saved run shows in History | Passed |
| Create Sleep | [08](screenshots/08_create_sleep_editor.png), [09](screenshots/09_history_all_after_create.png) | Sleep editor with duration (no distance field); saved sleep shows in History | Passed |
| Retrieve — filters | [09](screenshots/09_history_all_after_create.png), [11](screenshots/11_history_filter_runs.png), [12](screenshots/12_history_filter_sleep.png) | All / Runs / Sleep filters | Passed |
| Retrieve — persistence | [13](screenshots/13_history_after_relaunch.png) | Records still shown after relaunch (loaded from MySQL) | Passed |
| Update | [14](screenshots/14_update_history.png) | Edited Run (6.25 km) and Sleep (7h 45m) show updated values in History | Passed |
| Delete — confirm dialog | [15](screenshots/15_delete_confirm_dialog.png) | "Delete this record?" confirmation; **Cancel keeps** the record, **Confirm removes** it (see notes) | Passed |
| Delete — result | [16](screenshots/16_delete_history_after.png) | History after deletion (back to baseline records) | Passed |
| Goals — picker | [17](screenshots/17_goal_picker.png) | All five goals + optional race date | Passed |
| Goals — save with date | [18](screenshots/18_goal_saved_with_racedate.png) | Half marathon saved with race date 2027-04-18 | Passed |
| Goals — clear date | [19](screenshots/19_goal_date_cleared.png) | Same goal kept, race date cleared ("No race date set") | Passed |
| Assistant — real reply | [20](screenshots/20_assistant_reply.png) | A real on-topic Ollama reply renders | Passed |
| Assistant — unavailable/retry | [21](screenshots/21_assistant_retry_unavailable.png) | Retry message with the question retained in the field | Passed |
| Assistant — retry success | [22](screenshots/22_assistant_retry_success.png) | Successful reply after Ollama is restored | Passed |
| JWT credential states | redacted excerpt below | valid 200; missing/modified/old-opaque/expired/revoked all 401; logout 204 | Passed |
| MySQL persistence | redacted excerpt below | Run/Sleep/chat rows stored with the owning `user_id` | Passed |
| Account isolation | redacted excerpt below | Second account cannot read/edit/delete the first account's record | Passed |
| Assistant retry (backend) | redacted excerpt below | 503 retryable on failure, row count unchanged, saved after retry | Passed |
| Resource audit | file citations below | ViewBinding, strings.xml, styles.xml, colors.xml | Passed |

## Delete notes (Cancel vs Confirm)
Observed during capture on `f6e575b`:
- **Cancel:** opened the confirmation on the test run, tapped **Cancel** → row
  still present (DB count = 1). Record remained in History.
- **Confirm:** reopened, tapped **Delete** → row removed (DB count = 0). History
  returned to the baseline set ([16](screenshots/16_delete_history_after.png)).

## Redacted backend evidence (live on `f6e575b`)

### JWT — credential states
```
login -> JWT acquired: parts=3 (header.payload.signature)   [token value redacted]
valid JWT    GET /activities   -> 200
missing      GET /activities   -> 401
modified     GET /activities   -> 401   (last signature char flipped)
old-opaque   GET /activities   -> 401   (64-hex token from the pre-JWT build)
expired      GET /activities   -> 401   (0-min expiry, after 35s > 30s clock skew)
logout       POST /auth/logout -> 204
revoked      GET /activities   -> 401   (same JWT reused after logout)
```
Expiry test used a temporary `Jwt:ExpiryMinutes=0` override (removed afterwards);
within the 30s clock-skew window the fresh token returned 200, then 401 once past it.

### MySQL persistence (demo data; question/reply text truncated)
```
activities: id, user_id(owner), type, activity_date, distance_km, duration_min
  1  1  run    2025-12-09  6.00  38
  2  1  run    2026-12-10  8.50  50
  6  1  sleep  2026-12-10  NULL  400
  8  1  run    2026-12-11  4.20  25
chat_interactions: id, user_id(owner), model, question(trunc), reply(trunc)
  14  2  qwen3:4b  "What is a good cadence for beg…"  "For beginners, aim for 160–1…"
  12  1  qwen3:4b  "How many hours of sleep do run…"  "Great question! For most runne…"
chat counts by owner: user_id 1 = 12, user_id 2 = 1
```
Every row carries the `user_id` of the account that created it.

### Account isolation (JWT of demo2 vs a record owned by demo)
```
user1 created run id=24 (owner user_id=1)
user2 GET    /activities/24  -> 404
user2 PUT    /activities/24  -> 404
user2 DELETE /activities/24  -> 404
user2 GET    /activities     -> 0 records
```
demo2 cannot read, edit, delete, or even list demo's records. (Test row removed
afterwards.)

### Assistant retry (backend)
```
chat rows (user1) before failed request: 12
POST /chat with Ollama stopped -> HTTP 503  {"error":"The assistant service is unavailable. Please try again.","retryable":true}
chat rows (user1) after failed request:  12   (unchanged — nothing saved on failure)
-- Ollama restarted --
retry POST /chat -> HTTP 200
chat rows (user1) after successful retry: 13   (saved: id, user_id=1, model=qwen3:4b)
```

### Android resource audit (file citations)
- **ViewBinding:** enabled in `android/app/build.gradle.kts` (`viewBinding = true`,
  line 37). Fragment bindings released in `onDestroyView()`:
  `ui/OverviewFragment.kt`, `ui/HistoryFragment.kt`, `ui/AssistantFragment.kt`
  (each sets `_binding = null`). RecyclerView rows and dialogs use generated
  bindings (`ItemActivityBinding`, `DialogEditActivityBinding`, `DialogGoalBinding`).
- **strings.xml:** user-facing text (labels, dialog buttons, toasts, validation,
  hints) comes from `res/values/strings.xml`; no hardcoded UI strings in layouts,
  menus, or Kotlin. API codes `"run"`/`"sleep"` stay in code/model, not strings.
- **styles.xml:** reusable Graphite Mint component styles defined in
  `res/values/styles.xml` (`Widget.PaceAndReset.Card`, `.StatLabel`, `.StatValue`)
  and referenced from `res/layout/fragment_overview.xml`.
- **colors.xml:** the palette is centralised in `res/values/colors.xml` (10
  colours) and referenced everywhere; vector drawables reference `@color/white`
  instead of a hardcoded hex. No stray hardcoded colours remain in
  `res/layout`, `res/drawable`, `res/color`, or `res/menu`.

## Captured on
Pixel 9 (Android emulator), Docker MySQL `pace_and_reset` on 127.0.0.1:3307,
local Ollama `qwen3:4b`. Demo data restored to baseline after capture.
