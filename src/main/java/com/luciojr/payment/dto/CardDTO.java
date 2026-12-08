package com.luciojr.payment.dto;

import com.fasterxml.jackson.annotation.JsonAlias;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

/**
 * Dados de cartão apenas para a simulação local. Em produção, PAN/CVV não
 * devem trafegar por esta API: o cliente usaria tokenização do provedor.
 * Aqui eles nunca são persistidos nem registrados em log.
 */
public record CardDTO(
        @NotBlank(message = "O nome impresso no cartão é obrigatório")
        @Size(max = 80, message = "O nome impresso deve ter no máximo 80 caracteres")
        @JsonAlias("holder_name")
        String holderName,

        @NotBlank(message = "O número do cartão é obrigatório")
        @Pattern(regexp = "[0-9 ]{13,23}", message = "O número do cartão deve conter apenas dígitos e espaços")
        @JsonAlias("card_number")
        String cardNumber,

        @NotBlank(message = "A data de expiração é obrigatória")
        @Pattern(regexp = "(0[1-9]|1[0-2])/[0-9]{2}", message = "A expiração deve estar no formato MM/AA")
        @JsonAlias("expiration_date")
        String expirationDate,

        @NotBlank(message = "O código CVV é obrigatório")
        @Pattern(regexp = "[0-9]{3,4}", message = "O CVV deve ter 3 ou 4 dígitos")
        String cvv
) {
    public String digitsOnly() {
        return cardNumber == null ? "" : cardNumber.replaceAll("\\D", "");
    }

    public String toMaskedNumber() {
        String clean = digitsOnly();
        if (clean.length() < 4) {
            return "****";
        }
        return "**** **** **** " + clean.substring(clean.length() - 4);
    }
}
