package com.deepblue.yd_jz.service;

import com.deepblue.yd_jz.config.AccountContext;
import com.deepblue.yd_jz.exception.BusinessException;
import com.deepblue.yd_jz.service.ProfileService.Profile;
import org.junit.jupiter.api.Test;
import com.deepblue.yd_jz.entity.Auth;
import org.springframework.jdbc.core.JdbcTemplate;
import java.util.List;
import static org.mockito.Mockito.*;
import static org.junit.jupiter.api.Assertions.*;

class ProfileServiceTest {
    @Test void trimProfileAndAllowRemovingPhoto() {
        assertEquals(new Profile("Ada","","Bio","Save"),
                ProfileService.validate(new Profile(" Ada ",""," Bio ","Save ")));
    }

    @Test void rejectExternalAvatarAndInvalidText() {
        assertThrows(BusinessException.class, () -> ProfileService.validate(new Profile("Ada","https://example.org/photo","","")));
        assertThrows(BusinessException.class, () -> ProfileService.validate(new Profile(" ","","","")));
        assertThrows(BusinessException.class, () -> ProfileService.validate(new Profile("A".repeat(25),"","","")));
        assertThrows(BusinessException.class, () -> ProfileService.validate(new Profile("A","","","a".repeat(81))));
    }

    @Test void refuseMissingAccountBeforeAccessingLedger() {
        AccountContext.clear();
        assertThrows(BusinessException.class, () -> new ProfileService(null).current("a".repeat(64)));
    }

    @Test void firstLoadCanAdoptOnlyTheProvenLegacyMember() throws Exception {
        var auth = new Auth();
        auth.setUsername("alice");
        auth.setCatalog("ea_alice");
        AccountContext.set(auth);
        try {
            var jdbc = mock(JdbcTemplate.class);
            var service = new ProfileService(jdbc);
            String token = "a".repeat(64);
            String digest = java.util.HexFormat.of().formatHex(java.security.MessageDigest.getInstance("SHA-256")
                    .digest(token.getBytes(java.nio.charset.StandardCharsets.UTF_8)));
            when(jdbc.queryForList("SELECT nickname FROM decision_member WHERE id=?", String.class, digest))
                    .thenReturn(List.of("Luna"));
            when(jdbc.queryForObject("SELECT COUNT(*) FROM account_profile WHERE account_key=?", Integer.class,"ea_alice"))
                    .thenReturn(0,1);
            service.current(token);
            service.current("b".repeat(64));
            verify(jdbc).update(startsWith("INSERT INTO account_profile"),eq("ea_alice"),eq(digest),eq("Luna"));
            verify(jdbc,times(1)).queryForList(anyString(), eq(String.class), anyString());
        } finally { AccountContext.clear(); }
    }
}
