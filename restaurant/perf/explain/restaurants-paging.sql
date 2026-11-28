select current_database() = 'restaurant_perf' as ok \gset
\if :ok
\else
  \echo 'refusing: run against restaurant_perf'
  \set ON_ERROR_STOP on
  select 1/0;
  \quit
\endif

-- The page and count statements are Hibernate's, copied from its log for
-- GET /api/v1/restaurants?size=50&page=1, including the second join on users that the
-- entity graph adds. Each runs twice; keep the second, warm-cache run.
-- The keyset query starts after the last row of the page before the last full page,
-- so it returns the same 50 rows as the offset query.

\echo '-- real volume'
select count(*) as total from restaurants r1_0 join users u1_0 on u1_0.user_id = r1_0.user_id
 where u1_0.user_deleted_at is null \gset
select (:total / 50 - 1) * 50 as last_offset, (:total / 50 - 1) * 50 - 1 as before_offset \gset
select r1_0.restaurant_id as after_id from restaurants r1_0 join users u1_0 on u1_0.user_id = r1_0.user_id
 where u1_0.user_deleted_at is null order by r1_0.restaurant_id offset :before_offset rows fetch first 1 rows only \gset
\echo total=:total last_offset=:last_offset after_id=:after_id

\echo '-- first page'
explain (analyze, buffers)
select r1_0.restaurant_id, r1_0.restaurant_is_open, r1_0.restaurant_description, r1_0.restaurant_name, r1_0.user_id,
       u2_0.user_id, u2_0.user_date_of_birth, u2_0.user_deleted_at, u2_0.user_email, u2_0.user_gender,
       u2_0.user_keycloak_id, u2_0.user_name, u2_0.user_phone
  from restaurants r1_0 join users u1_0 on u1_0.user_id = r1_0.user_id join users u2_0 on u2_0.user_id = r1_0.user_id
 where u1_0.user_deleted_at is null
 order by r1_0.restaurant_id offset 0 rows fetch first 20 rows only;
\g
\echo '-- last full page'
explain (analyze, buffers)
select r1_0.restaurant_id, r1_0.restaurant_is_open, r1_0.restaurant_description, r1_0.restaurant_name, r1_0.user_id,
       u2_0.user_id, u2_0.user_date_of_birth, u2_0.user_deleted_at, u2_0.user_email, u2_0.user_gender,
       u2_0.user_keycloak_id, u2_0.user_name, u2_0.user_phone
  from restaurants r1_0 join users u1_0 on u1_0.user_id = r1_0.user_id join users u2_0 on u2_0.user_id = r1_0.user_id
 where u1_0.user_deleted_at is null
 order by r1_0.restaurant_id offset :last_offset rows fetch first 50 rows only;
\g
\echo '-- count'
explain (analyze, buffers)
select count(*) from restaurants r1_0 join users u1_0 on u1_0.user_id = r1_0.user_id
 where u1_0.user_deleted_at is null;
\g
\echo '-- keyset last page'
explain (analyze, buffers)
select r1_0.restaurant_id, r1_0.restaurant_is_open, r1_0.restaurant_description, r1_0.restaurant_name, r1_0.user_id,
       u2_0.user_id, u2_0.user_date_of_birth, u2_0.user_deleted_at, u2_0.user_email, u2_0.user_gender,
       u2_0.user_keycloak_id, u2_0.user_name, u2_0.user_phone
  from restaurants r1_0 join users u1_0 on u1_0.user_id = r1_0.user_id join users u2_0 on u2_0.user_id = r1_0.user_id
 where u1_0.user_deleted_at is null and r1_0.restaurant_id > :after_id
 order by r1_0.restaurant_id fetch first 50 rows only;
\g

begin;
insert into users (user_name, user_email)
select 'Paging Restaurant ' || n, 'paging-' || n || '@example.com'
  from generate_series(1, 100000) as n;
insert into restaurants (user_id, restaurant_name, restaurant_description, restaurant_is_open)
select user_id, user_name, 'Synthetic, rolled back.', true
  from users
 where user_email like 'paging-%';
analyze users, restaurants;

\echo '-- 100k restaurants'
select count(*) as total from restaurants r1_0 join users u1_0 on u1_0.user_id = r1_0.user_id
 where u1_0.user_deleted_at is null \gset
select (:total / 50 - 1) * 50 as last_offset, (:total / 50 - 1) * 50 - 1 as before_offset \gset
select r1_0.restaurant_id as after_id from restaurants r1_0 join users u1_0 on u1_0.user_id = r1_0.user_id
 where u1_0.user_deleted_at is null order by r1_0.restaurant_id offset :before_offset rows fetch first 1 rows only \gset
\echo total=:total last_offset=:last_offset after_id=:after_id

\echo '-- first page'
explain (analyze, buffers)
select r1_0.restaurant_id, r1_0.restaurant_is_open, r1_0.restaurant_description, r1_0.restaurant_name, r1_0.user_id,
       u2_0.user_id, u2_0.user_date_of_birth, u2_0.user_deleted_at, u2_0.user_email, u2_0.user_gender,
       u2_0.user_keycloak_id, u2_0.user_name, u2_0.user_phone
  from restaurants r1_0 join users u1_0 on u1_0.user_id = r1_0.user_id join users u2_0 on u2_0.user_id = r1_0.user_id
 where u1_0.user_deleted_at is null
 order by r1_0.restaurant_id offset 0 rows fetch first 20 rows only;
\g
\echo '-- last full page'
explain (analyze, buffers)
select r1_0.restaurant_id, r1_0.restaurant_is_open, r1_0.restaurant_description, r1_0.restaurant_name, r1_0.user_id,
       u2_0.user_id, u2_0.user_date_of_birth, u2_0.user_deleted_at, u2_0.user_email, u2_0.user_gender,
       u2_0.user_keycloak_id, u2_0.user_name, u2_0.user_phone
  from restaurants r1_0 join users u1_0 on u1_0.user_id = r1_0.user_id join users u2_0 on u2_0.user_id = r1_0.user_id
 where u1_0.user_deleted_at is null
 order by r1_0.restaurant_id offset :last_offset rows fetch first 50 rows only;
\g
\echo '-- count'
explain (analyze, buffers)
select count(*) from restaurants r1_0 join users u1_0 on u1_0.user_id = r1_0.user_id
 where u1_0.user_deleted_at is null;
\g
\echo '-- keyset last page'
explain (analyze, buffers)
select r1_0.restaurant_id, r1_0.restaurant_is_open, r1_0.restaurant_description, r1_0.restaurant_name, r1_0.user_id,
       u2_0.user_id, u2_0.user_date_of_birth, u2_0.user_deleted_at, u2_0.user_email, u2_0.user_gender,
       u2_0.user_keycloak_id, u2_0.user_name, u2_0.user_phone
  from restaurants r1_0 join users u1_0 on u1_0.user_id = r1_0.user_id join users u2_0 on u2_0.user_id = r1_0.user_id
 where u1_0.user_deleted_at is null and r1_0.restaurant_id > :after_id
 order by r1_0.restaurant_id fetch first 50 rows only;
\g
rollback;
