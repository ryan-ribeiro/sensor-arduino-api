package com.github.ryanribeiro.sensor.config;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import io.swagger.v3.oas.models.Components;
import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.info.Info;
import io.swagger.v3.oas.models.security.SecurityRequirement;
import io.swagger.v3.oas.models.security.SecurityScheme;

/**
 * Documentação OpenAPI (Swagger UI em /swagger-ui/index.html).
 * Todos os endpoints usam o JWT do POST /login, exceto os marcados como públicos.
 */
@Configuration
public class OpenApiConfig {

    private static final String BEARER = "bearerAuth";

    @Bean
    public OpenAPI sensorOpenApi() {
        return new OpenAPI()
            .info(new Info()
                .title("Sensor Arduino API")
                .version("1.0.0")
                .description("API dos aparelhos bipe-esp32: envio e leitura de bipes (mensagens Morse), "
                    + "números sequenciais por destinatário, destinos e eventos de sensores.\n\n"
                    + "Para testar: faça POST /login, copie o accessToken e cole no botão **Authorize**."))
            .components(new Components().addSecuritySchemes(BEARER, new SecurityScheme()
                .type(SecurityScheme.Type.HTTP)
                .scheme("bearer")
                .bearerFormat("JWT")
                .description("accessToken devolvido por POST /login")))
            .addSecurityItem(new SecurityRequirement().addList(BEARER));
    }
}
