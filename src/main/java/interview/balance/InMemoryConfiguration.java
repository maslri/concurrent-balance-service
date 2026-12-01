package interview.balance;

import java.util.Map;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Profile;

@Configuration(proxyBeanMethods = false)
@Profile("inmemory & !db")
@EnableConfigurationProperties(InMemoryConfiguration.Settings.class)
class InMemoryConfiguration {
    @Bean
    BalanceService inMemoryBalanceService(Settings settings) {
        return new InMemoryBalanceService(settings.accounts());
    }

    @ConfigurationProperties("balance.inmemory")
    record Settings(Map<String, Long> accounts) {
    }
}
