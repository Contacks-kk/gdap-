package com.lxr.gdap.config;

import com.lxr.gdap.common.constant.SecurityConstants;
import io.swagger.v3.oas.models.Components;
import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.info.Contact;
import io.swagger.v3.oas.models.info.Info;
import io.swagger.v3.oas.models.security.SecurityRequirement;
import io.swagger.v3.oas.models.security.SecurityScheme;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * OpenAPI 3 / Swagger UI documentation configuration.
 */
@Configuration
public class OpenApiConfig {

    private static final String BEARER_SCHEME = "BearerAuth";
    private static final String API_TITLE = "GDAP Labor Contract E-Signing & Evidence Platform API";
    private static final String API_VERSION = "1.0.0";
    private static final String API_DESCRIPTION =
            "FISCO BCOS 2.x based electronic labor contract signing and trusted evidence verification API";
    private static final String CONTACT_NAME = "GDAP Backend";

    /**
     * Build OpenAPI metadata and JWT Bearer security definition.
     */
    @Bean
    public OpenAPI gdapOpenApi() {
        SecurityScheme bearerScheme = new SecurityScheme()
                .name(SecurityConstants.HEADER_AUTHORIZATION)
                .type(SecurityScheme.Type.HTTP)
                .scheme(SecurityConstants.SCHEME_BEARER)
                .bearerFormat(SecurityConstants.FORMAT_JWT);

        Info info = new Info()
                .title(API_TITLE)
                .version(API_VERSION)
                .description(API_DESCRIPTION)
                .contact(new Contact().name(CONTACT_NAME));

        return new OpenAPI()
                .info(info)
                .addSecurityItem(new SecurityRequirement().addList(BEARER_SCHEME))
                .components(new Components().addSecuritySchemes(BEARER_SCHEME, bearerScheme));
    }
}
