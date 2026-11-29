# Shift Tally (Wear OS)

A standalone watch app (no phone app needed) that tracks hours and pay across up to 10 jobs,
and backs each week up to your Google Drive.

## What it does

- **Jobs**: add up to 10, each with a name and an hourly rate (like $18.50 or $20.00).
- **Clock in / out**: tap a job to start the clock. A stopwatch runs on screen and in a notification.
  Tap **Clock out** when you leave. Tapping a different job switches you over: the first shift ends and the new one starts.
- **This week**: total pay and hours, broken down by job, plus every shift.
  Tap a shift to move its start or end time by 15 minutes, or delete it (for example, if you forgot to clock out).
- **History**: your year-to-date total and every week.
- **Google Drive backup**: once a week is over, it uploads automatically (the app checks twice a day when the watch has internet):

  ```
  My Drive/Shift Tally/
      backup-2026.json          every week of 2026 (up to 52), updated every sync
      2026/
          week-2026-11-22.csv   one spreadsheet per week (opens in Google Sheets)
  ```

  Each new year starts a new backup file and folder, and the watch clears last year's history.
  **Old years stay on Drive.** Nothing is deleted there.
- **On the watch**: about the last month of shift details (4 weeks plus the current one).
  If the watch can't sync, weeks wait on the watch until it can. Unsynced data is never dropped.
- Shifts count toward the week they **started** in. Weeks start Sunday (you can switch to Monday in Settings).
- If you change a job's rate, shifts you started before the change keep their old rate.

---

## 1. Get a Google sign-in key (one time, about 10 minutes)

The watch signs in to Google the way a smart TV does: it shows a code, and you type it on your phone.
For that, the app needs its own free "OAuth client" from Google.

1. Go to <https://console.cloud.google.com/> and create a project (name it "Shift Tally").
2. **APIs & Services → Library**: search for **Google Drive API** and click **Enable**.
3. **APIs & Services → OAuth consent screen** (also called "Google Auth Platform"):
   - User type: **External**. App name: Shift Tally. Enter your email for support and contact.
   - **Data access / Scopes**: add `.../auth/drive.file`. This lets the app see only the files it creates, not the rest of your Drive.
   - **Audience**: click **Publish app** to move it to **In production**.
     *Important:* if you leave the app in "Testing" mode, Google signs you out every 7 days.
     drive.file doesn't need Google's review, so publishing is safe. You'll see an "unverified app" screen once when you sign in. Tap **Advanced → Go to Shift Tally**.
4. **APIs & Services → Credentials → Create credentials → OAuth client ID**:
   - Application type: **TVs and Limited Input devices**
   - Copy the **Client ID** and **Client secret**.
5. In this project folder, copy `local.properties.example` to `local.properties` and paste both values in:

   ```
   GOOGLE_CLIENT_ID=....apps.googleusercontent.com
   GOOGLE_CLIENT_SECRET=GOCSPX-....
   ```

## 2. Build the APK

**Option A: Android Studio (on your PC)**
Open the `ShiftTally` folder, let Gradle sync, then go to **Build → Build App Bundle(s) / APK(s) → Build APK(s)**.
The APK ends up in `app/build/outputs/apk/debug/app-debug.apk`.

**Option B: GitHub (nothing to install)**
Push this folder to a **private** GitHub repo. In **Settings → Secrets and variables → Actions**, add the secrets
`GOOGLE_CLIENT_ID` and `GOOGLE_CLIENT_SECRET`. Each push builds the APK. Download it from the run's **Artifacts** on the Actions tab.

## 3. Install on the Galaxy Watch 7

1. On the watch: **Settings → About watch → Software info**. Tap **Software version** 5 times to turn on Developer options.
2. **Settings → Developer options**: turn on **ADB debugging** and **Wireless debugging**.
   Tap **Wireless debugging → Pair new device**. The watch shows an IP:port and a 6-digit code.
3. On the PC (same Wi-Fi network):

   ```
   adb pair <ip>:<pair-port> <code>
   adb connect <ip>:<port shown on the main Wireless debugging screen>
   adb install app-debug.apk
   ```

## 4. First run

1. Open **Shift Tally → Jobs & rates → + Add job**. Tap the name chip to type it, use the keypad for the rate, then tap **Save**.
2. Open **Sync & settings → Connect Google Drive**. The watch shows a code.
   Tap **Open on phone** (or go to google.com/device on any device), enter the code, and pick your Google account.
   The watch shows "Connected" within a few seconds.
3. On the main screen, tap a job to clock in and **Clock out** to stop.
   Allow notifications when asked so the timer shows on your watch face.

## Notes

- The client secret ends up inside the APK. Google expects that for TV and watch-type clients, and it only works together with your own sign-in. Still, keep the repo private.
- **Sync now** uploads every unsynced week, including the current week so far. The automatic sync only uploads finished weeks.
- Everything is stored in one file on the watch: `files/state.json`.

## Code map

| File | What it does |
|---|---|
| `data/Model.kt` | Jobs, shifts, week records, the yearly backup format |
| `data/Store.kt` | Saves state, clock in/out, edits, monthly pruning, yearly reset |
| `data/Weeks.kt` | Week boundaries, pay math, CSV, formatting |
| `net/GoogleAuth.kt` | Sign-in with a device code, token refresh |
| `net/DriveSync.kt` | Folders, weekly CSVs, merging the yearly JSON backup |
| `SyncWorker.kt` | Background sync twice a day |
| `ShiftNotification.kt` | Stopwatch notification while you're on the clock |
| `ui/*` | Watch screens (Home, Jobs, Week, Shift edit, History, Sync) |
