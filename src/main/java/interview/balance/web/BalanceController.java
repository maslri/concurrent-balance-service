package interview.balance.web;

import interview.balance.BalanceService;

import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;

@RestController
public class BalanceController {

    private final BalanceService balanceService;

    public record BalanceResponse(String accountId, long balance) {}

    public record AmountRequest(
            @NotNull
            @Positive Long amount,
            @NotBlank String transactionId
            ) {}

    public record TransferRequest(
            @NotBlank String sourceAccountId,
            @NotBlank String destinationAccountId,
            @NotNull
            @Positive Long amount,
            @NotBlank String transactionId
            ) {

    }

    public BalanceController(BalanceService balanceService) {
        this.balanceService = balanceService;
    }

    @GetMapping("/api/v1/accounts/{accountId}/balance")
    public BalanceResponse getBalance(@PathVariable("accountId") String accountId) {
        long balance = balanceService.getBalance(accountId);
        return new BalanceResponse(accountId, balance);
    }

    @PostMapping("/api/v1/accounts/{accountId}/credits")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void credit(
            @PathVariable("accountId") String accountId,
            @Valid @RequestBody AmountRequest request
    ) {
        balanceService.credit(accountId, request.amount(), request.transactionId());
    }

    @PostMapping("/api/v1/accounts/{accountId}/debits")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void debit(
            @PathVariable("accountId") String accountId,
            @Valid @RequestBody AmountRequest request
    ) {
        balanceService.debit(accountId, request.amount(), request.transactionId());
    }

    @PostMapping("/api/v1/transfers")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void transfer(@Valid @RequestBody TransferRequest request) {
        balanceService.transfer(
                request.sourceAccountId(),
                request.destinationAccountId(),
                request.amount(),
                request.transactionId()
        );
    }

}
