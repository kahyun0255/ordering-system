package com.orderingsystem.common.outbox;

import java.time.ZonedDateTime;
import java.util.List;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * 서비스에 등록된 모든 OutboxHelperSupport의 오래된 outbox 행을 매일 자정에 지움.
 * 새 outbox를 추가해도 helper만 OutboxHelperSupport를 상속하면 자동으로 정리 대상.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class OutboxCleanerScheduler {

    private final List<OutboxHelperSupport<?>> outboxHelperSupports;

    @Value("${outbox.delete-ttl}")
    private Long deleteTtl;

    @Scheduled(cron = "@midnight")
    public void deleteOldOutboxMessages() {
        ZonedDateTime threshold = ZonedDateTime.now().minusDays(deleteTtl);

        for (OutboxHelperSupport<?> outboxHelperSupport : outboxHelperSupports) {
            try {
                int deleted = outboxHelperSupport.deleteOlderThan(threshold);
                log.info("{}개의 {} 메세지 삭제.", deleted, outboxHelperSupport.getOutboxName());
            } catch (RuntimeException e) {
                // 한 테이블 삭제가 실패해도 나머지 테이블은 계속 정리
                log.error("{} 메세지 삭제에 실패했습니다.", outboxHelperSupport.getOutboxName(), e);
            }
        }
    }

}
