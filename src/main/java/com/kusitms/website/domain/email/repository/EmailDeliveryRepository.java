package com.kusitms.website.domain.email.repository;

import com.kusitms.website.domain.email.entity.EmailDelivery;
import com.kusitms.website.domain.email.entity.EmailDeliveryStatus;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.Set;

public interface EmailDeliveryRepository extends JpaRepository<EmailDelivery, Long> {
    @Query("select d from EmailDelivery d join fetch d.emailSend "
            + "where d.status = com.kusitms.website.domain.email.entity.EmailDeliveryStatus.PENDING "
            + "and d.nextAttemptAt <= :now order by d.id")
    List<EmailDelivery> findAllDue(@Param("now") LocalDateTime now);

    @Query("select d.emailId from EmailDelivery d where d.cardinal = :cardinal")
    Set<Long> findEmailIdsByCardinal(@Param("cardinal") Integer cardinal);

    Optional<EmailDelivery> findByUnsubscribeToken(String unsubscribeToken);

    // 발송 직전에 시도 횟수와 다음 시도 시각을 먼저 기록한다. 0이면 다른 곳에서 이미 처리 중인 건이다.
    @Transactional
    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("update EmailDelivery d set d.attemptCount = d.attemptCount + 1, d.nextAttemptAt = :nextAttemptAt "
            + "where d.id = :id and d.attemptCount = :attemptCount "
            + "and d.status = com.kusitms.website.domain.email.entity.EmailDeliveryStatus.PENDING")
    int claim(@Param("id") Long id, @Param("attemptCount") int attemptCount, @Param("nextAttemptAt") LocalDateTime nextAttemptAt);

    @Transactional
    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("update EmailDelivery d set d.status = :status, d.sentAt = :sentAt where d.id = :id")
    void finish(@Param("id") Long id, @Param("status") EmailDeliveryStatus status, @Param("sentAt") LocalDateTime sentAt);

    @Query("select d.emailSend.id as sendId, d.status as status, count(d) as count from EmailDelivery d "
            + "where d.emailSend.id in :sendIds group by d.emailSend.id, d.status")
    List<StatusCount> countByStatus(@Param("sendIds") Collection<Long> sendIds);

    interface StatusCount {
        Long getSendId();

        EmailDeliveryStatus getStatus();

        long getCount();
    }
}
