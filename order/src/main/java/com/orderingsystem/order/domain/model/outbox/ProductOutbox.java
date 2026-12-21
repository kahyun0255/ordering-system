package com.orderingsystem.order.domain.model.outbox;

import com.orderingsystem.common.outbox.SagaOutbox;
import com.orderingsystem.common.saga.SagaStatus;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Table;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.experimental.SuperBuilder;

@Entity
@Table(name = "product_outbox")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@SuperBuilder
public class ProductOutbox extends SagaOutbox {

    @Enumerated(EnumType.STRING)
    private SagaStatus sagaStatus;

    public void updateSagaStatus(SagaStatus sagaStatus) {
        this.sagaStatus = sagaStatus;
    }

}
