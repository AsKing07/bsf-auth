-- BSF-53 — Données de référence : le catalogue des rôles globaux (§6.14).
-- Ce sont des données de référence, pas des comptes : aucune migration ne crée de compte (D-045, RG-22).
-- Liste du MVP, identique à l'énumération RoleCode du contrat publié (bsf-contracts/auth/openapi.yaml, BSF-11).
-- Les rôles hors MVP (MANAGER, COLLABORATEUR, RH) entreront par une migration le jour où ils seront engagés.

INSERT INTO role (code, label) VALUES
    ('ADMINISTRATEUR', 'Administrateur'),
    ('RESPONSABLE_PEDAGOGIQUE', 'Responsable pédagogique'),
    ('REFERENT_M2I', 'Référent M2I'),
    ('REFERENT_MAALSI', 'Référent MAALSI'),
    ('PORTEUR', 'Porteur de sujet'),
    ('ALTERNANT', 'Alternant'),
    ('TUTEUR', 'Tuteur'),
    ('EXPERT', 'Expert');
