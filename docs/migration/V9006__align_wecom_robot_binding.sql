-- V9006: 把历史个性化分支的 wecom_robot_binding 结构对齐到官方 V136 定义。
-- 背景：V9001 与曾导入的个性化 schema 定义了带 is_deleted、uk_wecom_shared_group 及
-- idx_wecom_tenant_agent(tenant_id, agent_id, is_deleted) 的同名表；官方 V136 为
-- 无 is_deleted、uk_wecom_group(platform_config_id, group_id) 与
-- idx_wecom_tenant_agent(tenant_id, agent_id)。本迁移只收口结构，不改业务数据。
-- V136/V9001 均已发布，原文件不变；每步先查 information_schema，可安全重跑。

-- 1. 删除列数/列序不符的旧索引，稍后按官方定义重建。
SET @wecom_idx_columns = (
  SELECT GROUP_CONCAT(COLUMN_NAME ORDER BY SEQ_IN_INDEX)
  FROM information_schema.STATISTICS
  WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'wecom_robot_binding'
    AND INDEX_NAME = 'idx_wecom_tenant_agent'
);
SET @ddl = CASE
  WHEN @wecom_idx_columns IS NOT NULL AND @wecom_idx_columns <> 'tenant_id,agent_id'
    THEN 'ALTER TABLE `wecom_robot_binding` DROP INDEX `idx_wecom_tenant_agent`'
  ELSE 'SELECT 1'
END;
PREPARE stmt FROM @ddl;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

-- 2. 删除个性化独有的 is_deleted 列（官方代码不使用该列）。
SET @ddl = (
  SELECT IF(COUNT(*) = 0,
    'SELECT 1',
    'ALTER TABLE `wecom_robot_binding` DROP COLUMN `is_deleted`')
  FROM information_schema.COLUMNS
  WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'wecom_robot_binding' AND COLUMN_NAME = 'is_deleted'
);
PREPARE stmt FROM @ddl;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

-- 3. 若官方两列索引缺失则创建。
SET @ddl = (
  SELECT IF(COUNT(*) = 0,
    'ALTER TABLE `wecom_robot_binding` ADD INDEX `idx_wecom_tenant_agent` (`tenant_id`, `agent_id`)',
    'SELECT 1')
  FROM information_schema.STATISTICS
  WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'wecom_robot_binding' AND INDEX_NAME = 'idx_wecom_tenant_agent'
);
PREPARE stmt FROM @ddl;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

-- 4. 唯一键名对齐到官方 uk_wecom_group：先补官方名再删旧名，迁移过程唯一约束不中断。
SET @ddl = (
  SELECT IF(COUNT(*) = 0,
    'ALTER TABLE `wecom_robot_binding` ADD UNIQUE INDEX `uk_wecom_group` (`platform_config_id`, `group_id`)',
    'SELECT 1')
  FROM information_schema.STATISTICS
  WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'wecom_robot_binding' AND INDEX_NAME = 'uk_wecom_group'
);
PREPARE stmt FROM @ddl;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

SET @ddl = (
  SELECT IF(COUNT(*) = 0,
    'SELECT 1',
    'ALTER TABLE `wecom_robot_binding` DROP INDEX `uk_wecom_shared_group`')
  FROM information_schema.STATISTICS
  WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'wecom_robot_binding' AND INDEX_NAME = 'uk_wecom_shared_group'
);
PREPARE stmt FROM @ddl;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;
