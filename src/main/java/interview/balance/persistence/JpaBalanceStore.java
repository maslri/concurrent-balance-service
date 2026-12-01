package interview.balance.persistence;

import interview.balance.BalanceChange;
import interview.balance.exception.AccountNotFoundException;
import interview.balance.exception.TransactionConflictException;
import jakarta.persistence.EntityManager;
import jakarta.persistence.LockModeType;
import org.hibernate.exception.ConstraintViolationException;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

@Component
@Profile("db")
class JpaBalanceStore {
    private final EntityManager entities;

    JpaBalanceStore(EntityManager entities) {
        this.entities = entities;
    }

    @Transactional(readOnly = true)
    public long getBalance(String accountId) {
        return requireAccount(accountId, LockModeType.NONE).balance();
    }

    @Transactional(readOnly = true, propagation = Propagation.REQUIRES_NEW)
    public BalanceRequest findCommittedRequest(String id) {
        TransactionEntity transaction = entities.find(TransactionEntity.class, id);
        return transaction == null ? null : transaction.request();
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void apply(String transactionId, BalanceRequest request) {
        String sourceId = request.accountId();
        String destinationId = request.destinationId();
        AccountEntity source;
        AccountEntity destination = null;
        if (destinationId != null && destinationId.compareTo(sourceId) < 0) {
            destination = requireAccount(destinationId, LockModeType.PESSIMISTIC_WRITE);
            source = requireAccount(sourceId, LockModeType.PESSIMISTIC_WRITE);
        } else {
            source = requireAccount(sourceId, LockModeType.PESSIMISTIC_WRITE);
            if (destinationId != null) {
                destination = requireAccount(destinationId, LockModeType.PESSIMISTIC_WRITE);
            }
        }

        TransactionEntity existing = entities.find(TransactionEntity.class, transactionId);
        if (existing != null) {
            requireSameRequest(transactionId, request, existing.request());
            return;
        }
        // Claim the ID before mutating any managed account entity.
        insert(new TransactionEntity(transactionId, request));

        switch (request.operation()) {
            case CREDIT -> source.updateBalance(BalanceChange.credit(source.balance(), request.amount()));
            case DEBIT -> source.updateBalance(BalanceChange.debit(source.balance(), request.amount()));
            case TRANSFER -> {
                long newSource = BalanceChange.debit(source.balance(), request.amount());
                long newDestination = BalanceChange.credit(destination.balance(), request.amount());
                source.updateBalance(newSource);
                destination.updateBalance(newDestination);
            }
        }
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void seedAccount(String id, long balance) {
        if (entities.find(AccountEntity.class, id) == null) {
            insert(new AccountEntity(id, balance));
        }
    }

    private AccountEntity requireAccount(String id, LockModeType lock) {
        AccountEntity account = entities.find(AccountEntity.class, id, lock);
        if (account == null) {
            throw new AccountNotFoundException(id);
        }
        return account;
    }

    private void insert(Object entity) {
        try {
            entities.persist(entity);
            entities.flush();
        } catch (ConstraintViolationException violation) {
            if (violation.getKind() == ConstraintViolationException.ConstraintKind.UNIQUE) {
                throw new DuplicateIdentifier(violation);
            }
            throw violation;
        }
    }

    static void requireSameRequest(String id, BalanceRequest request, BalanceRequest existing) {
        if (!request.equals(existing)) {
            throw new TransactionConflictException(id);
        }
    }

    static final class DuplicateIdentifier extends RuntimeException {
        DuplicateIdentifier(ConstraintViolationException cause) {
            super(cause);
        }
    }
}
