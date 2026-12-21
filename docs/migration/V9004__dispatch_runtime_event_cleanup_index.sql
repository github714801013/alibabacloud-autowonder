-- 运行事件保留清理：为 dispatch_runtime_event 增加按创建时间的清理索引。
-- 存量数据库执行一次本迁移；新建数据库使用 docs/autowonder-schema.sql。
-- 不会自动执行迁移：请在发布代码前手动执行；先迁移、再发布服务端。
--
-- 模型：
--   dispatch_runtime_event.idx_gmt_create  支撑清理任务按 gmt_create 定位 30 天前的
--   agent.message 批次删除，避免约 9506 万行表全表扫描；不新增、不修改列与既有索引。
--
-- 重复执行：加索引前先查 information_schema，可安全重跑。
-- 在线 DDL：ALGORITHM=INPLACE, LOCK=NONE，执行期间不锁表。

SET @ddl = (
  SELECT IF(COUNT(*) = 0,
    'ALTER TABLE `dispatch_runtime_event` ADD INDEX idx_gmt_create (gmt_create), ALGORITHM=INPLACE, LOCK=NONE',
    'SELECT 1')
  FROM information_schema.STATISTICS
  WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'dispatch_runtime_event' AND INDEX_NAME = 'idx_gmt_create'
);
PREPARE stmt FROM @ddl;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;
