package com.orderingsystem.coupon.application;

import com.orderingsystem.coupon.application.dto.request.CouponIssueApplicationRequest;
import com.orderingsystem.coupon.application.port.out.CouponCachePort;
import com.orderingsystem.coupon.application.port.out.CouponIssueMessagePublisher;
import com.orderingsystem.coupon.domain.event.CouponIssuedEvent;
import com.orderingsystem.coupon.domain.exception.CouponNotFoundException;
import com.orderingsystem.coupon.domain.model.Coupon;
import com.orderingsystem.coupon.domain.model.CouponStatus;
import com.orderingsystem.coupon.domain.model.IssuedCoupon;
import com.orderingsystem.coupon.domain.repository.CouponRepository;
import com.orderingsystem.coupon.domain.repository.IssuedCouponRepository;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
@Slf4j
public class IssueCouponService {

    private final CouponCachePort couponCachePort;
    private final CouponRepository couponRepository;
    private final IssuedCouponRepository issuedCouponRepository;
    private final CouponIssueMessagePublisher couponIssueMessagePublisher;

    public void requestCouponIssuance(UUID couponId, UUID userId, LocalDateTime issuanceRequestedAt) {
        ensureCouponExists(couponId, userId);
        ensureFirstIssue(couponId, userId);
        Long remainingStock = couponCachePort.decreaseStock(couponId);

        if (remainingStock == null || remainingStock < 0) {
            rollbackIssuance(couponId, userId);
            throw new IllegalArgumentException("쿠폰이 마감되었습니다.");
        }

        CouponIssuedEvent couponIssuedEvent = CouponIssuedEvent.builder()
                .couponId(couponId)
                .createdAt(issuanceRequestedAt)
                .userId(userId)
                .build();

        try {
            couponIssueMessagePublisher.publish(couponIssuedEvent)
                    .whenComplete((result, ex) -> {
                        if (ex != null) {
                            log.error("쿠폰 발급 메시지 전송 실패. Redis 재고와 발급 유저를 되돌립니다. CouponId : [{}], UserId : [{}]",
                                    couponId, userId, ex);
                            rollbackIssuanceQuietly(couponId, userId);
                        }
                    });
        } catch (Exception e) {
            rollbackIssuance(couponId, userId);

            log.warn("쿠폰 발급 중 Kafka 발행 실패로 인한 오류 발생. 롤백 진행. CouponId : [{}], UserId : [{}]", couponId, userId);
            throw new RuntimeException("쿠폰 발급 중 오류 발생.");
        }

        log.info("쿠폰 발급 성공. couponId : [{}], userId : [{}], 남은 재고 : [{}]", couponId, userId, remainingStock);
    }

    private void rollbackIssuance(UUID couponId, UUID userId) {
        couponCachePort.increaseStock(couponId);
        couponCachePort.removeIssuedUser(couponId, userId);
    }

    private void rollbackIssuanceQuietly(UUID couponId, UUID userId) {
        try {
            rollbackIssuance(couponId, userId);
        } catch (Exception e) {
            log.error("쿠폰 발급 롤백 실패. Redis 재고 수동 확인 필요. CouponId : [{}], UserId : [{}]", couponId, userId, e);
        }
    }

    private void ensureCouponExists(UUID couponId, UUID userId) {
        if (!couponCachePort.exists(couponId)) {
            log.info("존재하지 않는 쿠폰 발급 요청. couponId : [{}], userId : [{}]", couponId, userId);
            throw new CouponNotFoundException("존재하지 않는 쿠폰입니다.");
        }
    }

    private void ensureFirstIssue(UUID couponId, UUID userId) {
        boolean isNewUser = couponCachePort.addIssuedUser(couponId, userId);
        if (!isNewUser) {
            log.warn("이미 쿠폰이 발급된 사용자입니다. couponId:[{}], userId:[{}]", couponId, userId);
            throw new IllegalArgumentException("이미 쿠폰이 발급되었습니다.");
        }
    }

    @Transactional
    public void saveIssuedCoupon(List<CouponIssueApplicationRequest> requests) {
        if (requests.isEmpty()) {
            return;
        }

        List<UUID> couponIds = requests.stream()
                .map(CouponIssueApplicationRequest::getCouponId)
                .distinct()
                .toList();

        List<UUID> userIds = requests.stream()
                .map(CouponIssueApplicationRequest::getUserId)
                .distinct()
                .toList();

        Map<UUID, Coupon> couponMap = couponRepository.findAllByCouponIdIn(couponIds).stream()
                .collect(Collectors.toMap(Coupon::getCouponId, c -> c));

        Set<IssueKey> issueKeys = new HashSet<>();
        issuedCouponRepository.findAllByCouponIdInAndUserIdIn(couponIds, userIds)
                .forEach(ic -> issueKeys.add(new IssueKey(ic.getCouponId(), ic.getUserId())));

        List<IssuedCoupon> issuedCoupons = new ArrayList<>();

        for (CouponIssueApplicationRequest request : requests) {
            Coupon coupon = couponMap.get(request.getCouponId());

            if (coupon == null) {
                log.error("쿠폰 정보를 찾을 수 없습니다. CouponId : [{}]", request.getCouponId());
                continue;
            }

            if (!issueKeys.add(new IssueKey(request.getCouponId(), request.getUserId()))) {
                log.warn("이미 발급된 쿠폰이므로 저장하지 않습니다. CouponId : [{}], UserId : [{}]", request.getCouponId(),
                        request.getUserId());
                continue;
            }

            log.info("[{}] 유저에 대한 쿠폰 [{}] 저장.", request.getUserId(), request.getCouponId());

            LocalDateTime expiredAt = null;

            if (coupon.getValidDays() != null) {
                expiredAt = request.getIssuedAt().plusDays(coupon.getValidDays());
            }

            IssuedCoupon issuedCoupon = IssuedCoupon.create(request.getUserId(), request.getCouponId(),
                    request.getIssuedAt(), expiredAt);
            issuedCoupons.add(issuedCoupon);
        }

        if (issuedCoupons.isEmpty()) {
            return;
        }

        issuedCouponRepository.saveAll(issuedCoupons);

        Map<UUID, Long> countMap = issuedCoupons.stream()
                .collect(Collectors.groupingBy(IssuedCoupon::getCouponId, Collectors.counting()));

        countMap.entrySet().stream()
                .sorted(Map.Entry.comparingByKey())
                .forEach(entry -> couponRepository.increaseIssuedCount(entry.getKey(), entry.getValue()));
    }

    private record IssueKey(UUID couponId, UUID userId) {
    }

    @Transactional
    public void updateCouponStatus(UUID couponId, CouponStatus couponStatus) {
        couponRepository.updateStatus(couponId, couponStatus);
        log.info("쿠폰 상태 변경 완료. couponId : [{}], status : {}", couponId, couponStatus);
    }

}
