-- V9005: 拆分 V121 的外部链接索引收拢操作。
-- 背景：部分托管 MySQL 服务拒绝在同一 ALTER 中同时执行 DROP INDEX 与 ADD INDEX。
-- V121 为已发布迁移，保持原文件不变；本迁移按相同判定条件把收拢拆成两条 ALTER：
-- 先删除旧本地唯一键与查询索引，再重建唯一键 (tenant_id, workitem_id, provider)。
-- V121 已成功执行或索引已是目标形态时两个条件均不命中，本迁移为 no-op。
-- 若第一条 ALTER 成功而第二条失败或未执行，目标唯一键与旧索引均不存在：
-- 重跑本迁移会在无等价唯一键时补建唯一键；已存在等价自定义唯一键时保持 no-op。
-- 注意：两条语句之间表上没有本地唯一键，请紧邻执行。
SELECT
  MAX(CASE WHEN index_name = 'uk_local_workitem' AND non_unique = 0 THEN indexed_columns END),
  MAX(CASE WHEN index_name = 'idx_external_link_tenant_workitem' AND non_unique = 1 THEN indexed_columns END)
INTO @local_unique_columns, @v084_lookup_columns
FROM (
  SELECT index_name, non_unique,
         GROUP_CONCAT(COALESCE(column_name, '<expression>') ORDER BY seq_in_index) AS indexed_columns
  FROM information_schema.statistics
  WHERE table_schema = DATABASE() AND table_name = 'external_workitem_link'
    AND index_name IN ('uk_local_workitem', 'idx_external_link_tenant_workitem')
    AND index_type = 'BTREE' AND is_visible = 'YES'
  GROUP BY index_name, non_unique
  HAVING COUNT(sub_part) = 0 AND COUNT(*) = SUM(collation = 'A')
) AS local_indexes;

SET @external_link_table_exists = (
  SELECT COUNT(*)
  FROM information_schema.tables
  WHERE table_schema = DATABASE() AND table_name = 'external_workitem_link'
);

SET @external_link_equivalent_unique = (
  SELECT COUNT(*)
  FROM (
    SELECT index_name,
           GROUP_CONCAT(column_name ORDER BY column_name) AS indexed_columns
    FROM information_schema.statistics
    WHERE table_schema = DATABASE() AND table_name = 'external_workitem_link'
      AND non_unique = 0 AND index_type = 'BTREE' AND is_visible = 'YES'
    GROUP BY index_name
    HAVING COUNT(sub_part) = 0 AND COUNT(*) = SUM(collation = 'A')
  ) AS unique_indexes
  WHERE indexed_columns = 'provider,tenant_id,workitem_id'
);

SET @external_link_consolidation_drop = CASE
  WHEN @v084_lookup_columns = 'tenant_id,workitem_id' AND @local_unique_columns = 'tenant_id,provider,workitem_id'
    THEN 'ALTER TABLE external_workitem_link DROP INDEX uk_local_workitem, DROP INDEX idx_external_link_tenant_workitem, ALGORITHM=INPLACE, LOCK=NONE'
  WHEN @v084_lookup_columns = 'tenant_id,workitem_id' AND @local_unique_columns = 'tenant_id,workitem_id,provider'
    THEN 'ALTER TABLE external_workitem_link DROP INDEX idx_external_link_tenant_workitem, ALGORITHM=INPLACE, LOCK=NONE'
  ELSE 'SELECT 1'
END;
PREPARE external_link_consolidation_drop_stmt FROM @external_link_consolidation_drop;
EXECUTE external_link_consolidation_drop_stmt;
DEALLOCATE PREPARE external_link_consolidation_drop_stmt;

SET @external_link_consolidation_add = CASE
  WHEN @v084_lookup_columns = 'tenant_id,workitem_id' AND @local_unique_columns = 'tenant_id,provider,workitem_id'
    THEN 'ALTER TABLE external_workitem_link ADD UNIQUE INDEX uk_local_workitem (tenant_id, workitem_id, provider), ALGORITHM=INPLACE, LOCK=NONE'
  WHEN @external_link_table_exists > 0 AND @local_unique_columns IS NULL AND @v084_lookup_columns IS NULL
       AND @external_link_equivalent_unique = 0
    THEN 'ALTER TABLE external_workitem_link ADD UNIQUE INDEX uk_local_workitem (tenant_id, workitem_id, provider), ALGORITHM=INPLACE, LOCK=NONE'
  ELSE 'SELECT 1'
END;
PREPARE external_link_consolidation_add_stmt FROM @external_link_consolidation_add;
EXECUTE external_link_consolidation_add_stmt;
DEALLOCATE PREPARE external_link_consolidation_add_stmt;
