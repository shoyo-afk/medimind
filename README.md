# MediMind 2.0

MediMind is an Android medicine reminder and personal/family health record application. Version 2.0 retains the existing Kotlin + WebView architecture and adds local structured persistence.

## What's included

- **Home:** daily medication progress and next scheduled dose.
- **Medicines:** daily medicine schedules and Taken / Missed / Skipped controls.
- **History:** date-range dose history, weekly and monthly adherence percentages, and a 7-day chart.
- **Health:** blood pressure, blood sugar (with context), body-weight entries, symptoms, notes, and trend charts.
- **Profile:** family-member profiles, prescription photo vault, light/dark theme, and PDF doctor reports.
- **Reminders:** Kotlin AlarmManager notifications, snooze, boot restoration, and native Taken actions synchronized with the dose history.
- **Local data:** Room/SQLite for structured records and app-private files for prescription images and generated reports.

## Architecture

The app keeps the original Android MainActivity WebView entry point and JavaScript bridge.

- MainActivity.kt hosts assets/index.html and handles image selection from the gallery or camera.
- Bridge.kt exposes narrow WebView methods for local data access.
- data/MediMindDatabase.kt defines Room entities and DAOs.
- Scheduler.kt, AlarmReceiver.kt, ActionReceiver.kt, and BootReceiver.kt retain native reminder scheduling and reboot restoration.
- ReportExporter.kt creates a PDF from records in the selected date range and selected family profile.

The Room database is medimind.db. Prescription images live under the app's private files/prescriptions/ directory; PDFs are written under files/reports/ before being shared using Android's FileProvider.

## Existing data migration

On the first launch after upgrading, the WebView passes the existing medimind-v1 medicine JSON to the native bridge. Medicine IDs, names, dose descriptions, and reminder times are imported into Room. The bridge then returns the Room-backed state to the UI.

The old app stored a single taken Boolean without a date. It is not possible to know which calendar day that Boolean referred to, so MediMind 2.0 does not convert that undated value into a dated Taken event. New date-specific dose records are created from the medicine's upgrade/import date onward. The original medicine schedules are retained.

Room is configured without destructive migration fallback. Future entity/schema changes must include an explicit Room migration and update the exported schema.

## Build requirements

- Android Studio with Android Gradle Plugin 8.5.2 support
- JDK 17
- Gradle 8.7
- Android SDK Platform 34
- Minimum Android version: Android 7.0 (API 24)

Open the project folder in Android Studio, allow Gradle Sync to complete, then run the app configuration on a device or emulator.

The GitHub Actions workflow at .github/workflows/build.yml runs gradle assembleDebug and uploads the debug APK as the MediMind-apk artifact.

## Permissions and privacy

- Notifications and alarm permissions are used for medicine reminders.
- Boot receiver permission is used to restore reminders after device restart.
- Images are selected through Android's document/camera intents; broad storage permissions are not requested.
- Health records and images are stored locally. The app does not make network requests or upload medical records.
- Android automatic backup is disabled for this application so health records are not silently included in device cloud backups.
- PDFs are shared only after the user taps the report share action and chooses a destination.
- The app does not prescribe medicines, diagnose conditions, or modify prescribed dosages.

For reliable alarms, allow MediMind notifications and exact alarms in Android system settings. Some Android versions also restrict full-screen alarm notifications.

## Current scope notes

- The current medicine editor supports one daily reminder time per medicine, matching the original app's schedule model. Multiple daily times for one medicine are a future data-model/UI extension.
- Historical records cannot be reconstructed for dates before the Room migration because the old app stored only a single undated Boolean.
- App-private data survives normal app updates. Uninstalling the app removes local records and prescription images; export/share reports before uninstalling.
