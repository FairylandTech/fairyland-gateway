package com.gateway.manager.web;

import com.gateway.manager.kong.KongRejectedException;
import com.gateway.manager.kong.KongUnavailableException;
import java.util.stream.Collectors;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.context.request.WebRequest;
import org.springframework.web.servlet.mvc.method.annotation.ResponseEntityExceptionHandler;

@RestControllerAdvice
class ApiExceptionHandler extends ResponseEntityExceptionHandler {

    private static final Logger log = LoggerFactory.getLogger(ApiExceptionHandler.class);

    @ExceptionHandler
    ProblemDetail handle(ApiException e) {
        return ProblemDetail.forStatusAndDetail(e.status(), e.getMessage());
    }

    @ExceptionHandler
    ProblemDetail handle(KongRejectedException e) {
        log.warn("Kong 拒绝了配置,修改已回滚:{}", e.getMessage());
        return ProblemDetail.forStatusAndDetail(HttpStatus.UNPROCESSABLE_CONTENT,
                "Kong 校验未通过,修改已回滚:" + e.getMessage());
    }

    @ExceptionHandler
    ProblemDetail handle(KongUnavailableException e) {
        log.error("Kong 未响应,修改已回滚:{}", e.getMessage() + (e.getCause() == null ? "" : "," + e.getCause()));
        return ProblemDetail.forStatusAndDetail(HttpStatus.SERVICE_UNAVAILABLE, "Kong 未响应,修改已回滚");
    }

    @ExceptionHandler
    ProblemDetail handle(Exception e) {
        log.error("未预期的错误", e);
        return ProblemDetail.forStatusAndDetail(HttpStatus.INTERNAL_SERVER_ERROR, "内部错误,详情见 manager 日志");
    }

    @Override
    protected ResponseEntity<Object> handleMethodArgumentNotValid(
            MethodArgumentNotValidException e, HttpHeaders headers, HttpStatusCode status, WebRequest request) {
        String detail = e.getBindingResult().getFieldErrors().stream()
                .map(error -> error.getField() + " " + error.getDefaultMessage())
                .sorted()
                .collect(Collectors.joining(";"));
        HttpStatus unprocessable = HttpStatus.UNPROCESSABLE_CONTENT;
        return handleExceptionInternal(
                e, ProblemDetail.forStatusAndDetail(unprocessable, detail), headers, unprocessable, request);
    }
}
