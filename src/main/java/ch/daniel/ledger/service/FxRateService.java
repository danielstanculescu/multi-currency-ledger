package ch.daniel.ledger.service;

import ch.daniel.ledger.concurrency.StripedLockManager;
import ch.daniel.ledger.domain.FxRate;
import ch.daniel.ledger.repository.FxRateRepository;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Rate lookups use a fast in-memory concurrentHashMap (10-second TTL) backed by Redis (15-minute TTL)
 * PostgreSQL fx_rates is the authoritative System of Record and Redis serves as a write-through hot cache
*/
@Service
public class FxRateService {

    private static final Duration REDIS_TTL = Duration.ofMinutes(15);
    private static final Duration L1_TTL = Duration.ofSeconds(10);

    private record CachedRate(BigDecimal rate, Instant expiresAt) {
        boolean isValid() {
            return !Instant.now().isAfter(expiresAt);
        }
    }

    private final FxRateRepository fxRateRepository;
    private final StringRedisTemplate redisTemplate;
    private final StripedLockManager stripedLockManager;
    private final ConcurrentHashMap<String, CachedRate> localL1Cache = new ConcurrentHashMap<>();

    public FxRateService(
            FxRateRepository fxRateRepository,
            StringRedisTemplate redisTemplate,
            StripedLockManager stripedLockManager
        ) {
        this.fxRateRepository = fxRateRepository;
        this.redisTemplate = redisTemplate;
        this.stripedLockManager = stripedLockManager;
    }

    @Transactional(readOnly = true)
    public BigDecimal getRate(String fromCurrency, String toCurrency) {
        String from = fromCurrency.toUpperCase();
        String to = toCurrency.toUpperCase();

        if(from.equals(to)) {
            return BigDecimal.ONE;
        }

        String pair = from + "_" + to;

        CachedRate l1 = localL1Cache.get(pair);
        if(l1 != null && l1.isValid()) {
            return l1.rate();
        }

        return stripedLockManager.executeWithLock("fx:" + pair, () -> {
            CachedRate rechecked = localL1Cache.get(pair);
            if(rechecked != null && rechecked.isValid()) {
                return rechecked.rate();
            }

            String cacheKey = "fx:rate:" + pair;
            String redisCached = redisTemplate.opsForValue().get(cacheKey);
            if (redisCached != null) {
                BigDecimal rate = new BigDecimal(redisCached);
                localL1Cache.put(pair, new CachedRate(rate, Instant.now().plus(L1_TTL)));
                return rate;
            }

            FxRate latest = fxRateRepository.findFirstByCurrencyPairOrderByCreatedAtDesc(pair)
                    .orElseThrow(() -> new IllegalArgumentException("Unsupported currency pair: " + from + " -> " + to));

            BigDecimal effectiveRate = latest.getEffectiveRate();
            redisTemplate.opsForValue().set(cacheKey, effectiveRate.toPlainString(), REDIS_TTL);
            localL1Cache.put(pair, new CachedRate(effectiveRate, Instant.now().plus(L1_TTL)));
            return effectiveRate;
        });
    }

    @Transactional(readOnly = true)
    public BigDecimal convert(BigDecimal amount, String fromCurrency, String toCurrency) {
        BigDecimal rate = getRate(fromCurrency, toCurrency);
        return amount.multiply(rate).setScale(4, RoundingMode.HALF_EVEN);
    }

    @Transactional(readOnly = true)
    public List<FxRate> getAllLatestRates() {
        return fxRateRepository.findAllLatestRates();
    }

    @Transactional
    public FxRate publishRate(String currencyPair, BigDecimal midRate, int spreadBps, String updatedBy) {
        String normalizedPair = currencyPair.toUpperCase();
        FxRate saved = fxRateRepository.save(new FxRate(normalizedPair, midRate, spreadBps, updatedBy));

        String cacheKey="fx:rate:" + normalizedPair;
        redisTemplate.opsForValue().set(cacheKey, saved.getEffectiveRate().toPlainString(), REDIS_TTL);
        localL1Cache.put(normalizedPair, new CachedRate(saved.getEffectiveRate(), Instant.now().plus(L1_TTL)));
        return saved;
    }
}
