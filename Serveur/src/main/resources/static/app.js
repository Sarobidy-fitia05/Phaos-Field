/* PHAOS FIELD – interface de supervision (MVP, process P1 à P3).
   Page unique servie par Spring Boot ; toutes les données viennent de l'API /api/... du même serveur.
   Toute valeur venant de l'API est échappée (esc) avant d'être insérée dans la page. */
(() => {
'use strict';

const $ = s => document.querySelector(s);
const app = $('#app');
const esc = v => String(v ?? '').replace(/[&<>"']/g, c => ({'&':'&amp;','<':'&lt;','>':'&gt;','"':'&quot;',"'":'&#39;'}[c]));
const enc = encodeURIComponent;

const LBL = {collecte:'Collecté', a_verifier:'À vérifier', corrige:'Corrigé', valide:'Validé', rejete:'Rejeté',
  ouverte:'Ouverte', resolue:'Résolue', ignoree:'Ignorée', succes:'Succès', echec:'Échec', en_cours:'En cours',
  planifie:'Planifié', manuel:'Manuel', rest_service:'REST Service', planifiee:'Planifiée', cloturee:'Clôturée'};
const st = s => `<span class="st s-${esc(s)}">${esc(LBL[s] || s)}</span>`;
const grav = g => `<span class="g-${esc(g)}">${esc(g)}</span>`;
const MODIFIABLES = ['a_verifier', 'corrige'];

const TZ = 'Indian/Antananarivo';
const dt = v => v ? new Date(v).toLocaleString('fr-FR', {timeZone: TZ, day:'2-digit', month:'2-digit', year:'numeric', hour:'2-digit', minute:'2-digit'}) : '—';

// ---------- utilisateur connecté ----------
// Le serveur identifie l'auteur des actions par la session : rien à saisir ici.
const cookie = n => { const m = document.cookie.match(new RegExp('(?:^|; )' + n + '=([^;]+)')); return m ? decodeURIComponent(m[1]) : ''; };
const ROLES_SUPERVISION = ['ADMIN', 'DATA_MANAGER', 'CHEF_MISSION', 'SUPERVISEUR'];
let moi = {email: '', nom: '', roles: []};
const peutSuperviser = () => moi.roles.some(r => ROLES_SUPERVISION.includes(r));

// ---------- appels à l'API ----------
async function api(chemin, options = {}) {
  const init = {method: options.method || 'GET', headers: {Accept: 'application/json'}, credentials: 'same-origin'};
  if (init.method !== 'GET') init.headers['X-XSRF-TOKEN'] = cookie('XSRF-TOKEN');
  if (options.body !== undefined) {
    init.headers['Content-Type'] = 'application/json';
    init.body = JSON.stringify(options.body);
  }
  const r = await fetch(chemin, init);
  if (r.status === 401) { location.href = '/login.html'; throw new Error('Session expirée : reconnectez-vous'); }
  if (r.status === 403) throw new Error("Action non autorisée pour votre rôle");
  const texte = await r.text();
  let data = null;
  try { data = texte ? JSON.parse(texte) : null; } catch (e) { data = texte; }
  if (!r.ok) {
    const msg = (data && data.message) || (data && data.error) || ('Erreur HTTP ' + r.status);
    throw new Error(msg);
  }
  return data;
}

function toast(t, erreur) {
  const e = $('#toast');
  e.textContent = t;
  e.classList.toggle('err', !!erreur);
  e.classList.add('on');
  clearTimeout(toast.t);
  toast.t = setTimeout(() => e.classList.remove('on'), erreur ? 6000 : 3000);
}

// ---------- boîte de dialogue (motif obligatoire, etc.) ----------
let enAttente = null;
function dialogue(titre, html, action) {
  $('#dlgT').textContent = titre;
  $('#dlgB').innerHTML = html;
  $('#dlgE').hidden = true;
  $('#dlgOk').textContent = 'Confirmer';
  $('#dlgX').hidden = false;
  enAttente = action;
  $('#dlg').classList.add('on');
  setTimeout(() => { const f = $('#dlgB').querySelector('input,textarea,select'); if (f) f.focus(); }, 0);
}
const fermer = () => { $('#dlg').classList.remove('on'); enAttente = null; };
$('#dlgX').addEventListener('click', fermer);
$('#dlg').addEventListener('keydown', e => { if (e.key === 'Escape') fermer(); });
$('#dlgF').addEventListener('submit', async e => {
  e.preventDefault();
  if (!enAttente) return;
  const valeurs = {};
  $('#dlgB').querySelectorAll('[name]').forEach(c => { valeurs[c.name] = c.value; });
  const ok = $('#dlgOk');
  ok.disabled = true;
  try {
    await enAttente(valeurs);
    fermer();
  } catch (err) {
    $('#dlgE').textContent = err.message;
    $('#dlgE').hidden = false;
  } finally {
    ok.disabled = false;
  }
});

// ---------- tableau de bord ----------
async function vueTableau() {
  const [bilan, imports, ref, file] = await Promise.all([
    api('/api/controles/bilan'), api('/api/imports?limite=5'), api('/api/referentiel'),
    api('/api/soumissions?statut=a_verifier&taille=8')]);
  const parStatut = Object.fromEntries((bilan.soumissions_par_statut || []).map(x => [x.statut, Number(x.nombre)]));
  const total = Object.values(parStatut).reduce((a, b) => a + b, 0);
  const ouvertes = (bilan.anomalies_ouvertes_par_regle || []).reduce((a, x) => a + Number(x.ouvertes), 0);
  const traitees = (parStatut.valide || 0) + (parStatut.rejete || 0);
  const dernier = imports[0];
  const aVerifier = (parStatut.a_verifier || 0) + (parStatut.corrige || 0);
  return `
  <div class="head"><div>
    <h1>${aVerifier} soumission(s) attendent le superviseur</h1>
    <p>Dernière synchronisation Kobo : ${dernier ? `${dt(dernier.date_debut)} (${esc(LBL[dernier.mode] || dernier.mode)}) ${st(dernier.statut)}, ${esc(dernier.nb_nouvelles)} nouvelle(s)` : 'aucune'}</p>
  </div>
  <div class="actions"><button id="synchro" class="pri">Synchroniser maintenant</button><a class="btn" href="#soumissions">Ouvrir la liste</a></div></div>
  <div class="kpis">
    <div class="kpi"><b>${total}</b><span>soumissions reçues</span></div>
    <div class="kpi"><b>${parStatut.a_verifier || 0}</b><span>à vérifier</span></div>
    <div class="kpi"><b>${parStatut.corrige || 0}</b><span>corrigées</span></div>
    <div class="kpi alert"><b>${ouvertes}</b><span>anomalies ouvertes</span></div>
    <div class="kpi"><b>${parStatut.valide || 0}</b><span>validées</span></div>
    <div class="kpi"><b>${traitees ? Math.round((parStatut.valide || 0) / traitees * 100) + ' %' : '—'}</b><span>taux de validation (${parStatut.valide || 0} sur ${traitees} traitées)</span></div>
  </div>
  <div class="grid2">
    <section class="pan"><h2>File de vérification</h2>${tableSoumissions(file.elements, false)}</section>
    <section class="pan"><h2>Anomalies ouvertes par règle</h2>
      ${(bilan.anomalies_ouvertes_par_regle || []).length ? `<div class="scroll"><table><thead><tr><th>Règle</th><th>Gravité</th><th class="num">Ouvertes</th></tr></thead><tbody>
      ${bilan.anomalies_ouvertes_par_regle.map(a => `<tr><td><b>${esc(a.code_regle)}</b><span class="sub">${esc(a.libelle)}</span></td><td>${grav(a.gravite)}</td><td class="num bad">${esc(a.ouvertes)}</td></tr>`).join('')}
      </tbody></table></div>` : '<p class="vide">Aucune anomalie ouverte.</p>'}
    </section>
  </div>`;
}
async function synchroniser() {
  const ref = await api('/api/referentiel');
  const formulaires = (ref.formulaires || []).filter(f => f.uid && !f.uid.startsWith('UID_'));
  if (!formulaires.length) { toast('Aucun formulaire Kobo enregistré dans la base', true); return; }
  let nouvelles = 0, controlees = 0;
  for (const f of formulaires) {
    const r = await api('/api/imports/kobo/' + enc(f.uid), {method: 'POST'});
    nouvelles += r.nouvelles || 0;
    controlees += r.controlees || 0;
  }
  toast(`Synchronisation terminée : ${nouvelles} nouvelle(s), ${controlees} contrôlée(s)`);
  rendre();
}

// ---------- liste des soumissions ----------
const filtres = {mission: '', site: '', statut: '', enqueteur: '', du: '', au: '', page: 0};
function tableSoumissions(elements, complet) {
  if (!elements.length) return '<p class="vide">Aucune soumission.</p>';
  return `<div class="scroll"><table><thead><tr><th>Référence</th>${complet ? '<th>Mission</th>' : ''}<th>Site</th>${complet ? '<th>Unité</th><th>Formulaire</th>' : ''}<th>Enquêteur</th><th>Fin de saisie</th>${complet ? '<th>Réception</th>' : ''}<th class="num">Anomalies</th><th>Statut</th></tr></thead><tbody>
  ${elements.map(s => `<tr class="row" tabindex="0" data-id="${esc(s.id)}">
    <td class="ref">${esc(s.reference)}</td>${complet ? `<td class="nw">${esc(s.mission)}</td>` : ''}
    <td class="nw">${esc(s.site)}${complet ? `<span class="sub">${esc(s.site_nom)}</span>` : ''}</td>
    ${complet ? `<td>${esc(s.unite || '—')}</td><td>${esc(s.formulaire)}<span class="sub">${esc(s.version)}</span></td>` : ''}
    <td>${esc(s.enqueteur)}</td><td class="num">${dt(s.date_fin_saisie)}</td>
    ${complet ? `<td class="num">${dt(s.date_reception)}</td>` : ''}
    <td class="num ${Number(s.anomalies_ouvertes) ? 'bad' : ''}">${esc(s.anomalies_ouvertes)}</td><td>${st(s.statut)}</td></tr>`).join('')}
  </tbody></table></div>`;
}
async function vueSoumissions() {
  const q = new URLSearchParams();
  for (const k of ['mission', 'site', 'statut', 'enqueteur', 'du', 'au']) if (filtres[k]) q.set(k, filtres[k]);
  q.set('page', filtres.page); q.set('taille', 20);
  const [ref, p] = await Promise.all([api('/api/referentiel'), api('/api/soumissions?' + q)]);
  const sel = (k, label, items, val, txt) => `<label>${label}<select data-f="${k}"><option value="">Tous</option>
    ${items.map(i => `<option value="${esc(val(i))}" ${filtres[k] === String(val(i)) ? 'selected' : ''}>${esc(txt(i))}</option>`).join('')}</select></label>`;
  const pages = Math.max(1, Math.ceil(p.total / p.taille));
  return `<div class="head"><div><h1>Soumissions</h1><p>${p.total} soumission(s) pour ces filtres. Cliquez une ligne pour ouvrir son dossier.</p></div></div>
  <div class="filters">
    ${sel('mission', 'Mission', ref.missions, m => m.code, m => m.code)}
    ${sel('site', 'Site', ref.sites, s => s.code, s => s.code + ' – ' + (s.nom || ''))}
    ${sel('statut', 'Statut', ref.statuts, s => s, s => LBL[s] || s)}
    ${sel('enqueteur', 'Enquêteur', ref.enqueteurs, e => e.code, e => e.code)}
    <label>Fin de saisie du<input type="date" data-f="du" value="${esc(filtres.du)}"></label>
    <label>au<input type="date" data-f="au" value="${esc(filtres.au)}"></label>
    <button id="raz">Effacer les filtres</button>
  </div>
  <div class="pan">${tableSoumissions(p.elements, true)}
    <div class="pager"><button class="petit" data-page="${p.page - 1}" ${p.page <= 0 ? 'disabled' : ''}>Précédente</button>
    page ${p.page + 1} sur ${pages}
    <button class="petit" data-page="${p.page + 1}" ${p.page + 1 >= pages ? 'disabled' : ''}>Suivante</button></div>
  </div>`;
}

// ---------- détail d'une soumission ----------
const detailEtat = {id: null, onglet: 'donnees', recherche: '', donnees: null};
async function vueDetail(id) {
  if (detailEtat.id !== id) { detailEtat.id = id; detailEtat.onglet = 'donnees'; detailEtat.recherche = ''; }
  const d = await api('/api/soumissions/' + enc(id));
  detailEtat.donnees = d;
  const s = d.soumission;
  const modifiable = MODIFIABLES.includes(s.statut) && peutSuperviser();
  const ouv = d.anomalies.filter(a => a.statut === 'ouverte');
  const onglets = [['donnees', 'Données'], ['carte', 'Carte'], ['photos', `Photos (${d.medias.length})`],
    ['anomalies', `Anomalies (${ouv.length} ouverte${ouv.length > 1 ? 's' : ''})`], ['corrections', `Corrections (${d.corrections.length})`], ['historique', 'Historique']];
  let actions;
  if (s.statut === 'valide') actions = '<p class="lock">Validée et verrouillée : plus aucune modification possible.</p>';
  else if (s.statut === 'rejete') actions = '<p class="why">Rejetée : la collecte est à refaire.</p>';
  else if (s.statut === 'collecte') actions = '<p class="why">Pas encore contrôlée : lancez une synchronisation.</p>';
  else if (!peutSuperviser()) actions = '<p class="why">Consultation seule pour votre rôle.</p>';
  else actions = `<div class="actions"><button class="pri" id="valider" ${ouv.length ? 'disabled' : ''}>Valider</button><button class="dng" id="rejeter">Rejeter</button></div>
    ${ouv.length ? `<p class="why">Validation impossible : ${ouv.length} anomalie(s) ouverte(s) (RG-05). Résolvez-les ou ignorez-les avec un motif.</p>` : ''}`;
  return `<p><a href="#soumissions">← Soumissions</a></p>
  <div class="head"><div><h1>${esc(s.reference)} ${st(s.statut)}</h1>
    <p>${esc(s.mission)} · ${esc(s.site)} ${esc(s.site_nom)}${s.localite ? ', ' + esc(s.localite) : ''}${s.unite ? ' · unité ' + esc(s.unite) : ''}</p></div>
    <div>${actions}</div></div>
  <section class="pan"><dl class="meta">
    <div><dt>Formulaire</dt><dd>${esc(s.formulaire)} · ${esc(s.version)}</dd></div>
    <div><dt>Enquêteur</dt><dd>${esc(s.enqueteur)}</dd></div>
    <div><dt>Début / fin de saisie</dt><dd>${dt(s.date_debut_saisie)} → ${dt(s.date_fin_saisie)}</dd></div>
    <div><dt>Envoi Kobo / réception</dt><dd>${dt(s.date_soumission_kobo)} / ${dt(s.date_reception)}</dd></div>
    <div><dt>GPS</dt><dd>${s.latitude != null ? esc(s.latitude) + ', ' + esc(s.longitude) : '—'}${s.precision_gps != null ? ' (± ' + esc(s.precision_gps) + ' m)' : ''}</dd></div>
    <div><dt>instance_id</dt><dd class="mono">${esc(s.instance_id)}</dd></div>
  </dl></section>
  <section class="pan"><div class="tabs" role="tablist">${onglets.map(([k, l]) => `<button role="tab" aria-selected="${detailEtat.onglet === k}" data-onglet="${k}">${l}</button>`).join('')}</div>
  <div id="onglet">${onglet(d, modifiable)}</div></section>`;
}
function onglet(d, modifiable) {
  const s = d.soumission;
  switch (detailEtat.onglet) {
    case 'donnees': {
      const f = detailEtat.recherche.toLowerCase();
      const lignes = d.donnees.map((x, i) => [x, i]).filter(([x]) => !f || x.champ.toLowerCase().includes(f) || String(x.valeur_brute).toLowerCase().includes(f));
      return `<div class="filters"><label>Rechercher une question<input id="recherche" value="${esc(detailEtat.recherche)}" placeholder="ex. superficie"></label></div>
      <div class="scroll"><table><thead><tr><th>Question</th><th>Valeur brute (Kobo, immuable)</th><th>Valeur corrigée</th>${modifiable ? '<th></th>' : ''}</tr></thead><tbody>
      ${lignes.map(([x, i]) => `<tr><td>${esc(x.question)}<span class="sub mono">${esc(x.champ)}</span></td><td>${esc(x.valeur_brute)}</td>
        <td>${x.valeur_corrigee != null ? '<b>' + esc(x.valeur_corrigee) + '</b>' : '<span class="sub">—</span>'}</td>
        ${modifiable ? `<td><button class="petit" data-corriger="${i}">Corriger</button></td>` : ''}</tr>`).join('') || '<tr><td colspan="4" class="vide">Aucune question ne correspond.</td></tr>'}
      </tbody></table></div><p class="why">RG-01 : la valeur reçue de Kobo n'est jamais modifiée ; chaque correction est enregistrée à part, avec son motif et son auteur.</p>`;
    }
    case 'carte': return carte(s);
    case 'photos':
      return d.medias.length ? `<div class="photos">${d.medias.map(m => `<figure class="ph" style="margin:0">
        <a href="/api/medias/${esc(m.id)}" target="_blank" rel="noopener"><img loading="lazy" src="/api/medias/${esc(m.id)}" alt="${esc(m.champ)}"></a>
        <p>${esc(m.champ.split('/').pop())}<span class="sub">${esc(m.nom_fichier)}</span></p></figure>`).join('')}</div>
        <p class="why">Les photos restent sur le serveur Kobo ; PHAOS FIELD les affiche sans exposer le jeton.</p>` : '<p class="vide">Aucune photo pour cette soumission.</p>';
    case 'anomalies':
      return d.anomalies.length ? `<div class="scroll"><table><thead><tr><th>Règle</th><th>Description</th><th>Gravité</th><th>Statut</th><th>Détectée le</th>${modifiable ? '<th>Action</th>' : ''}</tr></thead><tbody>
      ${d.anomalies.map(a => `<tr><td><b>${esc(a.code_regle)}</b><span class="sub">${esc(a.regle)}</span></td><td>${esc(a.description)}</td><td>${grav(a.gravite)}</td><td>${st(a.statut)}</td><td class="num">${dt(a.date_detection)}</td>
        ${modifiable ? `<td>${a.statut === 'ouverte' ? `<div class="actions"><button class="petit" data-resoudre="${esc(a.id)}">Résoudre</button><button class="petit" data-ignorer="${esc(a.id)}">Ignorer</button></div>` : ''}</td>` : ''}</tr>`).join('')}
      </tbody></table></div>` : '<p class="vide">Aucune anomalie détectée par les contrôles automatiques.</p>';
    case 'corrections':
      return d.corrections.length ? `<div class="scroll"><table><thead><tr><th>Question</th><th>Avant</th><th>Après</th><th>Motif</th><th>Par</th><th>Le</th></tr></thead><tbody>
      ${d.corrections.map(c => `<tr><td class="mono">${esc(c.champ)}</td><td>${esc(c.valeur_avant ?? '—')}</td><td><b>${esc(c.valeur_apres)}</b></td><td>${esc(c.motif)}</td><td>${esc(c.auteur)}</td><td class="num">${dt(c.date_correction)}</td></tr>`).join('')}
      </tbody></table></div>` : '<p class="vide">Aucune correction.</p>';
    case 'historique':
      return `<div class="scroll"><table><thead><tr><th>Statut</th><th>Évènement</th><th>Par</th><th>Le</th></tr></thead><tbody>
      ${d.historique.map(h => `<tr><td>${h.ancien_statut && h.ancien_statut !== h.nouveau_statut ? st(h.ancien_statut) + ' → ' : ''}${st(h.nouveau_statut)}</td><td>${esc(h.commentaire)}</td><td>${esc(h.par)}</td><td class="num">${dt(h.date_changement)}</td></tr>`).join('')}
      </tbody></table></div>`;
  }
  return '';
}
function carte(s) {
  if (s.latitude == null || s.site_latitude == null) {
    return `<p class="vide">${s.latitude == null ? 'Pas de position GPS dans cette soumission.' : 'Coordonnées du site non renseignées : carte impossible.'}</p>`;
  }
  const W = 700, H = 360, lat0 = Number(s.site_latitude), lon0 = Number(s.site_longitude);
  const dx = (Number(s.longitude) - lon0) * 111320 * Math.cos(lat0 * Math.PI / 180);
  const dy = (Number(s.latitude) - lat0) * 110540;
  const rayon = 500, dist = Math.hypot(dx, dy);
  const echelle = (Math.min(W, H) / 2 - 40) / Math.max(rayon, dist);
  const cx = W / 2, cy = H / 2, px = cx + dx * echelle, py = cy - dy * echelle;
  const hors = dist > rayon;
  return `<svg class="carte" viewBox="0 0 ${W} ${H}" role="img" aria-label="Position de la soumission par rapport au site">
    <circle cx="${cx}" cy="${cy}" r="${rayon * echelle}" fill="rgba(249,193,29,.18)" stroke="#241C2D" stroke-dasharray="6 5"/>
    <text x="${cx}" y="${cy + rayon * echelle + 18}" text-anchor="middle" font-size="13" fill="#6A6170">zone de ${rayon} m autour de ${esc(s.site)}</text>
    <line x1="${cx}" y1="${cy}" x2="${px}" y2="${py}" stroke="#6A6170" stroke-width="1"/>
    <circle cx="${cx}" cy="${cy}" r="5" fill="#241C2D"/>
    <circle cx="${px}" cy="${py}" r="9" fill="${hors ? '#C62E25' : '#2F6B3A'}" stroke="#fff" stroke-width="3"/>
    <text x="${Math.min(Math.max(px, 120), W - 120)}" y="${py - 16}" text-anchor="middle" font-size="14" font-weight="700" fill="${hors ? '#C62E25' : '#241C2D'}">${hors ? 'hors zone' : 'dans la zone'} : ${Math.round(dist)} m</text>
  </svg><p class="why">Schéma sans fond de carte : centre du site ${esc(s.site)} et point GPS relevé (distance calculée par PostGIS : ${s.distance_site_m != null ? esc(s.distance_site_m) + ' m' : '—'}).</p>`;
}

// ---------- exports ----------
const exportFiltres = {mission: '', site: ''};
async function vueExports() {
  const [ref, liste, valides] = await Promise.all([api('/api/referentiel'), api('/api/exports'),
    api('/api/soumissions?statut=valide&taille=1' + (exportFiltres.mission ? '&mission=' + enc(exportFiltres.mission) : '') + (exportFiltres.site ? '&site=' + enc(exportFiltres.site) : ''))]);
  return `<div class="head"><div><h1>Exports de données validées</h1><p>Seules les soumissions validées sont exportées, avec la valeur corrigée quand elle existe. Chaque export est enregistré.</p></div></div>
  <div class="grid2"><section class="pan"><h2>Nouvel export CSV</h2>
    <div class="filters">
      <label>Mission<select data-x="mission"><option value="">Toutes</option>${ref.missions.map(m => `<option ${exportFiltres.mission === m.code ? 'selected' : ''}>${esc(m.code)}</option>`).join('')}</select></label>
      <label>Site<select data-x="site"><option value="">Tous</option>${ref.sites.map(s => `<option ${exportFiltres.site === s.code ? 'selected' : ''}>${esc(s.code)}</option>`).join('')}</select></label>
    </div>
    <p><b>${valides.total}</b> soumission(s) validée(s) dans ce périmètre.</p>
    <div class="actions"><button class="pri" id="exporter" ${valides.total ? '' : 'disabled'}>Télécharger le CSV</button></div>
    <p class="why">Fichier CSV séparé par des points-virgules, encodé en UTF-8 : il s'ouvre directement dans Excel.</p></section>
  <section class="pan"><h2>Journal des exports</h2>
    ${liste.length ? `<div class="scroll"><table><thead><tr><th>Date</th><th>Fichier</th><th class="num">Lignes</th><th>Par</th></tr></thead><tbody>
    ${liste.map(x => `<tr><td class="num">${dt(x.date_export)}</td><td class="mono">${esc(x.fichier)}</td><td class="num">${esc(x.nb_enregistrements)}</td><td>${esc(x.demandeur)}</td></tr>`).join('')}
    </tbody></table></div>` : '<p class="vide">Aucun export pour l\'instant.</p>'}</section></div>`;
}
async function exporter() {
  const q = new URLSearchParams();
  if (exportFiltres.mission) q.set('mission', exportFiltres.mission);
  if (exportFiltres.site) q.set('site', exportFiltres.site);
  const r = await fetch('/api/exports/csv?' + q, {credentials: 'same-origin'});
  if (r.status === 401) { location.href = '/login.html'; return; }
  if (r.status === 403) throw new Error("Export non autorisé pour votre rôle");
  if (!r.ok) { let m = 'Erreur HTTP ' + r.status; try { m = (await r.json()).message || m; } catch (e) { /* corps non JSON */ } throw new Error(m); }
  const blob = await r.blob();
  const nom = (/filename\*?=(?:UTF-8'')?"?([^";]+)"?/i.exec(r.headers.get('Content-Disposition') || '') || [])[1] || 'PHAOS_FIELD_export.csv';
  const a = document.createElement('a');
  a.href = URL.createObjectURL(blob);
  a.download = decodeURIComponent(nom);
  document.body.appendChild(a); a.click(); a.remove();
  setTimeout(() => URL.revokeObjectURL(a.href), 2000);
  toast(`Export téléchargé : ${r.headers.get('X-Nombre-Lignes') || '?'} ligne(s)`);
  rendre();
}

// ---------- imports et règles ----------
async function vueImports() {
  const [imports, regles] = await Promise.all([api('/api/imports?limite=30'), api('/api/controles/regles')]);
  return `<div class="head"><div><h1>Imports Kobo et règles de contrôle</h1><p>La synchronisation automatique passe toutes les 15 minutes ; chaque import est tracé.</p></div>
    <div class="actions"><button id="synchro" class="pri">Synchroniser maintenant</button></div></div>
  <section class="pan"><h2>Derniers imports</h2><div class="scroll"><table><thead><tr><th>Début</th><th>Mode</th><th>Statut</th><th class="num">Reçues</th><th class="num">Nouvelles</th><th class="num">Doublons</th><th>Message</th></tr></thead><tbody>
  ${imports.map(i => `<tr><td class="num">${dt(i.date_debut)}</td><td>${esc(LBL[i.mode] || i.mode)}</td><td>${st(i.statut)}</td><td class="num">${esc(i.nb_recues)}</td><td class="num">${esc(i.nb_nouvelles)}</td><td class="num">${esc(i.nb_doublons)}</td><td>${esc(i.message_erreur || '')}</td></tr>`).join('') || '<tr><td colspan="7" class="vide">Aucun import.</td></tr>'}
  </tbody></table></div></section>
  <section class="pan"><h2>Règles de contrôle</h2><div class="scroll"><table><thead><tr><th>Code</th><th>Règle</th><th>Type</th><th>Question</th><th>Paramètres</th><th>Gravité</th><th>Active</th></tr></thead><tbody>
  ${regles.map(r => `<tr><td><b>${esc(r.code_regle)}</b></td><td>${esc(r.libelle)}</td><td>${esc(r.type_controle)}</td><td class="mono">${esc(r.champ || '—')}</td><td class="mono">${esc(r.parametres || '')}</td><td>${grav(r.gravite)}</td><td>${r.active ? 'oui' : 'non'}</td></tr>`).join('')}
  </tbody></table></div></section>`;
}

// ---------- mon compte ----------
async function vueMonCompte() {
  return `<div class="head"><div><h1>Mon compte</h1><p>${esc(moi.nom || '')} · ${esc(moi.email)} · ${esc(moi.roles.join(', ').toLowerCase())}</p></div></div>
  ${moi.doitChangerMotDePasse ? '<p class="alerte"><b>Mot de passe temporaire :</b> choisissez votre propre mot de passe pour continuer. Personne d\'autre ne le connaîtra.</p>' : ''}
  <section class="pan"><h2>Changer mon mot de passe</h2>
    <form id="formMdp" class="form1" novalidate>
      <label>Mot de passe actuel<input type="password" name="actuel" autocomplete="current-password" required></label>
      <label>Nouveau mot de passe (10 caractères minimum)<input type="password" name="nouveau" autocomplete="new-password" minlength="10" required></label>
      <label>Confirmer le nouveau mot de passe<input type="password" name="confirmation" autocomplete="new-password" required></label>
      <p class="erreur" id="mdpErreur" hidden></p>
      <div class="actions"><button type="submit" class="pri">Enregistrer</button></div>
    </form></section>`;
}

// ---------- administration des utilisateurs (ADMIN) ----------
const ROLES = ['ADMIN', 'DATA_MANAGER', 'CHEF_MISSION', 'SUPERVISEUR', 'DIRECTION', 'ANALYSTE', 'ENQUETEUR'];
const LIB_ROLE = {ADMIN: 'Administrateur', DATA_MANAGER: 'Data manager', CHEF_MISSION: 'Chef de mission', SUPERVISEUR: 'Superviseur',
  DIRECTION: 'Direction', ANALYSTE: 'Analyste', ENQUETEUR: 'Enquêteur (KoboCollect)'};
let utilisateurs = [];
async function vueUtilisateurs() {
  if (!moi.roles.includes('ADMIN')) return '<div class="pan"><h2>Accès réservé</h2><p>Cette page est réservée aux administrateurs.</p></div>';
  utilisateurs = await api('/api/admin/utilisateurs');
  return `<div class="head"><div><h1>Utilisateurs</h1><p>${utilisateurs.filter(u => u.statut === 'actif').length} compte(s) actif(s). Un compte n'est jamais supprimé : il est désactivé, et son historique reste lisible.</p></div>
    <div class="actions"><button class="pri" id="nouvelUtilisateur">Nouveau compte</button></div></div>
  <section class="pan"><div class="scroll"><table><thead><tr><th>Nom</th><th>Email</th><th>Rôle</th><th>Compte Kobo</th><th>Connexion</th><th>Statut</th><th>Actions</th></tr></thead><tbody>
  ${utilisateurs.map((u, i) => `<tr><td><b>${esc(((u.prenom || '') + ' ' + u.nom).trim())}</b></td><td>${esc(u.email)}</td>
    <td>${esc(LIB_ROLE[u.role] || u.role || '—')}</td><td class="mono">${esc(u.compte_kobo || '—')}</td>
    <td>${u.peut_se_connecter ? (u.doit_changer_mdp ? 'mot de passe temporaire' : 'oui') : 'non'}</td>
    <td>${u.statut === 'actif' ? '<span class="st s-valide">Actif</span>' : '<span class="st s-collecte">Inactif</span>'}</td>
    <td><div class="actions"><button class="petit" data-u-role="${i}">Rôle</button>
      ${u.role !== 'ENQUETEUR' ? `<button class="petit" data-u-mdp="${i}">Réinitialiser</button>` : ''}
      <button class="petit ${u.statut === 'actif' ? 'dng' : ''}" data-u-statut="${i}">${u.statut === 'actif' ? 'Désactiver' : 'Réactiver'}</button></div></td></tr>`).join('')}
  </tbody></table></div></section>
  <p class="why">Le mot de passe temporaire n'est affiché qu'une fois : transmettez-le de vive voix ou par un canal sûr. L'utilisateur devra le changer à sa première connexion.</p>`;
}
function montrerSecret(titre, email, mdp) {
  dialogue(titre, `<p>Compte : <b>${esc(email)}</b></p><p>Mot de passe temporaire, <b>affiché une seule fois</b> :</p>
    <p class="secret">${esc(mdp)}</p><p class="why">Transmettez-le de vive voix ou par un canal sûr. Il devra être changé à la première connexion.</p>
    <div class="actions"><button type="button" id="copierSecret">Copier</button></div>`, async () => { rendre(); });
  $('#dlgOk').textContent = 'J\'ai transmis le mot de passe';
  $('#dlgX').hidden = true;
  const b = $('#copierSecret');
  b.addEventListener('click', async () => { try { await navigator.clipboard.writeText(mdp); toast('Copié'); } catch (e) { toast('Copie impossible : sélectionnez le texte', true); } });
}

// ---------- routage (#tableau, #soumissions, #soumission/<id>, #exports, #imports) ----------
async function rendre() {
  // Mot de passe temporaire : on reste sur « Mon compte » tant qu'il n'est pas changé
  if (moi.doitChangerMotDePasse && location.hash !== '#mon-compte') { location.hash = 'mon-compte'; return; }
  const h = location.hash.slice(1) || 'tableau';
  const [vue, param] = h.split('/');
  document.querySelectorAll('nav a').forEach(a => {
    const k = a.getAttribute('href').slice(1);
    if (k === vue || (vue === 'soumission' && k === 'soumissions')) a.setAttribute('aria-current', 'page'); else a.removeAttribute('aria-current');
  });
  try {
    let html;
    if (vue === 'soumissions') html = await vueSoumissions();
    else if (vue === 'soumission' && param) html = await vueDetail(param);
    else if (vue === 'exports') html = await vueExports();
    else if (vue === 'imports') html = await vueImports();
    else if (vue === 'utilisateurs') html = await vueUtilisateurs();
    else if (vue === 'mon-compte') html = await vueMonCompte();
    else html = await vueTableau();
    app.innerHTML = html;
  } catch (e) {
    app.innerHTML = `<div class="pan"><h2>Impossible de charger la page</h2><p class="erreur">${esc(e.message)}</p>
      <p class="why">Vérifiez que l'application tourne (GET /api/sante) puis rechargez.</p></div>`;
  }
}

// ---------- actions ----------
const champMotif = (label = 'Motif (obligatoire)') => `<label>${label}<textarea name="motif" required></textarea></label>`;
function exigerMotif(v) { if (!v.motif || !v.motif.trim()) throw new Error('Le motif est obligatoire'); }

app.addEventListener('click', async e => {
  const t = e.target.closest('button, tr.row');
  if (!t) return;
  try {
    if (t.matches('tr.row')) { location.hash = 'soumission/' + t.dataset.id; return; }
    if (t.id === 'synchro') { t.disabled = true; toast('Synchronisation en cours…'); await synchroniser(); return; }
    if (t.id === 'raz') { Object.assign(filtres, {mission: '', site: '', statut: '', enqueteur: '', du: '', au: '', page: 0}); rendre(); return; }
    if (t.dataset.page !== undefined) { filtres.page = Number(t.dataset.page); rendre(); return; }
    if (t.dataset.onglet) { detailEtat.onglet = t.dataset.onglet; rendre(); return; }
    if (t.id === 'exporter') { t.disabled = true; await exporter(); return; }

    if (t.id === 'nouvelUtilisateur') {
      dialogue('Nouveau compte', `
        <label>Nom<input name="nom" required></label>
        <label>Prénom<input name="prenom"></label>
        <label>Email<input name="email" type="email" required></label>
        <label>Rôle<select name="role">${ROLES.map(r => `<option value="${r}" ${r === 'SUPERVISEUR' ? 'selected' : ''}>${esc(LIB_ROLE[r])}</option>`).join('')}</select></label>
        <label>Identifiant KoboCollect (obligatoire pour un enquêteur)<input name="compteKobo" placeholder="ex. phaos_enq03"></label>`,
        async v => {
          const r = await api('/api/admin/utilisateurs', {method: 'POST', body: {nom: v.nom, prenom: v.prenom, email: v.email, role: v.role, compteKobo: v.compteKobo}});
          if (r.motDePasseTemporaire) setTimeout(() => montrerSecret('Compte créé', r.email, r.motDePasseTemporaire), 0);
          else { toast('Enquêteur ajouté : ses soumissions seront acceptées à l\'import'); rendre(); }
        });
      return;
    }
    if (t.dataset.uRole !== undefined) {
      const u = utilisateurs[Number(t.dataset.uRole)];
      dialogue('Rôle de ' + u.email, `<label>Rôle<select name="role">${ROLES.map(r => `<option value="${r}" ${r === u.role ? 'selected' : ''}>${esc(LIB_ROLE[r])}</option>`).join('')}</select></label>
        <label>Identifiant KoboCollect<input name="compteKobo" value="${esc(u.compte_kobo || '')}"></label>`, async v => {
        await api('/api/admin/utilisateurs/' + enc(u.id), {method: 'PUT', body: {role: v.role, compteKobo: v.compteKobo}});
        toast('Compte mis à jour'); rendre();
      });
      return;
    }
    if (t.dataset.uStatut !== undefined) {
      const u = utilisateurs[Number(t.dataset.uStatut)], actif = u.statut === 'actif';
      dialogue((actif ? 'Désactiver ' : 'Réactiver ') + u.email, `<p>${actif ? 'La personne ne pourra plus se connecter. Son historique reste conservé.' : 'La personne pourra de nouveau se connecter.'}</p>`, async () => {
        await api('/api/admin/utilisateurs/' + enc(u.id), {method: 'PUT', body: {statut: actif ? 'inactif' : 'actif'}});
        toast(actif ? 'Compte désactivé' : 'Compte réactivé'); rendre();
      });
      return;
    }
    if (t.dataset.uMdp !== undefined) {
      const u = utilisateurs[Number(t.dataset.uMdp)];
      dialogue('Réinitialiser le mot de passe', `<p>Un nouveau mot de passe temporaire sera créé pour <b>${esc(u.email)}</b>. L'ancien ne fonctionnera plus.</p>`, async () => {
        const r = await api('/api/admin/utilisateurs/' + enc(u.id) + '/reinitialiser', {method: 'POST'});
        setTimeout(() => montrerSecret('Mot de passe réinitialisé', r.email, r.motDePasseTemporaire), 0);
      });
      return;
    }

    const d = detailEtat.donnees;
    if (!d) return;
    const id = d.soumission.id;
    if (t.dataset.corriger !== undefined) {
      const x = d.donnees[Number(t.dataset.corriger)];
      const ouv = d.anomalies.filter(a => a.statut === 'ouverte');
      dialogue('Corriger « ' + x.question + ' »', `
        <p class="why">Valeur brute conservée : <b>${esc(x.valeur_brute)}</b>${x.valeur_corrigee != null ? ' · dernière correction : <b>' + esc(x.valeur_corrigee) + '</b>' : ''}</p>
        <label>Nouvelle valeur<input name="valeur" value="${esc(x.valeur_corrigee ?? x.valeur_brute)}"></label>
        ${champMotif()}
        ${ouv.length ? `<label>Cette correction résout l'anomalie (facultatif)<select name="idAnomalie"><option value="">Aucune</option>${ouv.map(a => `<option value="${esc(a.id)}">${esc(a.code_regle)} – ${esc(a.regle)}</option>`).join('')}</select></label>` : ''}`,
        async v => {
          exigerMotif(v);
          await api(`/api/soumissions/${enc(id)}/corrections`, {method: 'POST', body: {champ: x.champ, valeur: v.valeur, motif: v.motif, idAnomalie: v.idAnomalie || null}});
          toast('Correction enregistrée : statut Corrigé'); rendre();
        });
      return;
    }
    if (t.dataset.resoudre || t.dataset.ignorer) {
      const resoudre = !!t.dataset.resoudre, idA = t.dataset.resoudre || t.dataset.ignorer;
      const a = d.anomalies.find(x => x.id === idA);
      dialogue((resoudre ? 'Résoudre ' : 'Ignorer ') + a.code_regle, `<p>${esc(a.description)}</p>${champMotif()}`, async v => {
        exigerMotif(v);
        await api(`/api/anomalies/${enc(idA)}/${resoudre ? 'resoudre' : 'ignorer'}`, {method: 'POST', body: {motif: v.motif}});
        toast('Anomalie ' + (resoudre ? 'résolue' : 'ignorée')); rendre();
      });
      return;
    }
    if (t.id === 'valider') {
      dialogue('Valider ' + d.soumission.reference, `<p>La soumission sera <b>verrouillée</b> et marquée « Approved » dans Kobo.</p>
        <label>Commentaire (facultatif)<textarea name="commentaire"></textarea></label>`, async v => {
        const r = await api(`/api/soumissions/${enc(id)}/valider`, {method: 'POST', body: {commentaire: v.commentaire}});
        toast(r.kobo === 'ok' ? 'Validée, et statut envoyé à Kobo' : 'Validée ; Kobo : ' + r.kobo, r.kobo !== 'ok'); rendre();
      });
      return;
    }
    if (t.id === 'rejeter') {
      dialogue('Rejeter ' + d.soumission.reference, `<p>L'enquêteur devra refaire la collecte. La soumission sera marquée « Not approved » dans Kobo.</p>${champMotif()}`, async v => {
        exigerMotif(v);
        const r = await api(`/api/soumissions/${enc(id)}/rejeter`, {method: 'POST', body: {motif: v.motif}});
        toast(r.kobo === 'ok' ? 'Rejetée, et statut envoyé à Kobo' : 'Rejetée ; Kobo : ' + r.kobo, r.kobo !== 'ok'); rendre();
      });
    }
  } catch (err) {
    toast(err.message, true);
    t.disabled = false;
  }
});
app.addEventListener('submit', async e => {
  if (e.target.id !== 'formMdp') return;
  e.preventDefault();
  const f = new FormData(e.target), err = $('#mdpErreur');
  err.hidden = true;
  try {
    if (f.get('nouveau') !== f.get('confirmation')) throw new Error('La confirmation ne correspond pas au nouveau mot de passe');
    await api('/api/moi/mot-de-passe', {method: 'POST', body: {actuel: f.get('actuel'), nouveau: f.get('nouveau')}});
    moi.doitChangerMotDePasse = false;
    toast('Mot de passe changé');
    location.hash = 'tableau';
  } catch (ex) { err.textContent = ex.message; err.hidden = false; }
});
app.addEventListener('keydown', e => { if (e.key === 'Enter' && e.target.matches('tr.row')) e.target.click(); });
app.addEventListener('change', e => {
  const t = e.target;
  if (t.dataset.f !== undefined) { filtres[t.dataset.f] = t.value; filtres.page = 0; rendre(); }
  if (t.dataset.x !== undefined) { exportFiltres[t.dataset.x] = t.value; rendre(); }
});
app.addEventListener('input', e => {
  if (e.target.id === 'recherche') {
    detailEtat.recherche = e.target.value;
    const pos = e.target.selectionStart;
    $('#onglet').innerHTML = onglet(detailEtat.donnees, MODIFIABLES.includes(detailEtat.donnees.soumission.statut) && peutSuperviser());
    const r = $('#recherche'); r.focus(); r.setSelectionRange(pos, pos);
  }
});
$('#deco').addEventListener('click', async () => {
  try { await fetch('/logout', {method: 'POST', credentials: 'same-origin', headers: {'X-XSRF-TOKEN': cookie('XSRF-TOKEN')}}); } catch (e) { /* on redirige quand même */ }
  location.href = '/login.html?deconnecte';
});
window.addEventListener('hashchange', rendre);
api('/api/moi').then(m => {
  moi = m;
  $('#moi').textContent = (m.nom || m.email) + (m.roles.length ? ' · ' + m.roles.join(', ').toLowerCase() : '');
  $('#navAdmin').hidden = !m.roles.includes('ADMIN');
  rendre();
}).catch(() => { /* 401 : redirection déjà faite */ });
})();
