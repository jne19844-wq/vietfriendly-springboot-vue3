package com.vietfriendly.service;

import com.vietfriendly.entity.User;
import com.vietfriendly.exception.BusinessException;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;

import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;

/**
 * Vietnam Localization Trust & Safety Engine:
 * 1. Anti-Zalo / Off-platform Contact Funnel Guard (protects Free-to-VIP paywall CVR)
 * 2. Anti-Coc (Deposit Scam) & Anti-Booking-Girl (Bui Vien / Lounge High-Bill Scam) Real-Time Detector
 */
@Service
public class VietnamRiskEngineService {

    private static final Pattern CONTACT_APP_PATTERN = Pattern.compile(
            "\\b(zalo|zl|za\\s*lo|wechat|wx|weixin|whatsapp|whats\\s*app|telegram|tele|kakao|kakaotalk|line\\s*id|instagram|ig|facebook|fb)\\b",
            Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE);

    private static final Pattern VN_PHONE_PATTERN = Pattern.compile(
            "(?:\\+?84|0)(?:\\s*[.-]?\\s*\\d){8,9}\\b");

    private static final Pattern GENERIC_DIGITS_PATTERN = Pattern.compile(
            "(?:\\d[\\s.-]*){8,12}");

    private static final Pattern VN_SPOKEN_DIGITS_PATTERN = Pattern.compile(
            "(không|một|hai|ba|bốn|năm|sáu|bảy|tám|chín)(\\s+(không|một|hai|ba|bốn|năm|sáu|bảy|tám|chín)){5,}",
            Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE);

    private static final List<Pattern> SCAM_COC_PATTERNS = List.of(
            Pattern.compile("tiền\\s*cọc", Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE),
            Pattern.compile("chuyển\\s*khoản", Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE),
            Pattern.compile("đặt\\s*cọc", Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE),
            Pattern.compile("\\bcọc\\s*\\d+", Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE),
            Pattern.compile("send\\s*(me\\s*)?(deposit|grab\\s*money|taxi\\s*money)", Pattern.CASE_INSENSITIVE),
            Pattern.compile("(定金|押金|转我路费|先转车费|打车费|留座费)"),
            Pattern.compile("(보증금|선입금|예약금)")
    );

    private static final List<Pattern> BOOKING_BAR_PATTERNS = List.of(
            Pattern.compile("vip\\s*(club|lounge|bar|table).*bùi\\s*viện", Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE),
            Pattern.compile("giữ\\s*bàn\\s*trước", Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE),
            Pattern.compile("open\\s*bottle\\s*minimum", Pattern.CASE_INSENSITIVE),
            Pattern.compile("my\\s*friend('?s)?\\s*(bar|club|lounge)\\s*only", Pattern.CASE_INSENSITIVE),
            Pattern.compile("(指定酒吧|开酒低消|专属卡座)")
    );

    private final SystemRuleService ruleService;
    private final RedisCooldownAndPresenceService redisService;

    public VietnamRiskEngineService(SystemRuleService ruleService, RedisCooldownAndPresenceService redisService) {
        this.ruleService = ruleService;
        this.redisService = redisService;
    }

    public String validateAndSanitizeBio(String bio) {
        if (bio == null || bio.isBlank()) return "";
        String trimmed = bio.trim();
        if (CONTACT_APP_PATTERN.matcher(trimmed).find()
                || VN_PHONE_PATTERN.matcher(trimmed).find()
                || GENERIC_DIGITS_PATTERN.matcher(trimmed).find()) {
            throw new BusinessException(
                    HttpStatus.UNPROCESSABLE_ENTITY,
                    "BIO_CONTACT_FORBIDDEN",
                    "个人简介禁止包含 Zalo / WeChat / WhatsApp 等外部社交账号或电话号码（防止引流黑产抓取）。");
        }
        return trimmed.length() > 1000 ? trimmed.substring(0, 1000) : trimmed;
    }

    public String inspectOutgoingMessage(User sender, String content, int mutualRounds) {
        boolean isVip = sender.isActiveVip();
        int safeRounds = ruleService.getFreeSafeRounds();

        // 1. Anti-Zalo / Off-Platform Funnel Interception for Free Tier
        if (!isVip && mutualRounds < safeRounds) {
            String matchedType = null;
            if (CONTACT_APP_PATTERN.matcher(content).find()) {
                matchedType = "EXTERNAL_APP_ID";
            } else if (VN_PHONE_PATTERN.matcher(content).find() || GENERIC_DIGITS_PATTERN.matcher(content).find()) {
                matchedType = "PHONE_NUMBER";
            } else if (VN_SPOKEN_DIGITS_PATTERN.matcher(content).find()) {
                matchedType = "SPOKEN_VIETNAMESE_DIGITS";
            }

            if (matchedType != null) {
                redisService.incrementMetric("zalo_interceptions");
                throw new BusinessException(
                        HttpStatus.UNPROCESSABLE_ENTITY,
                        "CONTACT_INTERCEPTED",
                        "免费账号在前 " + safeRounds + " 轮双向互动内禁止外导 Zalo / 微信 / WhatsApp 或手机号。升级 VIP 会员可安全解锁无限畅聊与联系方式互通。",
                        Map.of("matchedRule", matchedType, "requiredRounds", safeRounds)
                );
            }
        }

        // 2. Real-time Anti-Coc & Anti-Booking-Girl Detection (Protects all users)
        for (Pattern p : SCAM_COC_PATTERNS) {
            if (p.matcher(content).find()) {
                redisService.incrementMetric("scam_warnings");
                return "SCAM_COC_DEPOSIT";
            }
        }
        for (Pattern p : BOOKING_BAR_PATTERNS) {
            if (p.matcher(content).find()) {
                redisService.incrementMetric("scam_warnings");
                return "BOOKING_BAR_TRAP";
            }
        }

        // 3. Dynamic Admin-Configured Risk Keywords
        String lowerContent = content.toLowerCase();
        for (String kw : ruleService.getCustomRiskKeywords()) {
            if (lowerContent.contains(kw.toLowerCase())) {
                redisService.incrementMetric("scam_warnings");
                return "CUSTOM_RISK_KEYWORD";
            }
        }

        return null;
    }
}
