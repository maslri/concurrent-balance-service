CREATE TABLE dbo.accounts (
    account_id NVARCHAR(128) COLLATE Latin1_General_100_BIN2 NOT NULL,
    balance BIGINT NOT NULL,
    CONSTRAINT PK_accounts PRIMARY KEY (account_id),
    CONSTRAINT CK_accounts_balance_nonnegative CHECK (balance >= 0),
    CONSTRAINT CK_accounts_id CHECK (
        DATALENGTH(account_id) > 0
        AND DATALENGTH(account_id) = DATALENGTH(RTRIM(account_id))
    )
);

CREATE TABLE dbo.transactions (
    transaction_id NVARCHAR(128) COLLATE Latin1_General_100_BIN2 NOT NULL,
    operation VARCHAR(8) COLLATE Latin1_General_100_BIN2 NOT NULL,
    account_id NVARCHAR(128) COLLATE Latin1_General_100_BIN2 NOT NULL,
    destination_account_id NVARCHAR(128) COLLATE Latin1_General_100_BIN2 NULL,
    amount BIGINT NOT NULL,
    CONSTRAINT PK_transactions PRIMARY KEY (transaction_id),
    CONSTRAINT FK_transactions_account FOREIGN KEY (account_id) REFERENCES dbo.accounts (account_id),
    CONSTRAINT FK_transactions_destination
        FOREIGN KEY (destination_account_id) REFERENCES dbo.accounts (account_id),
    CONSTRAINT CK_transactions_amount_positive CHECK (amount > 0),
    CONSTRAINT CK_transactions_id CHECK (
        DATALENGTH(transaction_id) > 0
        AND DATALENGTH(transaction_id) = DATALENGTH(RTRIM(transaction_id))
    ),
    CONSTRAINT CK_transactions_operation_and_destination CHECK (
        (operation IN ('CREDIT', 'DEBIT') AND destination_account_id IS NULL)
        OR
        (operation = 'TRANSFER' AND destination_account_id IS NOT NULL
         AND destination_account_id <> account_id)
    )
);
