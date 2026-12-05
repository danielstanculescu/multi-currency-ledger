package ch.daniel.ledger.repository;

import ch.daniel.ledger.domain.JournalEntry;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface JournalEntryRepository extends JpaRepository<JournalEntry, UUID> {

    Optional<JournalEntry> findByIdempotencyKey(String idempotencyKey);

    @EntityGraph(attributePaths = "postings")
    List<JournalEntry> findAllByOrderByCreatedAtDesc();
}
