package com.example.transfer;

import jakarta.validation.Valid;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import java.math.BigDecimal;
import java.net.URI;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Service;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.*;

record TransferRequest(
        @NotBlank String fromAccount,
        @NotBlank String toAccount,
        @NotNull @DecimalMin(value = "0.01") BigDecimal amount,
        @NotBlank @Pattern(regexp = "[A-Z]{3}") String currency) {}

record TransferResponse(String transferId, String status) {}

class DuplicateKeyMismatchException extends RuntimeException {
    DuplicateKeyMismatchException(String key) {
        super("Idempotency-Key " + key + " was already used with a different payload");
    }
}

@Service
class TransferService {
    private record Entry(TransferRequest request, TransferResponse response) {}

    private final Map<String, Entry> store = new ConcurrentHashMap<>();

    /** Atomic per key: computeIfAbsent runs the creation at most once. */
    TransferResponse execute(String key, TransferRequest req) {
        Entry e = store.computeIfAbsent(key, k -> {
            // real impl: debit/credit inside @Transactional; key stored with a unique constraint
            return new Entry(req, new TransferResponse(UUID.randomUUID().toString(), "COMPLETED"));
        });
        if (!e.request().equals(req)) {
            throw new DuplicateKeyMismatchException(key);
        }
        return e.response();
    }
}

@RestController
@RequestMapping("/api/transfers")
class TransferController {
    private final TransferService service;

    TransferController(TransferService service) {
        this.service = service;
    }

    @PostMapping
    ResponseEntity<TransferResponse> create(
            @RequestHeader("Idempotency-Key") String key,
            @Valid @RequestBody TransferRequest request) {
        TransferResponse r = service.execute(key, request);
        return ResponseEntity.created(URI.create("/api/transfers/" + r.transferId())).body(r);
    }
}

@RestControllerAdvice
class ApiErrors {
    @ExceptionHandler(MethodArgumentNotValidException.class)
    ProblemDetail invalid(MethodArgumentNotValidException ex) {
        ProblemDetail pd = ProblemDetail.forStatusAndDetail(HttpStatus.BAD_REQUEST, "Validation failed");
        Map<String, String> fields = new java.util.LinkedHashMap<>();
        ex.getBindingResult().getFieldErrors()
                .forEach(f -> fields.put(f.getField(), String.valueOf(f.getDefaultMessage())));
        pd.setProperty("errors", fields);
        return pd;
    }

    @ExceptionHandler(DuplicateKeyMismatchException.class)
    ProblemDetail conflict(DuplicateKeyMismatchException ex) {
        return ProblemDetail.forStatusAndDetail(HttpStatus.UNPROCESSABLE_ENTITY, ex.getMessage());
    }
}
