package fr.bsf.auth.account;

import io.swagger.v3.oas.annotations.Operation;
import java.util.UUID;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** {@code PUT /api/v1/me/password} — contrat BSF-11, route {@code changePassword} (D-092). */
@RestController
@RequestMapping("/api/v1/me")
public class PasswordController {

    /** Corps de la requête. Les mots de passe ne sont jamais journalisés ni renvoyés. */
    public record PasswordChange(String currentPassword, String newPassword) {
        @Override
        public String toString() {
            return "PasswordChange[***]";
        }
    }

    private final PasswordChangeService service;

    public PasswordController(PasswordChangeService service) {
        this.service = service;
    }

    @PutMapping("/password")
    @Operation(summary = "Changer son mot de passe")
    public ResponseEntity<Void> changePassword(@AuthenticationPrincipal Jwt jwt, @RequestBody PasswordChange body) {
        service.change(UUID.fromString(jwt.getSubject()), body.currentPassword(), body.newPassword());
        return ResponseEntity.noContent().build();
    }
}
