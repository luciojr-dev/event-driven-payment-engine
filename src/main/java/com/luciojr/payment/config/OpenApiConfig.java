package com.luciojr.payment.config;

import io.swagger.v3.oas.models.Components;
import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.info.Contact;
import io.swagger.v3.oas.models.info.Info;
import io.swagger.v3.oas.models.security.SecurityRequirement;
import io.swagger.v3.oas.models.security.SecurityScheme;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
public class OpenApiConfig {

    @Bean
    public OpenAPI customOpenAPI() {
        return new OpenAPI()
                .info(new Info()
                        .title("Event-Driven Payment Engine API")
                        .version("1.1.0")
                        .description("Demonstração de pagamentos assíncronos com Java 21, Kafka/Redpanda, "
                                + "PostgreSQL, transactional outbox, idempotência, antifraude explicável e DLQ. "
                                + "O gateway é sintético; nenhuma adquirente real é chamada.")
                        .contact(new Contact()
                                .name("Lucio Junior")
                                .url("https://github.com/luciojr-dev")))
                .components(new Components().addSecuritySchemes("ApiKeyAuth",
                        new SecurityScheme()
                                .type(SecurityScheme.Type.APIKEY)
                                .in(SecurityScheme.In.HEADER)
                                .name("X-API-Key")))
                .addSecurityItem(new SecurityRequirement().addList("ApiKeyAuth"));
    }
}
