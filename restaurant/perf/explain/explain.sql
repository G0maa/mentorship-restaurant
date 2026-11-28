select current_database() = 'restaurant_perf' as ok \gset
\if :ok
\else
  \echo 'refusing: run against restaurant_perf'
  \set ON_ERROR_STOP on
  select 1/0;
  \quit
\endif

select restaurant_id as restaurant_id from orders group by restaurant_id order by count(*) desc limit 1 \gset
select customer_id as customer_id from orders group by customer_id order by count(*) desc limit 1 \gset
\echo restaurant_id=:restaurant_id customer_id=:customer_id

\echo '-- stale placed orders'
-- The stale-order job rejects every PLACED order older than 15 minutes whenever the app runs, so
-- the seeded PLACED rows are gone; recreate some inside a transaction that is rolled back.
begin;
update orders set order_status = 'PLACED'
 where order_id in (select order_id from orders where order_status = 'DELIVERED' order by order_id limit 1000);
explain (analyze, buffers)
select o1_0.order_id from orders o1_0
 where o1_0.order_status = 'PLACED' and o1_0.order_created_at < now() - interval '15 minutes';
explain (analyze, buffers)
select o1_0.order_id from orders o1_0
 where o1_0.order_status = 'PLACED' and o1_0.order_created_at < now() - interval '15 minutes';
rollback;

\echo '-- restaurant active-order check'
explain (analyze, buffers)
select o1_0.order_id from orders o1_0
 where o1_0.restaurant_id = :restaurant_id
   and o1_0.order_status in ('PLACED', 'ACCEPTED', 'PREPARING', 'READY_FOR_PICKUP', 'PICKED_UP')
 fetch first 1 rows only;
explain (analyze, buffers)
select o1_0.order_id from orders o1_0
 where o1_0.restaurant_id = :restaurant_id
   and o1_0.order_status in ('PLACED', 'ACCEPTED', 'PREPARING', 'READY_FOR_PICKUP', 'PICKED_UP')
 fetch first 1 rows only;

\echo '-- customer order history'
explain (analyze, buffers)
select o1_0.*, r1_0.*, t1_0.*
  from orders o1_0
  join restaurants r1_0 on r1_0.restaurant_id = o1_0.restaurant_id
  left join transaction t1_0 on t1_0.order_id = o1_0.order_id
 where o1_0.customer_id = :customer_id
 order by o1_0.order_created_at desc, o1_0.order_id desc
 fetch first 21 rows only;
explain (analyze, buffers)
select o1_0.*, r1_0.*, t1_0.*
  from orders o1_0
  join restaurants r1_0 on r1_0.restaurant_id = o1_0.restaurant_id
  left join transaction t1_0 on t1_0.order_id = o1_0.order_id
 where o1_0.customer_id = :customer_id
 order by o1_0.order_created_at desc, o1_0.order_id desc
 fetch first 21 rows only;
