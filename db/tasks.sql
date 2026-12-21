-- Erweitert die vorhandene Tabelle tasks für den Aufgaben-Tab und legt die
-- Tabelle für Vorlagen an. Einmalig im Supabase SQL-Editor ausführen, BEVOR
-- das neue Backend deployt wird. Mehrfaches Ausführen schadet nicht.
begin;

alter table public.tasks
    add column if not exists description    text,
    add column if not exists due_time       time,
    add column if not exists return_comment text,
    add column if not exists archived       boolean not null default false,
    add column if not exists completed_at   timestamptz,
    add column if not exists deleted_at     timestamptz;

-- Alte Prüfregel für den Status ersetzen, weil 'accepted' neu dazukommt
do $$
declare c text;
begin
    for c in
        select conname from pg_constraint
        where conrelid = 'public.tasks'::regclass
          and contype = 'c'
          and pg_get_constraintdef(oid) ~ '\mstatus\M'
    loop
        execute format('alter table public.tasks drop constraint %I', c);
    end loop;
end $$;

alter table public.tasks add constraint tasks_status_check
    check (status in ('open', 'accepted', 'done', 'approved', 'rejected'));

create index if not exists tasks_family_idx on public.tasks (family_id);

create table if not exists public.task_templates (
    id           uuid primary key default gen_random_uuid(),
    family_id    uuid not null references public.families (id) on delete cascade,
    title        text not null,
    description  text,
    reward_cents bigint not null check (reward_cents > 0),
    recurrence   text check (recurrence in ('weekly', 'monthly')),
    created_at   timestamptz not null default now()
);

create index if not exists task_templates_family_idx on public.task_templates (family_id);

-- Kein direkter Zugriff über die öffentliche Supabase-API, nur über das Backend
alter table public.task_templates enable row level security;

commit;

-- Kontrolle: Hier sollte KEIN Trigger erscheinen, der beim Status 'approved'
-- selbst Geld bucht, sonst würde die Belohnung doppelt überwiesen.
select tgname, pg_get_triggerdef(oid) as definition
from pg_trigger
where tgrelid = 'public.tasks'::regclass and not tgisinternal;
