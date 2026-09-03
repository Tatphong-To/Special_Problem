package com.food.backend.config;

import io.swagger.v3.oas.annotations.OpenAPIDefinition;
import io.swagger.v3.oas.annotations.enums.SecuritySchemeType;
import io.swagger.v3.oas.annotations.info.Info;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.security.SecurityScheme;
import org.springframework.context.annotation.Configuration;

/**
 * Swagger UI: /swagger-ui.html — OpenAPI JSON: /v3/api-docs (paths ต้อง permitAll ใน SecurityConfig).
 *
 * ทุก endpoint แสดงเป็น "ต้องใส่ JWT" โดย default (@OpenAPIDefinition.security). endpoint ที่ public
 * (`/api/auth/**`, browse/search) override ด้วย `@Operation(security = {})` ที่ controller/method.
 * ใน Swagger UI กดปุ่ม "Authorize" → paste access token → try-it-out จะแนบ `Authorization: Bearer <token>`.
 */
@Configuration
@OpenAPIDefinition(
        info = @Info(
                title = "Meal Recommendation API",
                version = "v1",
                description = "ระบบแนะนำเมนูอาหารด้วย LLM — auth, profile/BMI, browse/search, recommendation"
        ),
        security = @SecurityRequirement(name = "bearerAuth")
)
@SecurityScheme(
        name = "bearerAuth",
        type = SecuritySchemeType.HTTP,
        scheme = "bearer",
        bearerFormat = "JWT"
)
public class OpenApiConfig {
}
