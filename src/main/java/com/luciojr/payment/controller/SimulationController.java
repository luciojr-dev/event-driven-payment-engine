package com.luciojr.payment.controller;

import com.luciojr.payment.config.PaymentProperties;
import com.luciojr.payment.domain.PaymentMethod;
import com.luciojr.payment.dto.CardDTO;
import com.luciojr.payment.dto.PaymentRequestDTO;
import com.luciojr.payment.dto.PaymentResponseDTO;
import com.luciojr.payment.service.PaymentService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Endpoints de demonstração. Exigem papel de operador e só funcionam quando
 * {@code payment.simulation.enabled=true}. Todos os dados são sintéticos.
 */
@RestController
@RequestMapping("/api/v1/payments/simulate")
@Tag(name = "Simulation", description = "Cenários sintéticos para demonstração local")
public class SimulationController {

    private final PaymentService paymentService;
    private final PaymentProperties properties;

    public SimulationController(PaymentService paymentService, PaymentProperties properties) {
        this.paymentService = paymentService;
        this.properties = properties;
    }

    @PostMapping("/preset/{scenario}")
    @Operation(summary = "Gerar transação sintética por cenário",
            description = "approve, antifraud, insufficient-funds, timeout-dlq ou idempotent-repeat")
    public ResponseEntity<Map<String, Object>> simulatePreset(@PathVariable String scenario) {
        ResponseEntity<Map<String, Object>> disabled = disabledResponse();
        if (disabled != null) {
            return disabled;
        }

        CardDTO syntheticCard = new CardDTO("CLIENTE DEMONSTRACAO", "4111111111111111", "12/30", "123");
        String normalized = scenario.toLowerCase();
        PaymentRequestDTO request = switch (normalized) {
            case "approve" -> request("cust_demo_approved", "189.90", syntheticCard);
            case "antifraud" -> request("cust_demo_risk", "8500.00", syntheticCard);
            case "insufficient-funds" -> request("cust_demo_insufficient", "404.00", syntheticCard);
            case "timeout-dlq" -> request("cust_demo_timeout", "999.99", syntheticCard);
            case "idempotent-repeat" -> request("cust_demo_idempotent", "120.00", syntheticCard);
            default -> throw new IllegalArgumentException("Cenário de simulação desconhecido: " + scenario);
        };

        Map<String, Object> result = new LinkedHashMap<>();
        result.put("scenario", normalized);
        result.put("syntheticData", true);
        if (normalized.equals("idempotent-repeat")) {
            String fixedKey = "sim-idemp-" + UUID.randomUUID();
            PaymentResponseDTO first = paymentService.processPayment(fixedKey, request);
            PaymentResponseDTO second = paymentService.processPayment(fixedKey, request);
            result.put("firstCallResponse", first);
            result.put("secondCallResponse", second);
            result.put("observation",
                    "A segunda chamada retornou o mesmo paymentId sem criar outro pagamento ou evento.");
            return ResponseEntity.ok(result);
        }

        result.put("paymentResponse",
                paymentService.processPayment("sim-" + UUID.randomUUID(), request));
        return ResponseEntity.ok(result);
    }

    @PostMapping("/burst/{count}")
    @Operation(summary = "Disparar rajada sintética limitada a 50 pagamentos")
    public ResponseEntity<Map<String, Object>> simulateBurst(@PathVariable int count) {
        ResponseEntity<Map<String, Object>> disabled = disabledResponse();
        if (disabled != null) {
            return disabled;
        }
        int safeCount = Math.min(Math.max(count, 1), 50);
        CardDTO syntheticCard = new CardDTO("CLIENTE DEMONSTRACAO", "4111111111111111", "12/30", "123");
        List<PaymentResponseDTO> results = new ArrayList<>();
        for (int i = 1; i <= safeCount; i++) {
            BigDecimal amount = BigDecimal.valueOf(50L + (i * 15L)).setScale(2);
            PaymentMethod method = i % 3 == 0 ? PaymentMethod.PIX : PaymentMethod.CREDIT_CARD;
            PaymentRequestDTO request = new PaymentRequestDTO(
                    "cust_demo_burst_" + i, amount, "BRL", method,
                    method == PaymentMethod.CREDIT_CARD ? syntheticCard : null);
            results.add(paymentService.processPayment("burst-" + UUID.randomUUID(), request));
        }
        Map<String, Object> response = new LinkedHashMap<>();
        response.put("syntheticData", true);
        response.put("totalDispatched", safeCount);
        response.put("message", "Pagamentos sintéticos registrados na outbox para publicação assíncrona.");
        response.put("items", results);
        return ResponseEntity.ok(response);
    }

    private PaymentRequestDTO request(String customerId, String amount, CardDTO card) {
        return new PaymentRequestDTO(customerId, new BigDecimal(amount), "BRL",
                PaymentMethod.CREDIT_CARD, card);
    }

    private ResponseEntity<Map<String, Object>> disabledResponse() {
        if (properties.simulation() != null && properties.simulation().enabled()) {
            return null;
        }
        return ResponseEntity.status(HttpStatus.FORBIDDEN).body(Map.of(
                "status", 403,
                "error", "Forbidden",
                "message", "Simulações estão desabilitadas neste ambiente."));
    }
}
