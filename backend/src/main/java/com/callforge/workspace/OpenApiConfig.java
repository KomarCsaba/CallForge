package com.callforge.workspace;

import io.swagger.v3.core.converter.ModelConverter;
import io.swagger.v3.core.util.Json;
import io.swagger.v3.oas.models.Components;
import io.swagger.v3.oas.models.media.Schema;
import org.jspecify.annotations.Nullable;
import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.info.Info;
import io.swagger.v3.oas.models.media.StringSchema;
import io.swagger.v3.oas.models.parameters.Parameter;
import io.swagger.v3.oas.models.security.SecurityRequirement;
import io.swagger.v3.oas.models.security.SecurityScheme;
import org.springdoc.core.customizers.OperationCustomizer;
import org.springdoc.core.utils.SpringDocUtils;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.web.csrf.CsrfToken;

import java.lang.reflect.RecordComponent;
import java.util.Arrays;

/** OpenAPI document: documents WorkspaceAccess as the X-Workspace-Id header and the session cookie. */
@Configuration
class OpenApiConfig {

    static {
        SpringDocUtils.getConfig().addRequestWrapperToIgnore(WorkspaceAccess.class, CsrfToken.class);
    }

    @Bean
    OpenAPI callforgeOpenApi() {
        return new OpenAPI()
                .info(new Info().title("CallForge API").version("v1")
                        .description("Cold calling CRM. Authenticate with POST /api/v1/auth/login (session cookie); "
                                + "send the XSRF-TOKEN cookie value in the X-XSRF-TOKEN header on mutating requests."))
                .components(new Components().addSecuritySchemes("session",
                        new SecurityScheme().type(SecurityScheme.Type.APIKEY).in(SecurityScheme.In.COOKIE)
                                .name("CALLFORGE_SESSION")))
                .addSecurityItem(new SecurityRequirement().addList("session"));
    }

    /**
     * Marks every record component as required unless it is annotated with JSpecify's {@code @Nullable},
     * so the generated TypeScript types distinguish guaranteed fields from optional ones.
     */
    @Bean
    ModelConverter recordNullability() {
        return (type, context, chain) -> {
            Schema<?> schema = chain.hasNext() ? chain.next().resolve(type, context, chain) : null;
            if (schema == null) return null;
            Class<?> raw = Json.mapper().constructType(type.getType()).getRawClass();
            if (!raw.isRecord() || !raw.getName().startsWith("com.callforge")) return schema;
            Schema<?> target = schema.get$ref() == null ? schema
                    : context.getDefinedModels().get(schema.get$ref().substring(schema.get$ref().lastIndexOf('/') + 1));
            if (target == null || target.getProperties() == null) return schema;
            for (RecordComponent component : raw.getRecordComponents()) {
                boolean nullable = component.getAnnotatedType().isAnnotationPresent(Nullable.class);
                if (!nullable && target.getProperties().containsKey(component.getName())
                        && (target.getRequired() == null || !target.getRequired().contains(component.getName()))) {
                    target.addRequiredItem(component.getName());
                }
            }
            return schema;
        };
    }

    @Bean
    OperationCustomizer workspaceHeader() {
        return (operation, handlerMethod) -> {
            boolean needsWorkspace = Arrays.stream(handlerMethod.getMethodParameters())
                    .anyMatch(p -> p.getParameterType().equals(WorkspaceAccess.class));
            if (needsWorkspace) {
                operation.addParametersItem(new Parameter().in("header").name(WorkspaceAccess.HEADER).required(true)
                        .description("Workspace the request acts in").schema(new StringSchema().format("uuid")));
            }
            return operation;
        };
    }
}
