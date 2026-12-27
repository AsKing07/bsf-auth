package fr.bsf.auth.entity;

import io.swagger.v3.oas.annotations.Operation;
import java.text.Collator;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * {@code GET /api/v1/entities} — route {@code listEntities} du contrat (BSF-97). Ouverte à tout utilisateur connecté :
 * la chaîne de sécurité de {@code /api/**} exige déjà un jeton valide. La modification de la liste viendra avec BSF-98.
 */
@RestController
@RequestMapping("/api/v1/entities")
class EntityController {

    private final JdbcClient jdbc;

    EntityController(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    /** Toutes les entités, inactives comprises : des comptes et des sujets peuvent encore les porter. */
    @GetMapping
    @Operation(summary = "Lister les entités")
    List<Entity> list() {
        // Tri fait ici, en ordre français : celui de la base dépend de son installation (« É » après « Z », parfois).
        Comparator<Entity> byLabel = Comparator.comparing(Entity::label, Collator.getInstance(Locale.FRENCH));
        return jdbc.sql("SELECT code, label, active FROM entity").query(Entity.class).stream()
                .sorted(byLabel)
                .toList();
    }
}
