package com.luciojr.payment.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record ReplayDlqRequestDTO(
        @NotBlank(message = "Informe quem está solicitando o reprocessamento")
        @Size(max = 128, message = "actor deve ter no máximo 128 caracteres")
        String actor,

        @NotBlank(message = "Informe o motivo do reprocessamento")
        @Size(max = 512, message = "reason deve ter no máximo 512 caracteres")
        String reason
) {
}
