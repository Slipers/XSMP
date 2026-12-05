/*
 * Mini-rendu MiniMessage -> HTML pour l'aperçu de l'éditeur XSMP.
 * Couvre ce que le plugin utilise : couleurs, #hex, dégradés, gras/italique/souligné/barré,
 * <newline>, <hover>, <click>, <reset>, et les placeholders <server>, <prefix>, <number>.
 * Les balises inconnues restent affichées telles quelles (comme MiniMessage).
 */
(function () {
  'use strict';

  const NAMED = {
    black: '#000000', dark_blue: '#0000aa', dark_green: '#00aa00', dark_aqua: '#00aaaa',
    dark_red: '#aa0000', dark_purple: '#aa00aa', gold: '#ffaa00', gray: '#aaaaaa',
    dark_gray: '#555555', blue: '#5555ff', green: '#55ff55', aqua: '#55ffff',
    red: '#ff5555', light_purple: '#ff55ff', yellow: '#ffff55', white: '#ffffff',
  };
  const ALIASES = {
    grey: 'gray', dark_grey: 'dark_gray', b: 'bold', i: 'italic', em: 'italic', u: 'underlined',
    st: 'strikethrough', obf: 'obfuscated', br: 'newline', colour: 'color', c: 'color',
  };
  const DECORATIONS = ['bold', 'italic', 'underlined', 'strikethrough', 'obfuscated'];
  const PASS = ['font', 'insertion', 'shadow', 'key', 'lang', 'tr', 'translate', 'selector', 'nbt', 'score'];

  function canon(name) {
    const n = name.toLowerCase();
    return ALIASES[n] || n;
  }

  function colorOf(value) {
    if (!value) return null;
    const v = value.toLowerCase();
    if (/^#[0-9a-f]{6}$/.test(v)) return v;
    if (NAMED[canon(v)]) return NAMED[canon(v)];
    return null;
  }

  function known(name, placeholders) {
    if (colorOf(name)) return true;
    if (DECORATIONS.includes(name) || PASS.includes(name)) return true;
    if (['color', 'gradient', 'rainbow', 'transition', 'hover', 'click', 'newline', 'reset'].includes(name)) return true;
    return Object.prototype.hasOwnProperty.call(placeholders, name);
  }

  /** Lit une balise à partir de input[i] === '<'. Renvoie null si ce n'est pas une balise. */
  function readTag(input, i) {
    let j = i + 1;
    let close = false;
    let negate = false;
    if (input[j] === '/') { close = true; j++; }
    else if (input[j] === '!') { negate = true; j++; }
    const parts = [];
    let cur = '';
    let quote = null;
    for (; j < input.length; j++) {
      const c = input[j];
      if (quote) {
        if (c === '\\' && (input[j + 1] === quote || input[j + 1] === '\\')) { cur += input[j + 1]; j++; continue; }
        if (c === quote) { quote = null; continue; }
        cur += c;
        continue;
      }
      if (c === "'" || c === '"') { quote = c; continue; }
      if (c === '>') {
        parts.push(cur);
        const name = parts[0] || '';
        if (!name || /\s/.test(name)) return null;
        return { end: j + 1, close, negate, name: canon(name), args: parts.slice(1) };
      }
      if (c === '<' || c === '\n') return null;
      if (c === ':') { parts.push(cur); cur = ''; continue; }
      cur += c;
    }
    return null;
  }

  function parse(input, placeholders, depth) {
    const root = { name: '#root', children: [] };
    const stack = [root];
    let buf = '';
    const top = () => stack[stack.length - 1];
    const flush = () => { if (buf) { top().children.push({ text: buf }); buf = ''; } };
    let i = 0;
    while (i < input.length) {
      const c = input[i];
      if (c === '\\' && (input[i + 1] === '<' || input[i + 1] === '\\')) {
        buf += input[i + 1];
        i += 2;
        continue;
      }
      if (c === '<') {
        const t = readTag(input, i);
        if (t && known(t.name, placeholders)) {
          flush();
          if (t.close) {
            for (let k = stack.length - 1; k > 0; k--) {
              if (stack[k].name === t.name) { stack.length = k; break; }
            }
          } else if (t.name === 'reset') {
            stack.length = 1;
          } else if (t.name === 'newline') {
            top().children.push({ text: '\n' });
          } else if (Object.prototype.hasOwnProperty.call(placeholders, t.name)) {
            const value = depth < 3 ? placeholders[t.name] : '';
            top().children.push({ name: '#group', children: parse(String(value), placeholders, depth + 1).children });
          } else {
            const node = { name: t.name, args: t.args, negate: t.negate, children: [] };
            top().children.push(node);
            stack.push(node);
          }
          i = t.end;
          continue;
        }
      }
      buf += c;
      i++;
    }
    flush();
    return root;
  }

  // ───────────── Rendu : liste de morceaux { text, style } ─────────────

  const GRADIENT = { gradient: true };

  function hex(c) {
    return [parseInt(c.slice(1, 3), 16), parseInt(c.slice(3, 5), 16), parseInt(c.slice(5, 7), 16)];
  }

  function toHex(rgb) {
    return '#' + rgb.map(v => Math.max(0, Math.min(255, Math.round(v))).toString(16).padStart(2, '0')).join('');
  }

  function lerpColors(colors, t) {
    if (colors.length === 1) return colors[0];
    const scaled = t * (colors.length - 1);
    const k = Math.min(colors.length - 2, Math.floor(scaled));
    const f = scaled - k;
    const a = hex(colors[k]);
    const b = hex(colors[k + 1]);
    return toHex([a[0] + (b[0] - a[0]) * f, a[1] + (b[1] - a[1]) * f, a[2] + (b[2] - a[2]) * f]);
  }

  function hsv(h) {
    const f = (n) => {
      const k = (n + h * 6) % 6;
      return 255 * (1 - Math.max(0, Math.min(k, 4 - k, 1)));
    };
    return toHex([f(5), f(3), f(1)]);
  }

  function renderNodes(children, style, out, placeholders) {
    for (const child of children) {
      if (child.text !== undefined) {
        out.push({ text: child.text, style });
      } else {
        renderTag(child, style, out, placeholders);
      }
    }
  }

  function spread(children, style, out, placeholders, colorAt) {
    const inner = [];
    renderNodes(children, Object.assign({}, style, { color: GRADIENT }), inner, placeholders);
    let total = 0;
    for (const part of inner) total += [...part.text].filter(ch => ch !== '\n').length;
    let index = 0;
    for (const part of inner) {
      if (part.style.color !== GRADIENT) {
        out.push(part);
        index += [...part.text].filter(ch => ch !== '\n').length;
        continue;
      }
      for (const ch of part.text) {
        if (ch === '\n') { out.push({ text: ch, style: part.style }); continue; }
        const t = total <= 1 ? 0 : index / (total - 1);
        out.push({ text: ch, style: Object.assign({}, part.style, { color: colorAt(t) }) });
        index++;
      }
    }
  }

  function renderTag(node, style, out, placeholders) {
    const name = node.name;
    if (name === '#group') {
      renderNodes(node.children, style, out, placeholders);
      return;
    }
    const direct = colorOf(name);
    if (direct) {
      renderNodes(node.children, Object.assign({}, style, { color: direct }), out, placeholders);
      return;
    }
    if (name === 'color') {
      const c = colorOf(node.args[0]);
      renderNodes(node.children, c ? Object.assign({}, style, { color: c }) : style, out, placeholders);
      return;
    }
    if (DECORATIONS.includes(name)) {
      const value = node.negate ? false : !(node.args[0] && node.args[0].toLowerCase() === 'false');
      renderNodes(node.children, Object.assign({}, style, { [name]: value }), out, placeholders);
      return;
    }
    if (name === 'gradient' || name === 'transition') {
      let colors = node.args.map(colorOf).filter(Boolean);
      if (colors.length === 0) colors = ['#ffffff', '#000000'];
      if (name === 'transition') {
        // Une transition est une seule couleur fixe : on prend la première
        renderNodes(node.children, Object.assign({}, style, { color: colors[0] }), out, placeholders);
        return;
      }
      spread(node.children, style, out, placeholders, (t) => lerpColors(colors, t));
      return;
    }
    if (name === 'rainbow') {
      spread(node.children, style, out, placeholders, (t) => hsv(t * 0.9999));
      return;
    }
    if (name === 'hover') {
      const action = (node.args[0] || '').toLowerCase();
      const value = node.args.slice(1).join(':');
      const hover = action === 'show_text' ? toHtml(value, { placeholders, base: '#ffffff' }) : null;
      renderNodes(node.children, Object.assign({}, style, { hover }), out, placeholders);
      return;
    }
    if (name === 'click') {
      const click = { action: (node.args[0] || '').toLowerCase(), value: node.args.slice(1).join(':') };
      renderNodes(node.children, Object.assign({}, style, { click }), out, placeholders);
      return;
    }
    renderNodes(node.children, style, out, placeholders);
  }

  function esc(s) {
    return s.replace(/&/g, '&amp;').replace(/</g, '&lt;').replace(/>/g, '&gt;').replace(/"/g, '&quot;');
  }

  function sameStyle(a, b) {
    return a.color === b.color && a.bold === b.bold && a.italic === b.italic && a.underlined === b.underlined
      && a.strikethrough === b.strikethrough && a.obfuscated === b.obfuscated && a.hover === b.hover && a.click === b.click;
  }

  function css(style, base, shadow) {
    const color = style.color && style.color !== GRADIENT ? style.color : base;
    const rules = ['color:' + color];
    if (shadow) {
      const [r, g, b] = hex(color);
      rules.push('--sh:' + toHex([r / 4, g / 4, b / 4]));
    }
    if (style.bold) rules.push('font-weight:700');
    if (style.italic) rules.push('font-style:italic');
    const lines = [];
    if (style.underlined) lines.push('underline');
    if (style.strikethrough) lines.push('line-through');
    if (lines.length) rules.push('text-decoration:' + lines.join(' '));
    return rules.join(';');
  }

  /**
   * Rend du MiniMessage en HTML.
   * options : placeholders (server, prefix...), base (couleur par défaut), shadow (ombre façon Minecraft).
   */
  function toHtml(input, options) {
    const opts = options || {};
    const placeholders = opts.placeholders || {};
    const base = opts.base || '#ffffff';
    const out = [];
    renderNodes(parse(String(input == null ? '' : input), placeholders, 0).children, {}, out, placeholders);
    // Regroupe les morceaux de même style
    const merged = [];
    for (const part of out) {
      const last = merged[merged.length - 1];
      if (last && sameStyle(last.style, part.style) && part.text !== '\n' && last.text !== '\n') {
        last.text += part.text;
      } else {
        merged.push({ text: part.text, style: part.style });
      }
    }
    let html = '';
    for (const part of merged) {
      if (part.text === '\n') { html += '<br>'; continue; }
      const pieces = part.text.split('\n');
      pieces.forEach((piece, k) => {
        if (k > 0) html += '<br>';
        if (!piece) return;
        const attrs = [];
        const classes = [];
        if (part.style.hover) attrs.push('data-hover="' + esc(part.style.hover) + '"');
        if (part.style.click) {
          classes.push('mc-click');
          attrs.push('data-click="' + esc(part.style.click.action + ':' + part.style.click.value) + '"');
        }
        if (part.style.obfuscated) classes.push('mc-obf');
        if (classes.length) attrs.push('class="' + classes.join(' ') + '"');
        html += '<span style="' + css(part.style, base, opts.shadow) + '"' + (attrs.length ? ' ' + attrs.join(' ') : '') + '>' + esc(piece) + '</span>';
      });
    }
    return html;
  }

  /** Texte brut (sans balises). */
  function plain(input, placeholders) {
    const out = [];
    renderNodes(parse(String(input == null ? '' : input), placeholders || {}, 0).children, {}, out, placeholders || {});
    return out.map(p => p.text).join('');
  }

  /** Échappe un texte pour l'insérer dans du MiniMessage (comme Text.escape du plugin). */
  function escape(s) {
    return String(s).replace(/\\/g, '\\\\').replace(/</g, '\\<');
  }

  window.MM = { toHtml, plain, escape, NAMED };
})();
