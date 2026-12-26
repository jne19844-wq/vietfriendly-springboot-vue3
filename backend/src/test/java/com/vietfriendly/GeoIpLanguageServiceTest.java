package com.vietfriendly;

import com.vietfriendly.service.GeoIpLanguageService;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;

import static org.assertj.core.api.Assertions.assertThat;

class GeoIpLanguageServiceTest {

    private final GeoIpLanguageService service = new GeoIpLanguageService();

    @Test
    void mapsCountryCodesToExpectedLanguages() {
        assertThat(service.mapCountryToLang("CN")).isEqualTo("zh");
        assertThat(service.mapCountryToLang("TW")).isEqualTo("zh");
        assertThat(service.mapCountryToLang("SG")).isEqualTo("zh");
        assertThat(service.mapCountryToLang("VN")).isEqualTo("vi");
        assertThat(service.mapCountryToLang("KR")).isEqualTo("ko");
        assertThat(service.mapCountryToLang("US")).isEqualTo("en");
        assertThat(service.mapCountryToLang("GB")).isEqualTo("en");
        assertThat(service.mapCountryToLang("AU")).isEqualTo("en");
    }

    @Test
    void respectsEdgeCdnCountryHeadersImmediately() {
        MockHttpServletRequest vnReq = new MockHttpServletRequest();
        vnReq.addHeader("CF-IPCountry", "VN");
        var vn = service.detect(vnReq, null);
        assertThat(vn.lang()).isEqualTo("vi");
        assertThat(vn.countryCode()).isEqualTo("VN");
        assertThat(vn.source()).isEqualTo("cdn_header");

        MockHttpServletRequest krReq = new MockHttpServletRequest();
        krReq.addHeader("CloudFront-Viewer-Country", "KR");
        var kr = service.detect(krReq, null);
        assertThat(kr.lang()).isEqualTo("ko");
        assertThat(kr.countryCode()).isEqualTo("KR");
    }

    @Test
    void fallsBackCleanlyToAcceptLanguage() {
        assertThat(service.mapAcceptLanguage("vi-VN,vi;q=0.9,en;q=0.8")).isEqualTo("vi");
        assertThat(service.mapAcceptLanguage("ko-KR,ko;q=0.9")).isEqualTo("ko");
        assertThat(service.mapAcceptLanguage("en-US,en;q=0.9")).isEqualTo("en");
        assertThat(service.mapAcceptLanguage("zh-CN,zh;q=0.9")).isEqualTo("zh");
    }
}
