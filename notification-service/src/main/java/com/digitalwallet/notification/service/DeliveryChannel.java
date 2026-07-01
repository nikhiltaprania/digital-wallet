package com.digitalwallet.notification.service;

import com.digitalwallet.notification.domain.Notification;

/** Sends a notification over some channel. Returns true on successful delivery. */
public interface DeliveryChannel {
    boolean deliver(Notification notification);
}
