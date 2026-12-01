package interview.balance.persistence;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import org.hibernate.annotations.Nationalized;

@Entity
@Table(name = "transactions")
public class TransactionEntity {
    @Id
    @Nationalized
    @Column(name = "transaction_id", length = 128, nullable = false)
    private String id;

    @Enumerated(EnumType.STRING)
    @Column(length = 8, nullable = false)
    private BalanceRequest.Operation operation;

    @Nationalized
    @Column(name = "account_id", length = 128, nullable = false)
    private String accountId;

    @Nationalized
    @Column(name = "destination_account_id", length = 128)
    private String destinationId;

    @Column(nullable = false)
    private long amount;

    protected TransactionEntity() {
    }

    TransactionEntity(String id, BalanceRequest request) {
        this.id = id;
        this.operation = request.operation();
        this.accountId = request.accountId();
        this.destinationId = request.destinationId();
        this.amount = request.amount();
    }

    BalanceRequest request() {
        return new BalanceRequest(operation, accountId, destinationId, amount);
    }
}
