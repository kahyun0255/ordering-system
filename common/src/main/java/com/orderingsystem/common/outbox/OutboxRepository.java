package com.orderingsystem.common.outbox;

import io.lettuce.core.dynamic.annotation.Param;
import java.time.ZonedDateTime;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.NoRepositoryBean;

@NoRepositoryBean
public interface OutboxRepository<T extends BaseOutbox> extends JpaRepository<T, UUID> {

    @Modifying(clearAutomatically = true)
    @Query("DELETE FROM #{#entityName} o WHERE o.createdAt < :threshold")
    int deleteOrderThan(@Param("threshold") ZonedDateTime threshold);

}
