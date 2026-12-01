-- Auth/RLS hardening (ADR-001 task 9).
-- Guard: trips with no owner are unreachable under RLS and block NOT NULL.
-- Live has 0 trips rows (verified 2026-11-29), so this deletes nothing there.
delete from public.trips where user_id is null;

alter table public.trips
    alter column user_id set default auth.uid(),
    alter column user_id set not null;

-- Indexes for foreign keys flagged as unindexed.
create index if not exists expenses_itinerary_item_id_idx on public.expenses(itinerary_item_id);
create index if not exists itinerary_items_place_id_idx on public.itinerary_items(place_id);

-- cities_public_read / places_public_read are intentionally left unchanged.

-- trips
drop policy if exists trips_owner_select on public.trips;
drop policy if exists trips_owner_insert on public.trips;
drop policy if exists trips_owner_update on public.trips;
drop policy if exists trips_owner_delete on public.trips;

create policy trips_owner_select on public.trips for select to authenticated
    using ((select auth.uid()) = user_id);
create policy trips_owner_insert on public.trips for insert to authenticated
    with check ((select auth.uid()) = user_id);
create policy trips_owner_update on public.trips for update to authenticated
    using ((select auth.uid()) = user_id)
    with check ((select auth.uid()) = user_id);
create policy trips_owner_delete on public.trips for delete to authenticated
    using ((select auth.uid()) = user_id);

-- itinerary_items: scoped through the parent trip; WITH CHECK stops repointing to a foreign trip.
drop policy if exists itinerary_items_owner_select on public.itinerary_items;
drop policy if exists itinerary_items_owner_insert on public.itinerary_items;
drop policy if exists itinerary_items_owner_update on public.itinerary_items;
drop policy if exists itinerary_items_owner_delete on public.itinerary_items;

create policy itinerary_items_owner_select on public.itinerary_items for select to authenticated
    using (exists (select 1 from public.trips t
                   where t.id = itinerary_items.trip_id and t.user_id = (select auth.uid())));
create policy itinerary_items_owner_insert on public.itinerary_items for insert to authenticated
    with check (exists (select 1 from public.trips t
                        where t.id = itinerary_items.trip_id and t.user_id = (select auth.uid())));
create policy itinerary_items_owner_update on public.itinerary_items for update to authenticated
    using (exists (select 1 from public.trips t
                   where t.id = itinerary_items.trip_id and t.user_id = (select auth.uid())))
    with check (exists (select 1 from public.trips t
                        where t.id = itinerary_items.trip_id and t.user_id = (select auth.uid())));
create policy itinerary_items_owner_delete on public.itinerary_items for delete to authenticated
    using (exists (select 1 from public.trips t
                   where t.id = itinerary_items.trip_id and t.user_id = (select auth.uid())));

-- expenses: scoped through the parent trip; an expense may only reference an
-- itinerary item of the same trip (blocks repointing to a foreign item).
drop policy if exists expenses_owner_select on public.expenses;
drop policy if exists expenses_owner_insert on public.expenses;
drop policy if exists expenses_owner_update on public.expenses;
drop policy if exists expenses_owner_delete on public.expenses;

create policy expenses_owner_select on public.expenses for select to authenticated
    using (exists (select 1 from public.trips t
                   where t.id = expenses.trip_id and t.user_id = (select auth.uid())));
create policy expenses_owner_insert on public.expenses for insert to authenticated
    with check (
        exists (select 1 from public.trips t
                where t.id = expenses.trip_id and t.user_id = (select auth.uid()))
        and (expenses.itinerary_item_id is null
             or exists (select 1 from public.itinerary_items i
                        where i.id = expenses.itinerary_item_id and i.trip_id = expenses.trip_id)));
create policy expenses_owner_update on public.expenses for update to authenticated
    using (exists (select 1 from public.trips t
                   where t.id = expenses.trip_id and t.user_id = (select auth.uid())))
    with check (
        exists (select 1 from public.trips t
                where t.id = expenses.trip_id and t.user_id = (select auth.uid()))
        and (expenses.itinerary_item_id is null
             or exists (select 1 from public.itinerary_items i
                        where i.id = expenses.itinerary_item_id and i.trip_id = expenses.trip_id)));
create policy expenses_owner_delete on public.expenses for delete to authenticated
    using (exists (select 1 from public.trips t
                   where t.id = expenses.trip_id and t.user_id = (select auth.uid())));
