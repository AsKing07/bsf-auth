-- BSF-97 — Entités de l'entreprise, et entité d'un compte (D-100, amende D-051).
--
-- Une entité est un service ou une direction. Un compte (alternant, tuteur, porteur, sponsor) peut y être
-- rattaché ; ce n'est jamais obligatoire. L'entité d'un SUJET est enregistrée dans la base du Portail, par son code.

CREATE TABLE entity (
    code   varchar(30)  NOT NULL,
    label  varchar(100) NOT NULL,
    active boolean      NOT NULL DEFAULT true,  -- false : n'est plus proposée, mais reste lisible
    CONSTRAINT entity_pk PRIMARY KEY (code),
    -- Même format que subject.entity_code dans la base du Portail.
    CONSTRAINT entity_code_format CHECK (code ~ '^[A-Z][A-Z0-9_]*$'),
    CONSTRAINT entity_label_not_blank CHECK (char_length(btrim(label)) > 0)
);

ALTER TABLE app_user
    ADD COLUMN entity_code varchar(30),
    ADD CONSTRAINT app_user_entity_fk FOREIGN KEY (entity_code) REFERENCES entity (code);

-- Donnée de référence, comme le catalogue des rôles : le service la lit, une migration la modifie.
REVOKE INSERT, UPDATE ON entity FROM ${appRole};
