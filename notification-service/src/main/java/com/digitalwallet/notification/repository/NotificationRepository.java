package com.digitalwallet.notification.repository;

import com.digitalwallet.notification.domain.Notification;
import com.digitalwallet.notification.domain.NotificationStatus;
import org.springframework.data.mongodb.repository.MongoRepository;

import java.util.List;

public interface NotificationRepository extends MongoRepository<Notification, String> {

    List<Notification> findByUserIdOrderByCreatedAtDesc(String userId);

    List<Notification> findByStatusOrderByCreatedAtAsc(NotificationStatus status);

    /** FAILED notifications still within the retry budget — re-attempted by the scheduler. */
    List<Notification> findByStatusAndAttemptsLessThan(NotificationStatus status, int maxAttempts);
}
