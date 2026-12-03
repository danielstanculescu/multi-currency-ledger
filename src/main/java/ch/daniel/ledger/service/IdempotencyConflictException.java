package ch.daniel.ledger.service;

/*
    Dedicated exception so GlobalExceptionHandler can map parameter mismatches to HTTP 422 Unprocessable Entity
    (distinct from 409 Conflict for in-progress locks)
 */
public class IdempotencyConflictException extends RuntimeException {
    public IdempotencyConflictException(String message) {
        super(message);
    }
}
