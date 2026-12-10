package ch.daniel.ledger.repository;

import ch.daniel.ledger.domain.Account;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface AccountRepository extends JpaRepository<Account, UUID> {

    /*
    helper lookup method to look up or auto-provision internal FX Liquidity Clearing Accounts per currency
    (example: FX_CLEARING_CHF, FX_CLEARING_EUR)
    when settling cross-currency transfers
     */
    Optional<Account> findByOwnerNameAndCurrency(String ownerName, String currency);

    List<Account> findByOwnerSubject(String ownerSubject);
}
