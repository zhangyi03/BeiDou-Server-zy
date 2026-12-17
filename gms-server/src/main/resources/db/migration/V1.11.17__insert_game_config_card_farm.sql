-- 打卡频道：指定频道怪物卡（238xxxx）掉落概率按倍数加成，频道号 0 表示关闭
INSERT INTO `game_config`(`config_type`, `config_sub_type`, `config_clazz`, `config_code`, `config_value`, `config_desc`, `update_time`)
SELECT 'server', 'Game Mechanics', 'java.lang.Integer', 'card_farm_channel', '1', 'card_farm_channel', CURRENT_TIMESTAMP
WHERE NOT EXISTS (
    SELECT 1 FROM `game_config`
    WHERE `config_type` = 'server' AND `config_code` = 'card_farm_channel'
);

-- 打卡频道怪物卡爆率倍数
INSERT INTO `game_config`(`config_type`, `config_sub_type`, `config_clazz`, `config_code`, `config_value`, `config_desc`, `update_time`)
SELECT 'server', 'Game Mechanics', 'java.lang.Float', 'card_farm_drop_rate', '2.0', 'card_farm_drop_rate', CURRENT_TIMESTAMP
WHERE NOT EXISTS (
    SELECT 1 FROM `game_config`
    WHERE `config_type` = 'server' AND `config_code` = 'card_farm_drop_rate'
);

INSERT INTO `lang_resources`(`lang_type`, `lang_base`, `lang_code`, `lang_value`, `lang_extend`)
SELECT 'zh-CN', 'game_config', 'card_farm_channel', '打卡频道号（1为默认频道1；0为关闭该功能）', NULL
WHERE NOT EXISTS (
    SELECT 1 FROM `lang_resources` WHERE `lang_type` = 'zh-CN' AND `lang_base` = 'game_config' AND `lang_code` = 'card_farm_channel'
);

INSERT INTO `lang_resources`(`lang_type`, `lang_base`, `lang_code`, `lang_value`, `lang_extend`)
SELECT 'en-US', 'game_config', 'card_farm_channel', 'Card farming channel number (1 = channel 1; 0 disables this feature)', NULL
WHERE NOT EXISTS (
    SELECT 1 FROM `lang_resources` WHERE `lang_type` = 'en-US' AND `lang_base` = 'game_config' AND `lang_code` = 'card_farm_channel'
);

INSERT INTO `lang_resources`(`lang_type`, `lang_base`, `lang_code`, `lang_value`, `lang_extend`)
SELECT 'zh-CN', 'game_config', 'card_farm_drop_rate', '打卡频道怪物卡爆率倍数（默认2.0，即其他频道的双倍）', NULL
WHERE NOT EXISTS (
    SELECT 1 FROM `lang_resources` WHERE `lang_type` = 'zh-CN' AND `lang_base` = 'game_config' AND `lang_code` = 'card_farm_drop_rate'
);

INSERT INTO `lang_resources`(`lang_type`, `lang_base`, `lang_code`, `lang_value`, `lang_extend`)
SELECT 'en-US', 'game_config', 'card_farm_drop_rate', 'Monster card drop rate multiplier on the card farming channel (default 2.0, double the other channels)', NULL
WHERE NOT EXISTS (
    SELECT 1 FROM `lang_resources` WHERE `lang_type` = 'en-US' AND `lang_base` = 'game_config' AND `lang_code` = 'card_farm_drop_rate'
);
