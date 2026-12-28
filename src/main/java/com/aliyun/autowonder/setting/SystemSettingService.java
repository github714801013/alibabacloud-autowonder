package com.aliyun.autowonder.setting;

import com.aliyun.autowonder.im.PlatformImChannelConfigService;

import com.aliyun.autowonder.common.error.BizException;
import com.aliyun.autowonder.common.error.ErrorCode;
import com.aliyun.autowonder.security.crypto.SecretCrypto;
import com.aliyun.autowonder.json.JSON;
import com.aliyun.autowonder.setting.dto.SettingVO;
import com.aliyun.autowonder.setting.dto.UpdateSettingsRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;

@Service
public class SystemSettingService {

    static final String INSIGHTS_WORK_HOURS_GROUP = "INSIGHTS_WORK_HOURS";
    private static final Set<String> VALID_GROUPS = Set.of("AI", "STORAGE", "NOTIFY", "DEFAULTS", "SYSTEM",
            INSIGHTS_WORK_HOURS_GROUP);

    private final SystemSettingDao settingDao;
    private final SecretCrypto secretCrypto;
    private final PlatformImChannelConfigService imConfigs;

    public SystemSettingService(SystemSettingDao settingDao, SecretCrypto secretCrypto,
            PlatformImChannelConfigService imConfigs) {
        this.settingDao = settingDao;
        this.secretCrypto = secretCrypto;
        this.imConfigs = imConfigs;
    }

    public List<SettingVO> listByGroup(String group, long tenantId) {
        validateGroup(group);
        List<SettingVO> result = new ArrayList<>();
        for (SystemSettingDO s : settingDao.listByGroup(tenantId, group)) {
            if (!"NOTIFY".equals(group) || allowedNotifyKey(s.getSettingKey())) result.add(toVO(group, s));
        }
        return result;
    }

    @Transactional
    public void updateGroup(String group, UpdateSettingsRequest req, long tenantId, long userId) {
        validateGroup(group);
        if (req.getItems() == null || req.getItems().isEmpty()) {
            return;
        }
        for (UpdateSettingsRequest.SettingItem item : req.getItems()) {
            if ("NOTIFY".equals(group) && !allowedNotifyKey(item.getKey())) {
                throw BizException.keyed(ErrorCode.PARAM_INVALID, "setting.selected_im_channel_required", new Object[0], "项目通知必须使用平台选择的 IM 渠道");
            }
        }
        for (UpdateSettingsRequest.SettingItem item : req.getItems()) {
            SystemSettingDO existing = settingDao.findByUk(tenantId, group, item.getKey());
            if (existing == null) {
                SystemSettingDO s = new SystemSettingDO();
                s.setTenantId(tenantId);
                s.setSettingGroup(group);
                s.setSettingKey(item.getKey());
                if (item.isSecret()) {
                    s.setIsSecret(1);
                    s.setCredentialRef(secretCrypto.encrypt(item.getValueJson()));
                    s.setValueJson(null);
                } else {
                    s.setIsSecret(0);
                    s.setValueJson(encodeSettingValue(group, item.getValueJson()));
                }
                s.setCreatorId(userId);
                s.setModifierId(userId);
                settingDao.insert(s);
            } else {
                String valueJson;
                String credentialRef;
                int isSecret;
                if (item.isSecret()) {
                    isSecret = 1;
                    credentialRef = secretCrypto.encrypt(item.getValueJson());
                    valueJson = null;
                } else {
                    isSecret = 0;
                    valueJson = encodeSettingValue(group, item.getValueJson());
                    credentialRef = null;
                }
                settingDao.update(existing.getId(), tenantId, valueJson, isSecret, credentialRef, userId);
            }
        }
    }

    public String getDecryptedValue(String group, String key, long tenantId) {
        validateGroup(group);
        SystemSettingDO s = settingDao.findByUk(tenantId, group, key);
        if (s == null) {
            return null;
        }
        if (s.getIsSecret() == 1) {
            return secretCrypto.decrypt(s.getCredentialRef());
        }
        return decodeSettingValue(group, s.getValueJson());
    }

    private boolean allowedNotifyKey(String key) {
        String selected = imConfigs.selectedProvider().toLowerCase(java.util.Locale.ROOT);
        return key != null && (!(key.startsWith("dingtalk_") || key.startsWith("feishu_")
                || key.startsWith("wecom_")) || key.startsWith(selected + "_"));
    }

    private void validateGroup(String group) {
        if (!VALID_GROUPS.contains(group)) {
            throw new BizException(ErrorCode.SETTING_GROUP_INVALID);
        }
    }

    private SettingVO toVO(String group, SystemSettingDO s) {
        SettingVO vo = new SettingVO();
        vo.setId(s.getId());
        vo.setGroup(s.getSettingGroup());
        vo.setKey(s.getSettingKey());
        vo.setSecret(s.getIsSecret() == 1);
        if (s.getIsSecret() == 1) {
            vo.setValueJson(secretCrypto.mask(s.getCredentialRef()));
        } else {
            vo.setValueJson(decodeSettingValue(group, s.getValueJson()));
        }
        return vo;
    }

    /**
     * system_setting.value_json 是 MySQL JSON 列：INSIGHTS_WORK_HOURS 的 HH:mm 原始字符串需编码为
     * JSON 字符串写入，对外读取时再还原为原始 HH:mm，保持设置接口与 MCP 的既有契约。
     */
    static String encodeSettingValue(String group, String value) {
        if (!INSIGHTS_WORK_HOURS_GROUP.equals(group) || value == null) {
            return value;
        }
        return JSON.toJSONString(decodeWorkHoursValue(value));
    }

    static String decodeSettingValue(String group, String value) {
        if (!INSIGHTS_WORK_HOURS_GROUP.equals(group) || value == null) {
            return value;
        }
        return decodeWorkHoursValue(value);
    }

    private static String decodeWorkHoursValue(String value) {
        String trimmed = value.trim();
        if (trimmed.length() >= 2 && trimmed.startsWith("\"") && trimmed.endsWith("\"")) {
            try {
                return (String) JSON.parse(trimmed);
            } catch (RuntimeException ignored) {
                return value;
            }
        }
        return value;
    }
}
