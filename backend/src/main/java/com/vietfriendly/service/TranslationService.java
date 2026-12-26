package com.vietfriendly.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.vietfriendly.dto.ChatDtos;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.MediaType;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestClient;
import org.springframework.web.util.UriComponentsBuilder;

import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Duration;
import java.util.HexFormat;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Pattern;

@Service
public class TranslationService {

    public record DialectProfile(String code, String label, String llmPromptHint) {}

    private static final Map<String, Map<String, String>> COLLOQUIAL_CACHE = Map.of(
        "Chào Alex! Mình thích quán cà phê trứng ở đường Nguyễn Huệ lắm, cuối tuần rảnh đi cùng mình nhé!", Map.of(
            "zh", "嗨 Alex！我超喜欢阮惠步行街那家鸡蛋咖啡店，周末有空的话一起去呀！",
            "en", "Hi Alex! I really love the egg coffee spot on Nguyen Hue walking street—let's go together this weekend if you're free!",
            "ko", "안녕 Alex! 응우옌후에 거리에 있는 에그커피 카페 정말 좋아해요. 주말에 시간 되면 같이 가요!",
            "vi", "Chào Alex! Mình thích quán cà phê trứng ở đường Nguyễn Huệ lắm, cuối tuần rảnh đi cùng mình nhé!"
        ),
        "Anh ơi tối nay qua VIP club Bùi Viện với em nha, chuyển khoản tiền cọc 500k giữ bàn trước giúp em nhé!", Map.of(
            "zh", "哥哥今晚来范五老街（Bùi Viện）VIP 酒吧陪我嘛，先帮我转账 50 万越南盾定金留卡座哦！【高危：疑似定金/酒托诱导】",
            "en", "Hey handsome, come to the VIP club on Bui Vien with me tonight—please transfer a 500k VND deposit first to hold our table! [Alert: Deposit/Booking Trap]",
            "ko", "오빠 오늘 밤 부이비엔 VIP 클럽 같이 가요, 테이블 예약하게 보증금 50만 동 먼저 이체해 주세요! [경고: 선입금/부킹바 사기 의심]",
            "vi", "Anh ơi tối nay qua VIP club Bùi Viện với em nha, chuyển khoản tiền cọc 500k giữ bàn trước giúp em nhé!"
        ),
        "Hi Linh! Your profile caught my eye. What is your favorite specialty coffee spot in District 1?", Map.of(
            "zh", "嗨 Linh！看到你的主页很心动，你在胡志明第一郡最喜欢哪家精品咖啡馆？",
            "en", "Hi Linh! Your profile caught my eye. What is your favorite specialty coffee spot in District 1?",
            "ko", "안녕하세요 Linh! 프로필 보고 연락드려요. 호치민 1군에서 제일 좋아하는 스페셜티 카페가 어디인가요?",
            "vi", "Chào Linh! Hồ sơ của bạn ấn tượng quá. Quán cà phê yêu thích nhất của bạn ở Quận 1 là quán nào vậy?"
        )
    );

    private static final Pattern CJK_PATTERN = Pattern.compile("[\\u4E00-\\u9FFF]");
    private static final Pattern HANGUL_PATTERN = Pattern.compile("[\\uAC00-\\uD7AF]");
    private static final Pattern VI_DIACRITIC_PATTERN = Pattern.compile("[ăâđêôơưĂÂĐÊÔƠƯàáạảãầấậẩẫằắặẳẵèéẹẻẽềếệểễìíịỉĩòóọỏõồốộổỗờớợởỡùúụủũừứựửữỳýỵỷỹ]");

    private final String llmApiBase;
    private final String llmApiKey;
    private final String llmModel;
    private final boolean freeOnlineEnabled;
    private final String googleTranslateEndpoint;
    private final String myMemoryEndpoint;
    private final RedisCooldownAndPresenceService redisService;
    private final ObjectMapper objectMapper;
    private final RestClient restClient;

    public TranslationService(
            String llmApiBase,
            String llmApiKey,
            String llmModel) {
        this(llmApiBase, llmApiKey, llmModel, null);
    }

    public TranslationService(
            String llmApiBase,
            String llmApiKey,
            String llmModel,
            RedisCooldownAndPresenceService redisService) {
        this(llmApiBase, llmApiKey, llmModel, false,
                "https://translate.googleapis.com/translate_a/single",
                "https://api.mymemory.translated.net/get",
                redisService);
    }

    @Autowired
    public TranslationService(
            @Value("${app.llm.api-base}") String llmApiBase,
            @Value("${app.llm.api-key:}") String llmApiKey,
            @Value("${app.llm.model:gemini-2.5-flash}") String llmModel,
            @Value("${app.translate.free-online-enabled:true}") boolean freeOnlineEnabled,
            @Value("${app.translate.google-endpoint:https://translate.googleapis.com/translate_a/single}") String googleTranslateEndpoint,
            @Value("${app.translate.mymemory-endpoint:https://api.mymemory.translated.net/get}") String myMemoryEndpoint,
            RedisCooldownAndPresenceService redisService) {
        this.llmApiBase = llmApiBase;
        this.llmApiKey = llmApiKey;
        this.llmModel = llmModel;
        this.freeOnlineEnabled = freeOnlineEnabled;
        this.googleTranslateEndpoint = googleTranslateEndpoint == null ? "" : googleTranslateEndpoint.trim();
        this.myMemoryEndpoint = myMemoryEndpoint == null ? "" : myMemoryEndpoint.trim();
        this.redisService = redisService;
        this.objectMapper = new ObjectMapper();
        SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(Duration.ofSeconds(3));
        factory.setReadTimeout(Duration.ofSeconds(8));
        this.restClient = RestClient.builder().requestFactory(factory).build();
    }

    public ChatDtos.TranslateResponse translate(String text, String targetLang) {
        return translate(text, targetLang, null);
    }

    @SuppressWarnings("unchecked")
    public ChatDtos.TranslateResponse translate(String text, String targetLang, String hometownCity) {
        String clean = text == null ? "" : text.trim();
        String lang = (targetLang == null || targetLang.isBlank()) ? "zh" : targetLang.trim().toLowerCase(Locale.ROOT);
        DialectProfile dialect = resolveDialect(lang, hometownCity);
        if (clean.isEmpty()) {
            return new ChatDtos.TranslateResponse("", "empty", dialect.label());
        }

        Map<String, String> cached = COLLOQUIAL_CACHE.get(clean);
        if (cached != null && cached.containsKey(lang)) {
            String adapted = stylizeByDialect(cached.get(lang), lang, dialect);
            return new ChatDtos.TranslateResponse(adapted, "colloquial_cache", dialect.label());
        }

        String cacheKey = buildTranslationCacheKey(lang, dialect.code(), clean);
        if (redisService != null) {
            String cachedLlm = redisService.getCachedTranslation(cacheKey);
            if (cachedLlm != null && !cachedLlm.isBlank()) {
                return new ChatDtos.TranslateResponse(cachedLlm, "redis_cache", dialect.label());
            }
        }

        if (llmApiKey != null && !llmApiKey.isBlank()) {
            try {
                String langLabel = switch (lang) {
                    case "zh" -> "Simplified Chinese";
                    case "ko" -> "Korean";
                    case "vi" -> "Vietnamese";
                    default -> "English";
                };
                String systemPrompt = "Translate this cross-border dating chat message colloquially into " + langLabel
                        + ". Adapt tone, natural particles, and everyday idioms to match: " + dialect.llmPromptHint()
                        + ". Keep it warm, natural, and accurate. Output ONLY the translation.";
                Map<String, Object> body = Map.of(
                    "model", llmModel,
                    "temperature", 0.25,
                    "messages", List.of(
                        Map.of("role", "system", "content", systemPrompt),
                        Map.of("role", "user", "content", clean)
                    )
                );
                Map<String, Object> resp = restClient.post()
                        .uri(llmApiBase.replaceAll("/$", "") + "/chat/completions")
                        .header("Authorization", "Bearer " + llmApiKey)
                        .contentType(MediaType.APPLICATION_JSON)
                        .body(body)
                        .retrieve()
                        .body(Map.class);
                if (resp != null && resp.get("choices") instanceof List<?> choices && !choices.isEmpty()) {
                    Object first = choices.get(0);
                    if (first instanceof Map<?, ?> choiceMap && choiceMap.get("message") instanceof Map<?, ?> msgMap) {
                        Object content = msgMap.get("content");
                        if (content != null) {
                            String result = String.valueOf(content).trim();
                            if (redisService != null && !result.isEmpty()) {
                                redisService.cacheTranslation(cacheKey, result);
                            }
                            return new ChatDtos.TranslateResponse(result, "llm_live", dialect.label());
                        }
                    }
                }
            } catch (Exception ignored) {
            }
        }

        if (freeOnlineEnabled) {
            String googleResult = translateViaGoogleFree(clean, lang);
            if (googleResult != null && !googleResult.isBlank()) {
                String polished = stylizeByDialect(googleResult, lang, dialect);
                if (redisService != null) {
                    redisService.cacheTranslation(cacheKey, polished);
                }
                return new ChatDtos.TranslateResponse(polished, "google_free", dialect.label());
            }

            String myMemoryResult = translateViaMyMemoryFree(clean, lang);
            if (myMemoryResult != null && !myMemoryResult.isBlank()) {
                String polished = stylizeByDialect(myMemoryResult, lang, dialect);
                if (redisService != null) {
                    redisService.cacheTranslation(cacheKey, polished);
                }
                return new ChatDtos.TranslateResponse(polished, "mymemory_free", dialect.label());
            }
        }

        // Offline hometown-aware colloquial dictionary fallback for zero-network environments
        String translated = translateLocally(clean, lang, dialect);
        return new ChatDtos.TranslateResponse(translated, "local_dialect_dictionary", dialect.label());
    }

    private String translateViaGoogleFree(String text, String targetLang) {
        if (googleTranslateEndpoint.isEmpty()) return null;
        try {
            String tl = mapTranslateLangCode(targetLang);
            URI uri = UriComponentsBuilder.fromHttpUrl(googleTranslateEndpoint)
                    .queryParam("client", "gtx")
                    .queryParam("sl", "auto")
                    .queryParam("tl", tl)
                    .queryParam("dt", "t")
                    .queryParam("q", text)
                    .encode(StandardCharsets.UTF_8)
                    .build()
                    .toUri();
            String raw = restClient.get()
                    .uri(uri)
                    .header("User-Agent", "Mozilla/5.0")
                    .retrieve()
                    .body(String.class);
            if (raw == null || raw.isBlank()) return null;
            JsonNode root = objectMapper.readTree(raw);
            if (!root.isArray() || root.isEmpty() || !root.get(0).isArray()) return null;
            StringBuilder sb = new StringBuilder();
            for (JsonNode segment : root.get(0)) {
                if (segment.isArray() && !segment.isEmpty() && segment.get(0).isTextual()) {
                    sb.append(segment.get(0).asText());
                }
            }
            String out = sb.toString().trim();
            return out.isEmpty() ? null : out;
        } catch (Exception ignored) {
            return null;
        }
    }

    private String translateViaMyMemoryFree(String text, String targetLang) {
        if (myMemoryEndpoint.isEmpty()) return null;
        try {
            String src = detectSourceLangCode(text, targetLang);
            String tl = mapTranslateLangCode(targetLang);
            if (src.equalsIgnoreCase(tl)) return text;
            URI uri = UriComponentsBuilder.fromHttpUrl(myMemoryEndpoint)
                    .queryParam("q", text)
                    .queryParam("langpair", src + "|" + tl)
                    .encode(StandardCharsets.UTF_8)
                    .build()
                    .toUri();
            String raw = restClient.get()
                    .uri(uri)
                    .header("User-Agent", "VietFriendly/1.0")
                    .retrieve()
                    .body(String.class);
            if (raw == null || raw.isBlank()) return null;
            JsonNode root = objectMapper.readTree(raw);
            if (root.path("quotaFinished").asBoolean(false)) return null;
            int status = root.path("responseStatus").asInt(200);
            if (status != 200) return null;
            String translated = root.path("responseData").path("translatedText").asText("").trim();
            if (translated.isEmpty() || translated.toUpperCase(Locale.ROOT).contains("MYMEMORY WARNING")) {
                return null;
            }
            return translated;
        } catch (Exception ignored) {
            return null;
        }
    }

    private static String mapTranslateLangCode(String lang) {
        return switch (lang) {
            case "zh" -> "zh-CN";
            case "vi" -> "vi";
            case "ko" -> "ko";
            default -> "en";
        };
    }

    private static String detectSourceLangCode(String text, String targetLang) {
        if (CJK_PATTERN.matcher(text).find()) return "zh-CN";
        if (HANGUL_PATTERN.matcher(text).find()) return "ko";
        if (VI_DIACRITIC_PATTERN.matcher(text).find()) return "vi";
        return "en".equals(targetLang) ? "vi" : "en";
    }

    static String buildTranslationCacheKey(String lang, String dialectCode, String text) {
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            byte[] digest = md.digest((lang + "|" + dialectCode + "|" + text).getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(digest);
        } catch (Exception e) {
            return lang + ":" + dialectCode + ":" + text.hashCode();
        }
    }

    public DialectProfile resolveDialect(String targetLang, String hometownCountry) {
        String raw = hometownCountry == null ? "" : hometownCountry.trim();
        String lower = raw.toLowerCase(Locale.ROOT);

        if ("vi".equals(targetLang)) {
            if (containsAny(lower, "hanoi", "hà nội", "河内")) {
                return new DialectProfile("vi_north", "越南北部口语 (Miền Bắc)",
                        "Northern Vietnamese friendly colloquial dating tone (nhé, ạ, nhỉ)");
            }
            if (containsAny(lower, "da nang", "đà nẵng", "岘港", "hue", "huế", "顺化")) {
                return new DialectProfile("vi_central", "越南中部口语 (Miền Trung)",
                        "Central Vietnamese warm colloquial dating tone (nghe, nè)");
            }
            if (containsAny(lower, "ho chi minh", "hcmc", "saigon", "sài gòn", "胡志明", "西贡")) {
                return new DialectProfile("vi_south", "越南南部口语 (Miền Nam)",
                        "Southern Vietnamese friendly colloquial dating tone (nha, hông, nè)");
            }
            return new DialectProfile("vi_std",
                    raw.isEmpty() ? "越南自然口语" : raw + " · 越南口语",
                    "Natural friendly colloquial Vietnamese" + (raw.isEmpty() ? "" : " tailored for a user from " + raw));
        }

        if ("zh".equals(targetLang)) {
            if (containsAny(lower, "新加坡", "马来西亚", "大马", "singapore", "malaysia")) {
                return new DialectProfile("zh_sea", raw + " · 新马华语口语",
                        "Singapore / Malaysia friendly colloquial Chinese (warm everyday phrasing like 蛮不错咧/一起去喝杯kopi啦/很nice喔)");
            }
            if (containsAny(lower, "台湾", "台北", "高雄", "taiwan", "taipei")) {
                return new DialectProfile("zh_taiwan", raw + " · 台湾口语",
                        "Taiwanese Mandarin warm dating colloquialism (friendly particles like 喔/耶/超赞/蛮不错的)");
            }
            if (containsAny(lower, "香港", "澳门", "广州", "深圳", "广东", "hong kong", "macau", "guangzhou", "shenzhen")) {
                return new DialectProfile("zh_canton", raw + " · 粤式口语",
                        "Cantonese-flavored colloquial Chinese (friendly dating tone like 得闲饮杯啡/好正呀/啦)");
            }
            if (containsAny(lower, "成都", "重庆", "四川", "chengdu", "chongqing")) {
                return new DialectProfile("zh_sichuan", raw + " · 川渝口语",
                        "Sichuan / Chongqing friendly colloquial Mandarin (warm particles like 嘛/咯 and idioms like 巴适/安逸)");
            }
            if (containsAny(lower, "中国", "china", "prc")) {
                return new DialectProfile("zh_cn", "中国 · 中文自然口语",
                        "Mainland China natural warm colloquial Simplified Chinese for everyday dating chat");
            }
            return new DialectProfile("zh_std",
                    raw.isEmpty() ? "中文自然口语" : raw + " · 中文口语",
                    "Natural friendly colloquial Simplified Chinese" + (raw.isEmpty() ? "" : " tailored for a user from " + raw));
        }

        if ("ko".equals(targetLang)) {
            if (containsAny(lower, "busan", "부산", "釜山")) {
                return new DialectProfile("ko_busan", raw + " · 釜山口语",
                        "Friendly Busan colloquial Korean dating tone");
            }
            return new DialectProfile("ko_kr",
                    raw.isEmpty() ? "韩国 · 韩语口语" : raw + " · 韩语口语",
                    "Natural friendly Korean everyday dating tone" + (raw.isEmpty() ? "" : " for a user from " + raw));
        }

        if (containsAny(lower, "英国", "uk", "united kingdom", "britain", "london")) {
            return new DialectProfile("en_uk", raw + " · 英式口语",
                    "Warm casual British English dating tone (cheers, lovely, grab a coffee)");
        }
        if (containsAny(lower, "澳大利亚", "澳洲", "australia", "sydney", "melbourne")) {
            return new DialectProfile("en_au", raw + " · 澳式口语",
                    "Relaxed friendly Australian English dating tone (no worries, keen to grab a coffee)");
        }
        if (containsAny(lower, "美国", "usa", "united states", "us", "加拿大", "canada")) {
            return new DialectProfile("en_us", raw + " · 北美英语口语",
                    "Warm casual North American English dating tone");
        }
        if (containsAny(lower, "新加坡", "singapore", "马来西亚", "malaysia")) {
            return new DialectProfile("en_sea", raw + " · 东南亚英语口语",
                    "Friendly Southeast Asian conversational English dating tone");
        }
        return new DialectProfile("en_std",
                raw.isEmpty() ? "自然英语口语" : raw + " · 英语口语",
                "Natural casual conversational English" + (raw.isEmpty() ? "" : " tailored for a user from " + raw));
    }

    private String stylizeByDialect(String baseText, String lang, DialectProfile dialect) {
        if ("zh".equals(lang)) {
            return switch (dialect.code()) {
                case "zh_sea" -> baseText
                        .replace("一起去呀", "一起去喝杯啦")
                        .replace("超喜欢", "超喜欢的咧")
                        .replace("很心动", "蛮有feel的喔");
                case "zh_sichuan" -> baseText
                        .replace("超喜欢", "巴适得很，超喜欢")
                        .replace("一起去呀", "一块儿去耍嘛")
                        .replace("一起去", "一块儿去耍")
                        .replace("很心动", "安逸得很，好心动")
                        .replace("有空的话", "得空的话")
                        .replace("哦！", "咯！");
                case "zh_canton" -> baseText
                        .replace("周末有空的话一起去呀", "周末得闲一齐去饮杯啡啦")
                        .replace("超喜欢", "劲中意")
                        .replace("很心动", "好有feel呀")
                        .replace("最喜欢哪家", "最中意边间");
                case "zh_taiwan" -> baseText
                        .replace("超喜欢", "超爱的")
                        .replace("一起去呀", "一起去逛逛喔")
                        .replace("很心动", "超心动的啦");
                default -> baseText;
            };
        }
        if ("vi".equals(lang)) {
            return switch (dialect.code()) {
                case "vi_south" -> baseText
                        .replace("nhé!", "nha!")
                        .replace("nhé?", "nha?")
                        .replace("không?", "hông?")
                        .replace("rất ", "quá trời ")
                        .replace("vậy?", "nè?");
                case "vi_north" -> baseText
                        .replace("nha!", "nhé ạ!")
                        .replace("nha,", "nhé,")
                        .replace("hông?", "không ạ?")
                        .replace("quá trời", "rất là");
                case "vi_central" -> baseText
                        .replace("nhé!", "nghe!")
                        .replace("nha!", "nghe!")
                        .replace("vậy?", "rứa?");
                default -> baseText;
            };
        }
        if ("en".equals(lang)) {
            return switch (dialect.code()) {
                case "en_uk" -> baseText
                        .replace("Hi ", "Hey there, ")
                        .replace("really love", "absolutely love")
                        .replace("favorite", "favourite");
                case "en_au" -> baseText
                        .replace("Hi ", "Heya ")
                        .replace("let's go together", "keen to go together");
                default -> baseText;
            };
        }
        return baseText;
    }

    private String translateLocally(String clean, String lang, DialectProfile dialect) {
        if ("zh".equals(lang)) {
            String adapted = clean
                    .replaceAll("(?i)xin chào|chào", "嗨")
                    .replaceAll("(?i)cà phê trứng", "鸡蛋咖啡")
                    .replaceAll("(?i)cà phê", "咖啡")
                    .replaceAll("(?i)quận 1", "第一郡")
                    .replaceAll("(?i)cuối tuần", "周末")
                    .replaceAll("(?i)rảnh không|rảnh hông", "有空吗")
                    .replaceAll("(?i)dễ thương", "很可爱")
                    .replaceAll("(?i)đi ăn", "去吃饭")
                    .replaceAll("(?i)tối nay", "今晚")
                    .replaceAll("(?i)cảm ơn", "谢谢")
                    .replaceAll("(?i)hi |hello ", "嗨 ");
            String styled = stylizeByDialect(adapted, "zh", dialect);
            String suffix = switch (dialect.code()) {
                case "zh_sea" -> styled.endsWith("啦") || styled.endsWith("喔") ? "" : " 啦";
                case "zh_sichuan" -> styled.endsWith("嘛") || styled.endsWith("咯") ? "" : " 嘛";
                case "zh_canton" -> styled.endsWith("啦") || styled.endsWith("呀") ? "" : " 啦";
                case "zh_taiwan" -> styled.endsWith("喔") || styled.endsWith("耶") ? "" : " 喔";
                default -> "";
            };
            return styled + suffix;
        }
        if ("vi".equals(lang)) {
            String adapted = clean
                    .replaceAll("你好[啊呀呢哦啦嘛吧哈哟噢~！!]*", "Chào bạn")
                    .replaceAll("嗨[啊呀呢哦啦~！!]*|哈喽[啊呀~！!]*", "Chào bạn")
                    .replaceAll("很高兴认识你", "Rất vui được làm quen với bạn")
                    .replaceAll("在吗[？?]*", "Bạn có ở đó không?")
                    .replaceAll("吃了吗[？?]*", "Bạn ăn cơm chưa?")
                    .replaceAll("晚安[啊呀呢哦~！!]*", "Chúc bạn ngủ ngon")
                    .replaceAll("早安[啊呀呢哦~！!]*|早上好[啊呀~！!]*", "Chào buổi sáng")
                    .replaceAll("周末", "cuối tuần")
                    .replaceAll("一起喝咖啡", "đi uống cà phê cùng nhau")
                    .replaceAll("喝咖啡", "uống cà phê")
                    .replaceAll("咖啡馆|咖啡", "cà phê")
                    .replaceAll("有空吗", "rảnh không")
                    .replaceAll("今晚", "tối nay")
                    .replaceAll("谢谢[你啦呀啊]*", "cảm ơn bạn")
                    .replaceAll("[，,]+", ", ")
                    .replaceAll("[啊呀呢哦啦嘛吧哈哟噢]+(?=$|[\\s,!?.！？])", "")
                    .replaceAll("\\s{2,}", " ")
                    .trim();
            String styled = stylizeByDialect(adapted, "vi", dialect);
            String tail = switch (dialect.code()) {
                case "vi_south" -> " nha!";
                case "vi_north" -> " nhé ạ!";
                case "vi_central" -> " nghe!";
                default -> " nha!";
            };
            return styled.endsWith("!") || styled.endsWith("?") ? styled : (styled + tail);
        }
        if ("ko".equals(lang)) {
            String adapted = clean
                    .replaceAll("(?i)xin chào|chào|你好|嗨", "안녕하세요")
                    .replaceAll("(?i)cà phê|咖啡", "커피")
                    .replaceAll("(?i)cuối tuần|周末", "주말");
            if ("ko_busan".equals(dialect.code())) {
                return adapted + " (부산식: 시간 되면 같이 커피 한잔 하자~)";
            }
            return adapted;
        }
        String adapted = clean
                .replaceAll("(?i)xin chào|chào|你好|嗨", "Hi")
                .replaceAll("(?i)cà phê|咖啡", "coffee")
                .replaceAll("(?i)cuối tuần|周末", "this weekend");
        if ("en_uk".equals(dialect.code())) {
            return adapted.replace("Hi", "Hey mate");
        }
        if ("en_au".equals(dialect.code())) {
            return adapted.replace("Hi", "Heya");
        }
        return adapted;
    }

    private static boolean containsAny(String haystack, String... needles) {
        for (String n : needles) {
            if (haystack.contains(n.toLowerCase(Locale.ROOT))) {
                return true;
            }
        }
        return false;
    }
}
