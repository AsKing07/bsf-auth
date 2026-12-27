package fr.bsf.auth.entity;

/**
 * Un service ou une direction de l'entreprise (D-100), tel que l'API le renvoie : schéma {@code Entity} du contrat.
 *
 * @param active {@code false} : à ne plus proposer dans un formulaire, mais toujours lisible
 */
record Entity(String code, String label, boolean active) {}
