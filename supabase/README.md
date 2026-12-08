# MediMind — Supabase setup

This repository now includes an initial Supabase/PostgreSQL schema for the MediMind Android app.

## What the schema creates

- `profiles`: account profile created when a Supabase Auth user signs up.
- `medications` and `medication_logs`: medicines, schedules and taken/skipped history.
- `doctor_appointments`: doctor, clinic, appointment time and reminder offsets.
- `reminders`: scheduled medicine, appointment and health-check reminders.
- `user_calendar_events`: personal calendar events.
- `health_records`: blood pressure, glucose, weight, height, heart rate, temperature, oxygen saturation, respiratory rate, cholesterol, HbA1c, steps, sleep, water intake, body-fat percentage and pain score.
- `prescriptions` and private Storage bucket `prescriptions`: prescription metadata and files.
- `connected_accounts`: consent-based account links (the app still needs invitation/acceptance UI and delegated-access implementation).
- `encrypted_vault`: ciphertext storage reserved for a future client-side encrypted vault.

Row Level Security (RLS) is enabled for every user-data table. Policies restrict normal reads/writes to the signed-in user's own records. Connected-account rows are visible only to their two participants; sharing medical records is NOT automatically granted by creating a connection.

## Apply the schema

1. Create a project at https://supabase.com/dashboard.
2. Open **SQL Editor → New query**.
3. Copy and run the complete SQL file at `supabase/migrations/202612080001_initial_schema.sql`.
4. In **Project Settings → API**, copy the Project URL and publishable key.
5. Keep credentials out of Git. Never put a service-role/secret key in the Android app.
6. Configure the app with the Project URL and publishable key using a local, uncommitted Gradle properties file before enabling live sync.

## Important implementation status

The current Android UI is a WebView app. Its medicine list is currently stored in browser localStorage and its native Kotlin bridge schedules local alarms. The SQL migration is a database foundation; it does not yet switch the UI to cloud sync or implement login, invitation acceptance, calendar sync, or notification scheduling from Supabase. Those require the project URL/key and a follow-up app integration.

## Security / E2E encryption

RLS is not end-to-end encryption. Supabase provides encrypted transport and managed database security, but the project does not yet encrypt medical fields on the user's device. Do not store real medical records in this MVP until client-side encryption, key creation/recovery, and device synchronization are designed and tested. The `encrypted_vault` table only stores ciphertext supplied by the client; it does not encrypt data itself.

Community is intentionally not backed by tables yet; the UI can show **Coming Soon** until moderation, reporting, privacy and safety controls are designed.

## Suggested implementation order

1. Create Supabase project and apply migration.
2. Add Auth and per-user cloud sync for medicines while retaining Android alarms.
3. Add health records and prescriptions.
4. Add appointments, calendar view and local appointment reminders.
5. Add connected-account invitations with explicit consent and granular sharing.
6. Design and audit E2E encryption before storing sensitive medical records.
7. Build the moderated community feature later.
