package fr.bsf.auth.swagger;

import fr.bsf.auth.api.ApiError;
import io.swagger.v3.core.converter.ModelConverters;
import io.swagger.v3.oas.models.Components;
import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.Operation;
import io.swagger.v3.oas.models.info.Info;
import io.swagger.v3.oas.models.media.Content;
import io.swagger.v3.oas.models.media.MediaType;
import io.swagger.v3.oas.models.media.Schema;
import io.swagger.v3.oas.models.responses.ApiResponse;
import io.swagger.v3.oas.models.security.SecurityRequirement;
import io.swagger.v3.oas.models.security.SecurityScheme;
import org.springdoc.core.customizers.OpenApiCustomizer;
import org.springdoc.core.customizers.OperationCustomizer;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpMethod;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.web.SecurityFilterChain;

/**
 * Page Swagger : la liste des routes, à lire et à essayer (BSF-104). Active seulement si {@code BSF_SWAGGER=true}. Sinon
 * cette classe n'est pas chargée, et la page n'existe pas.
 *
 * <p>Rien à ajouter ici pour une nouvelle route : elle apparaît seule.
 */
@Configuration
@ConditionalOnProperty(name = "bsf.swagger.enabled", havingValue = "true")
class SwaggerConfig {

    private static final String TOKEN = "jeton";

    /** Seules la page et sa description se lisent sans jeton. Les routes de l'API gardent leurs propres règles. */
    @Bean
    @Order(0)
    SecurityFilterChain swaggerSecurity(HttpSecurity http) throws Exception {
        http.securityMatcher("/", "/swagger-ui/**", "/swagger-ui.html", "/v3/api-docs/**")
                .authorizeHttpRequests((authorize) -> authorize
                        .requestMatchers(HttpMethod.GET)
                        .permitAll()
                        .anyRequest()
                        .denyAll())
                .sessionManagement((session) -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .csrf((csrf) -> csrf.disable());
        return http.build();
    }

    @Bean
    OpenAPI description() {
        return new OpenAPI()
                .info(new Info()
                        .title("API de bsf-auth")
                        .version("développement")
                        .description("Pour essayer une route : cliquer sur « Authorize » et coller son jeton. Le README"
                                + " explique où le trouver."))
                .components(new Components()
                        .addSecuritySchemes(
                                TOKEN,
                                new SecurityScheme()
                                        .type(SecurityScheme.Type.HTTP)
                                        .scheme("bearer")
                                        .bearerFormat("JWT")))
                .addSecurityItem(new SecurityRequirement().addList(TOKEN));
    }

    /** Le format d'erreur commun, décrit une seule fois. */
    @Bean
    OpenApiCustomizer errorFormat() {
        return (api) -> ModelConverters.getInstance(true)
                .readAll(ApiError.class)
                .forEach((name, schema) -> api.getComponents().addSchemas(name, schema));
    }

    /** Ajoute à chaque route les refus possibles. */
    @Bean
    OperationCustomizer commonAnswers() {
        return (operation, route) -> {
            boolean hasBody = operation.getRequestBody() != null;
            boolean hasParameters = operation.getParameters() != null
                    && !operation.getParameters().isEmpty();
            if (hasBody || hasParameters) {
                refusal(operation, "400", "Requête invalide");
            }
            refusal(operation, "401", "Jeton absent, expiré ou invalide");
            refusal(operation, "403", "Pas le droit");
            return operation;
        };
    }

    /** N'écrase pas une réponse déjà décrite sur la route. */
    private static void refusal(Operation operation, String status, String text) {
        Schema<?> error = new Schema<>().$ref("#/components/schemas/ApiError");
        operation
                .getResponses()
                .putIfAbsent(
                        status,
                        new ApiResponse()
                                .description(text)
                                .content(
                                        new Content().addMediaType("application/json", new MediaType().schema(error))));
    }
}
