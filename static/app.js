{
'use strict';

// ---------- utilitários ----------
const $ = s => document.querySelector(s);
const vista = $('#vista');
const esc = v => String(v ?? '').replace(/[&<>"']/g, c => ({ '&': '&amp;', '<': '&lt;', '>': '&gt;', '"': '&quot;', "'": '&#39;' }[c]));
const uid = () => Date.now().toString(36) + Math.random().toString(36).slice(2, 8);
const num = v => { if (v === '' || v == null) return null; const n = parseFloat(String(v).replace(',', '.')); return Number.isFinite(n) ? n : null; };
const fmtN = (n, d = 2) => n == null ? '' : (Math.round(n * 10 ** d) / 10 ** d).toLocaleString('pt-PT');
const fmtKg = n => fmtN(n, 1).replace(/ /g, ' ');
const copia = o => JSON.parse(JSON.stringify(o));
const fData = new Intl.DateTimeFormat('pt-PT', { weekday: 'short', day: 'numeric', month: 'short' });
const fDataAno = new Intl.DateTimeFormat('pt-PT', { day: 'numeric', month: 'short', year: 'numeric' });
const fMes = new Intl.DateTimeFormat('pt-PT', { month: 'long', year: 'numeric' });
const fHora = new Intl.DateTimeFormat('pt-PT', { hour: '2-digit', minute: '2-digit' });
const DESCANSOS = [0, 30, 45, 60, 75, 90, 120, 150, 180, 240, 300];
const COLS = { kg: [['kg', 'kg'], ['reps', 'Reps']], reps: [['reps', 'Reps']], tempo: [['seg', 'Seg']], dist: [['km', 'km'], ['min', 'Min']] };
const TIPOS = { kg: 'Peso e repetições', reps: 'Só repetições', tempo: 'Tempo', dist: 'Distância e tempo' };
const NOME_SERIE = { N: 'Normal', A: 'Aquecimento', F: 'Até à falha', D: 'Drop set' };
const CHECK = '<svg viewBox="0 0 24 24" aria-hidden="true"><path d="M5 12.5l4.5 4.5L19 7.5"/></svg>';

function fmtDur(ms) {
  const m = Math.max(0, Math.round(ms / 60000));
  return m < 60 ? `${m} min` : `${Math.floor(m / 60)} h ${String(m % 60).padStart(2, '0')} min`;
}
function fmtRelogio(ms) {
  const s = Math.max(0, Math.floor(ms / 1000)), h = Math.floor(s / 3600), m = Math.floor(s / 60) % 60, ss = String(s % 60).padStart(2, '0');
  return h ? `${h}:${String(m).padStart(2, '0')}:${ss}` : `${m}:${ss}`;
}
const fmtDesc = s => s ? `${Math.floor(s / 60)}:${String(s % 60).padStart(2, '0')}` : 'sem descanso';
function semana(d) { const x = new Date(d); x.setHours(0, 0, 0, 0); x.setDate(x.getDate() - ((x.getDay() + 6) % 7)); return x.getTime(); }

let tAviso;
function aviso(msg) { const a = $('#aviso'); a.textContent = msg; a.classList.add('ver'); clearTimeout(tAviso); tAviso = setTimeout(() => a.classList.remove('ver'), 3200); }

// ---------- estado e servidor ----------
const S = { exercicios: [], rotinas: [], treinos: [], ativo: null };
let edicao = null;   // cópia de um treino passado a ser editado
let rotEd = null;    // cópia de uma rotina a ser editada
let pendente = 0;

async function api(metodo, caminho, corpo) {
  const op = { method: metodo, headers: {} };
  if (corpo !== undefined) { op.headers['Content-Type'] = 'application/json'; op.body = JSON.stringify(corpo); }
  const r = await fetch('/api/' + caminho, op);
  if (r.status === 401) { location.href = '/entrar.html'; throw new Error('sessão expirada'); }
  if (!r.ok) throw new Error((await r.json().catch(() => ({}))).erro || 'erro ' + r.status);
  return r.json();
}
async function guardar(metodo, caminho, corpo) {
  pendente++;
  try { return await api(metodo, caminho, corpo); }
  catch (e) { aviso('Não foi possível guardar: ' + e.message); throw e; }
  finally { pendente--; }
}
let tAtivo;
function guardarAtivo() {
  clearTimeout(tAtivo);
  pendente++;
  tAtivo = setTimeout(() => { pendente--; guardar('PUT', 'ativo', S.ativo).catch(() => {}); }, 500);
}
async function carregar() {
  const d = await api('GET', 'dados');
  S.exercicios = d.exercicios; S.rotinas = d.rotinas; S.ativo = d.ativo;
  S.treinos = d.treinos.sort((a, b) => b.inicio - a.inicio);
  S.rotinas.sort((a, b) => (a.ordem ?? 0) - (b.ordem ?? 0) || a.nome.localeCompare(b.nome));
  mapaEx = null;
}

// ---------- exercícios ----------
let mapaEx = null;
function todosEx() { return BIBLIOTECA.concat(S.exercicios.filter(e => !e.apagado)).sort((a, b) => a.nome.localeCompare(b.nome, 'pt')); }
function ex(id) {
  if (!mapaEx) { mapaEx = new Map(); for (const e of BIBLIOTECA.concat(S.exercicios)) mapaEx.set(e.id, e); }
  return mapaEx.get(id) || { id, nome: 'Exercício removido', grupo: '', equip: '', tipo: 'kg' };
}
function ultimo(exId, antesDe = Infinity, semId) {
  for (const t of S.treinos) {
    if (t.inicio >= antesDe || t.id === semId) continue;
    const e = t.exercicios.find(x => x.exId === exId);
    if (e && e.series.length) return e;
  }
  return null;
}
function vol(tipo, s) { return tipo === 'kg' ? (s.kg || 0) * (s.reps || 0) : 0; }
function e1rm(s) { return s.kg && s.reps ? (s.reps === 1 ? s.kg : s.kg * (1 + s.reps / 30)) : 0; }
function principal(tipo, s) { return tipo === 'kg' ? e1rm(s) : tipo === 'reps' ? (s.reps || 0) : tipo === 'tempo' ? (s.seg || 0) : (s.km || 0); }
function melhorAntes(exId, tipo, antesDe, semId) {
  let m = 0;
  for (const t of S.treinos) {
    if (t.inicio >= antesDe || t.id === semId) continue;
    for (const e of t.exercicios) if (e.exId === exId) for (const s of e.series) if (s.feito !== false && s.tipo !== 'A') m = Math.max(m, principal(tipo, s));
  }
  return m;
}
// índices das séries que batem o recorde, por exercício do treino
function recordes(T) {
  const out = new Map();
  T.exercicios.forEach((e, i) => {
    const tipo = ex(e.exId).tipo;
    let melhor = -1, idx = -1;
    e.series.forEach((s, j) => { if (s.feito && s.tipo !== 'A') { const v = principal(tipo, s); if (v > melhor) { melhor = v; idx = j; } } });
    if (idx < 0 || melhor <= 0) return;
    const antes = melhorAntes(e.exId, tipo, T.inicio, T.id);
    const jaFez = S.treinos.some(t => t.inicio < T.inicio && t.id !== T.id && t.exercicios.some(x => x.exId === e.exId));
    if (jaFez && melhor > antes) out.set(i, idx);
  });
  return out;
}
function textoSerie(tipo, s) {
  if (!s) return '';
  if (tipo === 'kg') return s.kg != null || s.reps != null ? `${fmtKg(s.kg ?? 0)} kg × ${s.reps ?? 0}` : '';
  if (tipo === 'reps') return s.reps != null ? `${s.reps} reps` : '';
  if (tipo === 'tempo') return s.seg != null ? `${s.seg} s` : '';
  return s.km != null || s.min != null ? `${fmtN(s.km ?? 0)} km · ${fmtN(s.min ?? 0)} min` : '';
}
function primeiroNum(t) { const m = String(t ?? '').match(/\d+([.,]\d+)?/); return m ? num(m[0]) : null; }

// ---------- treino em curso ----------
function novoExTreino(exId, alvo) {
  const prev = ultimo(exId);
  const n = alvo?.series || prev?.series.length || 3;
  const series = Array.from({ length: n }, (_, j) => ({ tipo: prev?.series[j]?.tipo === 'A' ? 'A' : 'N', feito: false }));
  return { exId, nota: '', descanso: alvo?.descanso ?? prev?.descanso ?? 90, alvo: alvo ? { reps: alvo.reps || '', kg: alvo.kg ?? null } : null, series };
}
async function comecar(modelo) {
  if (S.ativo && !await confirmar('Já tens um treino em curso. Queres descartá-lo e começar outro?', 'Descartar e começar')) return;
  S.ativo = {
    id: uid(), nome: modelo?.nome || 'Treino', rotinaId: modelo?.rotinaId || null, inicio: Date.now(),
    exercicios: (modelo?.exercicios || []).map(e => novoExTreino(e.exId, e)),
  };
  edicao = null;
  guardarAtivo();
  if (location.hash === '#treino') render(); else location.hash = '#treino';
  window.scrollTo(0, 0);
}
const T = () => edicao || S.ativo;
const mudou = () => { if (!edicao) guardarAtivo(); };

function placeholder(e, j, campo) {
  const prev = ultimo(e.exId, edicao ? edicao.inicio : Infinity, T().id);
  const p = prev?.series[j] || prev?.series[prev.series.length - 1];
  if (p && p[campo] != null) return p[campo];
  if (!e.alvo) return null;
  if (campo === 'kg') return e.alvo.kg;
  if (campo === 'reps' || campo === 'seg') return primeiroNum(e.alvo.reps);
  return null;
}

function htmlEditor() {
  const t = T(), recs = recordes(t);
  const cab = edicao
    ? `<div class="cabeca-treino"><input class="nome" data-c="nome" value="${esc(t.nome)}" aria-label="Nome do treino"><button class="btn lig" data-a="cancelarEd">Cancelar</button><button class="btn pri" data-a="guardarEd">Guardar</button></div>
       <div class="linha-btn" style="margin-bottom:14px"><label class="rotulo" style="margin:0">Início<input class="entrada" type="datetime-local" data-c="inicio" value="${esc(dtLocal(t.inicio))}"></label><label class="rotulo" style="margin:0">Duração (min)<input class="entrada" inputmode="numeric" data-c="duracao" value="${Math.round((t.fim - t.inicio) / 60000)}"></label></div>`
    : `<div class="cabeca-treino"><input class="nome" data-c="nome" value="${esc(t.nome)}" aria-label="Nome do treino"><span class="relogio" id="relogio">${fmtRelogio(Date.now() - t.inicio)}</span><button class="btn pri" data-a="terminar">Terminar</button></div>`;
  return cab + `<div class="resumo-vivo" id="resumo">${htmlResumo(t)}</div>` +
    (t.exercicios.length ? '' : '<p class="vazio">Ainda não há exercícios neste treino.</p>') +
    t.exercicios.map((e, i) => htmlEx(e, i, recs.get(i))).join('') +
    `<div class="menu-op"><button class="btn pri larga" data-a="addEx">Adicionar exercício</button>
     ${edicao ? '' : '<button class="btn lig perigo larga" data-a="descartar">Descartar treino</button>'}</div>`;
}
function htmlResumo(t) {
  let v = 0, n = 0;
  for (const e of t.exercicios) { const tp = ex(e.exId).tipo; for (const s of e.series) if (s.feito) { n++; if (s.tipo !== 'A') v += vol(tp, s); } }
  return `<div><b>${fmtKg(v)}</b>kg de volume</div><div><b>${n}</b>séries feitas</div><div><b>${t.exercicios.length}</b>exercícios</div>`;
}
function htmlEx(e, i, rec) {
  const x = ex(e.exId), cols = COLS[x.tipo] || COLS.kg;
  const prev = ultimo(e.exId, edicao ? edicao.inicio : Infinity, T().id);
  let n = 0;
  const linhas = e.series.map((s, j) => {
    const rot = s.tipo === 'N' ? ++n : s.tipo;
    const p = prev?.series[j];
    return `<tr class="${s.feito ? 'feito' : ''}" data-s="${j}">
      <td><button class="n-serie ${s.tipo}" data-a="tipoSerie" aria-label="Série ${j + 1}, ${NOME_SERIE[s.tipo]}">${rot}</button></td>
      <td><button class="ant" data-a="usarAnt" ${p ? '' : 'disabled'}>${esc(textoSerie(x.tipo, p) || '—')}${rec === j ? '<span class="recorde">PR</span>' : ''}</button></td>
      ${cols.map(([f]) => { const ph = placeholder(e, j, f); return `<td><input class="campo" data-f="${f}" inputmode="${f === 'reps' || f === 'seg' ? 'numeric' : 'decimal'}" value="${s[f] != null ? esc(fmtN(s[f])) : ''}" placeholder="${ph != null ? esc(fmtN(ph)) : ''}" aria-label="${f}"></td>`; }).join('')}
      <td><button class="marcar" data-a="feito" aria-label="Marcar série como feita">${CHECK}</button></td></tr>`;
  }).join('');
  const alvo = e.alvo && (e.alvo.reps || e.alvo.kg) ? ` · objetivo ${esc(e.alvo.reps || '')}${e.alvo.kg ? ' a ' + fmtKg(e.alvo.kg) + ' kg' : ''}` : '';
  return `<section class="ex" data-i="${i}">
    <div class="ex-cab"><div class="tit"><h3 data-a="verEx">${esc(x.nome)}</h3><span class="meta">Descanso ${fmtDesc(e.descanso)}${alvo}</span></div>
    <button class="btn lig" data-a="menuEx" aria-label="Opções do exercício">•••</button></div>
    <textarea class="ex-nota" rows="1" data-c="nota" placeholder="Notas do exercício">${esc(e.nota)}</textarea>
    <table class="series"><thead><tr><th>Série</th><th>Anterior</th>${cols.map(c => `<th>${c[1]}</th>`).join('')}<th></th></tr></thead><tbody>${linhas}</tbody></table>
    <button class="btn lig larga" data-a="addSerie">+ Adicionar série</button></section>`;
}
function dtLocal(ms) { const d = new Date(ms); d.setMinutes(d.getMinutes() - d.getTimezoneOffset()); return d.toISOString().slice(0, 16); }

// ---------- descanso ----------
let desc = null, tDesc, actx;
function desbloquearAudio() { try { actx = actx || new (window.AudioContext || window.webkitAudioContext)(); if (actx.state === 'suspended') actx.resume(); } catch { } }
function bip() {
  try { navigator.vibrate?.([300, 150, 300]); } catch { }
  if (!actx) return;
  [0, .35, .7].forEach(d => { const o = actx.createOscillator(), g = actx.createGain(); o.frequency.value = 880; g.gain.value = .25; o.connect(g); g.connect(actx.destination); o.start(actx.currentTime + d); o.stop(actx.currentTime + d + .18); });
}
function iniciarDescanso(seg) { if (!seg) return; desc = { fim: Date.now() + seg * 1000, total: seg }; desenharDescanso(); clearInterval(tDesc); tDesc = setInterval(tickDescanso, 250); }
function desenharDescanso() {
  const el = $('#descanso');
  el.hidden = false;
  el.innerHTML = `<div class="barra" id="d-barra"></div><span class="tempo" id="d-tempo"></span><button class="btn" data-d="-15">−15</button><button class="btn" data-d="15">+15</button><button class="btn" data-d="0">Saltar</button>`;
  tickDescanso();
}
function tickDescanso() {
  if (!desc) return;
  const falta = desc.fim - Date.now();
  if (falta <= 0) { bip(); pararDescanso(); aviso('Descanso terminado'); return; }
  $('#d-tempo').textContent = 'Descanso ' + fmtRelogio(falta + 999);
  $('#d-barra').style.width = (100 * falta / (desc.total * 1000)) + '%';
}
function pararDescanso() { desc = null; clearInterval(tDesc); $('#descanso').hidden = true; }
$('#descanso').addEventListener('click', ev => {
  const b = ev.target.closest('[data-d]'); if (!b || !desc) return;
  const d = +b.dataset.d;
  if (!d) return pararDescanso();
  desc.fim += d * 1000; desc.total = Math.max(desc.total + d, 1); tickDescanso();
});
setInterval(() => { const r = $('#relogio'); if (r && S.ativo && !edicao) r.textContent = fmtRelogio(Date.now() - S.ativo.inicio); }, 1000);

// ---------- modal ----------
let fecharModal = null;
function modal(html, aoAbrir) {
  const m = $('#modal');
  m.innerHTML = `<div class="caixa" role="dialog" aria-modal="true">${html}</div>`;
  m.hidden = false;
  document.body.style.overflow = 'hidden';
  return new Promise(res => {
    fecharModal = v => { m.hidden = true; m.innerHTML = ''; document.body.style.overflow = ''; fecharModal = null; res(v); };
    aoAbrir?.(m.firstElementChild, fecharModal);
    m.querySelector('input:not([type=checkbox]),select,button')?.focus({ preventScroll: true });
  });
}
$('#modal').addEventListener('click', ev => { if (ev.target.id === 'modal') fecharModal?.(null); });
document.addEventListener('keydown', ev => { if (ev.key === 'Escape' && fecharModal) fecharModal(null); });
function confirmar(texto, sim = 'Confirmar', perigo = true) {
  return modal(`<p style="font-size:17px;margin:4px 0 18px">${esc(texto)}</p><div class="linha-btn" style="justify-content:flex-end"><button class="btn lig" data-r="0">Cancelar</button><button class="btn ${perigo ? 'perigo' : 'pri'}" data-r="1">${esc(sim)}</button></div>`,
    (c, f) => c.addEventListener('click', ev => { const b = ev.target.closest('[data-r]'); if (b) f(b.dataset.r === '1'); }));
}
function opcoes(titulo, lista) {
  return modal(`<h2>${esc(titulo)}</h2><div class="menu-op">${lista.map(([v, t, cl]) => `<button class="btn ${cl || ''}" data-r="${esc(v)}">${esc(t)}</button>`).join('')}<button class="btn lig" data-r="">Cancelar</button></div>`,
    (c, f) => c.addEventListener('click', ev => { const b = ev.target.closest('[data-r]'); if (b) f(b.dataset.r || null); }));
}

// escolher exercícios (um ou vários)
function escolherEx(varios = true) {
  const sel = [];
  return modal(`<button class="btn lig fechar" data-r="x">Fechar</button><h2>Escolher exercício</h2>
    <input class="entrada" type="search" id="p-q" placeholder="Procurar" autocomplete="off">
    <div class="filtros"><select class="entrada" id="p-g"><option value="">Todos os músculos</option>${GRUPOS.map(g => `<option>${g}</option>`).join('')}</select>
    <select class="entrada" id="p-e"><option value="">Todo o equipamento</option>${EQUIPAMENTOS.map(g => `<option>${g}</option>`).join('')}</select></div>
    <button class="btn lig" data-r="novo">+ Criar exercício novo</button>
    <ul class="esc-lista" id="p-l"></ul>
    <div style="position:sticky;bottom:0;background:var(--bg);padding-top:10px" ${varios ? '' : 'hidden'}><button class="btn pri larga" data-r="ok" id="p-ok" disabled>Adicionar</button></div>`,
    (c, f) => {
      const desenhar = () => {
        const q = $('#p-q').value.trim().toLowerCase().normalize('NFD').replace(/\p{M}/gu, ''), g = $('#p-g').value, e = $('#p-e').value;
        const usados = new Map(); for (const t of S.treinos.slice(0, 60)) for (const x of t.exercicios) usados.set(x.exId, (usados.get(x.exId) || 0) + 1);
        const l = todosEx().filter(x => (!g || x.grupo === g) && (!e || x.equip === e) && (!q || x.nome.toLowerCase().normalize('NFD').replace(/\p{M}/gu, '').includes(q)))
          .sort((a, b) => (usados.get(b.id) || 0) - (usados.get(a.id) || 0));
        $('#p-l').innerHTML = l.map(x => `<li data-id="${esc(x.id)}" class="${sel.includes(x.id) ? 'sel' : ''}"><span class="bolinha">${esc(x.grupo.slice(0, 2))}</span><span class="info">${esc(x.nome)}<small>${esc(x.grupo)} · ${esc(x.equip)}${x.base ? '' : ' · criado por ti'}</small></span>${sel.includes(x.id) ? '<b>' + (sel.indexOf(x.id) + 1) + '</b>' : ''}</li>`).join('') || '<li class="vazio">Nenhum exercício encontrado</li>';
        const ok = $('#p-ok'); ok.disabled = !sel.length; ok.textContent = sel.length > 1 ? `Adicionar ${sel.length} exercícios` : 'Adicionar';
      };
      c.addEventListener('input', desenhar);
      c.addEventListener('click', async ev => {
        const li = ev.target.closest('li[data-id]'), b = ev.target.closest('[data-r]');
        if (li) { const id = li.dataset.id; if (!varios) return f([id]); const k = sel.indexOf(id); k < 0 ? sel.push(id) : sel.splice(k, 1); desenhar(); }
        else if (b?.dataset.r === 'ok') f(sel.slice());
        else if (b?.dataset.r === 'x') f(null);
        else if (b?.dataset.r === 'novo') f('novo');
      });
      desenhar();
    });
}
async function escolher(varios) {
  for (;;) {
    const r = await escolherEx(varios);
    if (r !== 'novo') return r;
    const novo = await formEx();
    if (novo && !varios) return [novo.id];
  }
}

function formEx(atual) {
  const x = atual || { nome: '', grupo: 'Peito', equip: 'Halteres', tipo: 'kg' };
  return modal(`<h2>${atual ? 'Editar exercício' : 'Novo exercício'}</h2>
    <label class="rotulo" for="f-n">Nome</label><input class="entrada" id="f-n" value="${esc(x.nome)}" maxlength="80">
    <label class="rotulo" for="f-g">Músculo principal</label><select class="entrada" id="f-g">${GRUPOS.map(g => `<option ${g === x.grupo ? 'selected' : ''}>${g}</option>`).join('')}</select>
    <label class="rotulo" for="f-e">Equipamento</label><select class="entrada" id="f-e">${EQUIPAMENTOS.map(g => `<option ${g === x.equip ? 'selected' : ''}>${g}</option>`).join('')}</select>
    <label class="rotulo" for="f-t">O que registas</label><select class="entrada" id="f-t">${Object.entries(TIPOS).map(([k, v]) => `<option value="${k}" ${k === x.tipo ? 'selected' : ''}>${v}</option>`).join('')}</select>
    <div class="linha-btn" style="justify-content:flex-end;margin-top:18px"><button class="btn lig" data-r="0">Cancelar</button><button class="btn pri" data-r="1">Guardar</button></div>`,
    (c, f) => c.addEventListener('click', async ev => {
      const b = ev.target.closest('[data-r]'); if (!b) return;
      if (b.dataset.r === '0') return f(null);
      const nome = $('#f-n').value.trim(); if (!nome) return aviso('Dá um nome ao exercício');
      const doc = { ...(atual || {}), id: atual?.id || 'c-' + uid(), nome, grupo: $('#f-g').value, equip: $('#f-e').value, tipo: $('#f-t').value };
      try { await guardar('PUT', 'exercicios/' + doc.id, doc); } catch { return; }
      S.exercicios = S.exercicios.filter(e => e.id !== doc.id).concat(doc); mapaEx = null;
      f(doc);
    }));
}

// ---------- vistas ----------
function vTreino() {
  if (edicao || S.ativo) return htmlEditor();
  const ult = S.treinos[0];
  const hoje = new Intl.DateTimeFormat('pt-PT', { weekday: 'long', day: 'numeric', month: 'long' }).format(new Date());
  const semAtual = semana(Date.now()), nSem = S.treinos.filter(t => t.inicio >= semAtual).length;
  return `<div class="topo"><div><h1>Treinar</h1><p>${esc(hoje)} · ${nSem === 1 ? '1 treino' : nSem + ' treinos'} esta semana</p></div></div>
    <button class="btn pri larga" data-a="vazio">Começar treino vazio</button>
    <div class="secao"><h2>As minhas rotinas</h2><a class="btn lig" href="#rotinas">Gerir</a></div>
    ${S.rotinas.length ? `<div class="grelha">${S.rotinas.map(cartaoRotina).join('')}</div>` : semRotinas()}
    ${ult ? `<div class="secao"><h2>Último treino</h2><a class="btn lig" href="#historico">Ver todos</a></div>${cartaoTreino(ult)}` : ''}`;
}
function semRotinas() {
  return `<div class="cartao"><p style="margin-top:0">Ainda não tens rotinas. Uma rotina é um plano de treino que repetes, por exemplo "Pernas" ou "Superior".</p>
    <div class="linha-btn"><a class="btn pri" href="#rotina/nova">Criar rotina</a><button class="btn" data-a="exemplos">Usar 4 rotinas de exemplo</button></div></div>`;
}
function cartaoRotina(r) {
  return `<div class="cartao"><h3>${esc(r.nome)}</h3><p class="lista-ex">${esc(r.exercicios.map(e => ex(e.exId).nome).join(', ') || 'Sem exercícios')}</p>
    <div class="linha-btn"><button class="btn pri" data-a="comecarRot" data-id="${esc(r.id)}">Começar</button><a class="btn lig" href="#rotina/${esc(r.id)}">Editar</a></div></div>`;
}
function estatTreino(t) {
  let v = 0, n = 0;
  for (const e of t.exercicios) { const tp = ex(e.exId).tipo; for (const s of e.series) { n++; if (s.tipo !== 'A') v += vol(tp, s); } }
  return { v, n };
}
function cartaoTreino(t) {
  const { v } = estatTreino(t), nr = t.prs || 0;
  return `<a class="cartao clic" style="display:block;color:inherit;text-decoration:none" href="#treinoH/${esc(t.id)}">
    <h3>${esc(t.nome)}</h3><div class="meta">${esc(fData.format(t.inicio))} · <b>${fmtDur(t.fim - t.inicio)}</b>${v ? ` · <b>${fmtKg(v)} kg</b>` : ''}${nr ? ` · <span class="recorde">${nr} PR</span>` : ''}</div>
    <p class="lista-ex" style="margin-top:6px">${t.exercicios.map(e => `${e.series.length} × ${esc(ex(e.exId).nome)}`).join('<br>')}</p></a>`;
}

function vRotinas() {
  return `<div class="topo"><div><h1>Rotinas</h1><p>${S.rotinas.length} ${S.rotinas.length === 1 ? 'rotina' : 'rotinas'}, sem limite</p></div><a class="btn pri" href="#rotina/nova">Nova rotina</a></div>
    ${S.rotinas.length ? `<div class="grelha">${S.rotinas.map(cartaoRotina).join('')}</div>` : semRotinas()}`;
}
function vRotina(id) {
  if (!rotEd || rotEd.id !== id && !(id === 'nova' && rotEd.nova)) {
    const r = S.rotinas.find(x => x.id === id);
    rotEd = r ? copia(r) : { id: uid(), nova: true, nome: '', notas: '', exercicios: [], ordem: S.rotinas.length };
  }
  const r = rotEd;
  return `<div class="topo"><h1>${r.nova ? 'Nova rotina' : 'Editar rotina'}</h1><div class="linha-btn"><button class="btn lig" data-a="rotCancelar">Cancelar</button><button class="btn pri" data-a="rotGuardar">Guardar</button></div></div>
    <label class="rotulo" for="r-n">Nome</label><input class="entrada" id="r-n" data-r="nome" value="${esc(r.nome)}" placeholder="Ex.: Pernas e glúteos" maxlength="60">
    <label class="rotulo" for="r-o">Notas</label><input class="entrada" id="r-o" data-r="notas" value="${esc(r.notas)}" placeholder="Opcional">
    <div class="secao"><h2>Exercícios</h2></div>
    ${r.exercicios.map((e, i) => `<div class="rot-ex" data-i="${i}"><div><b>${esc(ex(e.exId).nome)}</b><div class="meta">${esc(ex(e.exId).grupo)}</div></div>
      <div class="linha-btn"><button class="btn lig" data-a="rotMover" data-d="-1" aria-label="Subir" ${i ? '' : 'disabled'}>↑</button><button class="btn lig" data-a="rotMover" data-d="1" aria-label="Descer" ${i < r.exercicios.length - 1 ? '' : 'disabled'}>↓</button><button class="btn lig perigo" data-a="rotRemover" aria-label="Remover">×</button></div>
      <div class="camp"><label>Séries<input class="campo" data-re="series" inputmode="numeric" value="${e.series ?? 3}"></label>
      <label>${ex(e.exId).tipo === 'tempo' ? 'Segundos' : 'Reps'}<input class="campo" data-re="reps" value="${esc(e.reps ?? '')}" placeholder="8-12"></label>
      ${ex(e.exId).tipo === 'kg' ? `<label>kg<input class="campo" data-re="kg" inputmode="decimal" value="${e.kg != null ? esc(fmtN(e.kg)) : ''}"></label>` : ''}
      <label>Descanso<select class="campo" data-re="descanso" style="max-width:110px">${DESCANSOS.map(d => `<option value="${d}" ${d === (e.descanso ?? 90) ? 'selected' : ''}>${d ? fmtDesc(d) : 'nenhum'}</option>`).join('')}</select></label></div></div>`).join('') || '<p class="vazio">Sem exercícios.</p>'}
    <div class="menu-op" style="margin-top:14px"><button class="btn pri larga" data-a="rotAdd">Adicionar exercícios</button>
    ${r.nova ? '' : '<button class="btn larga" data-a="rotDuplicar">Duplicar rotina</button><button class="btn lig perigo larga" data-a="rotApagar">Apagar rotina</button>'}</div>`;
}

function vHistorico() {
  if (!S.treinos.length) return `<div class="topo"><h1>Histórico</h1></div><p class="vazio">Os teus treinos terminados aparecem aqui.</p>${htmlCopias()}`;
  let mes = '', h = '';
  for (const t of S.treinos) {
    const m = fMes.format(t.inicio);
    if (m !== mes) { mes = m; const n = S.treinos.filter(x => fMes.format(x.inicio) === m).length; h += `<div class="mes">${esc(m.charAt(0).toUpperCase() + m.slice(1))} · ${n} ${n === 1 ? 'treino' : 'treinos'}</div>`; }
    h += cartaoTreino(t);
  }
  return `<div class="topo"><div><h1>Histórico</h1><p>${S.treinos.length} treinos registados</p></div></div>${h}${htmlCopias()}`;
}
function htmlCopias() {
  return `<div class="secao"><h2>Cópias de segurança</h2></div><div class="cartao"><p class="meta" style="margin-top:0">O servidor já faz uma cópia todas as noites. Aqui podes descarregar uma cópia completa para guardares noutro sítio, ou repor uma cópia.</p>
    <div class="linha-btn"><a class="btn" href="/api/exportar" download>Descarregar cópia</a><label class="btn">Repor cópia<input type="file" accept="application/json,.json" id="importar" hidden></label></div></div>`;
}
function vTreinoH(id) {
  const t = S.treinos.find(x => x.id === id);
  if (!t) return '<p class="vazio">Treino não encontrado.</p>';
  const { v, n } = estatTreino(t);
  return `<a class="voltar" href="#historico"><svg viewBox="0 0 24 24" aria-hidden="true"><path d="M15 6l-6 6 6 6"/></svg>Histórico</a><div class="topo"><div><h1>${esc(t.nome)}</h1><p>${esc(fDataAno.format(t.inicio))}, ${esc(fHora.format(t.inicio))}</p></div></div>
    <div class="numeros"><div><b>${fmtDur(t.fim - t.inicio)}</b><span>duração</span></div><div><b>${fmtKg(v)}</b><span>kg de volume</span></div><div><b>${n}</b><span>séries</span></div>${t.prs ? `<div><b style="color:var(--verm)">${t.prs}</b><span>recordes</span></div>` : ''}</div>
    ${t.notas ? `<p>${esc(t.notas)}</p>` : ''}
    ${t.exercicios.map(e => { const x = ex(e.exId); let k = 0; return `<div class="cartao"><h3><a href="#exercicio/${esc(x.id)}" style="color:inherit">${esc(x.nome)}</a></h3>${e.nota ? `<p class="meta">${esc(e.nota)}</p>` : ''}
      <table class="det"><tbody>${e.series.map(s => `<tr><td style="width:48px">${s.tipo === 'N' ? ++k : s.tipo}</td><td>${esc(textoSerie(x.tipo, s))}</td><td class="n">${x.tipo === 'kg' && s.kg && s.reps ? '1RM ≈ ' + fmtKg(e1rm(s)) + ' kg' : ''}</td></tr>`).join('')}</tbody></table></div>`; }).join('')}
    <div class="menu-op"><button class="btn pri" data-a="repetir" data-id="${esc(t.id)}">Repetir este treino</button><button class="btn" data-a="editarT" data-id="${esc(t.id)}">Editar</button>
    <button class="btn" data-a="paraRotina" data-id="${esc(t.id)}">Guardar como rotina</button><button class="btn lig perigo" data-a="apagarT" data-id="${esc(t.id)}">Apagar treino</button></div>`;
}

let metSem = 'n';
function vProgresso() {
  const agora = new Date(), iniMes = new Date(agora.getFullYear(), agora.getMonth(), 1).getTime();
  const semanas = []; let s0 = semana(Date.now());
  for (let i = 11; i >= 0; i--) semanas.push(s0 - i * 7 * 864e5 + (i ? 0 : 0));
  // recalcular com datas reais para lidar com mudança de hora
  for (let i = 0; i < 12; i++) { const d = new Date(s0); d.setDate(d.getDate() - 7 * (11 - i)); semanas[i] = d.getTime(); }
  const valores = semanas.map((ini, i) => {
    const fim = i < 11 ? semanas[i + 1] : Infinity, ts = S.treinos.filter(t => t.inicio >= ini && t.inicio < fim);
    return metSem === 'n' ? ts.length : metSem === 'v' ? ts.reduce((a, t) => a + estatTreino(t).v, 0) : ts.reduce((a, t) => a + (t.fim - t.inicio) / 36e5, 0);
  });
  const max = Math.max(...valores, 1);
  let seq = 0; { let w = semana(Date.now()); const tem = w => S.treinos.some(t => semana(t.inicio) === w); if (!tem(w)) { const d = new Date(w); d.setDate(d.getDate() - 7); w = d.getTime(); } while (tem(w)) { seq++; const d = new Date(w); d.setDate(d.getDate() - 7); w = d.getTime(); } }
  const horas = S.treinos.reduce((a, t) => a + (t.fim - t.inicio), 0) / 36e5;
  // músculos nos últimos 30 dias
  const grupos = new Map(), lim = Date.now() - 30 * 864e5;
  for (const t of S.treinos) if (t.inicio >= lim) for (const e of t.exercicios) { const g = ex(e.exId).grupo || 'Outro'; grupos.set(g, (grupos.get(g) || 0) + e.series.filter(s => s.tipo !== 'A').length); }
  const gl = [...grupos].sort((a, b) => b[1] - a[1]), gmax = Math.max(1, ...gl.map(g => g[1]));
  // exercícios mais feitos
  const cont = new Map(); for (const t of S.treinos) for (const e of t.exercicios) cont.set(e.exId, (cont.get(e.exId) || 0) + 1);
  const top = [...cont].sort((a, b) => b[1] - a[1]).slice(0, 10);
  const fmtV = v => metSem === 'v' ? (v >= 1000 ? fmtN(v / 1000, 1) + ' t' : fmtKg(v)) : metSem === 'h' ? fmtN(v, 1) : v;
  return `<div class="topo"><h1>Progresso</h1></div>
    <div class="numeros"><div><b>${S.treinos.length}</b><span>treinos no total</span></div><div><b>${S.treinos.filter(t => t.inicio >= iniMes).length}</b><span>este mês</span></div><div><b>${seq}</b><span>${seq === 1 ? 'semana seguida' : 'semanas seguidas'}</span></div><div><b>${fmtN(horas, 1)}</b><span>horas a treinar</span></div></div>
    <div class="cartao"><div class="secao" style="margin:0"><h3>Últimas 12 semanas</h3></div>
      <div class="tabs">${[['n', 'Treinos'], ['v', 'Volume'], ['h', 'Horas']].map(([k, t]) => `<button class="${metSem === k ? 'on' : ''}" data-a="metSem" data-m="${k}">${t}</button>`).join('')}</div>
      <div class="semanas">${valores.map((v, i) => `<div class="col"><span class="v">${v ? fmtV(v) : ''}</span><div class="bar ${v ? '' : 'zero'}" style="height:${Math.max(2, 100 * v / max * .78)}%"></div><small>${new Date(semanas[i]).getDate()}/${new Date(semanas[i]).getMonth() + 1}</small></div>`).join('')}</div></div>
    <div class="cartao"><h3>Séries por músculo, últimos 30 dias</h3>${gl.length ? gl.map(([g, n]) => `<div class="musc"><span>${esc(g)}</span><div class="b" style="width:${100 * n / gmax}%"></div><span>${n}</span></div>`).join('') : '<p class="vazio">Sem treinos nos últimos 30 dias.</p>'}</div>
    <div class="secao"><h2>Por exercício</h2><a class="btn lig" href="#exercicios">Todos</a></div>
    ${top.length ? `<ul class="esc-lista">${top.map(([id, n]) => { const x = ex(id); return `<li data-a="abrirEx" data-id="${esc(id)}"><span class="bolinha">${esc((x.grupo || '?').slice(0, 2))}</span><span class="info">${esc(x.nome)}<small>${n} ${n === 1 ? 'treino' : 'treinos'} · melhor: ${esc(melhorTexto(id))}</small></span></li>`; }).join('')}</ul>` : '<p class="vazio">Termina o primeiro treino para veres aqui a tua evolução.</p>'}`;
}
function melhorTexto(id) {
  const x = ex(id); let m = null, mv = 0;
  for (const t of S.treinos) for (const e of t.exercicios) if (e.exId === id) for (const s of e.series) if (s.tipo !== 'A') { const v = x.tipo === 'kg' ? (s.kg || 0) : principal(x.tipo, s); if (v > mv) { mv = v; m = s; } }
  return m ? textoSerie(x.tipo, m) : '—';
}

let metEx = null;
function vExercicio(id) {
  const x = ex(id);
  const sessoes = S.treinos.filter(t => t.exercicios.some(e => e.exId === id)).slice().reverse();
  const mets = x.tipo === 'kg' ? [['kg', 'Peso máximo', 'kg'], ['1rm', '1RM estimado', 'kg'], ['vol', 'Volume', 'kg']] : x.tipo === 'reps' ? [['reps', 'Reps máximas', ''], ['tot', 'Total de reps', '']] : x.tipo === 'tempo' ? [['seg', 'Tempo máximo', 's']] : [['km', 'Distância', 'km'], ['ritmo', 'Ritmo', 'min/km']];
  if (!mets.some(m => m[0] === metEx)) metEx = mets[0][0];
  const val = (series) => {
    const ss = series.filter(s => s.tipo !== 'A');
    const mx = f => Math.max(0, ...ss.map(f));
    switch (metEx) {
      case 'kg': return mx(s => s.kg || 0); case '1rm': return mx(e1rm); case 'vol': return ss.reduce((a, s) => a + vol('kg', s), 0);
      case 'reps': return mx(s => s.reps || 0); case 'tot': return ss.reduce((a, s) => a + (s.reps || 0), 0);
      case 'seg': return mx(s => s.seg || 0); case 'km': return mx(s => s.km || 0);
      case 'ritmo': { const r = ss.filter(s => s.km && s.min).map(s => s.min / s.km); return r.length ? Math.min(...r) : 0; }
    }
  };
  const pontos = sessoes.map(t => ({ x: t.inicio, y: val(t.exercicios.filter(e => e.exId === id).flatMap(e => e.series)) })).filter(p => p.y > 0);
  const un = mets.find(m => m[0] === metEx)[2];
  const recs = x.tipo === 'kg'
    ? [['Peso máximo', melhorPor(id, s => s.kg || 0, s => fmtKg(s.kg) + ' kg × ' + s.reps)], ['1RM estimado', melhorPor(id, e1rm, s => fmtKg(e1rm(s)) + ' kg')], ['Melhor série', melhorPor(id, s => vol('kg', s), s => fmtKg(vol('kg', s)) + ' kg')]]
    : [['Melhor marca', melhorPor(id, s => principal(x.tipo, s), s => textoSerie(x.tipo, s))]];
  return `<button class="voltar" data-a="voltar"><svg viewBox="0 0 24 24" aria-hidden="true"><path d="M15 6l-6 6 6 6"/></svg>Voltar</button><div class="topo"><div><h1>${esc(x.nome)}</h1><p>${esc(x.grupo)} · ${esc(x.equip)} · ${esc(TIPOS[x.tipo])}</p></div>
    <div class="linha-btn">${x.base || !S.exercicios.some(e => e.id === id) ? '' : `<button class="btn lig" data-a="editarEx" data-id="${esc(id)}">Editar</button><button class="btn lig perigo" data-a="apagarEx" data-id="${esc(id)}">Apagar</button>`}</div></div>
    ${sessoes.length ? `<div class="recs">${recs.map(([t, r]) => `<div><b>${esc(r?.txt || '—')}</b><span>${t}</span>${r ? `<small>${esc(fDataAno.format(r.quando))}</small>` : ''}</div>`).join('')}</div>
    <div class="cartao"><div class="tabs">${mets.map(([k, t]) => `<button class="${metEx === k ? 'on' : ''}" data-a="metEx" data-m="${k}">${t}</button>`).join('')}</div>
    ${pontos.length > 1 ? `<div class="fig" id="graf" data-un="${esc(un)}"></div>` : '<p class="meta">O gráfico aparece a partir do segundo treino com este exercício.</p>'}</div>
    <div class="secao"><h2>Histórico</h2></div>
    ${sessoes.slice().reverse().map(t => `<a class="cartao clic" style="display:block;color:inherit;text-decoration:none" href="#treinoH/${esc(t.id)}"><div class="meta"><b>${esc(fDataAno.format(t.inicio))}</b> · ${esc(t.nome)}</div><p class="lista-ex" style="margin-top:4px">${t.exercicios.filter(e => e.exId === id).flatMap(e => e.series).map(s => esc(textoSerie(x.tipo, s))).join(' · ')}</p></a>`).join('')}`
    : '<p class="vazio">Ainda não fizeste este exercício.</p>'}`;
  function melhorPor(id, f, txt) {
    let m = null, mv = 0, q = 0;
    for (const t of S.treinos) for (const e of t.exercicios) if (e.exId === id) for (const s of e.series) if (s.tipo !== 'A' && f(s) > mv) { mv = f(s); m = s; q = t.inicio; }
    return m ? { txt: txt(m), quando: q } : null;
  }
  // os pontos ficam disponíveis para o gráfico
}
let pontosGraf = [];
function desenharGrafico() {
  const el = $('#graf'); if (!el) return;
  const id = location.hash.split('/')[1], x = ex(decodeURIComponent(id));
  const sessoes = S.treinos.filter(t => t.exercicios.some(e => e.exId === x.id)).slice().reverse();
  const ss = t => t.exercicios.filter(e => e.exId === x.id).flatMap(e => e.series).filter(s => s.tipo !== 'A');
  const f = {
    kg: t => Math.max(0, ...ss(t).map(s => s.kg || 0)), '1rm': t => Math.max(0, ...ss(t).map(e1rm)), vol: t => ss(t).reduce((a, s) => a + vol('kg', s), 0),
    reps: t => Math.max(0, ...ss(t).map(s => s.reps || 0)), tot: t => ss(t).reduce((a, s) => a + (s.reps || 0), 0), seg: t => Math.max(0, ...ss(t).map(s => s.seg || 0)),
    km: t => Math.max(0, ...ss(t).map(s => s.km || 0)), ritmo: t => { const r = ss(t).filter(s => s.km && s.min).map(s => s.min / s.km); return r.length ? Math.min(...r) : 0; },
  }[metEx];
  pontosGraf = sessoes.map(t => ({ x: t.inicio, y: f(t) })).filter(p => p.y > 0);
  const un = el.dataset.un;
  const desenha = () => {
    const W = el.clientWidth, H = el.clientHeight, p = pontosGraf; if (!W || p.length < 2) return;
    const m = { l: 48, r: 18, t: 18, b: 30 };
    let y0 = Math.min(...p.map(q => q.y)), y1 = Math.max(...p.map(q => q.y));
    const pad = (y1 - y0) * .15 || y1 * .1 || 1; y0 = Math.max(0, y0 - pad); y1 += pad;
    const passo = (() => { const r = (y1 - y0) / 4, e = 10 ** Math.floor(Math.log10(r)), n = r / e; return (n < 1.5 ? 1 : n < 3 ? 2 : n < 7 ? 5 : 10) * e; })();
    const x0 = p[0].x, x1 = p[p.length - 1].x;
    const X = v => m.l + (W - m.l - m.r) * (v - x0) / (x1 - x0 || 1), Y = v => m.t + (H - m.t - m.b) * (1 - (v - y0) / (y1 - y0));
    let g = '';
    for (let v = Math.ceil(y0 / passo) * passo; v <= y1; v += passo) g += `<line x1="${m.l}" x2="${W - m.r}" y1="${Y(v)}" y2="${Y(v)}" stroke="var(--linha)"/><text x="${m.l - 8}" y="${Y(v) + 4}" text-anchor="end">${esc(fmtN(v, 1))}</text>`;
    const fd = new Intl.DateTimeFormat('pt-PT', { day: 'numeric', month: 'short' });
    g += `<text x="${m.l}" y="${H - 8}">${esc(fd.format(x0))}</text><text x="${W - m.r}" y="${H - 8}" text-anchor="end">${esc(fd.format(x1))}</text>`;
    const linha = p.map((q, i) => `${i ? 'L' : 'M'}${X(q.x).toFixed(1)},${Y(q.y).toFixed(1)}`).join('');
    g += `<path d="${linha}L${X(x1)},${H - m.b}L${X(x0)},${H - m.b}Z" fill="var(--azul)" opacity=".08"/><path d="${linha}" fill="none" stroke="var(--azul)" stroke-width="2.5" stroke-linejoin="round" stroke-linecap="round"/>`;
    if (p.length <= 40) g += p.map(q => `<circle cx="${X(q.x)}" cy="${Y(q.y)}" r="3" fill="var(--sup)" stroke="var(--azul)" stroke-width="2"/>`).join('');
    const top = p.reduce((a, q) => q.y >= a.y ? q : a, p[0]);
    g += `<circle cx="${X(top.x)}" cy="${Y(top.y)}" r="5" fill="var(--verm)" stroke="var(--sup)" stroke-width="2"><title>Recorde</title></circle>`;
    const u = p[p.length - 1];
    g += `<text x="${X(u.x) - 8}" y="${Y(u.y) - 10}" text-anchor="end" style="font-weight:600;fill:var(--ink);font-variant-numeric:tabular-nums;paint-order:stroke;stroke:var(--sup);stroke-width:4px">${esc(fmtN(u.y, 1))} ${esc(un)}</text>`;
    el.innerHTML = `<svg role="img" aria-label="Evolução">${g}</svg>`;
  };
  desenha();
  if (!el._ro) { el._ro = new ResizeObserver(desenha); el._ro.observe(el); }
}

let filtroEx = { q: '', g: '', e: '' };
function vExercicios() {
  return `<div class="topo"><div><h1>Exercícios</h1><p>${todosEx().length} exercícios, ${S.exercicios.filter(e => !e.apagado).length} criados por ti</p></div><button class="btn pri" data-a="novoEx">Criar exercício</button></div>
    <input class="entrada" type="search" id="e-q" placeholder="Procurar" value="${esc(filtroEx.q)}" autocomplete="off">
    <div class="filtros"><select class="entrada" id="e-g"><option value="">Todos os músculos</option>${GRUPOS.map(g => `<option ${filtroEx.g === g ? 'selected' : ''}>${g}</option>`).join('')}</select>
    <select class="entrada" id="e-e"><option value="">Todo o equipamento</option>${EQUIPAMENTOS.map(g => `<option ${filtroEx.e === g ? 'selected' : ''}>${g}</option>`).join('')}</select></div>
    <ul class="esc-lista" id="e-l">${listaEx()}</ul>`;
}
function listaEx() {
  const n = s => s.toLowerCase().normalize('NFD').replace(/\p{M}/gu, '');
  const q = n(filtroEx.q.trim());
  const l = todosEx().filter(x => (!filtroEx.g || x.grupo === filtroEx.g) && (!filtroEx.e || x.equip === filtroEx.e) && (!q || n(x.nome).includes(q)));
  return l.map(x => `<li data-a="abrirEx" data-id="${esc(x.id)}"><span class="bolinha">${esc(x.grupo.slice(0, 2))}</span><span class="info">${esc(x.nome)}<small>${esc(x.grupo)} · ${esc(x.equip)}${x.base ? '' : ' · criado por ti'}</small></span></li>`).join('') || '<li class="vazio">Nenhum exercício encontrado</li>';
}

// ---------- navegação ----------
const SECAO = { treino: 'treino', rotinas: 'rotinas', rotina: 'rotinas', historico: 'historico', treinoH: 'historico', progresso: 'progresso', exercicios: 'exercicios', exercicio: 'exercicios' };
function render() {
  const [v, arg] = (location.hash.slice(1) || 'treino').split('/');
  const id = arg ? decodeURIComponent(arg) : '';
  document.querySelectorAll('.nav a').forEach(a => a.classList.toggle('on', a.dataset.v === (SECAO[v] || 'treino')));
  if (v !== 'rotina') rotEd = null;
  const html = { treino: vTreino, rotinas: vRotinas, rotina: () => vRotina(id), historico: vHistorico, treinoH: () => vTreinoH(id), progresso: vProgresso, exercicios: vExercicios, exercicio: () => vExercicio(id) }[v] || vTreino;
  vista.innerHTML = html();
  if (v === 'exercicio') desenharGrafico();
  document.title = (S.ativo && !edicao ? '● ' : '') + 'Treinos';
}
let ultimoHash = location.hash;
window.addEventListener('hashchange', () => {
  if (edicao && !location.hash.startsWith('#treino')) edicao = null;
  render();
  if (location.hash !== ultimoHash) window.scrollTo(0, 0);
  ultimoHash = location.hash;
});

// ---------- ações ----------
const A = {
  vazio: () => comecar(null),
  comecarRot: el => { const r = S.rotinas.find(x => x.id === el.dataset.id); if (r) comecar({ nome: r.nome, rotinaId: r.id, exercicios: r.exercicios }); },
  exemplos: async () => {
    const base = S.rotinas.length;
    for (const [k, r] of ROTINAS_EXEMPLO.entries()) {
      const doc = { id: uid(), nome: r.nome, notas: 'Rotina de exemplo: ajusta à tua vontade.', ordem: base + k, exercicios: r.exs.map(([exId, series, reps]) => ({ exId, series, reps, kg: null, descanso: 90 })) };
      try { await guardar('PUT', 'rotinas/' + doc.id, doc); } catch { return; }
      S.rotinas.push(doc);
    }
    aviso('Rotinas de exemplo criadas'); render();
  },
  async addEx() {
    const ids = await escolher(true); if (!ids?.length) return;
    for (const id of ids) T().exercicios.push(novoExTreino(id));
    mudou(); render();
  },
  addSerie(el) {
    const e = T().exercicios[el.closest('[data-i]').dataset.i];
    e.series.push({ tipo: 'N', feito: false });
    mudou(); render();
  },
  async tipoSerie(el) {
    const e = T().exercicios[el.closest('[data-i]').dataset.i], j = +el.closest('[data-s]').dataset.s;
    const r = await opcoes('Tipo de série', [['N', 'Normal'], ['A', 'Aquecimento'], ['F', 'Até à falha'], ['D', 'Drop set'], ['del', 'Remover série', 'perigo']]);
    if (!r) return;
    if (r === 'del') e.series.splice(j, 1); else e.series[j].tipo = r;
    mudou(); render();
  },
  usarAnt(el) {
    const i = el.closest('[data-i]').dataset.i, j = +el.closest('[data-s]').dataset.s, e = T().exercicios[i];
    for (const [f] of COLS[ex(e.exId).tipo] || COLS.kg) { const p = placeholder(e, j, f); if (p != null) e.series[j][f] = p; }
    mudou(); render();
  },
  feito(el) {
    desbloquearAudio();
    const e = T().exercicios[el.closest('[data-i]').dataset.i], j = +el.closest('[data-s]').dataset.s, s = e.series[j];
    if (!s.feito) {
      for (const [f] of COLS[ex(e.exId).tipo] || COLS.kg) if (s[f] == null) { const p = placeholder(e, j, f); if (p != null) s[f] = p; }
      const faltam = (COLS[ex(e.exId).tipo] || COLS.kg).filter(([f]) => s[f] == null);
      if (faltam.length) return aviso('Preenche ' + faltam.map(c => c[1]).join(' e ') + ' antes de marcar');
      s.feito = true;
      if (!edicao) iniciarDescanso(e.descanso);
    } else s.feito = false;
    mudou(); render();
  },
  async menuEx(el) {
    const i = +el.closest('[data-i]').dataset.i, t = T(), e = t.exercicios[i];
    const r = await opcoes(ex(e.exId).nome, [['desc', 'Tempo de descanso: ' + fmtDesc(e.descanso)], ['sub', 'Subir'], ['desce', 'Descer'], ['troca', 'Trocar exercício'], ['del', 'Remover exercício', 'perigo']]);
    if (r === 'desc') { const d = await opcoes('Descanso', DESCANSOS.map(d => [String(d), d ? fmtDesc(d) : 'Sem descanso'])); if (d != null) e.descanso = +d; }
    else if (r === 'sub' && i > 0) t.exercicios.splice(i - 1, 0, t.exercicios.splice(i, 1)[0]);
    else if (r === 'desce' && i < t.exercicios.length - 1) t.exercicios.splice(i + 1, 0, t.exercicios.splice(i, 1)[0]);
    else if (r === 'troca') { const ids = await escolher(false); if (ids?.[0]) { const n = novoExTreino(ids[0]); n.series = e.series.map(s => ({ tipo: s.tipo, feito: false })); t.exercicios[i] = n; } }
    else if (r === 'del') t.exercicios.splice(i, 1);
    else return;
    mudou(); render();
  },
  verEx: el => { location.hash = '#exercicio/' + encodeURIComponent(T().exercicios[el.closest('[data-i]').dataset.i].exId); },
  async descartar() {
    if (!await confirmar('Descartar este treino? O que registaste perde-se.', 'Descartar')) return;
    S.ativo = null; pararDescanso(); clearTimeout(tAtivo); guardar('DELETE', 'ativo').catch(() => {}); render();
  },
  async terminar() {
    const t = S.ativo, final = copia(t);
    final.exercicios = final.exercicios.map(e => ({ ...e, series: e.series.filter(s => s.feito) })).filter(e => e.series.length);
    if (!final.exercicios.length) return aviso('Marca pelo menos uma série como feita (botão ✓)');
    final.fim = Date.now();
    const recs = recordes(final), { v, n } = estatTreino(final);
    const rot = S.rotinas.find(r => r.id === t.rotinaId);
    const mudouRot = rot && JSON.stringify(rot.exercicios.map(e => [e.exId, +e.series])) !== JSON.stringify(final.exercicios.map(e => [e.exId, e.series.length]));
    const ok = await modal(`<h2>Terminar treino</h2>
      <div class="numeros"><div><b>${fmtDur(final.fim - final.inicio)}</b><span>duração</span></div><div><b>${fmtKg(v)}</b><span>kg de volume</span></div><div><b>${n}</b><span>séries</span></div>${recs.size ? `<div><b style="color:var(--verm)">${recs.size}</b><span>${recs.size === 1 ? 'recorde' : 'recordes'}</span></div>` : ''}</div>
      ${recs.size ? `<p>Recordes: ${[...recs.keys()].map(i => esc(ex(final.exercicios[i].exId).nome)).join(', ')}.</p>` : ''}
      ${t.exercicios.some(e => e.series.some(s => !s.feito)) ? '<p class="meta">As séries não marcadas não são guardadas.</p>' : ''}
      <label class="rotulo" for="t-notas">Notas do treino</label><textarea class="entrada" id="t-notas" rows="2" placeholder="Como correu?"></textarea>
      ${mudouRot ? `<label style="display:flex;gap:10px;align-items:center;margin-top:12px"><input type="checkbox" id="t-rot" style="width:22px;height:22px"> Atualizar a rotina "${esc(rot.nome)}" com estes exercícios e séries</label>` : ''}
      <div class="linha-btn" style="justify-content:flex-end;margin-top:18px"><button class="btn lig" data-r="0">Continuar a treinar</button><button class="btn pri" data-r="1">Guardar treino</button></div>`,
      (c, f) => c.addEventListener('click', ev => { const b = ev.target.closest('[data-r]'); if (b) f(b.dataset.r === '1' ? { notas: $('#t-notas').value.trim(), rot: $('#t-rot')?.checked } : null); }));
    if (!ok) return;
    final.notas = ok.notas; final.prs = recs.size;
    for (const e of final.exercicios) delete e.alvo;
    try { await guardar('PUT', 'treinos/' + final.id, final); } catch { return; }
    S.treinos.unshift(final); S.treinos.sort((a, b) => b.inicio - a.inicio);
    if (ok.rot && rot) {
      rot.exercicios = final.exercicios.map(e => { const old = rot.exercicios.find(x => x.exId === e.exId); return { exId: e.exId, series: e.series.filter(s => s.tipo !== 'A').length || e.series.length, reps: old?.reps ?? String(e.series.at(-1).reps ?? e.series.at(-1).seg ?? ''), kg: old?.kg ?? null, descanso: e.descanso }; });
      guardar('PUT', 'rotinas/' + rot.id, rot).catch(() => {});
    }
    S.ativo = null; pararDescanso(); clearTimeout(tAtivo); guardar('DELETE', 'ativo').catch(() => {});
    aviso(recs.size ? `Treino guardado, com ${recs.size} ${recs.size === 1 ? 'recorde' : 'recordes'}!` : 'Treino guardado');
    location.hash = '#treinoH/' + final.id;
  },
  repetir: el => { const t = S.treinos.find(x => x.id === el.dataset.id); comecar({ nome: t.nome, rotinaId: t.rotinaId, exercicios: t.exercicios.map(e => ({ exId: e.exId, series: e.series.length, descanso: e.descanso })) }); },
  editarT: el => { edicao = copia(S.treinos.find(x => x.id === el.dataset.id)); edicao.exercicios.forEach(e => e.series.forEach(s => { if (s.feito === undefined) s.feito = true; })); location.hash = '#treino'; render(); },
  cancelarEd: () => { const id = edicao.id; edicao = null; location.hash = '#treinoH/' + id; },
  async guardarEd() {
    const t = copia(edicao);
    t.exercicios = t.exercicios.map(e => ({ ...e, series: e.series.filter(s => s.feito) })).filter(e => e.series.length);
    if (!t.exercicios.length) return aviso('O treino tem de ter pelo menos uma série feita');
    t.prs = recordes(t).size;
    try { await guardar('PUT', 'treinos/' + t.id, t); } catch { return; }
    S.treinos = S.treinos.map(x => x.id === t.id ? t : x).sort((a, b) => b.inicio - a.inicio);
    edicao = null; aviso('Alterações guardadas'); location.hash = '#treinoH/' + t.id;
  },
  async apagarT(el) {
    if (!await confirmar('Apagar este treino do histórico? Não dá para desfazer.', 'Apagar')) return;
    try { await guardar('DELETE', 'treinos/' + el.dataset.id); } catch { return; }
    S.treinos = S.treinos.filter(x => x.id !== el.dataset.id); location.hash = '#historico';
  },
  async paraRotina(el) {
    const t = S.treinos.find(x => x.id === el.dataset.id);
    const doc = { id: uid(), nome: t.nome, notas: '', ordem: S.rotinas.length, exercicios: t.exercicios.map(e => ({ exId: e.exId, series: e.series.filter(s => s.tipo !== 'A').length || e.series.length, reps: String(e.series.at(-1).reps ?? e.series.at(-1).seg ?? ''), kg: e.series.at(-1).kg ?? null, descanso: e.descanso ?? 90 })) };
    try { await guardar('PUT', 'rotinas/' + doc.id, doc); } catch { return; }
    S.rotinas.push(doc); location.hash = '#rotina/' + doc.id;
  },
  // rotinas
  async rotAdd() { const ids = await escolher(true); if (!ids?.length) return; for (const id of ids) rotEd.exercicios.push({ exId: id, series: 3, reps: ex(id).tipo === 'tempo' ? '30' : '10', kg: null, descanso: 90 }); render(); },
  rotMover(el) { const i = +el.closest('[data-i]').dataset.i, d = +el.dataset.d, l = rotEd.exercicios; l.splice(i + d, 0, l.splice(i, 1)[0]); render(); },
  rotRemover(el) { rotEd.exercicios.splice(+el.closest('[data-i]').dataset.i, 1); render(); },
  rotCancelar: () => { rotEd = null; history.length > 1 ? history.back() : (location.hash = '#rotinas'); },
  async rotGuardar() {
    const r = copia(rotEd); r.nome = r.nome.trim();
    if (!r.nome) return aviso('Dá um nome à rotina');
    delete r.nova;
    try { await guardar('PUT', 'rotinas/' + r.id, r); } catch { return; }
    S.rotinas = S.rotinas.filter(x => x.id !== r.id).concat(r); rotEd = null; aviso('Rotina guardada'); location.hash = '#rotinas';
  },
  async rotDuplicar() {
    const r = copia(rotEd); r.id = uid(); r.nome += ' (cópia)'; r.ordem = S.rotinas.length; delete r.nova;
    try { await guardar('PUT', 'rotinas/' + r.id, r); } catch { return; }
    S.rotinas.push(r); rotEd = null; location.hash = '#rotina/' + r.id;
  },
  async rotApagar() {
    if (!await confirmar(`Apagar a rotina "${rotEd.nome}"? Os treinos já feitos ficam no histórico.`, 'Apagar')) return;
    try { await guardar('DELETE', 'rotinas/' + rotEd.id); } catch { return; }
    S.rotinas = S.rotinas.filter(x => x.id !== rotEd.id); rotEd = null; location.hash = '#rotinas';
  },
  // progresso e exercícios
  metSem: el => { metSem = el.dataset.m; render(); },
  metEx: el => { metEx = el.dataset.m; render(); },
  abrirEx: el => { location.hash = '#exercicio/' + encodeURIComponent(el.dataset.id); },
  voltar: () => history.length > 1 ? history.back() : (location.hash = '#exercicios'),
  async novoEx() { const d = await formEx(); if (d) render(); },
  async editarEx(el) { const d = await formEx(S.exercicios.find(e => e.id === el.dataset.id)); if (d) render(); },
  async apagarEx(el) {
    const x = S.exercicios.find(e => e.id === el.dataset.id);
    if (!await confirmar(`Apagar "${x.nome}"? Os treinos antigos continuam a mostrá-lo.`, 'Apagar')) return;
    const doc = { ...x, apagado: true };
    try { await guardar('PUT', 'exercicios/' + x.id, doc); } catch { return; }
    S.exercicios = S.exercicios.map(e => e.id === x.id ? doc : e); mapaEx = null; location.hash = '#exercicios';
  },
};
vista.addEventListener('click', ev => {
  const el = ev.target.closest('[data-a]');
  if (el && !el.disabled && A[el.dataset.a]) { ev.preventDefault(); A[el.dataset.a](el, ev); }
});
vista.addEventListener('input', ev => {
  const el = ev.target;
  if (el.dataset.f) {
    const e = T().exercicios[el.closest('[data-i]').dataset.i], s = e.series[+el.closest('[data-s]').dataset.s];
    s[el.dataset.f] = num(el.value); $('#resumo').innerHTML = htmlResumo(T()); mudou();
  } else if (el.dataset.c === 'nota') { T().exercicios[el.closest('[data-i]').dataset.i].nota = el.value; mudou(); }
  else if (el.dataset.c === 'nome') { T().nome = el.value; mudou(); }
  else if (el.dataset.c === 'inicio' && edicao) { const d = new Date(el.value).getTime(); if (d) { const dur = edicao.fim - edicao.inicio; edicao.inicio = d; edicao.fim = d + dur; } }
  else if (el.dataset.c === 'duracao' && edicao) { const m = num(el.value); if (m != null) edicao.fim = edicao.inicio + m * 60000; }
  else if (el.dataset.r && rotEd) rotEd[el.dataset.r] = el.value;
  else if (el.dataset.re && rotEd) { const r = rotEd.exercicios[el.closest('[data-i]').dataset.i], k = el.dataset.re; r[k] = k === 'reps' ? el.value : k === 'series' ? Math.max(1, Math.min(20, num(el.value) || 1)) : num(el.value); }
  else if (['e-q', 'e-g', 'e-e'].includes(el.id)) { filtroEx = { q: $('#e-q').value, g: $('#e-g').value, e: $('#e-e').value }; $('#e-l').innerHTML = listaEx(); }
});
vista.addEventListener('change', async ev => {
  if (ev.target.dataset.re === 'descanso' && rotEd) rotEd.exercicios[ev.target.closest('[data-i]').dataset.i].descanso = +ev.target.value;
  if (ev.target.id === 'importar' && ev.target.files[0]) {
    try {
      const pacote = JSON.parse(await ev.target.files[0].text());
      if (!await confirmar(`Repor a cópia de ${pacote.exportado || 'data desconhecida'}? Treinos, rotinas e exercícios com o mesmo identificador são substituídos; os outros mantêm-se.`, 'Repor', false)) return;
      await guardar('POST', 'importar', pacote); await carregar(); aviso('Cópia reposta'); render();
    } catch (e) { aviso('Ficheiro inválido: ' + e.message); }
  }
});
// Enter num campo de série salta para o seguinte
vista.addEventListener('keydown', ev => {
  if (ev.key !== 'Enter' || !ev.target.classList.contains('campo')) return;
  ev.preventDefault();
  const cs = [...vista.querySelectorAll('.campo')], k = cs.indexOf(ev.target);
  (cs[k + 1] || ev.target).focus();
});

// sincronizar quando se volta à aplicação (ex.: mudar do computador para o telemóvel)
document.addEventListener('visibilitychange', async () => {
  if (document.visibilityState !== 'visible' || pendente || edicao || rotEd || fecharModal) return;
  const antes = JSON.stringify([S.ativo, S.treinos.length, S.rotinas, S.exercicios.length]);
  try { await carregar(); } catch { return; }
  if (JSON.stringify([S.ativo, S.treinos.length, S.rotinas, S.exercicios.length]) !== antes) render();
});

carregar().then(render).catch(e => { vista.innerHTML = `<div class="cartao"><h2>Sem ligação ao servidor</h2><p>Confirma que o portátil está ligado e que estás na rede de casa.</p><p class="meta">${esc(e.message)}</p><button class="btn pri" onclick="location.reload()">Tentar outra vez</button></div>`; });
}
