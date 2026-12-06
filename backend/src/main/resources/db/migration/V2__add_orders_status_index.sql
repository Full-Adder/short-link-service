-- C-M19：订单按「用户 + 状态」查询缺索引
-- 下单幂等（user_id + status + pay_expire_at）、我的订单列表（user_id + status）、
-- 惰性关单 UPDATE（user_id + status）此前都只能走 idx_orders_user_created 的 user_id 前缀并回表。
ALTER TABLE `orders`
    ADD KEY `idx_orders_user_status_created` (`user_id`, `status`, `created_at`);
