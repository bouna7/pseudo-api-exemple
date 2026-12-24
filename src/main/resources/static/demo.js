"use strict";

const EXEMPLES = {
  rdv: "Rédige un court e-mail à Marie Dupont (marie.dupont@exemple.fr, 06 12 34 56 78) pour lui confirmer son rendez-vous de jeudi à 14 h avec Maître Hélène Vauclair.",
  nir: "Résume ce dossier en deux phrases : Madame Claire Martin, numéro de sécurité sociale 2 85 07 75 123 456 78, a été hospitalisée trois jours à l'hôpital de Lyon et demande le remboursement de ses frais.",
  banque: "Écris une confirmation de virement pour Antoine Lemoine (antoine.lemoine@exemple.fr) : 2 400 € envoyés depuis la Belgique par la Banque Populaire, vers son compte au Crédit Agricole, IBAN FR76 3000 6000 0112 3456 7890 189."
};
const JETON = /\[([A-Z]+)_(\d+)\]/g;

const $ = (id) => document.getElementById(id);
let mode = "texte";

function choisirMode(nouveau) {
  mode = nouveau;
  $("onglet-texte").setAttribute("aria-selected", String(mode === "texte"));
  $("onglet-formulaire").setAttribute("aria-selected", String(mode === "formulaire"));
  $("zone-texte").hidden = mode !== "texte";
  $("zone-formulaire").hidden = mode !== "formulaire";
}
$("onglet-texte").addEventListener("click", () => choisirMode("texte"));
$("onglet-formulaire").addEventListener("click", () => choisirMode("formulaire"));
document.querySelectorAll("[data-exemple]").forEach((b) =>
  b.addEventListener("click", () => { $("message").value = EXEMPLES[b.dataset.exemple]; }));

// Les cases décochées : ce que l'utilisateur accepte d'envoyer en clair.
const casesDecochees = () => [...document.querySelectorAll("#choix-types input:not(:checked)")];
const typesEnClair = () => casesDecochees().map((c) => c.value);

// Le choix qui a produit le résultat affiché. Une case changée ensuite n'y
// change rien : sans le dire, on croirait que le masquage ne la suit pas.
let choixAffiche = null;

function signalerChangement() {
  const change = choixAffiche !== null && choixAffiche !== typesEnClair().join();
  const zone = $("choix-change");
  zone.hidden = !change;
  zone.textContent = change
    ? "Vous avez changé votre choix : cliquez sur Envoyer pour l'appliquer. Le résultat ci-dessous correspond au choix précédent."
    : "";
}

function signalerChoix() {
  const libelles = casesDecochees().map((c) => c.parentElement.textContent.trim());
  const zone = $("alerte-choix");
  zone.hidden = !libelles.length;
  zone.textContent = libelles.length ? "Le modèle recevra en clair : " + libelles.join(", ") + "." : "";
  signalerChangement();
}
$("choix-types").addEventListener("change", signalerChoix);
signalerChoix(); // un navigateur peut rétablir des cases décochées au rechargement

// Affiche un texte en surlignant les jetons. Tout passe par textContent :
// rien de ce qui vient du serveur n'est interprété comme du HTML.
function afficher(id, texte, surligner) {
  const zone = $(id);
  zone.replaceChildren();
  zone.classList.toggle("vide", !texte);
  if (!texte) { zone.textContent = "—"; return; }
  if (!surligner) { zone.textContent = texte; return; }
  let dernier = 0;
  for (const m of texte.matchAll(JETON)) {
    zone.append(texte.slice(dernier, m.index));
    const span = document.createElement("span");
    span.className = "jeton " + m[1];
    span.textContent = m[0];
    zone.append(span);
    dernier = m.index + m[0].length;
  }
  zone.append(texte.slice(dernier));
}

// Gras, italique, code et jetons à l'intérieur d'une ligne. Les soulignés
// ne comptent pas comme de l'italique : un jeton en contient un.
const EN_LIGNE = /\*\*([^*\n]+?)\*\*|\*([^*\s][^*\n]*?)\*|`([^`\n]+)`|\[([A-Z]+)_(\d+)\]/g;

function enLigne(parent, texte, surligner) {
  let dernier = 0;
  for (const m of texte.matchAll(EN_LIGNE)) {
    const jeton = m[4] !== undefined;
    if (jeton && !surligner) continue;
    parent.append(texte.slice(dernier, m.index));
    let noeud;
    if (jeton) {
      noeud = document.createElement("span");
      noeud.className = "jeton " + m[4];
      noeud.textContent = m[0];
    } else if (m[3] !== undefined) {
      noeud = document.createElement("code");
      noeud.textContent = m[3];
    } else {
      noeud = document.createElement(m[1] !== undefined ? "strong" : "em");
      enLigne(noeud, m[1] !== undefined ? m[1] : m[2], surligner);
    }
    parent.append(noeud);
    dernier = m.index + m[0].length;
  }
  parent.append(texte.slice(dernier));
}

// Affiche une réponse du modèle en rendant son Markdown courant : gras,
// italique, listes à puces ou numérotées, titres. Comme `afficher`, tout est
// construit en nœuds et en textContent : aucune balise venue du serveur
// n'est interprétée.
function afficherReponse(id, texte, surligner) {
  const zone = $(id);
  zone.replaceChildren();
  zone.classList.toggle("vide", !texte);
  if (!texte) { zone.textContent = "—"; return; }
  let liste = null;
  for (const ligne of texte.split(/\r?\n/)) {
    const puce = ligne.match(/^\s*[-*•]\s+(.*)$/);
    const numero = ligne.match(/^\s*(\d+)[.)]\s+(.*)$/);
    if (puce || numero) {
      const balise = puce ? "UL" : "OL";
      if (!liste || liste.tagName !== balise) {
        liste = document.createElement(balise);
        zone.append(liste);
      }
      const li = document.createElement("li");
      if (numero) li.value = Number(numero[1]);
      enLigne(li, puce ? puce[1] : numero[2], surligner);
      liste.append(li);
      continue;
    }
    liste = null;
    const bloc = document.createElement("div");
    const titre = ligne.match(/^\s*#{1,6}\s+(.*)$/);
    if (!ligne.trim()) bloc.className = "saut";
    else if (titre) { bloc.className = "titre"; enLigne(bloc, titre[1], surligner); }
    else enLigne(bloc, ligne, surligner);
    zone.append(bloc);
  }
}

// Des jetons restés dans la réponse : le dire, plutôt que de laisser croire
// que l'étape 4 a remis les vraies valeurs.
function signalerNonRestitues(jetons) {
  const zone = $("alerte-rendu");
  zone.replaceChildren();
  zone.hidden = !jetons.length;
  $("aide-rendu").hidden = jetons.length > 0;
  if (!jetons.length) return;
  const titre = document.createElement("strong");
  titre.textContent = "Restitution incomplète.";
  zone.append(titre, " La passerelle n'a pas su remplacer : " + jetons.map((j) => "[" + j + "]").join(", ")
    + ". Cause la plus courante : elle tourne avec une autre clé de chiffrement (PSEUDO_KEY_1)"
    + " que celle qui a masqué ces données, ou avec un autre espace de jetons.");
}

function bilan(envoye) {
  const parType = new Map();
  for (const m of envoye.matchAll(JETON)) {
    if (!parType.has(m[1])) parType.set(m[1], new Set());
    parType.get(m[1]).add(m[0]);
  }
  const zone = $("bilan");
  zone.replaceChildren();
  zone.hidden = false;
  const titre = document.createElement("strong");
  const total = [...parType.values()].reduce((n, s) => n + s.size, 0);
  titre.textContent = total
    ? total + " donnée(s) masquée(s) avant l'envoi au modèle :"
    : "Aucune donnée n'a été masquée : si le message en contenait, elle est partie en clair.";
  zone.append(titre);
  if (!total) return;
  const liste = document.createElement("ul");
  for (const [type, jetons] of parType) {
    const li = document.createElement("li");
    li.textContent = type + " : " + [...jetons].join(", ");
    liste.append(li);
  }
  zone.append(liste);
}

$("formulaire-envoi").addEventListener("submit", async (e) => {
  e.preventDefault();
  const etat = $("etat");
  let url, corps, ecrit;
  if (mode === "texte") {
    ecrit = $("message").value.trim();
    url = "/api/chat?details=true";
    corps = { message: ecrit };
  } else {
    corps = { nom: $("f-nom").value, email: $("f-email").value, telephone: $("f-tel").value, demande: $("f-demande").value };
    url = "/api/formulaire?details=true";
    ecrit = corps.nom + " (" + corps.email + ", " + corps.telephone + ") écrit :\n" + corps.demande;
  }
  corps.enClair = typesEnClair();
  if (!ecrit) { etat.textContent = "Écrivez d'abord un message."; etat.className = "etat erreur"; return; }

  afficher("etape-ecrit", ecrit, false);
  ["etape-envoye", "etape-recu", "etape-rendu"].forEach((id) => afficher(id, "", false));
  $("bilan").hidden = true;
  signalerNonRestitues([]);
  choixAffiche = null;
  signalerChangement();
  $("envoyer").disabled = true;
  etat.className = "etat";
  etat.textContent = "Le modèle réfléchit…";
  const debut = performance.now();
  try {
    const reponse = await fetch(url, { method: "POST", headers: { "Content-Type": "application/json" }, body: JSON.stringify(corps) });
    const donnees = await reponse.json().catch(() => ({}));
    const reste = reponse.headers.get("X-Questions-Restantes");
    if (!reponse.ok) throw new Error(donnees.message || ("erreur " + reponse.status));
    afficher("etape-envoye", donnees.envoyeAuModele, true);
    afficherReponse("etape-recu", donnees.recuDuModele, true);
    const nonRestitues = donnees.nonRestitues || [];
    signalerNonRestitues(nonRestitues);
    afficherReponse("etape-rendu", donnees.reponse, nonRestitues.length > 0);
    bilan(donnees.envoyeAuModele || "");
    choixAffiche = corps.enClair.join();
    signalerChangement(); // une case a pu changer pendant l'attente
    etat.textContent = "Réponse en " + ((performance.now() - debut) / 1000).toFixed(1) + " s."
      + (reste === null ? "" : reste === "0" ? " C'était votre dernier essai pour le moment."
        : reste === "1" ? " Il vous reste 1 essai." : " Il vous reste " + reste + " essais.");
  } catch (err) {
    etat.className = "etat erreur";
    etat.textContent = err.message;
  } finally {
    $("envoyer").disabled = false;
  }
});
