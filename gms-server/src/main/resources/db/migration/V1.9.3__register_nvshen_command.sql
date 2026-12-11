-- 天空女神之塔组队任务（OrbisPQ）机器人命令 @nvshen
-- 由副本内队长执行，驱动 OrbisPqTask 按当前地图派发对应关卡任务

INSERT INTO command_info (syntax, level, enabled, clazz, default_level)
SELECT 'nvshen', 0, 1, 'NvshenCommand', 0
WHERE NOT EXISTS (SELECT 1 FROM command_info WHERE syntax = 'nvshen');
