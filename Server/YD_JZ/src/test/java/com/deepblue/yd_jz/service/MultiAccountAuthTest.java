package com.deepblue.yd_jz.service;

import com.deepblue.yd_jz.config.AccountContext;
import com.deepblue.yd_jz.entity.Auth;
import com.deepblue.yd_jz.utils.AuthUtils;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.test.util.ReflectionTestUtils;
import java.nio.file.*;
import java.util.concurrent.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class MultiAccountAuthTest {
    @TempDir Path folder;
    AuthUtils files;
    AuthService service;
    AccountDatabaseService databases;
    static final String PASSWORD = "0123456789abcdef0123456789abcdef";
    @BeforeEach void setup() {
        files = new AuthUtils();
        ReflectionTestUtils.setField(files, "authFolder", folder.toString());
        var config = mock(AuthConfigService.class);
        when(config.getTokenExpiredMinutes()).thenReturn(30);
        ReflectionTestUtils.setField(files, "authConfigService", config);
        databases = mock(AccountDatabaseService.class);
        when(databases.create()).thenReturn("ea_aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa", "ea_bbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbb");
        service = new AuthService();
        ReflectionTestUtils.setField(service, "authUtils", files);
        ReflectionTestUtils.setField(service, "authConfigService", config);
        ReflectionTestUtils.setField(service, "databases", databases);
    }
    @AfterEach void clear() { AccountContext.clear(); }
    @Test void separateUsersAndPasswordHashesSurviveRegistryReload() {
        var a=service.register("alice",PASSWORD); var b=service.register("bobby",PASSWORD);
        assertNotEquals(a.getToken(),b.getToken());
        assertNotEquals(a.getUserId(),b.getUserId());
        assertNull(files.getAuth("alice").getPasswordMD5());
        assertNotEquals(PASSWORD,files.getAuth("alice").getPasswordHash());
        assertNotNull(service.login("alice",PASSWORD));
        assertNotNull(service.login("bobby",PASSWORD));
        assertNull(service.login("alice","wrong"));
        assertNull(service.login("unknown",PASSWORD));
        assertNull(service.register("alice",PASSWORD));
        verify(databases,times(2)).create();
        assertNull(AccountContext.get());
    }
    @Test void existingAccountKeepsOriginalLedgerAndCanLogin() {
        var legacy = new Auth(); legacy.setUsername("original"); legacy.setPasswordMD5(PASSWORD);legacy.refreshToken(30);files.saveAuth(legacy);
        var result=service.login("original",PASSWORD);
        assertNotNull(result); assertNull(files.getAuth("original").getCatalog());
        assertNotNull(files.getAuth("original").getPasswordHash());
        assertNotNull(service.register("alice",PASSWORD));
        assertEquals(2,files.allAccounts().size());
    }
    @Test void concurrentDuplicateRegistrationCreatesOnlyOneLedger() throws Exception {
        var executor=Executors.newFixedThreadPool(2);
        try {
            var one=executor.submit(()->service.register("alice",PASSWORD));
            var two=executor.submit(()->service.register("alice",PASSWORD));
            assertEquals(1,(one.get()!=null?1:0)+(two.get()!=null?1:0));
            verify(databases,times(1)).create();
        } finally {executor.shutdownNow();}
    }
    @Test void storageFailureCannotReportRegistrationSuccess() throws Exception {
        Files.writeString(folder.resolve("users"),"not a directory");
        assertThrows(IllegalStateException.class,()->service.register("alice",PASSWORD));
    }
    @Test void invalidInputDoesNotCreateAnyDatabase() {
        assertThrows(IllegalArgumentException.class,()->service.register("x",PASSWORD));
        assertThrows(IllegalArgumentException.class,()->service.register("alice",null));
        verifyNoInteractions(databases);
    }
}
