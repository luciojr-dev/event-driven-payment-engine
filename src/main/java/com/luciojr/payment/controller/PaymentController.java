package com.luciojr.payment.controller;

import com.luciojr.payment.domain.PaymentStatus;
import com.luciojr.payment.dto.DlqRecordDTO;
import com.luciojr.payment.dto.PaymentRequestDTO;
import com.luciojr.payment.dto.PaymentResponseDTO;
import com.luciojr.payment.dto.ReconciliationSummaryDTO;
import com.luciojr.payment.dto.ReplayDlqRequestDTO;
import com.luciojr.payment.service.PaymentService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.data.web.PagedModel;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/payments")
@Tag(name = "Payments API", description = "Ingestão assíncrona, consulta, DLQ e reconciliação operacional")
public class PaymentController {

    private final PaymentService paymentService;

    public PaymentController(PaymentService paymentService) {
        this.paymentService = paymentService;
    }

    @PostMapping
    @Operation(summary = "Enviar solicitação de pagamento assíncrono",
            description = "Persiste pagamento, idempotência e outbox na mesma transação e retorna HTTP 202.")
    @ApiResponses({
            @ApiResponse(responseCode = "202", description = "Pagamento aceito para processamento"),
            @ApiResponse(responseCode = "400", description = "Dados inválidos"),
            @ApiResponse(responseCode = "401", description = "Chave de API ausente ou inválida"),
            @ApiResponse(responseCode = "409", description = "Idempotency-Key reutilizada com dados diferentes")
    })
    public ResponseEntity<PaymentResponseDTO> submitPayment(
            @Parameter(description = "Chave única de idempotência", required = true)
            @RequestHeader("Idempotency-Key") String idempotencyKey,
            @Valid @RequestBody PaymentRequestDTO request) {
        return ResponseEntity.status(HttpStatus.ACCEPTED)
                .body(paymentService.processPayment(idempotencyKey, request));
    }

    @GetMapping
    @Operation(summary = "Listar pagamentos com paginação e filtro opcional por status")
    public ResponseEntity<PagedModel<PaymentResponseDTO>> listPayments(
            @RequestParam(required = false) PaymentStatus status,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size) {
        return ResponseEntity.ok(new PagedModel<>(paymentService.listPayments(status, page, size)));
    }

    @GetMapping("/dlq")
    @Operation(summary = "Listar registros da DLQ (operador)")
    public ResponseEntity<PagedModel<DlqRecordDTO>> listDlqRecords(
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size) {
        return ResponseEntity.ok(new PagedModel<>(paymentService.listDlq(page, size)));
    }

    @PostMapping("/dlq/{recordId}/replay")
    @Operation(summary = "Reprocessar registro da DLQ com auditoria (operador)")
    public ResponseEntity<PaymentResponseDTO> replayDlq(
            @PathVariable Long recordId,
            @Valid @RequestBody ReplayDlqRequestDTO request) {
        return ResponseEntity.status(HttpStatus.ACCEPTED)
                .body(paymentService.replayDlq(recordId, request));
    }

    @GetMapping("/reconciliation/summary")
    @Operation(summary = "Resumo operacional para reconciliação interna (operador)")
    public ResponseEntity<ReconciliationSummaryDTO> reconciliationSummary() {
        return ResponseEntity.ok(paymentService.reconciliationSummary());
    }

    @GetMapping("/{paymentId}")
    @Operation(summary = "Consultar status atual de um pagamento por ID")
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "Pagamento recuperado"),
            @ApiResponse(responseCode = "404", description = "Pagamento não encontrado")
    })
    public ResponseEntity<PaymentResponseDTO> getPaymentStatus(@PathVariable String paymentId) {
        return paymentService.getPaymentById(paymentId)
                .map(ResponseEntity::ok)
                .orElse(ResponseEntity.notFound().build());
    }
}
