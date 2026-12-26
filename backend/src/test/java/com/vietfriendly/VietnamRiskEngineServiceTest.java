package com.vietfriendly;

import com.vietfriendly.entity.User;
import com.vietfriendly.exception.BusinessException;
import com.vietfriendly.repository.SystemConfigRepository;
import com.vietfriendly.service.RedisCooldownAndPresenceService;
import com.vietfriendly.service.SystemRuleService;
import com.vietfriendly.service.VietnamRiskEngineService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;
import org.springframework.data.redis.core.StringRedisTemplate;

import java.time.LocalDateTime;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;

class VietnamRiskEngineServiceTest {

    private VietnamRiskEngineService riskEngine;

    @BeforeEach
    void setUp() {
        SystemConfigRepository configRepo = Mockito.mock(SystemConfigRepository.class);
        Mockito.when(configRepo.findById(Mockito.anyString())).thenReturn(Optional.empty());
        SystemRuleService ruleService = new SystemRuleService(configRepo, 600, 5, 3, 50);

        StringRedisTemplate redisTemplate = Mockito.mock(StringRedisTemplate.class);
        RedisCooldownAndPresenceService redisService = new RedisCooldownAndPresenceService(redisTemplate);

        riskEngine = new VietnamRiskEngineService(ruleService, redisService);
    }

    @Test
    void shouldInterceptZaloAndVietnamPhoneOnFreeAccountUnderSafeRounds() {
        User freeUser = new User();
        freeUser.setId(10L);
        freeUser.setTier("FREE");

        BusinessException ex1 = assertThrows(BusinessException.class,
                () -> riskEngine.inspectOutgoingMessage(freeUser, "Add my Zalo 0901234567 nha!", 1));
        assertEquals("CONTACT_INTERCEPTED", ex1.getCode());

        BusinessException ex2 = assertThrows(BusinessException.class,
                () -> riskEngine.inspectOutgoingMessage(freeUser, "không chín không một hai ba bốn năm sáu bảy", 2));
        assertEquals("CONTACT_INTERCEPTED", ex2.getCode());
    }

    @Test
    void shouldAllowContactSharingForActiveVipAndStillFlagDepositScams() {
        User vipUser = new User();
        vipUser.setId(20L);
        vipUser.setTier("VIP");
        vipUser.setVipExpiresAt(LocalDateTime.now().plusDays(30));

        assertNull(riskEngine.inspectOutgoingMessage(vipUser, "Here is my Zalo +84908889999", 0));

        String scamFlag = riskEngine.inspectOutgoingMessage(vipUser,
                "Chuyển khoản tiền cọc 500k giữ bàn trước giúp em nhé!", 2);
        assertEquals("SCAM_COC_DEPOSIT", scamFlag);
    }
}
