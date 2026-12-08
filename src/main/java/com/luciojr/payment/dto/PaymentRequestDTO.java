package com.luciojr.payment.dto;

import com.fasterxml.jackson.annotation.JsonAlias;
import com.luciojr.payment.domain.PaymentMethod;
import jakarta.validation.Valid;
import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

import java.math.BigDecimal;

public record PaymentRequestDTO(
        @NotBlank(message = "O ID do cliente (customer_id) é obrigatório")
        @Size(max = 64, message = "customer_id deve ter no máximo 64 caracteres")
        @Pattern(regexp = "[A-Za-z0-9._-]+", message = "customer_id contém caracteres inválidos")
        @JsonAlias("customer_id")
        String customerId,

        @NotNull(message = "O valor do pagamento (amount) é obrigatório")
        @DecimalMin(value = "0.01", message = "O valor deve ser maior que zero")
        @DecimalMax(value = "9999999999.99", message = "O valor excede o limite suportado")
        @Digits(integer = 10, fraction = 2, message = "O valor deve ter no máximo duas casas decimais")
        BigDecimal amount,

        @Pattern(regexp = "(?i)BRL", message = "Nesta versão, apenas BRL é suportado")
        String currency,

        @NotNull(message = "O método de pagamento (payment_method) é obrigatório")
        @JsonAlias("payment_method")
        PaymentMethod paymentMethod,

        @Valid
        CardDTO card
) {
    public String getEffectiveCurrency() {
        return "BRL";
    }
}
