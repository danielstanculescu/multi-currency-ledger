package ch.daniel.ledger.service;

import ch.daniel.ledger.domain.FxRate;
import ch.daniel.ledger.repository.FxRateRepository;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Duration;
import java.util.List;

/**
* PostgreSQL fx_rates is the authoritative System of Record and Redis serves as a write-through hot cache
*/
@Service
public class FxRateService {

    private static final Duration CACHE_TTL = Duration.ofMinutes(15);

    private final FxRateRepository fxRateRepository;
    private final StringRedisTemplate redisTemplate;

    public FxRateService(FxRateRepository fxRateRepository, StringRedisTemplate redisTemplate) {
        this.fxRateRepository = fxRateRepository;
        this.redisTemplate = redisTemplate;
    }

    @Transactional(readOnly = true)
    public BigDecimal getRate(String fromCurrency, String toCurrency) {
        String from = fromCurrency.toUpperCase();
        String to = toCurrency.toUpperCase();

        if(from.equals(to)) {
            return BigDecimal.ONE;
        }

        String pair = from + "_" + to;
        String cacheKey = "fx:rate:" + pair;

        String cached = redisTemplate.opsForValue().get(cacheKey);
        if (cached != null) {
            return new BigDecimal(cached);
        }

        FxRate latest = fxRateRepository.findFirstByCurrencyPairOrderByCreatedAtDesc(pair)
                .orElseThrow(() -> new IllegalArgumentException("Unsupported currency pair: " + from + " -> " + to));

        BigDecimal effectiveRate = latest.getEffectiveRate();
        redisTemplate.opsForValue().set(cacheKey, effectiveRate.toPlainString(), CACHE_TTL);
        return effectiveRate;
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
        redisTemplate.opsForValue().set(cacheKey, saved.getEffectiveRate().toPlainString(), CACHE_TTL);
        return saved;
    }
}
