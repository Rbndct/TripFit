-- pgTAP: RLS, triggers and constraints for public.trip_documents.
-- Run with `supabase test db` (local stack only). Fixtures are inserted as the
-- superuser before switching role; no basejump test-helpers dependency.
begin;
create extension if not exists pgtap with schema extensions;
select plan(33);

-- Fixtures (superuser)
insert into auth.users (id, email) values
  ('aaaaaaaa-0000-0000-0000-000000000001', 'a@example.test'),
  ('bbbbbbbb-0000-0000-0000-000000000002', 'b@example.test');

-- ---- user A: insert (user_id comes from the auth.uid() default) and select
set local role authenticated;
set local request.jwt.claims to '{"sub":"aaaaaaaa-0000-0000-0000-000000000001","role":"authenticated"}';

insert into public.trip_documents (trip_id, doc, schema)
values ('11111111-1111-1111-1111-111111111111', '{"v":1}', 1);

select is(
  (select user_id from public.trip_documents where trip_id = '11111111-1111-1111-1111-111111111111'),
  'aaaaaaaa-0000-0000-0000-000000000001'::uuid,
  'trip_documents_owner_inserts_and_selects_own_row');

-- ---- user A: update own row
update public.trip_documents set doc = '{"v":2}'
where trip_id = '11111111-1111-1111-1111-111111111111';

select is(
  (select doc->>'v' from public.trip_documents where trip_id = '11111111-1111-1111-1111-111111111111'),
  '2',
  'trip_documents_owner_updates_own_row');

-- ---- user B cannot see or update A's row
set local request.jwt.claims to '{"sub":"bbbbbbbb-0000-0000-0000-000000000002","role":"authenticated"}';

select is((select count(*)::int from public.trip_documents), 0,
  'trip_documents_other_user_selects_zero_rows');

update public.trip_documents set doc = '{"v":"hacked"}'
where trip_id = '11111111-1111-1111-1111-111111111111';

reset role;
-- superuser view: the update touched nothing
select is(
  (select doc->>'v' from public.trip_documents where trip_id = '11111111-1111-1111-1111-111111111111'),
  '2',
  'trip_documents_other_user_update_affects_zero_rows');

-- ---- no DELETE for authenticated at all (no grant, no policy): denied, not zero rows
select is(
  has_table_privilege('authenticated', 'public.trip_documents', 'DELETE'), false,
  'trip_documents_authenticated_has_no_delete_privilege');

set local role authenticated;
set local request.jwt.claims to '{"sub":"bbbbbbbb-0000-0000-0000-000000000002","role":"authenticated"}';
select throws_ok(
  $$delete from public.trip_documents where trip_id = '11111111-1111-1111-1111-111111111111'$$,
  '42501', null, 'trip_documents_authenticated_delete_denied_other_user');
set local request.jwt.claims to '{"sub":"aaaaaaaa-0000-0000-0000-000000000001","role":"authenticated"}';
select throws_ok(
  $$delete from public.trip_documents where trip_id = '11111111-1111-1111-1111-111111111111'$$,
  '42501', null, 'trip_documents_authenticated_delete_denied_owner');
reset role;
select is(
  (select count(*)::int from public.trip_documents
    where user_id = 'aaaaaaaa-0000-0000-0000-000000000001'),
  1,
  'trip_documents_row_survives_denied_deletes');

-- ---- anon: no access at all (no grants, so denied rather than zero rows)
set local role anon;
set local request.jwt.claims to '{"role":"anon"}';
select throws_ok($$select * from public.trip_documents$$, '42501', null,
  'trip_documents_anon_selects_zero_and_insert_denied');
select throws_ok(
  $$insert into public.trip_documents (trip_id, user_id, doc, schema)
    values ('22222222-2222-2222-2222-222222222222','aaaaaaaa-0000-0000-0000-000000000001','{}',1)$$,
  '42501', null, 'trip_documents_anon_selects_zero_and_insert_denied');

-- ---- B cannot insert a row owned by A
set local role authenticated;
set local request.jwt.claims to '{"sub":"bbbbbbbb-0000-0000-0000-000000000002","role":"authenticated"}';
select throws_ok(
  $$insert into public.trip_documents (trip_id, user_id, doc, schema)
    values ('33333333-3333-3333-3333-333333333333','aaaaaaaa-0000-0000-0000-000000000001','{}',1)$$,
  '42501', null, 'trip_documents_insert_with_foreign_user_id_rejected');

-- ---- A cannot reassign user_id on own row
set local request.jwt.claims to '{"sub":"aaaaaaaa-0000-0000-0000-000000000001","role":"authenticated"}';
select throws_ok(
  $$update public.trip_documents set user_id = 'bbbbbbbb-0000-0000-0000-000000000002'
    where trip_id = '11111111-1111-1111-1111-111111111111'$$,
  '42501', null, 'trip_documents_update_user_id_rejected');

-- ---- anonymous sign-ins (JWT claim is_anonymous = true) cannot write, even as their own user
set local request.jwt.claims to '{"sub":"aaaaaaaa-0000-0000-0000-000000000001","role":"authenticated","is_anonymous":true}';
select throws_ok(
  $$insert into public.trip_documents (trip_id, doc, schema)
    values ('12121212-1212-1212-1212-121212121212', '{}', 1)$$,
  '42501', null, 'trip_documents_anonymous_jwt_cannot_insert');
-- the update policy filters the row out: no error, zero rows touched
update public.trip_documents set doc = '{"v":"anon"}'
where trip_id = '11111111-1111-1111-1111-111111111111';
select is(
  (select doc->>'v' from public.trip_documents where trip_id = '11111111-1111-1111-1111-111111111111'),
  '2',
  'trip_documents_anonymous_jwt_cannot_update');

-- a normal (non-anonymous) user still can insert and update
set local request.jwt.claims to '{"sub":"aaaaaaaa-0000-0000-0000-000000000001","role":"authenticated","is_anonymous":false}';
select lives_ok(
  $$insert into public.trip_documents (trip_id, doc, schema)
    values ('12121212-1212-1212-1212-121212121212', '{}', 1)$$,
  'trip_documents_non_anonymous_jwt_can_insert');
update public.trip_documents set doc = '{"v":2,"ok":true}'
where trip_id = '11111111-1111-1111-1111-111111111111';
select is(
  (select doc->>'ok' from public.trip_documents where trip_id = '11111111-1111-1111-1111-111111111111'),
  'true',
  'trip_documents_non_anonymous_jwt_can_update');
set local request.jwt.claims to '{"sub":"aaaaaaaa-0000-0000-0000-000000000001","role":"authenticated"}';

-- ---- upsert same key twice leaves one row
insert into public.trip_documents (trip_id, doc, schema)
values ('44444444-4444-4444-4444-444444444444', '{"n":1}', 1)
on conflict (user_id, trip_id) do update set doc = excluded.doc;
insert into public.trip_documents (trip_id, doc, schema)
values ('44444444-4444-4444-4444-444444444444', '{"n":2}', 1)
on conflict (user_id, trip_id) do update set doc = excluded.doc;
select is(
  (select count(*)::int from public.trip_documents where trip_id = '44444444-4444-4444-4444-444444444444'),
  1, 'trip_documents_upsert_same_key_twice_leaves_one_row');

-- ---- oversize doc (> 1,000,000 bytes) violates the check constraint
select throws_ok(
  $$insert into public.trip_documents (trip_id, doc, schema)
    values ('55555555-5555-5555-5555-555555555555', jsonb_build_object('x', repeat('a', 1000001)), 1)$$,
  '23514', null, 'trip_documents_oversize_doc_rejected');

-- ---- updated_at is server-set; client-supplied values are overwritten
insert into public.trip_documents (trip_id, doc, schema, updated_at)
values ('66666666-6666-6666-6666-666666666666', '{}', 1, '2000-01-01');
update public.trip_documents set updated_at = '2001-01-01', doc = '{"v":3}'
where trip_id = '66666666-6666-6666-6666-666666666666';
select is(
  (select updated_at from public.trip_documents where trip_id = '66666666-6666-6666-6666-666666666666'),
  now(),
  'trip_documents_updated_at_set_by_server_on_update');

-- ---- doc must be a JSON object; schema must be >= 1
select throws_ok(
  $$insert into public.trip_documents (trip_id, doc, schema)
    values ('88888888-8888-8888-8888-888888888881', '[]', 1)$$,
  '23514', null, 'trip_documents_doc_array_rejected');
select throws_ok(
  $$insert into public.trip_documents (trip_id, doc, schema)
    values ('88888888-8888-8888-8888-888888888882', '"text"', 1)$$,
  '23514', null, 'trip_documents_doc_scalar_rejected');
select throws_ok(
  $$insert into public.trip_documents (trip_id, doc, schema)
    values ('88888888-8888-8888-8888-888888888883', '{}', 0)$$,
  '23514', null, 'trip_documents_schema_below_one_rejected');

-- ---- soft delete: server time, doc wiped
update public.trip_documents set deleted_at = '2000-01-01'
where trip_id = '44444444-4444-4444-4444-444444444444';
select is(
  (select deleted_at from public.trip_documents where trip_id = '44444444-4444-4444-4444-444444444444'),
  now(),
  'trip_documents_delete_uses_server_time');
select is(
  (select doc from public.trip_documents where trip_id = '44444444-4444-4444-4444-444444444444'),
  '{}'::jsonb,
  'trip_documents_delete_wipes_doc');

-- ---- tombstones are terminal
update public.trip_documents set deleted_at = null
where trip_id = '44444444-4444-4444-4444-444444444444';
select isnt(
  (select deleted_at from public.trip_documents where trip_id = '44444444-4444-4444-4444-444444444444'),
  null,
  'trip_documents_tombstone_cannot_be_revived');

-- an upsert after delete neither revives the row nor restores content
insert into public.trip_documents (trip_id, doc, schema)
values ('44444444-4444-4444-4444-444444444444', '{"n":9}', 1)
on conflict (user_id, trip_id) do update set doc = excluded.doc;
select isnt(
  (select deleted_at from public.trip_documents where trip_id = '44444444-4444-4444-4444-444444444444'),
  null,
  'trip_documents_upsert_after_delete_does_not_revive');
select is(
  (select doc from public.trip_documents where trip_id = '44444444-4444-4444-4444-444444444444'),
  '{}'::jsonb,
  'trip_documents_upsert_after_delete_keeps_doc_wiped');

-- a row inserted already deleted is stamped by the server and wiped
insert into public.trip_documents (trip_id, doc, schema, deleted_at)
values ('77777777-7777-7777-7777-777777777777', '{"x":1}', 1, '2000-01-01');
select ok(
  (select deleted_at = now() and doc = '{}'::jsonb from public.trip_documents
    where trip_id = '77777777-7777-7777-7777-777777777777'),
  'trip_documents_insert_born_deleted_is_stamped_and_wiped');

-- ---- row cap: 100 per user
insert into public.trip_documents (trip_id, doc, schema)
select gen_random_uuid(), '{}', 1
from generate_series(1, 100 - (select count(*)::int from public.trip_documents));
select is(
  (select count(*)::int from public.trip_documents), 100,
  'trip_documents_user_filled_to_cap');
select throws_ok(
  $$insert into public.trip_documents (trip_id, doc, schema)
    values ('99999999-9999-9999-9999-999999999999', '{}', 1)$$,
  '54000', null, 'trip_documents_row_cap_rejects_101st_row');
select lives_ok(
  $$insert into public.trip_documents (trip_id, doc, schema)
    values ('11111111-1111-1111-1111-111111111111', '{"v":4}', 1)
    on conflict (user_id, trip_id) do update set doc = excluded.doc$$,
  'trip_documents_upsert_of_existing_row_allowed_at_cap');

-- the cap is per user: B is unaffected by A being full
set local request.jwt.claims to '{"sub":"bbbbbbbb-0000-0000-0000-000000000002","role":"authenticated"}';
select lives_ok(
  $$insert into public.trip_documents (trip_id, doc, schema)
    values ('99999999-9999-9999-9999-999999999998', '{}', 1)$$,
  'trip_documents_row_cap_is_per_user');

-- ---- policies: exactly 3 (select, insert, update), all restricted to authenticated
reset role;
select is(
  (select count(*)::text || '/' || count(*) filter (where roles <> array['authenticated']::name[])::text
     from pg_policies
    where schemaname = 'public' and tablename = 'trip_documents'),
  '3/0',
  'trip_documents_policies_are_authenticated_only');

select * from finish();
rollback;
