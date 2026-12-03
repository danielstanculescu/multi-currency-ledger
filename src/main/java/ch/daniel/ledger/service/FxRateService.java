package ch.daniel.ledger.service;

import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Duration;
import java.util.Map;

/*
    Checks Redis first for live/cached FX rates (with a 60-second TTL)
    and falls back to base rates (example: CHF, EUR),
    computing amounts using RoundingMode.HALF_EVEN
 */
@Service
public class FxRateService {

    private static final Duration CACHE_TTL = Duration.ofSeconds(60);

    private static final Map<String, BigDecimal> BASE_RATES = Map.of(
            "CHF_EUR", new BigDecimal("1.0872"),
            "EUR_CHF", new BigDecimal("0.9197"),
            "CHF_USD", new BigDecimal("1.1768"),
            "USD_CHF", new BigDecimal("0.8498"),
            "EUR_USD", new BigDecimal("1.0821"),
            "USD_EUR", new BigDecimal("0.9241")
    );

    private final StringRedisTemplate redisTemplate;

    public FxRateService(StringRedisTemplate redisTemplate) {
        this.redisTemplate = redisTemplate;
    }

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

        BigDecimal rate = BASE_RATES.get(pair);
        if (rate == null) {
            throw new IllegalArgumentException("Unsupported currency pair: " + from + " -> " + to);
        }

        redisTemplate.opsForValue().set(cacheKey, rate.toPlainString(), CACHE_TTL);
        return rate;
    }

    public BigDecimal convert(BigDecimal amount, String fromCurrency, String toCurrency) {
        BigDecimal rate = getRate(fromCurrency, toCurrency);
        return amount.multiply(rate).setScale(4, RoundingMode.HALF_EVEN);
    }
}
