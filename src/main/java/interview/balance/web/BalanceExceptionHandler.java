package interview.balance.web;

import java.util.ArrayList;
import java.util.List;

import interview.balance.exception.AccountNotFoundException;
import interview.balance.exception.BalanceOverflowException;
import interview.balance.exception.InsufficientFundsException;
import interview.balance.exception.InvalidBalanceRequestException;
import interview.balance.exception.SameAccountTransferException;
import interview.balance.exception.TransactionConflictException;

import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.validation.FieldError;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

@RestControllerAdvice
public class BalanceExceptionHandler {

    @ExceptionHandler(InvalidBalanceRequestException.class)
    public ProblemDetail handleInvalidBalanceRequest(InvalidBalanceRequestException exception) {
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(
                HttpStatus.BAD_REQUEST, exception.getMessage()
        );
        problem.setTitle("Invalid balance request");
        problem.setProperty("code", "INVALID_BALANCE_REQUEST");
        return problem;
    }

    public record FieldViolation(String field, String message) {}

    @ExceptionHandler(AccountNotFoundException.class)
    public ProblemDetail handleAccountNotFound(AccountNotFoundException exception) {
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(
                HttpStatus.NOT_FOUND, exception.getMessage()
        );
        problem.setTitle("Account not found");
        problem.setProperty("code", "ACCOUNT_NOT_FOUND");
        return problem;
    }

    @ExceptionHandler(TransactionConflictException.class)
    public ProblemDetail handleTransactionConflict(TransactionConflictException exception) {
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(
                HttpStatus.CONFLICT, exception.getMessage()
        );
        problem.setTitle("Transaction ID conflict");
        problem.setProperty("code", "TRANSACTION_ID_CONFLICT");
        return problem;
    }

    @ExceptionHandler(InsufficientFundsException.class)
    public ProblemDetail handleInsufficientFunds(InsufficientFundsException exception) {
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(
                HttpStatus.UNPROCESSABLE_CONTENT, exception.getMessage()
        );
        problem.setTitle("Insufficient funds");
        problem.setProperty("code", "INSUFFICIENT_FUNDS");
        return problem;
    }

    @ExceptionHandler(SameAccountTransferException.class)
    public ProblemDetail handleSameAccountTransfer(
            SameAccountTransferException exception
    ) {
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(
                HttpStatus.BAD_REQUEST, exception.getMessage()
        );
        problem.setTitle("Invalid transfer");
        problem.setProperty("code", "SAME_ACCOUNT_TRANSFER");
        return problem;
    }

    @ExceptionHandler(MethodArgumentNotValidException.class)
    public ProblemDetail handleValidation(MethodArgumentNotValidException exception) {
        List<FieldViolation> errors = new ArrayList<>();

        for (FieldError fieldError : exception.getBindingResult().getFieldErrors()) {
            errors.add(new FieldViolation(
                    fieldError.getField(),
                    fieldError.getDefaultMessage()
            ));
        }

        ProblemDetail problem = ProblemDetail.forStatusAndDetail(
                HttpStatus.BAD_REQUEST, "Check the fields listed in errors."
        );
        problem.setTitle("Request validation failed");
        problem.setProperty("code", "VALIDATION_FAILED");
        problem.setProperty("errors", errors);
        return problem;
    }

    @ExceptionHandler(HttpMessageNotReadableException.class)
    public ProblemDetail handleUnreadableBody(HttpMessageNotReadableException exception) {
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(
                HttpStatus.BAD_REQUEST,
                "The request body must be valid JSON with the expected field types."
        );
        problem.setTitle("Invalid request body");
        problem.setProperty("code", "INVALID_JSON");
        return problem;
    }

    @ExceptionHandler(BalanceOverflowException.class)
    public ProblemDetail handleBalanceOverflow(BalanceOverflowException exception) {
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(
                HttpStatus.UNPROCESSABLE_CONTENT, exception.getMessage()
        );
        problem.setTitle("Balance overflow");
        problem.setProperty("code", "BALANCE_OVERFLOW");
        return problem;
    }

}
