package interview.balance.persistence;

record BalanceRequest(Operation operation, String accountId, String destinationId, long amount) {
    enum Operation { CREDIT, DEBIT, TRANSFER }
}
