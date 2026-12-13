package com.devlab.orders.web;

import com.devlab.orders.domain.InvalidStateTransitionException;
import com.devlab.orders.inventory.InventoryClient.InventoryUnavailableException;
import com.devlab.orders.inventory.InventoryClient.StockUnavailableException;
import com.devlab.orders.service.OrderService.OrderNotFoundException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.orm.ObjectOptimisticLockingFailureException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

/**
 * One place that maps exceptions to HTTP responses (RFC 9457 ProblemDetail JSON).
 * Controllers stay clean: they just let exceptions fly.
 *
 * Status code cheat sheet:
 *  400 bad input | 404 not found | 409 conflict with current state | 422 semantically invalid
 *  503 dependency down (client may retry) | 500 our bug (never leak stack traces)
 */
@RestControllerAdvice
public class ApiExceptionHandler {

    @ExceptionHandler(OrderNotFoundException.class)
    ProblemDetail notFound(OrderNotFoundException e) {
        return ProblemDetail.forStatusAndDetail(HttpStatus.NOT_FOUND, e.getMessage());
    }

    @ExceptionHandler(InvalidStateTransitionException.class)
    ProblemDetail invalidTransition(InvalidStateTransitionException e) {
        return ProblemDetail.forStatusAndDetail(HttpStatus.CONFLICT, e.getMessage());
    }

    @ExceptionHandler(StockUnavailableException.class)
    ProblemDetail stock(StockUnavailableException e) {
        ProblemDetail pd = ProblemDetail.forStatusAndDetail(HttpStatus.CONFLICT, "stock unavailable");
        pd.setProperty("inventory", e.getMessage()); // pass inventory's explanation through
        return pd;
    }

    @ExceptionHandler(InventoryUnavailableException.class)
    ProblemDetail inventoryDown(InventoryUnavailableException e) {
        return ProblemDetail.forStatusAndDetail(HttpStatus.SERVICE_UNAVAILABLE, "inventory temporarily unavailable, retry later");
    }

    @ExceptionHandler(ObjectOptimisticLockingFailureException.class)
    ProblemDetail concurrentUpdate(ObjectOptimisticLockingFailureException e) {
        return ProblemDetail.forStatusAndDetail(HttpStatus.CONFLICT, "order was modified concurrently, reload and retry");
    }
}
