-- MediMind initial schema (PostgreSQL / Supabase)
-- Apply in Supabase SQL Editor or with the Supabase CLI.
-- IMPORTANT: This schema uses RLS but is NOT end-to-end encryption.

create extension if not exists pgcrypto;

create or replace function public.set_updated_at()
returns trigger language plpgsql as $$
begin
  new.updated_at = now();
  return new;
end;
$$;

create table if not exists public.profiles (
  id uuid primary key references auth.users(id) on delete cascade,
  display_name text,
  timezone text not null default 'Asia/Kolkata',
  created_at timestamptz not null default now(),
  updated_at timestamptz not null default now()
);

create table if not exists public.medications (
  id uuid primary key default gen_random_uuid(),
  user_id uuid not null references public.profiles(id) on delete cascade,
  name text not null,
  dosage text not null,
  instructions text,
  frequency text not null default 'daily',
  schedule_times time[] not null default '{}',
  start_date date not null default current_date,
  end_date date,
  is_active boolean not null default true,
  created_at timestamptz not null default now(),
  updated_at timestamptz not null default now(),
  constraint medication_dates_valid check (end_date is null or end_date >= start_date)
);

create table if not exists public.medication_logs (
  id uuid primary key default gen_random_uuid(),
  user_id uuid not null references public.profiles(id) on delete cascade,
  medication_id uuid not null references public.medications(id) on delete cascade,
  scheduled_for timestamptz not null,
  status text not null default 'pending'
    check (status in ('pending','taken','skipped','snoozed')),
  taken_at timestamptz,
  created_at timestamptz not null default now(),
  unique (medication_id, scheduled_for)
);

create table if not exists public.doctor_appointments (
  id uuid primary key default gen_random_uuid(),
  user_id uuid not null references public.profiles(id) on delete cascade,
  doctor_name text not null,
  specialty text,
  clinic_name text,
  clinic_address text,
  appointment_at timestamptz not null,
  duration_minutes integer not null default 30 check (duration_minutes > 0),
  reminder_minutes integer[] not null default array[1440, 60],
  notes text,
  status text not null default 'scheduled'
    check (status in ('scheduled','completed','cancelled')),
  created_at timestamptz not null default now(),
  updated_at timestamptz not null default now()
);

create table if not exists public.health_records (
  id uuid primary key default gen_random_uuid(),
  user_id uuid not null references public.profiles(id) on delete cascade,
  metric_type text not null check (metric_type in (
    'blood_pressure','blood_glucose','weight','height','heart_rate',
    'body_temperature','oxygen_saturation','respiratory_rate',
    'cholesterol_total','hba1c','steps','sleep_duration',
    'water_intake','body_fat_percentage','pain_score'
  )),
  value numeric not null,
  secondary_value numeric,
  unit text not null,
  recorded_at timestamptz not null default now(),
  notes text,
  created_at timestamptz not null default now()
);

create table if not exists public.prescriptions (
  id uuid primary key default gen_random_uuid(),
  user_id uuid not null references public.profiles(id) on delete cascade,
  doctor_name text,
  hospital_name text,
  prescription_date date not null default current_date,
  storage_path text not null,
  notes text,
  created_at timestamptz not null default now()
);

create table if not exists public.user_calendar_events (
  id uuid primary key default gen_random_uuid(),
  user_id uuid not null references public.profiles(id) on delete cascade,
  title text not null,
  description text,
  starts_at timestamptz not null,
  ends_at timestamptz,
  event_type text not null default 'personal'
    check (event_type in ('personal','appointment','health_check','other')),
  created_at timestamptz not null default now(),
  updated_at timestamptz not null default now(),
  constraint calendar_event_time_valid check (ends_at is null or ends_at >= starts_at)
);

create table if not exists public.reminders (
  id uuid primary key default gen_random_uuid(),
  user_id uuid not null references public.profiles(id) on delete cascade,
  title text not null,
  reminder_type text not null check (reminder_type in ('medicine','appointment','health_check','other')),
  due_at timestamptz not null,
  related_medication_id uuid references public.medications(id) on delete cascade,
  related_appointment_id uuid references public.doctor_appointments(id) on delete cascade,
  is_enabled boolean not null default true,
  created_at timestamptz not null default now()
);

create table if not exists public.connected_accounts (
  id uuid primary key default gen_random_uuid(),
  owner_user_id uuid not null references public.profiles(id) on delete cascade,
  connected_user_id uuid not null references public.profiles(id) on delete cascade,
  relationship text,
  status text not null default 'pending'
    check (status in ('pending','accepted','revoked')),
  can_view_medications boolean not null default false,
  can_view_appointments boolean not null default false,
  can_view_health_records boolean not null default false,
  created_at timestamptz not null default now(),
  updated_at timestamptz not null default now(),
  constraint no_self_connection check (owner_user_id <> connected_user_id),
  unique (owner_user_id, connected_user_id)
);

-- Private encrypted payload area reserved for a future client-side E2E vault.
-- The app must encrypt before writing; this table does not perform encryption.
create table if not exists public.encrypted_vault (
  user_id uuid primary key references public.profiles(id) on delete cascade,
  ciphertext text not null,
  nonce text not null,
  key_version integer not null default 1,
  updated_at timestamptz not null default now()
);

create index if not exists medications_user_active_idx on public.medications(user_id, is_active);
create index if not exists medication_logs_user_scheduled_idx on public.medication_logs(user_id, scheduled_for desc);
create index if not exists appointments_user_time_idx on public.doctor_appointments(user_id, appointment_at);
create index if not exists health_records_user_metric_time_idx on public.health_records(user_id, metric_type, recorded_at desc);
create index if not exists prescriptions_user_date_idx on public.prescriptions(user_id, prescription_date desc);
create index if not exists calendar_events_user_start_idx on public.user_calendar_events(user_id, starts_at);
create index if not exists reminders_user_due_idx on public.reminders(user_id, due_at) where is_enabled = true;
create index if not exists connected_accounts_owner_idx on public.connected_accounts(owner_user_id, status);

-- Create a profile whenever a user signs up.
create or replace function public.handle_new_user()
returns trigger language plpgsql security definer set search_path = public as $$
begin
  insert into public.profiles (id, display_name)
  values (new.id, coalesce(new.raw_user_meta_data->>'display_name', new.raw_user_meta_data->>'name'));
  return new;
end;
$$;

drop trigger if exists on_auth_user_created on auth.users;
create trigger on_auth_user_created
  after insert on auth.users
  for each row execute procedure public.handle_new_user();

-- Keep updated_at current.
drop trigger if exists profiles_set_updated_at on public.profiles;
create trigger profiles_set_updated_at before update on public.profiles
for each row execute procedure public.set_updated_at();
drop trigger if exists medications_set_updated_at on public.medications;
create trigger medications_set_updated_at before update on public.medications
for each row execute procedure public.set_updated_at();
drop trigger if exists appointments_set_updated_at on public.doctor_appointments;
create trigger appointments_set_updated_at before update on public.doctor_appointments
for each row execute procedure public.set_updated_at();
drop trigger if exists calendar_events_set_updated_at on public.user_calendar_events;
create trigger calendar_events_set_updated_at before update on public.user_calendar_events
for each row execute procedure public.set_updated_at();
drop trigger if exists connected_accounts_set_updated_at on public.connected_accounts;
create trigger connected_accounts_set_updated_at before update on public.connected_accounts
for each row execute procedure public.set_updated_at();
drop trigger if exists encrypted_vault_set_updated_at on public.encrypted_vault;
create trigger encrypted_vault_set_updated_at before update on public.encrypted_vault
for each row execute procedure public.set_updated_at();

-- Enable Row Level Security on every user-data table.
alter table public.profiles enable row level security;
alter table public.medications enable row level security;
alter table public.medication_logs enable row level security;
alter table public.doctor_appointments enable row level security;
alter table public.health_records enable row level security;
alter table public.prescriptions enable row level security;
alter table public.user_calendar_events enable row level security;
alter table public.reminders enable row level security;
alter table public.connected_accounts enable row level security;
alter table public.encrypted_vault enable row level security;

create policy "profiles_select_own" on public.profiles for select to authenticated using (id = auth.uid());
create policy "profiles_update_own" on public.profiles for update to authenticated using (id = auth.uid()) with check (id = auth.uid());

create policy "medications_select_own" on public.medications for select to authenticated using (user_id = auth.uid());
create policy "medications_insert_own" on public.medications for insert to authenticated with check (user_id = auth.uid());
create policy "medications_update_own" on public.medications for update to authenticated using (user_id = auth.uid()) with check (user_id = auth.uid());
create policy "medications_delete_own" on public.medications for delete to authenticated using (user_id = auth.uid());

create policy "medication_logs_select_own" on public.medication_logs for select to authenticated using (user_id = auth.uid());
create policy "medication_logs_insert_own" on public.medication_logs for insert to authenticated with check (user_id = auth.uid());
create policy "medication_logs_update_own" on public.medication_logs for update to authenticated using (user_id = auth.uid()) with check (user_id = auth.uid());
create policy "medication_logs_delete_own" on public.medication_logs for delete to authenticated using (user_id = auth.uid());

create policy "appointments_select_own" on public.doctor_appointments for select to authenticated using (user_id = auth.uid());
create policy "appointments_insert_own" on public.doctor_appointments for insert to authenticated with check (user_id = auth.uid());
create policy "appointments_update_own" on public.doctor_appointments for update to authenticated using (user_id = auth.uid()) with check (user_id = auth.uid());
create policy "appointments_delete_own" on public.doctor_appointments for delete to authenticated using (user_id = auth.uid());

create policy "health_records_select_own" on public.health_records for select to authenticated using (user_id = auth.uid());
create policy "health_records_insert_own" on public.health_records for insert to authenticated with check (user_id = auth.uid());
create policy "health_records_update_own" on public.health_records for update to authenticated using (user_id = auth.uid()) with check (user_id = auth.uid());
create policy "health_records_delete_own" on public.health_records for delete to authenticated using (user_id = auth.uid());

create policy "prescriptions_select_own" on public.prescriptions for select to authenticated using (user_id = auth.uid());
create policy "prescriptions_insert_own" on public.prescriptions for insert to authenticated with check (user_id = auth.uid());
create policy "prescriptions_update_own" on public.prescriptions for update to authenticated using (user_id = auth.uid()) with check (user_id = auth.uid());
create policy "prescriptions_delete_own" on public.prescriptions for delete to authenticated using (user_id = auth.uid());

create policy "calendar_select_own" on public.user_calendar_events for select to authenticated using (user_id = auth.uid());
create policy "calendar_insert_own" on public.user_calendar_events for insert to authenticated with check (user_id = auth.uid());
create policy "calendar_update_own" on public.user_calendar_events for update to authenticated using (user_id = auth.uid()) with check (user_id = auth.uid());
create policy "calendar_delete_own" on public.user_calendar_events for delete to authenticated using (user_id = auth.uid());

create policy "reminders_select_own" on public.reminders for select to authenticated using (user_id = auth.uid());
create policy "reminders_insert_own" on public.reminders for insert to authenticated with check (user_id = auth.uid());
create policy "reminders_update_own" on public.reminders for update to authenticated using (user_id = auth.uid()) with check (user_id = auth.uid());
create policy "reminders_delete_own" on public.reminders for delete to authenticated using (user_id = auth.uid());

create policy "connections_select_participants" on public.connected_accounts for select to authenticated
  using (owner_user_id = auth.uid() or connected_user_id = auth.uid());
create policy "connections_insert_owner" on public.connected_accounts for insert to authenticated
  with check (owner_user_id = auth.uid());
create policy "connections_update_owner" on public.connected_accounts for update to authenticated
  using (owner_user_id = auth.uid()) with check (owner_user_id = auth.uid());
create policy "connections_delete_owner" on public.connected_accounts for delete to authenticated
  using (owner_user_id = auth.uid());

create policy "encrypted_vault_select_own" on public.encrypted_vault for select to authenticated using (user_id = auth.uid());
create policy "encrypted_vault_insert_own" on public.encrypted_vault for insert to authenticated with check (user_id = auth.uid());
create policy "encrypted_vault_update_own" on public.encrypted_vault for update to authenticated using (user_id = auth.uid()) with check (user_id = auth.uid());
create policy "encrypted_vault_delete_own" on public.encrypted_vault for delete to authenticated using (user_id = auth.uid());

-- Private bucket for prescription images/PDFs.
insert into storage.buckets (id, name, public)
values ('prescriptions', 'prescriptions', false)
on conflict (id) do nothing;

create policy "prescription_files_select_own" on storage.objects for select to authenticated
  using (bucket_id = 'prescriptions' and (storage.foldername(name))[1] = auth.uid()::text);
create policy "prescription_files_insert_own" on storage.objects for insert to authenticated
  with check (bucket_id = 'prescriptions' and (storage.foldername(name))[1] = auth.uid()::text);
create policy "prescription_files_update_own" on storage.objects for update to authenticated
  using (bucket_id = 'prescriptions' and (storage.foldername(name))[1] = auth.uid()::text)
  with check (bucket_id = 'prescriptions' and (storage.foldername(name))[1] = auth.uid()::text);
create policy "prescription_files_delete_own" on storage.objects for delete to authenticated
  using (bucket_id = 'prescriptions' and (storage.foldername(name))[1] = auth.uid()::text);
