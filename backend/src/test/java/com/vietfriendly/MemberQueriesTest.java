package com.vietfriendly;

import com.vietfriendly.dto.BrowseCursorResponseDto;
import com.vietfriendly.controller.AdminController;
import com.vietfriendly.dto.AuthDtos;
import com.vietfriendly.dto.ProfileAndBillingDtos;
import com.vietfriendly.dto.ChatDtos;
import com.vietfriendly.dto.MemberCardDto;
import com.vietfriendly.exception.BusinessException;
import com.vietfriendly.ws.ChatEvent;
import com.vietfriendly.entity.*;
import com.vietfriendly.repository.*;
import com.vietfriendly.service.*;
import jakarta.persistence.EntityManager;
import org.hibernate.SessionFactory;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.orm.jpa.DataJpaTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.context.annotation.Import;
import org.springframework.security.crypto.password.PasswordEncoder;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import org.springframework.test.context.event.ApplicationEvents;
import org.springframework.test.context.event.RecordApplicationEvents;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@DataJpaTest(showSql = false, properties = {
        "spring.flyway.enabled=false",
        "spring.jpa.hibernate.ddl-auto=create-drop",
        "spring.jpa.properties.hibernate.dialect=org.hibernate.dialect.H2Dialect",
        "spring.jpa.properties.hibernate.generate_statistics=true",
        "logging.level.org.hibernate.engine.internal.StatisticalLoggingSessionEventListener=OFF"
})
@RecordApplicationEvents
@Import({DiscoveryService.class, DtoMapperService.class, InteractionAndListService.class, ChatService.class,
        com.vietfriendly.service.chat.MysqlChatMessageStore.class,
        VietnamRiskEngineService.class, SystemRuleService.class, AdminController.class,
        BillingAndProfileService.class, MediaStorageService.class,
        AuthService.class, SocialAccountService.class, com.vietfriendly.security.JwtTokenProvider.class})
class MemberQueriesTest {
    @Autowired EntityManager em;
    @Autowired AuthService authService;
    @Autowired AdminController admin;
    @Autowired BillingAndProfileService billingAndProfile;
    @Autowired ChatService chat;
    @Autowired ApplicationEvents events;
    @Autowired DiscoveryService discovery;
    @Autowired InteractionAndListService lists;
    @Autowired MessageRepository messages;
    @Autowired SocialAccountService social;
    @MockBean RedisCooldownAndPresenceService presence;
    @MockBean PasswordEncoder passwordEncoder;

    private final LocalDateTime now = LocalDateTime.now().withNano(0);

    @BeforeEach
    void setupPresenceDefaults() {
        org.mockito.Mockito.when(presence.tryAcquireSendLock(
                org.mockito.ArgumentMatchers.any(), org.mockito.ArgumentMatchers.any())).thenReturn(true);
        org.mockito.Mockito.when(presence.getOrLoadFreeSentCount(
                org.mockito.ArgumentMatchers.any(), org.mockito.ArgumentMatchers.any(), org.mockito.ArgumentMatchers.any()))
                .thenAnswer(inv -> ((java.util.function.LongSupplier) inv.getArgument(2)).getAsLong());
        org.mockito.Mockito.when(presence.getOrLoadBrowseCount(
                org.mockito.ArgumentMatchers.any(), org.mockito.ArgumentMatchers.any()))
                .thenAnswer(inv -> ((java.util.function.LongSupplier) inv.getArgument(1)).getAsLong());
    }

    @Test
    void returningProviderUserIsIdentifiedBySubjectAndBansStillApply() {
        var first = new SocialProviderClient.Identity("apple", "a".repeat(64), "first@privaterelay.appleid.com", null);
        org.mockito.Mockito.when(passwordEncoder.encode(org.mockito.ArgumentMatchers.anyString())).thenReturn("encoded");
        var request = new com.vietfriendly.dto.SocialDtos.Register("ticket", "appleuser", "Minh", "1995-04-10",
                "FEMALE", "MALE", "ALL", "LOCAL", "Hanoi", "越南", "");
        assertThat(social.login(first)).isEmpty();
        var response = social.register(first, request);
        assertThat(response.token()).isNotBlank();
        assertThat(response.user().email()).isEqualTo(first.email());
        var returning = new SocialProviderClient.Identity("apple", first.subjectHash(), null, null);
        assertThat(social.login(returning).orElseThrow().user().id()).isEqualTo(response.user().id());
        em.find(User.class, response.user().id()).setStatus("BANNED");
        assertThatThrownBy(() -> social.login(returning)).isInstanceOf(BusinessException.class);
    }

    @Test
    void socialLoginNeedsExplicitPasswordConfirmationToLinkAnExistingEmail() {
        var user = member("existing");
        var identity = new SocialProviderClient.Identity("google", "b".repeat(64), user.getEmail(), "Test");
        assertThat(social.login(identity)).isEmpty();
        assertThat(social.needsLink(identity)).isTrue();
        assertThatThrownBy(() -> social.link(identity, "wrong")).isInstanceOf(BusinessException.class);
        assertThat(social.login(identity)).isEmpty();
        org.mockito.Mockito.when(passwordEncoder.matches("correct", "unused")).thenReturn(true);
        assertThat(social.link(identity, "correct").user().id()).isEqualTo(user.getId());
        user.setRole("ADMIN");
        assertThatThrownBy(() -> social.login(identity)).isInstanceOf(BusinessException.class);
    }

    @Test
    void socialRegistrationRejectsMissingEmailAndUnderageProfiles() {
        var noEmail = new SocialProviderClient.Identity("apple", "c".repeat(64), null, null);
        assertThatThrownBy(() -> social.needsLink(noEmail)).isInstanceOf(BusinessException.class);
        var young = new com.vietfriendly.dto.SocialDtos.Register("ticket", "young", "Mai",
                LocalDate.now().minusYears(17).toString(), "FEMALE", null, null, null, null, null, null);
        var google = new SocialProviderClient.Identity("google", "d".repeat(64), "young@example.org", "Mai");
        assertThatThrownBy(() -> social.register(google, young))
                .isInstanceOf(BusinessException.class).extracting("code").isEqualTo("UNDERAGE_BLOCKED");
    }

    private User member(String name) {
        return member(name, now, now);
    }

    private User member(String name, LocalDateTime lastOnlineAt, LocalDateTime createdAt) {
        User u = new User();
        u.setEmail(name + "@demo.com");
        u.setPasswordHash("unused");
        u.setLastOnlineAt(lastOnlineAt);
        u.setCreatedAt(createdAt);
        em.persist(u);
        UserProfile p = new UserProfile();
        p.setUser(u);
        p.setNickname(name);
        p.setUsername(name);
        p.setBirthDate(LocalDate.of(1995, 1, 2));
        em.persist(p);
        return u;
    }

    private void action(User from, User to, String type) {
        UserInteraction value = new UserInteraction();
        value.setActorId(from.getId());
        value.setTargetId(to.getId());
        value.setInteractionType(type);
        em.persist(value);
    }

    private List<MemberCardDto> page(User viewer, int index, int size, boolean online) {
        return discovery.searchMembersPaged(viewer.getId(), null, null, null, null, null,
                online, false, false, null, null, index, size).content();
    }

    @Test
    void settingsArePrivateAndPartialUpdatesRetainMessagePreferences() {
        User viewer = member("one");
        User other = member("two");
        billingAndProfile.updateSettings(viewer.getId(),
                new ProfileAndBillingDtos.SettingsRequest(true, false, false, null));
        billingAndProfile.updateSettings(viewer.getId(),
                new ProfileAndBillingDtos.SettingsRequest(null, null, null, 4));
        em.flush();
        em.clear();

        var me = authService.getCurrentUser(viewer.getId());
        assertThat(me.messageAlerts()).isTrue();
        assertThat(me.showUnreadBadge()).isFalse();
        assertThat(me.showMessagePreview()).isFalse();
        assertThat(me.appRating()).isEqualTo(4);
        var defaults = authService.getCurrentUser(other.getId());
        assertThat(defaults.messageAlerts()).isFalse();
        assertThat(defaults.showUnreadBadge()).isTrue();
        assertThat(defaults.showMessagePreview()).isTrue();
        assertThat(defaults.appRating()).isNull();
    }

    @Test
    void passwordChangeRequiresTheExistingPassword() {
        User viewer = member("owner");
        org.mockito.Mockito.when(passwordEncoder.matches("current", "unused")).thenReturn(true);
        org.mockito.Mockito.when(passwordEncoder.encode("updated")).thenReturn("encoded");
        assertThatThrownBy(() -> authService.changePassword(viewer.getId(),
                new AuthDtos.PasswordChangeRequest("incorrect", "updated")))
                .isInstanceOf(BusinessException.class).extracting("code").isEqualTo("PASSWORD_MISMATCH");
        assertThat(viewer.getPasswordHash()).isEqualTo("unused");
        authService.changePassword(viewer.getId(), new AuthDtos.PasswordChangeRequest("current", "updated"));
        em.flush();
        em.clear();
        assertThat(em.find(User.class, viewer.getId()).getPasswordHash()).isEqualTo("encoded");
    }

    @Test
    void ranksAcrossPagesAndHonorsExpiryStealthAndBlocks() {
        User viewer = member("viewer");
        User expired = member("expired");
        expired.setTier("VIP");
        expired.setVipExpiresAt(now.minusDays(1));
        expired.setBoostExpiresAt(now.minusDays(2));
        expired.setStealthOnline(true);
        member("tie");
        User trial = member("trial");
        trial.setTier("TRIAL");
        trial.setStealthOnline(true);
        member("boost").setBoostExpiresAt(now.plusMinutes(3));
        action(viewer, member("blocked"), "BLOCK");
        action(viewer, expired, "HIDE_PLAY");
        member("admin").setRole("ADMIN");
        member("banned").setStatus("BANNED");
        em.flush();
        em.clear();
        assertThat(page(viewer, 0, 2, false)).extracting(MemberCardDto::username).containsExactly("boost", "trial");
        assertThat(page(viewer, 1, 2, false)).extracting(MemberCardDto::username).containsExactly("expired", "tie");
        assertThat(page(viewer, 0, 10, true)).extracting(MemberCardDto::username).containsExactly("boost", "expired", "tie");
        assertThat(discovery.getPlayDeck(viewer.getId(), null)).extracting(MemberCardDto::username)
                .containsExactly("boost", "trial", "tie");
    }

    @Test
    void batchesMemberDataAndKeepsPrivateNotesAndLockedCardsSeparate() {
        User viewer = member("viewer");
        User other = member("other");
        action(viewer, other, "FAVORITE");
        action(other, viewer, "VISIT");
        for (int i = 0; i < 10; i++) member("test" + i);
        lists.savePrivateNote(viewer.getId(), other.getId(), "my note");
        lists.savePrivateNote(other.getId(), viewer.getId(), "their note");
        em.flush();
        em.clear();
        var stats = em.getEntityManagerFactory().unwrap(SessionFactory.class).getStatistics();
        stats.clear();
        var cards = page(viewer, 0, 12, false);
        assertThat(cards).hasSize(11);
        assertThat(stats.getPrepareStatementCount()).isLessThanOrEqualTo(6);
        assertThat(cards.get(0).isFavorited()).isTrue();
        assertThat(cards.get(0).privateNote()).isEqualTo("my note");
        var result = lists.getRelationshipLists(viewer.getId());
        var locked = (MemberCardDto) ((List<?>) result.get("visitors")).get(0);
        assertThat(locked.isLockedBlur()).isTrue();
        assertThat(locked.privateNote()).isEmpty();
        assertThat(locked.avatarUrl()).isNull();
        var favorite = (MemberCardDto) ((List<?>) result.get("favorites")).get(0);
        assertThat(favorite.privateNote()).isEqualTo("my note");
    }

    @Test
    void countsAndMarksOnlyTheSelectedUsersIncomingMessages() {
        for (long[] pair : new long[][]{{1, 2}, {1, 2}, {2, 1}, {3, 2}}) {
            Message m = new Message();
            m.setSenderId(pair[0]);
            m.setReceiverId(pair[1]);
            m.setConversationId(Math.max(pair[0], pair[1]));
            m.setContent("demo");
            em.persist(m);
        }
        em.flush();
        em.clear();
        assertThat(messages.unreadCounts(2L)).containsExactlyInAnyOrder(
                new MessageRepository.UnreadCount(2L, 2), new MessageRepository.UnreadCount(3L, 1));
        assertThat(messages.markRead(2L, 2L, now)).isEqualTo(2);
        assertThat(messages.markRead(2L, 2L, now)).isZero();
        assertThat(messages.countByReceiverIdAndReadAtIsNull(2L)).isOne();
        assertThat(messages.countByReceiverIdAndReadAtIsNull(1L)).isOne();
    }

    @Test
    void chatInboxTracksUnreadAndIssuesOneVipReadReceipt() {
        var sender = member("sender");
        sender.setTier("VIP");
        var recipient = member("recipient");
        em.flush();
        chat.sendMessage(sender.getId(), new ChatDtos.SendMessageRequest(recipient.getId(), "Hi there!", null));
        em.flush();
        em.clear();
        assertThat(chat.listInbox(recipient.getId()).get(0).unreadCount()).isOne();
        assertThat(chat.getConversationMessages(recipient.getId(), sender.getId())).hasSize(1);
        chat.getConversationMessages(recipient.getId(), sender.getId());
        assertThat(chat.listInbox(recipient.getId()).get(0).unreadCount()).isZero();
        assertThat(events.stream(ChatEvent.class).map(e -> e.payload().get("type")).toList())
                .containsExactly("NEW_MESSAGE", "MESSAGES_READ");
    }

    @Test
    void aggregateCountsExcludeAdminAndMalformedActionsNeverBan() {
        var target = member("regular");
        member("expired").setTier("FREE");
        member("paid").setTier("VIP");
        member("admin").setRole("ADMIN");
        var report = new ModerationReport();
        report.setCategory("SPAM");
        report.setReportedUserId(target.getId());
        em.persist(report);
        em.flush();
        var dashboard = admin.getDashboard();
        var metrics = (Map<?, ?>) dashboard.get("metrics");
        assertThat(metrics.get("totalMembers")).isEqualTo(3L);
        assertThat(metrics.get("vipMembers")).isEqualTo(1L);
        assertThatThrownBy(() -> admin.resolveReport(report.getId(), Map.of()))
                .isInstanceOf(BusinessException.class);
        assertThat(target.getStatus()).isEqualTo("ACTIVE");
        admin.resolveReport(report.getId(), Map.of("action", "DISMISS"));
        assertThatThrownBy(() -> admin.resolveReport(report.getId(), Map.of("action", "BAN")))
                .isInstanceOf(BusinessException.class);
        assertThat(target.getStatus()).isEqualTo("ACTIVE");
    }

    private BrowseCursorResponseDto nearby(User viewer, Integer radius, int page) {
        return discovery.browseMembersCursor(
                viewer == null ? null : viewer.getId(), "nearby", null, null, null, page, radius,
                null, null, null, null, null, null,
                null, null, null, null, null,
                false, false, false, null, null, 2);
    }

    @Test
    void nearbyFiltersBeforePagingAndHidesUnsharedExpiredAndBlockedMembers() {
        User viewer = member("origin");
        long time = System.currentTimeMillis();
        viewer.setNearby(new NearbyLocation(540, 5330, time));
        member("far").setNearby(new NearbyLocation(544, 5330, time));
        member("near").setNearby(new NearbyLocation(540, 5332, time));
        member("closest").setNearby(new NearbyLocation(540, 5330, time));
        member("off");
        member("expired").setNearby(new NearbyLocation(540, 5330, time - 90000000));
        User blocked = member("blocked");
        blocked.setNearby(new NearbyLocation(540, 5330, time));
        action(viewer, blocked, "BLOCK");
        User hidden = member("hidden");
        hidden.setNearby(new NearbyLocation(540, 5330, time));
        action(hidden, viewer, "BLOCK");
        em.flush();
        em.clear();

        var first = nearby(viewer, null, 1);
        assertThat(first.totalElements()).isEqualTo(3);
        assertThat(first.hasNext()).isTrue();
        assertThat(first.content()).extracting(MemberCardDto::username).containsExactly("closest", "near");
        assertThat(first.content()).extracting(MemberCardDto::distanceKm).containsExactly(3, 5);
        assertThat(nearby(viewer, 10, 2).content()).extracting(MemberCardDto::distanceKm).containsExactly(9);
        assertThat(nearby(viewer, 5, 1).totalElements()).isEqualTo(2);
        assertThat(discovery.getMemberDetailAndRecordVisit(hidden.getId(), viewer.getId()).distanceKm()).isNull();
        assertThatThrownBy(() -> nearby(viewer, 1, 1)).isInstanceOf(BusinessException.class)
                .extracting("code").isEqualTo("INVALID_DISTANCE");
        billingAndProfile.clearExpiredLocations();
        em.clear();
        assertThat(((Number) em.createNativeQuery("select count(*) from users where nearby_until is not null")
                .getSingleResult()).longValue()).isEqualTo(6);
    }

    @Test
    void nearbyRequiresBothMembersToOptInAndStopsImmediatelyOnWithdrawal() {
        User viewer = member("viewer");
        User target = member("target");
        target.setNearby(new NearbyLocation(542, 5330, System.currentTimeMillis()));
        assertThatThrownBy(() -> nearby(null, 5, 1)).isInstanceOf(BusinessException.class)
                .extracting("code").isEqualTo("LOGIN_REQUIRED");
        assertThatThrownBy(() -> nearby(viewer, 5, 1)).isInstanceOf(BusinessException.class)
                .extracting("code").isEqualTo("NEARBY_DISABLED");
        assertThat(discovery.getMemberDetailAndRecordVisit(target.getId(), null).distanceKm()).isNull();
        assertThat(page(viewer, 0, 10, false).get(0).distanceKm()).isNull();
        var shared = billingAndProfile.updateNearby(viewer.getId(),
                new com.vietfriendly.dto.ProfileAndBillingDtos.NearbyRequest(540, 5330));
        assertThat(shared.nearbyUntil()).isGreaterThan(System.currentTimeMillis());
        assertThat(page(viewer, 0, 10, false).get(0).distanceKm()).isEqualTo(5);
        assertThat(discovery.getMemberDetailAndRecordVisit(target.getId(), viewer.getId()).distanceKm()).isEqualTo(5);
        assertThat(billingAndProfile.updateNearby(viewer.getId(), null).nearbyUntil()).isNull();
        em.flush();
        em.clear();
        assertThat(nearby(target, null, 1).totalElements()).isZero();
        assertThat(page(viewer, 0, 10, false).get(0).distanceKm()).isNull();
    }

    @Test
    void numberedBrowseCanJumpDirectlyAcrossTiedTimestampsAndClampToFilteredPages() {
        User viewer = member("viewer");
        for (int i = 1; i <= 5; i++) {
            User match = member("m" + i, now.minusMinutes(1), now.minusDays(i));
            em.find(UserProfile.class, match.getId()).setHasChildren(i == 3);
        }
        em.flush();
        em.clear();

        var first = numberedBrowse(viewer, "online", 1, null);
        assertThat(first.content()).extracting(MemberCardDto::username).containsExactly("m1", "m2");
        assertThat(first.totalElements()).isEqualTo(5);
        assertThat(first.hasPrev()).isFalse();
        assertThat(first.hasNext()).isTrue();

        var last = numberedBrowse(viewer, "online", 3, null);
        assertThat(last.content()).extracting(MemberCardDto::username).containsExactly("m5");
        assertThat(last.pageNumber()).isEqualTo(3);
        assertThat(last.hasPrev()).isTrue();
        assertThat(last.hasNext()).isFalse();
        assertThat(numberedBrowse(viewer, "online", 2, null).content())
                .extracting(MemberCardDto::username).containsExactly("m3", "m4");
        assertThat(numberedBrowse(viewer, "new", 2, null).content())
                .extracting(MemberCardDto::username).containsExactly("m3", "m4");

        var filtered = numberedBrowse(viewer, "popular", 3, true);
        assertThat(filtered.content()).extracting(MemberCardDto::username).containsExactly("m3");
        assertThat(filtered.totalElements()).isEqualTo(1);
        assertThat(filtered.pageNumber()).isEqualTo(1);
        assertThat(filtered.hasPrev()).isFalse();
    }

    private BrowseCursorResponseDto numberedBrowse(User viewer, String tab, int page, Boolean hasChildren) {
        return discovery.browseMembersCursor(
                viewer.getId(), tab, null, null, null, page, null,
                null, null, null, null, null, hasChildren,
                null, null, null, null, null,
                false, false, false, null, null, 2);
    }

    @Test
    void browseCursorPaginatesWithStarttimePrevtimesAndFilters() {
        User viewer = member("viewer");
        member("m1", now.minusMinutes(1), now.minusDays(5));
        User u2 = member("m2", now.minusMinutes(3), now.minusDays(4));
        User u3 = member("m3", now.minusMinutes(5), now.minusDays(3));
        member("m4", now.minusMinutes(5), now.minusDays(1)); // intentional same-second tie with m3
        member("m5", now.minusMinutes(9), now.minusHours(2));

        em.find(UserProfile.class, u2.getId()).setHasChildren(true);
        em.find(UserProfile.class, u2.getId()).setHeightCm(172);
        em.find(UserProfile.class, u3.getId()).setHeightCm(160);
        em.flush();
        em.clear();

        // Page 1 (size 2): m1, m2
        var p1 = discovery.browseMembersCursor(
                viewer.getId(), "online", null, null, null, null, null,
                null, null, null, null, null, null,
                null, null, null, null, null,
                false, false, false, null, null, 2);
        assertThat(p1.content()).extracting(MemberCardDto::username).containsExactly("m1", "m2");
        assertThat(p1.hasNext()).isTrue();
        assertThat(p1.hasPrev()).isFalse();
        assertThat(p1.pageNumber()).isEqualTo(1);

        // Page 2 using nextStarttime + prevtimes stack
        String prev2 = String.valueOf(p1.starttime());
        var p2 = discovery.browseMembersCursor(
                viewer.getId(), "online", p1.nextStarttime(), prev2, p1.nextStartId(), null, null,
                null, null, null, null, null, null,
                null, null, null, null, null,
                false, false, false, null, null, 2);
        assertThat(p2.content()).extracting(MemberCardDto::username).containsExactly("m3", "m4");
        assertThat(p2.hasNext()).isTrue();
        assertThat(p2.hasPrev()).isTrue();
        assertThat(p2.pageNumber()).isEqualTo(2);

        // Page 3
        String prev3 = prev2 + "," + p2.starttime();
        var p3 = discovery.browseMembersCursor(
                viewer.getId(), "online", p2.nextStarttime(), prev3, p2.nextStartId(), null, null,
                null, null, null, null, null, null,
                null, null, null, null, null,
                false, false, false, null, null, 2);
        assertThat(p3.content()).extracting(MemberCardDto::username).containsExactly("m5");
        assertThat(p3.hasNext()).isFalse();
        assertThat(p3.pageNumber()).isEqualTo(3);

        // New tab orders by createdAt DESC
        var newest = discovery.browseMembersCursor(
                viewer.getId(), "new", null, null, null, null, null,
                null, null, null, null, null, null,
                null, null, null, null, null,
                false, false, false, null, null, 3);
        assertThat(newest.content()).extracting(MemberCardDto::username).containsExactly("m5", "m4", "m3");

        // Free children filter works for free user
        var withKids = discovery.browseMembersCursor(
                viewer.getId(), "online", null, null, null, null, null,
                null, null, null, null, null, true,
                null, null, null, null, null,
                false, false, false, null, null, 10);
        assertThat(withKids.content()).extracting(MemberCardDto::username).containsExactly("m2");

        // Height filter requires VIP for free user
        assertThatThrownBy(() -> discovery.browseMembersCursor(
                viewer.getId(), "online", null, null, null, null, null,
                null, null, null, null, null, null,
                170, null, null, null, null,
                false, false, false, null, null, 10))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("VIP");
    }

    @Test
    void mutualRoundsOnlyIncrementsWhenSpeakersAlternate() {
        var alice = member("alice");
        var bob = member("bob");
        em.flush();

        var r1 = chat.sendMessage(alice.getId(), new ChatDtos.SendMessageRequest(bob.getId(), "Hi Bob!", null));
        assertThat(r1.conversation().mutualRounds()).isEqualTo(0);

        // Alice spamming consecutive messages must NOT increment mutualRounds
        var r2 = chat.sendMessage(alice.getId(), new ChatDtos.SendMessageRequest(bob.getId(), "Still there?", null));
        assertThat(r2.conversation().mutualRounds()).isEqualTo(0);

        // Bob replies -> speaker alternated -> increments to 1
        var r3 = chat.sendMessage(bob.getId(), new ChatDtos.SendMessageRequest(alice.getId(), "Hey Alice!", null));
        assertThat(r3.conversation().mutualRounds()).isEqualTo(1);

        // Bob sending again consecutively must NOT increment
        var r4 = chat.sendMessage(bob.getId(), new ChatDtos.SendMessageRequest(alice.getId(), "How are you?", null));
        assertThat(r4.conversation().mutualRounds()).isEqualTo(1);

        // Alice replies -> speaker alternated -> increments to 2
        var r5 = chat.sendMessage(alice.getId(), new ChatDtos.SendMessageRequest(bob.getId(), "Doing great!", null));
        assertThat(r5.conversation().mutualRounds()).isEqualTo(2);
    }

    @Test
    void managesAlbumPhotosUnblockAndAdminUnban() {
        var user = member("album_owner");
        var other = member("blocked_peer");
        em.find(UserProfile.class, user.getId()).setFaceVerified(true);
        em.flush();

        admin.updateRules(null, Map.of("freePhotoLimit", 4, "vipPhotoLimit", 25));
        var afterFirst = billingAndProfile.addPhoto(user.getId(),
                new com.vietfriendly.dto.ProfileAndBillingDtos.AddPhotoRequest("https://example.com/1.jpg", false));
        assertThat(afterFirst.photoLimit()).isEqualTo(4);
        assertThat(afterFirst.photos()).hasSize(1);
        assertThat(afterFirst.photos().get(0).isPrimary()).isTrue();

        // Cannot delete last remaining photo
        Long firstId = afterFirst.photos().get(0).id();
        assertThatThrownBy(() -> billingAndProfile.deletePhoto(user.getId(), firstId))
                .isInstanceOf(BusinessException.class);

        var afterSecond = billingAndProfile.addPhoto(user.getId(),
                new com.vietfriendly.dto.ProfileAndBillingDtos.AddPhotoRequest("https://example.com/intro.mp4", false));
        Long secondId = afterSecond.photos().get(1).id();
        assertThat(afterSecond.photos().get(1).mediaType()).isEqualTo("VIDEO");

        // Switching primary to video freezes blue tick and marks primaryMediaType as VIDEO
        var afterPrimary = billingAndProfile.setPrimaryPhoto(user.getId(), secondId);
        assertThat(afterPrimary.avatarUrl()).isEqualTo("https://example.com/intro.mp4");
        assertThat(afterPrimary.primaryMediaType()).isEqualTo("VIDEO");
        assertThat(afterPrimary.isFaceVerified()).isFalse();

        var afterDelete = billingAndProfile.deletePhoto(user.getId(), secondId);
        assertThat(afterDelete.photos()).hasSize(1);
        assertThat(afterDelete.avatarUrl()).isEqualTo("https://example.com/1.jpg");
        assertThat(afterDelete.primaryMediaType()).isEqualTo("IMAGE");

        // Block, list blocked, unblock, and admin unban
        lists.blockAndReport(user.getId(),
                new com.vietfriendly.dto.ProfileAndBillingDtos.ReportRequest(other.getId(), "SPAM", "test", null));
        em.flush();
        assertThat((List<?>) lists.getRelationshipLists(user.getId()).get("blocked")).hasSize(1);
        lists.unblockUser(user.getId(), other.getId());
        em.flush();
        assertThat((List<?>) lists.getRelationshipLists(user.getId()).get("blocked")).isEmpty();

        other.setStatus("BANNED");
        em.flush();
        admin.unbanUser(other.getId());
        em.flush();
        assertThat(em.find(User.class, other.getId()).getStatus()).isEqualTo("ACTIVE");
    }

    @Test
    void freeMessagesAreCountedPerRecipientAndDirection() {
        var male = member("free_guy");
        var girlA = member("girl_a");
        var girlB = member("girl_b");
        em.find(UserProfile.class, male.getId()).setGender("MALE");
        em.flush();
        var rules = admin.updateRules(null, Map.of("freeMaleMessageLimit", 1, "freeFemaleMessageLimit", 2,
                "maleCooldownSeconds", 45, "femaleCooldownSeconds", 0));
        assertThat(rules).containsEntry("freeMaleMessageLimit", 1).containsEntry("freeFemaleMessageLimit", 2)
                .containsEntry("maleCooldownSeconds", 45).containsEntry("femaleCooldownSeconds", 0);

        var toA = new ChatDtos.SendMessageRequest(girlA.getId(), "Hi there!", null);
        var toB = new ChatDtos.SendMessageRequest(girlB.getId(), "Nice to meet you!", null);
        var reply = new ChatDtos.SendMessageRequest(male.getId(), "Hello!", null);
        var first = chat.sendMessage(male.getId(), toA).sendStatus();
        assertThat(first.isLimitReached()).isTrue();
        assertThat(first.cooldownRemainingSec()).isEqualTo(45);
        assertThat(chat.getSendStatus(male.getId(), girlB.getId()).sentToReceiver()).isZero();
        assertThat(chat.sendMessage(male.getId(), toB).sendStatus().sentToReceiver()).isOne();
        assertThat(chat.sendMessage(girlA.getId(), reply).sendStatus().isLimitReached()).isFalse();
        assertThat(chat.sendMessage(girlA.getId(), reply).sendStatus().isLimitReached()).isTrue();
        assertThat(chat.getSendStatus(girlB.getId(), male.getId()).sentToReceiver()).isZero();
        assertThatThrownBy(() -> chat.sendMessage(male.getId(), toA))
                .isInstanceOf(BusinessException.class).extracting("code").isEqualTo("VIP_MESSAGE_REQUIRED");
        assertThatThrownBy(() -> chat.sendMessage(girlA.getId(), reply))
                .isInstanceOf(BusinessException.class).extracting("code").isEqualTo("VIP_MESSAGE_REQUIRED");
    }

    @Test
    void intervalOnlyBlocksTheSameRecipientAndUsesCurrentSettings() {
        var sender = member("free_girl");
        var a = member("receiver_a");
        var b = member("receiver_b");
        var legacy = admin.updateRules(null, Map.of("cooldownSeconds", 17));
        assertThat(legacy).containsEntry("maleCooldownSeconds", 17).containsEntry("femaleCooldownSeconds", 17);
        var rules = admin.updateRules(null, Map.of("freeFemaleMessageLimit", 0, "femaleCooldownSeconds", 30));
        assertThat(rules).containsEntry("maleCooldownSeconds", 17).containsEntry("femaleCooldownSeconds", 30);
        var toA = new ChatDtos.SendMessageRequest(a.getId(), "Hi!", null);
        var toB = new ChatDtos.SendMessageRequest(b.getId(), "Hello!", null);
        assertThat(chat.sendMessage(sender.getId(), toA).sendStatus().cooldownRemainingSec()).isEqualTo(30);
        org.mockito.Mockito.verify(presence).recordFreeSend(sender.getId(), a.getId());
        org.mockito.Mockito.when(presence.getCooldownRemainingSec(sender.getId(), a.getId(), 30)).thenReturn(29);
        assertThat(chat.getSendStatus(sender.getId(), a.getId()).cooldownRemainingSec()).isEqualTo(29);
        assertThat(chat.sendMessage(sender.getId(), toB).sendStatus().sentToReceiver()).isOne();
        assertThatThrownBy(() -> chat.sendMessage(sender.getId(), toA))
                .isInstanceOf(BusinessException.class).extracting("code").isEqualTo("COOLDOWN_ACTIVE");
        admin.updateRules(null, Map.of("femaleCooldownSeconds", 0));
        assertThat(chat.sendMessage(sender.getId(), toA).sendStatus().sentToReceiver()).isEqualTo(2);
        admin.updateRules(null, Map.of("freeFemaleMessageLimit", 2));
        assertThat(chat.getSendStatus(sender.getId(), a.getId()).isLimitReached()).isTrue();
        assertThat(chat.getSendStatus(sender.getId(), b.getId()).isLimitReached()).isFalse();
    }

    @Test
    void paidAndTrialMessagesDoNotConsumeFreeAllowance() {
        var sender = member("upgraded");
        var receiver = member("friend");
        var req = new ChatDtos.SendMessageRequest(receiver.getId(), "Hi!", null);
        admin.updateRules(null, Map.of("freeFemaleMessageLimit", 1, "femaleCooldownSeconds", 80));
        assertThat(chat.sendMessage(sender.getId(), req).sendStatus().isLimitReached()).isTrue();
        sender.setVipExpiresAt(now.plusDays(30));
        for (String tier : List.of("VIP", "TRIAL")) {
            sender.setTier(tier);
            var status = chat.sendMessage(sender.getId(), req).sendStatus();
            assertThat(status.isLimitReached()).isFalse();
            assertThat(status.cooldownRemainingSec()).isZero();
        }
        sender.setTier("FREE");
        assertThat(chat.getSendStatus(sender.getId(), receiver.getId()).sentToReceiver()).isOne();
    }

    @Test
    void invalidMessageRulesAreRejected() {
        for (var key : List.of("freeMaleMessageLimit", "freeFemaleMessageLimit", "maleCooldownSeconds", "femaleCooldownSeconds")) {
            for (Object bad : List.of(-1, "1.5", "", key.endsWith("Limit") ? 101 : 3601)) {
                assertThatThrownBy(() -> admin.updateRules(null, Map.of(key, bad)))
                        .isInstanceOf(BusinessException.class).extracting("code").isEqualTo("INVALID_MESSAGE_RULE");
            }
        }
    }
}
