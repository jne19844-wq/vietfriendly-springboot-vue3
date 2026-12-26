package com.vietfriendly.repository;

import com.vietfriendly.entity.PaymentTransaction;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface PaymentTransactionRepository extends JpaRepository<PaymentTransaction, Long> {
    boolean existsByExternalEventId(String externalEventId);
    List<PaymentTransaction> findTop100ByOrderByCreatedAtDesc();
}
