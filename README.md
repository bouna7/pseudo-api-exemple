# pseudo-api-exemple

Une API Spring Boot minimale qui montre comment brancher la
[passerelle de pseudonymisation](https://github.com/bouna7/pseudo-gateway) devant un
modèle de langage : **le modèle ne reçoit que des jetons, l'appelant reçoit les
vraies valeurs.**

Le même exemple existe en Python, JavaScript et PHP :
[voir le README de la passerelle](https://github.com/bouna7/pseudo-gateway#avec-un-vrai-modèle--claude).

Tout tient dans deux classes :

| Fichier | Rôle |
|---|---|
| [`Pseudo.java`](src/main/java/com/fatouhali/pseudoapi/Pseudo.java) | Le client de la passerelle : `masquer` et `restituer`, deux appels HTTP. |
| [`ChatController.java`](src/main/java/com/fatouhali/pseudoapi/ChatController.java) | Deux routes, `POST /api/chat` et `POST /api/formulaire`, qui suivent les mêmes quatre étapes. |

## Les quatre étapes

```java
// 1. Masquer : les données personnelles deviennent des jetons.
Pseudo.Masque masque = pseudo.masquer(texte, termes);

// 2. Interroger : le modèle ne reçoit que le texte masqué.
String brut = modele.prompt().system(CONSIGNE).user(masque.text()).call().content();

// 3. Filtrer : on ne restitue que les jetons qu'on a soi-même envoyés.
String sur = JETON.matcher(brut).replaceAll(jeton ->
        masque.tokens().contains(jeton.group(1).toUpperCase(Locale.ROOT) + "_" + jeton.group(2))
                ? Matcher.quoteReplacement(jeton.group())
                : "[inconnu]");

// 4. Restituer : les jetons redeviennent les vraies valeurs.
Pseudo.Restitue restitue = pseudo.restituer(sur, masque.espace());
```

`restitue.unresolved()` liste les jetons que la passerelle n'a pas su remplacer
et qui sont restés dans le texte. L'API les rend dans `nonRestitues`, un champ
absent quand tout a été restitué : sans lui, une réponse pleine de
`[PERSON_1]` passerait pour une réponse normale.

L'étape 3 n'est pas décorative. Un modèle peut inventer un jeton en imitant
ceux qu'il voit ; si ce numéro existe dans le coffre, la passerelle le
restituerait en une personne réelle, étrangère à la conversation. C'est à
l'appelant de ne laisser passer que ce qu'il a envoyé.

Le filtre reconnaît aussi les jetons recopiés de travers, comme `[person_1]` ou
`[PERSON 1]` : la passerelle les restitue, il faut donc les filtrer aussi.

Pour la même raison, la consigne donnée au modèle écrit ses exemples
`[PERSON_n]` et jamais `[PERSON_1]` : un exemple numéroté est un vrai jeton.
Elle réserve aussi les crochets aux jetons, pour que la réponse rendue n'en
contienne plus aucun : sans cela, le modèle écrit volontiers des emplacements
à compléter comme `[Votre nom]`, qui ressemblent à des jetons non restitués.

## Ce que ça donne

La requête (données fictives) :

```json
{ "message": "Rédige un court e-mail à Marie Dupont (marie.dupont@exemple.fr, 06 12 34 56 78) pour lui confirmer son rendez-vous de jeudi à 14 h avec Maître Hélène Vauclair." }
```

La réponse de l'API contient les vraies valeurs, sans jeton (s'il en reste, le
champ `nonRestitues` les signale) :

```json
{ "reponse": "Bonjour Marie Dupont, nous vous confirmons votre rendez-vous avec Maître Hélène Vauclair jeudi à 14 h. […]" }
```

Ce que le modèle a vu, lui, se lit dans la console de l'application :

```text
Envoyé au modèle : Rédige un court e-mail à [PERSON_1] ([EMAIL_1], [PHONE_1]) pour lui confirmer son rendez-vous de jeudi à 14 h avec Maître [PERSON_2].
Reçu du modèle   : Bonjour [PERSON_1], nous vous confirmons votre rendez-vous avec Maître [PERSON_2] jeudi à 14 h. […]
```

Ces deux lignes ne contiennent que des jetons : c'est ce qui permet de les
journaliser sans y laisser de données personnelles.

## Un formulaire

`POST /api/chat` reçoit un texte libre : la passerelle y détecte elle-même les
données personnelles. `POST /api/formulaire` reçoit des champs séparés :

```json
{
  "nom": "Marie Dupont",
  "email": "marie.dupont@exemple.fr",
  "telephone": "06 12 34 56 78",
  "demande": "Je ne pourrai pas venir jeudi à 14 h. Pouvez-vous me proposer un autre créneau ?"
}
```

Un formulaire sait ce que contient chaque champ. Plutôt que de compter sur la
seule détection automatique, il le dit à la passerelle, dans `custom_terms` :

```java
return repondre(texte, List.of(
        new Pseudo.Terme("PERSON", f.nom()),
        new Pseudo.Terme("EMAIL", f.email()),
        new Pseudo.Terme("PHONE", f.telephone())));
```

Ces valeurs sont alors masquées à coup sûr, partout où elles apparaissent, y
compris dans le texte de la demande. C'est ce qui rattrape un nom saisi en
minuscules ou un téléphone au format inhabituel, que la détection seule
pourrait laisser passer :

```text
[PERSON_5] ([EMAIL_3], [PHONE_3]) écrit :
bonjour, ici [PERSON_5]. rappelez-moi au [PHONE_3] pour mon dossier.
```

Le reste de la demande passe toujours par la détection automatique : un autre
nom cité dans le texte libre est masqué de la même façon.

## Installation pas à pas

De zéro, sur une machine neuve. Compter dix minutes, dont l'essentiel en
téléchargements au premier lancement.

### 1. Vérifier Java

Il faut un JDK 21 ou plus récent.

```bash
java -version
```

Le lanceur Maven fourni (`mvnw`) utilise la variable `JAVA_HOME` : elle doit
pointer vers ce JDK. Maven lui-même n'a pas besoin d'être installé.

### 2. Récupérer le projet

```bash
git clone <adresse-du-dépôt> pseudo-api-exemple
cd pseudo-api-exemple
```

### 3. Avoir une passerelle et sa clé d'API

L'exemple a besoin d'une passerelle de pseudonymisation joignable, et d'une
clé `pgw_…` pour s'y présenter.

- **Une passerelle sur cette machine** : l'installer en suivant le README de
  [son dépôt](https://github.com/bouna7/pseudo-gateway) (section « Installer partout »). Elle écoute par défaut sur
  `http://localhost:8080`.
- **Une passerelle déjà en ligne** : noter son adresse, par exemple
  `https://ma-passerelle.exemple`.

Vérifier qu'elle répond, et que sa détection des noms est active :

```bash
curl http://localhost:8080/health
curl http://localhost:8080/health/ner
```

Les deux doivent répondre `ok`. Si la seconde échoue, la passerelle masque
encore les e-mails et les téléphones, mais plus les noms.

**La clé est déjà dans le `.env` de la passerelle** : c'est la ligne
`PGW_KEY=pgw_…`, que `gen-keys` a écrite à l'installation. La passerelle crée
un compte avec elle à son démarrage : il n'y a ni compte à créer ni console à
ouvrir. La même ligne se recopie telle quelle dans le fichier de clés de
l'exemple (étape 5).

> Cela vaut à partir de la version 0.5.11 de la passerelle. Sur une version
> plus ancienne, prendre la valeur de `GATEWAY_API_KEY`, ou créer un compte
> depuis sa console `/admin/ui`.

Sur une passerelle partagée dont on n'est pas l'exploitant, demander plutôt
une clé de compte à celui qui l'administre.

### 4. Avoir une clé de modèle

Une clé d'API Anthropic (`sk-ant-…`), créée dans la console Anthropic.

### 5. Ranger les clés hors du dépôt

Les clés ne vont **jamais** dans le dépôt. L'application les lit dans un
fichier placé dans le dossier personnel, `~/.pseudo-rag/local.env`.

Sous Windows (PowerShell) :

```powershell
New-Item -ItemType Directory -Force "$HOME\.pseudo-rag"
Copy-Item local.env.exemple "$HOME\.pseudo-rag\local.env"
notepad "$HOME\.pseudo-rag\local.env"
```

Sous Linux ou macOS :

```bash
mkdir -p ~/.pseudo-rag
cp local.env.exemple ~/.pseudo-rag/local.env
nano ~/.pseudo-rag/local.env
```

Remplir le fichier :

```properties
# Seulement si la passerelle n'est pas sur cette machine :
PGW_URL=https://ma-passerelle.exemple
# La même ligne que dans le .env de la passerelle :
PGW_KEY=pgw_…
ANTHROPIC_API_KEY=sk-ant-…
```

Des variables d'environnement du même nom fonctionnent aussi, et ont la
priorité sur le fichier. Pour ranger le fichier ailleurs, donner son chemin
dans la variable `PSEUDO_ENV`.

### 6. Lancer

Sous Windows :

```powershell
.\mvnw.cmd spring-boot:run
```

Sous Linux ou macOS :

```bash
./mvnw spring-boot:run
```

Le premier lancement télécharge Maven et les dépendances. L'application est
prête quand la console affiche `Started PseudoApiApplication`.

Dans IntelliJ : ouvrir le dossier, laisser Maven charger le projet, puis
exécuter `PseudoApiApplication`.

### 7. Essayer

Le plus parlant : ouvrir <http://localhost:8082/demo>. Une petite page montre, pour
un message ou un formulaire, les quatre étapes côte à côte : ce que vous avez
écrit, ce que le modèle a reçu (les jetons sont surlignés), ce qu'il a répondu,
et la réponse finale avec les vraies valeurs. Elle appelle l'API avec
`?details=true`, une option qui ajoute à la réponse le texte masqué envoyé au
modèle et sa réponse brute.

Ou ouvrir <http://localhost:8082/swagger-ui.html>, déplier `POST /api/chat`,
cliquer « Try it out » puis « Execute ». L'exemple est prérempli.

Ou en ligne de commande :

```bash
curl -X POST http://localhost:8082/api/chat -H "Content-Type: application/json" -d '{"message":"Rappelle a Marie Dupont son rendez-vous de jeudi."}'
```

**C'est bon si** la réponse contient « Marie Dupont » et aucun crochet, et si
la console de l'application affiche une ligne `Envoyé au modèle :` où le nom
est remplacé par `[PERSON_1]`.

Le fichier [`exemple.http`](exemple.http) contient les deux requêtes, prêtes
à envoyer depuis IntelliJ. [`exemple-nir.http`](exemple-nir.http) essaie le
numéro de sécurité sociale sous ses différentes écritures, avec la limite
connue (tirets et points ne sont pas reconnus).

## En cas d'erreur

L'API dit pourquoi dans le champ `message` de sa réponse.

| Ce que répond l'API | Cause | Que faire |
|---|---|---|
| `502` … `clé d'API manquante` | `PGW_KEY` n'est pas lue. | Vérifier l'emplacement et le contenu de `local.env`, puis relancer. |
| `502` … `401 Unauthorized` (passerelle) | `PGW_KEY` est refusée. | Vérifier qu'elle vient bien de **cette** passerelle. |
| `502` … `I/O error on POST request for "http://…"` | La passerelle est injoignable. | Vérifier `PGW_URL` et que la passerelle tourne (`/health`). |
| `502` … `Le modèle n'a pas répondu : 401` | `ANTHROPIC_API_KEY` absente ou refusée. | Vérifier la clé dans `local.env`. |
| `400` … `Les quatre champs sont obligatoires` | Formulaire incomplet. | Remplir `nom`, `email`, `telephone` et `demande`. |
| `200` avec `nonRestitues`, et des `[PERSON_1]` dans la réponse | La passerelle ne sait plus déchiffrer ces valeurs : elle a été relancée avec une autre `PSEUDO_KEY_1` que celle qui les a chiffrées, ou l'espace de jetons a changé. | Relancer la passerelle avec la clé d'origine. |
| Un nom part en clair vers le modèle | La détection des noms de la passerelle est arrêtée. | Vérifier `/health/ner` sur la passerelle. |

Au démarrage :

| Message | Cause | Que faire |
|---|---|---|
| `release version 21 not supported` | `JAVA_HOME` pointe vers un JDK trop ancien. | Le faire pointer vers un JDK 21 ou plus. |
| `Port 8082 was already in use` | Une autre application occupe le port. | Changer `server.port` dans `application.properties`. |

Après toute modification de `local.env`, relancer l'application : le fichier
n'est lu qu'au démarrage.

## Documentation de l'API

Une fois l'application lancée :

- <http://localhost:8082/swagger-ui.html> — la page interactive, d'où l'on peut
  envoyer une question avec « Try it out » ;
- <http://localhost:8082/v3/api-docs> — la description OpenAPI en JSON.

Elle est produite par [springdoc](https://springdoc.org) à partir des
annotations de `ChatController`. Les deux routes y figurent, avec un exemple
prérempli pour chaque champ.

## Réglages

| Variable | Défaut | Rôle |
|---|---|---|
| `PGW_URL` | `http://localhost:8080` | Adresse de la passerelle. |
| `PGW_KEY` | — | Clé de compte de la passerelle (en-tête `X-Api-Key`). |
| `PGW_TENANT` | `demo-api` | Espace où sont rangés les jetons. Ce qui est masqué dans un espace ne se restitue que dans le même. |
| `ANTHROPIC_API_KEY` | — | Clé du modèle. |
| `ANTHROPIC_MODEL` | `claude-opus-5-5` | Modèle interrogé. |

## Un autre fournisseur

Le contrôleur ne connaît que le `ChatClient` de Spring AI. Pour OpenAI ou
Gemini, on remplace le starter dans `pom.xml`
(`spring-ai-starter-model-openai`, `spring-ai-starter-model-google-genai`) et
les trois lignes `spring.ai.anthropic.*` d'`application.properties` par
celles du fournisseur. Aucune ligne de Java ne change — et comme le modèle ne
reçoit que des jetons, on choisit le fournisseur sur ses mérites, pas sur la
confiance qu'on lui accorde.

## Mettre le site en ligne

L'application sert aussi le site de Pseudon : accueil, démo, documentation et
téléchargements, en HTML simple dans `src/main/resources/static`.

[`docker-compose.yml`](docker-compose.yml) lance le site avec sa propre
passerelle, dont le coffre est en mémoire : ce qu'écrivent les visiteurs n'est
pas conservé. Il active le profil `site`, qui :

- donne à chaque question son propre espace de jetons ;
- limite les questions de chaque visiteur, par heure et par jour, puis celles de tout le site,
  et montre à chacun ce qu'il lui reste ;
- n'écrit pas les échanges dans le journal, et ne montre pas le détail des pannes ;
- éteint Swagger UI ;
- renvoie « www. » vers l'adresse officielle (`SITE_ADRESSE`, `https://pseudon.fr` par défaut).

| Variable | Rôle |
|---|---|
| `ANTHROPIC_API_KEY` | La clé du modèle. En créer une réservée au site, avec un plafond de dépense. |
| `PGW_KEY` | Un secret au hasard, partagé entre le site et sa passerelle : `openssl rand -hex 32`. |
| `PRESIDIO_RESEAU` | Le réseau Docker où répond Presidio. Sans lui, les noms ne sont pas masqués. |
| `DEMO_PAR_HEURE`, `DEMO_PAR_JOUR_ET_PAR_IP` | Facultatif : 5 questions par visiteur et par heure, 10 par jour. |
| `DEMO_PAR_HEURE_CACHEES` | Facultatif : 30 questions par heure pour l'ensemble des visiteurs dont Docker cache l'adresse, ce qui arrive en IPv6. |
| `DEMO_PAR_JOUR` | Facultatif : 200 questions par jour pour tout le site. |

Avec Dokploy : créer un service **Compose** sur ce dépôt, remplir l'onglet
Environment, puis relier le domaine au service `site`, port 8082.

## Limites

- La passerelle masque ce qu'elle détecte : noms, e-mails, téléphones, IBAN,
  cartes, numéros de sécurité sociale. Une information qu'elle ne reconnaît
  pas part en clair. À vérifier sur ses propres données avant de s'y fier.
- Les messages d'erreur recopient ce que répondent la passerelle et le modèle.
  C'est pratique pour une démonstration ; une vraie application les
  journaliserait et renverrait un message plus sobre à ses appelants.
- Une seule question à la fois, sans historique de conversation.

## Tests

```bash
./mvnw test
```

Dix-neuf tests, sans réseau :

- le modèle ne voit que des jetons ;
- un jeton inventé par le modèle n'est pas restitué, même écrit autrement ;
- un jeton que la passerelle n'a pas restitué est signalé ;
- le formulaire signale ses champs à la passerelle ;
- un formulaire incomplet, un message vide ou trop long est refusé ;
- les limites par adresse et par jour tiennent ;
- « www. » renvoie vers l'adresse officielle, à la même page ;
- ce que montre `details=true` ne contient que des jetons ;
- la consigne donnée au modèle ne contient aucun jeton valide.
