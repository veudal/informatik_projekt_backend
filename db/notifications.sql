-- Die Tabelle notifications(id, user_id, title, body, created_at) existiert bereits.
-- Für Gelesen/Ungelesen braucht es zusätzlich den Zeitpunkt des Öffnens
-- (einmalig im Supabase SQL-Editor ausführen):
alter table public.notifications
    add column if not exists read_at timestamptz;

create index if not exists notifications_user_created_idx
    on public.notifications (user_id, created_at desc);
