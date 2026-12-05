/*
 * Éditeur web XSMP : formulaire de candidature + réglages des candidatures.
 * Fonctionne comme l'éditeur LuckPerms :
 *   1. /xsmp web dépose les données sur pastes.dev et donne un lien vers cette page (#code) ;
 *   2. la page charge les données, on modifie avec l'aperçu en direct ;
 *   3. « Enregistrer » dépose les modifs sur pastes.dev et donne la commande /xsmp web <code>.
 * Aucune donnée de joueur ne passe par ici : seulement les questions et les réglages.
 */
(function () {
  'use strict';

  const API = 'https://api.pastes.dev/';
  const FORMAT = 1;
  const PINK = '#ff7aa8';
  const GREEN = '#7bed9f';
  const BLUE = '#7fe7ff';
  const LINE = '<dark_gray><st>' + ' '.repeat(60) + '</st></dark_gray>';
  const COMMAND = '/candidature';
  const DRAFT_KEY = 'xsmp-editor-draft';
  const SAMPLE_NAME = 'Steve';
  const SAMPLE_NUMBER = '4F2A9C';

  const TYPES = {
    text: { label: 'Réponse libre', icon: 'text', desc: 'Le joueur écrit sa réponse dans un champ de texte du menu.' },
    yes_no: { label: 'Oui / Non', icon: 'yesno', desc: 'Deux boutons dans le menu : Oui ou Non.' },
    choice: { label: 'Choix multiple', icon: 'choice', desc: 'Un bouton par choix dans le menu (A, B, C…).' },
    rules: { label: 'Règlement', icon: 'book', desc: 'Le règlement s\'affiche en entier, J\'accepte / Je refuse en bas.' },
  };

  const GROUPS = [
    { id: 'activation', title: 'Activation', icon: 'power' },
    { id: 'room', title: 'Salle d\'attente', icon: 'moon' },
    { id: 'notify', title: 'Notifications des admins', icon: 'bell' },
    { id: 'accepted', title: 'Accueil à l\'acceptation', icon: 'star' },
    { id: 'refuse', title: 'Refus', icon: 'clock' },
    { id: 'faction', title: 'Factions', icon: 'flag' },
    { id: 'messages', title: 'Messages', icon: 'chat' },
  ];

  const SETTINGS = [
    { key: 'enabled', kind: 'bool', group: 'activation', label: 'Candidatures activées', help: 'Les joueurs sans candidature acceptée passent par la salle d\'attente et répondent au formulaire. Les admins sont exemptés.' },
    { key: 'waiting-room.title', kind: 'bool', group: 'room', label: 'Title « CANDIDATURE »', help: 'Affiché en grand à l\'arrivée du candidat, avant le formulaire.' },
    { key: 'notify.title', kind: 'bool', group: 'notify', label: 'Title à chaque candidature', help: 'En plus du message dans le chat.' },
    { key: 'notify.sound', kind: 'bool', group: 'notify', label: 'Son à chaque candidature' },
    { key: 'accepted.title', kind: 'bool', group: 'accepted', label: 'Title « BIENVENUE »', help: 'Pour le joueur accepté.' },
    { key: 'accepted.fireworks', kind: 'bool', group: 'accepted', label: 'Feux d\'artifice', help: 'Sans dégâts, aux couleurs de sa faction.' },
    { key: 'accepted.announce', kind: 'bool', group: 'accepted', label: 'Annonce au serveur', help: 'Tout le monde voit l\'arrivée du nouveau joueur.' },
    { key: 'rules-delay', kind: 'int', group: 'room', min: 0, max: 300, unit: 's', label: 'Temps de lecture du règlement', help: 'Secondes avant que le candidat puisse cliquer « J\'accepte ». 0 = tout de suite.' },
    { key: 'rules-reaccept', kind: 'bool', group: 'room', label: 'Réaccepter le règlement modifié', help: 'Quand le règlement change, chaque joueur (sauf les admins) doit le relire et l\'accepter à sa prochaine connexion. Refus = déconnecté, sans rien perdre.' },
    { key: 'auto-refuse', kind: 'bool', group: 'refuse', label: 'Refus automatique', help: 'Désactivé : une réponse éliminatoire est juste signalée aux admins. Activé : la candidature est refusée tout de suite, sans dire au candidat quelle réponse pose problème.' },
    { key: 'auto-refuse-hours', kind: 'int', group: 'refuse', min: 0, max: 720, unit: 'h', label: 'Délai après un refus automatique', help: 'Avant de pouvoir recandidater. 0 = tout de suite.' },
    { key: 'default-refuse-hours', kind: 'int', group: 'refuse', min: 1, max: 720, unit: 'h', label: 'Délai proposé quand un admin refuse', help: 'Modifiable à chaque refus.' },
    { key: 'faction-chat-prefix', kind: 'text', group: 'faction', min: 1, max: 3, label: 'Préfixe du chat de faction', help: 'Un message qui commence par ce préfixe part dans le chat de faction.' },
    { key: 'messages.welcome', kind: 'text', group: 'messages', min: 1, max: 600, rich: true, label: 'Message d\'accueil', help: 'Sous « Bienvenue » dans le chat du candidat.' },
    { key: 'messages.submitted-kick', kind: 'text', group: 'messages', min: 1, max: 600, rich: true, label: 'Déconnexion après l\'envoi', help: '<number> = numéro de la candidature.' },
    { key: 'messages.rules-kick', kind: 'text', group: 'messages', min: 1, max: 600, rich: true, label: 'Déconnexion si le règlement est refusé' },
  ];

  const DEFAULT_LIMITS = { questions: 21, choices: 6, choiceLength: 30, questionLength: 256, pages: 30, pageLength: 1024, input: 50, textMax: 250 };

  const S = {
    key: null,
    demo: false,
    data: null,
    limits: DEFAULT_LIMITS,
    form: [],
    settings: {},
    original: { form: [], settings: {} },
    selected: -1,
    tab: 'form',
    preview: 'chat',
    bookId: null,
    bookPage: 0,
    simulateRefusal: false,
    saving: false,
    savedState: null,
    lastCommand: null,
    expired: false,
  };

  // ───────────────────────────── Outils ─────────────────────────────

  const $ = (sel, root) => (root || document).querySelector(sel);
  const clone = (o) => JSON.parse(JSON.stringify(o));

  function h(tag, attrs, ...children) {
    const el = document.createElement(tag);
    if (attrs) {
      for (const [k, v] of Object.entries(attrs)) {
        if (v === null || v === undefined || v === false) continue;
        if (k === 'class') el.className = v;
        else if (k === 'html') el.innerHTML = v;
        else if (k === 'text') el.textContent = v;
        else if (k.startsWith('on')) el.addEventListener(k.slice(2), v);
        else if (k === 'value') el.value = v;
        else el.setAttribute(k, v === true ? '' : v);
      }
    }
    for (const child of children.flat()) {
      if (child === null || child === undefined || child === false) continue;
      el.appendChild(typeof child === 'string' ? document.createTextNode(child) : child);
    }
    return el;
  }

  const ICONS = {
    grip: '<circle cx="9" cy="6" r="1.6"/><circle cx="15" cy="6" r="1.6"/><circle cx="9" cy="12" r="1.6"/><circle cx="15" cy="12" r="1.6"/><circle cx="9" cy="18" r="1.6"/><circle cx="15" cy="18" r="1.6"/>',
    up: '<path d="M12 19V5M5 12l7-7 7 7" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round" stroke-linejoin="round"/>',
    down: '<path d="M12 5v14M19 12l-7 7-7-7" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round" stroke-linejoin="round"/>',
    copy: '<rect x="9" y="9" width="11" height="11" rx="2" fill="none" stroke="currentColor" stroke-width="2"/><path d="M5 15V6a2 2 0 0 1 2-2h9" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round"/>',
    trash: '<path d="M4 7h16M10 11v6M14 11v6M6 7l1 12a2 2 0 0 0 2 2h6a2 2 0 0 0 2-2l1-12M9 7V4h6v3" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round" stroke-linejoin="round"/>',
    plus: '<path d="M12 5v14M5 12h14" fill="none" stroke="currentColor" stroke-width="2.4" stroke-linecap="round"/>',
    x: '<path d="M6 6l12 12M18 6L6 18" fill="none" stroke="currentColor" stroke-width="2.2" stroke-linecap="round"/>',
    text: '<path d="M4 20h4L19 9l-4-4L4 16v4zM13.5 6.5l4 4" fill="none" stroke="currentColor" stroke-width="2" stroke-linejoin="round"/>',
    yesno: '<path d="M4 12l4 4 8-9" fill="none" stroke="currentColor" stroke-width="2.2" stroke-linecap="round" stroke-linejoin="round"/><path d="M15 15l5 5M20 15l-5 5" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round"/>',
    choice: '<circle cx="5" cy="6" r="2"/><circle cx="5" cy="12" r="2"/><circle cx="5" cy="18" r="2"/><path d="M10 6h10M10 12h10M10 18h10" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round"/>',
    book: '<path d="M4 5a2 2 0 0 1 2-2h13v16H6a2 2 0 0 0-2 2V5z M6 19h13v2H6" fill="none" stroke="currentColor" stroke-width="2" stroke-linejoin="round"/><path d="M8 7h7M8 11h7" stroke="currentColor" stroke-width="2" stroke-linecap="round"/>',
    power: '<path d="M12 3v8M6.3 6.3a8 8 0 1 0 11.4 0" fill="none" stroke="currentColor" stroke-width="2.2" stroke-linecap="round"/>',
    moon: '<path d="M20 14.5A8 8 0 0 1 9.5 4a8 8 0 1 0 10.5 10.5z" fill="none" stroke="currentColor" stroke-width="2" stroke-linejoin="round"/>',
    bell: '<path d="M6 16V11a6 6 0 1 1 12 0v5l2 2H4l2-2zM10 21h4" fill="none" stroke="currentColor" stroke-width="2" stroke-linejoin="round" stroke-linecap="round"/>',
    star: '<path d="M12 3l2.6 5.6 6.1.7-4.5 4.2 1.2 6L12 16.6 6.6 19.5l1.2-6L3.3 9.3l6.1-.7z" fill="none" stroke="currentColor" stroke-width="2" stroke-linejoin="round"/>',
    clock: '<circle cx="12" cy="12" r="9" fill="none" stroke="currentColor" stroke-width="2"/><path d="M12 7v5l3 2" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round"/>',
    flag: '<path d="M5 21V4M5 4h11l-2 4 2 4H5" fill="none" stroke="currentColor" stroke-width="2" stroke-linejoin="round" stroke-linecap="round"/>',
    chat: '<path d="M4 5h16v11H9l-5 4V5z" fill="none" stroke="currentColor" stroke-width="2" stroke-linejoin="round"/>',
    save: '<path d="M5 3h11l3 3v15H5zM8 3v5h8V3M8 21v-7h8v7" fill="none" stroke="currentColor" stroke-width="2" stroke-linejoin="round"/>',
    undo: '<path d="M9 14L4 9l5-5M4 9h11a5 5 0 0 1 0 10h-3" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round" stroke-linejoin="round"/>',
    sparkle: '<path d="M12 3l1.8 5.2L19 10l-5.2 1.8L12 17l-1.8-5.2L5 10l5.2-1.8z" fill="currentColor"/>',
    timer: '<circle cx="12" cy="13" r="8" fill="none" stroke="currentColor" stroke-width="2"/><path d="M12 9v4l2 2M9 2h6" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round"/>',
    warn: '<path d="M12 3l10 18H2z" fill="none" stroke="currentColor" stroke-width="2" stroke-linejoin="round"/><path d="M12 10v5M12 18v.5" stroke="currentColor" stroke-width="2.2" stroke-linecap="round"/>',
    check: '<path d="M4 12l5 5L20 6" fill="none" stroke="currentColor" stroke-width="2.4" stroke-linecap="round" stroke-linejoin="round"/>',
    palette: '<path d="M12 3a9 9 0 1 0 0 18c1.1 0 1.6-.8 1.6-1.6 0-1-.8-1.4-.8-2.3 0-.9.7-1.6 1.6-1.6H17a4 4 0 0 0 4-4C21 6.8 17 3 12 3z" fill="none" stroke="currentColor" stroke-width="2"/><circle cx="7.5" cy="11" r="1.4"/><circle cx="10" cy="7" r="1.4"/><circle cx="15" cy="7" r="1.4"/>',
  };

  function icon(name, cls) {
    const span = document.createElement('span');
    span.className = 'ico' + (cls ? ' ' + cls : '');
    span.innerHTML = '<svg viewBox="0 0 24 24" width="18" height="18" fill="currentColor" aria-hidden="true">' + (ICONS[name] || '') + '</svg>';
    return span;
  }

  function newId() {
    let id;
    do {
      id = 'w' + Math.random().toString(36).slice(2, 9);
    } while (S.form.some(q => q.id === id));
    return id;
  }

  function letter(i) {
    return String.fromCharCode(65 + Math.min(25, i));
  }

  function placeholders() {
    return { server: S.data ? S.data.server : '', prefix: S.data ? S.data.prefix : '' };
  }

  function mm(text, opts) {
    return MM.toHtml(text, Object.assign({ placeholders: placeholders(), shadow: true }, opts || {}));
  }

  function plural(n, word) {
    return n + ' ' + word + (n > 1 ? 's' : '');
  }

  // ───────────────────────────── Questions ─────────────────────────────

  function normalize(q) {
    return {
      id: String(q.id || ''),
      type: TYPES[q.type] ? q.type : 'text',
      text: String(q.text || ''),
      choices: Array.isArray(q.choices) ? q.choices.map(String) : [],
      accepted: Array.isArray(q.accepted) ? q.accepted.map(Number).filter(Number.isFinite) : [],
      'min-length': Number.isFinite(q['min-length']) ? q['min-length'] : 1,
      'max-length': Number.isFinite(q['max-length']) ? q['max-length'] : S.limits.input,
      pages: Array.isArray(q.pages) ? q.pages.map(String) : [],
    };
  }

  /** Même forme que Question.serialize() du plugin. */
  function serialize(q) {
    const o = { id: q.id, type: q.type, text: q.text.trim() };
    if (q.type === 'choice') o.choices = q.choices.map(c => c.trim());
    if (q.type === 'choice' || q.type === 'yes_no') o.accepted = [...q.accepted].sort((a, b) => a - b);
    if (q.type === 'text') {
      o['min-length'] = q['min-length'];
      o['max-length'] = q['max-length'];
    }
    if (q.type === 'rules') o.pages = q.pages.slice();
    return o;
  }

  function options(q) {
    return q.type === 'yes_no' ? ['Oui', 'Non'] : q.type === 'choice' ? q.choices : [];
  }

  function acceptable(q, i) {
    return q.accepted.length === 0 || q.accepted.includes(i);
  }

  function setType(q, type) {
    if (q.type === type) return;
    q.type = type;
    q.accepted = [];
    if (type === 'choice' && q.choices.length < 2) {
      while (q.choices.length < 2) q.choices.push('');
    }
    if (type === 'rules' && q.pages.length === 0) q.pages.push('');
  }

  function toggleAccepted(q, i) {
    const all = options(q).map((_, k) => k);
    let set = q.accepted.length === 0 ? all.slice() : q.accepted.slice();
    if (set.includes(i)) set = set.filter(k => k !== i);
    else set.push(i);
    if (set.length === 0) return false;
    q.accepted = set.length === all.length ? [] : set.sort((a, b) => a - b);
    return true;
  }

  function validateQuestion(q) {
    const L = S.limits;
    const errors = [];
    const text = q.text.trim();
    if (!text) errors.push('Le texte de la question est vide.');
    else if (text.length > L.questionLength) errors.push('Question trop longue (' + L.questionLength + ' caractères max).');
    if (q.type === 'text') {
      const min = q['min-length'];
      const max = q['max-length'];
      if (!Number.isInteger(max) || max < 1 || max > L.textMax) errors.push('Longueur maximale : entre 1 et ' + L.textMax + '.');
      else if (!Number.isInteger(min) || min < 0 || min > max) errors.push('Longueur minimale : entre 0 et ' + max + '.');
    }
    if (q.type === 'choice') {
      if (q.choices.length < 2 || q.choices.length > L.choices) errors.push('Il faut entre 2 et ' + L.choices + ' choix.');
      q.choices.forEach((c, k) => {
        if (!c.trim()) errors.push('Le choix ' + letter(k) + ' est vide.');
        else if (c.trim().length > L.choiceLength) errors.push('Choix ' + letter(k) + ' trop long (' + L.choiceLength + ' max).');
      });
    }
    if (q.type === 'rules') {
      if (q.pages.length < 1 || q.pages.length > L.pages) errors.push('Le règlement doit avoir entre 1 et ' + L.pages + ' pages.');
      q.pages.forEach((p, k) => {
        if (!p.trim()) errors.push('La page ' + (k + 1) + ' est vide.');
        else if (p.length > L.pageLength) errors.push('Page ' + (k + 1) + ' trop longue (' + L.pageLength + ' max).');
      });
    }
    return errors;
  }

  function validateSetting(s, v) {
    if (s.kind === 'int') {
      if (!Number.isInteger(v) || v < s.min || v > s.max) return 'Entre ' + s.min + ' et ' + s.max + '.';
    }
    if (s.kind === 'text') {
      const t = s.key === 'faction-chat-prefix' ? String(v || '').trim() : String(v || '');
      if (!t.trim()) return 'Ne peut pas être vide.';
      if (t.length > s.max) return s.max + ' caractères max.';
    }
    return null;
  }

  function allErrors() {
    const list = [];
    if (S.form.length > S.limits.questions) list.push({ where: 'Formulaire', msg: 'Trop de questions (' + S.limits.questions + ' max).' });
    S.form.forEach((q, i) => validateQuestion(q).forEach(msg => list.push({ where: 'Question ' + (i + 1), msg, index: i })));
    for (const s of SETTINGS) {
      const err = validateSetting(s, S.settings[s.key]);
      if (err) list.push({ where: s.label, msg: err, setting: s.key });
    }
    if (S.settings.enabled === true && S.form.length === 0) {
      list.push({ where: 'Candidatures activées', msg: 'Impossible d\'activer avec un formulaire vide.', setting: 'enabled' });
    }
    return list;
  }

  // ───────────────────────────── Changements (comme le récap du plugin) ─────────────────────────────

  function shorten(s, max) {
    return s.length <= max ? s : s.slice(0, max - 1) + '…';
  }

  function whatChanged(o, q) {
    const parts = [];
    if (o.type !== q.type) parts.push('type');
    if (o.text !== q.text) parts.push('texte');
    if (JSON.stringify(o.choices || []) !== JSON.stringify(q.choices || [])) parts.push('choix');
    if (JSON.stringify(o.accepted || []) !== JSON.stringify(q.accepted || [])) parts.push('réponses acceptées');
    if (o['min-length'] !== q['min-length'] || o['max-length'] !== q['max-length']) parts.push('longueur');
    if (JSON.stringify(o.pages || []) !== JSON.stringify(q.pages || [])) parts.push('pages');
    return parts.length ? parts.join(', ') : 'détails';
  }

  function changes() {
    const list = [];
    const before = S.original.form.map(serialize);
    const now = S.form.map(serialize);
    const old = new Map(before.map(q => [q.id, q]));
    const ids = new Set(now.map(q => q.id));
    now.forEach((q, i) => {
      const o = old.get(q.id);
      const name = shorten(q.text || '(vide)', 48);
      if (!o) list.push({ kind: 'add', text: 'Question ' + (i + 1) + ' ajoutée : ' + name, detail: TYPES[q.type].label });
      else if (JSON.stringify(o) !== JSON.stringify(q)) list.push({ kind: 'edit', text: 'Question ' + (i + 1) + ' modifiée : ' + name, detail: whatChanged(o, q) });
    });
    before.forEach(o => {
      if (!ids.has(o.id)) list.push({ kind: 'del', text: 'Question supprimée : ' + shorten(o.text, 48) });
    });
    const oldOrder = before.map(q => q.id).filter(id => ids.has(id));
    const newOrder = now.map(q => q.id).filter(id => old.has(id));
    if (JSON.stringify(oldOrder) !== JSON.stringify(newOrder)) list.push({ kind: 'move', text: 'Ordre des questions changé' });
    for (const s of SETTINGS) {
      const a = S.original.settings[s.key];
      const b = S.settings[s.key];
      if (JSON.stringify(a) === JSON.stringify(b)) continue;
      let detail;
      if (s.kind === 'bool') detail = b ? 'activé' : 'désactivé';
      else if (s.kind === 'int') detail = a + ' → ' + b + ' ' + s.unit;
      else if (s.key === 'faction-chat-prefix') detail = a + ' → ' + b;
      else detail = 'modifié';
      list.push({ kind: 'setting', text: s.label, detail });
    }
    return list;
  }

  function payload() {
    return {
      type: 'xsmp-edits',
      format: FORMAT,
      session: S.data.session,
      form: S.form.map(serialize),
      settings: Object.fromEntries(SETTINGS.map(s => [s.key, s.key === 'faction-chat-prefix' ? String(S.settings[s.key]).trim() : S.settings[s.key]])),
    };
  }

  function stateString() {
    return JSON.stringify({ form: S.form.map(serialize), settings: S.settings });
  }

  // ───────────────────────────── Brouillon (navigateur) ─────────────────────────────

  let draftTimer = null;

  function saveDraftSoon() {
    if (S.demo) return;
    clearTimeout(draftTimer);
    draftTimer = setTimeout(() => {
      try {
        localStorage.setItem(DRAFT_KEY, JSON.stringify({
          key: S.key, at: Date.now(), server: MM.plain(S.data.server, {}),
          form: S.form.map(serialize), settings: S.settings,
        }));
      } catch (e) { /* stockage plein ou bloqué : tant pis */ }
    }, 400);
  }

  function readDraft() {
    try {
      const d = JSON.parse(localStorage.getItem(DRAFT_KEY) || 'null');
      return d && Array.isArray(d.form) && d.settings ? d : null;
    } catch (e) {
      return null;
    }
  }

  function clearDraft() {
    try { localStorage.removeItem(DRAFT_KEY); } catch (e) { /* rien */ }
  }

  function applyDraft(d) {
    S.form = d.form.map(normalize);
    for (const s of SETTINGS) {
      if (Object.prototype.hasOwnProperty.call(d.settings, s.key)) S.settings[s.key] = d.settings[s.key];
    }
  }

  // ───────────────────────────── Démarrage ─────────────────────────────

  async function boot() {
    const key = decodeURIComponent(location.hash.replace(/^#/, '')).trim();
    if (!key) return landing();
    if (key === 'demo') return start(demoData(), null, true);
    if (!/^[A-Za-z0-9]{3,40}$/.test(key)) return failure('Lien invalide', 'Ce lien ne ressemble pas à un lien de l\'éditeur. Retape /xsmp web en jeu pour en avoir un nouveau.');
    let data;
    try {
      const res = await fetch(API + key, { cache: 'no-store' });
      if (res.status === 404) return failure('Lien introuvable', 'Ce lien n\'existe pas ou a été supprimé. Retape /xsmp web en jeu pour en avoir un nouveau.');
      if (!res.ok) throw new Error('HTTP ' + res.status);
      data = await res.json();
    } catch (e) {
      return failure('Chargement impossible', 'Le service de partage (pastes.dev) ne répond pas. Réessaie dans un instant. (' + e.message + ')');
    }
    if (!data || data.type !== 'xsmp-editor') {
      return failure('Lien invalide', 'Ce lien ne vient pas de /xsmp web.');
    }
    if (data.format !== FORMAT) {
      return failure('Versions différentes', 'Ce lien vient d\'une version de XSMP que cet éditeur ne connaît pas (format ' + data.format + '). Mets XSMP à jour, ou recharge la page.');
    }
    start(data, key, false);
  }

  function demoData() {
    return {
      type: 'xsmp-editor', format: FORMAT, version: 'démo', session: 'demo', expires: Date.now() + 60 * 60000,
      server: '<gradient:#ffb347:#ff5e62><bold>✦ X SMP ✦</bold></gradient>',
      prefix: '<gradient:#ffb347:#ff5e62><bold>XSMP</bold></gradient> <dark_gray>»</dark_gray> ',
      limits: DEFAULT_LIMITS,
      form: EXAMPLE,
      example: EXAMPLE,
      settings: {
        enabled: false, 'waiting-room.title': true, 'notify.title': true, 'notify.sound': true,
        'accepted.title': true, 'accepted.fireworks': true, 'accepted.announce': true, 'rules-delay': 10, 'rules-reaccept': true, 'auto-refuse': false, 'auto-refuse-hours': 24, 'default-refuse-hours': 24,
        'faction-chat-prefix': '!',
        'messages.welcome': 'Ce serveur est en <gold>whitelist sélective</gold> : pour jouer, réponds à quelques questions. Un admin lira ta candidature et te donnera une réponse.',
        'messages.submitted-kick': '<white>Merci pour ta candidature <#ff7aa8><bold>#<number></bold></#ff7aa8> !\n\n<gray>Tu pourras suivre son avancement en te reconnectant.\n<gray>À bientôt !',
        'messages.rules-kick': '<white>Tu dois accepter le règlement pour jouer sur le serveur.\n\n<gray>Reconnecte-toi pour recommencer ta candidature.',
      },
    };
  }

  const EXAMPLE = [
    { id: 'age', type: 'text', text: 'Quel âge as-tu ?', 'min-length': 1, 'max-length': 50 },
    { id: 'decouverte', type: 'choice', text: 'Comment as-tu connu le serveur ?', choices: ['Un ami', 'Discord', 'Une vidéo', 'Autre'], accepted: [] },
    { id: 'experience', type: 'text', text: 'Parle-nous un peu de toi et de ta façon de jouer.', 'min-length': 10, 'max-length': 150 },
    {
      id: 'reglement', type: 'rules', text: 'Lis et accepte le règlement du serveur.', pages: [
        '<bold>Règlement</bold>\n\n1. Respecte les autres joueurs.\n\n2. Pas de triche (x-ray, hacks...).\n\n3. Pas de vol ni de destruction des constructions des autres.',
        '4. Le chat reste poli, pas de spam.\n\n5. Les décisions des admins sont à respecter.\n\nBon jeu !'],
    },
    { id: 'grief', type: 'yes_no', text: 'As-tu déjà été banni d\'un serveur pour grief ou triche ?', accepted: [1] },
  ];

  function start(data, key, demo) {
    S.data = data;
    S.key = key;
    S.demo = demo;
    S.limits = Object.assign({}, DEFAULT_LIMITS, data.limits || {});
    if (!data.limits || !data.limits.textMax) S.limits.textMax = S.limits.input * 5;
    S.form = (data.form || []).map(normalize);
    S.settings = {};
    for (const s of SETTINGS) S.settings[s.key] = data.settings ? data.settings[s.key] : undefined;
    S.original = { form: clone(S.form), settings: clone(S.settings) };
    S.savedState = stateString();
    S.expired = false;

    $('#server-name').innerHTML = mm(data.server);
    document.title = MM.plain(data.server, {}).trim() + ' · Éditeur web XSMP';

    let restored = false;
    let offer = null;
    const draft = demo ? null : readDraft();
    if (draft) {
      const same = JSON.stringify({ form: draft.form, settings: draft.settings }) === stateString();
      if (!same && draft.key === key) {
        applyDraft(draft);
        restored = true;
      } else if (!same) {
        offer = draft;
      } else {
        clearDraft();
      }
    }

    buildEditor();
    if (restored) toast('Brouillon restauré : tes modifications non enregistrées sont revenues.');
    if (offer) draftBanner(offer);
    if (demo) demoBanner();
    tick();
    setInterval(tick, 1000);
    window.addEventListener('beforeunload', (e) => {
      if (!S.demo && stateString() !== S.savedState && changes().length) {
        e.preventDefault();
        e.returnValue = '';
      }
    });
    document.addEventListener('keydown', (e) => {
      if ((e.ctrlKey || e.metaKey) && e.key.toLowerCase() === 's') {
        e.preventDefault();
        save();
      }
    });
  }

  // ───────────────────────────── Pages simples ─────────────────────────────

  function landing() {
    $('#server-name').textContent = 'XSMP';
    const view = $('#view');
    view.innerHTML = '';
    view.appendChild(h('section', { class: 'landing' },
      h('img', { class: 'landing-logo', src: 'logo.png', alt: 'Logo XSMP', width: 168, height: 168 }),
      h('h1', null, 'Éditeur web du formulaire'),
      h('p', { class: 'lead' }, 'Écris les questions de candidature de ton serveur et règle les candidatures depuis ton navigateur, avec un aperçu en direct de ce que voient les candidats.'),
      h('ol', { class: 'steps' },
        h('li', null, h('span', { class: 'step-n' }, '1'), h('div', null, h('strong', null, 'En jeu, tape '), h('code', null, '/xsmp web'),
          h('p', null, 'Ou clique sur « Éditeur web » dans /xsmp → Candidatures. Tu reçois un lien dans le chat.'))),
        h('li', null, h('span', { class: 'step-n' }, '2'), h('div', null, h('strong', null, 'Modifie ici'),
          h('p', null, 'Questions, choix, règlement, messages, réglages… l\'aperçu montre le chat du candidat en direct.'))),
        h('li', null, h('span', { class: 'step-n' }, '3'), h('div', null, h('strong', null, 'Enregistre, puis colle la commande en jeu'),
          h('p', null, 'Le site te donne une commande ', h('code', null, '/xsmp web <code>'),
            ' : le serveur t\'affiche le récap des changements avec [Appliquer] / [Annuler].')))),
      h('div', { class: 'landing-actions' },
        h('a', { class: 'btn primary', href: '#demo' }, icon('sparkle'), 'Voir la démo')),
      h('p', { class: 'fine' }, 'Le lien ne sert qu\'une fois et expire au bout d\'une heure. Les données passent par pastes.dev : uniquement les questions et les réglages, jamais de pseudo ni de réponse de joueur.')));
  }

  function failure(title, text) {
    const view = $('#view');
    view.innerHTML = '';
    view.appendChild(h('section', { class: 'center-state' },
      icon('warn', 'big warn'),
      h('h1', null, title),
      h('p', null, text),
      h('a', { class: 'btn', href: './' }, 'Retour à l\'accueil')));
  }

  // ───────────────────────────── Éditeur ─────────────────────────────

  function buildEditor() {
    const right = $('#topbar-right');
    right.innerHTML = '';
    right.appendChild(h('span', { class: 'pill timer', id: 'timer' }, icon('timer'), h('span', { id: 'timer-text' }, '')));
    right.appendChild(h('button', { class: 'btn primary save', id: 'save', onclick: save, title: 'Enregistrer (Ctrl+S)' },
      icon('save'), h('span', { id: 'save-label' }, 'Enregistrer'), h('span', { class: 'badge', id: 'save-count', hidden: true }, '0')));

    const view = $('#view');
    view.innerHTML = '';
    view.appendChild(h('div', { class: 'editor' },
      h('section', { class: 'pane-left' },
        h('div', { id: 'banners' }),
        h('nav', { class: 'tabs', role: 'tablist' },
          h('button', { class: 'tab', role: 'tab', 'data-tab': 'form', onclick: () => switchTab('form') }, icon('choice'), 'Formulaire', h('span', { class: 'count', id: 'form-count' }, '')),
          h('button', { class: 'tab', role: 'tab', 'data-tab': 'settings', onclick: () => switchTab('settings') }, icon('power'), 'Réglages', h('span', { class: 'dot', id: 'settings-dot', hidden: true }))),
        h('div', { id: 'tab-form', class: 'tab-panel' }),
        h('div', { id: 'tab-settings', class: 'tab-panel', hidden: true })),
      h('aside', { class: 'pane-right' },
        h('div', { class: 'preview-card' },
          h('div', { class: 'preview-head' },
            h('span', { class: 'preview-title' }, icon('sparkle'), 'Aperçu en direct'),
            h('div', { class: 'seg', id: 'preview-tabs' },
              ...[['chat', 'Chat'], ['book', 'Règlement'], ['recap', 'Récap'], ['screens', 'Écrans']].map(([id, label]) =>
                h('button', { 'data-preview': id, onclick: () => { S.preview = id; renderPreview(); } }, label)))),
          h('div', { class: 'preview-body', id: 'preview' }),
          h('p', { class: 'preview-note', id: 'preview-note' })))));

    setupTooltip();
    renderForm();
    renderSettings();
    switchTab(S.tab);
    refresh();
  }

  function switchTab(tab) {
    S.tab = tab;
    document.querySelectorAll('.tab').forEach(b => b.classList.toggle('active', b.dataset.tab === tab));
    $('#tab-form').hidden = tab !== 'form';
    $('#tab-settings').hidden = tab !== 'settings';
    if (tab === 'settings') renderSettings();
  }

  /** Après chaque modification : aperçu, compteur, bouton Enregistrer, brouillon. */
  let refreshQueued = false;
  function refresh() {
    if (refreshQueued) return;
    refreshQueued = true;
    requestAnimationFrame(() => {
      refreshQueued = false;
      renderPreview();
      updateSaveButton();
      $('#form-count').textContent = S.form.length;
      const settingsChanged = SETTINGS.some(s => JSON.stringify(S.original.settings[s.key]) !== JSON.stringify(S.settings[s.key]));
      $('#settings-dot').hidden = !settingsChanged;
      saveDraftSoon();
    });
  }

  function updateSaveButton() {
    const count = changes().length;
    const errors = allErrors().length;
    const btn = $('#save');
    const badge = $('#save-count');
    badge.hidden = count === 0;
    badge.textContent = count;
    btn.classList.toggle('has-errors', errors > 0);
    btn.disabled = S.saving || S.expired;
    btn.title = errors ? errors + ' problème(s) à corriger' : count ? plural(count, 'changement') + ' à enregistrer (Ctrl+S)' : 'Aucun changement';
  }

  // ── Formulaire ──

  function renderForm() {
    const panel = $('#tab-form');
    panel.innerHTML = '';
    const L = S.limits;
    panel.appendChild(h('div', { class: 'toolbar' },
      h('div', { class: 'toolbar-info' },
        h('strong', null, plural(S.form.length, 'question')), h('span', { class: 'muted' }, ' / ' + L.questions + ' max · posées une par une, dans cet ordre')),
      h('div', { class: 'toolbar-actions' },
        h('button', { class: 'btn ghost small', onclick: loadExample, title: 'Remplace toutes les questions par le formulaire d\'exemple' }, icon('sparkle'), 'Exemple'),
        h('button', { class: 'btn ghost small', onclick: revertAll, title: 'Revenir à ce qu\'il y a sur le serveur' }, icon('undo'), 'Tout annuler'))));

    const list = h('div', { class: 'qlist', id: 'qlist' });
    panel.appendChild(list);
    if (S.form.length === 0) {
      list.appendChild(h('div', { class: 'empty' },
        icon('choice', 'big'),
        h('strong', null, 'Aucune question'),
        h('p', null, 'Les candidatures ne peuvent pas être activées tant que le formulaire est vide. Ajoute tes questions ci-dessous, ou pars de l\'exemple.'),
        h('button', { class: 'btn small', onclick: loadExample }, icon('sparkle'), 'Charger l\'exemple')));
    }
    S.form.forEach((q, i) => list.appendChild(card(q, i)));
    setupDrag(list);

    if (S.form.length < L.questions) {
      panel.appendChild(h('div', { class: 'add-bar' },
        h('span', { class: 'add-label' }, icon('plus'), 'Ajouter'),
        ...Object.entries(TYPES).map(([type, t]) =>
          h('button', { class: 'add-type', onclick: () => addQuestion(type), title: t.desc }, icon(t.icon), t.label))));
    } else {
      panel.appendChild(h('p', { class: 'muted center' }, 'Nombre maximum de questions atteint (' + L.questions + ').'));
    }
  }

  function card(q, i) {
    const errorsEl = h('ul', { class: 'errs' });
    const el = h('article', { class: 'card q-card' + (S.selected === i ? ' selected' : ''), 'data-i': i });
    const updateErrors = () => {
      const errs = validateQuestion(q);
      errorsEl.innerHTML = '';
      errs.forEach(e => errorsEl.appendChild(h('li', null, icon('warn'), e)));
      el.classList.toggle('invalid', errs.length > 0);
    };
    el.addEventListener('focusin', () => select(i));
    el.addEventListener('mousedown', () => select(i));

    const textArea = h('textarea', { class: 'q-text', rows: 2, maxlength: S.limits.questionLength, placeholder: 'Écris ta question…', value: q.text });
    const textCount = h('small', { class: 'count' });
    const updateCount = () => {
      textCount.textContent = q.text.trim().length + ' / ' + S.limits.questionLength;
    };
    textArea.addEventListener('input', () => {
      q.text = textArea.value.replace(/\n/g, ' ');
      if (textArea.value !== q.text) textArea.value = q.text;
      updateCount();
      updateErrors();
      refresh();
    });
    updateCount();

    el.appendChild(h('header', { class: 'q-head' },
      h('button', { class: 'grip', title: 'Glisser pour déplacer', 'aria-label': 'Déplacer' }, icon('grip')),
      h('span', { class: 'q-num' }, 'Question ' + (i + 1)),
      h('span', { class: 'q-badge t-' + q.type }, icon(TYPES[q.type].icon), TYPES[q.type].label),
      h('span', { class: 'spacer' }),
      h('button', { class: 'icon-btn', title: 'Monter', disabled: i === 0, onclick: () => move(i, i - 1) }, icon('up')),
      h('button', { class: 'icon-btn', title: 'Descendre', disabled: i === S.form.length - 1, onclick: () => move(i, i + 1) }, icon('down')),
      h('button', { class: 'icon-btn', title: 'Dupliquer', disabled: S.form.length >= S.limits.questions, onclick: () => duplicate(i) }, icon('copy')),
      h('button', { class: 'icon-btn danger', title: 'Supprimer', onclick: () => remove(i) }, icon('trash'))));

    el.appendChild(h('div', { class: 'type-seg', role: 'radiogroup', 'aria-label': 'Type de question' },
      ...Object.entries(TYPES).map(([type, t]) => h('button', {
        class: 'type-opt' + (q.type === type ? ' active t-' + type : ''), role: 'radio', 'aria-checked': q.type === type ? 'true' : 'false', title: t.desc,
        onclick: () => {
          setType(q, type);
          rerender(i);
        },
      }, icon(t.icon), t.label))));

    el.appendChild(h('label', { class: 'field' }, h('span', { class: 'field-label' }, 'Question'), textArea, textCount));
    el.appendChild(body(q, i, updateErrors));
    el.appendChild(errorsEl);
    updateErrors();
    return el;
  }

  function body(q, i, updateErrors) {
    const L = S.limits;
    if (q.type === 'text') {
      const min = h('input', { type: 'number', min: 0, max: L.textMax, value: q['min-length'], class: 'num' });
      const max = h('input', { type: 'number', min: 1, max: L.textMax, value: q['max-length'], class: 'num' });
      const sync = () => {
        q['min-length'] = min.value === '' ? NaN : Math.round(Number(min.value));
        q['max-length'] = max.value === '' ? NaN : Math.round(Number(max.value));
        updateErrors();
        refresh();
      };
      min.addEventListener('input', sync);
      max.addEventListener('input', sync);
      return h('div', { class: 'q-body' },
        h('div', { class: 'inline-fields' },
          h('label', null, 'Réponse de ', min, ' à ', max, ' caractères')),
        h('p', { class: 'hint' }, 'Une fenêtre de saisie Minecraft prend ' + L.input + ' caractères : au-delà, le joueur continue sa réponse en plusieurs fois. 0 au minimum = réponse facultative.'));
    }
    if (q.type === 'yes_no' || q.type === 'choice') {
      const rows = h('div', { class: 'opts' });
      const opts = options(q);
      opts.forEach((opt, k) => {
        const ok = acceptable(q, k);
        const toggle = h('button', {
          class: 'accept-toggle ' + (ok ? 'ok' : 'ko'), title: ok ? 'Réponse acceptée : clic pour en faire un refus automatique' : 'Refus automatique : clic pour accepter cette réponse',
          onclick: () => {
            if (!toggleAccepted(q, k)) {
              toast('Au moins une réponse doit être acceptée.', 'warn');
              return;
            }
            rerender(i);
          },
        }, ok ? icon('check') : icon('x'), ok ? 'Acceptée' : 'Refus auto');
        if (q.type === 'yes_no') {
          rows.appendChild(h('div', { class: 'opt' }, h('span', { class: 'opt-label ' + (k === 0 ? 'yes' : 'no') }, k === 0 ? '✔ Oui' : '✖ Non'), h('span', { class: 'spacer' }), toggle));
        } else {
          const input = h('input', { type: 'text', class: 'choice-input', maxlength: L.choiceLength, placeholder: 'Choix ' + letter(k), value: opt });
          input.addEventListener('input', () => {
            q.choices[k] = input.value;
            updateErrors();
            refresh();
          });
          rows.appendChild(h('div', { class: 'opt' },
            h('span', { class: 'letter' }, letter(k)), input, toggle,
            h('button', { class: 'icon-btn danger', title: 'Retirer ce choix', disabled: q.choices.length <= 2, onclick: () => removeChoice(q, k, i) }, icon('x'))));
        }
      });
      const wrap = h('div', { class: 'q-body' }, rows);
      if (q.type === 'choice' && q.choices.length < L.choices) {
        wrap.appendChild(h('button', { class: 'btn ghost small', onclick: () => addChoice(q, i) }, icon('plus'), 'Ajouter un choix'));
      }
      wrap.appendChild(h('p', { class: 'hint' }, q.accepted.length === 0
        ? 'Toutes les réponses sont acceptées. Passe une réponse en « Refus auto » pour qu\'elle refuse la candidature automatiquement.'
        : 'Une réponse « Refus auto » refuse la candidature automatiquement (délai réglable dans Réglages → Refus).'));
      return wrap;
    }
    // Règlement
    const wrap = h('div', { class: 'q-body' });
    const pages = h('div', { class: 'pages' });
    q.pages.forEach((page, k) => {
      const area = h('textarea', { class: 'page-text mono', rows: 6, maxlength: L.pageLength, placeholder: 'Texte de la page ' + (k + 1) + '…', value: page });
      const count = h('small', { class: 'count' }, page.length + ' / ' + L.pageLength);
      area.addEventListener('input', () => {
        q.pages[k] = area.value;
        count.textContent = area.value.length + ' / ' + L.pageLength;
        S.bookId = q.id;
        S.bookPage = k;
        updateErrors();
        refresh();
      });
      area.addEventListener('focus', () => {
        S.bookId = q.id;
        S.bookPage = k;
        if (S.preview !== 'book') S.preview = 'book';
        refresh();
      });
      pages.appendChild(h('div', { class: 'page' },
        h('div', { class: 'page-head' },
          h('span', { class: 'page-n' }, 'Page ' + (k + 1)),
          formatBar(area),
          h('span', { class: 'spacer' }),
          h('button', { class: 'icon-btn danger', title: 'Retirer cette page', disabled: q.pages.length <= 1, onclick: () => { q.pages.splice(k, 1); S.bookPage = Math.max(0, k - 1); rerender(i); } }, icon('x'))),
        area, count));
    });
    wrap.appendChild(pages);
    if (q.pages.length < L.pages) {
      wrap.appendChild(h('button', { class: 'btn ghost small', onclick: () => { q.pages.push(''); S.bookId = q.id; S.bookPage = q.pages.length - 1; rerender(i, true); } }, icon('plus'), 'Ajouter une page'));
    }
    wrap.appendChild(h('p', { class: 'hint' }, 'Le livre se termine par une page « J\'accepte / Je refuse ». Refuser déconnecte le candidat. Une page de livre contient environ 14 lignes de 19 caractères : regarde l\'aperçu.'));
    return wrap;
  }

  /** Barre de mise en forme MiniMessage (gras, italique, couleurs…) pour un champ texte. */
  function formatBar(area) {
    const wrapSel = (open, close) => {
      const a = area.selectionStart;
      const b = area.selectionEnd;
      const v = area.value;
      const sel = v.slice(a, b);
      area.value = v.slice(0, a) + open + sel + close + v.slice(b);
      area.focus();
      area.setSelectionRange(a + open.length, a + open.length + sel.length);
      area.dispatchEvent(new Event('input'));
    };
    const palette = h('div', { class: 'palette', hidden: true });
    const colors = [['white', '#ffffff'], ['gray', '#aaaaaa'], ['dark_gray', '#555555'], ['black', '#000000'], ['red', '#ff5555'], ['dark_red', '#aa0000'],
      ['gold', '#ffaa00'], ['yellow', '#ffff55'], ['green', '#55ff55'], ['dark_green', '#00aa00'], ['aqua', '#55ffff'], ['dark_aqua', '#00aaaa'],
      ['blue', '#5555ff'], ['dark_blue', '#0000aa'], ['light_purple', '#ff55ff'], ['dark_purple', '#aa00aa'],
      [PINK, PINK], [BLUE, BLUE], [GREEN, GREEN], ['#ffb347', '#ffb347']];
    colors.forEach(([name, color]) => palette.appendChild(h('button', {
      class: 'swatch', style: 'background:' + color, title: name,
      onmousedown: (e) => e.preventDefault(),
      onclick: () => { palette.hidden = true; wrapSel('<' + name + '>', '</' + name + '>'); },
    })));
    const btn = (label, title, open, close, cls) => h('button', { class: 'fmt ' + (cls || ''), title, onmousedown: (e) => e.preventDefault(), onclick: () => wrapSel(open, close) }, label);
    return h('div', { class: 'fmt-bar' },
      btn('B', 'Gras', '<bold>', '</bold>', 'b'),
      btn('I', 'Italique', '<italic>', '</italic>', 'i'),
      btn('U', 'Souligné', '<underlined>', '</underlined>', 'u'),
      btn('S', 'Barré', '<strikethrough>', '</strikethrough>', 's'),
      h('span', { class: 'palette-wrap' },
        h('button', { class: 'fmt', title: 'Couleur', onmousedown: (e) => e.preventDefault(), onclick: () => { palette.hidden = !palette.hidden; } }, icon('palette')),
        palette));
  }

  function select(i) {
    if (S.selected === i) return;
    S.selected = i;
    document.querySelectorAll('.q-card').forEach(c => c.classList.toggle('selected', Number(c.dataset.i) === i));
    const q = S.form[i];
    if (q && q.type === 'rules' && S.bookId !== q.id) {
      S.bookId = q.id;
      S.bookPage = 0;
    }
    if (q && q.type !== 'rules' && S.preview === 'book') S.preview = 'chat';
    refresh();
  }

  /** Reconstruit la liste (changement de structure) en gardant la question sélectionnée visible. */
  function rerender(i, focusLast) {
    const scroll = window.scrollY;
    renderForm();
    window.scrollTo(0, scroll);
    if (i !== undefined) {
      S.selected = i;
      document.querySelectorAll('.q-card').forEach(c => c.classList.toggle('selected', Number(c.dataset.i) === i));
      if (focusLast) {
        const areas = document.querySelectorAll('.q-card[data-i="' + i + '"] .page-text');
        if (areas.length) areas[areas.length - 1].focus();
      }
    }
    refresh();
  }

  function addQuestion(type) {
    if (S.form.length >= S.limits.questions) return;
    const q = normalize({ id: newId(), type: 'text', text: '' });
    setType(q, type);
    S.form.push(q);
    S.selected = S.form.length - 1;
    if (type === 'rules') {
      S.bookId = q.id;
      S.bookPage = 0;
    }
    renderForm();
    const el = document.querySelector('.q-card[data-i="' + S.selected + '"]');
    if (el) {
      el.scrollIntoView({ behavior: 'smooth', block: 'center' });
      $('.q-text', el).focus({ preventScroll: true });
    }
    refresh();
  }

  function move(from, to) {
    if (to < 0 || to >= S.form.length || from === to) return;
    const [q] = S.form.splice(from, 1);
    S.form.splice(to, 0, q);
    rerender(to);
  }

  function duplicate(i) {
    if (S.form.length >= S.limits.questions) return;
    const copy = clone(S.form[i]);
    copy.id = newId();
    S.form.splice(i + 1, 0, copy);
    rerender(i + 1);
  }

  function remove(i) {
    const [q] = S.form.splice(i, 1);
    S.selected = -1;
    rerender();
    toast('Question supprimée : « ' + shorten(q.text || 'sans texte', 40) + ' »', null, 'Annuler', () => {
      S.form.splice(Math.min(i, S.form.length), 0, q);
      rerender(i);
    });
  }

  function addChoice(q, i) {
    if (q.choices.length >= S.limits.choices) return;
    q.choices.push('');
    if (q.accepted.length) q.accepted.push(q.choices.length - 1);
    rerender(i);
    const inputs = document.querySelectorAll('.q-card[data-i="' + i + '"] .choice-input');
    if (inputs.length) inputs[inputs.length - 1].focus();
  }

  function removeChoice(q, k, i) {
    if (q.choices.length <= 2) return;
    q.choices.splice(k, 1);
    q.accepted = q.accepted.filter(a => a !== k).map(a => (a > k ? a - 1 : a));
    if (q.accepted.length === q.choices.length) q.accepted = [];
    rerender(i);
  }

  function loadExample() {
    const example = (S.data.example && S.data.example.length ? S.data.example : EXAMPLE).map(normalize);
    const go = () => {
      const before = S.form;
      S.form = example;
      S.selected = -1;
      rerender();
      if (before.length) {
        toast('Formulaire d\'exemple chargé.', null, 'Annuler', () => { S.form = before; rerender(); });
      } else {
        toast('Formulaire d\'exemple chargé : adapte-le à ton serveur.');
      }
    };
    if (S.form.length === 0) return go();
    confirmModal('Charger l\'exemple ?', 'Tes ' + plural(S.form.length, 'question') + ' seront remplacées par le formulaire d\'exemple (5 questions). Rien n\'est envoyé au serveur avant « Enregistrer ».', 'Remplacer', go);
  }

  function revertAll() {
    if (!changes().length) {
      toast('Rien à annuler : tout est comme sur le serveur.');
      return;
    }
    confirmModal('Tout annuler ?', 'Toutes tes modifications (formulaire et réglages) seront perdues : on revient à ce qu\'il y a sur le serveur.', 'Tout annuler', () => {
      S.form = clone(S.original.form);
      S.settings = clone(S.original.settings);
      S.selected = -1;
      renderForm();
      renderSettings();
      refresh();
      toast('Modifications annulées.');
    });
  }

  // Glisser-déposer des questions (par la poignée)
  function setupDrag(list) {
    let dragging = null;
    let target = -1;
    const marker = h('div', { class: 'drop-marker' });
    list.querySelectorAll('.q-card').forEach(cardEl => {
      const grip = $('.grip', cardEl);
      grip.addEventListener('mousedown', () => { cardEl.draggable = true; });
      grip.addEventListener('mouseup', () => { cardEl.draggable = false; });
      cardEl.addEventListener('dragstart', (e) => {
        dragging = Number(cardEl.dataset.i);
        e.dataTransfer.effectAllowed = 'move';
        e.dataTransfer.setData('text/plain', String(dragging));
        requestAnimationFrame(() => cardEl.classList.add('dragging'));
      });
      cardEl.addEventListener('dragend', () => {
        cardEl.draggable = false;
        cardEl.classList.remove('dragging');
        marker.remove();
        dragging = null;
      });
    });
    list.addEventListener('dragover', (e) => {
      if (dragging === null) return;
      e.preventDefault();
      const cards = [...list.querySelectorAll('.q-card')];
      target = cards.length;
      for (let k = 0; k < cards.length; k++) {
        const r = cards[k].getBoundingClientRect();
        if (e.clientY < r.top + r.height / 2) { target = k; break; }
      }
      if (target < cards.length) list.insertBefore(marker, cards[target]);
      else list.appendChild(marker);
    });
    list.addEventListener('drop', (e) => {
      if (dragging === null) return;
      e.preventDefault();
      const from = dragging;
      let to = target > from ? target - 1 : target;
      marker.remove();
      dragging = null;
      move(from, Math.max(0, Math.min(S.form.length - 1, to)));
    });
  }

  // ── Réglages ──

  function renderSettings() {
    const panel = $('#tab-settings');
    if (!panel) return;
    panel.innerHTML = '';
    for (const g of GROUPS) {
      const group = h('section', { class: 'card settings-group' },
        h('h2', null, icon(g.icon), g.title));
      for (const s of SETTINGS.filter(x => x.group === g.id)) group.appendChild(settingRow(s));
      panel.appendChild(group);
    }
  }

  function settingRow(s) {
    const changed = () => JSON.stringify(S.original.settings[s.key]) !== JSON.stringify(S.settings[s.key]);
    const row = h('div', { class: 'setting' + (s.rich ? ' rich' : '') });
    const err = h('p', { class: 'setting-err' });
    const mark = () => {
      row.classList.toggle('changed', changed());
      const e = validateSetting(s, S.settings[s.key]);
      err.textContent = e || '';
      row.classList.toggle('invalid', !!e);
    };
    const info = h('div', { class: 'setting-info' },
      h('label', { class: 'setting-label' }, s.label, h('span', { class: 'changed-dot', title: 'Modifié' })),
      s.help ? h('p', { class: 'setting-help' }, s.help) : null);
    let control;
    if (s.kind === 'bool') {
      const blocked = s.key === 'enabled' && S.form.length === 0 && !S.settings.enabled;
      control = h('button', {
        class: 'switch' + (S.settings[s.key] ? ' on' : ''), role: 'switch', 'aria-checked': S.settings[s.key] ? 'true' : 'false', disabled: blocked,
        onclick: () => {
          S.settings[s.key] = !S.settings[s.key];
          renderSettings();
          refresh();
        },
      }, h('span', { class: 'knob' }));
      if (s.key === 'enabled') {
        if (blocked) info.appendChild(h('p', { class: 'setting-warn' }, icon('warn'), 'Ajoute au moins une question dans l\'onglet Formulaire pour pouvoir activer.'));
        else if (S.settings.enabled && !S.original.settings.enabled) info.appendChild(h('p', { class: 'setting-warn' }, icon('warn'), 'À l\'application, les joueurs connectés sans candidature acceptée passeront en salle d\'attente.'));
      }
    } else if (s.kind === 'int') {
      const input = h('input', { type: 'number', class: 'num', min: s.min, max: s.max, value: S.settings[s.key] });
      input.addEventListener('input', () => {
        S.settings[s.key] = input.value === '' ? NaN : Math.round(Number(input.value));
        mark();
        refresh();
      });
      control = h('div', { class: 'num-wrap' }, input, h('span', { class: 'unit' }, s.unit));
    } else if (s.rich) {
      const area = h('textarea', { class: 'mono', rows: 3, maxlength: s.max, value: S.settings[s.key] || '' });
      const prev = h('div', { class: 'mini-preview mc' });
      const count = h('small', { class: 'count' });
      const update = () => {
        let v = area.value;
        if (s.key === 'messages.submitted-kick') v = v.replace(/<number>/g, SAMPLE_NUMBER);
        prev.innerHTML = mm(v);
        count.textContent = area.value.length + ' / ' + s.max;
      };
      area.addEventListener('input', () => {
        S.settings[s.key] = area.value;
        update();
        mark();
        refresh();
      });
      area.addEventListener('focus', () => {
        if (s.key !== 'messages.welcome' && S.preview !== 'screens') {
          S.preview = 'screens';
          refresh();
        } else if (s.key === 'messages.welcome' && S.preview !== 'chat') {
          S.preview = 'chat';
          refresh();
        }
      });
      update();
      control = h('div', { class: 'rich-wrap' }, h('div', { class: 'rich-tools' }, formatBar(area), h('span', { class: 'spacer' }), count), area, prev);
    } else {
      const input = h('input', { type: 'text', class: 'short-text', maxlength: s.max, value: S.settings[s.key] || '' });
      input.addEventListener('input', () => {
        S.settings[s.key] = input.value;
        mark();
        refresh();
      });
      control = input;
    }
    row.appendChild(info);
    row.appendChild(h('div', { class: 'setting-control' }, control));
    row.appendChild(err);
    mark();
    return row;
  }

  // ───────────────────────────── Aperçu ─────────────────────────────

  function button(label, command, hover) {
    return '<click:run_command:\'' + command + '\'><hover:show_text:\'' + hover.replace(/'/g, '’') + '\'>' + label + '</hover></click>';
  }

  function questionLines(q, i, n) {
    const lines = [];
    lines.push(' <dark_gray>▍</dark_gray> <' + PINK + '><bold>Question ' + (i + 1) + '/' + n + '</bold></' + PINK + '> <dark_gray>· ' + TYPES[q.type].label);
    lines.push('   <white>' + MM.escape(q.text.trim() || '…'));
    let b = '   ';
    if (q.type === 'text') {
      b += button('<' + GREEN + '><bold>[✎ Réponse]</bold></' + GREEN + '>', COMMAND + ' repondre ' + q.id, '<gray>Ouvre une fenêtre pour écrire ta réponse');
      const min = Number.isFinite(q['min-length']) ? q['min-length'] : 1;
      const max = Number.isFinite(q['max-length']) ? q['max-length'] : S.limits.input;
      b += ' <dark_gray>(' + (min > 1 ? min + ' à ' : 'jusqu\'à ') + max + ' caractères)';
    } else if (q.type === 'yes_no') {
      b += button('<green><bold>[✔ Oui]</bold></green>', COMMAND + ' choix ' + q.id + ' 0', '<gray>Répondre <green>Oui');
      b += '   ';
      b += button('<red><bold>[✖ Non]</bold></red>', COMMAND + ' choix ' + q.id + ' 1', '<gray>Répondre <red>Non');
    } else if (q.type === 'choice') {
      q.choices.forEach((opt, k) => {
        if (k > 0) b += '  ';
        const o = MM.escape(opt.trim() || '…');
        b += button('<' + BLUE + '>[' + letter(k) + ' · ' + o + ']</' + BLUE + '>', COMMAND + ' choix ' + q.id + ' ' + k, '<gray>Répondre : <white>' + o);
      });
    } else {
      b += button('<gold><bold>[☰ Lire le règlement]</bold></gold>', COMMAND + ' reglement ' + q.id, '<gray>Ouvre le livre du règlement.<newline><gray>J\'accepte / Je refuse à la dernière page.');
    }
    lines.push(b);
    return lines;
  }

  function chatLines(lines) {
    return lines.map(l => '<div class="mc-line">' + (l === '' ? '&nbsp;' : mm(l)) + '</div>').join('');
  }

  function previewChat() {
    const n = S.form.length;
    const welcome = [LINE,
      '  <gradient:#ffb347:#ff5e62><bold>✦ Bienvenue ' + SAMPLE_NAME + ' !</bold></gradient> <dark_gray>·</dark_gray> <server>',
      '  <gray>' + (S.settings['messages.welcome'] || ''),
      '  <gray>' + (n === 0 ? 'Aucune question pour l\'instant.' : n + ' question' + (n > 1 ? 's' : '') + ' · tes réponses ne sont vues que par les admins.'),
      LINE];
    let html = '<div class="mc-chat mc">' + chatLines(welcome);
    S.form.forEach((q, i) => {
      html += '<div class="q-block' + (S.selected === i ? ' selected' : '') + '" data-qi="' + i + '">' + chatLines([''].concat(questionLines(q, i, n))) + '</div>';
    });
    if (n === 0) html += chatLines(['', '  <red>Aucune question : ajoute-en au moins une.']);
    html += '</div>';
    return html;
  }

  function sampleAnswer(q, refuse) {
    if (q.type === 'text') return q.id === 'age' ? '16' : 'Ma réponse…';
    if (q.type === 'rules') return 'Accepté';
    const opts = options(q);
    let idx = opts.findIndex((_, k) => refuse ? !acceptable(q, k) : acceptable(q, k));
    if (idx < 0) idx = 0;
    return (opts[idx] || '').trim() || '…';
  }

  function previewRecap() {
    const lines = ['', LINE, '  <' + PINK + '><bold>☰ Récapitulatif de ta candidature</bold></' + PINK + '>'];
    let refused = false;
    const refuseIndex = S.simulateRefusal ? S.form.findIndex(q => (q.type === 'yes_no' || q.type === 'choice') && q.accepted.length > 0) : -1;
    S.form.forEach((q, i) => {
      const bad = i === refuseIndex;
      refused = refused || bad;
      const a = sampleAnswer(q, bad);
      lines.push('  <dark_gray>' + (i + 1) + '.</dark_gray> <gray>' + MM.escape(q.text.trim() || '…'));
      lines.push('     <dark_gray>»</dark_gray> ' + (bad ? '<red>' : '<white>') + MM.escape(a) + '  '
        + button('<' + BLUE + '>[Modifier]</' + BLUE + '>', COMMAND + ' modifier ' + q.id, '<gray>Changer cette réponse'));
    });
    if (refused) lines.push('  <red>⚠ Une de tes réponses (en rouge) entraîne un refus automatique.');
    lines.push('');
    lines.push('  ' + button('<' + GREEN + '><bold>[✔ Envoyer ma candidature]</bold></' + GREEN + '>', COMMAND + ' envoyer',
      '<gray>Les admins seront prévenus.<newline><gray>Tu seras déconnecté en attendant leur réponse.')
      + '   ' + button('<red>[↺ Tout recommencer]</red>', COMMAND + ' recommencer', '<gray>Efface toutes tes réponses'));
    lines.push(LINE);
    const canRefuse = S.form.some(q => (q.type === 'yes_no' || q.type === 'choice') && q.accepted.length > 0);
    return (canRefuse ? '<label class="sim"><input type="checkbox" id="sim-refusal"' + (S.simulateRefusal ? ' checked' : '') + '> Simuler une réponse éliminatoire</label>' : '')
      + '<div class="mc-chat mc">' + chatLines(lines) + '</div>';
  }

  function previewBook() {
    const rules = S.form.filter(q => q.type === 'rules');
    if (rules.length === 0) {
      return '<div class="preview-empty">Aucune question « Règlement ».<br><span>Ajoute-en une pour faire lire un livre au candidat.</span></div>';
    }
    let q = rules.find(r => r.id === S.bookId) || rules[0];
    S.bookId = q.id;
    const pages = q.pages.map(p => p.replace(/\\n/g, '\n'));
    pages.push('<bold>Fin du règlement</bold>\n\n<dark_gray>As-tu bien tout lu ?</dark_gray>\n\n\n'
      + '<click:run_command:\'' + COMMAND + ' reglement ' + q.id + ' accepter\'><dark_green><bold>  [✔ J\'accepte]</bold></dark_green></click>\n\n'
      + '<click:run_command:\'' + COMMAND + ' reglement ' + q.id + ' refuser\'><dark_red><bold>  [✖ Je refuse]</bold></dark_red></click>');
    S.bookPage = Math.max(0, Math.min(pages.length - 1, S.bookPage));
    const picker = rules.length > 1
      ? '<select id="book-pick" class="book-pick">' + rules.map((r) => '<option value="' + r.id + '"' + (r.id === q.id ? ' selected' : '') + '>Question ' + (S.form.indexOf(r) + 1) + ' · ' + escapeHtml(shorten(r.text || 'Règlement', 30)) + '</option>').join('') + '</select>'
      : '';
    return picker + '<div class="book-wrap">'
      + '<button class="book-nav prev" id="book-prev"' + (S.bookPage === 0 ? ' disabled' : '') + ' aria-label="Page précédente">◀</button>'
      + '<div class="book"><div class="book-count">Page ' + (S.bookPage + 1) + ' sur ' + pages.length + '</div>'
      + '<div class="book-text mc-book" id="book-text">' + MM.toHtml(pages[S.bookPage], { placeholders: placeholders(), base: '#000000' }) + '</div></div>'
      + '<button class="book-nav next" id="book-next"' + (S.bookPage === pages.length - 1 ? ' disabled' : '') + ' aria-label="Page suivante">▶</button>'
      + '</div><p class="book-warn" id="book-warn" hidden>⚠ Le texte dépasse de la page : il sera coupé dans le jeu. Ajoute une page.</p>';
  }

  function previewScreens() {
    const s = S.settings;
    const title = s['waiting-room.title']
      ? '<div class="mc-title-big">' + mm('<gradient:#ffb347:#ff5e62><bold>REGARDE LE CHAT</bold></gradient>') + '</div>'
        + '<div class="mc-title-sub">' + mm('<gray>Candidature pour rejoindre <server>') + '</div>'
      : '<div class="off">Title désactivé (Réglages → Salle d\'attente)</div>';
    const kick = (msg) => '<div class="mc-kick mc"><div class="kick-head">Déconnecté</div><div class="kick-msg">'
      + mm('<server>\n\n' + msg) + '</div><div class="mc-btn">Retour à la liste des serveurs</div></div>';
    return '<div class="screen-label">À l\'arrivée du candidat</div>'
      + '<div class="mc-screen mc void">' + title + '</div>'
      + '<div class="screen-label">Après l\'envoi de la candidature</div>'
      + kick(String(s['messages.submitted-kick'] || '').replace(/<number>/g, SAMPLE_NUMBER))
      + '<div class="screen-label">S\'il refuse le règlement</div>'
      + kick(String(s['messages.rules-kick'] || ''))
      + '<div class="screen-label">Quand un admin l\'accepte</div>'
      + '<div class="mc-screen mc">' + (s['accepted.title']
        ? '<div class="mc-title-big">' + mm('<gradient:#ffb347:#ff5e62><bold>BIENVENUE</bold></gradient>') + '</div><div class="mc-title-sub">' + mm('<gray>Ta candidature est acceptée !') + '</div>'
        : '<div class="off">Title désactivé (Réglages → Accueil)</div>') + '</div>'
      + (s['accepted.announce'] ? '<div class="mc-chat mc compact">' + chatLines(['<prefix><gradient:#ffb347:#ff5e62>✦</gradient> <white><bold>' + SAMPLE_NAME + '</bold></white> <gray>rejoint l\'aventure. Bienvenue !']) + '</div>' : '');
  }

  function escapeHtml(s) {
    return String(s).replace(/&/g, '&amp;').replace(/</g, '&lt;').replace(/>/g, '&gt;').replace(/"/g, '&quot;');
  }

  const NOTES = {
    chat: 'Le candidat voit une question à la fois ; ici elles sont toutes affichées. Survole les boutons pour voir leur info-bulle.',
    book: 'Aperçu approximatif : la police de Minecraft est un peu différente.',
    recap: 'Ce que le candidat voit avant d\'envoyer, avec des réponses d\'exemple.',
    screens: 'Écrans plein écran et messages de déconnexion.',
  };

  function renderPreview() {
    const box = $('#preview');
    if (!box) return;
    document.querySelectorAll('#preview-tabs button').forEach(b => b.classList.toggle('active', b.dataset.preview === S.preview));
    const scroll = box.scrollTop;
    let html = '';
    if (S.preview === 'chat') html = previewChat();
    else if (S.preview === 'book') html = previewBook();
    else if (S.preview === 'recap') html = previewRecap();
    else html = previewScreens();
    box.innerHTML = html;
    box.dataset.view = S.preview;
    $('#preview-note').textContent = NOTES[S.preview];
    box.scrollTop = scroll;

    if (S.preview === 'chat' && S.selected >= 0) {
      const block = box.querySelector('.q-block[data-qi="' + S.selected + '"]');
      if (block && (block.offsetTop < box.scrollTop || block.offsetTop + block.offsetHeight > box.scrollTop + box.clientHeight)) {
        box.scrollTop = block.offsetTop - 40;
      }
    }
    if (S.preview === 'book') {
      const prev = $('#book-prev');
      const next = $('#book-next');
      if (prev) prev.onclick = () => { S.bookPage--; renderPreview(); };
      if (next) next.onclick = () => { S.bookPage++; renderPreview(); };
      const pick = $('#book-pick');
      if (pick) pick.onchange = () => { S.bookId = pick.value; S.bookPage = 0; renderPreview(); };
      const text = $('#book-text');
      const warn = $('#book-warn');
      if (text && warn) warn.hidden = text.scrollHeight <= text.clientHeight + 2;
    }
    if (S.preview === 'recap') {
      const sim = $('#sim-refusal');
      if (sim) sim.onchange = () => { S.simulateRefusal = sim.checked; renderPreview(); };
    }
    box.querySelectorAll('.mc-click').forEach(el => {
      const click = el.getAttribute('data-click') || '';
      const m = click.match(/^run_command:\/candidature reglement (\S+)$/);
      if (m) {
        el.addEventListener('click', () => { S.bookId = m[1]; S.bookPage = 0; S.preview = 'book'; renderPreview(); });
      }
    });
  }

  function setupTooltip() {
    const tip = $('#tooltip');
    document.addEventListener('mouseover', (e) => {
      const el = e.target.closest && e.target.closest('[data-hover]');
      if (!el) { tip.hidden = true; return; }
      tip.innerHTML = el.getAttribute('data-hover');
      tip.hidden = false;
    });
    document.addEventListener('mousemove', (e) => {
      if (tip.hidden) return;
      const w = tip.offsetWidth;
      const x = e.clientX + 14 + w > window.innerWidth ? e.clientX - w - 10 : e.clientX + 14;
      tip.style.left = x + 'px';
      tip.style.top = (e.clientY - 26) + 'px';
    });
  }

  // ───────────────────────────── Temps restant ─────────────────────────────

  function tick() {
    const el = $('#timer');
    const text = $('#timer-text');
    if (!el || !S.data) return;
    if (S.demo) {
      text.textContent = 'Démo';
      el.className = 'pill timer demo';
      return;
    }
    const left = S.data.expires - Date.now();
    if (left <= 0) {
      if (!S.expired) {
        S.expired = true;
        expiredBanner();
        updateSaveButton();
      }
      text.textContent = 'Lien expiré';
      el.className = 'pill timer expired';
      return;
    }
    const min = Math.floor(left / 60000);
    const sec = Math.floor((left % 60000) / 1000);
    text.textContent = min >= 1 ? 'Encore ' + min + ' min' : 'Encore ' + sec + ' s';
    el.className = 'pill timer' + (left < 5 * 60000 ? ' soon' : '');
    el.title = 'Le lien expire à ' + new Date(S.data.expires).toLocaleTimeString('fr-FR', { hour: '2-digit', minute: '2-digit' });
  }

  // ───────────────────────────── Bandeaux ─────────────────────────────

  function banner(kind, iconName, content, actions) {
    const el = h('div', { class: 'banner ' + kind }, icon(iconName), h('div', { class: 'banner-text' }, content), h('div', { class: 'banner-actions' }, ...(actions || [])));
    $('#banners').appendChild(el);
    return el;
  }

  function draftBanner(d) {
    const when = new Date(d.at).toLocaleString('fr-FR', { weekday: 'long', hour: '2-digit', minute: '2-digit' });
    const el = banner('info', 'undo', h('span', null, h('strong', null, 'Brouillon non appliqué'), ' du ' + when + (d.server ? ' (' + d.server + ')' : '') + '. Le reprendre ici ?'), [
      h('button', { class: 'btn small', onclick: () => { applyDraft(d); renderForm(); renderSettings(); refresh(); el.remove(); toast('Brouillon repris. Pense à enregistrer.'); } }, 'Reprendre'),
      h('button', { class: 'btn ghost small', onclick: () => { clearDraft(); el.remove(); } }, 'Ignorer'),
    ]);
  }

  function demoBanner() {
    banner('demo', 'sparkle', h('span', null, h('strong', null, 'Démo'), ' : rien n\'est envoyé. Pour modifier ton serveur, tape ', h('code', null, '/xsmp web'), ' en jeu.'), []);
  }

  function expiredBanner() {
    banner('error', 'timer', h('span', null, h('strong', null, 'Ce lien a expiré.'), ' Tes modifications restent dans ce navigateur : tape ', h('code', null, '/xsmp web'),
      ' en jeu, ouvre le nouveau lien et clique sur « Reprendre ».'), []);
  }

  // ───────────────────────────── Enregistrement ─────────────────────────────

  async function save() {
    if (S.saving) return;
    if (S.expired) {
      toast('Le lien a expiré : tape /xsmp web en jeu pour un nouveau lien.', 'warn');
      return;
    }
    const errors = allErrors();
    if (errors.length) {
      const list = h('ul', { class: 'err-list' }, ...errors.slice(0, 12).map(e => h('li', null, h('strong', null, e.where + ' : '), e.msg)));
      modal('À corriger avant d\'enregistrer', list, h('div', { class: 'modal-actions' },
        h('button', { class: 'btn primary', onclick: () => { closeModal(); goTo(errors[0]); } }, 'Voir le premier problème')));
      return;
    }
    if (S.demo) {
      modal('Démo', h('p', null, 'En vrai, « Enregistrer » te donne une commande à taper en jeu, par exemple :'),
        commandBox('/xsmp web aB3dE5gH'), h('p', { class: 'muted' }, 'Le serveur t\'affiche alors le récap des changements avec [Appliquer] / [Annuler].'));
      return;
    }
    const list = changes();
    if (!list.length) {
      toast('Aucun changement à enregistrer.');
      return;
    }
    S.saving = true;
    $('#save-label').textContent = 'Envoi…';
    updateSaveButton();
    try {
      const res = await fetch(API + 'post', {
        method: 'POST',
        headers: { 'Content-Type': 'text/json' },
        body: JSON.stringify(payload()),
      });
      if (!res.ok) throw new Error('HTTP ' + res.status);
      const data = await res.json();
      if (!data || !/^[A-Za-z0-9]{3,40}$/.test(data.key || '')) throw new Error('réponse inattendue');
      S.savedState = stateString();
      S.lastCommand = '/xsmp web ' + data.key;
      savedModal(S.lastCommand, list);
    } catch (e) {
      modal('Enregistrement impossible', h('p', null, 'Le service de partage (pastes.dev) ne répond pas. Tes modifications sont gardées : réessaie dans un instant.'), h('p', { class: 'muted' }, String(e.message || e)));
    } finally {
      S.saving = false;
      $('#save-label').textContent = 'Enregistrer';
      updateSaveButton();
    }
  }

  function goTo(err) {
    if (err.index !== undefined) {
      switchTab('form');
      const el = document.querySelector('.q-card[data-i="' + err.index + '"]');
      if (el) {
        el.scrollIntoView({ behavior: 'smooth', block: 'center' });
        el.classList.add('flash');
        setTimeout(() => el.classList.remove('flash'), 1200);
        select(err.index);
      }
    } else if (err.setting) {
      switchTab('settings');
    }
  }

  function commandBox(command) {
    const btn = h('button', { class: 'btn primary small' }, icon('copy'), 'Copier');
    btn.addEventListener('click', async () => {
      try {
        await navigator.clipboard.writeText(command);
      } catch (e) {
        const tmp = h('textarea', { value: command });
        document.body.appendChild(tmp);
        tmp.select();
        document.execCommand('copy');
        tmp.remove();
      }
      btn.innerHTML = '';
      btn.appendChild(icon('check'));
      btn.appendChild(document.createTextNode('Copié'));
      setTimeout(() => { btn.innerHTML = ''; btn.appendChild(icon('copy')); btn.appendChild(document.createTextNode('Copier')); }, 1800);
    });
    return h('div', { class: 'command-box' }, h('code', null, command), btn);
  }

  const KIND_ICON = { add: ['plus', 'k-add'], edit: ['text', 'k-edit'], del: ['x', 'k-del'], move: ['grip', 'k-move'], setting: ['power', 'k-set'] };

  function savedModal(command, list) {
    modal('Modifications enregistrées',
      h('p', null, 'Tape cette commande en jeu (ou dans la console, sans le /) :'),
      commandBox(command),
      h('p', { class: 'muted' }, 'Le serveur t\'affichera ce récap avec [Appliquer] / [Annuler]. Rien ne change avant ton clic sur Appliquer.'),
      h('ul', { class: 'change-list' }, ...list.slice(0, 20).map(c => h('li', { class: KIND_ICON[c.kind][1] }, icon(KIND_ICON[c.kind][0]), h('span', null, c.text, c.detail ? h('em', null, ' · ' + c.detail) : null)))),
      list.length > 20 ? h('p', { class: 'muted' }, '… et ' + (list.length - 20) + ' autre(s)') : null,
      h('p', { class: 'fine' }, 'Le lien ne sert qu\'une fois : après Appliquer, retape /xsmp web pour modifier encore. Si tu continues à modifier ici, réenregistre pour avoir une nouvelle commande.'));
  }

  // ───────────────────────────── Fenêtres, notifications ─────────────────────────────

  function modal(title, ...content) {
    closeModal();
    const root = $('#modal-root');
    const box = h('div', { class: 'modal', role: 'dialog', 'aria-modal': 'true', 'aria-label': title },
      h('header', null, h('h2', null, title), h('button', { class: 'icon-btn', 'aria-label': 'Fermer', onclick: closeModal }, icon('x'))),
      h('div', { class: 'modal-body' }, ...content));
    const backdrop = h('div', { class: 'backdrop', onclick: (e) => { if (e.target === backdrop) closeModal(); } }, box);
    root.appendChild(backdrop);
    const onKey = (e) => { if (e.key === 'Escape') closeModal(); };
    document.addEventListener('keydown', onKey);
    backdrop._onKey = onKey;
    const focusable = box.querySelector('.modal-body button, .modal-body a');
    (focusable || box.querySelector('button')).focus();
  }

  function closeModal() {
    const root = $('#modal-root');
    const b = root.firstChild;
    if (b && b._onKey) document.removeEventListener('keydown', b._onKey);
    root.innerHTML = '';
  }

  function confirmModal(title, text, ok, action) {
    modal(title, h('p', null, text), h('div', { class: 'modal-actions' },
      h('button', { class: 'btn ghost', onclick: closeModal }, 'Annuler'),
      h('button', { class: 'btn danger', onclick: () => { closeModal(); action(); } }, ok)));
  }

  function toast(text, kind, actionLabel, action) {
    const el = h('div', { class: 'toast' + (kind ? ' ' + kind : '') }, h('span', null, text));
    if (actionLabel) {
      el.appendChild(h('button', { class: 'toast-action', onclick: () => { action(); el.remove(); } }, actionLabel));
    }
    $('#toasts').appendChild(el);
    setTimeout(() => el.classList.add('out'), actionLabel ? 6500 : 3500);
    setTimeout(() => el.remove(), actionLabel ? 7000 : 4000);
  }

  window.addEventListener('hashchange', () => location.reload());
  boot();
})();
