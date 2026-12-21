package com.orderingsystem.domain.model.outbox;

import com.orderingsystem.common.domain.status.UserType;
import com.orderingsystem.common.outbox.BaseOutbox;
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
@Table(name = "user_outbox")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@SuperBuilder
public class UserOutbox extends BaseOutbox {

    private UUID eventId;

    @Enumerated(EnumType.STRING)
    private UserType userType;

}
