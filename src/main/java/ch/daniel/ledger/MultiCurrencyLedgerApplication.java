package ch.daniel.ledger;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.scheduling.annotation.EnableScheduling;

@EnableScheduling
@SpringBootApplication
public class MultiCurrencyLedgerApplication {

	public static void main(String[] args) {
		SpringApplication.run(MultiCurrencyLedgerApplication.class, args);
	}

}
