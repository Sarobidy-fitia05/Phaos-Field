# PHAOS FIELD – Accès, comptes et secrets

**Objectif : aucun accès ne dépend d'une seule personne.** Chaque compte technique appartient à PHAOS, a au moins deux responsables, et chaque secret peut être changé en quelques minutes sans toucher au code.

## 1. Qui possède quoi

| Ressource | Propriétaire | Au moins 2 responsables | Où est le secret |
|---|---|---|---|
| Compte Kobo de service `phaos_field_service` (propriétaire des formulaires) | PHAOS (adresse email de l'entreprise) | Data manager + responsable informatique | Coffre de mots de passe PHAOS ; jeton dans `KOBO_TOKEN` sur le serveur |
| Comptes Kobo des enquêteurs (`phaos_enqNN`) | PHAOS | Data manager | Coffre ; chaque enquêteur connaît le sien |
| Projet Neon (base PostgreSQL) | Organisation Neon « PHAOS » | Data manager + responsable informatique | Compte propriétaire : coffre uniquement |
| Utilisateur de base `phaos_app` (utilisé par l'application) | PHAOS | Responsable informatique | Coffre ; mot de passe dans `DB_PASSWORD` sur le serveur |
| Dépôt GitHub | Organisation GitHub « PHAOS » | 2 propriétaires | — (aucun secret dans le dépôt) |
| Comptes PHAOS FIELD | Chaque utilisateur | Administrateurs (écran « Utilisateurs ») | Chacun connaît seulement le sien ; la base ne garde qu'un hachage BCrypt |
| Hébergement (serveur) | PHAOS | Responsable informatique + data manager | Variables secrètes de l'hébergeur |

Le **coffre de mots de passe** est un gestionnaire partagé de l'entreprise (par exemple Bitwarden Organisation), avec une collection « PHAOS FIELD » accessible aux responsables. Jamais de mot de passe dans un email, un fichier Word, une capture ou Git.

## 2. Variables d'environnement du serveur

| Variable | Contenu | Secret |
|---|---|---|
| `DB_URL` | `jdbc:postgresql://<hôte-neon>/neondb?sslmode=require` | non |
| `DB_USER` | `phaos_app` (jamais le compte propriétaire) | non |
| `DB_PASSWORD` | Mot de passe de `phaos_app` | **oui** |
| `KOBO_BASE_URL` | `https://kf.kobotoolbox.org` | non |
| `KOBO_TOKEN` | Jeton API du compte `phaos_field_service` (sans le mot « Token ») | **oui** |
| `KOBO_SYNCHRO_MINUTES` | `15` | non |
| `PHAOS_ADMIN_EMAIL` | Email du premier administrateur | non |
| `PHAOS_ADMIN_MOT_DE_PASSE_INITIAL` | Mot de passe initial (12 caractères minimum) | **oui** – à retirer après la première connexion |

## 3. Mise en place (une fois, avant le déploiement)

1. **Kobo** : créer le compte `phaos_field_service` avec une adresse de l'entreprise ; lui transférer la propriété du formulaire `phaos_env_site` (Kobo → Paramètres du formulaire → Partage → Transférer la propriété) ; donner aux comptes enquêteurs le droit « Ajouter des soumissions » ; générer le jeton API de ce compte et le ranger dans le coffre.
2. **Neon** : créer l'organisation « PHAOS », y transférer le projet, ajouter un second propriétaire ; exécuter `sql/PHAOS_FIELD_V2_administration.sql` puis `sql/PHAOS_FIELD_role_application.sql` (mot de passe de `phaos_app` généré par le coffre).
3. **GitHub** : créer l'organisation « PHAOS » et y transférer le dépôt (Settings → Transfer ownership) ; ajouter un second propriétaire.
4. **Serveur** : renseigner les variables de la section 2 dans les secrets de l'hébergeur.
5. **Premier démarrage** : l'application crée l'administrateur `PHAOS_ADMIN_EMAIL` (journal : « Administrateur initial prêt »). Il se connecte, change son mot de passe, puis on **retire `PHAOS_ADMIN_MOT_DE_PASSE_INITIAL`** des variables et on redémarre.
6. **Comptes** : l'administrateur crée les autres comptes depuis l'écran « Utilisateurs », dont **un second administrateur**.

## 4. Opérations courantes (sans SQL, sans développeur)

| Besoin | Qui | Où |
|---|---|---|
| Créer un compte (superviseur, data manager…) | Administrateur | Utilisateurs → Nouveau compte → transmettre le mot de passe temporaire de vive voix |
| Ajouter un enquêteur | Administrateur | Utilisateurs → Nouveau compte → rôle « Enquêteur », identifiant KoboCollect |
| Mot de passe oublié | Administrateur | Utilisateurs → Réinitialiser |
| Départ d'une personne | Administrateur | Utilisateurs → Désactiver (l'historique est conservé) |
| Changer son propre mot de passe | Chaque utilisateur | Clic sur son nom en haut à droite → Mon compte |

L'application refuse de désactiver le dernier administrateur actif.

## 5. Changer un secret (rotation)

À faire au départ d'un responsable, en cas de doute, et au moins une fois par an.

| Secret | Procédure | Durée |
|---|---|---|
| Jeton Kobo | Kobo (compte de service) → Paramètres → Sécurité → régénérer la clé API ; mettre la nouvelle valeur dans `KOBO_TOKEN` ; redémarrer ; vérifier `GET /api/sante` (kobo : ok) | 5 min |
| Mot de passe `phaos_app` | Neon → Roles → `phaos_app` → Reset password ; mettre la valeur dans `DB_PASSWORD` ; redémarrer ; vérifier `/api/sante` (base : ok) | 5 min |
| Compte propriétaire Neon / GitHub / Kobo | Changer le mot de passe du compte, activer la double authentification, mettre à jour le coffre | 5 min |
| Compte PHAOS FIELD | Utilisateurs → Réinitialiser (ou désactiver) | 1 min |

## 6. Départ du développeur ou d'un responsable

- [ ] Au moins 2 administrateurs PHAOS FIELD actifs, et 2 propriétaires sur Kobo, Neon, GitHub et l'hébergeur
- [ ] Formulaires Kobo appartenant au compte de service PHAOS (plus à un compte personnel)
- [ ] `KOBO_TOKEN` = jeton du compte de service ; `DB_USER` = `phaos_app`
- [ ] Rotation des secrets que la personne connaissait (section 5)
- [ ] Compte PHAOS FIELD de la personne désactivé ; accès retirés sur Kobo, Neon, GitHub et l'hébergeur
- [ ] Documentation remise : manuel d'utilisation, ce document, README, dossier de conception



