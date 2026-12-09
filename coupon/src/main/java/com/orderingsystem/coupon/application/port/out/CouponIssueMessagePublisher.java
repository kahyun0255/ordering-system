package com.orderingsystem.coupon.application.port.out;

import com.orderingsystem.coupon.domain.event.CouponIssuedEvent;
import java.util.concurrent.CompletableFuture;

public interface CouponIssueMessagePublisher {
    CompletableFuture<Void> publish(CouponIssuedEvent event);
}
