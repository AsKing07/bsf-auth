-- BSF-97 — Entités FICTIVES (D-038, D-100) : le dépôt est public, aucune entité réelle n'y figure.
-- Retirer une entité : une nouvelle migration qui passe active à false. On ne supprime pas la ligne : des
-- comptes, et des sujets dans la base du Portail, peuvent la porter.

INSERT INTO entity (code, label) VALUES
    ('DIGITAL', 'Direction du digital'),
    ('DONNEES', 'Direction des données'),
    ('RELATION_CLIENT', 'Direction de la relation client'),
    ('RESSOURCES_HUMAINES', 'Direction des ressources humaines'),
    ('RISQUES', 'Direction des risques');
