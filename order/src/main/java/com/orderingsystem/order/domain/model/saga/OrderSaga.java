package com.orderingsystem.order.domain.model.saga;

import com.orderingsystem.common.saga.SagaStatus;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;
import jakarta.persistence.Version;
import java.time.ZonedDateTime;
import java.util.Arrays;
import java.util.Objects;
import java.util.UUID;
import lombok.AccessLevel;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;

/**
 * 주문 사가 1건의 단계별 진행 상태. sagaId당 1행이며 사가 핸들러는 이 행을 보고 진행 여부를 판단한다.
 * outbox는 보낼 메시지 기록(INSERT 전용)이고, 진행 상태는 여기에만 저장한다.
 */
@Entity
@Table(name = "order_saga",
        uniqueConstraints = @UniqueConstraint(name = "uk_order_saga_order_id", columnNames = "order_id"))
@Getter
@Builder
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@AllArgsConstructor(access = AccessLevel.PRIVATE)
public class OrderSaga {

    @Id
    @Column(columnDefinition = "varchar(36)")
    private UUID sagaId;

    @Column(columnDefinition = "varchar(36)", nullable = false)
    private UUID orderId;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private SagaStatus paymentStatus;

    // 쿠폰을 쓰지 않은 주문이면 null
    @Enumerated(EnumType.STRING)
    private SagaStatus couponStatus;

    // 레스토랑 접수 요청 전이면 null
    @Enumerated(EnumType.STRING)
    private SagaStatus restaurantStatus;

    private ZonedDateTime createdAt;
    private ZonedDateTime updatedAt;

    @Version
    private Long version;

    public static OrderSaga start(UUID sagaId, UUID orderId, boolean hasCoupon) {
        ZonedDateTime now = ZonedDateTime.now();
        return OrderSaga.builder()
                .sagaId(sagaId)
                .orderId(orderId)
                .paymentStatus(SagaStatus.STARTED)
                .couponStatus(hasCoupon ? SagaStatus.STARTED : null)
                .createdAt(now)
                .updatedAt(now)
                .build();
    }

    public boolean isPaymentIn(SagaStatus... statuses) {
        return contains(paymentStatus, statuses);
    }

    public boolean isCouponIn(SagaStatus... statuses) {
        return contains(couponStatus, statuses);
    }

    public boolean isRestaurantIn(SagaStatus... statuses) {
        return contains(restaurantStatus, statuses);
    }

    public void updatePaymentStatus(SagaStatus paymentStatus) {
        this.paymentStatus = paymentStatus;
        this.updatedAt = ZonedDateTime.now();
    }

    public void updateCouponStatus(SagaStatus couponStatus) {
        this.couponStatus = couponStatus;
        this.updatedAt = ZonedDateTime.now();
    }

    public void updateRestaurantStatus(SagaStatus restaurantStatus) {
        this.restaurantStatus = restaurantStatus;
        this.updatedAt = ZonedDateTime.now();
    }

    private static boolean contains(SagaStatus current, SagaStatus... statuses) {
        return current != null && Arrays.asList(statuses).contains(current);
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) {
            return true;
        }
        if (o == null || getClass() != o.getClass()) {
            return false;
        }
        OrderSaga that = (OrderSaga) o;
        return Objects.equals(sagaId, that.sagaId);
    }

    @Override
    public int hashCode() {
        return Objects.hashCode(sagaId);
    }

}
