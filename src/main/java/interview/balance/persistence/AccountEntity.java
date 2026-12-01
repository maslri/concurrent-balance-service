package interview.balance.persistence;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import org.hibernate.annotations.Nationalized;

@Entity
@Table(name = "accounts")
public class AccountEntity {
    @Id
    @Nationalized
    @Column(name = "account_id", length = 128, nullable = false)
    private String id;

    @Column(nullable = false)
    private long balance;

    protected AccountEntity() {
    }

    AccountEntity(String id, long balance) {
        this.id = id;
        this.balance = balance;
    }

    long balance() {
        return balance;
    }

    void updateBalance(long balance) {
        this.balance = balance;
    }
}
