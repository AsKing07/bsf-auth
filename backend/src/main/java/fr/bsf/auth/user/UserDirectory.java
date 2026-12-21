package fr.bsf.auth.user;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * Annuaire des comptes. Implémentation en mémoire tant que la base n'existe pas (BSF-53) ;
 * l'implémentation PostgreSQL la remplacera sans changer les appelants.
 */
public interface UserDirectory {

    /** Recherche par adresse, sans tenir compte de la casse. */
    Optional<BsfUser> findByEmail(String email);

    Optional<BsfUser> findById(UUID id);

    List<BsfUser> findAll();
}
