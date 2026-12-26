package com.vietfriendly.repository;

import com.vietfriendly.entity.Subscription;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

import java.math.BigDecimal;
import java.util.List;

public interface SubscriptionRepository extends JpaRepository<Subscription, Long> {
    List<Subscription> findAllByOrderByCreatedAtDesc();

    @Query("SELECT COALESCE(SUM(s.amountUsd), 0) FROM Subscription s")
    BigDecimal sumTotalRevenueUsd();
}
