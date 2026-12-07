CREATE TABLE fx_rates (
                          id UUID PRIMARY KEY,
                          currency_pair VARCHAR(7) NOT NULL,
                          mid_rate NUMERIC(19, 6) NOT NULL,
                          spread_bps INTEGER NOT NULL DEFAULT 0,
                          effective_rate NUMERIC(19, 6) NOT NULL,
                          updated_by VARCHAR(128) NOT NULL,
                          created_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT NOW()
);

CREATE INDEX idx_fx_rates_pair_created ON fx_rates(currency_pair, created_at DESC);

INSERT INTO fx_rates (id, currency_pair, mid_rate, spread_bps, effective_rate, updated_by) VALUES
('11111111-1111-1111-1111-111111111101', 'CHF_EUR', 1.067700, 25, 1.065000, 'SYSTEM_INIT'),
('11111111-1111-1111-1111-111111111102', 'EUR_CHF', 0.941400, 25, 0.939000, 'SYSTEM_INIT'),
('11111111-1111-1111-1111-111111111103', 'CHF_USD', 1.137800, 25, 1.135000, 'SYSTEM_INIT'),
('11111111-1111-1111-1111-111111111104', 'USD_CHF', 0.883200, 25, 0.881000, 'SYSTEM_INIT'),
('11111111-1111-1111-1111-111111111105', 'EUR_USD', 1.068700, 25, 1.066000, 'SYSTEM_INIT'),
('11111111-1111-1111-1111-111111111106', 'USD_EUR', 0.940400, 25, 0.938000, 'SYSTEM_INIT');