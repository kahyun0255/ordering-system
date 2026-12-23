package com.orderingsystem.restaurant.domain.model.outbox;

import com.orderingsystem.common.domain.status.OrderApprovalStatus;
import com.orderingsystem.common.outbox.SagaOutbox;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Table;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.experimental.SuperBuilder;

@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@Table(name = "order_outbox")
@Entity
@SuperBuilder
public class OrderOutbox extends SagaOutbox {

    @Enumerated(EnumType.STRING)
    private OrderApprovalStatus orderApprovalStatus;

}
