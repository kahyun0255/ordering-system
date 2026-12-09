package com.orderingsystem.coupon.domain.repository;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.orderingsystem.common.domain.status.IssuedCouponStatus;
import com.orderingsystem.coupon.domain.model.IssuedCoupon;
import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.orm.jpa.DataJpaTest;
import org.springframework.boot.test.autoconfigure.orm.jpa.TestEntityManager;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.test.context.ActiveProfiles;

@DataJpaTest
@ActiveProfiles("test")
class IssuedCouponRepositoryTest {

    @Autowired
    private IssuedCouponRepository issuedCouponRepository;

    @Autowired
    private TestEntityManager testEntityManager;

    @AfterEach
    void tearDown() {
        issuedCouponRepository.deleteAllInBatch();
    }

    @DisplayName("만료일이 지난 발급된 쿠폰을 일괄적으로 EXPIRED 상태로 변경한다.")
    @Test
    void shouldExpireIssuedCouponsPastValidUntil() {
        //given
        LocalDateTime now = LocalDateTime.now();
        UUID couponId = UUID.randomUUID();

        IssuedCoupon target = IssuedCoupon.builder()
                .userId(UUID.randomUUID())
                .couponId(couponId)
                .status(IssuedCouponStatus.ISSUED)
                .issuedAt(now.minusDays(10))
                .expiredAt(now.minusDays(1))
                .build();

        IssuedCoupon alive = IssuedCoupon.builder()
                .userId(UUID.randomUUID())
                .couponId(couponId)
                .status(IssuedCouponStatus.ISSUED)
                .issuedAt(now.minusDays(1))
                .expiredAt(now.plusDays(1))
                .build();

        IssuedCoupon used = IssuedCoupon.builder()
                .userId(UUID.randomUUID())
                .couponId(couponId)
                .status(IssuedCouponStatus.USED)
                .issuedAt(now.minusDays(10))
                .expiredAt(now.minusDays(1))
                .usedAt(now.minusDays(2))
                .build();

        issuedCouponRepository.saveAll(List.of(target, alive, used));

        //when
        int count = issuedCouponRepository.bulkExpireIssuedCoupons(now);

        //then
        assertThat(count).isEqualTo(1);

        IssuedCoupon afterTarget = issuedCouponRepository.findById(target.getId()).orElseThrow();
        assertThat(afterTarget.getStatus()).isEqualTo(IssuedCouponStatus.EXPIRED);

        IssuedCoupon afterAlive = issuedCouponRepository.findById(alive.getId()).orElseThrow();
        assertThat(afterAlive.getStatus()).isEqualTo(IssuedCouponStatus.ISSUED);

        IssuedCoupon afterUsed = issuedCouponRepository.findById(used.getId()).orElseThrow();
        assertThat(afterUsed.getStatus()).isEqualTo(IssuedCouponStatus.USED);
    }

    @DisplayName("발급된 쿠폰 ID 목록과 일치하고 기대 상태와 일치하면 쿠폰을 사용 처리한다.")
    @Test
    void shouldRedeemCouponsWhenIdsAndStatusMatch() {
        //given
        UUID userId = UUID.randomUUID();
        UUID orderId = UUID.randomUUID();
        LocalDateTime now = LocalDateTime.now();

        IssuedCoupon coupon1 = createIssuedCoupon(userId, UUID.randomUUID(), IssuedCouponStatus.ISSUED, now);
        IssuedCoupon coupon2 = createIssuedCoupon(userId, UUID.randomUUID(), IssuedCouponStatus.ISSUED, now);

        IssuedCoupon expiredCoupon = createIssuedCoupon(userId, UUID.randomUUID(), IssuedCouponStatus.EXPIRED, now);

        issuedCouponRepository.saveAll(List.of(coupon1, coupon2, expiredCoupon));

        List<Long> targetIds = List.of(coupon1.getId(), coupon2.getId(), expiredCoupon.getId());

        //when
        int count = issuedCouponRepository.redeemCoupons(
                IssuedCouponStatus.USED,
                orderId,
                now,
                targetIds,
                IssuedCouponStatus.ISSUED
        );

        //then
        assertThat(count).isEqualTo(2);

        List<IssuedCoupon> updatedCoupons = issuedCouponRepository.findAllById(List.of(coupon1.getId(), coupon2.getId()));
        assertThat(updatedCoupons).allSatisfy(coupon -> {
            assertThat(coupon.getStatus()).isEqualTo(IssuedCouponStatus.USED);
            assertThat(coupon.getUsedAt()).isEqualTo(now);
            assertThat(coupon.getOrderId()).isEqualTo(orderId);
        });

        IssuedCoupon untouchedCoupon = issuedCouponRepository.findById(expiredCoupon.getId()).orElseThrow();
        assertThat(untouchedCoupon.getStatus()).isEqualTo(IssuedCouponStatus.EXPIRED);
        assertThat(untouchedCoupon.getOrderId()).isNull();
    }

    @DisplayName("같은 유저에게 같은 쿠폰을 두 번 저장하면 unique 제약 위반 예외가 발생한다.")
    @Test
    void shouldThrowDataIntegrityViolationException_whenSavingDuplicateUserIdAndCouponId() {
        //given
        UUID userId = UUID.randomUUID();
        UUID couponId = UUID.randomUUID();
        LocalDateTime now = LocalDateTime.now();

        issuedCouponRepository.saveAndFlush(createIssuedCoupon(userId, couponId, IssuedCouponStatus.ISSUED, now));

        //when, then
        assertThatThrownBy(() -> issuedCouponRepository.saveAndFlush(
                createIssuedCoupon(userId, couponId, IssuedCouponStatus.ISSUED, now)))
                .isInstanceOf(DataIntegrityViolationException.class);

        testEntityManager.clear();
    }

    @DisplayName("쿠폰 ID 목록과 유저 ID 목록에 모두 포함된 발급 쿠폰만 조회한다.")
    @Test
    void shouldReturnOnlyMatchingIssuedCoupons_whenFindingByCouponIdsAndUserIds() {
        //given
        UUID userId = UUID.randomUUID();
        UUID otherUserId = UUID.randomUUID();
        UUID couponId = UUID.randomUUID();
        UUID otherCouponId = UUID.randomUUID();
        LocalDateTime now = LocalDateTime.now();

        IssuedCoupon target = createIssuedCoupon(userId, couponId, IssuedCouponStatus.ISSUED, now);
        IssuedCoupon otherUser = createIssuedCoupon(otherUserId, couponId, IssuedCouponStatus.ISSUED, now);
        IssuedCoupon otherCoupon = createIssuedCoupon(userId, otherCouponId, IssuedCouponStatus.ISSUED, now);
        issuedCouponRepository.saveAll(List.of(target, otherUser, otherCoupon));

        //when
        List<IssuedCoupon> result = issuedCouponRepository.findAllByCouponIdInAndUserIdIn(
                List.of(couponId), List.of(userId));

        //then
        assertThat(result).extracting(IssuedCoupon::getId).containsExactly(target.getId());
    }

    private IssuedCoupon createIssuedCoupon(UUID userId, UUID couponId, IssuedCouponStatus status, LocalDateTime now) {
        return IssuedCoupon.builder()
                .userId(userId)
                .couponId(couponId)
                .status(status)
                .issuedAt(now.minusDays(1))
                .expiredAt(now.plusDays(10))
                .build();
    }

}
