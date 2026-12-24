<div align="center">

<img src="assets/logo.png" alt="SkyHand" width="140">

# SHMails

*Boîte aux lettres en jeu (/mail) : envoi, réponse, archives, notification à la connexion et outils staff.*

<img src="https://img.shields.io/badge/Paper-26.3-f2a900?style=for-the-badge" alt="Paper 26.3"> <img src="https://img.shields.io/badge/Java-25-e76f00?style=for-the-badge" alt="Java 25"> <img src="https://img.shields.io/badge/SkyHand-Opale-3aa655?style=for-the-badge" alt="SkyHand Opale">

</div>

---

## Présentation

Boîte aux lettres en jeu (/mail) : envoi, réponse, archives, notification à la connexion et outils staff.

- **La boîte** : un mail par tête d'auteur, avec son skin actuel (SHSkins, réponse en mémoire, aucune requête). Clic gauche pour l'ouvrir et y répondre, clic droit pour l'archiver, Shift + clic pour le signaler.
- **Répondre garde le mail** : il reste dans la boîte, marqué « Répondu » avec la date.
- **Rien ne se supprime** : tout mail qui quitte la boîte (clic droit, « Tout archiver », `/shmails clear`, boîte pleine) va dans les archives de son destinataire. Il s'y relit et se remet dans la boîte pendant `archive_days` jours, puis s'efface seul, hors du fil principal.
- **Boîte pleine** : le plus ancien mail déjà répondu est archivé pour faire de la place. S'il n'y en a pas, le nouveau mail est refusé et son auteur est prévenu : un mail sans réponse ne quitte jamais la boîte tout seul.
- **Écrire sans commande** : le bouton « Écrire » montre les têtes des membres de l'île (absents compris) puis des joueurs connectés, un bouton pour taper un pseudo, et un bouton pour écrire à toute son île d'un seul envoi. L'objet et le texte se tapent dans la même fenêtre ; une saisie refusée revient avec la raison, sans rien perdre. Les réponses à un mail d'île ne vont qu'à son auteur.
- **Signaler** : le mail part dans `/shmails reports` avec son auteur, sa date et son texte, et les commandes de `signalement.commandes` préviennent le staff connecté. Le staff absent en est averti à sa connexion. Un mail ne se signale qu'une fois, et n'est jamais effacé avant d'avoir été lu.
- **Rappel à la connexion** : le nombre de mails sans réponse, avec `/mail` cliquable. Les archives ne comptent pas.
- **Anti-abus** : un délai entre deux envois et un nombre d'envois par heure (`send_cooldown_seconds`, `max_sends_per_hour`) ; un mail à toute une île compte pour un.
- **Joueur muet** : un joueur rendu muet par LiteBans ne peut envoyer aucun mail, par aucun chemin ; il lit toujours les siens (`block_muted_senders`).
- **/ignore** : deux joueurs qui s'ignorent (SHIgnore) ne s'écrivent pas, ni par la commande ni par les fenêtres. Dans un mail d'île, seul le membre concerné ne le reçoit pas, et l'auteur le sait.
- **Lu par la modération** : chaque envoi remis lance une fois l'évènement `MailSentEvent` (auteur, destinataires, objet et texte), pour les plugins qui lisent ce que les joueurs s'écrivent (SHGuard).
- **Fenêtres natives** : sur un client 1.21.6 ou plus, tout ce qui se tape passe par un dialogue Minecraft, joueur aveuglé pour lire sur fond noir (`dialogues.aveugler-pendant-dialogues`). Chaque fenêtre porte un jeton à usage unique : un double clic n'envoie rien deux fois. Les clients plus anciens écrivent dans le chat (« cancel » pour annuler), sans que leur texte soit diffusé ; passé `dialogues.expiration-secondes`, leur ligne redevient un message de chat ordinaire.
- **Texte tel qu'il a été tapé** : 256 caractères au plus avec l'objet, sans `§` ni caractère de contrôle ; les codes couleur `&` ne sont pas interprétés.
- **Stockage sur un fil à part** : lectures et écritures de `shmails.db` (ou des fichiers YAML) passent une par une, dans l'ordre, sur un fil dédié, jamais sur le fil principal. Une boîte lue après un envoi le voit toujours, et l'arrêt du serveur (ou un rechargement du plugin) attend que les mails déjà envoyés soient écrits. Une base plus ancienne reçoit ses nouvelles colonnes au démarrage, tous ses mails gardés. Si `shmails.db` ne s'ouvre pas, la console le dit et chaque demande réessaie : aucun mail n'est écrit ailleurs entre-temps.

Utilisé sur : **Opale**.

## Dépendances

- Optionnelles : `LiteBans` (mutes), `SHIgnore` (joueurs ignorés), `SuperiorSkyblock2` (membres de l'île), `SHSkins` (skin des têtes), `ViaVersion` (version du client pour choisir fenêtre ou chat ; sans lui tous les clients sont considérés compatibles), `PlaceholderAPI` (placeholder `%shmails_espion%`)

Le placeholder `%shmails_espion%` vaut `oui` quand le joueur espionne les mails (`/shmails spy` allumé et `shmails.admin.spy`), `non` sinon.

## Commandes

| Commande | Alias | Description | Permission |
|---|---|---|---|
| `/mail` | `/mails` | Ouvre votre boîte ; `/mail <joueur>` ouvre la fenêtre pour lui écrire ; `/mail <joueur> <message>` envoie un mail. | `shmails.use`, `shmails.send` |
| `/shmails view <joueur>` | `/shmailadmin`, `/shma` | Consulte la boîte d'un joueur (menu, joueur seulement). | `shmails.admin.view` |
| `/shmails reports` | `/shmailadmin`, `/shma` | Mails signalés pas encore lus (menu, joueur seulement) : clic gauche pour sanctionner l'auteur, clic droit pour marquer comme lu. | `shmails.admin.reports` |
| `/shmails spy` | `/shmailadmin`, `/shma` | Active ou coupe l'espionnage des mails envoyés (joueur seulement) ; il reste actif d'une connexion à l'autre jusqu'à ce qu'il soit coupé, et seulement tant que le compte a `shmails.admin.spy`. | `shmails.admin.spy` |
| `/shmails clear <joueur>` | `/shmailadmin`, `/shma` | Range tous les mails d'un joueur dans ses archives. | `shmails.admin.clear` |
| `/shmails reload` | `/shmailadmin`, `/shma` | Recharge `config.yml` et `messages.yml` ; si l'un est invalide, rien ne change et le message donne le fichier et l'erreur. `storage_type` demande un redémarrage. | `shmails.admin.reload` |

Les pseudos tapés sont reconnus sans tenir compte des majuscules (joueur connecté, ou déjà venu).

`/shmails` est la racine d'administration. Sans aucun droit d'administration, il se comporte exactement comme `/mail`. Avec un droit, il donne une ligne d'usage limitée aux sous-commandes autorisées ; le staff écrit avec `/mail`.

## Permissions

| Permission | Description | Par défaut |
|---|---|---|
| `shmails.use` | Permet d'utiliser les fonctionnalités de base des mails (ouvrir la boîte). | `true` |
| `shmails.send` | Permet d'envoyer des mails. | `true` |
| `shmails.bypass.limit` | Pas de délai entre deux mails ni de nombre maximal par heure. | `op` |
| `shmails.admin` | Toutes les sous-commandes de `/shmails` (parent des six suivantes). | `op` |
| `shmails.admin.view` | `/shmails view` : voir les mails d'un autre joueur. Donne aussi `shmails.admin.reports`. | `op` |
| `shmails.admin.reports` | `/shmails reports` : lire les mails signalés, et leur rappel à la connexion. | `op` |
| `shmails.admin.view.interact` | Interagir (répondre, archiver, remettre) avec les mails lors de la visualisation admin. | `op` |
| `shmails.admin.spy` | `/shmails spy` : espionner les mails envoyés (sans ce droit, plus aucune ligne d'espionnage, même allumé). | `op` |
| `shmails.admin.reload` | `/shmails reload` : recharger la configuration. | `op` |
| `shmails.admin.clear` | `/shmails clear` : archiver tous les mails d'un joueur. | `op` |

## Configuration

Fichiers par défaut, avec des valeurs d'exemple. Cliquez sur un fichier pour l'ouvrir :

<pre>
plugins/SHMails/
├── <a href="src/main/resources/messages.yml">messages.yml</a>    messages du plugin
└── <a href="src/main/resources/config.yml">config.yml</a>      limites, archives, signalement, sons, fenêtres et menus
</pre>

Au premier démarrage, `messages.yml` est créé à partir de la section `messages` de l'ancien `config.yml` si elle existe, puis complété par les valeurs du jar. Cette section n'est plus lue ensuite.

## Compilation

Java 25 et Maven :

```bash
mvn clean package
```

Le jar est généré dans `target/`. SHSkins vient de `mvn install` dans SHSkins-Velocity.

---

<div align="center">

<sub>Développé par <b>Cry_Legende</b> pour le serveur <b>SkyHand</b> · Tous droits réservés</sub>

</div>
