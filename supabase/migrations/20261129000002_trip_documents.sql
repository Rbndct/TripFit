-- Upload-only trip backup (ADR-001 task 11). One JSON snapshot per (user, trip).
--
-- OPERATIONAL REQUIREMENT: anonymous sign-ins must stay DISABLED in the Supabase dashboard
-- (Authentication > Providers). Anonymous users receive the `authenticated` role, so they
-- would pass every policy below and could store backups without an account. As defence in
-- depth the insert and update policies also reject a JWT carrying is_anonymous = true.
--
-- OPERATIONAL REQUIREMENT: email confirmation must stay ON, so that a row can only be written
-- by an account whose mailbox the signer controls.
--
-- STORAGE BOUND: per-user total storage is bounded only by the caps below: 100 rows x 1 MB
-- per doc, about 100 MB per user. There is no global or per-project quota here.
--
-- DELETE MODEL: the client has no DELETE path (no grant, no policy). Rows are archived or
-- tombstoned via deleted_at. This also stops a delete-then-reinsert that would revive a
-- tombstone and free a slot under the row cap. Rows go away only with the auth.users cascade.
create table public.trip_documents (
    trip_id uuid not null,
    user_id uuid not null default auth.uid() references auth.users(id) on delete cascade,
    doc jsonb not null,
    schema int not null,
    updated_at timestamptz not null default now(),
    deleted_at timestamptz,
    primary key (user_id, trip_id),
    constraint trip_documents_doc_size check (octet_length(doc::text) <= 1000000),
    constraint trip_documents_doc_is_object check (jsonb_typeof(doc) = 'object'),
    constraint trip_documents_schema_positive check (schema >= 1)
);

alter table public.trip_documents enable row level security;

-- No anon access; authenticated may select, insert and update (RLS narrows to own rows).
-- No DELETE grant: see DELETE MODEL above.
revoke all on public.trip_documents from public, anon, authenticated;
grant select, insert, update on public.trip_documents to authenticated;

create policy trip_documents_owner_select on public.trip_documents for select to authenticated
    using (user_id = (select auth.uid()));
create policy trip_documents_owner_insert on public.trip_documents for insert to authenticated
    with check (user_id = (select auth.uid())
        and coalesce((select auth.jwt()->>'is_anonymous')::boolean, false) = false);
create policy trip_documents_owner_update on public.trip_documents for update to authenticated
    using (user_id = (select auth.uid())
        and coalesce((select auth.jwt()->>'is_anonymous')::boolean, false) = false)
    with check (user_id = (select auth.uid())
        and coalesce((select auth.jwt()->>'is_anonymous')::boolean, false) = false);

-- user_id is immutable.
create function public.trip_documents_guard_user_id() returns trigger
language plpgsql set search_path = '' as $$
begin
    if new.user_id is distinct from old.user_id then
        raise exception 'trip_documents.user_id is immutable' using errcode = '42501';
    end if;
    return new;
end;
$$;
create trigger trip_documents_guard_user_id
    before update on public.trip_documents
    for each row execute function public.trip_documents_guard_user_id();

-- updated_at comes from the server clock, never from the client.
create function public.trip_documents_set_updated_at() returns trigger
language plpgsql set search_path = '' as $$
begin
    new.updated_at := now();
    return new;
end;
$$;
create trigger trip_documents_set_updated_at
    before insert or update on public.trip_documents
    for each row execute function public.trip_documents_set_updated_at();

-- Soft delete is owned by the server.
--  * deleted_at going from NULL to a value (on UPDATE, or on INSERT of a row that is born
--    deleted) is stamped with the server clock; the client value is ignored. The doc is wiped
--    to '{}' so a soft-deleted row keeps no personal data.
--  * Tombstones are terminal. Once deleted_at is set, an UPDATE cannot clear or change it,
--    and the doc stays '{}'. Attempts are IGNORED rather than raised, so a client retry loop
--    cannot spin on an error: an upsert after a delete succeeds at the HTTP level but does
--    NOT revive the row or restore its content. To back the trip up again the client must
--    use a new trip_id.
create function public.trip_documents_apply_tombstone() returns trigger
language plpgsql set search_path = '' as $$
begin
    if tg_op = 'UPDATE' and old.deleted_at is not null then
        new.deleted_at := old.deleted_at;
        new.doc := '{}'::jsonb;
    elsif new.deleted_at is not null then
        new.deleted_at := now();
        new.doc := '{}'::jsonb;
    end if;
    return new;
end;
$$;
create trigger trip_documents_apply_tombstone
    before insert or update on public.trip_documents
    for each row execute function public.trip_documents_apply_tombstone();

-- At most 100 rows per user (tombstones count: they are rows). An INSERT .. ON CONFLICT DO
-- UPDATE also fires this trigger before the conflict is detected, so a write to an existing
-- (user_id, trip_id) is always allowed, even at the cap. The per-user advisory lock keeps two
-- concurrent inserts from both slipping under the cap.
create function public.trip_documents_enforce_row_cap() returns trigger
language plpgsql set search_path = '' as $$
begin
    perform pg_advisory_xact_lock(hashtextextended(new.user_id::text, 0));
    if exists (select 1 from public.trip_documents
                where user_id = new.user_id and trip_id = new.trip_id) then
        return new;
    end if;
    if (select count(*) from public.trip_documents where user_id = new.user_id) >= 100 then
        raise exception 'trip_documents row limit (100) reached for this user'
            using errcode = '54000';
    end if;
    return new;
end;
$$;
create trigger trip_documents_enforce_row_cap
    before insert on public.trip_documents
    for each row execute function public.trip_documents_enforce_row_cap();

-- Trigger functions are not callable through the API.
revoke execute on function public.trip_documents_guard_user_id() from public, anon, authenticated;
revoke execute on function public.trip_documents_set_updated_at() from public, anon, authenticated;
revoke execute on function public.trip_documents_apply_tombstone() from public, anon, authenticated;
revoke execute on function public.trip_documents_enforce_row_cap() from public, anon, authenticated;
