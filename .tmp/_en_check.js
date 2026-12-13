
/* ============ 0. Template snapshot（for exporting standalone manual HTML） ============ */
const TEMPLATE_HTML = '<!DOCTYPE html>\n' + document.documentElement.outerHTML;
const EMBED_RE = /(<script[^>]*id="embedded-data"[^>]*>)([\s\S]*?)(<\/script>)/;

const $ = (s, r) => (r || document).querySelector(s);
const esc = s => String(s ?? '').replace(/[&<>"']/g, c => ({'&':'&amp;','<':'&lt;','>':'&gt;','"':'&quot;',"'":'&#39;'}[c]));
const zh = new Intl.Collator('zh-CN');
const uid = p => p + '_' + Date.now().toString(36) + Math.floor(Math.random() * 1e4).toString(36);

/* ============ 1. Name mappings ============ */
const MOD_NAMES = {
  tconstruct: "Tinkers' Construct", conarm: "Construct's Armory", moretcon: 'More TCon',
  iceandfire: 'Ice and Fire', plustic: 'Plustic', tconevo: 'TConEvo',
  hydrogenation_tinker: 'Hydrogenation Tinker', hydrogenation_tinker_tweaker: 'Hydrogenation Tinker Tweaker'
};
const PART_NAMES = {
  head: 'Head', handle: 'Handle', extra: 'Extra', bow: 'Bow Limb', shaft: 'Shaft', core: 'Armor Core',
  plates: 'Plates', trim: 'Trim', fletching: 'Fletching', bowstring: 'Bowstring', projectile: 'Projectile',
  body: 'Body', explosivecore: 'Explosive Core', laser_medium: 'Laser Medium', battery_cell: 'Battery',
  'tconevo.magic': 'Magic Part', 'hydrogenation_tinker_tools:field': 'Field'
};
const PART_ORDER = Object.keys(PART_NAMES);
const partRank = p => { const i = PART_ORDER.indexOf(p); return i < 0 ? 1000 + p.length : i; };
const sortParts = arr => arr.slice().sort((a, b) => partRank(a) - partRank(b) || zh.compare(a, b));
const partName = p => PART_NAMES[p] || p;
const modName = m => { const n = MOD_NAMES[m]; return (n && n !== m) ? `${n} (${m})` : (m || 'Uncategorized'); };
const modRank = m => { const i = Object.keys(MOD_NAMES).indexOf(m); return i < 0 ? 999 : i; };
const CATS = { tool: 'Tool', bow: 'Bow', arrow: 'Arrow', armor: 'Armor', universal: 'Universal' };
const CAT_ORDER = ['tool', 'bow', 'arrow', 'armor', 'universal'];
const catsOf = r => (r && Array.isArray(r.categories) && r.categories.length) ? r.categories : ['tool'];
const catBadge = c => `<span class="tag cat cat-${CATS[c] ? c : 'other'}">${esc(CATS[c] || c)}</span>`;
const BLOCK_TYPES = { route: 'Source Route', image: 'Extra Image', text: 'Extra Text' };

/* ============ 2. State ============ */
const state = {
  stamp: 'empty',
  env: { materials: {}, traits: {} },
  materials: [], traits: [], reinforcements: [], itemNames: {}, textures: {}, extras: {},
  lists: { white: [], black: [], onImport: true, onExport: false },
  ui: {
    tab: 'dir', target: 'material', selected: null, view: 'detail', edit: false, sort: 'name',
    dirClosed: {}, matsOpen: true, traitsOpen: false, reinfOpen: true, showUsed: true, showUnused: true, dirCat: '', dirMod: '', dirMatMod: '',
    kw: '', traitQ: '', traitSel: [], traitMode: 'any', traitPart: '',
    conds: [], condMode: 'and', draft: { part: '', label: '', op: 'gte', val: '', val2: '' },
    searchCat: '', searchMod: '', table: { part: '', sortLabel: '', dir: 'desc' }, scrollTo: null
  }
};
const idx = {
  matById: new Map(), traitById: new Map(), reinfById: new Map(),
  partsAll: [], labelsByPart: new Map(), allLabels: [], traitUsage: new Map(), allCats: [],
  mods: { material: [], trait: [], reinf: [] }
};
const rawCache = { materials: null, traits: null };

/* ============ 3. Local Storage ============ */
/* Storage keys are isolated by file URL: separate copies in the same browser do not share data */
function hashStr(s){ let h = 5381; for (let i = 0; i < s.length; i++) h = ((h << 5) + h + s.charCodeAt(i)) | 0; return 'h' + h + '_' + s.length; }
const NS = 'tic:' + hashStr(location.href) + ':';
const SKEY = NS + 'state-v2';
const CKEY = NS + 'collapse';
const TKEY = NS + 'theme';
const lsGet = k => { try { return localStorage.getItem(k); } catch (e) { return null; } };
const lsSet = (k, v) => { try { localStorage.setItem(k, v); } catch (e) {} };
function idbOpen(){ return new Promise((res, rej) => {
  const r = indexedDB.open('tic-manual-db', 2);
  r.onupgradeneeded = () => { const db = r.result; if (!db.objectStoreNames.contains('kv')) db.createObjectStore('kv'); };
  r.onsuccess = () => res(r.result); r.onerror = () => rej(r.error);
}); }
async function idbGet(k){ try { const db = await idbOpen(); return await new Promise((res, rej) => {
  const q = db.transaction('kv', 'readonly').objectStore('kv').get(k); q.onsuccess = () => res(q.result); q.onerror = () => rej(q.error); });
} catch (e) { return null; } }
async function idbSet(k, v){ try { const db = await idbOpen(); await new Promise((res, rej) => {
  const t = db.transaction('kv', 'readwrite'); t.objectStore('kv').put(v, k); t.oncomplete = () => res(); t.onerror = () => rej(t.error); });
  return true; } catch (e) { return false; } }

let saveTimer = null;
function save(){ clearTimeout(saveTimer); saveTimer = setTimeout(async () => {
  const ok = await idbSet(SKEY, {
    stamp: state.stamp, env: state.env, materials: state.materials, traits: state.traits,
    reinforcements: state.reinforcements, itemNames: state.itemNames, textures: state.textures,
    extras: state.extras, lists: state.lists
  });
  if (!ok) console.warn('Local save failed');
}, 350); }

/* Collapse state (content sections / part cards, persisted in localStorage) */
let COLLAPSE = {};
try { COLLAPSE = JSON.parse(lsGet(CKEY) || '{}') || {}; } catch (e) { COLLAPSE = {}; }
const isCollapsed = k => !!COLLAPSE[k];
function toggleCollapse(k){ if (COLLAPSE[k]) delete COLLAPSE[k]; else COLLAPSE[k] = 1; lsSet(CKEY, JSON.stringify(COLLAPSE)); }
function secTitle(label, key){
  return `<div class="section-title tg${isCollapsed(key) ? ' closed' : ''}" data-act="sec" data-key="${esc(key)}"><span class="arrow">▾</span>${esc(label)}</div>`;
}

/* ============ 4. Parsing & Index ============ */
function parseStat(line){
  const s = String(line ?? ''); const i = s.search(/[:：]/);
  if (i < 0) return { label: s.trim(), valueText: '', num: null, raw: s };
  const label = s.slice(0, i).trim(), valueText = s.slice(i + 1).trim();
  const nm = valueText.match(/-?\d+(?:\.\d+)?/);
  return { label, valueText, num: nm ? parseFloat(nm[0]) : null, raw: s };
}
function partUnion(m){ return sortParts([...new Set([...Object.keys(m.stats || {}), ...Object.keys(m.traits || {})])]); }
function rebuild(){
  idx.matById.clear(); idx.traitById.clear(); idx.reinfById.clear();
  idx.labelsByPart.clear(); idx.traitUsage.clear();
  const partsSet = new Set(), catSet = new Set();
  for (const m of state.materials){
    idx.matById.set(m.id, m);
    for (const p of partUnion(m)) partsSet.add(p);
    for (const [p, s] of Object.entries(m.stats || {})){
      const set = idx.labelsByPart.get(p) || new Set(); idx.labelsByPart.set(p, set);
      (s.localized_info || []).forEach(line => set.add(parseStat(line).label));
    }
    for (const [p, arr] of Object.entries(m.traits || {}))
      (arr || []).forEach(t => { const u = idx.traitUsage.get(t) || []; u.push({ mat: m.id, part: p }); idx.traitUsage.set(t, u); });
  }
  for (const t of state.traits){ idx.traitById.set(t.id, t); catsOf(t).forEach(c => catSet.add(c)); }
  for (const r of state.reinforcements){ idx.reinfById.set(r.id, r); catsOf(r).forEach(c => catSet.add(c)); }
  idx.partsAll = sortParts([...partsSet]);
  idx.allLabels = [...new Set([...idx.labelsByPart.values()].flatMap(s => [...s]))].sort(zh.compare);
  const modSet = { material: new Set(), trait: new Set(), reinf: new Set() };
  state.materials.forEach(m => modSet.material.add(m.source_mod || ''));
  state.traits.forEach(t => modSet.trait.add(t.source_mod || ''));
  state.reinforcements.forEach(r => modSet.reinf.add(r.source_mod || ''));
  for (const k of Object.keys(modSet))
    idx.mods[k] = [...modSet[k]].sort((a, b) => modRank(a) - modRank(b) || zh.compare(a, b));
  idx.allCats = [...new Set([...CAT_ORDER, ...catSet])].sort((a, b) => {
    const ia = CAT_ORDER.indexOf(a), ib = CAT_ORDER.indexOf(b);
    return (ia < 0 ? 99 : ia) - (ib < 0 ? 99 : ib) || zh.compare(a, b);
  });
}
const traitName = id => { const t = idx.traitById.get(id); return t ? (t.name || t.id) : id; };
const traitDesc = id => { const t = idx.traitById.get(id); return t ? (t.desc || '') : '(ID not found in the trait list)'; };
const colorHex = c => { const n = typeof c === 'string' ? Number(c) : c; if (typeof n !== 'number' || !isFinite(n)) return null; return '#' + ('000000' + (n & 0xFFFFFF).toString(16)).slice(-6).toUpperCase(); };
const hexToInt = h => { const rgb = parseInt(String(h).replace('#', ''), 16) || 0; return ((0xFF << 24) | rgb) | 0; };
/* Representative Item  tconstruct:shard（including meta variants tconstruct:shard:N）, byMaterials tint */
const isShardRep = item => /^tconstruct:shard(?:[^a-z]|$)/i.test(String(item || ''));
/* Trait reference count: used only for the Used / Unused filter in trait search */
const usedCount = id => (idx.traitUsage.get(id) || []).length;
const matchWordUsage = r => { const used = usedCount(r.id) > 0; return used ? state.ui.showUsed : state.ui.showUnused; };

/* Item texture: mod:item[:meta] -> mod_item / mod_item (without meta) / item */
function itemTexKeys(id){
  const p = String(id).split(':'), c = [p.join('_')];
  if (p.length > 2) c.push(p.slice(0, -1).join('_'));
  if (p.length > 1) c.push(p[1]);
  return [...new Set(c)];
}
function itemTex(id){ for (const k of itemTexKeys(id)) if (state.textures[k]) return state.textures[k]; return null; }
const itemName = id => state.itemNames[id] || id;

/* ============ 5. Allow / Deny Lists ============ */
const escRe = s => s.replace(/[.*+?^${}()|[\]\\]/g, '\\$&');
function patMatch(pat, s){
  const p = pat.trim().toLowerCase(); if (!p) return false;
  const t = String(s || '').toLowerCase();
  if (p.includes('*')) return new RegExp('^' + p.split('*').map(escRe).join('.*') + '$').test(t);
  return p === t;
}
function listAllowed(rec){
  const L = state.lists;
  if (L.white.length && !L.white.some(p => patMatch(p, rec.id) || patMatch(p, rec.name))) return false;
  if (L.black.length && L.black.some(p => patMatch(p, rec.id) || patMatch(p, rec.name))) return false;
  return true;
}
function filterByLists(arr, phase){
  const L = state.lists;
  if (!(phase === 'import' ? L.onImport : L.onExport)) return { kept: arr, dropped: 0 };
  if (!L.white.length && !L.black.length) return { kept: arr, dropped: 0 };
  const kept = arr.filter(listAllowed);
  return { kept, dropped: arr.length - kept.length };
}

/* ============ 6. Filter Engine ============ */
const OPS = [['gte','≥'],['gt','>'],['lte','≤'],['lt','<'],['eq','='],['neq','≠'],['between','Between'],['contains','Contains'],['notcontains','Not Contains']];
function testOp(ps, c){
  const v = String(c.val ?? '').trim();
  if (c.op === 'contains') return (ps.valueText + ' ' + ps.label).toLowerCase().includes(v.toLowerCase());
  if (c.op === 'notcontains') return !ps.valueText.toLowerCase().includes(v.toLowerCase());
  if (c.op === 'eq' || c.op === 'neq'){
    let eq;
    if (ps.num !== null && v !== '' && !isNaN(Number(v))) eq = Math.abs(ps.num - Number(v)) < 1e-9;
    else eq = ps.valueText.toLowerCase() === v.toLowerCase();
    return c.op === 'eq' ? eq : !eq;
  }
  if (ps.num === null || v === '' || isNaN(Number(v))) return false;
  const n = ps.num, x = Number(v);
  switch (c.op){
    case 'gt': return n > x;
    case 'gte': return n >= x;
    case 'lt': return n < x;
    case 'lte': return n <= x;
    case 'between': { const y = Number(c.val2); return !isNaN(y) && n >= Math.min(x, y) && n <= Math.max(x, y); }
  }
  return false;
}
function matchCond(m, c){
  const parts = c.part ? [c.part] : Object.keys(m.stats || {});
  for (const p of parts){
    const s = (m.stats || {})[p]; if (!s) continue;
    for (const line of (s.localized_info || [])){
      const ps = parseStat(line);
      if (ps.label !== c.label) continue;
      if (testOp(ps, c)) return { part: p, ps };
    }
  }
  return null;
}
function sortMats(a, b){
  return state.ui.sort === 'id' ? String(a.id).localeCompare(String(b.id)) : zh.compare(a.name || a.id, b.name || b.id);
}
function runSearch(){
  const ui = state.ui, kw = ui.kw.trim().toLowerCase(), out = [];
  for (const m of state.materials){
    const notes = [];
    if (kw && !(m.name + ' ' + m.id + ' ' + (m.source_mod || '')).toLowerCase().includes(kw)) continue;
    if (ui.traitSel.length){
      const parts = ui.traitPart ? [ui.traitPart] : Object.keys(m.traits || {});
      const have = new Set(); parts.forEach(p => ((m.traits || {})[p] || []).forEach(t => have.add(t)));
      const hit = ui.traitSel.filter(t => have.has(t));
      const ok = ui.traitMode === 'all' ? hit.length === ui.traitSel.length : hit.length > 0;
      if (!ok) continue;
      hit.forEach(t => notes.push('Traits ' + traitName(t)));
    }
    if (ui.conds.length){
      const hits = ui.conds.map(c => matchCond(m, c));
      const ok = ui.condMode === 'and' ? hits.every(Boolean) : hits.some(Boolean);
      if (!ok) continue;
      hits.forEach((h, i) => { if (h) notes.push(partName(h.part) + ' ' + h.ps.label + ' ' + h.ps.valueText); });
    }
    out.push({ rec: m, notes });
  }
  return out.sort((a, b) => sortMats(a.rec, b.rec));
}
function runWordSearch(kind){
  const ui = state.ui, kw = ui.kw.trim().toLowerCase();
  const src = kind === 'trait' ? state.traits : state.reinforcements;
  return src.filter(r => {
    if (kw && !(r.id + ' ' + (r.name || '') + ' ' + (r.desc || '')).toLowerCase().includes(kw)) return false;
    if (ui.searchCat && !catsOf(r).includes(ui.searchCat)) return false;
    if (ui.searchMod && (r.source_mod || '') !== ui.searchMod) return false;
    if (kind === 'trait' && !matchWordUsage(r)) return false;
    return true;
  }).sort((a, b) => zh.compare(a.name || a.id, b.name || b.id));
}
const hasActiveSearch = () => { const u = state.ui; return !!(u.kw.trim() || u.traitSel.length || u.conds.length || u.searchCat || u.searchMod); };

/* ============ 7. Shared Render Helpers ============ */
/* Colorable material (representative item tconstruct:shard): texture is tinted with the material color */
function texTintOf(id){
  const m = idx.matById.get(id), pr = m && m.properties || {};
  return isShardRep(pr.representative_item) ? colorHex(pr.text_color) : null;
}
function texImg(id, cls){
  const t = state.textures[id], tint = texTintOf(id), k = cls || '';
  if (!t) return `<span class="ph ${k}">?</span>`;
  if (!tint) return `<img class="${k}" src="${t}" alt="${esc(id)}" loading="lazy">`;
  return `<span class="tint-wrap ${k}" style="--tint:${tint};--tex:url(&quot;${t}&quot;)"><img src="${t}" alt="${esc(id)}" loading="lazy"><i class="tint-layer"></i></span>`;
}
function itemImg(id){
  const t = itemTex(id);
  return t ? `<img src="${t}" alt="${esc(id)}" loading="lazy">` : `<span class="ph">?</span>`;
}
const matColor = m => { const c = colorHex((m.properties || {}).text_color); return c ? ` style="color:${c}"` : ''; };
function matItem(m, notes, selected){
  const on = selected && selected.type === 'material' && selected.id === m.id;
  if (notes && notes.length)
    return `<div class="item col${on ? ' on' : ''}" data-act="mat" data-id="${esc(m.id)}">
      <div class="l1">${texImg(m.id)}<span class="nm"${matColor(m)}>${esc(m.name || m.id)}</span><span class="id">${esc(m.id)}</span></div>
      <div class="note">${esc(notes.join(' · '))}</div></div>`;
  return `<div class="item${on ? ' on' : ''}" data-act="mat" data-id="${esc(m.id)}">${texImg(m.id)}<span class="nm"${matColor(m)}>${esc(m.name || m.id)}</span><span class="id">${esc(m.id)}</span></div>`;
}
function wordItem(r, type, selected){
  const on = selected && selected.type === type && selected.id === r.id;
  const right = type === 'trait' ? (usedCount(r.id) ? usedCount(r.id) + 'times' : 'Unused') : ((r.items || []).length + ' items');
  return `<div class="item${on ? ' on' : ''}" data-act="${type === 'trait' ? 'trait' : 'reinf'}" data-id="${esc(r.id)}" title="${esc(modName(r.source_mod))}">
    <span class="ph">${type === 'trait' ? '✦' : '✚'}</span>
    <span class="nm">${esc(r.name || r.id)}</span>
    ${catsOf(r).map(c => `<span class="mini-cat">${esc(CATS[c] || c)}</span>`).join('')}
    <span class="id">${esc(right)}</span></div>`;
}
function wordGroups(list, type){
  const groups = new Map();
  for (const r of list){ const k = r.source_mod || ''; if (!groups.has(k)) groups.set(k, []); groups.get(k).push(r); }
  let html = '';
  for (const k of [...groups.keys()].sort((a, b) => modRank(a) - modRank(b) || zh.compare(a, b))){
    const ck = type + ':' + k, closed = !!state.ui.dirClosed[ck];
    html += `<div class="grp"><div class="grp-head${closed ? ' closed' : ''}" data-act="grp" data-mod="${esc(ck)}">
      <span class="arrow">▾</span><b>${esc(modName(k))}</b><span class="cnt">${groups.get(k).length}</span></div>`;
    if (!closed) html += groups.get(k).map(r => wordItem(r, type, state.ui.selected)).join('');
    html += '</div>';
  }
  return html;
}
function traitChip(id, extra){
  const known = idx.traitById.has(id);
  const t = idx.traitById.get(id);
  const tip = (t && t.source_mod ? '[' + modName(t.source_mod) + '] ' : '') + traitDesc(id);
  return `<span class="chip trait${known ? '' : ' unknown'}" data-act="trait" data-id="${esc(id)}" title="${esc(tip)}">${esc(traitName(id))}${extra || ''}</span>`;
}

/* ============ 8. Sidebar ============ */
/* Trait usage toggles: green = shown, gray = hidden */
function usageToggles(){
  return `<button class="usage-blk${state.ui.showUnused ? ' on' : ''}" data-act="usage-toggle" data-v="unused">Unused</button><button class="usage-blk${state.ui.showUsed ? ' on' : ''}" data-act="usage-toggle" data-v="used">Used</button>`;
}
function renderSidebar(){
  $('#tab-dir').classList.toggle('on', state.ui.tab === 'dir');
  $('#tab-search').classList.toggle('on', state.ui.tab === 'search');
  const body = $('#side-body'); const top = body.scrollTop;
  body.innerHTML = state.ui.tab === 'dir' ? renderDir() : renderSearch();
  body.scrollTop = top;
}
function renderDir(){
  const ui = state.ui;
  let html = '';
  if (state.materials.length || state.traits.length)
    html += `<div class="dir-tools">Sort:：<button class="${ui.sort === 'name' ? 'on' : ''}" data-act="sort" data-v="name">Name</button><button class="${ui.sort === 'id' ? 'on' : ''}" data-act="sort" data-v="id">ID</button>
      <span style="margin-left:auto;display:inline-flex;gap:5px">${usageToggles()}</span></div>`;
  const mOpen = !!ui.matsOpen;
  if (state.materials.length){
    const matList = state.materials.filter(m => !ui.dirMatMod || (m.source_mod || '') === ui.dirMatMod).sort(sortMats);
    html += `<div class="grp"><div class="grp-head${mOpen ? '' : ' closed'}" data-act="mats-open">
      <span class="arrow">▾</span><b>Materials</b><span class="cnt">${matList.length}/${state.materials.length}</span></div>`;
    if (mOpen){
      html += `<div class="grp-sub"><select data-field="dirMatMod"><option value="">All Mods</option>${idx.mods.material.map(m => `<option value="${esc(m)}"${ui.dirMatMod === m ? ' selected' : ''}>${esc(modName(m))}</option>`).join('')}</select></div>`;
      const groups = new Map();
      for (const m of matList){ const k = m.source_mod || ''; if (!groups.has(k)) groups.set(k, []); groups.get(k).push(m); }
      for (const k of [...groups.keys()].sort((a, b) => modRank(a) - modRank(b) || zh.compare(a, b))){
        const ck = 'mat:' + k, closed = !!ui.dirClosed[ck];
        html += `<div class="grp"><div class="grp-head${closed ? ' closed' : ''}" data-act="grp" data-mod="${esc(ck)}">
          <span class="arrow">▾</span><b>${esc(modName(k))}</b><span class="cnt">${groups.get(k).length}</span></div>`;
        if (!closed) html += groups.get(k).map(m => matItem(m, null, ui.selected)).join('');
        html += '</div>';
      }
    }
    html += '</div>';
  }
  const rOpen = !!ui.reinfOpen;
  if (state.reinforcements.length){
  html += `<div class="grp" style="margin-top:8px"><div class="grp-head${rOpen ? '' : ' closed'}" data-act="reinf-open">
    <span class="arrow">▾</span><b>Reinforcements</b><span class="cnt">${state.reinforcements.length}</span></div>`;
  if (rOpen) html += wordGroups(state.reinforcements.slice().sort((a, b) => zh.compare(a.name || a.id, b.name || b.id)), 'reinf');
  html += '</div>';
  }
  const tOpen = !!ui.traitsOpen;
  const list = state.traits.filter(t => matchWordUsage(t) && (!ui.dirCat || catsOf(t).includes(ui.dirCat)))
    .sort((a, b) => zh.compare(a.name || a.id, b.name || b.id));
  if (state.traits.length){
  html += `<div class="grp" style="margin-top:8px"><div class="grp-head${tOpen ? '' : ' closed'}" data-act="traits-open">
    <span class="arrow">▾</span><b>Trait List</b><span class="cnt">${list.length}/${state.traits.length}</span></div>`;
  if (tOpen){
    html += `<div class="grp-sub"><select data-field="dirCat"><option value="">All Categories</option>${idx.allCats.map(c => `<option value="${esc(c)}"${ui.dirCat === c ? ' selected' : ''}>${esc(CATS[c] || c)}</option>`).join('')}</select>
      <select data-field="dirMod"><option value="">All Mods</option>${idx.mods.trait.map(m => `<option value="${esc(m)}"${ui.dirMod === m ? ' selected' : ''}>${esc(modName(m))}</option>`).join('')}</select></div>`;
    html += wordGroups(list.filter(t => !ui.dirMod || (t.source_mod || '') === ui.dirMod), 'trait');
  }
  html += '</div>';
  }
  return html;
}
function renderSearch(){
  const ui = state.ui, d = ui.draft;
  let html = `<div class="search-panel">
    <div class="fld"><label>Search Target</label>
      <span class="seg"><button class="${ui.target === 'material' ? 'on' : ''}" data-act="target" data-v="material">Materials</button>
        <button class="${ui.target === 'trait' ? 'on' : ''}" data-act="target" data-v="trait">Traits</button>
        <button class="${ui.target === 'reinf' ? 'on' : ''}" data-act="target" data-v="reinf">Reinforcements</button></span></div>
    <div class="fld"><label>Keywords (ID / Name${ui.target === 'material' ? ' / Source Mod' : ' / Description'})</label>
      <input type="text" data-field="kw" value="${esc(ui.kw)}"></div>`;

  if (ui.target === 'material'){
    const labels = d.part ? [...(idx.labelsByPart.get(d.part) || [])].sort(zh.compare) : idx.allLabels;
    const parts = idx.partsAll;
    html += `<div class="fld"><label>Traits (trait name / ID)</label>
      <div class="row"><input type="text" list="dl-trait-search" data-field="traitQ" value="${esc(ui.traitQ)}">
        <button class="btn small" data-act="add-trait-filter">Add</button></div>
      <datalist id="dl-trait-search">${state.traits.map(t => `<option value="${esc(t.id)}">${esc(t.name)}</option>`).join('')}</datalist>
      ${ui.traitSel.length ? `<div class="chips">${ui.traitSel.map((t, i) => `<span class="chip trait">${esc(traitName(t))}<button class="x" data-act="del-trait-filter" data-i="${i}">×</button></span>`).join('')}</div>` : ''}
      <div class="row" style="margin-top:6px">
        <span class="seg"><button class="${ui.traitMode === 'any' ? 'on' : ''}" data-act="trait-mode" data-v="any">Any</button><button class="${ui.traitMode === 'all' ? 'on' : ''}" data-act="trait-mode" data-v="all">All</button></span>
        <select data-field="traitPart" style="flex:1"><option value="">Any Part</option>${parts.map(p => `<option value="${esc(p)}"${ui.traitPart === p ? ' selected' : ''}>${esc(partName(p))}</option>`).join('')}</select>
      </div></div>
    <div class="fld"><label>Part Stat Filter</label>
      <div class="cond-grid">
        <select data-field="d-part"><option value="">Any Part</option>${parts.map(p => `<option value="${esc(p)}"${d.part === p ? ' selected' : ''}>${esc(partName(p))} (${esc(p)})</option>`).join('')}</select>
        <select data-field="d-label">${labels.length ? labels.map(l => `<option value="${esc(l)}"${d.label === l ? ' selected' : ''}>${esc(l)}</option>`).join('') : '<option value="">(No data)</option>'}</select>
        <select data-field="d-op">${OPS.map(([k, n]) => `<option value="${k}"${d.op === k ? ' selected' : ''}>${n}</option>`).join('')}</select>
        <div class="row"><input type="text" data-field="d-val" value="${esc(d.val)}">${d.op === 'between' ? `<input type="text" data-field="d-val2" value="${esc(d.val2)}">` : ''}</div>
        <button class="btn small full" data-act="add-cond">+ Add Condition</button>
      </div>
      ${ui.conds.length ? `<div class="chips">${ui.conds.map((c, i) => `<span class="chip cond">${esc(c.part ? partName(c.part) : 'Any Part')} ${esc(c.label)} ${esc((OPS.find(o => o[0] === c.op) || [, c.op])[1])} ${esc(c.val)}${c.op === 'between' ? ' ~ ' + esc(c.val2) : ''}<button class="x" data-act="del-cond" data-i="${i}">×</button></span>`).join('')}</div>
        <div class="row" style="margin-top:6px"><span class="seg"><button class="${ui.condMode === 'and' ? 'on' : ''}" data-act="cond-mode" data-v="and">AND</button><button class="${ui.condMode === 'or' ? 'on' : ''}" data-act="cond-mode" data-v="or">OR</button></span>
          <button class="btn small" data-act="clear-conds" style="margin-left:auto">Clear Conditions</button></div>` : ''}
    </div>`;
  } else {
    const mods = ui.target === 'trait' ? idx.mods.trait : idx.mods.reinf;
    html += `<div class="fld"><label>Category</label>
      <select data-field="searchCat"><option value="">All Categories</option>${idx.allCats.map(c => `<option value="${esc(c)}"${ui.searchCat === c ? ' selected' : ''}>${esc(CATS[c] || c)}</option>`).join('')}</select></div>
    <div class="fld"><label>Source Mod</label>
      <select data-field="searchMod"><option value="">All Mods</option>${mods.map(m => `<option value="${esc(m)}"${ui.searchMod === m ? ' selected' : ''}>${esc(modName(m))}</option>`).join('')}</select></div>
      ${ui.target === 'trait' ? `<div class="row" style="gap:5px">${usageToggles()}</div>` : ''}`;
  }
  html += `<div class="row" style="margin-top:8px"><button class="btn small" data-act="clear-all">Clear Filters</button>
    ${ui.target === 'material' ? '<button class="btn small" data-act="view-table" style="margin-left:auto">Compare Table ▸</button>' : ''}</div></div>`;
  html += `<div id="res-box">${resultsBox()}</div>`;
  return html;
}
function resultsBox(){
  const ui = state.ui;
  if (ui.target === 'material'){
    const res = runSearch();
    let html = `<div class="res-head"><b>Results ${res.length}</b> / ${state.materials.length}</div>`;
    html += res.length ? res.map(r => matItem(r.rec, r.notes, ui.selected)).join('') : '<div class="empty">No results</div>';
    return html;
  }
  const res = runWordSearch(ui.target);
  let html = `<div class="res-head"><b>Results ${res.length}</b> / ${ui.target === 'trait' ? state.traits.length : state.reinforcements.length}</div>`;
  html += res.length ? res.map(r => wordItem(r, ui.target, ui.selected)).join('') : '<div class="empty">No results</div>';
  return html;
}
function refreshResults(){ const box = $('#res-box'); if (box) box.innerHTML = resultsBox(); else renderSidebar(); }

/* ============ 9. Extra blocks（Source Route / Extra Image / Extra Text） ============ */
function renderTree(n, depth){
  const kids = n.children || [];
  if (!kids.length) return `<div class="leaf">${esc(n.title || '—')}</div>`;
  return `<details${depth < 2 ? ' open' : ''}><summary>${esc(n.title || '—')}</summary><div class="tree">${kids.map(k => renderTree(k, depth + 1)).join('')}</div></details>`;
}
function renderBlocks(key, editable){
  const blocks = state.extras[key] || [];
  if (!blocks.length) return '';
  const out = blocks.map((b, i) => {
    const ctl = editable ? `<span class="blk-ctl">
      <button class="x" data-act="blk-move" data-key="${esc(key)}" data-i="${i}" data-d="-1">↑</button>
      <button class="x" data-act="blk-move" data-key="${esc(key)}" data-i="${i}" data-d="1">↓</button>
      <button class="x" data-act="blk-del" data-key="${esc(key)}" data-i="${i}">Delete</button></span>` : '';
    const title = editable
      ? `<input type="text" data-blkf="title" data-key="${esc(key)}" data-i="${i}" value="${esc(b.title || '')}" style="width:auto;max-width:260px;padding:2px 6px">`
      : esc(b.title || BLOCK_TYPES[b.type]);
    let body = '';
    if (b.type === 'text'){
      body = editable
        ? `<textarea data-blkf="text" data-key="${esc(key)}" data-i="${i}" style="min-height:110px">${esc(b.text || '')}</textarea>`
        : `<div class="desc">${esc(b.text || '')}</div>`;
    } else {
      if (b.image) body += `<img class="pic" src="${b.image}" alt="">`;
      if (b.map && b.map.roots) body += `<div class="tree">${b.map.roots.map(r => renderTree(r, 0)).join('')}</div>`;
      if (b.text) body += `<div class="cap">${esc(b.text)}</div>`;
      if (editable){
        body += `<div class="row" style="margin-top:8px;flex-wrap:wrap">
          <button class="btn small" data-act="blk-img" data-key="${esc(key)}" data-i="${i}">${b.image ? 'Replace Image' : 'Import Image'}</button>
          ${b.type === 'route' ? `<button class="btn small" data-act="blk-map" data-key="${esc(key)}" data-i="${i}">Import Mind Map</button>` : ''}
          ${b.image ? `<button class="btn small" data-act="blk-img-clear" data-key="${esc(key)}" data-i="${i}">Remove Image</button>` : ''}
          ${b.map ? `<button class="btn small" data-act="blk-map-clear" data-key="${esc(key)}" data-i="${i}">Remove Map</button>` : ''}</div>
          <textarea data-blkf="text" data-key="${esc(key)}" data-i="${i}" style="margin-top:8px;min-height:60px">${esc(b.text || '')}</textarea>`;
      } else if (!b.image && !(b.map && b.map.roots)) body += '<div class="muted">—</div>';
    }
    return `<div class="card block"><h3>${title}${ctl}</h3>${body}</div>`;
  }).join('');
  return `<div class="blocks">${out}</div>`;
}
function renderBlockAdd(key){
  if (!state.ui.edit) return '';
  return `<div class="block-add">
    <button class="btn small" data-act="blk-add" data-key="${esc(key)}" data-type="route">+ Source Route</button>
    <button class="btn small" data-act="blk-add" data-key="${esc(key)}" data-type="image">+ Extra Image</button>
    <button class="btn small" data-act="blk-add" data-key="${esc(key)}" data-type="text">+ Extra Text</button></div>`;
}

/* ============ 10. Content：Materials ============ */
function statRows(lines, hl){
  if (!lines || !lines.length) return '<div class="muted" style="font-size:12px">No values</div>';
  return lines.map(l => { const ps = parseStat(l);
    return `<div class="stat${hl && hl.has(ps.label) ? ' hl' : ''}"><span class="k">${esc(ps.label)}</span><span class="v">${esc(ps.valueText || ps.raw)}</span></div>`;
  }).join('');
}
function partCard(m, p, opts){
  const st = (m.stats || {})[p], tr = (m.traits || {})[p] || [];
  const key = 'card:' + m.id + ':' + p, c = isCollapsed(key);
  return `<div class="card"><h3 class="tg${c ? ' closed' : ''}" data-act="sec" data-key="${esc(key)}"><span class="arrow">▾</span>${esc(partName(p))}<code>${esc(p)}</code></h3>
    ${c ? '' : `<div class="stat-list">${statRows(st && st.localized_info, opts && opts.hl)}</div>
    <div class="trait-row"><span class="lbl">Traits</span>${tr.length ? tr.map(t => traitChip(t)).join('') : '<span class="muted" style="font-size:12px">None</span>'}</div>`}</div>`;
}
function materialHead(m){
  const pr = m.properties || {}, col = colorHex(pr.text_color);
  return `<div class="page-head">${texImg(m.id)}
    <div><h1${col ? ` style="color:${col}"` : ''}>${esc(m.name || m.id)}</h1>
      <div class="meta"><code>${esc(m.id)}</code><span class="tag">${esc(modName(m.source_mod))}</span>
        ${pr.craftable ? '<span class="tag yes">Craftable</span>' : '<span class="tag no">Not craftable</span>'}
        ${pr.castable ? '<span class="tag yes">Castable</span>' : '<span class="tag no">Not castable</span>'}
        ${pr.representative_item ? `<span class="tag">Representative Item <code>${esc(pr.representative_item)}</code></span>` : ''}
        ${pr.fluid ? `<span class="tag">Fluid <code>${esc(pr.fluid)}</code></span>` : ''}
      </div></div></div>`;
}
function materialDetail(m, opts){
  const parts = partUnion(m), key = 'material:' + m.id;
  let html = materialHead(m);
  html += renderBlocks(key, false) + renderBlockAdd(key);
  const pk = 'parts:' + m.id;
  if (isCollapsed(pk)) html += secTitle('Parts', pk);
  else if (!parts.length) html += '<div class="empty">No part data</div>';
  else html += secTitle('Parts', pk) + '<div class="cards">' + parts.map(p => partCard(m, p, opts)).join('') + '</div>';
  return html;
}
function hlLabelsFor(m){
  const s = new Set();
  for (const c of state.ui.conds) if (matchCond(m, c)) s.add(c.label);
  return s;
}
function materialEdit(m){
  const pr = m.properties || {}, col = colorHex(pr.text_color) || '#ffffff';
  const parts = partUnion(m), key = 'material:' + m.id;
  const unused = idx.partsAll.filter(p => !parts.includes(p));
  const mods = [...new Set(state.materials.map(x => x.source_mod).filter(Boolean))];
  const texKeys = Object.keys(state.textures).sort(zh.compare);
  let html = `<div class="card" style="margin-bottom:12px"><h3>Basic Info</h3>
    <div class="form-grid">
      <div><label>ID (also the texture filename)</label><input type="text" data-mfield="id" value="${esc(m.id)}"></div>
      <div><label>Name</label><input type="text" data-mfield="name" value="${esc(m.name || '')}"></div>
      <div><label>Source Mod</label><input type="text" list="dl-mods" data-mfield="source_mod" value="${esc(m.source_mod || '')}">
        <datalist id="dl-mods">${mods.map(x => `<option value="${esc(x)}">${esc(modName(x))}</option>`).join('')}</datalist></div>
      <div><label>Text Color</label><input type="color" data-mfield="text_color" value="${col}" style="width:100%;height:30px;padding:2px;background:var(--panel);border:1px solid var(--border);border-radius:6px"></div>
      <div><label>Representative Item</label><input type="text" data-mfield="representative_item" value="${esc(pr.representative_item || '')}"></div>
      <div><label>Fluid</label><input type="text" data-mfield="fluid" value="${esc(pr.fluid || '')}"></div>
      <label class="check"><input type="checkbox" data-mfield="craftable" ${pr.craftable ? 'checked' : ''}>Craftable</label>
      <label class="check"><input type="checkbox" data-mfield="castable" ${pr.castable ? 'checked' : ''}>Castable</label>
    </div>
    <div class="row" style="flex-wrap:wrap;gap:8px">
      <span class="muted" style="font-size:12px">Texture</span>${texImg(m.id, 'thumb')}
      <button class="btn small" data-act="tex-upload">Upload Image</button>
      <select data-mfield="tex_pick" style="width:auto;max-width:220px"><option value="">Select Existing Texture</option>${texKeys.map(k => `<option value="${esc(k)}"${k === m.id ? ' selected' : ''}>${esc(k)}</option>`).join('')}</select>
      <button class="btn small" data-act="tex-clear">Clear Texture</button>
    </div></div>`;

  html += renderBlocks(key, true) + renderBlockAdd(key);

  const pk = 'parts:' + m.id;
  html += isCollapsed(pk) ? secTitle('Parts', pk) : secTitle('Parts', pk) + '<div class="cards">';
  html += parts.map(p => {
    const st = (m.stats || {})[p], lines = (st && st.localized_info) || [], tr = (m.traits || {})[p] || [];
    return `<div class="card"><h3>${esc(partName(p))}<code>${esc(p)}</code><button class="x" style="margin-left:auto" data-act="del-part" data-part="${esc(p)}">Delete Part</button></h3>
      <div class="stat-list">${lines.map((l, i) => `<div class="stat-row"><input type="text" value="${esc(l)}" data-stat="${esc(p)}" data-i="${i}"><button class="x" data-act="del-stat" data-part="${esc(p)}" data-i="${i}">×</button></div>`).join('') || '<div class="muted" style="font-size:12px">No values</div>'}</div>
      <button class="btn small" data-act="add-stat" data-part="${esc(p)}">+ Value</button>
      <div class="trait-row" style="margin-top:8px"><span class="lbl">Traits</span>
        ${tr.map((t, i) => `<span class="chip trait${idx.traitById.has(t) ? '' : ' unknown'}" title="${esc(traitDesc(t))}">${esc(traitName(t))}<button class="x" data-act="del-trait" data-part="${esc(p)}" data-i="${i}">×</button></span>`).join('')}
        <span class="add-trait"><input type="text" list="dl-traits" data-draft="trait" data-part="${esc(p)}"><button class="btn small" data-act="add-trait" data-part="${esc(p)}">Add</button></span>
      </div></div>`;
  }).join('');
  html += isCollapsed(pk) ? '' : '</div>';
  html += `<datalist id="dl-traits">${state.traits.map(t => `<option value="${esc(t.id)}">${esc(t.name)}</option>`).join('')}</datalist>`;
  html += `<div class="row" style="margin-top:12px;flex-wrap:wrap">
    <select id="new-part-sel" style="width:auto"><option value="">Select Part</option>${unused.map(p => `<option value="${esc(p)}">${esc(partName(p))} (${esc(p)})</option>`).join('')}</select>
    <input type="text" id="new-part-custom" style="width:auto">
    <button class="btn small" data-act="add-part">+ Add Part</button></div>`;

  html += `<div class="section-title">Raw JSON</div>
    <textarea data-mfield="raw" style="min-height:200px">${esc(JSON.stringify(m, null, 2))}</textarea>
    <div class="row" style="margin-top:8px"><button class="btn small" data-act="apply-raw">Apply JSON</button>
      <button class="btn small danger" data-act="del-material" style="margin-left:auto">Delete Material</button></div>`;
  return html;
}

/* ============ 11. Content：Traits / Reinforcements ============ */
function wordHead(r, type){
  const use = type === 'trait' ? usedCount(r.id) : (r.items || []).length;
  const other = type === 'trait' ? idx.reinfById.get(r.id) : idx.traitById.get(r.id);
  const otherLink = other ? `<span class="chip" data-act="${type === 'trait' ? 'reinf' : 'trait'}" data-id="${esc(r.id)}">${type === 'trait' ? 'Same-name Reinforcement' : 'Same-name Trait'}</span>` : '';
  return `<div class="page-head"><span class="ph" style="width:56px;height:56px;font-size:22px">${type === 'trait' ? '✦' : '✚'}</span>
    <div><h1>${esc(r.name || r.id)}</h1>
      <div class="meta"><code>${esc(r.id)}</code><span class="tag" title="${esc(r.source_mod || '')}">${esc(modName(r.source_mod))}</span>${catsOf(r).map(catBadge).join('')}
        ${type === 'trait' ? `<span class="tag">Referenced ${use} times</span>` : `<span class="tag">${use} items</span>`}${otherLink}</div></div></div>`;
}
function wordEdit(r, type){
  const cats = (r.categories || []).join(', ');
  const knownMods = [...new Set([...idx.mods.material, ...idx.mods.trait, ...idx.mods.reinf])].filter(Boolean);
  let html = `<div class="card" style="margin-bottom:14px"><h3>Edit</h3>
    <datalist id="dl-wmods">${knownMods.map(m => `<option value="${esc(m)}">${esc(modName(m))}</option>`).join('')}</datalist>
    <div class="form-grid">
      <div><label>ID</label><input type="text" data-wfield="id" data-wtype="${type}" value="${esc(r.id)}"></div>
      <div><label>Name</label><input type="text" data-wfield="name" data-wtype="${type}" value="${esc(r.name || '')}"></div>
      <div><label>Source Mod</label><input type="text" list="dl-wmods" data-wfield="source_mod" data-wtype="${type}" value="${esc(r.source_mod || '')}"></div>
      <div><label>Categories (tool / bow / arrow / armor / universal, comma-separated)</label><input type="text" data-wfield="categories" data-wtype="${type}" value="${esc(cats)}"></div>
    </div>
    <label style="font-size:12px;color:var(--muted)">Description</label>
    <textarea data-wfield="desc" data-wtype="${type}" style="min-height:90px">${esc(r.desc || '')}</textarea>`;
  if (type === 'reinf'){
    const items = r.items || [];
    html += `<label style="font-size:12px;color:var(--muted);display:block;margin-top:8px">Required Items</label>
      ${items.map((it, i) => `<div class="stat-row"><input type="text" value="${esc(it)}" data-ritem="${i}"><button class="x" data-act="del-ritem" data-i="${i}">×</button></div>`).join('')}
      <button class="btn small" data-act="add-ritem">+ items</button>`;
  }
  html += `<div class="row" style="margin-top:8px"><button class="btn small danger" data-act="del-word" data-wtype="${type}">Delete</button></div></div>`;
  return html;
}
function traitDetail(t){
  const use = idx.traitUsage.get(t.id) || [], key = 'trait:' + t.id;
  let html = wordHead(t, 'trait');
  if (state.ui.edit) html += wordEdit(t, 'trait');
  if (t.desc) html += `<div class="desc">${esc(t.desc)}</div>`;
  html += renderBlocks(key, state.ui.edit) + renderBlockAdd(key);
  const byPart = new Map();
  use.forEach(u => { if (!byPart.has(u.part)) byPart.set(u.part, []); byPart.get(u.part).push(u.mat); });
  const uk = 'usage:' + t.id;
  html += secTitle('Materials with This Trait', uk);
  if (isCollapsed(uk)) return html;
  if (!use.length) html += '<div class="empty">None</div>';
  else for (const p of sortParts([...byPart.keys()])){
    html += `<div style="margin-bottom:10px"><div class="muted" style="font-size:12px;margin-bottom:4px">${esc(partName(p))} <code>${esc(p)}</code></div>
      <div class="chips">${byPart.get(p).map(id => { const m = idx.matById.get(id);
        return `<span class="chip" data-act="mat" data-id="${esc(id)}">${texImg(id, 'mini')}${esc(m ? (m.name || id) : id)}</span>`; }).join('')}</div></div>`;
  }
  return html;
}
function reinfDetail(r){
  const key = 'reinf:' + r.id, items = r.items || [];
  let html = wordHead(r, 'reinf');
  if (state.ui.edit) html += wordEdit(r, 'reinf');
  if (r.desc) html += `<div class="desc">${esc(r.desc)}</div>`;
  html += renderBlocks(key, state.ui.edit) + renderBlockAdd(key);
  html += secTitle('Required Items', 'items:' + r.id);
  if (isCollapsed('items:' + r.id)) return html;
  if (!items.length) html += '<div class="empty">None</div>';
  else html += '<div class="items-grid">' + items.map(it => `<div class="item-card">${itemImg(it)}<div><b>${esc(itemName(it))}</b><code>${esc(it)}</code></div></div>`).join('') + '</div>';
  return html;
}

/* ============ 12. Overview / Manual / Table ============ */
function overview(){
  if (!state.materials.length && !state.traits.length && !state.reinforcements.length && !Object.keys(state.textures).length) return '';
  const mods = new Map(), parts = new Map();
  state.materials.forEach(m => mods.set(m.source_mod || '', (mods.get(m.source_mod || '') || 0) + 1));
  state.materials.forEach(m => partUnion(m).forEach(p => parts.set(p, (parts.get(p) || 0) + 1)));
  const maxMod = Math.max(1, ...mods.values()), maxPart = Math.max(1, ...parts.values());
  const unused = state.traits.filter(t => !usedCount(t.id)).length;
  return `<div class="overview">
    <div class="ov"><b>${state.materials.length}</b><span>Materials</span></div>
    <div class="ov"><b>${state.traits.length}</b><span>Traits (${unused} unused)</span></div>
    <div class="ov"><b>${state.reinforcements.length}</b><span>Reinforcements</span></div>
    <div class="ov"><b>${Object.keys(state.textures).length}</b><span>Texture</span></div>
    <div class="ov"><b>${idx.partsAll.length}</b><span>Part Types</span></div></div>
  <div class="section-title">Source Mod</div>
  ${[...mods.keys()].sort((a, b) => modRank(a) - modRank(b)).map(k => `<div class="bar"><span class="n" title="${esc(k)}">${esc(modName(k))}</span><span class="t"><i style="width:${mods.get(k) / maxMod * 100}%"></i></span><span class="muted">${mods.get(k)}</span></div>`).join('') || '<div class="muted">—</div>'}
  <div class="section-title">Part Coverage</div>
  ${sortParts([...parts.keys()]).map(p => `<div class="bar"><span class="n">${esc(partName(p))}</span><span class="t"><i style="width:${parts.get(p) / maxPart * 100}%"></i></span><span class="muted">${parts.get(p)}</span></div>`).join('') || '<div class="muted">—</div>'}
  ${modBars('Traits by Mod', state.traits)}${modBars('Reinforcements by Mod', state.reinforcements)}`;
}
function modBars(title, list){
  if (!list.length) return '';
  const m = new Map();
  list.forEach(r => m.set(r.source_mod || '', (m.get(r.source_mod || '') || 0) + 1));
  const max = Math.max(1, ...m.values());
  return `<div class="section-title">${esc(title)}</div>` +
    [...m.keys()].sort((a, b) => modRank(a) - modRank(b) || zh.compare(a, b))
      .map(k => `<div class="bar"><span class="n" title="${esc(k)}">${esc(modName(k))}</span><span class="t"><i style="width:${m.get(k) / max * 100}%"></i></span><span class="muted">${m.get(k)}</span></div>`).join('');
}
function manualView(){
  const list = state.materials.slice().sort(sortMats);
  if (!list.length) return '<div class="empty">No data</div>';
  return `<div class="toolbar"><span class="muted">${list.length} materials</span></div>` +
    list.map(m => `<section class="manual-sec" id="sec-${esc(m.id)}">
      <div class="row" style="justify-content:flex-end;margin-bottom:-18px;position:relative">
        ${state.ui.edit ? `<button class="btn small" data-act="edit-mat" data-id="${esc(m.id)}">Edit</button>` : ''}
        <button class="btn small" data-act="mat" data-id="${esc(m.id)}">Details</button></div>
      ${materialDetail(m)}</section>`).join('');
}
function tableView(){
  const ui = state.ui, res = hasActiveSearch() ? runSearch().map(r => r.rec) : state.materials.slice().sort(sortMats);
  const part = ui.table.part || (ui.conds[0] && ui.conds[0].part) || idx.partsAll[0] || '';
  const labelSet = new Set();
  res.forEach(m => (((m.stats || {})[part] || {}).localized_info || []).forEach(l => labelSet.add(parseStat(l).label)));
  const labels = [...labelSet].sort(zh.compare);
  const dir = ui.table.dir === 'asc' ? 1 : -1, sl = ui.table.sortLabel;
  const rows = res.map(m => ({ m, vals: labels.map(l => {
    const arr = (((m.stats || {})[part] || {}).localized_info) || [];
    const line = arr.find(x => parseStat(x).label === l);
    return line ? parseStat(line) : null; }) }));
  if (sl) rows.sort((a, b) => {
    const x = a.vals[labels.indexOf(sl)], y = b.vals[labels.indexOf(sl)];
    if (!x && !y) return 0; if (!x) return 1; if (!y) return -1;
    if (x.num !== null && y.num !== null) return (x.num - y.num) * dir;
    return zh.compare(x.valueText, y.valueText) * dir;
  });
  let html = `<div class="toolbar"><button class="btn small" data-act="view-detail">← Back</button>
    <span class="muted">Parts</span>
    <select data-field="table-part" style="width:auto">${idx.partsAll.map(p => `<option value="${esc(p)}"${p === part ? ' selected' : ''}>${esc(partName(p))} (${esc(p)})</option>`).join('')}</select>
    <span class="muted">${res.length} materials</span></div>`;
  html += '<table><thead><tr><th>Materials</th>' + labels.map(l => `<th data-act="table-sort" data-label="${esc(l)}">${esc(l)}${sl === l ? ` <span class="dir">${ui.table.dir === 'asc' ? '▲' : '▼'}</span>` : ''}</th>`).join('') + '<th>ThisPart Traits</th></tr></thead><tbody>';
  html += rows.map(({ m, vals }) => `<tr class="click" data-act="mat" data-id="${esc(m.id)}">
    <td><div class="td-mat">${texImg(m.id)}<span${matColor(m)}>${esc(m.name || m.id)}</span><code class="muted">${esc(m.id)}</code></div></td>
    ${vals.map(v => `<td class="num">${v ? esc(v.valueText) : '<span class="muted">—</span>'}</td>`).join('')}
    <td>${((m.traits || {})[part] || []).map(t => traitChip(t)).join(' ') || '<span class="muted">—</span>'}</td></tr>`).join('');
  html += '</tbody></table>';
  return html;
}

/* ============ 13. Main Render ============ */
function renderMain(){
  const main = $('#main'), ui = state.ui, keep = main.scrollTop;
  let html = `<div class="toolbar">
    <span class="seg"><button class="${ui.view === 'detail' ? 'on' : ''}" data-act="view" data-v="detail">Details</button>
      <button class="${ui.view === 'manual' ? 'on' : ''}" data-act="view" data-v="manual">Manual View</button>
      <button class="${ui.view === 'table' ? 'on' : ''}" data-act="view" data-v="table">Compare Table</button></span>
    <span class="spacer"></span>
    <button class="btn small" data-act="home">Overview</button></div>`;
  const sel = ui.selected;
  if (ui.view === 'table') html += tableView();
  else if (ui.view === 'manual') html += manualView();
  else if (sel && sel.type === 'material' && idx.matById.has(sel.id)){
    const m = idx.matById.get(sel.id);
    html += ui.edit ? materialEdit(m) : materialDetail(m, { hl: hlLabelsFor(m) });
  } else if (sel && sel.type === 'trait' && idx.traitById.has(sel.id)) html += traitDetail(idx.traitById.get(sel.id));
  else if (sel && sel.type === 'reinf' && idx.reinfById.has(sel.id)) html += reinfDetail(idx.reinfById.get(sel.id));
  else html += overview();
  main.innerHTML = html;
  main.scrollTop = keep;
  if (ui.scrollTo){ const el = document.getElementById('sec-' + ui.scrollTo); if (el) el.scrollIntoView({ block: 'start' }); ui.scrollTo = null; }
  $('#stat-line').textContent = `Materials ${state.materials.length} · Traits ${state.traits.length} · Reinforcements ${state.reinforcements.length} · Texture ${Object.keys(state.textures).length}`;
  $('#btn-edit').classList.toggle('on', ui.edit);
  document.body.classList.toggle('editing', ui.edit);
}
function renderAll(){ rebuild(); renderSidebar(); renderMain(); }

/* ============ 14. Toast / Modal ============ */
let toastTimer = null;
function toast(msg){ const t = $('#toast'); t.textContent = msg; t.classList.add('show'); clearTimeout(toastTimer); toastTimer = setTimeout(() => t.classList.remove('show'), 2200); }
function modal(title, body, acts){
  $('#modal-root').innerHTML = `<div class="modal-bg" data-act="modal-bg"><div class="modal"><h2>${esc(title)}</h2><p>${esc(body)}</p>
    <div class="acts">${acts.map((a, i) => `<button class="btn ${a.cls || ''}" data-act="modal-btn" data-i="${i}">${esc(a.label)}</button>`).join('')}</div></div></div>`;
  window.__modalActs = acts;
}
const closeModal = () => { $('#modal-root').innerHTML = ''; window.__modalActs = null; window.__imp = null; };
function setTheme(v){
  document.documentElement.setAttribute('data-theme', v); lsSet(TKEY, v);
  document.querySelectorAll('#theme-seg button').forEach(b => b.classList.toggle('on', b.dataset.v === v));
}

/* ============ 15. Import ============ */
const FIELDS = {
  materials: [['name', 'Name'], ['source_mod', 'Source Mod'], ['properties', 'Properties'], ['stats', 'Part Stats'], ['traits', 'Part Traits']],
  traits: [['name', 'Name'], ['source_mod', 'Source Mod'], ['desc', 'Description'], ['categories', 'Category']],
  reinforcements: [['name', 'Name'], ['source_mod', 'Source Mod'], ['desc', 'Description'], ['categories', 'Category'], ['items', 'Required Items']]
};
const KIND_LABEL = { materials: 'Materials', traits: 'Traits', reinforcements: 'Reinforcements' };
const KIND_KEY = { materials: 'materials', traits: 'traits', reinforcements: 'reinforcements' };
function pickArrayFor(kind, raw){
  const k = KIND_KEY[kind];
  if (Array.isArray(raw)) return raw;
  if (raw && Array.isArray(raw[k])) return raw[k];
  if (raw && raw.id) return [raw];
  return [];
}
function openImport(kind, raw, fileName, next){
  const arr = pickArrayFor(kind, raw);
  if (!arr.length){ toast('Unrecognized ' + KIND_LABEL[kind] + ' data'); return; }
  const f = filterByLists(arr, 'import');
  window.__imp = {
    kind, fileName, next, mode: 'merge', q: '',
    fields: Object.fromEntries(FIELDS[kind].map(([k]) => [k, true])),
    items: f.kept.map(rec => ({ rec, on: true })), dropped: f.dropped
  };
  renderImportModal();
}
function renderImportModal(){
  const imp = window.__imp; if (!imp) return;
  const q = imp.q.trim().toLowerCase();
  const rows = imp.items.map((it, i) => ({ it, i })).filter(({ it }) => !q || (it.rec.id + ' ' + (it.rec.name || '')).toLowerCase().includes(q));
  const onCount = imp.items.filter(i => i.on).length;
  $('#modal-root').innerHTML = `<div class="modal-bg" data-act="modal-bg"><div class="modal">
    <h2>Import ${KIND_LABEL[imp.kind]} · ${esc(imp.fileName)}</h2>
    <p>${imp.items.length} records${imp.dropped ? ` (${imp.dropped} filtered by lists)` : ''}. ${onCount} selected.</p>
    <div class="line"><span class="lbl">Mode</span>
      <span class="seg"><button class="${imp.mode === 'merge' ? 'on' : ''}" data-act="imp-mode" data-v="merge">Merge (overwrite by ID)</button>
        <button class="${imp.mode === 'replace' ? 'on' : ''}" data-act="imp-mode" data-v="replace">Replace All</button></span></div>
    <div class="line"><span class="lbl">Fields to Keep</span>
      ${FIELDS[imp.kind].map(([k, n]) => `<label class="row" style="gap:4px;cursor:pointer"><input type="checkbox" data-impf="${k}" ${imp.fields[k] ? 'checked' : ''}>${n}</label>`).join('')}
      <span class="muted" style="font-size:12px">Unchecked fields keep their current value</span></div>
    <div class="line"><input type="text" data-impq value="${esc(imp.q)}" style="width:200px" placeholder="Filter ID / Name">
      <button class="btn small" data-act="imp-sel" data-v="all">All</button>
      <button class="btn small" data-act="imp-sel" data-v="none">None</button>
      <button class="btn small" data-act="imp-sel" data-v="invert">Invert</button>
      <button class="btn small" data-act="imp-sel" data-v="shown">Select Shown</button></div>
    <div class="imp-list">${rows.length ? rows.map(({ it, i }) => `<label class="imp-row">
      <input type="checkbox" data-impi="${i}" ${it.on ? 'checked' : ''}>
      ${imp.kind === 'materials' ? texImg(it.rec.id) : '<span class="ph">✦</span>'}
      <span>${esc(it.rec.name || it.rec.id)}</span><span class="id">${esc(it.rec.id)}</span></label>`).join('') : '<div class="empty">No results</div>'}</div>
    <div class="acts"><button class="btn" data-act="imp-cancel">Cancel</button>
      <button class="btn on" data-act="imp-ok">Import Selected (${onCount})</button></div></div></div>`;
}
function mergeRec(old, r, fields, kind){
  const out = { ...old, id: r.id };
  const known = new Set(FIELDS[kind].map(([k]) => k));
  for (const [k] of FIELDS[kind]) if (fields[k] && r[k] !== undefined) out[k] = r[k];
  for (const k of Object.keys(r)) if (!(k in out) && k !== 'id' && !(known.has(k) && !fields[k])) out[k] = r[k];
  return out;
}
function projectRec(r, fields, kind){
  const out = { id: r.id };
  const known = new Set(FIELDS[kind].map(([k]) => k));
  for (const [k] of FIELDS[kind]) if (fields[k] && r[k] !== undefined) out[k] = r[k];
  for (const k of Object.keys(r)) if (!(k in out) && k !== 'id' && !(known.has(k) && !fields[k])) out[k] = r[k];
  return out;
}
function envelopeOf(raw, key){
  if (raw && !Array.isArray(raw) && typeof raw === 'object'){
    const o = { ...raw }; delete o[key]; if (key === 'traits') delete o.reinforcements; return o;
  }
  return {};
}
function doImport(){
  const imp = window.__imp; if (!imp) return;
  const key = KIND_KEY[imp.kind], chosen = imp.items.filter(i => i.on).map(i => i.rec);
  if (imp.mode === 'replace') state[key] = chosen.map(r => projectRec(r, imp.fields, imp.kind));
  else {
    const map = new Map(state[key].map(o => [o.id, o]));
    for (const r of chosen){ const old = map.get(r.id); map.set(r.id, old ? mergeRec(old, r, imp.fields, imp.kind) : projectRec(r, imp.fields, imp.kind)); }
    state[key] = [...map.values()];
  }
  if (imp.kind === 'materials') state.env.materials = envelopeOf(rawCache.materials, 'materials');
  if (imp.kind === 'traits' || imp.kind === 'reinforcements'){
    const env = envelopeOf(rawCache.traits, 'traits');
    if (Object.keys(env).length) state.env.traits = env;
  }
  const n = chosen.length, next = imp.next;
  closeModal(); state.ui.selected = null; state.ui.view = 'detail';
  rebuild(); save(); renderAll(); toast(`Imported ${n} ${KIND_LABEL[imp.kind]}`);
  if (next) next();
}
function parseItemNames(text){
  const out = {};
  text.split(/\r?\n/).forEach(line => {
    const s = line.trim(); if (!s || s.startsWith('#')) return;
    const i = s.indexOf('='); if (i < 0) return;
    out[s.slice(0, i).trim()] = s.slice(i + 1).trim();
  });
  return out;
}
/* tic_materials.json compatibility：dumper the dumper exports traits traits as a flat trait ID array，
   per-part mapping in trait_groups（{ Parts: [TraitsID...] }）in；
   the manual internally uses traits = { Parts: [TraitsID...] }，normalized on import */
function normalizeMatTraits(m){
  if (!m || typeof m !== 'object' || !Array.isArray(m.traits)) return m;
  const tg = (m.trait_groups && typeof m.trait_groups === 'object' && !Array.isArray(m.trait_groups)) ? m.trait_groups : {};
  const out = {};
  for (const [p, arr] of Object.entries(tg)) if (Array.isArray(arr) && arr.length) out[p] = arr.slice();
  m.traits = out;
  delete m.trait_groups;
  return m;
}
async function handleFiles(files){
  const imgs = [], jsons = [], txts = [];
  for (const f of files){
    if (f.type.startsWith('image/') || /\.(png|gif|jpe?g|webp|bmp|svg)$/i.test(f.name)) imgs.push(f);
    else if (/\.json$/i.test(f.name)) jsons.push(f);
    else if (/\.txt$/i.test(f.name)) txts.push(f);
  }
  let nImg = 0;
  for (const f of imgs){
    const key = f.name.replace(/\.[^.]+$/, '');
    state.textures[key] = await new Promise(res => { const r = new FileReader(); r.onload = () => res(r.result); r.readAsDataURL(f); });
    nImg++;
  }
  if (nImg){ save(); renderAll(); toast(`Imported ${nImg} textures`); }
  for (const f of txts){
    const map = parseItemNames(await f.text());
    if (!Object.keys(map).length){ toast('No item names recognized'); continue; }
    Object.assign(state.itemNames, map); save(); renderAll(); toast(`Imported ${Object.keys(map).length} item names`);
  }
  for (const f of jsons){
    let raw;
    try { raw = JSON.parse(await f.text()); } catch (e) { toast('Parse failed: ' + f.name); continue; }
    if (raw && raw.extras && typeof raw.extras === 'object'){ state.extras = { ...state.extras, ...raw.extras }; save(); renderAll(); toast('Imported extra content'); continue; }
    if (raw && Array.isArray(raw.materials)) raw.materials.forEach(normalizeMatTraits);
    else if (Array.isArray(raw)) raw.forEach(normalizeMatTraits);
    else if (raw && raw.id) normalizeMatTraits(raw);
    const chain = [];
    if (raw && Array.isArray(raw.materials)) chain.push('materials');
    if (raw && Array.isArray(raw.traits)) chain.push('traits');
    if (raw && Array.isArray(raw.reinforcements)) chain.push('reinforcements');
    if (!chain.length && Array.isArray(raw) && raw.length){
      const s = raw[0];
      chain.push(s && (s.stats || s.properties || s.traits) ? 'materials' : (s && Array.isArray(s.items) ? 'reinforcements' : 'traits'));
    }
    if (!chain.length && raw && raw.id) chain.push(raw.items ? 'reinforcements' : (raw.stats || raw.properties ? 'materials' : 'traits'));
    if (!chain.length){ toast('Unrecognized: ' + f.name); continue; }
    rawCache.materials = raw; rawCache.traits = raw;
    const run = i => { if (i < chain.length) openImport(chain[i], raw, f.name, () => run(i + 1)); };
    run(0);
  }
}

/* ============ 16. Lists / Clear ============ */
function openLists(){
  const L = state.lists;
  $('#modal-root').innerHTML = `<div class="modal-bg" data-act="modal-bg"><div class="modal">
    <h2>Allow / Deny Lists</h2><p>One entry per line; matches ID or name, supports * wildcards.</p>
    <div class="cols2">
      <div><label>Allowlist (keep only these)</label><textarea id="list-white" style="min-height:170px">${esc(L.white.join('\n'))}</textarea></div>
      <div><label>Denylist (exclude these)</label><textarea id="list-black" style="min-height:170px">${esc(L.black.join('\n'))}</textarea></div>
    </div>
    <div class="line"><label class="row" style="gap:4px;cursor:pointer"><input type="checkbox" id="list-imp" ${L.onImport ? 'checked' : ''}>Apply on import</label>
      <label class="row" style="gap:4px;cursor:pointer"><input type="checkbox" id="list-exp" ${L.onExport ? 'checked' : ''}>Apply on export</label></div>
    <div class="acts"><button class="btn danger" data-act="lists-clear">Clear Lists</button>
      <button class="btn" data-act="modal-close">Cancel</button>
      <button class="btn on" data-act="lists-save">Save</button></div></div></div>`;
}
function saveLists(){
  const sp = t => t.split(/\r?\n/).map(s => s.trim()).filter(Boolean);
  state.lists = { white: sp($('#list-white').value), black: sp($('#list-black').value), onImport: $('#list-imp').checked, onExport: $('#list-exp').checked };
  closeModal(); save(); toast('Lists saved');
}
function openClear(){
  const opt = [['materials', 'Materials JSON'], ['traits', 'Traits JSON'], ['reinforcements', 'Reinforcements JSON'], ['itemNames', 'Item Names'], ['textures', 'Texture'], ['extras', 'Extras'], ['lists', 'Allow / Deny Lists']];
  const def = new Set(['materials', 'traits', 'reinforcements', 'itemNames']);
  $('#modal-root').innerHTML = `<div class="modal-bg" data-act="modal-bg"><div class="modal">
    <h2>Clear Data</h2><p>Select what to clear。</p>
    <div class="line">${opt.map(([k, n]) => `<label class="row" style="gap:4px;cursor:pointer"><input type="checkbox" data-clr="${k}" ${def.has(k) ? 'checked' : ''}>${n}</label>`).join('')}</div>
    <div class="acts"><button class="btn" data-act="modal-close">Cancel</button>
      <button class="btn danger" data-act="clear-ok">Clear Selected</button></div></div></div>`;
}
function doClear(){
  const keys = [...document.querySelectorAll('[data-clr]:checked')].map(el => el.dataset.clr);
  const empty = { materials: [], traits: [], reinforcements: [], itemNames: {}, textures: {}, extras: {}, lists: { white: [], black: [], onImport: true, onExport: false } };
  keys.forEach(k => { state[k] = empty[k]; });
  if (keys.includes('materials')) state.env.materials = {};
  if (keys.includes('traits') || keys.includes('reinforcements')) state.env.traits = {};
  state.ui.selected = null; state.ui.view = 'detail';
  closeModal(); rebuild(); save(); renderAll(); toast('Cleared');
}

/* ============ 17. Export ============ */
function download(name, text, mime){
  const a = document.createElement('a');
  a.href = URL.createObjectURL(new Blob([text], { type: mime || 'application/json;charset=utf-8' }));
  a.download = name; document.body.appendChild(a); a.click(); a.remove();
  setTimeout(() => URL.revokeObjectURL(a.href), 3000);
}
function exportJson(kind){
  if (kind === 'materials'){
    const env = { ...(state.env.materials || {}) };
    env.generator = env.generator || 'exporttic';
    env.exported_at = new Date().toISOString().replace('T', ' ').slice(0, 19);
    const arr = filterByLists(state.materials, 'export').kept;
    env.material_count = arr.length; env.materials = arr;
    download('tic_materials.json', JSON.stringify(env, null, 2));
  } else if (kind === 'traits'){
    const env = { ...(state.env.traits || {}) };
    env.generator = env.generator || 'exporttic';
    env.exported_at = new Date().toISOString().replace('T', ' ').slice(0, 19);
    const t = filterByLists(state.traits, 'export').kept, r = filterByLists(state.reinforcements, 'export').kept;
    env.trait_count = t.length; env.traits = t;
    env.reinforcement_count = r.length; env.reinforcements = r;
    download('tic_traits.json', JSON.stringify(env, null, 2));
  } else if (kind === 'itemnames'){
    const txt = Object.entries(state.itemNames).map(([k, v]) => `${k} = ${v}`).join('\n');
    download('tic_reinforcement_items.txt', txt, 'text/plain;charset=utf-8');
  } else if (kind === 'extras'){
    download('tic_extras.json', JSON.stringify({ generator: 'exporttic', exported_at: new Date().toISOString().replace('T', ' ').slice(0, 19), extras: state.extras }, null, 2));
  } else if (kind === 'stats'){
    const countBy = (arr, keyFn) => {
      const m = new Map();
      for (const r of arr) for (const k of keyFn(r)) m.set(k, (m.get(k) || 0) + 1);
      return Object.fromEntries([...m.entries()].sort((a, b) => zh.compare(String(a[0]), String(b[0]))));
    };
    const mats = state.materials, traits = state.traits, reinfs = state.reinforcements;
    const refs = new Map();
    for (const m of mats) for (const arr of Object.values(m.traits || {})) for (const t of arr || []) refs.set(t, (refs.get(t) || 0) + 1);
    const partCounts = new Map();
    for (const m of mats) for (const p of partUnion(m)) partCounts.set(p, (partCounts.get(p) || 0) + 1);
    const catCount = list => countBy(list, r => catsOf(r));
    const stats = {
      generator: 'exporttic',
      exported_at: new Date().toISOString().replace('T', ' ').slice(0, 19),
      counts: {
        materials: mats.length, traits: traits.length, reinforcements: reinfs.length,
        textures: Object.keys(state.textures).length, item_names: Object.keys(state.itemNames).length,
        part_types: idx.partsAll.length, extra_blocks: Object.values(state.extras).reduce((n, a) => n + (Array.isArray(a) ? a.length : 0), 0)
      },
      materials: {
        craftable: mats.filter(m => (m.properties || {}).craftable).length,
        castable: mats.filter(m => (m.properties || {}).castable).length,
        by_source_mod: countBy(mats, m => [m.source_mod || '']),
        by_part: Object.fromEntries([...partCounts.entries()].sort((a, b) => partRank(a[0]) - partRank(b[0]) || zh.compare(a[0], b[0])))
      },
      traits: {
        used: traits.filter(t => usedCount(t.id)).length,
        unused: traits.filter(t => !usedCount(t.id)).length,
        by_source_mod: countBy(traits, t => [t.source_mod || '']),
        by_category: catCount(traits),
        references: Object.fromEntries([...refs.entries()].sort((a, b) => zh.compare(String(a[0]), String(b[0]))))
      },
      reinforcements: {
        items: reinfs.reduce((n, r) => n + (r.items || []).length, 0),
        by_source_mod: countBy(reinfs, r => [r.source_mod || '']),
        by_category: catCount(reinfs)
      }
    };
    download('tic_stats.json', JSON.stringify(stats, null, 2));
  }
  toast('Exported');
}
function exportManual(){
  const data = {
    version: 2, env: state.env, materials: state.materials, traits: state.traits,
    reinforcements: state.reinforcements, itemNames: state.itemNames, textures: state.textures, extras: state.extras
  };
  const json = JSON.stringify(data).replace(/</g, '\\u003c');
  if (!EMBED_RE.test(TEMPLATE_HTML)){ toast('Export failed'); return; }
  const out = TEMPLATE_HTML.replace(EMBED_RE, (all, open) => open + json + '<\/script>');
  download('Tinkers Material Manual.html', out, 'text/html;charset=utf-8');
  toast('Exported standalone manual HTML');
}

/* ============ 18. Mind Map Parsing（.xmind / .mm） ============ */
async function inflateRaw(u8){
  const stream = new Blob([u8]).stream().pipeThrough(new DecompressionStream('deflate-raw'));
  return new Uint8Array(await new Response(stream).arrayBuffer());
}
async function unzip(buf){
  const dv = new DataView(buf.buffer, buf.byteOffset, buf.byteLength);
  let eocd = -1;
  for (let i = buf.length - 22; i >= Math.max(0, buf.length - 65557); i--){ if (dv.getUint32(i, true) === 0x06054b50){ eocd = i; break; } }
  if (eocd < 0) throw new Error('Not a valid xmind/zip');
  const total = dv.getUint16(eocd + 10, true);
  let off = dv.getUint32(eocd + 16, true);
  const out = new Map();
  for (let n = 0; n < total; n++){
    if (dv.getUint32(off, true) !== 0x02014b50) break;
    const method = dv.getUint16(off + 10, true), csize = dv.getUint32(off + 20, true);
    const nlen = dv.getUint16(off + 28, true), elen = dv.getUint16(off + 30, true), clen = dv.getUint16(off + 32, true);
    const lho = dv.getUint32(off + 42, true);
    const name = new TextDecoder().decode(buf.subarray(off + 46, off + 46 + nlen));
    const lnlen = dv.getUint16(lho + 26, true), lelen = dv.getUint16(lho + 28, true);
    out.set(name, { method, data: buf.subarray(lho + 30 + lnlen + lelen, lho + 30 + lnlen + lelen + csize) });
    off += 46 + nlen + elen + clen;
  }
  return out;
}
async function zipText(entries, names){
  for (const nm of names){
    const e = entries.get(nm); if (!e) continue;
    const u8 = e.method === 0 ? e.data : await inflateRaw(e.data);
    return new TextDecoder('utf-8').decode(u8);
  }
  return null;
}
const xmindTopic = t => ({ title: t.title || '', children: (((t.children || {}).attached) || []).map(xmindTopic) });
function xmlTopic(el){
  if (!el) return { title: '', children: [] };
  const t = el.querySelector(':scope > title');
  const kids = [...el.querySelectorAll(':scope > children > topics > topic')];
  return { title: t ? t.textContent : (el.getAttribute('TEXT') || el.getAttribute('text') || ''), children: kids.map(xmlTopic) };
}
function mmNode(el){
  return { title: el.getAttribute('TEXT') || el.getAttribute('text') || '', children: [...el.children].filter(c => c.tagName.toLowerCase() === 'node').map(mmNode) };
}
async function parseMindMap(file){
  const buf = new Uint8Array(await file.arrayBuffer());
  const name = file.name.toLowerCase();
  const isZip = buf[0] === 0x50 && buf[1] === 0x4b;
  if (name.endsWith('.xmind') || isZip){
    const entries = await unzip(buf);
    const txt = await zipText(entries, ['content.json', 'Content.json']);
    if (txt){
      const j = JSON.parse(txt);
      const sheets = Array.isArray(j) ? j : (j.sheets || [j]);
      return { kind: 'xmind', roots: sheets.map(s => xmindTopic(s.rootTopic || s)) };
    }
    const xml = await zipText(entries, ['content.xml', 'Content.xml']);
    if (xml) return { kind: 'xmind', roots: [xmlTopic(new DOMParser().parseFromString(xml, 'text/xml').querySelector('topic'))] };
    throw new Error('No content.json / content.xml in xmind');
  }
  const doc = new DOMParser().parseFromString(new TextDecoder('utf-8').decode(buf), 'text/xml');
  const root = doc.querySelector('node');
  if (!root) throw new Error('Unrecognized map format');
  return { kind: 'mm', roots: [mmNode(root)] };
}

/* ============ 19. Interactions ============ */
function selectMat(id, fromList){
  state.ui.selected = { type: 'material', id };
  if (state.ui.view === 'manual') state.ui.scrollTo = id;
  else if (state.ui.view === 'table' && fromList) state.ui.view = 'detail';
  if (state.ui.view !== 'manual') $('#main').scrollTop = 0;
  renderSidebar(); renderMain();
}
function selectWord(type, id){
  state.ui.selected = { type, id }; state.ui.view = 'detail';
  $('#main').scrollTop = 0; renderSidebar(); renderMain();
}
const wordList = type => type === 'trait' ? state.traits : state.reinforcements;
function newWord(type){
  const base = type === 'trait' ? 'new_trait_' : 'new_reinf_';
  let n = 1; while ((type === 'trait' ? idx.traitById : idx.reinfById).has(base + n)) n++;
  const rec = type === 'trait' ? { id: base + n, name: 'New Trait ' + n, desc: '' } : { id: base + n, name: 'New Reinforcement ' + n, desc: '', items: [] };
  wordList(type).push(rec); state.ui.edit = true; rebuild(); save(); selectWord(type, rec.id);
}
function newMaterial(){
  let n = 1; while (idx.matById.has('new_material_' + n)) n++;
  const m = { id: 'new_material_' + n, name: 'New Material ' + n, source_mod: 'tconstruct',
    properties: { craftable: true, castable: false, text_color: -1, representative_item: '' }, stats: {}, traits: {} };
  state.materials.push(m); state.ui.edit = true; rebuild(); save(); selectMat(m.id);
}
function ensurePart(m, p){ if (!m.stats) m.stats = {}; if (!m.traits) m.traits = {}; if (!m.stats[p]) m.stats[p] = { localized_info: [] }; if (!m.traits[p]) m.traits[p] = []; }
function resolveTraitId(text){
  const v = text.trim(); if (!v) return null;
  if (idx.traitById.has(v)) return v;
  const byName = state.traits.find(t => (t.name || '').toLowerCase() === v.toLowerCase());
  return byName ? byName.id : v;
}

document.addEventListener('click', e => {
  const t = e.target.closest('[data-act]');
  document.querySelectorAll('.menu').forEach(m => m.hidden = true);
  if (!t) return;
  const act = t.dataset.act, ui = state.ui, d = t.dataset;
  switch (act){
    case 'tab': ui.tab = d.v; $('#side-body').scrollTop = 0; renderSidebar(); break;
    case 'sort': ui.sort = d.v; renderSidebar(); break;
    case 'grp': ui.dirClosed[d.mod] = !ui.dirClosed[d.mod]; renderSidebar(); break;
    case 'mats-open': ui.matsOpen = !ui.matsOpen; renderSidebar(); break;
    case 'traits-open': ui.traitsOpen = !ui.traitsOpen; renderSidebar(); break;
    case 'reinf-open': ui.reinfOpen = !ui.reinfOpen; renderSidebar(); break;
    case 'mat': selectMat(d.id, true); break;
    case 'trait': selectWord('trait', d.id); break;
    case 'reinf': selectWord('reinf', d.id); break;
    case 'edit-mat': ui.view = 'detail'; selectMat(d.id); break;
    case 'home': ui.selected = null; ui.view = 'detail'; renderSidebar(); renderMain(); break;
    case 'view': ui.view = d.v; $('#main').scrollTop = 0; renderMain(); break;
    case 'view-table': ui.view = 'table'; $('#main').scrollTop = 0; renderMain(); break;
    case 'view-detail': ui.view = 'detail'; renderMain(); break;
    case 'target': ui.target = d.v; ui.kw = ''; ui.searchMod = ''; renderSidebar(); break;
    case 'table-sort': {
      if (ui.table.sortLabel === d.label) ui.table.dir = ui.table.dir === 'asc' ? 'desc' : 'asc';
      else { ui.table.sortLabel = d.label; ui.table.dir = 'desc'; }
      renderMain(); break; }
    case 'edit-toggle': ui.edit = !ui.edit; renderMain(); break;
    case 'sec': toggleCollapse(d.key); renderMain(); break;
    case 'theme': setTheme(d.v); break;
    case 'menu': { const m = $('#menu-' + d.menu); if (m) m.hidden = !m.hidden; break; }
    case 'pick': $('#' + d.target).click(); break;
    case 'export': d.kind === 'manual' ? exportManual() : exportJson(d.kind); break;
    case 'lists': openLists(); break;
    case 'lists-save': saveLists(); break;
    case 'lists-clear': state.lists = { white: [], black: [], onImport: true, onExport: false }; save(); openLists(); break;
    case 'clear': openClear(); break;
    case 'clear-ok': doClear(); break;
    case 'new-material': newMaterial(); break;
    case 'new-trait': newWord('trait'); break;
    case 'new-reinf': newWord('reinf'); break;
    case 'modal-close': closeModal(); break;

    case 'imp-mode': window.__imp.mode = d.v; renderImportModal(); break;
    case 'imp-sel': {
      const imp = window.__imp, q = imp.q.trim().toLowerCase();
      const shown = i => !q || (imp.items[i].rec.id + ' ' + (imp.items[i].rec.name || '')).toLowerCase().includes(q);
      if (d.v === 'all') imp.items.forEach(i => i.on = true);
      else if (d.v === 'none') imp.items.forEach(i => i.on = false);
      else if (d.v === 'invert') imp.items.forEach(i => i.on = !i.on);
      else if (d.v === 'shown') imp.items.forEach((it, i) => { if (shown(i)) it.on = true; });
      renderImportModal(); break; }
    case 'imp-ok': doImport(); break;
    case 'imp-cancel': { const nx = window.__imp && window.__imp.next; closeModal(); if (nx) nx(); break; }

    case 'add-trait-filter': { const id = resolveTraitId(ui.traitQ); if (id && !ui.traitSel.includes(id)) ui.traitSel.push(id); ui.traitQ = ''; renderSidebar(); break; }
    case 'del-trait-filter': ui.traitSel.splice(+d.i, 1); renderSidebar(); break;
    case 'trait-mode': ui.traitMode = d.v; renderSidebar(); break;
    case 'usage-toggle': { const k = d.v === 'unused' ? 'showUnused' : 'showUsed'; ui[k] = !ui[k]; renderSidebar(); break; }
    case 'add-cond': {
      const dr = ui.draft;
      const label = dr.label || (dr.part ? [...(idx.labelsByPart.get(dr.part) || [])][0] : idx.allLabels[0]);
      if (!label){ toast('Select a stat first'); break; }
      if (String(dr.val).trim() === ''){ toast('Enter a value'); break; }
      ui.conds.push({ part: dr.part, label, op: dr.op, val: dr.val, val2: dr.val2 });
      dr.val = ''; dr.val2 = ''; renderSidebar(); break; }
    case 'del-cond': ui.conds.splice(+d.i, 1); renderSidebar(); break;
    case 'cond-mode': ui.condMode = d.v; renderSidebar(); break;
    case 'clear-conds': ui.conds = []; renderSidebar(); break;
    case 'clear-all': ui.kw = ''; ui.traitQ = ''; ui.traitSel = []; ui.conds = []; ui.traitPart = ''; ui.searchCat = ''; ui.searchMod = ''; ui.showUsed = true; ui.showUnused = true; renderSidebar(); break;

    case 'add-stat': {
      const m = idx.matById.get(ui.selected.id); ensurePart(m, d.part);
      m.stats[d.part].localized_info.push('Durability: 0'); rebuild(); save(); renderMain();
      const inputs = document.querySelectorAll(`[data-stat="${CSS.escape(d.part)}"]`);
      if (inputs.length) inputs[inputs.length - 1].focus(); break; }
    case 'del-stat': { const m = idx.matById.get(ui.selected.id); m.stats[d.part].localized_info.splice(+d.i, 1); rebuild(); save(); renderMain(); break; }
    case 'add-trait': {
      const m = idx.matById.get(ui.selected.id);
      const inp = document.querySelector(`[data-draft="trait"][data-part="${CSS.escape(d.part)}"]`);
      const id = resolveTraitId(inp ? inp.value : '');
      if (!id){ toast('Enter a trait ID or name'); break; }
      ensurePart(m, d.part);
      if (!m.traits[d.part].includes(id)) m.traits[d.part].push(id);
      rebuild(); save(); renderMain(); break; }
    case 'del-trait': { const m = idx.matById.get(ui.selected.id); m.traits[d.part].splice(+d.i, 1); rebuild(); save(); renderMain(); break; }
    case 'add-part': {
      const m = idx.matById.get(ui.selected.id);
      const p = ($('#new-part-custom').value || '').trim() || $('#new-part-sel').value;
      if (!p){ toast('Select or enter a part ID'); break; }
      ensurePart(m, p); rebuild(); save(); renderMain(); break; }
    case 'del-part': { const m = idx.matById.get(ui.selected.id); delete m.stats[d.part]; delete m.traits[d.part]; rebuild(); save(); renderMain(); break; }
    case 'apply-raw': {
      const m = idx.matById.get(ui.selected.id);
      try {
        const o = JSON.parse(document.querySelector('[data-mfield="raw"]').value);
        if (!o || typeof o !== 'object' || !o.id) throw new Error('Missing id');
        state.materials[state.materials.indexOf(m)] = o;
        ui.selected = { type: 'material', id: o.id }; rebuild(); save(); renderAll(); toast('Applied JSON');
      } catch (err) { toast('Invalid JSON: ' + err.message); }
      break; }
    case 'del-material': {
      const m = idx.matById.get(ui.selected.id);
      modal('Delete Material', `${m.name || m.id} (${m.id})`, [
        { label: 'Cancel', fn: closeModal },
        { label: 'Delete', cls: 'danger', fn: () => { state.materials = state.materials.filter(x => x !== m); ui.selected = null; closeModal(); rebuild(); save(); renderAll(); toast('Deleted'); } }]);
      break; }
    case 'tex-upload': $('#f-texone').dataset.mat = ui.selected.id; $('#f-texone').click(); break;
    case 'tex-clear': delete state.textures[ui.selected.id]; save(); renderAll(); break;
    case 'del-word': {
      const type = d.wtype, rec = (type === 'trait' ? idx.traitById : idx.reinfById).get(ui.selected.id);
      modal('Delete' + (type === 'trait' ? 'Traits' : 'Reinforcements'), `${rec.name || rec.id}（${rec.id}）`, [
        { label: 'Cancel', fn: closeModal },
        { label: 'Delete', cls: 'danger', fn: () => {
          if (type === 'trait') state.traits = state.traits.filter(x => x !== rec); else state.reinforcements = state.reinforcements.filter(x => x !== rec);
          ui.selected = null; closeModal(); rebuild(); save(); renderAll(); toast('Deleted'); } }]);
      break; }
    case 'add-ritem': { const r = idx.reinfById.get(ui.selected.id); r.items = r.items || []; r.items.push(''); rebuild(); save(); renderMain(); break; }
    case 'del-ritem': { const r = idx.reinfById.get(ui.selected.id); r.items.splice(+d.i, 1); rebuild(); save(); renderMain(); break; }

    case 'blk-add': {
      const key = d.key; if (!state.extras[key]) state.extras[key] = [];
      state.extras[key].push({ id: uid('blk'), type: d.type, title: BLOCK_TYPES[d.type], text: '', image: null, map: null });
      save(); renderMain(); break; }
    case 'blk-del': { state.extras[d.key].splice(+d.i, 1); if (!state.extras[d.key].length) delete state.extras[d.key]; save(); renderMain(); break; }
    case 'blk-move': {
      const arr = state.extras[d.key], i = +d.i, j = i + (+d.d);
      if (j < 0 || j >= arr.length) break;
      [arr[i], arr[j]] = [arr[j], arr[i]]; save(); renderMain(); break; }
    case 'blk-img': $('#f-blkimg').dataset.key = d.key; $('#f-blkimg').dataset.i = d.i; $('#f-blkimg').click(); break;
    case 'blk-map': $('#f-blkmap').dataset.key = d.key; $('#f-blkmap').dataset.i = d.i; $('#f-blkmap').click(); break;
    case 'blk-img-clear': { state.extras[d.key][+d.i].image = null; save(); renderMain(); break; }
    case 'blk-map-clear': { state.extras[d.key][+d.i].map = null; save(); renderMain(); break; }

    case 'modal-bg': if (e.target === t) closeModal(); break;
    case 'modal-btn': { const a = (window.__modalActs || [])[+d.i]; if (a && a.fn) a.fn(); break; }
  }
});

function onField(el){
  const f = el.dataset.field, ui = state.ui;
  switch (f){
    case 'kw': ui.kw = el.value; refreshResults(); return;
    case 'traitQ': ui.traitQ = el.value; return;
    case 'traitPart': ui.traitPart = el.value; renderSidebar(); return;
    case 'd-part': ui.draft.part = el.value; ui.draft.label = ''; renderSidebar(); return;
    case 'd-label': ui.draft.label = el.value; return;
    case 'd-op': ui.draft.op = el.value; renderSidebar(); return;
    case 'd-val': ui.draft.val = el.value; return;
    case 'd-val2': ui.draft.val2 = el.value; return;
    case 'searchCat': ui.searchCat = el.value; refreshResults(); return;
    case 'searchMod': ui.searchMod = el.value; refreshResults(); return;
    case 'dirCat': ui.dirCat = el.value; renderSidebar(); return;
    case 'dirMod': ui.dirMod = el.value; renderSidebar(); return;
    case 'dirMatMod': ui.dirMatMod = el.value; renderSidebar(); return;
    case 'table-part': ui.table.part = el.value; ui.table.sortLabel = ''; renderMain(); return;
  }
}

document.addEventListener('input', e => {
  const el = e.target;
  if (el.dataset.field){ onField(el); return; }
  if (el.dataset.impq !== undefined){
    if (window.__imp){ const v = el.value; window.__imp.q = v; renderImportModal(); const inp = document.querySelector('[data-impq]'); if (inp){ inp.focus(); inp.setSelectionRange(v.length, v.length); } }
    return;
  }
  if (el.dataset.impi !== undefined){
    const imp = window.__imp; if (!imp) return;
    imp.items[+el.dataset.impi].on = el.checked;
    const c = imp.items.filter(i => i.on).length;
    const btn = document.querySelector('[data-act="imp-ok"]'); if (btn) btn.textContent = `ImportSelected（${c}）`;
    const p = document.querySelector('.modal p');
    if (p) p.textContent = `Total ${imp.items.length} records${imp.dropped ? `，another ${imp.dropped} filtered by lists` : ''}。selected ${c} records。`;
    return;
  }
  if (el.dataset.impf){ if (window.__imp) window.__imp.fields[el.dataset.impf] = el.checked; return; }
  if (el.dataset.blkf){
    const b = (state.extras[el.dataset.key] || [])[+el.dataset.i];
    if (b){ b[el.dataset.blkf] = el.value; save(); }
    return;
  }
  if (el.dataset.stat){
    const m = idx.matById.get(state.ui.selected.id);
    m.stats[el.dataset.stat].localized_info[+el.dataset.i] = el.value;
    rebuild(); save(); return;
  }
  if (el.dataset.ritem !== undefined){
    const r = idx.reinfById.get(state.ui.selected.id);
    r.items[+el.dataset.ritem] = el.value; rebuild(); save(); return;
  }
  if (el.dataset.mfield){
    const m = idx.matById.get(state.ui.selected.id), f = el.dataset.mfield;
    if (f === 'raw') return;
    if (f === 'id'){
      const nv = el.value.trim(); if (!nv || nv === m.id) return;
      if (idx.matById.has(nv)){ toast('ID already exists'); el.value = m.id; return; }
      const old = m.id; m.id = nv;
      if (state.textures[old] && !state.textures[nv]){ state.textures[nv] = state.textures[old]; delete state.textures[old]; }
      if (state.extras['material:' + old]){ state.extras['material:' + nv] = state.extras['material:' + old]; delete state.extras['material:' + old]; }
      state.ui.selected = { type: 'material', id: nv }; rebuild(); save(); renderSidebar(); return;
    }
    if (f === 'text_color'){ m.properties = m.properties || {}; m.properties.text_color = hexToInt(el.value); rebuild(); save(); renderSidebar(); return; }
    if (f === 'craftable' || f === 'castable'){ m.properties = m.properties || {}; m.properties[f] = el.checked; rebuild(); save(); return; }
    if (f === 'tex_pick'){ if (el.value){ state.textures[m.id] = state.textures[el.value]; save(); renderAll(); } return; }
    if (f === 'source_mod'){ m.source_mod = el.value.trim(); rebuild(); save(); renderSidebar(); return; }
    if (f === 'name'){ m.name = el.value; rebuild(); save(); renderSidebar(); return; }
    m.properties = m.properties || {}; m.properties[f] = el.value; save(); return;
  }
  if (el.dataset.wfield){
    const type = el.dataset.wtype, f = el.dataset.wfield;
    const rec = (type === 'trait' ? idx.traitById : idx.reinfById).get(state.ui.selected.id);
    if (f === 'id'){
      const nv = el.value.trim(); if (!nv || nv === rec.id) return;
      if ((type === 'trait' ? idx.traitById : idx.reinfById).has(nv)){ toast('ID already exists'); el.value = rec.id; return; }
      const old = rec.id; rec.id = nv;
      if (type === 'trait') state.materials.forEach(m => Object.values(m.traits || {}).forEach(arr => { const i = arr.indexOf(old); if (i >= 0) arr[i] = nv; }));
      if (state.extras[type + ':' + old]){ state.extras[type + ':' + nv] = state.extras[type + ':' + old]; delete state.extras[type + ':' + old]; }
      state.ui.selected = { type, id: nv }; rebuild(); save(); renderSidebar(); return;
    }
    if (f === 'categories'){
      rec.categories = el.value.split(',').map(s => s.trim()).filter(Boolean);
      if (!rec.categories.length) delete rec.categories;
      rebuild(); save(); renderSidebar(); return;
    }
    if (f === 'source_mod'){ rec.source_mod = el.value.trim(); rebuild(); save(); renderSidebar(); return; }
    rec[f] = el.value; rebuild(); save(); if (f === 'name') renderSidebar();
  }
});

document.addEventListener('change', e => {
  const el = e.target;
  if (el.dataset.field){ onField(el); return; }
  if (['f-materials', 'f-traits', 'f-extras', 'f-itemnames', 'f-texdir', 'f-texfiles'].includes(el.id)){
    const files = [...el.files]; el.value = ''; if (files.length) handleFiles(files);
  } else if (el.id === 'f-texone'){
    const f = el.files[0], id = el.dataset.mat; if (!f || !id) return;
    const r = new FileReader();
    r.onload = () => { state.textures[id] = r.result; save(); renderAll(); toast('Texture updated'); };
    r.readAsDataURL(f); el.value = '';
  } else if (el.id === 'f-blkimg'){
    const f = el.files[0], key = el.dataset.key, i = +el.dataset.i; el.value = '';
    if (!f || !state.extras[key] || !state.extras[key][i]) return;
    const r = new FileReader();
    r.onload = () => { state.extras[key][i].image = r.result; save(); renderMain(); };
    r.readAsDataURL(f);
  } else if (el.id === 'f-blkmap'){
    const f = el.files[0], key = el.dataset.key, i = +el.dataset.i; el.value = '';
    if (!f || !state.extras[key] || !state.extras[key][i]) return;
    parseMindMap(f).then(map => { state.extras[key][i].map = map; save(); renderMain(); toast('Map imported'); })
      .catch(err => toast('Map parse failed: ' + err.message));
  }
});

document.addEventListener('keydown', e => {
  if (e.key === 'Escape'){ closeModal(); document.querySelectorAll('.menu').forEach(m => m.hidden = true); }
  const ds = e.target.dataset || {};
  if (e.key === 'Enter' && ds.field === 'traitQ'){ e.preventDefault(); const b = document.querySelector('[data-act="add-trait-filter"]'); if (b) b.click(); }
  if (e.key === 'Enter' && ds.field === 'd-val'){ e.preventDefault(); const b = document.querySelector('[data-act="add-cond"]'); if (b) b.click(); }
  if (e.key === 'Enter' && ds.draft === 'trait'){ e.preventDefault(); const b = e.target.parentElement.querySelector('[data-act="add-trait"]'); if (b) b.click(); }
});

let dragDepth = 0;
window.addEventListener('dragenter', e => { e.preventDefault(); dragDepth++; document.body.classList.add('dragging'); });
window.addEventListener('dragover', e => e.preventDefault());
window.addEventListener('dragleave', () => { dragDepth = Math.max(0, dragDepth - 1); if (!dragDepth) document.body.classList.remove('dragging'); });
window.addEventListener('drop', e => {
  e.preventDefault(); dragDepth = 0; document.body.classList.remove('dragging');
  if (e.dataTransfer && e.dataTransfer.files.length) handleFiles([...e.dataTransfer.files]);
});

/* ============ 20. Boot ============ */
(async function boot(){
  const savedTheme = lsGet(TKEY);
  setTheme(['dark', 'light', 'eye'].includes(savedTheme) ? savedTheme : 'dark');
  const el = $('#embedded-data'); const txt = (el ? el.textContent : '').trim();
  let emb = null;
  if (txt && txt !== 'null'){ try { emb = JSON.parse(txt); } catch (e) { console.warn('Embedded data parse failed', e); } }
  const stamp = emb ? hashStr(txt) : 'empty';
  const saved = await idbGet(SKEY);
  const src = (saved && saved.stamp === stamp && Array.isArray(saved.materials)) ? saved : emb;
  if (src){
    state.stamp = stamp;
    state.env = src.env || { materials: {}, traits: {} };
    state.materials = src.materials || [];
    state.traits = src.traits || [];
    state.reinforcements = src.reinforcements || [];
    state.itemNames = src.itemNames || {};
    state.textures = src.textures || {};
    state.extras = src.extras || {};
    if (src.lists) state.lists = { ...state.lists, ...src.lists };
  }
  renderAll();
})();
