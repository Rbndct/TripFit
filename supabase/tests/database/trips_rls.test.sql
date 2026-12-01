-- pgTAP: hardening of trips / itinerary_items / expenses (ownership immutability,
-- NOT NULL owner, authenticated-only initplan policies, FK indexes).
begin;
create extension if not exists pgtap with schema extensions;
select plan(6);

-- Fixtures (superuser)
insert into auth.users (id, email) values
  ('aaaaaaaa-0000-0000-0000-000000000001', 'a@example.test'),
  ('bbbbbbbb-0000-0000-0000-000000000002', 'b@example.test');
insert into public.trips (id, user_id, name) values
  ('a1000000-0000-0000-0000-00000000000a', 'aaaaaaaa-0000-0000-0000-000000000001', 'A trip'),
  ('b1000000-0000-0000-0000-00000000000b', 'bbbbbbbb-0000-0000-0000-000000000002', 'B trip');
insert into public.itinerary_items (id, trip_id, custom_name, day) values
  ('a2000000-0000-0000-0000-00000000000a', 'a1000000-0000-0000-0000-00000000000a', 'A stop', 1),
  ('b2000000-0000-0000-0000-00000000000b', 'b1000000-0000-0000-0000-00000000000b', 'B stop', 1);
insert into public.expenses (id, trip_id, itinerary_item_id, amount, currency) values
  ('a3000000-0000-0000-0000-00000000000a', 'a1000000-0000-0000-0000-00000000000a',
   'a2000000-0000-0000-0000-00000000000a', 10, 'USD');

set local role authenticated;
set local request.jwt.claims to '{"sub":"aaaaaaaa-0000-0000-0000-000000000001","role":"authenticated"}';

-- trips.user_id: NOT NULL and defaults to auth.uid()
insert into public.trips (name) values ('Defaulted owner');
reset role;
select ok(
  (select user_id from public.trips where name = 'Defaulted owner') = 'aaaaaaaa-0000-0000-0000-000000000001'::uuid
  and (select is_nullable from information_schema.columns
        where table_schema = 'public' and table_name = 'trips' and column_name = 'user_id') = 'NO',
  'trips_user_id_not_null_defaults_auth_uid');

set local role authenticated;
set local request.jwt.claims to '{"sub":"aaaaaaaa-0000-0000-0000-000000000001","role":"authenticated"}';

select throws_ok(
  $$update public.trips set user_id = 'bbbbbbbb-0000-0000-0000-000000000002'
    where id = 'a1000000-0000-0000-0000-00000000000a'$$,
  '42501', null, 'trips_update_cannot_reassign_user_id');

select throws_ok(
  $$update public.itinerary_items set trip_id = 'b1000000-0000-0000-0000-00000000000b'
    where id = 'a2000000-0000-0000-0000-00000000000a'$$,
  '42501', null, 'itinerary_items_update_cannot_repoint_to_foreign_trip');

select throws_ok(
  $$update public.expenses set itinerary_item_id = 'b2000000-0000-0000-0000-00000000000b'
    where id = 'a3000000-0000-0000-0000-00000000000a'$$,
  '42501', null, 'expenses_update_cannot_repoint_to_foreign_item');

reset role;

select is(
  (select count(*)::int from pg_indexes
    where schemaname = 'public'
      and indexname in ('expenses_itinerary_item_id_idx', 'itinerary_items_place_id_idx')),
  2,
  'fk_indexes_exist_on_expenses_and_itinerary_items');

-- Extra (not in the requested list): owner-table policies are authenticated-only
-- and every auth.uid() call is wrapped as (select auth.uid()).
select is(
  (select count(*)::int
     from pg_policies p
    cross join lateral (select coalesce(p.qual, '') || ' ' || coalesce(p.with_check, '') as e) x
    where p.schemaname = 'public'
      and p.tablename in ('trips', 'itinerary_items', 'expenses', 'trip_documents')
      and (p.roles <> array['authenticated']::name[]
           -- occurrences of auth.uid() (10 chars) vs SELECT auth.uid() (17 chars) must match
           or (length(x.e) - length(replace(x.e, 'auth.uid()', ''))) * 17
              <> (length(x.e) - length(replace(x.e, 'SELECT auth.uid()', ''))) * 10)),
  0,
  'owner_table_policies_are_authenticated_only_and_initplan');

select * from finish();
rollback;
