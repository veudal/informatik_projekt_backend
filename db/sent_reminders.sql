-- Merkt sich, welche Deadline-Erinnerung (Aufgaben, Sparziele) schon verschickt wurde,
-- damit jede nur einmal kommt – auch nach einem Neustart des Servers.
-- Einmalig im Supabase SQL-Editor ausführen, BEVOR das neue Backend deployt wird.
-- Mehrfaches Ausführen schadet nicht.
create table if not exists public.sent_reminders (
    reminder_key text primary key,          -- z. B. task-soon:<id>:2026-12-24T18:00
    created_at   timestamptz not null default now()
);

-- Kein direkter Zugriff über die öffentliche Supabase-API, nur über das Backend
alter table public.sent_reminders enable row level security;
