package com.orderingsystem.coupon.domain.model.outbox;

import com.orderingsystem.common.outbox.SagaOutbox;
import com.orderingsystem.common.saga.SagaStatus;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Table;
import java.util.UUID;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.experimental.SuperBuilder;

@Entity
@Table(name = "order_outbox")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@SuperBuilder
public class OrderOutbox extends SagaOutbox {

    private UUID orderId;

    @Enumerated(EnumType.STRING)
    private SagaStatus sagaStatus;

    public void updateSagaStatus(SagaStatus sagaStatus) {
        this.sagaStatus = sagaStatus;
    }

}
