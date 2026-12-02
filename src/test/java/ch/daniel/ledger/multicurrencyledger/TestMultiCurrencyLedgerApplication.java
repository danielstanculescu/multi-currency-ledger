package ch.daniel.ledger.multicurrencyledger;

import org.springframework.boot.SpringApplication;

public class TestMultiCurrencyLedgerApplication {

	public static void main(String[] args) {
		SpringApplication.from(MultiCurrencyLedgerApplication::main).with(TestcontainersConfiguration.class).run(args);
	}

}
