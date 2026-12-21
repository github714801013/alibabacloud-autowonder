package com.aliyun.autowonder.setting;

import com.aliyun.autowonder.common.error.BizException;
import com.aliyun.autowonder.common.error.ErrorCode;
import com.aliyun.autowonder.security.crypto.SecretCrypto;
import com.aliyun.autowonder.setting.dto.SettingVO;
import com.aliyun.autowonder.setting.dto.UpdateSettingsRequest;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class SystemSettingServiceTest {

    private SystemSettingDao settingDao;
    private SecretCrypto secretCrypto;
    private SystemSettingService service;

    @BeforeEach
    void setUp() {
        settingDao = mock(SystemSettingDao.class);
        secretCrypto = mock(SecretCrypto.class);
        when(secretCrypto.encrypt(anyString())).thenAnswer(invocation ->
                "enc:v1:" + invocation.getArgument(0, String.class));
        when(secretCrypto.decrypt(anyString())).thenAnswer(invocation ->
                invocation.getArgument(0, String.class));
        when(secretCrypto.mask(anyString())).thenReturn("re****yz");
        service = new SystemSettingService(settingDao, secretCrypto, mock(com.aliyun.autowonder.im.PlatformImChannelConfigService.class));
    }

    @Test
    void rejectsProjectConfigForUnselectedProviderAndHidesLegacyValues() {
        var configs = mock(com.aliyun.autowonder.im.PlatformImChannelConfigService.class);
        when(configs.selectedProvider()).thenReturn("FEISHU");
        service = new SystemSettingService(settingDao, secretCrypto, configs);
        var item = new UpdateSettingsRequest.SettingItem();
        item.setKey("dingtalk_enabled"); item.setValueJson("true");
        var request = new UpdateSettingsRequest(); request.setItems(List.of(item));
        assertThrows(BizException.class, () -> service.updateGroup("NOTIFY", request, 1L, 2L));
        verify(settingDao, never()).insert(any());
        var old = new SystemSettingDO(); old.setSettingKey("dingtalk_enabled"); old.setIsSecret(0);
        var selected = new SystemSettingDO(); selected.setSettingKey("feishu_enabled"); selected.setIsSecret(0);
        var wecom = new SystemSettingDO(); wecom.setSettingKey("wecom_enabled"); wecom.setIsSecret(0);
        when(settingDao.listByGroup(1L, "NOTIFY")).thenReturn(List.of(old, selected, wecom));
        assertEquals(List.of("feishu_enabled"), service.listByGroup("NOTIFY", 1L).stream().map(SettingVO::getKey).toList());
        item.setKey("wecom_enabled");
        assertThrows(BizException.class, () -> service.updateGroup("NOTIFY", request, 1L, 2L));
        item.setKey("feishu_enabled");
        service.updateGroup("NOTIFY", request, 1L, 2L);
        verify(settingDao).insert(argThat(row -> row.getSettingKey().equals("feishu_enabled")));
    }

    @Test
    void listByGroupReturnsSettings() {
        SystemSettingDO s = new SystemSettingDO();
        s.setId(1L);
        s.setSettingGroup("AI");
        s.setSettingKey("model");
        s.setValueJson("\"claude-sonnet-4-6\"");
        s.setIsSecret(0);
        when(settingDao.listByGroup(1L, "AI")).thenReturn(List.of(s));

        List<SettingVO> result = service.listByGroup("AI", 1L);
        assertEquals(1, result.size());
        assertEquals("model", result.get(0).getKey());
        assertFalse(result.get(0).isSecret());
    }

    @Test
    void listByGroupMasksSecrets() {
        SystemSettingDO s = new SystemSettingDO();
        s.setId(1L);
        s.setSettingGroup("AI");
        s.setSettingKey("api_key");
        s.setIsSecret(1);
        s.setCredentialRef("ref:sk-ant-abc123xyz");
        when(settingDao.listByGroup(1L, "AI")).thenReturn(List.of(s));

        List<SettingVO> result = service.listByGroup("AI", 1L);
        assertEquals(1, result.size());
        assertTrue(result.get(0).isSecret());
        assertTrue(result.get(0).getValueJson().contains("****"));
    }

    @Test
    void invalidGroupThrows() {
        BizException ex = assertThrows(BizException.class, () -> service.listByGroup("INVALID", 1L));
        assertEquals(ErrorCode.SETTING_GROUP_INVALID.getCode(), ex.getCode());
    }

    @Test
    void insightsWorkHoursGroupIsValidForSettingsPage() {
        when(settingDao.listByGroup(1L, "INSIGHTS_WORK_HOURS")).thenReturn(List.of());

        assertDoesNotThrow(() -> service.listByGroup("INSIGHTS_WORK_HOURS", 1L));
    }

    @Test
    void systemGroupIsValidForSettingsPage() {
        when(settingDao.listByGroup(1L, "SYSTEM")).thenReturn(List.of());

        assertDoesNotThrow(() -> service.listByGroup("SYSTEM", 1L));
    }

    @Test
    void updateGroupCreatesNewSetting() {
        when(settingDao.findByUk(1L, "AI", "timeout")).thenReturn(null);

        UpdateSettingsRequest req = new UpdateSettingsRequest();
        UpdateSettingsRequest.SettingItem item = new UpdateSettingsRequest.SettingItem();
        item.setKey("timeout");
        item.setValueJson("\"30\"");
        item.setSecret(false);
        req.setItems(List.of(item));

        service.updateGroup("AI", req, 1L, 2L);
        verify(settingDao).insert(argThat(s ->
                s.getTenantId() == 1L
                        && "AI".equals(s.getSettingGroup())
                        && "timeout".equals(s.getSettingKey())
                        && "\"30\"".equals(s.getValueJson())
                        && s.getIsSecret() == 0
                        && s.getCreatorId() == 2L
                        && s.getModifierId() == 2L));
    }

    @Test
    void updateGroupUpdatesExisting() {
        SystemSettingDO existing = new SystemSettingDO();
        existing.setId(1L);
        existing.setSettingGroup("AI");
        existing.setSettingKey("timeout");
        existing.setIsSecret(0);
        when(settingDao.findByUk(1L, "AI", "timeout")).thenReturn(existing);

        UpdateSettingsRequest req = new UpdateSettingsRequest();
        UpdateSettingsRequest.SettingItem item = new UpdateSettingsRequest.SettingItem();
        item.setKey("timeout");
        item.setValueJson("\"60\"");
        item.setSecret(false);
        req.setItems(List.of(item));

        service.updateGroup("AI", req, 1L, 2L);
        verify(settingDao).update(1L, 1L, "\"60\"", 0, null, 2L);
    }

    @Test
    void updateGroupCreatesSecretSetting() {
        when(settingDao.findByUk(1L, "AI", "api_key")).thenReturn(null);

        UpdateSettingsRequest req = new UpdateSettingsRequest();
        UpdateSettingsRequest.SettingItem item = new UpdateSettingsRequest.SettingItem();
        item.setKey("api_key");
        item.setValueJson("sk-secret-value");
        item.setSecret(true);
        req.setItems(List.of(item));

        service.updateGroup("AI", req, 1L, 2L);
        verify(settingDao).insert(argThat(s ->
                s.getIsSecret() == 1 && s.getCredentialRef() != null && s.getValueJson() == null));
    }

    @Test
    void updateGroupUpdatesSecretExisting() {
        SystemSettingDO existing = new SystemSettingDO();
        existing.setId(5L);
        existing.setSettingGroup("AI");
        existing.setSettingKey("api_key");
        existing.setIsSecret(1);
        existing.setCredentialRef("old-ref");
        when(settingDao.findByUk(1L, "AI", "api_key")).thenReturn(existing);

        UpdateSettingsRequest req = new UpdateSettingsRequest();
        UpdateSettingsRequest.SettingItem item = new UpdateSettingsRequest.SettingItem();
        item.setKey("api_key");
        item.setValueJson("new-secret-value");
        item.setSecret(true);
        req.setItems(List.of(item));

        service.updateGroup("AI", req, 1L, 2L);
        verify(settingDao).update(eq(5L), eq(1L), isNull(), eq(1), notNull(), eq(2L));
    }

    @Test
    void updateGroupNullItemsDoesNothing() {
        UpdateSettingsRequest req = new UpdateSettingsRequest();
        req.setItems(null);
        assertDoesNotThrow(() -> service.updateGroup("AI", req, 1L, 2L));
        verify(settingDao, never()).insert(any());
        verify(settingDao, never()).update(anyLong(), anyLong(), any(), anyInt(), any(), anyLong());
    }

    @Test
    void getDecryptedValueForSecret() {
        SystemSettingDO s = new SystemSettingDO();
        s.setId(1L);
        s.setIsSecret(1);
        s.setCredentialRef("ref:12345");
        when(settingDao.findByUk(1L, "AI", "api_key")).thenReturn(s);

        String val = service.getDecryptedValue("AI", "api_key", 1L);
        assertEquals("ref:12345", val);
    }

    @Test
    void getDecryptedValueForNonSecret() {
        SystemSettingDO s = new SystemSettingDO();
        s.setId(1L);
        s.setIsSecret(0);
        s.setValueJson("\"plain-value\"");
        when(settingDao.findByUk(1L, "AI", "timeout")).thenReturn(s);

        String val = service.getDecryptedValue("AI", "timeout", 1L);
        assertEquals("\"plain-value\"", val);
    }

    @Test
    void getDecryptedValueReturnsNullWhenNotFound() {
        when(settingDao.findByUk(1L, "AI", "missing")).thenReturn(null);
        assertNull(service.getDecryptedValue("AI", "missing", 1L));
    }

    @Test
    void mapperUsesActualSystemSettingColumns() throws Exception {
        String mapper = Files.readString(Path.of("src/main/resources/mapping/SystemSettingDao.xml"));

        assertTrue(mapper.contains("setting_group"));
        assertTrue(mapper.contains("setting_key"));
        assertTrue(mapper.contains("ORDER BY setting_key"));
        assertFalse(mapper.contains("`group`"));
        assertFalse(mapper.contains("`key`"));
        assertFalse(mapper.contains("#{group}"));
        assertFalse(mapper.contains("#{key}"));
    }

    @Test
    void schemaUsesActualSystemSettingColumns() throws Exception {
        String schema = Files.readString(Path.of("docs/autowonder-schema.sql"));
        String block = schema.substring(
                schema.indexOf("CREATE TABLE IF NOT EXISTS `system_setting`"),
                schema.indexOf("-- 外部项目绑定"));

        assertTrue(block.contains("`setting_group`"));
        assertTrue(block.contains("`setting_key`"));
        assertTrue(block.contains("UNIQUE KEY `uk_setting` (`tenant_id`, `setting_group`, `setting_key`)"));
        assertFalse(block.contains("`group`"));
        assertFalse(block.contains("`key`"));
    }


    @org.junit.jupiter.params.ParameterizedTest
    @org.junit.jupiter.params.provider.ValueSource(strings={"FEISHU","DINGTALK"})
    void selectedChannelRestrictionRendersWorkspaceMeaningAndKeepsProviderAndNoWrites(String provider) {
        var configs=mock(com.aliyun.autowonder.im.PlatformImChannelConfigService.class);
        when(configs.selectedProvider()).thenReturn(provider);
        service=new SystemSettingService(settingDao,secretCrypto,configs);
        var item=new UpdateSettingsRequest.SettingItem();item.setKey(provider.equals("FEISHU")?"dingtalk_enabled":"feishu_enabled");item.setValueJson("<b>{0}</b>");
        var req=new UpdateSettingsRequest();req.setItems(List.of(item));
        var error=assertThrows(BizException.class,()->service.updateGroup("NOTIFY",req,1L,2L));
        assertEquals("项目通知必须使用平台选择的 IM 渠道",error.getMessage());assertEquals("10001",error.getCode());assertEquals(BizException.class,error.getClass());assertNull(error.getCause());
        verifyNoInteractions(settingDao);assertEquals("<b>{0}</b>",item.getValueJson());
        try {for(var locale:List.of(java.util.Locale.CHINA,java.util.Locale.US)) {
            org.springframework.context.i18n.LocaleContextHolder.setLocale(locale);
            var response=new com.aliyun.autowonder.common.web.GlobalExceptionHandler().handleBiz(error);
            assertEquals(400,response.getStatusCodeValue());assertEquals(locale.equals(java.util.Locale.US)?"Workspace notifications must use the IM channel selected by the platform":"项目通知必须使用平台选择的 IM 渠道",response.getBody().getMessage());
        }} finally {org.springframework.context.i18n.LocaleContextHolder.resetLocaleContext();}
    }


    @Test
    void workHoursValuesAreStoredAsJsonStringsAndReturnedRaw() {
        when(settingDao.findByUk(1L, "INSIGHTS_WORK_HOURS", "work_start")).thenReturn(null);
        UpdateSettingsRequest.SettingItem startItem = new UpdateSettingsRequest.SettingItem();
        startItem.setKey("work_start");
        startItem.setValueJson("10:00");
        startItem.setSecret(false);
        UpdateSettingsRequest insertReq = new UpdateSettingsRequest();
        insertReq.setItems(List.of(startItem));
        service.updateGroup("INSIGHTS_WORK_HOURS", insertReq, 1L, 2L);
        verify(settingDao).insert(argThat(s ->
                "INSIGHTS_WORK_HOURS".equals(s.getSettingGroup())
                        && "work_start".equals(s.getSettingKey())
                        && "\"10:00\"".equals(s.getValueJson())
                        && s.getIsSecret() == 0));

        SystemSettingDO existing = new SystemSettingDO();
        existing.setId(5L);
        existing.setSettingGroup("INSIGHTS_WORK_HOURS");
        existing.setSettingKey("work_end");
        existing.setIsSecret(0);
        when(settingDao.findByUk(1L, "INSIGHTS_WORK_HOURS", "work_end")).thenReturn(existing);
        UpdateSettingsRequest.SettingItem endItem = new UpdateSettingsRequest.SettingItem();
        endItem.setKey("work_end");
        endItem.setValueJson("16:00");
        endItem.setSecret(false);
        UpdateSettingsRequest updateReq = new UpdateSettingsRequest();
        updateReq.setItems(List.of(endItem));
        service.updateGroup("INSIGHTS_WORK_HOURS", updateReq, 1L, 2L);
        verify(settingDao).update(5L, 1L, "\"16:00\"", 0, null, 2L);

        assertEquals("\"10:00\"", SystemSettingService.encodeSettingValue("INSIGHTS_WORK_HOURS", "10:00"));
        assertEquals("\"10:00\"", SystemSettingService.encodeSettingValue("INSIGHTS_WORK_HOURS", "\"10:00\""));
        assertNull(SystemSettingService.encodeSettingValue("INSIGHTS_WORK_HOURS", null));
        assertEquals("10:00", SystemSettingService.decodeSettingValue("INSIGHTS_WORK_HOURS", "\"10:00\""));
        assertEquals("10:00", SystemSettingService.decodeSettingValue("INSIGHTS_WORK_HOURS", "10:00"));
        assertNull(SystemSettingService.decodeSettingValue("INSIGHTS_WORK_HOURS", null));
        assertEquals("\"\\x\"", SystemSettingService.decodeSettingValue("INSIGHTS_WORK_HOURS", "\"\\x\""));
        assertEquals("\"", SystemSettingService.decodeSettingValue("INSIGHTS_WORK_HOURS", "\""));
        assertEquals("\"10:00", SystemSettingService.decodeSettingValue("INSIGHTS_WORK_HOURS", "\"10:00"));
        assertEquals("raw", SystemSettingService.encodeSettingValue("AI", "raw"));
        assertEquals("\"raw\"", SystemSettingService.decodeSettingValue("AI", "\"raw\""));
    }

    @Test
    void workHoursReadsDecodeJsonStringsAndKeepOtherGroupsUnchanged() {
        SystemSettingDO start = new SystemSettingDO();
        start.setId(1L);
        start.setSettingGroup("INSIGHTS_WORK_HOURS");
        start.setSettingKey("work_start");
        start.setIsSecret(0);
        start.setValueJson("\"10:00\"");
        SystemSettingDO end = new SystemSettingDO();
        end.setId(2L);
        end.setSettingGroup("INSIGHTS_WORK_HOURS");
        end.setSettingKey("work_end");
        end.setIsSecret(0);
        end.setValueJson("\"16:00\"");
        when(settingDao.listByGroup(1L, "INSIGHTS_WORK_HOURS")).thenReturn(List.of(start, end));

        List<SettingVO> rows = service.listByGroup("INSIGHTS_WORK_HOURS", 1L);
        assertEquals("10:00", rows.get(0).getValueJson());
        assertEquals("16:00", rows.get(1).getValueJson());

        when(settingDao.findByUk(1L, "INSIGHTS_WORK_HOURS", "work_start")).thenReturn(start);
        assertEquals("10:00", service.getDecryptedValue("INSIGHTS_WORK_HOURS", "work_start", 1L));
        start.setValueJson("09:30");
        assertEquals("09:30", service.getDecryptedValue("INSIGHTS_WORK_HOURS", "work_start", 1L));

        SystemSettingDO ai = new SystemSettingDO();
        ai.setId(3L);
        ai.setSettingGroup("AI");
        ai.setSettingKey("default_model");
        ai.setIsSecret(0);
        ai.setValueJson("\"claude-sonnet-4-6\"");
        when(settingDao.listByGroup(1L, "AI")).thenReturn(List.of(ai));
        assertEquals("\"claude-sonnet-4-6\"", service.listByGroup("AI", 1L).get(0).getValueJson());
    }
}
