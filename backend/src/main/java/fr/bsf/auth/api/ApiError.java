package fr.bsf.auth.api;

import java.time.Instant;

/**
 * Format d'erreur commun du programme ({@code API_CONTRACTS.md} §1, schéma {@code Error} du contrat).
 * {@code code} est stable et en français (D-074) ; {@code message} est destiné à l'affichage.
 * Aucune trace technique n'est jamais exposée.
 */
public record ApiError(Instant timestamp, int status, String code, String message, String path) {

    /** Sérialisation sans dépendre de Jackson : utilisée par les filtres de sécurité (401, 403). */
    public String toJson() {
        return "{\"timestamp\":\"" + timestamp + "\",\"status\":" + status
                + ",\"code\":\"" + escape(code) + "\",\"message\":\"" + escape(message)
                + "\",\"path\":\"" + escape(path) + "\"}";
    }

    private static String escape(String value) {
        StringBuilder out = new StringBuilder(value.length() + 8);
        for (char c : value.toCharArray()) {
            switch (c) {
                case '"' -> out.append("\\\"");
                case '\\' -> out.append("\\\\");
                case '\n' -> out.append("\\n");
                case '\r' -> out.append("\\r");
                case '\t' -> out.append("\\t");
                default -> {
                    if (c < 0x20) {
                        out.append(String.format("\\u%04x", (int) c));
                    } else {
                        out.append(c);
                    }
                }
            }
        }
        return out.toString();
    }
}
