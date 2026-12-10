# Multi-Currency Payment & Double-Entry Ledger Service

[![Java 21 CI (Testcontainers)](https://github.com/danielstanculescu/multi-currency-ledger/actions/workflows/ci.yml/badge.svg)](https://github.com/danielstanculescu/multi-currency-ledger/actions/workflows/ci.yml)

A fault-tolerant, auditable **Multi-Currency Payment & Double-Entry Accounting Ledger** built with **Java 21 (Virtual Threads)**, **Spring Boot 4.2**, **PostgreSQL**, **Redis**, and **Apache Kafka**. Engineered for zero lost funds, strict double-entry balance invariants, institutional FX rate governance, and high throughput under concurrent contention.

*(Looking for the OAuth 2.1 BFF Gateway and React Treasury Portal? See [multi-currency-ledger-ui](https://github.com/danielstanculescu/multi-currency-ledger-ui).)*

---

## Architecture & Data Flow

```text
Spring Cloud Gateway BFF / REST Client (Bearer JWT + Idempotency-Key)
       │
       ▼
Spring Boot 4.2 API (Java 21 Virtual Threads — Modular Domain Controllers)
       ├──▶ Redis (SETNX Idempotency Lock, Write-Through FX Rate Cache & Consumer Dedup)
       ├──▶ PostgreSQL (Double-Entry Ledger, @Version Locking, Sharded FX Clearing, FX Audit & Outbox)
       └──▶ Apache Kafka (Transactional Outbox Publisher ──▶ Idempotent Consumer + DLT)
```

---

## Core Financial Engineering Guarantees

* **Strict Double-Entry Bookkeeping:** Every payment or FX conversion creates an immutable `JournalEntry` backed by balanced `DEBIT` and `CREDIT` `LedgerPosting` rows (`sum(DEBIT) == sum(CREDIT)` per currency). Cross-currency transfers (`CHF <-> EUR <-> USD`) settle through sharded internal FX Liquidity Clearing accounts using Banker's Rounding (`RoundingMode.HALF_EVEN`).
* **Auditable Treasury FX Pricing & Write-Through Redis Cache (`V5`):**
  * Stores immutable rate versions in PostgreSQL (`fx_rates`) capturing `mid_rate`, bank `spread_bps` (basis points), `effective_rate`, `updated_by`, and `created_at` for FINMA/regulatory auditability.
  * Exposes `GET /api/v1/fx/quote` as the single source of truth for UI conversion previews and `POST /api/v1/admin/fx-rates` (`ROLE_ADMIN`) to publish live rate updates via a **write-through Redis cache** with zero server restarts.
* **Two-Layer Idempotency + SHA-256 Payload Fingerprinting:**
  * Acquires an atomic Redis `SETNX` lock backed by a PostgreSQL `UNIQUE` constraint on `idempotency_key`.
  * Stores a canonical **SHA-256 request fingerprint** (`fromAccountId:toAccountId:amount`). Identical retries replay the original receipt (`200 OK`), while tampered payloads reusing the same key fail fast with `422 Unprocessable Content`.
* **Optimistic Locking (`@Version`) & Account Sharding (`V3`):** Protects concurrent account debits with jittered backoff retries, while sharding hot internal FX clearing liquidity accounts across **16 independent buckets** (`FX_CLEARING_<CCY>_0..15`) to eliminate single-row database contention.
* **Modern Java 21 Concurrency & Immutability (`SettlementOutcome`, `SettlementBulkhead`, `StripedLockManager`):**
  * Models settlement outcomes (`Settled`, `Replayed`, `Rejected`) using a Java 21 `sealed interface` and immutable `record`s enforced by exhaustive pattern-matching `switch` expressions.
  * Protects database connection pools under traffic spikes via a fair `Semaphore` bulkhead (`SettlementBulkhead`) and eliminates cache stampedes on FX rate expiry using a `ConcurrentHashMap` L1 cache paired with per-pair `ReentrantLock` single-flight locking (`StripedLockManager`).
* **Transactional Outbox & Dead-Letter Queue (DLQ):** Persists `OutboxEvent` rows inside the same ACID database transaction as the ledger postings before publishing to Kafka (`acks=all`, `enable.idempotence=true`). Consumers deduplicate via Redis and route poison pills to `.DLT` after non-blocking retries.
* **Profile-Guarded OAuth2 Resource Server & RBAC (`V4`):** Enforces Keycloak JWT authentication and role-based data isolation (`ROLE_ADMIN` global view vs. `ROLE_USER` account ownership via `owner_subject`) when activated with `--spring.profiles.active=secured`.

---

## Load Testing & Hot-Account Contention Engineering (k6)

Benchmarked locally against Dockerized PostgreSQL 16, Redis 7, and Kafka 3.8 under sustained load (**50 concurrent Virtual Users** executing cross-currency `CHF -> EUR` transfers for 50 seconds):

| Optimization Stage (50 Concurrent VUs) | Throughput | Success Rate | Root Cause & Architectural Fix |
| :--- | :--- | :--- | :--- |
| **1. Single Hot Account** | 109.5 req/s | 29.77% | All 50 VUs contended on 2 user rows + 2 shared FX rows; optimistic retries exhausted without corrupting balances. |
| **2. 50 Account Pairs + Jittered Retries** | 55.6 req/s | 62.55% | Customer row contention eliminated, but all 50 threads still collided on `FX_CLEARING_CHF` & `FX_CLEARING_EUR`. |
| **3. 16-Shard FX Clearing Accounts (`V3`)** | **154.0 req/s** | **99.89%** | Sharding internal FX clearing liquidity across 16 buckets reduced lock contention by 16x (7,722 / 7,730 settled). |

---

## Tech Stack

* **Language & Runtime:** Java 21 LTS (Virtual Threads enabled), Spring Boot 4.2.0
* **Persistence:** PostgreSQL 16, Spring Data JPA / Hibernate 7, Flyway Migrations (`V1`–`V5`)
* **Caching & Coordination:** Redis 7 (`StringRedisTemplate` write-through & cache-aside)
* **Event Streaming:** Apache Kafka 3.8 (KRaft mode), Spring Kafka `@RetryableTopic` + `@DltHandler`
* **Security & Testing:** Spring Security OAuth2 Resource Server, JUnit 5, AssertJ, Awaitility, Testcontainers (`RestTestClient`), k6

---

## Running Locally & Executing Tests

### 1. Run Automated Integration Tests (Testcontainers)
Requires Docker running locally—Testcontainers automatically provisions isolated PostgreSQL, Redis, and Kafka containers:
```bash
./mvnw verify
```

### 2. Run the Service Locally (Standalone or Secured Behind Gateway)
```bash
docker compose up -d
./mvnw spring-boot:run -Dspring-boot.run.profiles=secured
```

### 3. Execute the k6 Load Test
```bash
k6 run load-test/k6-payments.js
```
