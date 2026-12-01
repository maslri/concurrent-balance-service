package interview.balance.persistence;

import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;

@Component
@Profile("db")
@ConditionalOnProperty(name = "balance.db.seed-demo", havingValue = "true")
class DemoAccounts implements ApplicationRunner {
    private final JpaBalanceStore store;

    DemoAccounts(JpaBalanceStore store) {
        this.store = store;
    }

    @Override
    public void run(ApplicationArguments arguments) {
        seed("A", 1000);
        seed("B", 500);
    }

    private void seed(String id, long balance) {
        try {
            store.seedAccount(id, balance);
        } catch (JpaBalanceStore.DuplicateIdentifier ignored) {
            // Another instance seeded the same primary key first.
        }
    }
}
