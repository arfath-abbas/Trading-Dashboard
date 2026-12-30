package io.github.arfathabbas.trading.gateway.trading;

import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

/** Turns refused trading requests into RFC 9457 problem responses with a readable message. */
@RestControllerAdvice
class TradingErrors {

    @ExceptionHandler(TradingException.class)
    ResponseEntity<ProblemDetail> refused(TradingException e) {
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(e.status(), e.getMessage());
        problem.setTitle(e.title());
        return ResponseEntity.status(e.status()).body(problem);
    }
}
