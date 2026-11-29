# SMT MDM

Remote management and blocking of Android devices (built for ZETA car head units, Android 11+).

- **Panel:** https://smti.uk/mdm/admin
- **Install page (open on the device):** https://smti.uk/mdm

## Parts

| Folder | What |
|---|---|
| `android/` | The app (`uk.smti.guard`). Becomes Device Owner from the device itself: pairs with its own wireless debugging using the 6-digit code, disables the account apps for a moment, runs `dpm set-device-owner`, re-enables them. Then syncs with the server every minute. |
| `server/` | Cloudflare Worker `smt-mdm` on `smti.uk/mdm`. Data in a SQLite Durable Object (no D1 database needed), APK files in the R2 bucket `smt-mdm`. |
| `.github/workflows/android.yml` | Every push to `android/` builds a new signed version and uploads it; devices update themselves. |

## How it works

- A new device registers as **pending**; nothing is enforced until it is approved in the panel.
- Apps that were on the device at approval stay allowed. Apps installed later are hidden until allowed in the panel (can be turned off per device).
- Restrictions (developer options, factory reset, safe mode, users, APK installs, uninstall, Wi-Fi, Bluetooth, camera, screenshots, USB files, date/time, location) are switches per device.
- Commands: lock, reboot, message, refresh, silent install from the library, uninstall, open app, release.
- Release without internet: the panel shows a release code per device; enter it in the app.

## Build and deploy

- **App:** push to `main` → GitHub Actions builds, signs and uploads. No GitHub secrets: the build proves itself to the server with GitHub's OIDC token, and the server hands it the signing key, which is kept in R2 (`keys/release.jks`, password backup in `keys/password.txt`, and the worker secret `KEYSTORE_PASSWORD`). Do not lose it: devices only accept updates signed with the same key.
- **Server:** `cd server && npx wrangler deploy`. Secrets: `ADMIN_PASSWORD`, `SESSION_KEY`, `CI_SECRET`, `KEYSTORE_PASSWORD`.
