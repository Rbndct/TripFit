-- ROLLBACK for 20261129000001_auth_rls_hardening and 20261129000002_trip_documents.
-- NOT a migration: it lives outside supabase/migrations so the CLI never runs it by accident.
-- Run it manually (SQL editor or execute_sql) only if the live apply must be undone.
--
-- Not reversible: the hardening migration's `delete from trips where user_id is null`.
-- Live had 0 trips rows when it was applied, so nothing was lost.
-- After running this, also remove the two versions from supabase_migrations.schema_migrations:
--   delete from supabase_migrations.schema_migrations
--    where version in ('20261129000001', '20261129000002');
begin;

-- 1. trip_documents (table, triggers and policies go with it).
drop table if exists public.trip_documents cascade;
drop function if exists public.trip_documents_guard_user_id();
drop function if exists public.trip_documents_set_updated_at();
drop function if exists public.trip_documents_apply_tombstone();
drop function if exists public.trip_documents_enforce_row_cap();

-- 2. Hardened policies back to the initial-schema policies.
drop policy if exists trips_owner_select on public.trips;
drop policy if exists trips_owner_insert on public.trips;
drop policy if exists trips_owner_update on public.trips;
drop policy if exists trips_owner_delete on public.trips;
drop policy if exists itinerary_items_owner_select on public.itinerary_items;
drop policy if exists itinerary_items_owner_insert on public.itinerary_items;
drop policy if exists itinerary_items_owner_update on public.itinerary_items;
drop policy if exists itinerary_items_owner_delete on public.itinerary_items;
drop policy if exists expenses_owner_select on public.expenses;
drop policy if exists expenses_owner_insert on public.expenses;
drop policy if exists expenses_owner_update on public.expenses;
drop policy if exists expenses_owner_delete on public.expenses;

create policy trips_owner_select on public.trips for select using (auth.uid() = user_id);
create policy trips_owner_insert on public.trips for insert with check (auth.uid() = user_id);
create policy trips_owner_update on public.trips for update using (auth.uid() = user_id);
create policy trips_owner_delete on public.trips for delete using (auth.uid() = user_id);

create policy itinerary_items_owner_select on public.itinerary_items for select using (
    exists (select 1 from public.trips t where t.id = itinerary_items.trip_id and t.user_id = auth.uid())
);
create policy itinerary_items_owner_insert on public.itinerary_items for insert with check (
    exists (select 1 from public.trips t where t.id = itinerary_items.trip_id and t.user_id = auth.uid())
);
create policy itinerary_items_owner_update on public.itinerary_items for update using (
    exists (select 1 from public.trips t where t.id = itinerary_items.trip_id and t.user_id = auth.uid())
);
create policy itinerary_items_owner_delete on public.itinerary_items for delete using (
    exists (select 1 from public.trips t where t.id = itinerary_items.trip_id and t.user_id = auth.uid())
);

create policy expenses_owner_select on public.expenses for select using (
    exists (select 1 from public.trips t where t.id = expenses.trip_id and t.user_id = auth.uid())
);
create policy expenses_owner_insert on public.expenses for insert with check (
    exists (select 1 from public.trips t where t.id = expenses.trip_id and t.user_id = auth.uid())
);
create policy expenses_owner_update on public.expenses for update using (
    exists (select 1 from public.trips t where t.id = expenses.trip_id and t.user_id = auth.uid())
);
create policy expenses_owner_delete on public.expenses for delete using (
    exists (select 1 from public.trips t where t.id = expenses.trip_id and t.user_id = auth.uid())
);

-- 3. trips.user_id back to nullable with no default; drop the two added indexes.
alter table public.trips
    alter column user_id drop not null,
    alter column user_id drop default;
drop index if exists public.expenses_itinerary_item_id_idx;
drop index if exists public.itinerary_items_place_id_idx;

commit;
