package com.deepblue.yd_jz.service;

import com.deepblue.yd_jz.entity.Auth;
import com.deepblue.yd_jz.exception.BusinessException;
import com.deepblue.yd_jz.utils.AuthUtils;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.SingleConnectionDataSource;
import java.nio.file.*;
import java.sql.DriverManager;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class FinanceReadingServiceTest {
    FinanceReadingService.NoteInput note() { return new FinanceReadingService.NoteInput("local-1",0,4,"学习理财","我的理解","yellow"); }
    @Test void acceptsOnlyKnownLessonsAndExternalIds() {
        FinanceReadingService.validateKey("local:budget");
        FinanceReadingService.validateKey("external:12345678-1234-1234-1234-123456789abc");
        assertThrows(BusinessException.class,()->FinanceReadingService.validateKey(null));
        assertThrows(BusinessException.class,()->FinanceReadingService.validateKey("local:unknown"));
        assertThrows(BusinessException.class,()->FinanceReadingService.validateKey("https://evil.test/article"));
    }
    @Test void validatesRangesQuoteAndColors() {
        FinanceReadingService.validateNote(note());
        assertThrows(BusinessException.class,()->FinanceReadingService.validateNote(new FinanceReadingService.NoteInput("local-1",-1,3,"学习理财","","yellow")));
        assertThrows(BusinessException.class,()->FinanceReadingService.validateNote(new FinanceReadingService.NoteInput("local-1",0,3,"学习理财","","yellow")));
        assertThrows(BusinessException.class,()->FinanceReadingService.validateNote(new FinanceReadingService.NoteInput("local-1",0,4,"学习理财","",null)));
        assertThrows(BusinessException.class,()->FinanceReadingService.validateNote(new FinanceReadingService.NoteInput("injected selector",0,4,"学习理财","","yellow")));
    }
    @Test void boundsUserContent() {
        assertThrows(BusinessException.class,()->FinanceReadingService.validateNote(new FinanceReadingService.NoteInput("local-1",0,2001,"字".repeat(2001),"","yellow")));
        assertThrows(BusinessException.class,()->FinanceReadingService.validateNote(new FinanceReadingService.NoteInput("local-1",0,4,"学习理财","字".repeat(2001),"yellow")));
        var service=new FinanceReadingService(mock(JdbcTemplate.class),mock(FinanceNewsService.class),mock(AuthUtils.class));
        assertThrows(BusinessException.class,()->service.comment("local:budget"," "));
        assertThrows(BusinessException.class,()->service.comment("local:budget","字".repeat(1001)));
    }
    private AuthUtils identity(String username) {
        var auth=mock(AuthUtils.class);var account=new Auth();account.setUsername(username);account.setToken(UUID.randomUUID().toString());when(auth.getAuth()).thenReturn(account);return auth;
    }

    // 本机数据库集成验证：同一连接关闭自动提交，所有测试写入最后回滚，不发布或遗留测试评论。
    @Test @EnabledIfSystemProperty(named="finance.reading.integration",matches="true")
    void persistenceOwnershipAndEditingWithRealDatabaseRollback() throws Exception {
        Properties config=new Properties();
        try(var input=Files.newInputStream(Path.of("src/main/resources/application-local.properties"))) {config.load(input);}
        try(var connection=DriverManager.getConnection(config.getProperty("spring.datasource.url"),config.getProperty("spring.datasource.username"),config.getProperty("spring.datasource.password"))) {
            connection.setAutoCommit(false);
            try {
                var jdbc=new JdbcTemplate(new SingleConnectionDataSource(connection,true));
                String username="reading-test-"+UUID.randomUUID();
                var auth=identity(username);
                var news=mock(FinanceNewsService.class);
                var service=new FinanceReadingService(jdbc,news,auth);
                service.favorite("local:budget",true);
                service.favorite("local:budget",true);
                assertEquals(1,service.collection().size());
                assertTrue(service.state("local:budget").favorite());
                var reopened=new FinanceReadingService(jdbc,news,identity(username));
                assertTrue(reopened.state("local:budget").favorite(),"token 变化或重新创建服务后归属仍稳定");
                service.saveNote("local:budget",note(),null);
                var note=reopened.state("local:budget").notes().get(0);
                service.saveNote("local:budget",new FinanceReadingService.NoteInput(note.blockKey(),note.startOffset(),note.endOffset(),note.quote(),"已编辑","green"),note.id());
                assertEquals("已编辑",reopened.state("local:budget").notes().get(0).note());
                var other=new FinanceReadingService(jdbc,news,identity(username+"-other"));
                assertTrue(other.state("local:budget").notes().isEmpty());
                assertThrows(BusinessException.class,()->other.deleteNote("local:budget",note.id()));
                service.comment("local:budget","仅数据库事务内验证的评论");
                var comment=service.state("local:budget").comments().stream().filter(FinanceReadingService.Comment::mine).findFirst().orElseThrow();
                assertFalse(other.state("local:budget").comments().stream().filter(c->c.id().equals(comment.id())).findFirst().orElseThrow().mine());
                assertThrows(BusinessException.class,()->other.deleteComment("local:budget",comment.id()));
                service.deleteComment("local:budget",comment.id());
                assertTrue(service.state("local:budget").comments().stream().noneMatch(c->c.id().equals(comment.id())));
                service.favorite("local:budget",false);
                assertEquals(1,service.collection().size(),"取消收藏后仍保留有笔记的文章");
                service.deleteNote("local:budget",note.id());
                assertTrue(service.collection().isEmpty());
                String externalId=UUID.randomUUID().toString();
                var externalArticle=new FinanceNewsService.Article(externalId,"外部文章测试","","新浪财经","https://finance.sina.com.cn/test.shtml",null);
                when(news.getArticle(externalId)).thenReturn(new FinanceArticleExtractor.Detail(externalArticle,
                        List.of(new FinanceArticleExtractor.Block("paragraph","原文正文",null)),java.time.Instant.now(),false));
                service.saveNote("external:"+externalId,new FinanceReadingService.NoteInput("external-0",0,4,"原文正文","外部笔记","blue"),null);
                assertEquals("原文正文",service.state("external:"+externalId).notes().get(0).quote());
                assertThrows(BusinessException.class,()->service.saveNote("external:"+externalId,new FinanceReadingService.NoteInput("external-0",0,4,"错误正文","","blue"),null));
                assertEquals(1,service.state("external:"+externalId).notes().size());
            } finally {connection.rollback();}
        }
    }
}
