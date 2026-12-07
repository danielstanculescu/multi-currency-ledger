package ch.daniel.ledger.repository;

import ch.daniel.ledger.domain.FxRate;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface FxRateRepository extends JpaRepository<FxRate, UUID> {

    Optional<FxRate> findFirstByCurrencyPairOrderByCreatedAtDesc(String currencyPair);

    @Query("""
            SELECT f FROM FxRate f
            WHERE f.createdAt = (
                SELECT MAX(f2.createdAt) FROM FxRate f2 WHERE f2.currencyPair = f.currencyPair
            )
            ORDER BY f.currencyPair ASC
            """)
    List<FxRate> findAllLatestRates();
}
