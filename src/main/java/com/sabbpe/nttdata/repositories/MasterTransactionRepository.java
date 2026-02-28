package com.sabbpe.nttdata.repositories;

import com.sabbpe.nttdata.models.MasterTransaction;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.time.LocalDateTime;
import java.util.Optional;

@Repository
public interface MasterTransactionRepository extends JpaRepository<MasterTransaction, String> {

    @Query(value = """
    SELECT *
    FROM master_transactions
    WHERE transaction_token = :transactionToken
    ORDER BY transaction_timestamp DESC, initiated_at DESC, id DESC
    LIMIT 1
    """, nativeQuery = true)
    Optional<MasterTransaction> findByTransactionToken(@Param("transactionToken") String transactionToken);

    @Query(value = """
    SELECT *
    FROM master_transactions
    WHERE transaction_token = :transactionToken
    ORDER BY transaction_timestamp DESC, initiated_at DESC, id DESC
    LIMIT 1
    FOR UPDATE
    """, nativeQuery = true)
    Optional<MasterTransaction> findByTransactionTokenForUpdate(@Param("transactionToken") String transactionToken);

    Optional<MasterTransaction> findByOrderReference(String orderReference);

    Optional<MasterTransaction> findTopByClientIdAndMerchantOrderRefOrderByInitiatedAtDesc(
            String clientId,
            String merchantOrderRef
    );

    // repositories/MasterTransactionRepository.java
    @Query(value = """
    SELECT * FROM master_transactions
    WHERE client_id = :clientId 
      AND transaction_timestamp = :timestamp
      AND processor = :processor
    ORDER BY initiated_at DESC
    LIMIT 1
    """, nativeQuery = true)
    Optional<MasterTransaction> findLatestByClientIdAndTransactionTimestampAndProcessor(
            @Param("clientId") String clientId,
            @Param("timestamp") LocalDateTime timestamp,
            @Param("processor") String processor
    );

    boolean existsByTransactionToken(String transactionToken);

    // SabbPe Gateway Router: Success rate calculation for last 10 transactions
    @Query(value = """
    SELECT 
        COUNT(CASE WHEN status = 'SUCCESS' THEN 1 END)::FLOAT / 
        NULLIF(COUNT(*), 0) * 100 AS successRate
    FROM master_transactions
    WHERE client_id = :clientId
      AND selected_gateway = :gateway
      AND initiated_at >= NOW() - INTERVAL 30 DAY
    ORDER BY initiated_at DESC
    LIMIT 10
    """, nativeQuery = true)
    Optional<Double> calculateSuccessRateForGateway(
            @Param("clientId") String clientId,
            @Param("gateway") String gateway
    );

    // SabbPe: Check if token already exists for merchant order
    @Query(value = """
    SELECT COUNT(*) > 0
    FROM master_transactions
    WHERE merchant_order_ref = :orderRef
      AND client_id = :clientId
      AND processor = 'SABBPE'
      AND status = 'TOKEN_GENERATED'
    """, nativeQuery = true)
    boolean existsSabbPeTokenForOrder(
            @Param("orderRef") String orderRef,
            @Param("clientId") String clientId
    );
}
