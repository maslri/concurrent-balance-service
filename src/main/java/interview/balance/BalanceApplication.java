package interview.balance;

import java.util.Map;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.context.annotation.Bean;

@SpringBootApplication
public class BalanceApplication {

    public static void main(String[] args) {
        SpringApplication.run(BalanceApplication.class, args);
    }

    @Bean
    public BalanceService balanceService() {
        return new InMemoryBalanceService(Map.of("A", 1000L, "B", 500L));
    }

}
