package com.vietfriendly.config;

import com.vietfriendly.entity.*;
import com.vietfriendly.repository.*;
import com.vietfriendly.service.chat.ChatMessageStore;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.CommandLineRunner;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.Map;

@Component
public class DataInitializer implements CommandLineRunner {

    private static final Logger log = LoggerFactory.getLogger(DataInitializer.class);

    private final UserRepository userRepository;
    private final UserProfileRepository profileRepository;
    private final UserPhotoRepository photoRepository;
    private final ConversationRepository conversationRepository;
    private final ChatMessageStore messageStore;
    private final UserInteractionRepository interactionRepository;
    private final PrivateNoteRepository noteRepository;
    private final ModerationReportRepository reportRepository;
    private final SystemConfigRepository configRepository;
    private final PasswordEncoder passwordEncoder;

    public DataInitializer(
            UserRepository userRepository,
            UserProfileRepository profileRepository,
            UserPhotoRepository photoRepository,
            ConversationRepository conversationRepository,
            ChatMessageStore messageStore,
            UserInteractionRepository interactionRepository,
            PrivateNoteRepository noteRepository,
            ModerationReportRepository reportRepository,
            SystemConfigRepository configRepository,
            PasswordEncoder passwordEncoder) {
        this.userRepository = userRepository;
        this.profileRepository = profileRepository;
        this.photoRepository = photoRepository;
        this.conversationRepository = conversationRepository;
        this.messageStore = messageStore;
        this.interactionRepository = interactionRepository;
        this.noteRepository = noteRepository;
        this.reportRepository = reportRepository;
        this.configRepository = configRepository;
        this.passwordEncoder = passwordEncoder;
    }

    @Override
    @Transactional
    public void run(String... args) {
        String demoPass = passwordEncoder.encode("Demo1234!");
        if (userRepository.count() > 0) {
            seedBrowseDirectoryExpansion(demoPass);
            log.info("[VietFriendly] Existing MySQL dataset ready ({} users).", userRepository.count());
            return;
        }
        log.info("[VietFriendly] Seeding initial Vietnam localized dataset (HCMC / Hanoi / Da Nang)...");

        configRepository.save(new SystemConfig("cooldown_seconds", "600"));
        configRepository.save(new SystemConfig("free_safe_rounds", "5"));

        String adminPass = passwordEncoder.encode("Admin1234!");

        // 1. Demand & Ops Demo Accounts
        User alexFree = seedMember("expat@demo.com", demoPass, "USER", "FREE", null, null,
                "alex_explorer", "Alex", LocalDate.of(1994, 6, 15), "MALE", "FEMALE", "TRAVELER",
                "Ho Chi Minh City", "Thao Dien (D2)", 180, 76, "Bachelor", "en,zh", "Software Architect",
                "Visiting Saigon & Da Nang for 3 weeks. Love specialty coffee, rooftop jazz, and authentic pho.",
                false, null, 0,
                "https://images.unsplash.com/photo-1500648767791-00dcc994a43e?auto=format&fit=crop&w=600&q=80");

        seedMember("vip@demo.com", demoPass, "USER", "VIP", LocalDateTime.now().plusDays(85), null,
                "david_vk", "David Nguyen", LocalDate.of(1991, 3, 20), "MALE", "FEMALE", "VIET_KIEU",
                "Ho Chi Minh City", "District 1", 177, 73, "Master", "en,vi", "Product Lead",
                "Viet Kieu from California spending winter in HCMC. Looking for genuine connections and foodie adventures.",
                true, "Hey! Excited to reconnect with Saigon and meet genuine people for coffee.", 12,
                "https://images.unsplash.com/photo-1507003211169-0a1dd7228f2d?auto=format&fit=crop&w=600&q=80");

        seedMember("admin@demo.com", adminPass, "ADMIN", "VIP", LocalDateTime.now().plusDays(365), null,
                "trust_safety_ops", "Trust & Safety Admin", LocalDate.of(1990, 1, 1), "MALE", "FEMALE", "EXPAT",
                "Ho Chi Minh City", "District 1", 176, 70, "Master", "en,vi,zh,ko", "Trust & Safety Lead",
                "VietFriendly Official Trust & Safety Operations",
                true, null, 0,
                "https://images.unsplash.com/photo-1472099645785-5658abf4ff4e?auto=format&fit=crop&w=600&q=80");

        // 2. Vietnam Supply Profiles (HCMC, Hanoi, Da Nang)
        User linh = seedMember("linh@demo.com", demoPass, "USER", "FREE", null, LocalDateTime.now().plusMinutes(25),
                "linh_saigon", "Khánh Linh", LocalDate.of(2001, 8, 12), "FEMALE", "MALE", "LOCAL",
                "Ho Chi Minh City", "District 1", 164, 48, "Bachelor", "vi,en,zh", "UI/UX Designer",
                "Xin chào! Working in District 1. Love iced milk coffee (cà phê sữa đá), acoustic cafes, and practicing Mandarin & English.",
                true, "Xin chào! Mình là Linh ở Quận 1, rất vui được làm quen và đi cà phê cuối tuần nhé!", 14,
                "https://images.unsplash.com/photo-1524504388940-b1c1722653e1?auto=format&fit=crop&w=600&q=80");

        User thao = seedMember("thao@demo.com", demoPass, "USER", "FREE", null, null,
                "thao_thaodien", "Phương Thảo", LocalDate.of(1999, 4, 25), "FEMALE", "MALE", "LOCAL",
                "Ho Chi Minh City", "Thao Dien (D2)", 166, 50, "Master", "vi,en,ko", "Marketing Specialist",
                "Living in Thao Dien. Fluent in English and conversational Korean. Friends first, sincere dating!",
                true, "Hi there! I live in Thao Dien and know the best hidden brunch spots in Saigon.", 11,
                "https://images.unsplash.com/photo-1534528741775-53994a69daeb?auto=format&fit=crop&w=600&q=80");

        User maiVk = seedMember("mai@demo.com", demoPass, "USER", "VIP", LocalDateTime.now().plusDays(40), null,
                "mai_melbourne_vk", "Chloe Mai", LocalDate.of(1997, 11, 3), "FEMALE", "MALE", "VIET_KIEU",
                "Ho Chi Minh City", "Phu My Hung (D7)", 168, 52, "Bachelor", "en,vi", "Brand Consultant",
                "Viet Kieu from Melbourne working remotely in Saigon for 6 months. Tennis, pilates, and sunset walks.",
                true, "Hey! Aussie Viet Kieu currently based in District 7. Always down for tennis or matcha!", 13,
                "https://images.unsplash.com/photo-1529626455594-4ff0802cfb7e?auto=format&fit=crop&w=600&q=80");

        seedMember("ngoc@demo.com", demoPass, "USER", "FREE", null, null,
                "ngoc_tayho", "Bảo Ngọc", LocalDate.of(2000, 2, 19), "FEMALE", "MALE", "LOCAL",
                "Hanoi", "Tay Ho (West Lake)", 162, 47, "Bachelor", "vi,en,zh", "Art Gallery Curator",
                "Autumn in Hanoi is magical. Let us walk around West Lake and try authentic egg coffee!",
                true, "Chào bạn! Nếu đến Hà Nội thì nhắn mình đi uống cà phê trứng ở Hồ Tây nhé.", 15,
                "https://images.unsplash.com/photo-1544005313-94ddf0286df2?auto=format&fit=crop&w=600&q=80");

        seedMember("huong@demo.com", demoPass, "USER", "FREE", null, null,
                "huong_hoankiem", "Thu Hương", LocalDate.of(1998, 9, 10), "FEMALE", "MALE", "LOCAL",
                "Hanoi", "Hoan Kiem", 165, 49, "Master", "vi,ko,en", "KR-VN Interpreter",
                "안녕하세요! Working as a Korean-Vietnamese interpreter in Hanoi. Love K-indie music and weekend trips.",
                true, "안녕하세요! 하노이에서 통역사로 일하고 있어요. 반갑습니다!", 10,
                "https://images.unsplash.com/photo-1494790108377-be9c29b29330?auto=format&fit=crop&w=600&q=80");

        User haMy = seedMember("my@demo.com", demoPass, "USER", "FREE", null, null,
                "hamy_mykhe", "Hà My", LocalDate.of(2002, 5, 14), "FEMALE", "MALE", "LOCAL",
                "Da Nang", "My Khe Beach", 167, 50, "Bachelor", "vi,en", "Boutique Hotel Manager",
                "Morning surfing at My Khe Beach & evening lantern walks in Hoi An. Digital nomads welcome!",
                true, "Welcome to Da Nang! Happy to share local seafood spots near My Khe beach.", 12,
                "https://images.unsplash.com/photo-1531746020798-e6953c6e8e04?auto=format&fit=crop&w=600&q=80");

        seedMember("vy@demo.com", demoPass, "USER", "FREE", null, null,
                "tuongvy_danang", "Tường Vy", LocalDate.of(2000, 12, 8), "FEMALE", "MALE", "LOCAL",
                "Da Nang", "An Thuong", 163, 48, "Bachelor", "vi,en,zh", "Yoga Instructor",
                "Sunrise beach yoga in An Thuong. Healthy food, sincere talks, no drama.",
                true, "Namaste from Da Nang! Let us grab fresh coconut water after beach yoga.", 9,
                "https://images.unsplash.com/photo-1488426862026-3ee34a7d66df?auto=format&fit=crop&w=600&q=80");

        User bellaRisk = seedMember("bella99@demo.com", demoPass, "USER", "FREE", null, null,
                "Bella_SG99", "Bella", LocalDate.of(2003, 1, 20), "FEMALE", "MALE", "LOCAL",
                "Ho Chi Minh City", "Bui Vien (D1)", 169, 49, "High School", "vi,en", "Lounge PR",
                "Free tonight in District 1! Let us party together.",
                false, null, 0,
                "https://images.unsplash.com/photo-1524250502761-1ac6f2e30d43?auto=format&fit=crop&w=600&q=80");

        // 3. Seed Sample Conversations (Normal + Anti-Coc Risk Alert Demo)
        Conversation c1 = new Conversation();
        c1.setUserAId(Math.min(alexFree.getId(), linh.getId()));
        c1.setUserBId(Math.max(alexFree.getId(), linh.getId()));
        c1.setMutualRounds(2);
        c1.setHasRiskWarning(false);
        c1.setLastMessagePreview("Chào Alex! Mình thích quán cà phê trứng ở đường Nguyễn Huệ lắm, cuối tuần rảnh đi cùng mình nhé!");
        c1.setLastSenderVip(false);
        c1.setLastMessageAt(LocalDateTime.now().minusMinutes(12));
        c1.incrementUnreadFor(alexFree.getId());
        c1 = conversationRepository.save(c1);

        Message m1 = new Message();
        m1.setConversationId(c1.getId());
        m1.setSenderId(alexFree.getId());
        m1.setReceiverId(linh.getId());
        m1.setContent("Hi Linh! Your profile caught my eye. What is your favorite specialty coffee spot in District 1?");
        m1.setReadAt(LocalDateTime.now().minusMinutes(15));
        m1.setCreatedAt(LocalDateTime.now().minusMinutes(22));
        messageStore.save(m1);

        Message m2 = new Message();
        m2.setConversationId(c1.getId());
        m2.setSenderId(linh.getId());
        m2.setReceiverId(alexFree.getId());
        m2.setContent("Chào Alex! Mình thích quán cà phê trứng ở đường Nguyễn Huệ lắm, cuối tuần rảnh đi cùng mình nhé!");
        m2.setCreatedAt(LocalDateTime.now().minusMinutes(12));
        messageStore.save(m2);

        Conversation c2 = new Conversation();
        c2.setUserAId(Math.min(alexFree.getId(), bellaRisk.getId()));
        c2.setUserBId(Math.max(alexFree.getId(), bellaRisk.getId()));
        c2.setMutualRounds(1);
        c2.setHasRiskWarning(true);
        c2.setRiskWarningType("SCAM_COC_DEPOSIT");
        c2.setLastMessagePreview("Anh ơi tối nay qua VIP club Bùi Viện với em nha, chuyển khoản tiền cọc 500k giữ bàn trước giúp em nhé!");
        c2.setLastSenderVip(false);
        c2.setLastMessageAt(LocalDateTime.now().minusMinutes(5));
        c2.incrementUnreadFor(alexFree.getId());
        c2 = conversationRepository.save(c2);

        Message m3 = new Message();
        m3.setConversationId(c2.getId());
        m3.setSenderId(bellaRisk.getId());
        m3.setReceiverId(alexFree.getId());
        m3.setContent("Anh ơi tối nay qua VIP club Bùi Viện với em nha, chuyển khoản tiền cọc 500k giữ bàn trước giúp em nhé!");
        m3.setRiskFlag("SCAM_COC_DEPOSIT");
        m3.setCreatedAt(LocalDateTime.now().minusMinutes(5));
        m3 = messageStore.save(m3);

        // 4. Seed Visitors, Interests, Favorites, Private Note & Risk Report
        seedInteraction(linh.getId(), alexFree.getId(), "VISIT");
        seedInteraction(thao.getId(), alexFree.getId(), "VISIT");
        seedInteraction(maiVk.getId(), alexFree.getId(), "VISIT");
        seedInteraction(linh.getId(), alexFree.getId(), "INTEREST");
        seedInteraction(haMy.getId(), alexFree.getId(), "INTEREST");
        seedInteraction(alexFree.getId(), linh.getId(), "FAVORITE");

        PrivateNote pn = new PrivateNote();
        pn.setActorId(alexFree.getId());
        pn.setTargetId(linh.getId());
        pn.setNoteText("第一郡 UI/UX 设计师，会英语和基础中文，喜欢阮惠街鸡蛋咖啡。");
        noteRepository.save(pn);

        ModerationReport rep = new ModerationReport();
        rep.setReporterId(null);
        rep.setReportedUserId(bellaRisk.getId());
        rep.setCategory("SCAM_COC");
        rep.setDetails("系统自动拦截预警：私聊命中越南高发【定金诈骗 (tiền cọc 500k) + 范五老街酒托 (VIP club Bùi Viện)】特征词。");
        rep.setEvidenceMessageId(m3.getId());
        rep.setStatus("OPEN");
        reportRepository.save(rep);

        seedBrowseDirectoryExpansion(demoPass);

        log.info("[VietFriendly] Seed complete! Demo accounts ready: expat@demo.com / vip@demo.com / admin@demo.com");
    }

    private void seedBrowseDirectoryExpansion(String demoPass) {
        if (!userRepository.existsByEmailIgnoreCase("expat@demo.com")) {
            return;
        }
        LocalDateTime now = LocalDateTime.now().withNano(0);
        Object[][] extraProfiles = new Object[][] {
            {"minhanh@demo.com", "FREE", null, null, "minhanh_d3", "Minh Anh", LocalDate.of(2000, 3, 14), "FEMALE", "MALE", "LOCAL", "Ho Chi Minh City", "District 3", 163, 47, "Bachelor", false, "vi,en", "Architect", "Love heritage cafes in District 3, film photography, and weekend escapes to Da Lat.", true, "Chào bạn! Cuối tuần này bạn có dự định đi đâu chưa?", 11, "https://images.unsplash.com/photo-1517841905240-472988babdf9?auto=format&fit=crop&w=600&q=80", 1, 2},
            {"lanphuong@demo.com", "VIP", now.plusDays(60), null, "lanphuong_q1", "Lan Phương", LocalDate.of(1998, 7, 22), "FEMALE", "MALE", "LOCAL", "Ho Chi Minh City", "District 1", 168, 51, "Master", false, "vi,en,zh", "Finance Analyst", "Saigon girl working near Bitexco. Enjoy specialty pour-over, pilates, and honest conversations.", true, "Hi! Always happy to meet thoughtful people in Saigon.", 13, "https://images.unsplash.com/photo-1524502397800-2eeaad7c3fe5?auto=format&fit=crop&w=600&q=80", 3, 5},
            {"yennhi@demo.com", "FREE", null, null, "yennhi_binhthanh", "Yến Nhi", LocalDate.of(2002, 1, 9), "FEMALE", "MALE", "LOCAL", "Ho Chi Minh City", "Binh Thanh", 161, 46, "Bachelor", false, "vi,en,ko", "Content Creator", "Living near Landmark 81. Foodie, badminton player, and coffee addict.", true, null, 0, "https://images.unsplash.com/photo-1529139574466-a303027c1d8b?auto=format&fit=crop&w=600&q=80", 6, 8},
            {"quynhchi@demo.com", "FREE", null, null, "quynhchi_d7", "Quỳnh Chi", LocalDate.of(1996, 10, 5), "FEMALE", "MALE", "LOCAL", "Ho Chi Minh City", "Phu My Hung (D7)", 165, 50, "Bachelor", true, "vi,en", "Interior Designer", "Warm, independent mom in District 7. Looking for someone kind and steady for real dating.", true, "Hello from District 7! Let's start with a relaxed coffee.", 10, "https://images.unsplash.com/photo-1487412720507-e7ab37603c6f?auto=format&fit=crop&w=600&q=80", 9, 14},
            {"tramy@demo.com", "FREE", null, now.plusMinutes(20), "tramy_tayho", "Trà My", LocalDate.of(2001, 5, 28), "FEMALE", "MALE", "LOCAL", "Hanoi", "Tay Ho (West Lake)", 164, 48, "Bachelor", false, "vi,en,zh", "Hotel Guest Relations", "West Lake sunsets, bun cha, and learning Mandarin. Say hi if you're visiting Hanoi!", true, "Chào bạn! Hồ Tây chiều nay đẹp lắm nè.", 12, "https://images.unsplash.com/photo-1519699047748-de8e457a634e?auto=format&fit=crop&w=600&q=80", 12, 20},
            {"halinh@demo.com", "FREE", null, null, "halinh_ba_dinh", "Hà Linh", LocalDate.of(1997, 8, 17), "FEMALE", "MALE", "LOCAL", "Hanoi", "Ba Dinh", 166, 52, "Master", false, "vi,en", "UX Researcher", "Calm energy, book lover, jazz bars in Old Quarter. Looking for genuine connection.", false, null, 0, "https://images.unsplash.com/photo-1531123897727-8f129e1688ce?auto=format&fit=crop&w=600&q=80", 18, 28},
            {"kimngan@demo.com", "VIP", now.plusDays(45), null, "kimngan_dn", "Kim Ngân", LocalDate.of(1999, 11, 30), "FEMALE", "MALE", "VIET_KIEU", "Da Nang", "Son Tra", 170, 54, "Bachelor", false, "en,vi", "Remote Product Designer", "Moved back to Da Nang from Toronto. Morning ocean swims and sunset motorbike rides.", true, "Hey from Da Nang! Love meeting remote workers and travelers.", 15, "https://images.unsplash.com/photo-1502823403499-6ccfcf4fb453?auto=format&fit=crop&w=600&q=80", 24, 36},
            {"thuytien@demo.com", "FREE", null, null, "thuytien_haichau", "Thủy Tiên", LocalDate.of(2003, 4, 2), "FEMALE", "MALE", "LOCAL", "Da Nang", "Hai Chau", 160, 45, "Bachelor", false, "vi,en,ko", "Barista & Roaster", "Running a small specialty coffee bar near Han River. Come try our coconut espresso!", true, null, 0, "https://images.unsplash.com/photo-1508214751196-bcfd4ca60f91?auto=format&fit=crop&w=600&q=80", 35, 45},
            {"diemmy@demo.com", "FREE", null, null, "diemmy_d2", "Diễm My", LocalDate.of(1995, 12, 11), "FEMALE", "MALE", "LOCAL", "Ho Chi Minh City", "Thao Dien (D2)", 167, 53, "Master", true, "vi,en", "Event Producer", "Love wine tasting, rooftop dinners, and weekend beach trips to Ho Tram.", true, "Xin chào! Glad to connect with respectful gentlemen.", 9, "https://images.unsplash.com/photo-1524638431109-93d95c968f03?auto=format&fit=crop&w=600&q=80", 48, 60},
            {"khanhvan@demo.com", "FREE", null, null, "khanhvan_q10", "Khánh Vân", LocalDate.of(2001, 6, 18), "FEMALE", "MALE", "LOCAL", "Ho Chi Minh City", "District 10", 162, 47, "Bachelor", false, "vi,zh", "E-commerce Manager", "会说一点中文！喜欢美食探店、看电影和去富国岛度假。", true, null, 0, "https://images.unsplash.com/photo-1514315384763-ba401779410f?auto=format&fit=crop&w=600&q=80", 65, 78},
            {"nhuquynh@demo.com", "FREE", null, null, "nhuquynh_hn", "Như Quỳnh", LocalDate.of(1998, 2, 27), "FEMALE", "MALE", "LOCAL", "Hanoi", "Hoan Kiem", 165, 49, "Bachelor", false, "vi,en,ko", "Flight Attendant", "Based in Hanoi, flying across Asia. Always excited to swap travel stories over pho.", true, "Hi there! Tell me your favorite city in Asia.", 11, "https://images.unsplash.com/photo-1496440737103-cd596325d314?auto=format&fit=crop&w=600&q=80", 85, 96},
            {"maiphuong@demo.com", "FREE", null, null, "maiphuong_dn", "Mai Phương", LocalDate.of(1994, 9, 4), "FEMALE", "MALE", "LOCAL", "Da Nang", "My Khe Beach", 164, 51, "Master", true, "vi,en", "English Teacher", "Calm coastal life in Da Nang. Enjoy cooking Vietnamese dishes and cycling to Hoi An.", false, null, 0, "https://images.unsplash.com/photo-1509967419530-da38b4704bc6?auto=format&fit=crop&w=600&q=80", 110, 120},
            {"huyenmy@demo.com", "VIP", now.plusDays(30), null, "huyenmy_saigon", "Huyền My", LocalDate.of(2000, 7, 7), "FEMALE", "MALE", "LOCAL", "Ho Chi Minh City", "District 1", 169, 50, "Bachelor", false, "vi,en,zh", "Fashion Buyer", "Splitting time between Saigon and Bangkok. Looking for someone ambitious with a great sense of humor.", true, "Hey! Love coffee chats and rooftop sunsets in D1.", 14, "https://images.unsplash.com/photo-1504439904031-93ded9f93e4e?auto=format&fit=crop&w=600&q=80", 140, 150},
            {"thanhtruc@demo.com", "FREE", null, null, "thanhtruc_d4", "Thanh Trúc", LocalDate.of(2002, 10, 19), "FEMALE", "MALE", "LOCAL", "Ho Chi Minh City", "District 4", 159, 44, "High School", false, "vi,en", "Pastry Chef", "Baking croissants by morning, exploring Saigon street food by night.", false, null, 0, "https://images.unsplash.com/photo-1521146764736-56c929d59c83?auto=format&fit=crop&w=600&q=80", 175, 180},
            {"minhkhoa@demo.com", "FREE", null, null, "minhkhoa_d2", "Minh Khoa", LocalDate.of(1993, 4, 12), "MALE", "FEMALE", "LOCAL", "Ho Chi Minh City", "Thao Dien (D2)", 178, 72, "Master", false, "vi,en", "Startup Founder", "Building fintech in HCMC. Running along the Saigon river and cooking on Sundays.", true, null, 0, "https://images.unsplash.com/photo-1506794778202-cad84cf45f1d?auto=format&fit=crop&w=600&q=80", 210, 216},
            {"daniel_sg@demo.com", "VIP", now.plusDays(75), null, "daniel_expat", "Daniel", LocalDate.of(1990, 8, 25), "MALE", "FEMALE", "EXPAT", "Ho Chi Minh City", "District 1", 182, 79, "Master", false, "en,zh", "Tech Director", "Based in Saigon for 2 years. Enjoy diving in Nha Trang, jazz lounges, and genuine dating.", true, "Hi! Living in HCMC full time and always down for good coffee.", 12, "https://images.unsplash.com/photo-1519085360753-af0119f7cbe7?auto=format&fit=crop&w=600&q=80", 260, 250},
            {"junho_kr@demo.com", "FREE", null, null, "junho_hanoi", "Junho Park", LocalDate.of(1992, 11, 3), "MALE", "FEMALE", "EXPAT", "Hanoi", "Cau Giay", 179, 74, "Bachelor", false, "ko,en,vi", "Operations Lead", "하노이 주재원입니다. 주말에는 호떠이 카페 투어와 골프를 즐겨요.", true, null, 0, "https://images.unsplash.com/photo-1504257432389-52343af06ae3?auto=format&fit=crop&w=600&q=80", 320, 290},
            {"thuyduong@demo.com", "FREE", null, null, "thuyduong_hn", "Thùy Dương", LocalDate.of(1999, 5, 16), "FEMALE", "MALE", "LOCAL", "Hanoi", "Dong Da", 163, 48, "Bachelor", false, "vi,en", "Dentist", "Gentle smile, busy weekdays, relaxed cafe weekends. No games, please.", true, "Chào bạn! Rất vui nếu được trò chuyện chân thành.", 10, "https://images.unsplash.com/photo-1488716820095-cbe80883c496?auto=format&fit=crop&w=600&q=80", 400, 340},
            {"ngoclinh@demo.com", "FREE", null, null, "ngoclinh_dn", "Ngọc Linh", LocalDate.of(2001, 1, 29), "FEMALE", "MALE", "LOCAL", "Da Nang", "An Thuong", 165, 49, "Bachelor", false, "vi,en,zh", "Travel Planner", "Designing boutique trips across Central Vietnam. Happy to show you hidden beaches!", true, null, 0, "https://images.unsplash.com/photo-1517365830460-955ce3ccd263?auto=format&fit=crop&w=600&q=80", 490, 400},
            {"phuonganh@demo.com", "FREE", null, null, "phuonganh_q7", "Phương Anh", LocalDate.of(1997, 3, 8), "FEMALE", "MALE", "VIET_KIEU", "Ho Chi Minh City", "Phu My Hung (D7)", 166, 51, "Master", false, "en,vi,ko", "Clinical Pharmacist", "Grew up in Sydney, now exploring my roots in Saigon. Pilates, dogs, and spicy bun bo Hue.", true, "Hey there! Big fan of iced matcha and good banter.", 13, "https://images.unsplash.com/photo-1526510747491-58f928ec870f?auto=format&fit=crop&w=600&q=80", 580, 480}
        };

        for (Object[] row : extraProfiles) {
            String email = (String) row[0];
            if (userRepository.existsByEmailIgnoreCase(email)) {
                continue;
            }
            int minsAgoOnline = (Integer) row[23];
            int hoursAgoCreated = (Integer) row[24];
            seedMemberWithTimestamps(
                    email, demoPass, "USER", (String) row[1],
                    (LocalDateTime) row[2], (LocalDateTime) row[3],
                    (String) row[4], (String) row[5], (LocalDate) row[6],
                    (String) row[7], (String) row[8], (String) row[9],
                    (String) row[10], (String) row[11],
                    (Integer) row[12], (Integer) row[13], (String) row[14], (Boolean) row[15],
                    (String) row[16], (String) row[17], (String) row[18],
                    (Boolean) row[19], (String) row[20], (Integer) row[21], (String) row[22],
                    now.minusMinutes(minsAgoOnline),
                    now.minusHours(hoursAgoCreated)
            );
        }

        seedMultiPhotoGalleries();
        seedDefaultHometownCities();
    }

    private void seedDefaultHometownCities() {
        Map<String, String> hometowns = Map.of(
                "expat@demo.com", "中国",
                "vip@demo.com", "中国",
                "linh@demo.com", "越南",
                "thao@demo.com", "越南",
                "mai@demo.com", "越南",
                "ngoc@demo.com", "越南",
                "huong@demo.com", "越南",
                "my@demo.com", "越南"
        );
        for (var entry : hometowns.entrySet()) {
            userRepository.findByEmailIgnoreCase(entry.getKey()).ifPresent(u ->
                    profileRepository.findById(u.getId()).ifPresent(p -> {
                        if (p.getHometownCity() == null || p.getHometownCity().isBlank()) {
                            p.setHometownCity(entry.getValue());
                            profileRepository.save(p);
                        }
                    })
            );
        }
    }

    private void seedMultiPhotoGalleries() {
        String[][] galleries = new String[][] {
            {"linh@demo.com",
                "https://images.unsplash.com/photo-1515886657613-9f3515b0c78f?auto=format&fit=crop&w=600&q=80",
                "https://images.unsplash.com/photo-1495474472287-4d71bcdd2085?auto=format&fit=crop&w=600&q=80",
                "https://images.unsplash.com/photo-1524504388940-b1c1722653e1?auto=format&fit=crop&w=600&q=80",
                "https://images.unsplash.com/photo-1529626455594-4ff0802cfb7e?auto=format&fit=crop&w=600&q=80",
                "https://images.unsplash.com/photo-1517841905240-472988babdf9?auto=format&fit=crop&w=600&q=80"},
            {"thao@demo.com",
                "https://images.unsplash.com/photo-1517841905240-472988babdf9?auto=format&fit=crop&w=600&q=80",
                "https://images.unsplash.com/photo-1509042239860-f550ce710b93?auto=format&fit=crop&w=600&q=80",
                "https://images.unsplash.com/photo-1534528741775-53994a69daeb?auto=format&fit=crop&w=600&q=80",
                "https://images.unsplash.com/photo-1529139574466-a303027c1d8b?auto=format&fit=crop&w=600&q=80",
                "https://images.unsplash.com/photo-1488426862026-3ee34a7d66df?auto=format&fit=crop&w=600&q=80"},
            {"mai@demo.com",
                "https://images.unsplash.com/photo-1524502397800-2eeaad7c3fe5?auto=format&fit=crop&w=600&q=80",
                "https://images.unsplash.com/photo-1507525428034-b723cf961d3e?auto=format&fit=crop&w=600&q=80",
                "https://images.unsplash.com/photo-1519699047748-de8e457a634e?auto=format&fit=crop&w=600&q=80",
                "https://images.unsplash.com/photo-1502823403499-6ccfcf4fb453?auto=format&fit=crop&w=600&q=80",
                "https://images.unsplash.com/photo-1487412720507-e7ab37603c6f?auto=format&fit=crop&w=600&q=80"},
            {"ngoc@demo.com",
                "https://images.unsplash.com/photo-1529139574466-a303027c1d8b?auto=format&fit=crop&w=600&q=80",
                "https://images.unsplash.com/photo-1513364776144-60967b0f800f?auto=format&fit=crop&w=600&q=80",
                "https://images.unsplash.com/photo-1515886657613-9f3515b0c78f?auto=format&fit=crop&w=600&q=80",
                "https://images.unsplash.com/photo-1504439904031-93ded9f93e4e?auto=format&fit=crop&w=600&q=80",
                "https://images.unsplash.com/photo-1508214751196-bcfd4ca60f91?auto=format&fit=crop&w=600&q=80"},
            {"huong@demo.com",
                "https://images.unsplash.com/photo-1487412720507-e7ab37603c6f?auto=format&fit=crop&w=600&q=80",
                "https://images.unsplash.com/photo-1524638431109-93d95c968f03?auto=format&fit=crop&w=600&q=80",
                "https://images.unsplash.com/photo-1495474472287-4d71bcdd2085?auto=format&fit=crop&w=600&q=80"},
            {"my@demo.com",
                "https://images.unsplash.com/photo-1502823403499-6ccfcf4fb453?auto=format&fit=crop&w=600&q=80",
                "https://images.unsplash.com/photo-1507525428034-b723cf961d3e?auto=format&fit=crop&w=600&q=80",
                "https://images.unsplash.com/photo-1524504388940-b1c1722653e1?auto=format&fit=crop&w=600&q=80"},
            {"minhanh@demo.com",
                "https://images.unsplash.com/photo-1519699047748-de8e457a634e?auto=format&fit=crop&w=600&q=80",
                "https://images.unsplash.com/photo-1529626455594-4ff0802cfb7e?auto=format&fit=crop&w=600&q=80"},
            {"lanphuong@demo.com",
                "https://images.unsplash.com/photo-1504439904031-93ded9f93e4e?auto=format&fit=crop&w=600&q=80",
                "https://images.unsplash.com/photo-1495474472287-4d71bcdd2085?auto=format&fit=crop&w=600&q=80"},
            {"tramy@demo.com",
                "https://images.unsplash.com/photo-1508214751196-bcfd4ca60f91?auto=format&fit=crop&w=600&q=80"},
            {"kimngan@demo.com",
                "https://images.unsplash.com/photo-1524638431109-93d95c968f03?auto=format&fit=crop&w=600&q=80"}
        };

        for (String[] entry : galleries) {
            userRepository.findByEmailIgnoreCase(entry[0]).ifPresent(user -> {
                var existingUrls = photoRepository.findByUserIdOrderByPrimaryPhotoDescCreatedAtAsc(user.getId())
                        .stream().map(UserPhoto::getUrl).collect(java.util.stream.Collectors.toSet());
                for (int i = 1; i < entry.length; i++) {
                    if (existingUrls.contains(entry[i])) continue;
                    UserPhoto extra = new UserPhoto();
                    extra.setUserId(user.getId());
                    extra.setUrl(entry[i]);
                    extra.setMediaType("IMAGE");
                    extra.setPrimaryPhoto(false);
                    extra.setModerationStatus("APPROVED");
                    photoRepository.save(extra);
                }
            });
        }
    }

    private User seedMember(
            String email, String passwordHash, String role, String tier,
            LocalDateTime vipExp, LocalDateTime boostExp,
            String username, String nickname, LocalDate dob, String gender, String seeking, String identityTag,
            String city, String district, int height, int weight, String edu, String langs, String job,
            String bio, boolean verified, String voiceText, int voiceSec, String avatarUrl) {
        LocalDateTime now = LocalDateTime.now().withNano(0);
        return seedMemberWithTimestamps(
                email, passwordHash, role, tier, vipExp, boostExp,
                username, nickname, dob, gender, seeking, identityTag,
                city, district, height, weight, edu, false, langs, job,
                bio, verified, voiceText, voiceSec, avatarUrl,
                now.minusMinutes((int) (Math.random() * 10)),
                now.minusDays(2)
        );
    }

    private User seedMemberWithTimestamps(
            String email, String passwordHash, String role, String tier,
            LocalDateTime vipExp, LocalDateTime boostExp,
            String username, String nickname, LocalDate dob, String gender, String seeking, String identityTag,
            String city, String district, int height, int weight, String edu, boolean hasChildren, String langs, String job,
            String bio, boolean verified, String voiceText, int voiceSec, String avatarUrl,
            LocalDateTime lastOnlineAt, LocalDateTime createdAt) {

        User u = new User();
        u.setEmail(email);
        u.setPasswordHash(passwordHash);
        u.setRole(role);
        u.setStatus("ACTIVE");
        u.setTier(tier);
        u.setVipExpiresAt(vipExp);
        u.setBoostExpiresAt(boostExp);
        u.setLastOnlineAt(lastOnlineAt);
        u.setCreatedAt(createdAt);
        u = userRepository.save(u);

        UserProfile p = new UserProfile();
        p.setUser(u);
        p.setUsername(username);
        p.setNickname(nickname);
        p.setBirthDate(dob);
        p.setGender(gender);
        p.setSeeking(seeking);
        p.setIdentityTag(identityTag);
        p.setCity(city);
        p.setDistrict(district);
        p.setHeightCm(height);
        p.setWeightKg(weight);
        p.setEducation(edu);
        p.setHasChildren(hasChildren);
        p.setLanguages(langs);
        p.setOccupation(job);
        p.setBio(bio);
        p.setFaceVerified(verified);
        p.setVoiceIntroText(voiceText);
        p.setVoiceDurationSec(voiceSec);
        p.setAvatarUrl(avatarUrl);
        profileRepository.save(p);

        UserPhoto photo = new UserPhoto();
        photo.setUserId(u.getId());
        photo.setUrl(avatarUrl);
        photo.setPrimaryPhoto(true);
        photo.setModerationStatus("APPROVED");
        photoRepository.save(photo);

        return u;
    }

    private void seedInteraction(Long actorId, Long targetId, String type) {
        UserInteraction ui = new UserInteraction();
        ui.setActorId(actorId);
        ui.setTargetId(targetId);
        ui.setInteractionType(type);
        if ("INTEREST".equals(type)) {
            ui.setExpiresAt(LocalDateTime.now().plusDays(14));
        }
        interactionRepository.save(ui);
    }
}
