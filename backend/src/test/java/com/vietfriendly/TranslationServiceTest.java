package com.vietfriendly;

import com.sun.net.httpserver.HttpServer;
import com.vietfriendly.service.RedisCooldownAndPresenceService;
import com.vietfriendly.service.TranslationService;
import org.junit.jupiter.api.Test;

import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

class TranslationServiceTest {

    private final TranslationService service = new TranslationService(
            "https://example.invalid/v1", "", "gemini-2.5-flash");

    @Test
    void adaptsColloquialStyleByHometownCountry() {
        String sample = "Chào Alex! Mình thích quán cà phê trứng ở đường Nguyễn Huệ lắm, cuối tuần rảnh đi cùng mình nhé!";

        var china = service.translate(sample, "zh", "中国");
        assertThat(china.dialectLabel()).contains("中国");
        assertThat(china.translatedText()).contains("鸡蛋咖啡");

        var singapore = service.translate(sample, "zh", "新加坡");
        assertThat(singapore.dialectLabel()).contains("新马华语口语");
        assertThat(singapore.translatedText()).contains("咧");

        var uk = service.translate(sample, "en", "英国");
        assertThat(uk.dialectLabel()).contains("英式口语");
        assertThat(uk.translatedText()).contains("absolutely love");

        var au = service.translate(sample, "en", "澳大利亚");
        assertThat(au.dialectLabel()).contains("澳式口语");
        assertThat(au.translatedText()).contains("Heya");
    }

    @Test
    void adaptsColloquialVietnameseAndKoreanByCountryAndStripsChineseParticles() {
        String sample = "你好，周末有空吗，一起喝咖啡";

        var vietnam = service.translate(sample, "vi", "越南");
        assertThat(vietnam.dialectLabel()).contains("越南");
        assertThat(vietnam.translatedText()).contains("cà phê");

        var greeting = service.translate("你好啊", "vi", "Ho Chi Minh City");
        assertThat(greeting.translatedText()).isEqualTo("Chào bạn nha!");
        assertThat(greeting.translatedText()).doesNotContain("啊");

        var korea = service.translate(sample, "ko", "韩国");
        assertThat(korea.dialectLabel()).contains("韩国");
        assertThat(korea.translatedText()).contains("커피");
    }

    @Test
    void freeOnlineTranslationUsesGoogleFirstCachesInRedisAndFallsBackToMyMemory() throws Exception {
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/google-ok", ex -> {
            byte[] body = "[[[\"Xin chào! \",\"你好啊！\"],[\"Hôm nay bạn khỏe không?\",\"你今天好吗？\"]],null,\"zh-CN\"]"
                    .getBytes(StandardCharsets.UTF_8);
            ex.getResponseHeaders().set("Content-Type", "application/json; charset=utf-8");
            ex.sendResponseHeaders(200, body.length);
            ex.getResponseBody().write(body);
            ex.close();
        });
        server.createContext("/google-fail", ex -> {
            ex.sendResponseHeaders(503, -1);
            ex.close();
        });
        server.createContext("/mymemory-ok", ex -> {
            byte[] body = "{\"responseData\":{\"translatedText\":\"Chào bạn nha!\"},\"quotaFinished\":false,\"responseStatus\":200}"
                    .getBytes(StandardCharsets.UTF_8);
            ex.getResponseHeaders().set("Content-Type", "application/json; charset=utf-8");
            ex.sendResponseHeaders(200, body.length);
            ex.getResponseBody().write(body);
            ex.close();
        });
        server.start();
        try {
            String base = "http://127.0.0.1:" + server.getAddress().getPort();
            var redis = mock(RedisCooldownAndPresenceService.class);

            var googleSvc = new TranslationService("", "", "gemini-2.5-flash", true,
                    base + "/google-ok", base + "/mymemory-ok", redis);
            var r1 = googleSvc.translate("你好啊！你今天好吗？", "vi", "Ho Chi Minh City");
            assertThat(r1.provider()).isEqualTo("google_free");
            assertThat(r1.translatedText()).isEqualTo("Xin chào! Hôm nay bạn khỏe hông?");
            verify(redis, times(1)).cacheTranslation(any(), eq("Xin chào! Hôm nay bạn khỏe hông?"));

            var failoverSvc = new TranslationService("", "", "gemini-2.5-flash", true,
                    base + "/google-fail", base + "/mymemory-ok", redis);
            var r2 = failoverSvc.translate("你好啊", "vi", "Ho Chi Minh City");
            assertThat(r2.provider()).isEqualTo("mymemory_free");
            assertThat(r2.translatedText()).isEqualTo("Chào bạn nha!");
        } finally {
            server.stop(0);
        }
    }
}
