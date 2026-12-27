package fr.bsf.auth.user;

import java.util.Optional;
import java.util.UUID;

/** Annuaire des comptes, en lecture. */
public interface UserDirectory {

    /** Recherche par adresse, sans tenir compte de la casse. */
    Optional<BsfUser> findByEmail(String email);

    Optional<BsfUser> findById(UUID id);
}
