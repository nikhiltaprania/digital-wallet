package com.digitalwallet.notification.service;

import com.digitalwallet.notification.domain.Notification;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

/**
 * Mock email channel — there is no real provider (CLAUDE.md §9). It "delivers" by logging,
 * and exposes a fault toggle so a failed-then-retried delivery can be demonstrated for real.
 */
@Component
public class MockDeliveryChannel implements DeliveryChannel {

    private static final Logger log = LoggerFactory.getLogger(MockDeliveryChannel.class);

    private volatile boolean forceFailure = false;

    @Override
    public boolean deliver(Notification notification) {
        if (forceFailure) {
            log.warn("[mock-email] delivery FAILED (injected) -> {} for {}",
                    notification.getType(), notification.getUserId());
            return false;
        }
        log.info("[mock-email] to={} type={} | {}",
                notification.getUserId(), notification.getType(), notification.getMessage());
        return true;
    }

    public void setForceFailure(boolean forceFailure) {
        this.forceFailure = forceFailure;
    }

    public boolean isForceFailure() {
        return forceFailure;
    }
}
