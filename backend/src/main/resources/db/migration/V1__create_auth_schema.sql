-- BSF-53 — Schéma initial de la base de bsf-auth.
--
-- Traduit le modèle figé par D-051 (BSF-57), avec ses amendements (D-060, D-068, D-071, D-072).
-- Contenu des colonnes : claude/DATA_DICTIONARY.md §6.13 à §6.18 ; noms physiques : claude/DATA_MODEL-EN.md ;
-- contraintes et règles de gestion : DATA_MODEL.md §3.3 et §3.5.
--
-- Règles de lecture :
--   - une migration fusionnée dans main ne se modifie JAMAIS : toute correction passe par une nouvelle migration ;
--   - AUCUN compte n'est créé par une migration (D-045, RG-22). Le premier administrateur est créé au démarrage
--     à partir de variables d'environnement ; les comptes fictifs de développement ne sont pas des migrations ;
--   - aucun compte n'est supprimé : il est désactivé (RG-19). C'est ce qui rend sûres les références sans clé
--     étrangère que le Portail et le Passeport tiennent vers app_user.id ;
--   - les codes d'énumération restent en français (D-074).

-- ---------------------------------------------------------------------------------------------------------
-- Comptes. app_user.id est le claim sub des jetons, la clé commune des trois produits (RG-23). §6.13
-- ---------------------------------------------------------------------------------------------------------
CREATE TABLE app_user (
    id                   uuid         NOT NULL DEFAULT gen_random_uuid(),
    email                varchar(254) NOT NULL,
    last_name            varchar(100) NOT NULL,
    first_name           varchar(100) NOT NULL,
    cohort               varchar(50),            -- promotion : affichage et recherche, sans unicité
    program_code         varchar(20),            -- formation d'un alternant (D-068, RG-27)
    status               varchar(12)  NOT NULL DEFAULT 'INVITE',
    password_hash        varchar(255),           -- haché (DelegatingPasswordEncoder), jamais en clair
    must_change_password boolean      NOT NULL DEFAULT false,
    password_changed_at  timestamptz,            -- invalide les jetons émis avant (BSF-21)
    created_at           timestamptz  NOT NULL DEFAULT now(),
    created_by           uuid,                   -- NULL pour le premier administrateur (D-045)
    deactivated_at       timestamptz,
    deactivated_by       uuid,
    anonymized_at        timestamptz,            -- RGPD : durée de conservation encore ouverte
    CONSTRAINT app_user_pk PRIMARY KEY (id),
    CONSTRAINT app_user_email_format CHECK (email ~ '^[^@[:space:]]+@[^@[:space:]]+\.[^@[:space:]]+$'),
    CONSTRAINT app_user_last_name_not_blank CHECK (char_length(btrim(last_name)) > 0),
    CONSTRAINT app_user_first_name_not_blank CHECK (char_length(btrim(first_name)) > 0),
    -- Trois états (§6.13). Seul ACTIF se connecte.
    CONSTRAINT app_user_status_check CHECK (status IN ('INVITE', 'ACTIF', 'DESACTIVE')),
    CONSTRAINT app_user_program_code_check CHECK (program_code IN ('M2I', 'MAALSI')),
    -- Un compte actif a un mot de passe ; un compte invité n'en a pas encore.
    CONSTRAINT app_user_active_has_password CHECK (status <> 'ACTIF' OR password_hash IS NOT NULL),
    CONSTRAINT app_user_deactivated_at_iff_deactivated CHECK ((status = 'DESACTIVE') = (deactivated_at IS NOT NULL)),
    CONSTRAINT app_user_created_by_fk FOREIGN KEY (created_by) REFERENCES app_user (id),
    CONSTRAINT app_user_deactivated_by_fk FOREIGN KEY (deactivated_by) REFERENCES app_user (id)
);

-- L'adresse est l'identifiant de connexion : unique sans tenir compte de la casse.
CREATE UNIQUE INDEX app_user_email_lower_uq ON app_user (lower(email));

-- ---------------------------------------------------------------------------------------------------------
-- Catalogue des rôles globaux — donnée de référence, chargée par V2. §6.14
-- ---------------------------------------------------------------------------------------------------------
CREATE TABLE role (
    code  varchar(40)  NOT NULL,
    label varchar(100) NOT NULL,
    CONSTRAINT role_pk PRIMARY KEY (code),
    CONSTRAINT role_label_not_blank CHECK (char_length(btrim(label)) > 0)
);

-- ---------------------------------------------------------------------------------------------------------
-- Rôles d'un compte, par périodes : un retrait est daté, l'historique survit (RG-20, BSF-22). §6.15
-- ---------------------------------------------------------------------------------------------------------
CREATE TABLE user_role (
    id         uuid        NOT NULL DEFAULT gen_random_uuid(),
    user_id    uuid        NOT NULL,
    role_code  varchar(40) NOT NULL,
    granted_at timestamptz NOT NULL DEFAULT now(),
    granted_by uuid,                 -- NULL pour le premier administrateur
    revoked_at timestamptz,
    revoked_by uuid,
    CONSTRAINT user_role_pk PRIMARY KEY (id),
    CONSTRAINT user_role_user_fk FOREIGN KEY (user_id) REFERENCES app_user (id),
    CONSTRAINT user_role_role_fk FOREIGN KEY (role_code) REFERENCES role (code),
    CONSTRAINT user_role_granted_by_fk FOREIGN KEY (granted_by) REFERENCES app_user (id),
    CONSTRAINT user_role_revoked_by_fk FOREIGN KEY (revoked_by) REFERENCES app_user (id),
    CONSTRAINT user_role_revoked_after_granted CHECK (revoked_at IS NULL OR revoked_at >= granted_at),
    -- RG-20 : un retrait est historisé avec son auteur.
    CONSTRAINT user_role_revoked_by_iff_revoked CHECK ((revoked_at IS NULL) = (revoked_by IS NULL))
);

-- Un rôle en vigueur une seule fois par compte. Le claim roles liste les lignes non retirées (D-043).
CREATE UNIQUE INDEX user_role_one_active_uq ON user_role (user_id, role_code) WHERE revoked_at IS NULL;

-- ---------------------------------------------------------------------------------------------------------
-- Jetons à usage unique : invitation et réinitialisation (D-020, RG-21). §6.16
-- Seul le SHA-256 du jeton est stocké ; le jeton en clair n'existe que dans le lien envoyé.
-- ---------------------------------------------------------------------------------------------------------
CREATE TABLE one_time_token (
    id         uuid        NOT NULL DEFAULT gen_random_uuid(),
    user_id    uuid        NOT NULL,
    type       varchar(20) NOT NULL,
    token_hash char(64)    NOT NULL,
    expires_at timestamptz NOT NULL,
    used_at    timestamptz,
    revoked_at timestamptz,
    created_at timestamptz NOT NULL DEFAULT now(),
    created_by uuid,                 -- l'administrateur pour une invitation ; NULL pour une réinitialisation
    CONSTRAINT one_time_token_pk PRIMARY KEY (id),
    CONSTRAINT one_time_token_user_fk FOREIGN KEY (user_id) REFERENCES app_user (id),
    CONSTRAINT one_time_token_created_by_fk FOREIGN KEY (created_by) REFERENCES app_user (id),
    CONSTRAINT one_time_token_type_check CHECK (type IN ('INVITATION', 'REINITIALISATION')),
    CONSTRAINT one_time_token_hash_hex CHECK (token_hash ~ '^[0-9a-f]{64}$'),
    CONSTRAINT one_time_token_hash_uq UNIQUE (token_hash)
);

-- Un seul jeton valable par compte et par parcours : émettre un nouveau jeton révoque le précédent.
CREATE UNIQUE INDEX one_time_token_one_valid_uq ON one_time_token (user_id, type)
    WHERE used_at IS NULL AND revoked_at IS NULL;

-- ---------------------------------------------------------------------------------------------------------
-- Tutorat : un tuteur suit un alternant, indépendamment des projets (D-060). §6.18
-- ---------------------------------------------------------------------------------------------------------
CREATE TABLE tutorship (
    id            uuid        NOT NULL DEFAULT gen_random_uuid(),
    tutor_id      uuid        NOT NULL,
    apprentice_id uuid        NOT NULL,
    start_at      timestamptz NOT NULL DEFAULT now(),
    end_at        timestamptz,
    created_by    uuid        NOT NULL,  -- l'administrateur (D-060)
    created_at    timestamptz NOT NULL DEFAULT now(),
    closed_by     uuid,
    CONSTRAINT tutorship_pk PRIMARY KEY (id),
    CONSTRAINT tutorship_tutor_fk FOREIGN KEY (tutor_id) REFERENCES app_user (id),
    CONSTRAINT tutorship_apprentice_fk FOREIGN KEY (apprentice_id) REFERENCES app_user (id),
    CONSTRAINT tutorship_created_by_fk FOREIGN KEY (created_by) REFERENCES app_user (id),
    CONSTRAINT tutorship_closed_by_fk FOREIGN KEY (closed_by) REFERENCES app_user (id),
    CONSTRAINT tutorship_not_self CHECK (tutor_id <> apprentice_id),
    CONSTRAINT tutorship_end_after_start CHECK (end_at IS NULL OR end_at >= start_at),
    CONSTRAINT tutorship_closed_by_iff_ended CHECK ((end_at IS NULL) = (closed_by IS NULL))
);

-- D-071 : un seul tuteur actif par alternant ; un tuteur peut suivre plusieurs alternants.
CREATE UNIQUE INDEX tutorship_one_active_tutor_uq ON tutorship (apprentice_id) WHERE end_at IS NULL;
CREATE INDEX tutorship_active_by_tutor_idx ON tutorship (tutor_id) WHERE end_at IS NULL;
