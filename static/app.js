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
const COLS = { kg: [['kg', 'kg'], ['reps', 'Reps']], pc: [['kg', '+kg'], ['reps', 'Reps']], reps: [['reps', 'Reps']], tempo: [['seg', 'Seg']], dist: [['km', 'km'], ['min', 'Min']] };
const TIPOS = { kg: 'Peso e repetições', pc: 'Peso corporal + carga extra (opcional)', reps: 'Só repetições', tempo: 'Tempo', dist: 'Distância e tempo' };
const OPCIONAL = { pc: ['kg'] }; // campos que podem ficar vazios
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
const S = { exercicios: [], rotinas: [], treinos: [], medidas: [], ativo: null, conta: null };
let edicao = null;   // cópia de um treino passado a ser editado
let rotEd = null;    // cópia de uma rotina a ser editada
let pendente = 0;

async function api(metodo, caminho, corpo, opcoes) {
  const op = { method: metodo, headers: { 'X-Dispositivo': JANELA }, ...opcoes };
  if (metodo !== 'GET') { op.headers['Content-Type'] = 'application/json'; op.body = JSON.stringify(corpo ?? null); }
  const jaPedido = metodo === 'GET' && window.cedo?.[caminho]; // pedido feito no index.html, só para o arranque
  if (jaPedido) delete cedo[caminho];
  const r = await (jaPedido || fetch('/api/' + caminho, op));
  if (r.status === 401) { location.href = '/entrar.html'; throw new Error('sessão expirada'); }
  if (!r.ok) throw Object.assign(new Error((await r.json().catch(() => ({}))).erro || 'erro ' + r.status), { estado: r.status });
  return r.json();
}
async function guardar(metodo, caminho, corpo) {
  const largar = reter(caminho);
  let r;
  try { return r = await api(metodo, caminho, corpo); }
  catch (e) { aviso('Não foi possível guardar: ' + e.message); throw e; }
  finally { largar(r?.seq); }
}
async function carregar() {
  const n = nGravacoes;
  const [d, conta] = await Promise.all([api('GET', 'dados'), api('GET', 'conta')]);
  if (n !== nGravacoes) return carregar(); // mexeram na aplicação enquanto isto vinha: a resposta já é antiga
  S.conta = conta;
  S.exercicios = d.exercicios; S.rotinas = d.rotinas; S.ativo = d.ativo;
  S.medidas = (d.medidas || []).sort((a, b) => a.data - b.data);
  DEF = { ...DEF_BASE, ...((d.definicoes || []).find(x => x.id === 'geral') || {}) }; aplicarDef();
  NOTAS = { ...(((d.definicoes || []).find(x => x.id === 'notas-ex') || {}).notas || {}) };
  S.treinos = d.treinos.sort((a, b) => b.inicio - a.inicio);
  ordenarRotinas();
  mapaEx = null;
  vivo.seq = d.seq ?? null; vivo.adiadas.clear(); vivo.meus.clear();
  ligarVivo();
}

// ---------- ao vivo: o que se grava noutro dispositivo aparece logo aqui ----------
// O servidor manda cada mudança, com os dados, no momento em que é gravada. `seq` é até onde esta janela já tem.
// O servidor de reserva (em Python) não manda os dados: aí fica a sincronização ao voltar à aplicação.
const JANELA = uid(); // o que esta janela grava não lhe é devolvido
const vivo = { seq: null, canal: null, espera: 0, tLigar: 0, tEscoar: 0, tCarregar: 0, adiadas: new Map(), aGravar: new Map(), meus: new Map() };
let nGravacoes = 0;
// Enquanto um documento está a ser gravado aqui, as mudanças dele que cheguem de fora esperam: no fim ganha a última
// que o servidor gravou. Devolve a função a chamar quando a gravação termina.
function reter(k) {
  pendente++; nGravacoes++;
  vivo.aGravar.set(k, (vivo.aGravar.get(k) || 0) + 1);
  return seq => {
    pendente--;
    const n = vivo.aGravar.get(k) - 1;
    if (n) vivo.aGravar.set(k, n); else vivo.aGravar.delete(k);
    if (seq) vivo.meus.set(k, seq);
    if (vivo.adiadas.size) setTimeout(escoar);
  };
}
function ligarVivo() {
  clearTimeout(vivo.tLigar); vivo.canal?.close(); vivo.canal = null;
  if (vivo.seq == null || !window.EventSource) return;
  const c = vivo.canal = new EventSource(`/api/eventos?dados=1&desde=${vivo.seq}&disp=${JANELA}`);
  c.onmessage = ev => { if (c === vivo.canal) { vivo.espera = 0; receber(JSON.parse(ev.data)); } };
  c.onerror = () => {
    if (c !== vivo.canal) return;
    c.close(); vivo.canal = null;
    vivo.espera = Math.min(30000, (vivo.espera || 250) * 2);
    vivo.tLigar = setTimeout(ligarVivo, vivo.espera);
  };
}
function receber(e) {
  if (e.desde > vivo.seq) return ligarVivo(); // falta alguma coisa pelo meio: pede a partir daqui
  if (e.mudancas) {
    for (const m of e.mudancas) vivo.adiadas.set(m.colecao === 'estado' ? m.id : m.colecao + '/' + m.id, m);
    vivo.seq = e.seq; escoar();
  } else if (e.proprio) vivo.seq = e.seq;
  else if (e.seq !== vivo.seq) recarregar(); // mudou demasiada coisa (ex.: importar do Hevy)
}
// Há um menu aberto, um dedo no ecrã ou o "voltar" a meio: mexer agora no ecrã estragava o que a pessoa está a fazer.
let dedo = 0;
document.addEventListener('pointerdown', () => { dedo = Date.now() + 15000; }, true);
for (const ev of ['pointerup', 'pointercancel']) document.addEventListener(ev, () => { dedo = Date.now() + 80; }, true);
const ocupado = () => !!(fecharModal || esperaVoltar || Date.now() < dedo || document.querySelector('.pop-serie'));
async function recarregar() {
  clearTimeout(vivo.tCarregar);
  if (pendente || ocupado()) { vivo.tCarregar = setTimeout(recarregar, 300); return; }
  try { await carregar(); } catch { vivo.tCarregar = setTimeout(recarregar, 5000); return; }
  redesenhar();
}
function escoar() {
  clearTimeout(vivo.tEscoar);
  if (ocupado()) { vivo.tEscoar = setTimeout(escoar, 100); return; }
  let mudou = false;
  for (const [k, m] of vivo.adiadas) {
    if (vivo.aGravar.has(k)) continue;
    vivo.adiadas.delete(k);
    if (m.seq > (vivo.meus.get(k) || 0)) { aplicar(m); mudou = true; }
  }
  if (mudou) redesenhar();
}
function aplicar({ colecao, id, apagado, dados }) {
  const doc = apagado ? null : dados;
  if (colecao === 'estado') {
    if (S.ativo && S.ativo.id !== doc?.id) pararDescanso();
    S.ativo = doc;
  } else if (colecao === 'definicoes') {
    if (id === 'geral') { DEF = { ...DEF_BASE, ...doc }; aplicarDef(); }
    else if (id === 'notas-ex') NOTAS = { ...doc?.notas };
  } else if (S[colecao]) {
    S[colecao] = S[colecao].filter(x => x.id !== id);
    if (doc) S[colecao].push(doc);
    if (colecao === 'treinos') S.treinos.sort((a, b) => b.inicio - a.inicio);
    else if (colecao === 'medidas') S.medidas.sort((a, b) => a.data - b.data);
    else if (colecao === 'rotinas') ordenarRotinas();
    else mapaEx = null;
  }
}
// Desenha outra vez o ecrã depois de uma mudança vinda de fora, sem tirar a pessoa do campo onde está a escrever.
function redesenhar() {
  const v = secaoAtual(), f = document.activeElement;
  if (edicao || rotEd || ['rotina', 'perfil', 'bemvindo', 'contas'].includes(v)) return; // está a editar uma cópia
  const campo = f && vista.contains(f) && f.matches('input:not([type=checkbox]):not([type=file]),textarea,select') ? f : null;
  if (v === 'medidas' && [...vista.querySelectorAll('input,textarea')].some(x => x.value !== x.defaultValue)) return;
  if (campo && !S.ativo) { campo.addEventListener('blur', () => setTimeout(redesenhar), { once: true }); return; }
  const onde = campo && ['i', 's'].map(a => campo.closest(`[data-${a}]`)).filter(Boolean).map(x => x.dataset.i != null ? `[data-i="${x.dataset.i}"]` : `[data-s="${x.dataset.s}"]`).join(' ')
    + ` ${campo.dataset.f ? `[data-f="${campo.dataset.f}"]` : `[data-c="${campo.dataset.c}"]`}`;
  render();
  const novo = onde && vista.querySelector(onde);
  if (!novo) return;
  const igual = campo.dataset.f ? num(novo.value) === num(campo.value) : novo.value === campo.value;
  if (igual) novo.value = campo.value; // mantém o que está a meio (ex.: "82,")
  novo.focus({ preventScroll: true });
  if (igual) try { novo.setSelectionRange(campo.selectionStart, campo.selectionEnd); } catch { }
}

// O treino em curso segue assim que muda. Vai um pedido de cada vez, por ordem; o que mudar entretanto segue no próximo.
const INTERVALO_ATIVO = 80, INSISTIR = 60000;
let ativoSujo = false, aEnviarAtivo = false;
const dormir = ms => new Promise(r => setTimeout(r, ms));
function guardarAtivo() { ativoSujo = true; nGravacoes++; if (!aEnviarAtivo) enviarAtivo(); }
async function enviarAtivo() {
  aEnviarAtivo = true;
  const largar = reter('ativo');
  let seq, ultimo = 0, falhas = 0, desde = 0;
  while (ativoSujo) {
    await dormir(Math.max(0, ultimo + INTERVALO_ATIVO - Date.now()));
    ativoSujo = false; ultimo = Date.now();
    try {
      const corpo = S.ativo;
      const r = await api(corpo ? 'PUT' : 'DELETE', 'ativo', corpo, { keepalive: JSON.stringify(corpo).length < 20000 }); // segue mesmo que a janela feche
      seq = r.seq; falhas = 0;
    } catch (e) {
      if (!falhas++) { desde = Date.now(); aviso('Não foi possível guardar: ' + e.message); }
      // Falha de rede passageira: insiste durante um minuto. Mais do que isso, outro dispositivo pode já ter avançado.
      if ((e.estado && e.estado < 500) || Date.now() - desde > INSISTIR) { ativoSujo = false; break; }
      ativoSujo = true;
      await dormir(Math.min(5000, 250 * 2 ** falhas));
    }
  }
  aEnviarAtivo = false;
  largar(seq);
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
function vol(tipo, s) { return tipo === 'kg' || tipo === 'pc' ? (s.kg || 0) * (s.reps || 0) : 0; }
// volume de um treino: nos exercícios de peso corporal soma a parte do peso da Alexandra que é levantada
function volTotal(x, s, peso) {
  if (!['kg', 'pc', 'reps'].includes(x.tipo)) return 0;
  const extra = x.tipo === 'reps' ? 0 : (s.kg || 0), corp = x.pctCorp && peso ? x.pctCorp * peso : 0;
  return (extra + corp) * (s.reps || 0);
}
function e1rm(s) { return s.kg && s.reps ? (s.reps === 1 ? s.kg : s.kg * (1 + s.reps / 30)) : 0; }
function principal(tipo, s) { return tipo === 'kg' ? e1rm(s) : tipo === 'pc' ? (s.kg || 0) * 1000 + (s.reps || 0) : tipo === 'reps' ? (s.reps || 0) : tipo === 'tempo' ? (s.seg || 0) : (s.km || 0); }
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
// recorde ao vivo: a série j acabou de ser marcada; bate o melhor de sempre (antes deste treino) e o melhor de hoje?
function recordeAoVivo(T, e, j) {
  const x = ex(e.exId), s = e.series[j];
  if (s.tipo === 'A') return null;
  const v = principal(x.tipo, s);
  if (v <= 0) return null;
  if (!S.treinos.some(t => t.inicio < T.inicio && t.id !== T.id && t.exercicios.some(y => y.exId === e.exId))) return null;
  let hoje = 0;
  for (const y of T.exercicios) if (y.exId === e.exId) y.series.forEach((z, k) => { if (z.feito && z.tipo !== 'A' && !(y === e && k === j)) hoje = Math.max(hoje, principal(x.tipo, z)); });
  const antes = melhorAntes(e.exId, x.tipo, T.inicio, T.id);
  if (v <= Math.max(antes, hoje)) return null;
  return { nome: x.nome, serie: textoSerie(x.tipo, s), rm: x.tipo === 'kg' ? e1rm(s) : 0, antes: x.tipo === 'kg' ? antes : 0, tipo: x.tipo };
}
let tRec;
function mostrarRecorde(r) {
  const b = $('#recorde');
  b.innerHTML = `<svg viewBox="0 0 24 24" aria-hidden="true"><path d="M7 4h10v3a5 5 0 0 1-10 0V4zM7 6H4v1a3 3 0 0 0 3 3M17 6h3v1a3 3 0 0 1-3 3M12 12v4M8 20h8M9.5 16h5l.5 4h-6z"/></svg>
    <div><small>Novo recorde</small><b>${esc(r.nome)}</b><span>${esc(r.serie)}${r.rm ? ` · 1RM estimado <em>${fmtKg(Math.round(r.rm * 2) / 2)} kg</em>` : ''}${r.antes ? ` <i>(antes ${fmtKg(Math.round(r.antes * 2) / 2)} kg)</i>` : ''}</span></div>`;
  b.classList.remove('ver'); void b.offsetWidth; b.classList.add('ver');
  try { navigator.vibrate?.([60, 40, 60, 40, 120]); } catch {}
  clearTimeout(tRec); tRec = setTimeout(() => b.classList.remove('ver'), 5000);
}
// notas fixas por exercício (afinações da máquina, pega, dores), guardadas no servidor
let NOTAS = {};
function notaFixa(exId) { return NOTAS[exId] || ''; }
async function editarNotaFixa(exId) {
  const v = await modal(`<h2>Nota fixa</h2><p class="meta" style="margin:-4px 0 10px">${esc(ex(exId).nome)} · aparece sempre que fizeres este exercício</p>
    <textarea class="entrada" id="p-nota" rows="4" maxlength="500" placeholder="Ex.: banco na posição 4, pega média, cuidado com o ombro esquerdo">${esc(notaFixa(exId))}</textarea>
    <div class="linha-btn" style="justify-content:flex-end;margin-top:14px">${notaFixa(exId) ? '<button class="btn lig perigo" data-r="x" style="margin-right:auto">Apagar</button>' : ''}<button class="btn lig" data-r="0">Cancelar</button><button class="btn pri" data-r="1">Guardar</button></div>`,
    (c, f) => { setTimeout(() => $('#p-nota')?.focus(), 50); c.addEventListener('click', ev => { const b = ev.target.closest('[data-r]'); if (b) f(b.dataset.r === '1' ? $('#p-nota').value.trim() : b.dataset.r === 'x' ? '' : null); }); });
  if (v == null) return;
  if (v) NOTAS[exId] = v; else delete NOTAS[exId];
  guardar('PUT', 'definicoes/notas-ex', { id: 'notas-ex', notas: NOTAS }).catch(() => {});
  render();
}
const PIONES = '<svg viewBox="0 0 24 24" aria-hidden="true"><path d="M9 4h6l-1 6 3 3H7l3-3-1-6zM12 13v7"/></svg>';
function htmlNotaFixa(exId, grande) {
  const n = notaFixa(exId);
  return n ? `<button class="nota-fixa${grande ? ' grande' : ''}" data-a="notaFixa" data-ex="${esc(exId)}">${PIONES}<span>${esc(n)}</span></button>` : '';
}
function textoSerie(tipo, s) {
  if (!s) return '';
  if (tipo === 'kg') return s.kg != null || s.reps != null ? `${fmtKg(s.kg ?? 0)} kg × ${s.reps ?? 0}` : '';
  if (tipo === 'reps') return s.reps != null ? `${s.reps} reps` : '';
  if (tipo === 'pc') return s.reps != null ? `${s.reps} reps${s.kg ? ` +${fmtKg(s.kg)} kg` : ''}` : '';
  if (tipo === 'tempo') return s.seg != null ? `${s.seg} s` : '';
  return s.km != null || s.min != null ? `${fmtN(s.km ?? 0)} km · ${fmtN(s.min ?? 0)} min` : '';
}
// ---------- supersets ----------
// Exercícios seguidos com o mesmo valor em "ss" formam um superset.
function normalizarSS(lista) {
  const orig = lista.map(e => e.ss || null);
  for (let i = 0; i < lista.length;) {
    if (!orig[i]) { lista[i].ss = null; i++; continue; }
    let j = i; while (j + 1 < lista.length && orig[j + 1] === orig[i]) j++;
    const id = j > i ? 's' + uid() : null;
    for (let k = i; k <= j; k++) lista[k].ss = id;
    i = j + 1;
  }
}
function corSS(letra) { return letra ? ` style="--ssc:var(--ss${(letra.charCodeAt(0) - 65) % 6})"` : ''; }
function letrasSS(lista) { const m = new Map(); for (const e of lista) if (e.ss && !m.has(e.ss)) m.set(e.ss, String.fromCharCode(65 + m.size % 26)); return m; }
const ligadoAoSeguinte = (lista, i) => !!lista[i].ss && lista[i + 1]?.ss === lista[i].ss;
function alternarSS(lista, i) {
  if (!lista[i + 1]) return;
  if (ligadoAoSeguinte(lista, i)) { const velho = lista[i].ss, novo = 's' + uid(); for (let k = i + 1; k < lista.length && lista[k].ss === velho; k++) lista[k].ss = novo; }
  else { const id = lista[i].ss || 's' + uid(), velho = lista[i + 1].ss; for (let k = i + 1; k < lista.length && (k === i + 1 || (velho && lista[k].ss === velho)); k++) lista[k].ss = id; lista[i].ss = id; }
  normalizarSS(lista);
}
function primeiroNum(t) { const m = String(t ?? '').match(/\d+([.,]\d+)?/); return m ? num(m[0]) : null; }

// ---------- treino em curso ----------
function novoExTreino(exId, alvo) {
  const prev = ultimo(exId);
  const n = alvo?.series || prev?.series.length || 3;
  const series = Array.from({ length: n }, (_, j) => ({ tipo: prev?.series[j]?.tipo === 'A' ? 'A' : 'N', feito: false }));
  return { exId, nota: '', ss: alvo?.ss || null, descanso: alvo?.descanso ?? prev?.descanso ?? DEF.descanso, alvo: alvo ? { reps: alvo.reps || '', kg: alvo.kg ?? null } : null, series };
}
async function comecar(modelo) {
  if (S.ativo && !await confirmar('Já tens um treino em curso. Queres descartá-lo e começar outro?', 'Descartar e começar')) return;
  S.ativo = {
    id: uid(), nome: modelo?.nome || 'Treino', rotinaId: modelo?.rotinaId || null, inicio: Date.now(),
    exercicios: (modelo?.exercicios || []).map(e => novoExTreino(e.exId, e)),
  };
  edicao = null;
  guardarAtivo();
  if (location.hash === '#treino') render(); else ir('#treino');
  window.scrollTo(0, 0);
}
const T = () => edicao || S.ativo;
const mudou = () => { if (!edicao) guardarAtivo(); };

// série equivalente do último treino: aquecimentos com aquecimentos, as restantes pela ordem
function serieAnterior(prev, e, j) {
  if (!prev) return null;
  const aq = s => s?.tipo === 'A', eA = aq(e.series[j]);
  const ord = e.series.slice(0, j).filter(s => aq(s) === eA).length;
  const lista = prev.series.filter(s => aq(s) === eA);
  return lista[ord] || (eA ? null : lista.at(-1)) || null;
}
function placeholder(e, j, campo) {
  if (e.sugKg && e.series[j]?.tipo !== 'A') { if (campo === 'kg') return e.sugKg; if (campo === 'reps' && e.alvo) return primeiroNum(e.alvo.reps); }
  const prev = ultimo(e.exId, edicao ? edicao.inicio : Infinity, T().id);
  const p = serieAnterior(prev, e, j);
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
    : `<div class="cabeca-treino so-relogio"><span class="em-direto">Em curso</span><span class="relogio" id="relogio">${fmtRelogio(Date.now() - t.inicio)}</span><button class="btn pri" data-a="terminar">Terminar</button></div>
       <textarea class="nome-treino" data-c="nome" rows="1" aria-label="Nome do treino">${esc(t.nome)}</textarea>`;
  return cab + `<div class="resumo-vivo" id="resumo">${htmlResumo(t)}</div>` +
    (t.exercicios.length ? '' : '<p class="vazio">Ainda não há exercícios neste treino.</p>') +
    (() => { const L = letrasSS(t.exercicios); return t.exercicios.map((e, i) => htmlEx(e, i, recs.get(i), L.get(e.ss))).join(''); })() +
    `<div class="menu-op"><button class="btn pri larga" data-a="addEx">Adicionar exercício</button>
     ${edicao ? '' : '<button class="btn lig perigo larga" data-a="descartar">Descartar treino</button>'}</div>`;
}
function htmlResumo(t) {
  let v = 0, n = 0;
  const peso = pesoEm(t.inicio);
  for (const e of t.exercicios) { const x = ex(e.exId); for (const s of e.series) if (s.feito) { n++; if (s.tipo !== 'A') v += volTotal(x, s, peso); } }
  return `<div><b>${String(fmtKg(v)).replace(/(\d),(\d)/, '$1<span class="vg">,</span>$2')}<small> kg</small></b>volume</div><div><b>${n}</b>séries feitas</div><div><b>${t.exercicios.length}</b>exercícios</div>`;
}
// ---------- sobrecarga progressiva e aquecimento ----------
function topoAlvo(t) { const ns = String(t ?? '').match(/\d+([.,]\d+)?/g); return ns ? Math.max(...ns.map(num)) : null; }
function sugestao(e) {
  if (edicao || !e.alvo || !DEF.sugestoes) return null;
  const x = ex(e.exId), topo = topoAlvo(e.alvo.reps); if (!topo) return null;
  const campo = x.tipo === 'tempo' ? 'seg' : 'reps';
  if (!['kg', 'pc', 'reps', 'tempo'].includes(x.tipo)) return null;
  const sess = [];
  for (const t of S.treinos) {
    if (t.id === T().id) continue;
    const ss = t.exercicios.filter(y => y.exId === e.exId).flatMap(y => y.series).filter(s => s.tipo !== 'A');
    if (ss.length) sess.push(ss);
    if (sess.length === 2) break;
  }
  if (sess.length < 2 || sess.some(ss => ss.some(s => (s[campo] || 0) < topo))) return null;
  const kgs = sess.map(ss => Math.max(...ss.map(s => s.kg || 0)));
  if (kgs[0] !== kgs[1]) return null;
  const un = campo === 'seg' ? `${topo} s` : `${topo} repetições`;
  if (x.tipo === 'kg' || (x.tipo === 'pc' && kgs[0] > 0)) { const novo = Math.round((kgs[0] + DEF.incKg) * 100) / 100; return { kg: novo, txt: `Fizeste ${un} em todas as séries nas últimas 2 vezes com ${fmtKg(kgs[0])} kg. Sobe para ${fmtKg(novo)} kg.` }; }
  if (campo === 'seg') return { txt: `Aguentaste ${un} em todas as séries nas últimas 2 vezes. Tenta ${topo + 5} s.` };
  return { txt: `Fizeste ${un} em todas as séries nas últimas 2 vezes. Tenta ${topo + 1} por série${x.tipo === 'reps' && todosEx().some(y => y.id === e.exId + '-peso') ? ', ou passa para a versão com peso' : ''}.` };
}
function aquecimento(e) {
  const x = ex(e.exId); if (x.tipo !== 'kg') return null;
  const j = e.series.findIndex(s => s.tipo !== 'A'); if (j < 0) return null;
  const base = e.series[j].kg ?? placeholder(e, j, 'kg'); if (!base || base < 20) return null;
  const passo = base >= 40 ? 2.5 : 1, arr = v => Math.max(passo, Math.round(v / passo) * passo);
  return [[.5, 8], [.7, 5], [.85, 3]].map(([f, r]) => ({ tipo: 'A', kg: arr(base * f), reps: r, feito: false }));
}
function htmlEx(e, i, rec, letra) {
  const x = ex(e.exId), cols = COLS[x.tipo] || COLS.kg;
  const prev = ultimo(e.exId, edicao ? edicao.inicio : Infinity, T().id);
  let n = 0;
  const linhas = e.series.map((s, j) => {
    const rot = s.tipo === 'N' ? ++n : s.tipo;
    const p = serieAnterior(prev, e, j);
    const extra = s.rpe || s.nota ? `<tr class="extra"><td></td><td colspan="${cols.length + 2}">${s.rpe ? 'RPE ' + esc(fmtN(s.rpe)) : ''}${s.rpe && s.nota ? ' · ' : ''}${esc(s.nota || '')}</td></tr>` : '';
    return `<tr class="${s.feito ? 'feito' : ''}" data-s="${j}">
      <td><button class="n-serie ${s.tipo}" data-a="tipoSerie" aria-label="Série ${j + 1}, ${NOME_SERIE[s.tipo]}">${rot}</button></td>
      <td><button class="ant" data-a="usarAnt" ${p ? '' : 'disabled'}>${esc(textoSerie(x.tipo, p) || '—')}${rec === j ? '<span class="recorde">PR</span>' : ''}</button></td>
      ${cols.map(([f]) => { const ph = placeholder(e, j, f); return `<td><input class="campo" data-f="${f}" inputmode="${f === 'reps' || f === 'seg' ? 'numeric' : 'decimal'}" value="${s[f] != null ? esc(fmtN(s[f])) : ''}" placeholder="${ph != null ? esc(fmtN(ph)) : ''}" aria-label="${f}"></td>`; }).join('')}
      <td><button class="marcar" data-a="feito" aria-label="Marcar série como feita">${CHECK}</button></td></tr>${extra}`;
  }).join('');
  const alvo = e.alvo && (e.alvo.reps || e.alvo.kg) ? ` · objetivo ${esc(e.alvo.reps || '')}${e.alvo.kg ? ' a ' + fmtKg(e.alvo.kg) + ' kg' : ''}` : '';
  const lista = T().exercicios, liga = ligadoAoSeguinte(lista, i), ligaAnt = i > 0 && ligadoAoSeguinte(lista, i - 1);
  const feitas = e.series.filter(s => s.feito).length, completo = !edicao && e.series.length > 0 && feitas === e.series.length;
  const atual = !edicao && i === exAtual(lista);
  return `<section class="ex${letra ? ' ss' : ''}${liga ? ' ss-liga' : ''}${ligaAnt ? ' ss-ant' : ''}${completo ? ' completo' : ''}${atual ? ' atual' : ''}" data-i="${i}"${corSS(letra)}>
    <div class="ex-cab"><span class="ex-num">${completo ? CHECK : ''}</span><div class="tit">${letra ? `<span class="ss-et">Superset ${letra}</span>` : ''}<h3 data-a="verEx">${esc(x.nome)}</h3><span class="meta">${liga ? 'Sem descanso: segue para o próximo' : 'Descanso ' + fmtDesc(e.descanso)}${alvo}</span></div>
    ${edicao ? '' : `<span class="ex-conta" aria-label="${feitas} de ${e.series.length} séries feitas">${feitas}/${e.series.length}</span>`}<button class="btn lig" data-a="menuEx" aria-label="Opções do exercício">•••</button></div>
    ${htmlNotaFixa(e.exId)}
    <textarea class="ex-nota" rows="1" data-c="nota" placeholder="Notas deste treino">${esc(e.nota)}</textarea>
    ${(() => { const sg = !e.semSug && sugestao(e); return sg ? `<div class="dica"><span>${e.sugKg ? `Sugestão aplicada: ${fmtKg(e.sugKg)} kg.` : esc(sg.txt)}</span>${sg.kg && !e.sugKg ? `<button class="btn lig" data-a="aplicarSug" data-kg="${sg.kg}">Aplicar</button>` : ''}<button class="btn lig" data-a="fecharDica" data-k="semSug" aria-label="Dispensar">×</button></div>` : ''; })()}
    ${(() => { const aq = !e.semAq && !e.series.some(s => s.tipo === 'A') && !e.series.some(s => s.feito) && !edicao && aquecimento(e); return aq ? `<div class="dica"><span>Aquecimento sugerido: ${aq.map(s => `${fmtKg(s.kg)} kg × ${s.reps}`).join(' · ')}</span><button class="btn lig" data-a="addAquec">Adicionar</button><button class="btn lig" data-a="fecharDica" data-k="semAq" aria-label="Dispensar">×</button></div>` : ''; })()}
    <table class="series"><thead><tr><th>Série</th><th>Anterior</th>${cols.map(c => `<th>${c[1]}</th>`).join('')}<th></th></tr></thead><tbody>${linhas}</tbody></table>
    <button class="btn lig larga" data-a="addSerie">+ Adicionar série</button></section>`;
}
// o exercício em que a pessoa vai: o primeiro com séries por fazer (num superset, o que tem menos feitas)
function exAtual(lista) {
  const falta = e => e.series.some(s => !s.feito), i = lista.findIndex(falta);
  if (i < 0 || !lista[i].ss) return i;
  let m = i; const feitas = k => lista[k].series.filter(s => s.feito).length;
  for (let k = i + 1; k < lista.length && lista[k].ss === lista[i].ss; k++) if (falta(lista[k]) && feitas(k) < feitas(m)) m = k;
  return m;
}
function irPara(i) {
  const el = document.querySelector(`.ex[data-i="${i}"]`); if (!el) return;
  const linha = el.querySelector('tr:not(.feito)') || el;
  linha.scrollIntoView({ behavior: matchMedia('(prefers-reduced-motion: reduce)').matches ? 'auto' : 'smooth', block: 'center' });
}
function dtLocal(ms) { const d = new Date(ms); d.setMinutes(d.getMinutes() - d.getTimezoneOffset()); return d.toISOString().slice(0, 16); }

// ---------- descanso ----------
let desc = null, tDesc, actx;
function desbloquearAudio() { try { actx = actx || new (window.AudioContext || window.webkitAudioContext)(); if (actx.state === 'suspended') actx.resume(); } catch { } }
function bip() {
  try { if (DEF.vibrar) navigator.vibrate?.([300, 150, 300]); } catch { }
  if (!actx || !DEF.som) return;
  [0, .35, .7].forEach(d => { const o = actx.createOscillator(), g = actx.createGain(); o.frequency.value = 880; g.gain.value = .25; o.connect(g); g.connect(actx.destination); o.start(actx.currentTime + d); o.stop(actx.currentTime + d + .18); });
}
function iniciarDescanso(seg) { if (!seg) return; pedirNotif(); desc = { fim: Date.now() + seg * 1000, total: seg }; desenharDescanso(); clearInterval(tDesc); tDesc = setInterval(tickDescanso, 250); }
// notificação com a contagem do descanso (só em HTTPS, com a permissão dada)
const fHoraSeg = new Intl.DateTimeFormat('pt-PT', { hour: '2-digit', minute: '2-digit', second: '2-digit' });
const temNotif = () => window.isSecureContext && 'Notification' in window;
function pedirNotif() { if (DEF.notif && temNotif() && Notification.permission === 'default') Notification.requestPermission().catch(() => {}); }
const podeNotificar = () => DEF.notif && temNotif() && Notification.permission === 'granted' && swReg;
function proximaSerie() {
  const t = T(); if (!t) return '';
  for (const e of t.exercicios) { const j = e.series.findIndex(s => !s.feito); if (j >= 0) { const n = e.series.slice(0, j + 1).filter(s => s.tipo !== 'A').length; return `${ex(e.exId).nome}, ${e.series[j].tipo === 'A' ? 'aquecimento' : 'série ' + n}`; } }
  return '';
}
let ultNotif = 0;
function notifDescanso(forcar) {
  if (!desc || !podeNotificar() || (!document.hidden && !forcar)) return;
  if (!forcar && Date.now() - ultNotif < 1000) return; ultNotif = Date.now();
  const falta = desc.fim - Date.now(), prox = proximaSerie();
  swReg.showNotification(`Descanso ${fmtRelogio(falta + 999)}`, {
    tag: 'descanso', body: `Termina às ${fHoraSeg.format(desc.fim)}${prox ? '\nA seguir: ' + prox : ''}`, silent: true, renotify: false,
    icon: '/icone-192.png', badge: '/icone-192.png', requireInteraction: true, data: { url: '/#treino' },
    actions: [{ action: 'mais15', title: '+15 s' }, { action: 'saltar', title: 'Saltar' }],
  }).catch(() => {});
}
function notifFim() {
  if (!podeNotificar() || !document.hidden) return fecharNotif();
  const prox = proximaSerie();
  swReg.showNotification('Descanso terminado', { tag: 'descanso', body: prox ? 'A seguir: ' + prox : 'Bora para a próxima série.', renotify: true, silent: false, vibrate: [300, 150, 300], icon: '/icone-192.png', badge: '/icone-192.png', data: { url: '/#treino' } }).catch(() => {});
}
function fecharNotif() { swReg?.getNotifications({ tag: 'descanso' }).then(ns => ns.forEach(n => n.close())).catch(() => {}); }
document.addEventListener('visibilitychange', () => { if (document.hidden) notifDescanso(true); else if (desc) fecharNotif(); });
function desenharDescanso() {
  const el = $('#descanso');
  el.hidden = false;
  el.innerHTML = `<div class="barra" id="d-barra"></div><span class="tempo"><small>Descanso</small><b id="d-tempo"></b></span><button class="btn" data-d="-15">−15</button><button class="btn" data-d="15">+15</button><button class="btn" data-d="0">Saltar</button>`;
  tickDescanso();
}
function tickDescanso() {
  if (!desc) return;
  const falta = desc.fim - Date.now();
  if (falta <= 0) { bip(); notifFim(); desc = null; clearInterval(tDesc); $('#descanso').hidden = true; aviso('Descanso terminado'); return; }
  notifDescanso();
  $('#d-tempo').textContent = fmtRelogio(falta + 999);
  $('#d-barra').style.width = (100 * falta / (desc.total * 1000)) + '%';
}
function pararDescanso() { desc = null; clearInterval(tDesc); $('#descanso').hidden = true; fecharNotif(); }
$('#descanso').addEventListener('click', ev => {
  const b = ev.target.closest('[data-d]'); if (!b || !desc) return;
  const d = +b.dataset.d;
  if (!d) return pararDescanso();
  desc.fim += d * 1000; desc.total = Math.max(desc.total + d, 1); tickDescanso();
});
setInterval(() => { for (const r of [$('#relogio'), $('#relogio2')]) if (r && S.ativo && !edicao) r.textContent = fmtRelogio(Date.now() - S.ativo.inicio); }, 1000);
// manter o ecrã ligado durante o treino (só funciona em sites seguros ou com a app instalada pelo truque do Chrome)
let trinco = null;
async function manterEcra() {
  try {
    if (S.ativo && DEF.ecra && !trinco && 'wakeLock' in navigator && document.visibilityState === 'visible') { trinco = await navigator.wakeLock.request('screen'); trinco.addEventListener('release', () => { trinco = null; }); }
    else if ((!S.ativo || !DEF.ecra) && trinco) { await trinco.release(); trinco = null; }
  } catch { trinco = null; }
}

// botão de olho para ver a palavra-passe antes de a enviar
const OLHO = '<svg viewBox="0 0 24 24" aria-hidden="true"><path d="M2 12s3.6-7 10-7 10 7 10 7-3.6 7-10 7S2 12 2 12z"/><circle cx="12" cy="12" r="3"/></svg>';
const OLHO_RISCADO = '<svg viewBox="0 0 24 24" aria-hidden="true"><path d="M2 12s3.6-7 10-7 10 7 10 7-3.6 7-10 7S2 12 2 12z"/><circle cx="12" cy="12" r="3"/><path d="M4 4l16 16"/></svg>';
function olhos(raiz) {
  for (const i of raiz.querySelectorAll('input[type=password]')) {
    if (i.parentElement.classList.contains('campo-senha')) continue;
    const w = document.createElement('span'); w.className = 'campo-senha';
    i.replaceWith(w); w.append(i);
    w.insertAdjacentHTML('beforeend', `<button type="button" class="ver-senha" aria-label="Mostrar palavra-passe" aria-pressed="false">${OLHO}</button>`);
  }
}
document.addEventListener('click', ev => {
  const b = ev.target.closest('.ver-senha'); if (!b) return;
  ev.preventDefault(); ev.stopPropagation();
  const i = b.parentElement.querySelector('input'), ver = i.type === 'password';
  i.type = ver ? 'text' : 'password';
  b.innerHTML = ver ? OLHO_RISCADO : OLHO;
  b.setAttribute('aria-label', ver ? 'Esconder palavra-passe' : 'Mostrar palavra-passe'); b.setAttribute('aria-pressed', String(ver));
}, true);
// ---------- modal ----------
let fecharModal = null;
// Cada menu aberto ocupa uma entrada no histórico do browser, para o botão "voltar" do telemóvel o fechar.
let esperaVoltar = null, fimEspera = null, modalPeloVoltar = false;
function esperar() { return esperaVoltar || Promise.resolve(); }
function modal(html, aoAbrir) {
  return new Promise(res => esperar().then(() => {
    const m = $('#modal');
    m.innerHTML = `<div class="caixa" role="dialog" aria-modal="true">${html}</div>`;
    olhos(m);
    m.hidden = false;
    document.body.style.overflow = 'hidden';
    history.pushState({ d: dAtual, modal: true }, '', location.hash || '#');
    fecharModal = v => {
      m.hidden = true; m.innerHTML = ''; document.body.style.overflow = ''; fecharModal = null;
      if (!modalPeloVoltar) { esperaVoltar = new Promise(r => { fimEspera = r; }); history.back(); }
      modalPeloVoltar = false;
      res(v);
    };
    aoAbrir?.(m.firstElementChild, fecharModal);
    m.querySelector('input:not([type=checkbox]),select,button')?.focus({ preventScroll: true });
  }));
}
window.addEventListener('popstate', () => {
  if (fimEspera) { const r = fimEspera; fimEspera = null; esperaVoltar = null; r(); return; }
  if (fecharModal) { modalPeloVoltar = true; fecharModal(null); }
});
$('#modal').addEventListener('click', ev => { if (ev.target.id === 'modal') fecharModal?.(null); });
document.addEventListener('keydown', ev => { if (ev.key === 'Escape' && fecharModal) fecharModal(null); });
function confirmar(texto, sim = 'Confirmar', perigo = true) {
  return modal(`<p style="font-size:17px;margin:4px 0 18px">${esc(texto)}</p><div class="linha-btn" style="justify-content:flex-end"><button class="btn lig" data-r="0">Cancelar</button><button class="btn ${perigo ? 'perigo' : 'pri'}" data-r="1">${esc(sim)}</button></div>`,
    (c, f) => c.addEventListener('click', ev => { const b = ev.target.closest('[data-r]'); if (b) f(b.dataset.r === '1'); }));
}
// teclado do telemóvel: as janelas sobem acima dele e o campo focado fica à vista
{
  const vv = window.visualViewport;
  const ajustar = () => { const t = vv ? Math.max(0, innerHeight - vv.height - vv.offsetTop) : 0; document.documentElement.style.setProperty('--teclado', t + 'px'); };
  vv?.addEventListener('resize', ajustar); vv?.addEventListener('scroll', ajustar);
  document.addEventListener('focusin', ev => {
    const c = ev.target; if (!c.matches?.('input:not([type=checkbox]):not([type=file]),textarea,select')) return;
    setTimeout(() => {
      const r = c.getBoundingClientRect(), alto = vv ? vv.height + vv.offsetTop : innerHeight, baixo = alto - 70; // 70 px: barra de descanso/navegação
      if (r.bottom > baixo || r.top < 60) c.scrollIntoView({ block: 'center', behavior: 'smooth' });
    }, 350);
  });
}
function fecharPop() { document.querySelector('.pop-serie')?.remove(); document.removeEventListener('pointerdown', fecharPopFora, true); }
function fecharPopFora(ev) { if (!ev.target.closest('.pop-serie')) fecharPop(); }
function pedirTexto(titulo, valor) {
  return modal(`<h2>${esc(titulo)}</h2><input class="entrada" id="p-texto" value="${esc(valor)}" maxlength="200">
    <div class="linha-btn" style="justify-content:flex-end;margin-top:14px"><button class="btn lig" data-r="0">Cancelar</button><button class="btn pri" data-r="1">Guardar</button></div>`,
    (c, f) => { c.addEventListener('click', ev => { const b = ev.target.closest('[data-r]'); if (b) f(b.dataset.r === '1' ? $('#p-texto').value.trim() : null); }); c.addEventListener('keydown', ev => { if (ev.key === 'Enter') f($('#p-texto').value.trim()); }); });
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
    <div class="filtros"><select class="entrada" id="p-g"><option value="">Músculos</option>${GRUPOS.map(g => `<option>${g}</option>`).join('')}</select>
    <select class="entrada" id="p-e"><option value="">Equipamento</option>${EQUIPAMENTOS.map(g => `<option>${g}</option>`).join('')}</select></div>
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
    <label class="rotulo" for="f-p">Peso corporal no volume</label><select class="entrada" id="f-p">${[[0, 'Não conta'], [.5, '50% do teu peso'], [.65, '65% (como nas flexões)'], [.85, '85% (como no agachamento)'], [1, '100% (como nas elevações)']].map(([v, t]) => `<option value="${v}" ${v === (x.pctCorp || 0) ? 'selected' : ''}>${t}</option>`).join('')}</select>
    <label class="rotulo" for="f-t">O que registas</label><select class="entrada" id="f-t">${Object.entries(TIPOS).map(([k, v]) => `<option value="${k}" ${k === x.tipo ? 'selected' : ''}>${v}</option>`).join('')}</select>
    <div class="linha-btn" style="justify-content:flex-end;margin-top:18px"><button class="btn lig" data-r="0">Cancelar</button><button class="btn pri" data-r="1">Guardar</button></div>`,
    (c, f) => c.addEventListener('click', async ev => {
      const b = ev.target.closest('[data-r]'); if (!b) return;
      if (b.dataset.r === '0') return f(null);
      const nome = $('#f-n').value.trim(); if (!nome) return aviso('Dá um nome ao exercício');
      const doc = { ...(atual || {}), id: atual?.id || 'c-' + uid(), nome, grupo: $('#f-g').value, equip: $('#f-e').value, tipo: $('#f-t').value, pctCorp: +$('#f-p').value };
      try { await guardar('PUT', 'exercicios/' + doc.id, doc); } catch { return; }
      S.exercicios = S.exercicios.filter(e => e.id !== doc.id).concat(doc); mapaEx = null;
      f(doc);
    }));
}

// ---------- vistas ----------
// ---------- treinos de toda a gente, do mais recente para o mais antigo ----------
// Os meus estão em S.treinos; os das outras contas que partilham vêm do servidor, às páginas.
const PAG_FEED = 30;
const feed = { pessoas: [], treinos: [], mais: false, lido: false, aLer: false, quem: '', ver: PAG_FEED };
async function lerFeed(seguinte) {
  if (feed.aLer) return;
  feed.aLer = true;
  try {
    const r = await api('GET', `partilhados?n=${PAG_FEED}` + (seguinte && feed.treinos.length ? '&antes=' + feed.treinos.at(-1).inicio : ''));
    const antes = JSON.stringify([feed.pessoas, feed.treinos, feed.lido]);
    feed.treinos = seguinte ? feed.treinos.concat(r.treinos) : r.treinos;
    feed.pessoas = r.pessoas; feed.mais = r.mais; feed.lido = true;
    if (feed.quem && feed.quem !== 'eu' && !r.pessoas.some(p => p.id === +feed.quem)) feed.quem = '';
    if (['treinos', 'amigo'].includes(secaoAtual()) && JSON.stringify([feed.pessoas, feed.treinos, feed.lido]) !== antes) redesenhar();
  } catch (e) { if (secaoAtual() === 'treinos') aviso('Não consegui ver os treinos dos outros: ' + e.message); }
  finally { feed.aLer = false; }
}
const nomeMeu = () => S.conta?.perfil?.nome || S.conta?.nome || 'Eu';
const pessoa = id => feed.pessoas.find(p => p.id === id)?.nome || '';
// exercício do treino de outra pessoa: os que ela criou trazem o nome e o tipo consigo
const exOutro = (id, e) => e.nome ? { id, nome: e.nome, grupo: e.grupo || '', tipo: COLS[e.tipo] ? e.tipo : 'kg' } : ex(id);
function melhorSerie(tipo, series) { let m = null, mv = -1; for (const s of series) if (s.tipo !== 'A') { const v = principal(tipo, s); if (v > mv) { mv = v; m = s; } } return m || series[0]; }
function quandoFoi(ms) {
  const dias = Math.round((new Date(diaLocal(Date.now()) + 'T12:00') - new Date(diaLocal(ms) + 'T12:00')) / 864e5);
  return (dias === 0 ? 'Hoje' : dias === 1 ? 'Ontem' : fData.format(ms).replace(/^./, c => c.toUpperCase())) + ', ' + fHora.format(ms);
}
function cartaoFeed(t) {
  const meu = !t.pessoa, nome = meu ? nomeMeu() : pessoa(t.pessoa), exDe = meu ? ex : exOutro;
  let v = 0, n = 0;
  if (meu) ({ v, n } = estatTreino(t));
  else for (const e of t.exercicios) { const x = exDe(e.exId, e); for (const s of e.series) { n++; if (s.tipo !== 'A') v += volTotal(x, s, 0); } }
  const MAX = 4, resto = t.exercicios.length - MAX;
  return `<a class="cartao clic feed${meu ? ' meu' : ''}" href="${meu ? '#treinoH/' + esc(t.id) : `#amigo/${t.pessoa}/${esc(t.id)}`}">
    <span class="feed-quem"><span class="avatar" aria-hidden="true">${esc([...nome][0]?.toUpperCase() || '?')}</span><span><b>${esc(nome)}${meu ? ' <small>(tu)</small>' : ''}</b><span class="meta">${esc(quandoFoi(t.inicio))}</span></span>${t.prs ? `<span class="recorde">${t.prs} PR</span>` : ''}</span>
    <h3>${esc(t.nome)}</h3>
    <span class="feed-num"><span><b>${fmtDur(t.fim - t.inicio)}</b>duração</span>${v ? `<span><b>${fmtKg(v)} kg</b>volume</span>` : ''}<span><b>${n}</b>${n === 1 ? 'série' : 'séries'}</span></span>
    <span class="feed-exs">${t.exercicios.slice(0, MAX).map(e => { const x = exDe(e.exId, e); return `<span><span>${e.series.length} × ${esc(x.nome)}</span><em>${esc(textoSerie(x.tipo, melhorSerie(x.tipo, e.series)))}</em></span>`; }).join('')}${resto > 0 ? `<span class="meta">e mais ${resto} ${resto === 1 ? 'exercício' : 'exercícios'}</span>` : ''}</span></a>`;
}
function vTreinos() {
  const q = feed.quem, ate = feed.mais ? feed.treinos.at(-1)?.inicio ?? Infinity : -Infinity;
  const outros = q === 'eu' ? [] : feed.treinos.filter(t => !q || t.pessoa === +q);
  const meus = q && q !== 'eu' ? [] : S.treinos.filter(t => q === 'eu' || t.inicio >= ate); // os outros só estão lidos até `ate`
  const lista = [...meus, ...outros].sort((a, b) => b.inicio - a.inicio);
  const ha = lista.length > feed.ver || (q !== 'eu' && feed.mais);
  const filtro = feed.pessoas.length ? `<div class="tabs quem">${[['', 'Todos'], ['eu', 'Só os meus'], ...feed.pessoas.map(p => [String(p.id), p.nome])].map(([k, n]) => `<button class="${q === k ? 'on' : ''}" data-a="feedQuem" data-q="${k}">${esc(n)}</button>`).join('')}</div>` : '';
  const sub = feed.pessoas.length ? `Os teus e os de ${feed.pessoas.length === 1 ? '1 pessoa' : feed.pessoas.length + ' pessoas'}, do mais recente para o mais antigo` : 'Do mais recente para o mais antigo';
  return `<div class="topo"><div><h1>Treinos</h1><p>${sub}</p></div></div>${filtro}
    ${lista.slice(0, feed.ver).map(cartaoFeed).join('') || '<p class="vazio">Ainda não há treinos terminados. Começa um em Rotinas.</p>'}
    ${ha ? '<button class="btn larga" data-a="feedMais">Ver mais antigos</button>' : ''}`;
}
function vAmigo(p, id) {
  const t = feed.treinos.find(x => x.pessoa === +p && x.id === id);
  const volta = `<button class="voltar" data-a="voltarFeed"><svg viewBox="0 0 24 24" aria-hidden="true"><path d="M15 6l-6 6 6 6"/></svg>Voltar</button>`;
  if (!t) { if (!feed.lido) lerFeed(); return volta + `<p class="vazio">${feed.lido ? 'Este treino já não está disponível.' : 'A carregar…'}</p>`; }
  let v = 0, n = 0;
  for (const e of t.exercicios) { const x = exOutro(e.exId, e); for (const s of e.series) { n++; if (s.tipo !== 'A') v += volTotal(x, s, 0); } }
  return `${volta}<div class="topo"><div><h1>${esc(t.nome)}</h1><p>${esc(pessoa(t.pessoa))} · ${esc(fDataAno.format(t.inicio))}, ${esc(fHora.format(t.inicio))}</p></div></div>
    <div class="numeros"><div><b>${fmtDur(t.fim - t.inicio)}</b><span>duração</span></div>${v ? `<div><b>${fmtKg(v)}</b><span>kg de volume</span></div>` : ''}<div><b>${n}</b><span>séries</span></div>${t.prs ? `<div><b style="color:var(--verm)">${t.prs}</b><span>${t.prs === 1 ? 'recorde' : 'recordes'}</span></div>` : ''}</div>
    ${htmlExFeitos(t, exOutro, false)}`;
}

// ---------- instalar como aplicação ----------
let pedidoInstalar = null;
const instalada = () => matchMedia('(display-mode: standalone)').matches || matchMedia('(display-mode: window-controls-overlay)').matches || navigator.standalone === true;
function lerLocal(k) { try { return localStorage.getItem(k); } catch { return null; } }
function gravarLocal(k, v) { try { localStorage.setItem(k, v); } catch { } }
window.addEventListener('beforeinstallprompt', ev => { ev.preventDefault(); pedidoInstalar = ev; if (location.hash === '#definicoes') render(); });
window.addEventListener('appinstalled', () => { pedidoInstalar = null; aviso('Aplicação instalada'); render(); });
let swReg = null;
if ('serviceWorker' in navigator && window.isSecureContext) {
  navigator.serviceWorker.register('/sw.js').then(r => { swReg = r; }).catch(() => {});
  navigator.serviceWorker.addEventListener('message', ev => {
    if (ev.data?.ir && location.hash !== ev.data.ir) location.hash = ev.data.ir;
    const a = ev.data?.descanso; if (!a || !desc) return;
    if (a === 'saltar') pararDescanso(); else if (a === 'mais15') { desc.fim += 15000; desc.total += 15; tickDescanso(); notifDescanso(true); }
  });
}
function ajudaInstalar() {
  const origem = location.origin, seguro = window.isSecureContext;
  if (seguro) return modal(`<button class="btn lig fechar" data-r="x">Fechar</button><h2>Como instalar</h2>
    ${pedidoInstalar ? '<p><button class="btn pri" data-a="instalarJa">Instalar agora</button></p>' : ''}
    <h3>Telemóvel Android (Chrome)</h3><ol><li>Menu <b>⋮</b> → <b>Instalar app</b> (ou <b>Adicionar ao ecrã principal</b> → <b>Instalar</b>).</li></ol>
    <h3>Computador (Chrome ou Edge)</h3><ol><li>Ícone de instalar no fim da barra de endereço, ou menu <b>⋮</b> → <b>Transmitir, guardar e partilhar</b> → <b>Instalar página como app</b>.</li></ol>
    <p class="meta">iPhone: Safari → partilhar → <b>Adicionar ao ecrã principal</b>.</p>`,
    (c, f) => c.addEventListener('click', ev => { const b = ev.target.closest('[data-a="instalarJa"]'); if (b && pedidoInstalar) { pedidoInstalar.prompt(); f(null); } else if (ev.target.closest('[data-r]')) f(null); }));
  return modal(`<button class="btn lig fechar" data-r="x">Fechar</button><h2>Como instalar</h2>
    <p>A forma recomendada é abrires a aplicação pelo endereço do Tailscale (<b>https://…ts.net</b>, ver o guia 4 no repositório): aí instala-se normalmente, sem truques.</p>
    ${seguro ? '' : `<p>Os browsers só instalam aplicações de sites seguros (HTTPS). Como esta aplicação corre no teu portátil, em <b>${esc(origem)}</b>, há duas formas de a ter como app.</p>`}
    <h3>No computador (Chrome ou Edge)</h3>
    <ol><li>Abre ${esc(origem)} no Chrome.</li><li>Menu <b>⋮</b> → <b>Transmitir, guardar e partilhar</b> → <b>Criar atalho…</b></li><li>Marca <b>Abrir como janela</b> e carrega em <b>Criar</b>.</li></ol>
    <p class="meta">Fica com um ícone no ambiente de trabalho e no menu Iniciar, e abre numa janela só dela. No Edge: menu <b>…</b> → <b>Mais ferramentas</b> → <b>Afixar na barra de tarefas</b>.</p>
    <h3>No telemóvel Android (Chrome)</h3>
    <p>Para aparecer a opção <b>Instalar</b> (e não só "Criar atalho"), diz ao Chrome que o teu servidor de casa é de confiança:</p>
    <ol><li>Na barra de endereço escreve <b>chrome://flags</b>.</li><li>Procura <b>Insecure origins treated as secure</b>.</li><li>Na caixa de texto escreve <b>${esc(origem)}</b> e muda para <b>Enabled</b>.</li><li>Toca em <b>Relaunch</b>.</li><li>Volta à aplicação → <b>⋮</b> → <b>Instalar app</b>.</li></ol>
    <p class="meta">Isto só afeta este endereço. O mesmo truque funciona no Chrome do computador, se preferires a instalação completa. No iPhone: Safari → partilhar → <b>Adicionar ao ecrã principal</b>.</p>`,
    (c, f) => c.addEventListener('click', ev => { if (ev.target.closest('[data-r]')) f(null); }));
}
function semRotinas() {
  return `<div class="cartao"><p style="margin-top:0">Ainda não tens rotinas. Uma rotina é um plano de treino que repetes, por exemplo "Pernas" ou "Superior".</p>
    <div class="linha-btn"><a class="btn pri" href="#rotina/nova">Criar rotina</a><button class="btn" data-a="exemplos">Usar 4 rotinas de exemplo</button></div></div>`;
}
function cartaoRotina(r) {
  const n = r.exercicios.length, grupos = [...new Set(r.exercicios.map(e => ex(e.exId).grupo).filter(Boolean))];
  const meta = n ? `${n} ${n === 1 ? 'exercício' : 'exercícios'}${grupos.length ? ' · ' + grupos.slice(0, 3).join(', ') + (grupos.length > 3 ? '…' : '') : ''}` : 'Sem exercícios';
  return `<div class="rot-linha" data-id="${esc(r.id)}"><div class="info"><b>${esc(r.nome)}</b><span class="meta">${esc(meta)}</span></div>
    <button class="btn lig mais" data-a="menuRot" aria-label="Opções da rotina">•••</button><button class="btn pri" data-a="comecarRot" data-id="${esc(r.id)}">Começar</button></div>`;
}
function estatTreino(t) {
  let v = 0, n = 0;
  const peso = pesoEm(t.inicio);
  for (const e of t.exercicios) { const x = ex(e.exId); for (const s of e.series) { n++; if (s.tipo !== 'A') v += volTotal(x, s, peso); } }
  return { v, n };
}
function cartaoTreino(t) {
  const { v } = estatTreino(t), nr = t.prs || 0;
  return `<a class="cartao clic" style="display:block;color:inherit;text-decoration:none" href="#treinoH/${esc(t.id)}">
    <h3>${esc(t.nome)}</h3><div class="meta">${esc(fData.format(t.inicio))} · <b>${fmtDur(t.fim - t.inicio)}</b>${v ? ` · <b>${fmtKg(v)} kg</b>` : ''}${nr ? ` · <span class="recorde">${nr} PR</span>` : ''}</div>
    <p class="lista-ex" style="margin-top:6px">${t.exercicios.map(e => `${e.series.length} × ${esc(ex(e.exId).nome)}`).join('<br>')}</p></a>`;
}

function avisoDisco() {
  if (!S.conta?.admin) return '';
  if (!estadoCopias) { lerEstadoCopias(); return ''; }
  const e = estadoCopias;
  if (!e.disco_configurado || (!e.disco_erro && e.disco && Date.now() - e.disco * 1000 < 2 * 864e5)) return '';
  const txt = e.disco_erro ? (e.disco_erro.includes('não está ligado') ? 'O disco das cópias não estava ligado na última cópia.' : 'A última cópia para o disco externo falhou.') : 'Há mais de 2 dias que não se faz cópia para o disco externo.';
  return `<a class="cartao clic aviso-disco" href="#definicoes"><span><b>${txt}</b><span class="meta">Confirma que o disco está ligado à corrente e ao portátil. A cópia seguinte é às 03:30.</span></span><span aria-hidden="true">›</span></a>`;
}
// ---------- ordem das rotinas ----------
let ordenando = false;
function ordenarRotinas() { S.rotinas.sort((a, b) => (a.ordem ?? 0) - (b.ordem ?? 0) || a.nome.localeCompare(b.nome)); }
const proximaOrdem = () => Math.max(-1, ...S.rotinas.map(r => r.ordem ?? 0)) + 1;
function gravarOrdem(ids) {
  const mapa = new Map(S.rotinas.map(r => [r.id, r]));
  ids.forEach((id, k) => { const r = mapa.get(id); if (r && r.ordem !== k) { r.ordem = k; guardar('PUT', 'rotinas/' + r.id, r).catch(() => aviso('Não consegui guardar a ordem')); } });
  ordenarRotinas();
}
function linhaOrdenar(r, k, n) {
  return `<div class="rot-linha ordenar" data-id="${esc(r.id)}"><span class="pega" aria-hidden="true"><svg viewBox="0 0 24 24"><path d="M8 6h2v2H8zM14 6h2v2h-2zM8 11h2v2H8zM14 11h2v2h-2zM8 16h2v2H8zM14 16h2v2h-2z"/></svg></span>
    <div class="info"><b>${esc(r.nome)}</b></div>
    <button class="btn lig" data-a="rotOrdemMover" data-d="-1" aria-label="Subir" ${k ? '' : 'disabled'}>↑</button><button class="btn lig" data-a="rotOrdemMover" data-d="1" aria-label="Descer" ${k < n - 1 ? '' : 'disabled'}>↓</button></div>`;
}
function vRotinas() {
  if (S.rotinas.length < 2) ordenando = false;
  const botoes = ordenando ? '<button class="btn pri" data-a="rotOrdenar">Concluído</button>'
    : `${S.rotinas.length > 1 ? '<button class="btn lig" data-a="rotOrdenar">Ordenar</button>' : ''}<a class="btn pri" href="#rotina/nova">Nova rotina</a>`;
  return avisoDisco() + `<div class="topo"><div><h1>Rotinas</h1><p>${ordenando ? 'Arrasta pela pega ou usa as setas' : `${S.rotinas.length} ${S.rotinas.length === 1 ? 'rotina' : 'rotinas'}, sem limite`}</p></div><div class="linha-btn">${botoes}</div></div>
    ${ordenando || S.ativo ? '' : '<button class="btn larga vazio-btn" data-a="vazio">Começar treino vazio</button>'}
    ${S.rotinas.length ? `<div class="lista-rot${ordenando ? ' a-ordenar' : ''}">${ordenando ? S.rotinas.map((r, k) => linhaOrdenar(r, k, S.rotinas.length)).join('') : S.rotinas.map(cartaoRotina).join('')}</div>` : semRotinas()}`;
}
// arrastar (dedo ou rato) pela pega
{
  let arr = null;
  document.addEventListener('pointerdown', ev => {
    const pega = ev.target.closest('.a-ordenar .pega'); if (!pega) return;
    ev.preventDefault();
    const linha = pega.closest('.rot-linha');
    arr = { linha, lista: linha.parentElement, id: ev.pointerId, ordemInicial: [...linha.parentElement.children].map(l => l.dataset.id) };
    linha.classList.add('a-arrastar'); pega.setPointerCapture(ev.pointerId);
  });
  document.addEventListener('pointermove', ev => {
    if (!arr || ev.pointerId !== arr.id) return;
    const outras = [...arr.lista.children].filter(l => l !== arr.linha);
    const antes = outras.find(l => { const b = l.getBoundingClientRect(); return ev.clientY < b.top + b.height / 2; });
    if (antes) { if (arr.linha.nextElementSibling !== antes) arr.lista.insertBefore(arr.linha, antes); }
    else if (arr.lista.lastElementChild !== arr.linha) arr.lista.appendChild(arr.linha);
    // deslocar a página quando se arrasta perto das margens
    if (ev.clientY < 80) scrollBy(0, -8); else if (ev.clientY > innerHeight - 120) scrollBy(0, 8);
  });
  const largar = ev => {
    if (!arr || ev.pointerId !== arr.id) return;
    const ids = [...arr.lista.children].map(l => l.dataset.id), mudou = ids.join() !== arr.ordemInicial.join();
    arr.linha.classList.remove('a-arrastar'); arr = null;
    if (mudou) { gravarOrdem(ids); render(); }
  };
  document.addEventListener('pointerup', largar);
  document.addEventListener('pointercancel', largar);
}
function vRotina(id) {
  if (!rotEd || rotEd.id !== id && !(id === 'nova' && rotEd.nova)) {
    const r = S.rotinas.find(x => x.id === id);
    rotEd = r ? copia(r) : { id: uid(), nova: true, nome: '', notas: '', exercicios: [], ordem: proximaOrdem() };
  }
  const r = rotEd;
  return `<div class="topo"><h1>${r.nova ? 'Nova rotina' : 'Editar rotina'}</h1><div class="linha-btn"><button class="btn lig" data-a="rotCancelar">Cancelar</button><button class="btn pri" data-a="rotGuardar">Guardar</button></div></div>
    <label class="rotulo" for="r-n">Nome</label><input class="entrada" id="r-n" data-r="nome" value="${esc(r.nome)}" placeholder="Ex.: Pernas e glúteos" maxlength="60">
    <label class="rotulo" for="r-o">Notas</label><input class="entrada" id="r-o" data-r="notas" value="${esc(r.notas)}" placeholder="Opcional">
    <div class="secao"><h2>Exercícios</h2></div>
    ${(() => { const L = letrasSS(r.exercicios); return r.exercicios.map((e, i) => `<div class="rot-ex${e.ss ? ' ss' : ''}" data-i="${i}"${corSS(L.get(e.ss))}><div>${e.ss ? `<span class="ss-et">Superset ${L.get(e.ss)}</span>` : ''}<b>${esc(ex(e.exId).nome)}</b><div class="meta">${esc(ex(e.exId).grupo)}</div></div>
      <div class="linha-btn"><button class="btn lig" data-a="rotMover" data-d="-1" aria-label="Subir" ${i ? '' : 'disabled'}>↑</button><button class="btn lig" data-a="rotMover" data-d="1" aria-label="Descer" ${i < r.exercicios.length - 1 ? '' : 'disabled'}>↓</button><button class="btn lig perigo" data-a="rotRemover" aria-label="Remover">×</button></div>
      ${i < r.exercicios.length - 1 ? `<button class="btn lig ss-btn" data-a="rotSS">${ligadoAoSeguinte(r.exercicios, i) ? 'Separar do seguinte' : '+ Superset com o seguinte'}</button>` : ''}
      <div class="camp"><label>Séries<input class="campo" data-re="series" inputmode="numeric" value="${e.series ?? 3}"></label>
      <label>${ex(e.exId).tipo === 'tempo' ? 'Segundos' : 'Reps'}<input class="campo" data-re="reps" value="${esc(e.reps ?? '')}" placeholder="8-12"></label>
      ${['kg', 'pc'].includes(ex(e.exId).tipo) ? `<label>${ex(e.exId).tipo === 'pc' ? '+kg' : 'kg'}<input class="campo" data-re="kg" inputmode="decimal" value="${e.kg != null ? esc(fmtN(e.kg)) : ''}"></label>` : ''}
      <label>Descanso<select class="campo" data-re="descanso" style="max-width:110px">${DESCANSOS.map(d => `<option value="${d}" ${d === (e.descanso ?? 90) ? 'selected' : ''}>${d ? fmtDesc(d) : 'nenhum'}</option>`).join('')}</select></label></div></div>`).join(''); })() || '<p class="vazio">Sem exercícios.</p>'}
    <div class="menu-op" style="margin-top:14px"><button class="btn pri larga" data-a="rotAdd">Adicionar exercícios</button>
    ${r.nova ? '' : '<button class="btn larga" data-a="rotDuplicar">Duplicar rotina</button><button class="btn lig perigo larga" data-a="rotApagar">Apagar rotina</button>'}</div>`;
}

function vHistorico() {
  if (!S.treinos.length) return `<div class="topo"><h1>Histórico</h1></div><p class="vazio">Os teus treinos terminados aparecem aqui. Para trazer o histórico do Hevy, vai a <a href="#definicoes">Definições</a>.</p>`;
  let mes = '', h = '';
  for (const t of S.treinos) {
    const m = fMes.format(t.inicio);
    if (m !== mes) { mes = m; const n = S.treinos.filter(x => fMes.format(x.inicio) === m).length; h += `<div class="mes">${esc(m.charAt(0).toUpperCase() + m.slice(1))} · ${n} ${n === 1 ? 'treino' : 'treinos'}</div>`; }
    h += cartaoTreino(t);
  }
  return `<div class="topo"><div><h1>Histórico</h1><p>${S.treinos.length} treinos registados</p></div></div>${h}`;
}
let estadoCopias = null;
function lerEstadoCopias() {
  api('GET', 'copias').then(e => { const mudou = JSON.stringify(e) !== JSON.stringify(estadoCopias); estadoCopias = e; if (mudou && ['#definicoes', '#rotinas'].includes(location.hash)) render(); }).catch(() => {});
}
function htmlCopias() {
  const admin = S.conta?.admin;
  if (admin && !estadoCopias) lerEstadoCopias();
  const e = estadoCopias || {}, quando = seg => seg ? `${fDataAno.format(seg * 1000)}, ${fHora.format(seg * 1000)}` : 'nunca';
  const livre = b => b >= 1e12 ? fmtN(b / 1e12, 1) + ' TB' : fmtN(b / 1e9, 0) + ' GB';
  const disco = !e.disco_configurado ? 'Disco externo: <b>por configurar</b> (guia 3 no repositório)'
    : e.disco_erro ? `Disco externo: <b style="color:var(--verm)">${esc(e.disco_erro)}</b>${e.disco ? ` · última cópia ${esc(quando(e.disco))}` : ''}`
    : `Disco externo: ${esc(quando(e.disco))}${e.disco_livre ? ` · ${livre(e.disco_livre)} livres` : ''}`;
  const fora = e.fora_configurada ? '<br>' + (e.fora_erro ? `GitHub: <b style="color:var(--verm)">falhou</b> (${esc(e.fora_erro)})` : `GitHub: ${esc(quando(e.fora))}`) : '';
  return `<div class="secao"><h2>Cópias de segurança</h2></div><div class="cartao"><p class="meta" style="margin-top:0">${!admin ? 'O servidor faz uma cópia de tudo todas as noites.' : estadoCopias ? `Todas as noites às 03:30.<br>No portátil: ${esc(quando(e.local))}<br>${disco}${fora}` : 'O servidor faz uma cópia todas as noites às 03:30.'}</p>
    <p class="meta">Podes também descarregar uma cópia dos teus dados para guardares noutro sítio, ou repor uma cópia.</p>
    <div class="linha-btn"><a class="btn" href="/api/exportar" download>Descarregar cópia</a><label class="btn">Repor cópia<input type="file" accept="application/json,.json" id="importar" hidden></label></div></div>
    <div class="secao"><h2>Exportar para folha de cálculo</h2></div><div class="cartao"><p class="meta" style="margin-top:0">Ficheiros CSV que abrem no Excel ou no Google Sheets. O dos treinos usa as mesmas colunas do Hevy, por isso também serve para levar os dados para outra aplicação.</p>
    <div class="linha-btn"><button class="btn" data-a="exportarCSV">Treinos (CSV)</button><button class="btn" data-a="exportarMedidas">Medidas (CSV)</button></div></div>
    <div class="secao"><h2>Importar do Hevy</h2></div><div class="cartao importar"><p class="meta" style="margin-top:0">No Hevy: Perfil → Definições → Exportar e importar dados → Exportar treinos. Escolhe aqui o ficheiro <b>workouts.csv</b>. Podes importar várias vezes: os treinos repetidos são atualizados, não duplicados.</p>
    <label class="btn pri">Escolher ficheiro do Hevy<input type="file" accept=".csv,text/csv" id="importarHevy" hidden></label></div>`;
}
// exercícios de um treino terminado, cada um na sua caixa (`exDe` diz o nome e o tipo; `meu` = com ligação ao exercício)
function htmlExFeitos(t, exDe, meu) {
  const L = letrasSS(t.exercicios);
  return t.exercicios.map((e, i) => {
    const x = exDe(e.exId, e); let k = 0;
    return `<section class="ex visto${e.ss ? ' ss' : ''}${ligadoAoSeguinte(t.exercicios, i) ? ' ss-liga' : ''}${i && ligadoAoSeguinte(t.exercicios, i - 1) ? ' ss-ant' : ''}"${corSS(L.get(e.ss))}>
      <div class="ex-cab"><span class="ex-num"></span><div class="tit">${e.ss ? `<span class="ss-et">Superset ${L.get(e.ss)}</span>` : ''}<h3>${meu ? `<a href="#exercicio/${esc(x.id)}">${esc(x.nome)}</a>` : esc(x.nome)}</h3>${x.grupo ? `<span class="meta">${esc(x.grupo)}</span>` : ''}</div></div>
      ${e.nota ? `<p class="meta nota">${esc(e.nota)}</p>` : ''}
      <table class="det"><tbody>${e.series.map(s => `<tr><td style="width:48px"><span class="n-serie ${esc(s.tipo)}">${s.tipo === 'N' ? ++k : esc(s.tipo)}</span></td><td>${esc(textoSerie(x.tipo, s))}</td><td class="n">${s.rpe ? 'RPE ' + esc(fmtN(s.rpe)) + ' · ' : ''}${x.tipo === 'kg' && s.kg && s.reps ? '1RM ≈ ' + fmtKg(e1rm(s)) + ' kg' : ''}</td></tr>`).join('')}</tbody></table></section>`;
  }).join('');
}
function vTreinoH(id) {
  const t = S.treinos.find(x => x.id === id);
  if (!t) return '<p class="vazio">Treino não encontrado.</p>';
  const { v, n } = estatTreino(t);
  return `<button class="voltar" data-a="voltarHist"><svg viewBox="0 0 24 24" aria-hidden="true"><path d="M15 6l-6 6 6 6"/></svg>Voltar</button><div class="topo"><div><h1>${esc(t.nome)}</h1><p>${esc(fDataAno.format(t.inicio))}, ${esc(fHora.format(t.inicio))}</p></div></div>
    <div class="numeros"><div><b>${fmtDur(t.fim - t.inicio)}</b><span>duração</span></div><div><b>${fmtKg(v)}</b><span>kg de volume</span></div><div><b>${n}</b><span>séries</span></div>${t.prs ? `<div><b style="color:var(--verm)">${t.prs}</b><span>recordes</span></div>` : ''}</div>
    ${t.notas ? `<p>${esc(t.notas)}</p>` : ''}
    ${htmlExFeitos(t, ex, true)}
    <div class="menu-op"><button class="btn pri" data-a="repetir" data-id="${esc(t.id)}">Repetir este treino</button><button class="btn" data-a="editarT" data-id="${esc(t.id)}">Editar</button>
    <button class="btn" data-a="paraRotina" data-id="${esc(t.id)}">Guardar como rotina</button><button class="btn lig perigo" data-a="apagarT" data-id="${esc(t.id)}">Apagar treino</button></div>`;
}

// ---------- exportar CSV ----------
function nomeFich(b) { return `${b}-${hojeLocal()}`; }
function descarregar(texto, nome) {
  const url = URL.createObjectURL(new Blob(['\ufeff' + texto], { type: 'text/csv;charset=utf-8' }));
  const a = document.createElement('a'); a.href = url; a.download = nome; document.body.append(a); a.click(); a.remove();
  setTimeout(() => URL.revokeObjectURL(url), 5000);
}
const celCSV = v => { if (v == null || v === '') return ''; const t = String(v); return /[",\n\r]/.test(t) ? '"' + t.replace(/"/g, '""') + '"' : t; };
const linhaCSV = a => a.map(celCSV).join(',');
function isoLocal(ms) { return dtLocal(ms).replace('T', ' ') + ':00'; }
function csvTreinos() {
  const L = [linhaCSV(['title', 'start_time', 'end_time', 'description', 'exercise_title', 'superset_id', 'exercise_notes', 'set_index', 'set_type', 'weight_kg', 'reps', 'distance_km', 'duration_seconds', 'rpe', 'set_notes', 'muscle_group'])];
  const tipoH = { N: 'normal', A: 'warmup', F: 'failure', D: 'dropset' };
  for (const t of [...S.treinos].reverse()) {
    const ssNum = new Map();
    for (const e of t.exercicios) {
      const x = ex(e.exId);
      if (e.ss && !ssNum.has(e.ss)) ssNum.set(e.ss, ssNum.size);
      e.series.forEach((s, j) => L.push(linhaCSV([t.nome, isoLocal(t.inicio), isoLocal(t.fim || t.inicio), t.notas || '', x.nome, e.ss ? ssNum.get(e.ss) : '', e.nota || '', j, tipoH[s.tipo] || 'normal',
        s.kg ?? '', s.reps ?? '', s.km ?? '', s.seg ?? (s.min != null ? Math.round(s.min * 60) : ''), s.rpe ?? '', s.nota || '', x.grupo || ''])));
    }
  }
  return L.join('\r\n') + '\r\n';
}
function csvMedidas() {
  const L = [linhaCSV(['data', ...CAMPOS_MED.map(([c, t, u]) => `${t} (${u})`), 'notas'])];
  for (const m of S.medidas) L.push(linhaCSV([dtLocal(m.data).slice(0, 10), ...CAMPOS_MED.map(([c]) => m[c] ?? ''), m.notas || '']));
  return L.join('\r\n') + '\r\n';
}

// ---------- calendário e resumo semanal ----------
let calDesl = 0;
function diaLocal(ms) { return dtLocal(ms).slice(0, 10); }
function htmlResumoSemana() {
  const ini = semana(Date.now()), dAnt = new Date(ini); dAnt.setDate(dAnt.getDate() - 7);
  const daSemana = (a, b) => S.treinos.filter(t => t.inicio >= a && t.inicio < b);
  const est = ts => { const g = new Map(); let v = 0, d = 0, n = 0; for (const t of ts) { v += estatTreino(t).v; d += (t.fim || t.inicio) - t.inicio; for (const e of t.exercicios) { const k = e.series.filter(s => s.tipo !== 'A' && (s.feito !== false)).length; n += k; const gr = ex(e.exId).grupo || 'Outro'; g.set(gr, (g.get(gr) || 0) + k); } } return { n: ts.length, v, d, s: n, g, dias: new Set(ts.map(t => diaLocal(t.inicio))).size }; };
  const a = est(daSemana(ini, Infinity)), b = est(daSemana(dAnt.getTime(), ini));
  const comp = (x, y, f) => `<small class="${x >= y && x ? 'sobe' : ''}">semana passada: ${f(y)}</small>`;
  const kgT = v => v >= 1000 ? fmtN(v / 1000, 1) + ' t' : fmtKg(v) + ' kg';
  const gl = [...a.g].filter(x => x[1]).sort((p, q) => q[1] - p[1]);
  return `<div class="cartao resumo-sem"><div class="secao" style="margin:0"><h3>Esta semana</h3><span class="meta">desde ${esc(fData.format(ini))}</span></div>
    <div class="numeros"><div><b>${a.dias}</b><span>${a.dias === 1 ? 'dia de treino' : 'dias de treino'}</span>${comp(a.dias, b.dias, String)}</div><div><b>${kgT(a.v)}</b><span>volume</span>${comp(a.v, b.v, kgT)}</div><div><b>${a.s}</b><span>séries</span>${comp(a.s, b.s, String)}</div><div><b>${fmtDur(a.d)}</b><span>a treinar</span>${comp(a.d, b.d, fmtDur)}</div></div>
    ${gl.length ? `<p class="meta" style="margin-bottom:0">Séries por músculo: ${gl.map(([g, n]) => `${esc(g)} <b>${n}</b>`).join(' · ')}</p>` : '<p class="meta" style="margin-bottom:0">Ainda não treinaste esta semana.</p>'}</div>`;
}
function htmlCalendario() {
  const hoje = new Date(), m = new Date(hoje.getFullYear(), hoje.getMonth() + calDesl, 1);
  const dias = new Map(); for (const t of S.treinos) { const k = diaLocal(t.inicio); dias.set(k, (dias.get(k) || 0) + 1); }
  const nDias = new Date(m.getFullYear(), m.getMonth() + 1, 0).getDate(), vazio = (m.getDay() + 6) % 7, hojeK = hojeLocal();
  let cel = '', total = 0;
  for (let i = 0; i < vazio; i++) cel += '<span></span>';
  for (let d = 1; d <= nDias; d++) {
    const k = `${m.getFullYear()}-${String(m.getMonth() + 1).padStart(2, '0')}-${String(d).padStart(2, '0')}`, n = dias.get(k) || 0; total += n;
    cel += n ? `<button class="dia on${k === hojeK ? ' hoje' : ''}" data-a="calDia" data-dia="${k}" aria-label="${d}: ${n} ${n === 1 ? 'treino' : 'treinos'}">${d}</button>` : `<span class="dia${k === hojeK ? ' hoje' : ''}">${d}</span>`;
  }
  const nome = new Intl.DateTimeFormat('pt-PT', { month: 'long' }).format(m).replace(/^./, c => c.toUpperCase()) + ' ' + m.getFullYear();
  return `<div class="cartao calendario"><div class="cal-cab"><button class="btn lig" data-a="calMes" data-d="-1" aria-label="Mês anterior">‹</button><h3>${esc(nome)}<small>${total} ${total === 1 ? 'treino' : 'treinos'}</small></h3><button class="btn lig" data-a="calMes" data-d="1" aria-label="Mês seguinte" ${calDesl >= 0 ? 'disabled' : ''}>›</button></div>
    <div class="cal-grelha">${['S', 'T', 'Q', 'Q', 'S', 'S', 'D'].map(d => `<span class="cal-sem">${d}</span>`).join('')}${cel}</div></div>`;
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
  const pAtual = [...S.medidas].reverse().find(m => m.peso);
  return `<div class="topo"><h1>Progresso</h1></div>
    <a class="cartao clic med-resumo" href="#medidas"><span><b>${pAtual ? fmtKg(pAtual.peso) + ' kg' : 'Medidas'}</b><span class="meta">${pAtual ? 'peso a ' + esc(fDataAno.format(pAtual.data)) + ' · ver medidas' : 'Regista o teu peso e as tuas medidas'}</span></span><span aria-hidden="true">›</span></a>
    <div class="numeros"><div><b>${S.treinos.length}</b><span>treinos no total</span></div><div><b>${S.treinos.filter(t => t.inicio >= iniMes).length}</b><span>este mês</span></div><div><b>${seq}</b><span>${seq === 1 ? 'semana seguida' : 'semanas seguidas'}</span></div><div><b>${fmtN(horas, 1)}</b><span>horas a treinar</span></div></div>
    ${htmlResumoSemana()}
    ${htmlCalendario()}
    <div class="cartao"><div class="secao" style="margin:0"><h3>Últimas 12 semanas</h3></div>
      <div class="tabs">${[['n', 'Treinos'], ['v', 'Volume'], ['h', 'Horas']].map(([k, t]) => `<button class="${metSem === k ? 'on' : ''}" data-a="metSem" data-m="${k}">${t}</button>`).join('')}</div>
      <div class="semanas">${valores.map((v, i) => `<div class="col"><span class="v">${v ? fmtV(v) : ''}</span><div class="bar ${v ? '' : 'zero'}" style="height:${Math.max(2, 100 * v / max * .78)}%"></div><small>${new Date(semanas[i]).getDate()}/${new Date(semanas[i]).getMonth() + 1}</small></div>`).join('')}</div></div>
    <div class="cartao"><h3>Séries por músculo, últimos 30 dias</h3>${gl.length ? gl.map(([g, n]) => `<div class="musc"><span>${esc(g)}</span><div class="b" style="width:${100 * n / gmax}%"></div><span>${n}</span></div>`).join('') : '<p class="vazio">Sem treinos nos últimos 30 dias.</p>'}</div>
    <div class="secao"><h2>Por exercício</h2><a class="btn lig" href="#exercicios">Todos</a></div>
    ${top.length ? `<ul class="esc-lista">${top.map(([id, n]) => { const x = ex(id); return `<li data-a="abrirEx" data-id="${esc(id)}"><span class="bolinha">${esc((x.grupo || '?').slice(0, 2))}</span><span class="info">${esc(x.nome)}<small>${n} ${n === 1 ? 'treino' : 'treinos'} · melhor: ${esc(melhorTexto(id))}</small></span></li>`; }).join('')}</ul>` : '<p class="vazio">Termina o primeiro treino para veres aqui a tua evolução.</p>'}
`;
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
  const mets = x.tipo === 'kg' ? [['kg', 'Peso máximo', 'kg'], ['1rm', '1RM estimado', 'kg'], ['vol', 'Volume', 'kg']] : x.tipo === 'pc' ? [['reps', 'Reps máximas', ''], ['tot', 'Total de reps', ''], ['kg', 'Carga extra', 'kg']] : x.tipo === 'reps' ? [['reps', 'Reps máximas', ''], ['tot', 'Total de reps', '']] : x.tipo === 'tempo' ? [['seg', 'Tempo máximo', 's']] : [['km', 'Distância', 'km'], ['ritmo', 'Ritmo', 'min/km']];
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
    : x.tipo === 'pc' ? [['Mais repetições', melhorPor(id, s => s.reps || 0, s => textoSerie('pc', s))], ['Mais carga extra', melhorPor(id, s => (s.kg || 0) * 1000 + (s.reps || 0), s => s.kg ? textoSerie('pc', s) : 'sem carga')]]
    : [['Melhor marca', melhorPor(id, s => principal(x.tipo, s), s => textoSerie(x.tipo, s))]];
  return `<button class="voltar" data-a="voltar"><svg viewBox="0 0 24 24" aria-hidden="true"><path d="M15 6l-6 6 6 6"/></svg>Voltar</button><div class="topo"><div><h1>${esc(x.nome)}</h1><p>${esc(x.grupo)} · ${esc(x.equip)} · ${esc(TIPOS[x.tipo])}</p></div>
    <div class="linha-btn">${x.base || !S.exercicios.some(e => e.id === id) ? '' : `<button class="btn lig" data-a="editarEx" data-id="${esc(id)}">Editar</button><button class="btn lig perigo" data-a="apagarEx" data-id="${esc(id)}">Apagar</button>`}</div></div>
    ${htmlNotaFixa(id, true) || `<button class="btn lig nota-add" data-a="notaFixa" data-ex="${esc(id)}">${PIONES}Adicionar nota fixa</button>`}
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
  desenharLinha(el, pontosGraf, el.dataset.un, true);
}
function desenharLinha(el, pontos, un, comRecorde) {
  el._p = pontos;
  const desenha = () => {
    const W = el.clientWidth, H = el.clientHeight, p = el._p; if (!W || p.length < 2) return;
    const m = { l: 48, r: 18, t: 18, b: 30 };
    let y0 = Math.min(...p.map(q => q.y)), y1 = Math.max(...p.map(q => q.y));
    const pad = (y1 - y0) * .15 || y1 * .1 || 1; y0 = Math.max(0, y0 - pad); y1 += pad;
    const passo = (() => { const r = (y1 - y0) / 4, e = 10 ** Math.floor(Math.log10(r)), n = r / e; return (n < 1.5 ? 1 : n < 3 ? 2 : n < 7 ? 5 : 10) * e; })();
    const x0 = p[0].x, x1 = p[p.length - 1].x;
    const X = v => m.l + (W - m.l - m.r) * (v - x0) / (x1 - x0 || 1), Y = v => m.t + (H - m.t - m.b) * (1 - (v - y0) / (y1 - y0));
    let g = '';
    for (let v = Math.ceil(y0 / passo) * passo; v <= y1; v += passo) g += `<line x1="${m.l}" x2="${W - m.r}" y1="${Y(v)}" y2="${Y(v)}" stroke="var(--linha)"/><text x="${m.l - 8}" y="${Y(v) + 4}" text-anchor="end">${esc(fmtN(v, 1))}</text>`;
    const fd = new Intl.DateTimeFormat('pt-PT', x1 - x0 > 300 * 864e5 ? { month: 'short', year: 'numeric' } : { day: 'numeric', month: 'short' });
    g += `<text x="${m.l}" y="${H - 8}">${esc(fd.format(x0))}</text><text x="${W - m.r}" y="${H - 8}" text-anchor="end">${esc(fd.format(x1))}</text>`;
    const linha = p.map((q, i) => `${i ? 'L' : 'M'}${X(q.x).toFixed(1)},${Y(q.y).toFixed(1)}`).join('');
    g += `<path d="${linha}L${X(x1)},${H - m.b}L${X(x0)},${H - m.b}Z" fill="var(--azul)" opacity=".08"/><path d="${linha}" fill="none" stroke="var(--azul)" stroke-width="2.5" stroke-linejoin="round" stroke-linecap="round"/>`;
    if (p.length <= 40) g += p.map(q => `<circle cx="${X(q.x)}" cy="${Y(q.y)}" r="3" fill="var(--sup)" stroke="var(--azul)" stroke-width="2"/>`).join('');
    const top = p.reduce((a, q) => q.y >= a.y ? q : a, p[0]);
    if (comRecorde) g += `<circle cx="${X(top.x)}" cy="${Y(top.y)}" r="5" fill="var(--verm)" stroke="var(--sup)" stroke-width="2"><title>Recorde</title></circle>`;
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
    <div class="filtros"><select class="entrada" id="e-g"><option value="">Músculos</option>${GRUPOS.map(g => `<option ${filtroEx.g === g ? 'selected' : ''}>${g}</option>`).join('')}</select>
    <select class="entrada" id="e-e"><option value="">Equipamento</option>${EQUIPAMENTOS.map(g => `<option ${filtroEx.e === g ? 'selected' : ''}>${g}</option>`).join('')}</select></div>
    <ul class="esc-lista" id="e-l">${listaEx()}</ul>`;
}
function listaEx() {
  const n = s => s.toLowerCase().normalize('NFD').replace(/\p{M}/gu, '');
  const q = n(filtroEx.q.trim());
  const l = todosEx().filter(x => (!filtroEx.g || x.grupo === filtroEx.g) && (!filtroEx.e || x.equip === filtroEx.e) && (!q || n(x.nome).includes(q)));
  return l.map(x => `<li data-a="abrirEx" data-id="${esc(x.id)}"><span class="bolinha">${esc(x.grupo.slice(0, 2))}</span><span class="info">${esc(x.nome)}<small>${esc(x.grupo)} · ${esc(x.equip)}${x.base ? '' : ' · criado por ti'}</small></span></li>`).join('') || '<li class="vazio">Nenhum exercício encontrado</li>';
}

// ---------- importar do Hevy ----------
function lerCSV(txt) {
  const linhas = []; let campo = '', linha = [], aspas = false;
  for (let i = 0; i < txt.length; i++) {
    const c = txt[i];
    if (aspas) { if (c === '"') { if (txt[i + 1] === '"') { campo += '"'; i++; } else aspas = false; } else campo += c; }
    else if (c === '"') aspas = true;
    else if (c === ',') { linha.push(campo); campo = ''; }
    else if (c === '\n' || c === '\r') { if (c === '\r' && txt[i + 1] === '\n') i++; linha.push(campo); linhas.push(linha); linha = []; campo = ''; }
    else campo += c;
  }
  if (campo || linha.length) { linha.push(campo); linhas.push(linha); }
  const cab = (linhas.shift() || []).map(h => h.trim().replace(/^\uFEFF/, ''));
  return linhas.filter(l => l.length > 1).map(l => Object.fromEntries(cab.map((h, k) => [h, l[k] ?? ''])));
}
const MESES = { jan: 0, feb: 1, fev: 1, mar: 2, apr: 3, abr: 3, may: 4, mai: 4, jun: 5, jul: 6, aug: 7, ago: 7, sep: 8, set: 8, oct: 9, out: 9, nov: 10, dec: 11, dez: 11 };
function dataHevy(t) {
  // aceita "Nov 26, 2026, 7:06 AM", "26 Nov 2026, 07:06" e datas ISO
  let m = t.match(/([A-Za-z]{3})[a-z]*\.?\s+(\d{1,2}),?\s+(\d{4}),?\s+(\d{1,2}):(\d{2})\s*([AaPp][Mm])?/), d, mes, ano, h, mi, ap;
  if (m) [, mes, d, ano, h, mi, ap] = m;
  else if ((m = t.match(/(\d{1,2})\s+([A-Za-z]{3})[a-z]*\.?\s+(\d{4}),?\s+(\d{1,2}):(\d{2})\s*([AaPp][Mm])?/))) [, d, mes, ano, h, mi, ap] = m;
  else { const iso = Date.parse(t); return Number.isNaN(iso) ? null : iso; }
  const mm = MESES[mes.toLowerCase()]; if (mm == null) return null;
  h = +h; if (ap) { ap = ap.toUpperCase(); if (ap === 'PM' && h < 12) h += 12; if (ap === 'AM' && h === 12) h = 0; }
  return new Date(+ano, mm, +d, h, +mi).getTime();
}
function resumoHash(t) { let h = 5381; for (let i = 0; i < t.length; i++) h = (Math.imul(h, 33) ^ t.charCodeAt(i)) >>> 0; return h.toString(36); }
const slug = t => t.toLowerCase().normalize('NFD').replace(/\p{M}/gu, '').replace(/[^a-z0-9]+/g, '-').replace(/^-|-$/g, '').slice(0, 50);
function converterHevy(linhas) {
  const TS = { normal: 'N', warmup: 'A', failure: 'F', dropset: 'D' };
  const treinos = new Map(), novos = new Map(); let ignoradas = 0;
  for (const l of linhas) {
    const ini = dataHevy(l.start_time || ''), titulo = (l.exercise_title || '').trim();
    if (!ini || !titulo) { ignoradas++; continue; }
    const chave = (l.title || '') + '|' + l.start_time;
    let t = treinos.get(chave);
    if (!t) { const fim = dataHevy(l.end_time || '') || ini + 36e5; t = { id: 'h' + resumoHash(chave), nome: (l.title || 'Treino').trim(), inicio: ini, fim: Math.max(fim, ini + 6e4), notas: l.description || '', importado: 'hevy', exercicios: [] }; treinos.set(chave, t); }
    let exId = HEVY[titulo] ? 'b-' + HEVY[titulo] : null;
    if (!exId) { exId = 'c-hevy-' + slug(titulo); if (!S.exercicios.some(e => e.id === exId) && !novos.has(exId)) novos.set(exId, { id: exId, nome: titulo, grupo: 'Outro', equip: 'Outro', tipo: 'kg', amostras: [] }); }
    const ssId = l.superset_id !== '' && l.superset_id != null ? 'h' + l.superset_id : null;
    let e = t.exercicios[t.exercicios.length - 1];
    if (!e || e.titulo !== titulo || e.ss !== ssId) { e = { exId, nota: l.exercise_notes || '', descanso: 90, ss: ssId, series: [], titulo }; t.exercicios.push(e); }
    const s = { tipo: TS[l.set_type] || 'N', feito: true };
    const kg = num(l.weight_kg), reps = num(l.reps), km = num(l.distance_km), seg = num(l.duration_seconds), rpe = num(l.rpe);
    if (kg) s.kg = kg;
    if (reps != null) s.reps = reps;
    if (km) { s.km = km; if (seg) s.min = Math.round(seg / 6) / 10; } else if (seg) s.seg = seg;
    if (rpe) s.rpe = rpe;
    e.series.push(s);
    novos.get(exId)?.amostras.push(s);
  }
  for (const n of novos.values()) { const a = n.amostras; n.tipo = a.some(s => s.km) ? 'dist' : a.some(s => s.seg && !s.reps) ? 'tempo' : a.every(s => s.kg) ? 'kg' : 'pc'; delete n.amostras; }
  const lista = [...treinos.values()];
  for (const t of lista) { for (const e of t.exercicios) delete e.titulo; normalizarSS(t.exercicios); }
  return { treinos: lista, novos: [...novos.values()], ignoradas };
}
async function importarHevy(ficheiro) {
  let r;
  try { r = converterHevy(lerCSV(await ficheiro.text())); } catch (e) { return aviso('Não consegui ler o ficheiro: ' + e.message); }
  if (!r.treinos.length) return aviso('Não encontrei treinos neste ficheiro. Confirma que é o workouts.csv do Hevy.');
  const ids = new Set(S.treinos.map(t => t.id)), repetidos = r.treinos.filter(t => ids.has(t.id)).length;
  const datas = r.treinos.map(t => t.inicio), ini = Math.min(...datas), fim = Math.max(...datas);
  const nEx = new Set(r.treinos.flatMap(t => t.exercicios.map(e => e.exId))).size;
  const porNome = new Map(), nomesRot = new Set(S.rotinas.map(x => x.nome));
  for (const t of r.treinos.slice().sort((a, b) => b.inicio - a.inicio)) if (t.inicio > fim - 60 * 864e5 && !porNome.has(t.nome) && !nomesRot.has(t.nome)) porNome.set(t.nome, t);
  const sug = [...porNome.values()];
  const esc2 = l => l.map(x => esc(x)).join(', ');
  const ok = await modal(`<h2>Importar do Hevy</h2>
    <div class="numeros"><div><b>${r.treinos.length}</b><span>treinos</span></div><div><b>${nEx}</b><span>exercícios</span></div><div><b>${r.treinos.reduce((a, t) => a + t.exercicios.reduce((b, e) => b + e.series.length, 0), 0)}</b><span>séries</span></div></div>
    <p>De ${esc(fDataAno.format(ini))} a ${esc(fDataAno.format(fim))}.${repetidos ? ` ${repetidos} destes treinos já tinham sido importados e vão ser atualizados, sem duplicar.` : ''}</p>
    <p class="meta">${r.novos.length ? `${r.novos.length} exercícios não estão na biblioteca e vão ser criados com o nome do Hevy: ${esc2(r.novos.map(n => n.nome))}. Depois podes editá-los em Exercícios.` : 'Todos os exercícios foram reconhecidos e associados aos da biblioteca.'} Elevações e flexões com peso ficam como exercícios separados das versões sem peso.${r.ignoradas ? ` ${r.ignoradas} linhas sem data ou exercício foram ignoradas.` : ''}</p>
    ${sug.length ? `<p class="rotulo">Criar rotinas a partir dos treinos dos últimos 60 dias</p>${sug.map((t, k) => `<label class="opcao"><input type="checkbox" data-k="${k}" checked> ${esc(t.nome)} <span class="meta">(${t.exercicios.length} exercícios)</span></label>`).join('')}` : ''}
    <div class="linha-btn" style="justify-content:flex-end;margin-top:18px"><button class="btn lig" data-r="0">Cancelar</button><button class="btn pri" data-r="1">Importar</button></div>`,
    (c, f) => c.addEventListener('click', ev => { const b = ev.target.closest('[data-r]'); if (b) f(b.dataset.r === '1' ? [...c.querySelectorAll('input[data-k]:checked')].map(i => sug[+i.dataset.k]) : null); }));
  if (!ok) return;
  aviso('A importar…');
  // juntar ao que já existe para calcular os recordes de cada treino pela ordem certa
  S.exercicios = S.exercicios.concat(r.novos); mapaEx = null;
  const novosIds = new Set(r.treinos.map(t => t.id));
  S.treinos = S.treinos.filter(t => !novosIds.has(t.id)).concat(r.treinos).sort((a, b) => b.inicio - a.inicio);
  for (const t of r.treinos) t.prs = recordes(t).size;
  const rotinas = ok.map((t, k) => ({ id: uid(), nome: t.nome, notas: 'Criada a partir do Hevy.', ordem: S.rotinas.length + k,
    exercicios: t.exercicios.map(e => { const ns = e.series.filter(s => s.tipo !== 'A'), u = e.series.find(s => s.tipo === 'N') || ns[0] || e.series[0]; return { exId: e.exId, series: ns.length || e.series.length, reps: String(u.reps ?? u.seg ?? ''), kg: ex(e.exId).tipo === 'kg' ? (u.kg ?? null) : null, descanso: 90, ss: e.ss || null }; }) }));
  try { await guardar('POST', 'importar', { formato: 'treinos-v1', exercicios: r.novos, treinos: r.treinos, rotinas }); }
  catch { await carregar().catch(() => {}); render(); return; }
  await carregar(); render();
  aviso(`Importados ${r.treinos.length} treinos${rotinas.length ? ` e ${rotinas.length} rotinas` : ''}.`);
}

// ---------- medidas ----------
const CAMPOS_MED = [['peso', 'Peso', 'kg'], ['gordura', 'Gordura', '%'], ['cintura', 'Cintura', 'cm'], ['peito', 'Peito', 'cm'], ['anca', 'Anca', 'cm'], ['braco', 'Braço', 'cm'], ['coxa', 'Coxa', 'cm'], ['gemeo', 'Gémeo', 'cm']];
function pesoEm(ms) {
  let primeiro = null, antes = null;
  for (const m of S.medidas) { if (!m.peso) continue; primeiro ??= m.peso; if (m.data <= ms + 864e5) antes = m.peso; }
  return antes ?? primeiro;
}
let metMed = 'peso', medEd = null;
function hojeLocal() { const d = new Date(); d.setMinutes(d.getMinutes() - d.getTimezoneOffset()); return d.toISOString().slice(0, 10); }
function vMedidas() {
  const ult = {}; for (const m of S.medidas) for (const [c] of CAMPOS_MED) if (m[c] != null) ult[c] = m[c];
  const ed = medEd ? S.medidas.find(m => m.id === medEd) : null;
  const usados = CAMPOS_MED.filter(([c]) => S.medidas.filter(m => m[c] != null).length);
  if (!usados.some(([c]) => c === metMed)) metMed = usados[0]?.[0] || 'peso';
  const variacao = c => { const l = S.medidas.filter(m => m[c] != null); if (l.length < 2) return ''; const d = l[l.length - 1][c] - l[l.length - 2][c]; return d ? `${d > 0 ? '+' : '−'}${fmtN(Math.abs(d), 1)} desde ${fDataAno.format(l[l.length - 2].data)}` : 'igual ao registo anterior'; };
  return `<button class="voltar" data-a="voltar"><svg viewBox="0 0 24 24" aria-hidden="true"><path d="M15 6l-6 6 6 6"/></svg>Voltar</button>
    <div class="topo"><div><h1>Medidas</h1><p>O teu peso mais recente entra no volume dos exercícios de peso corporal.</p></div></div>
    ${usados.length ? `<div class="numeros">${usados.map(([c, t, u]) => `<div><b>${fmtN(ult[c], 1)}<small> ${u}</small></b><span>${t}${variacao(c) ? ' · ' + esc(variacao(c)) : ''}</span></div>`).join('')}</div>` : ''}
    <div class="cartao"><h3>${ed ? 'Editar registo' : 'Novo registo'}</h3>
      <div class="grelha-med"><label class="rotulo">Data<input class="entrada" type="date" id="m-data" value="${esc(ed ? dtLocal(ed.data).slice(0, 10) : hojeLocal())}"></label>
      ${CAMPOS_MED.map(([c, t, u]) => `<label class="rotulo">${t} (${u})<input class="entrada" id="m-${c}" inputmode="decimal" value="${ed?.[c] != null ? esc(fmtN(ed[c])) : ''}" placeholder="${ult[c] != null ? esc(fmtN(ult[c])) : ''}"></label>`).join('')}</div>
      <label class="rotulo" for="m-notas">Notas</label><input class="entrada" id="m-notas" value="${esc(ed?.notas || '')}" placeholder="Opcional (ex.: em jejum, de manhã)">
      <div class="linha-btn" style="margin-top:14px">${ed ? '<button class="btn lig" data-a="medCancelar">Cancelar</button>' : ''}<button class="btn pri" data-a="medGuardar">Guardar</button></div></div>
    ${usados.length ? `<div class="cartao"><div class="tabs">${usados.map(([c, t]) => `<button class="${metMed === c ? 'on' : ''}" data-a="metMed" data-m="${c}">${t}</button>`).join('')}</div>
      ${S.medidas.filter(m => m[metMed] != null).length > 1 ? `<div class="fig" id="graf-med" data-un="${esc(CAMPOS_MED.find(x => x[0] === metMed)[2])}"></div>` : '<p class="meta">O gráfico aparece a partir do segundo registo.</p>'}</div>
    <div class="secao"><h2>Registos</h2></div>
    ${[...S.medidas].reverse().map(m => `<div class="cartao med-reg"><div><b>${esc(fDataAno.format(m.data))}</b><p class="meta" style="margin:2px 0 0">${CAMPOS_MED.filter(([c]) => m[c] != null).map(([c, t, u]) => `${t} ${esc(fmtN(m[c], 1))} ${u}`).join(' · ')}${m.notas ? ' · ' + esc(m.notas) : ''}</p></div>
      <div class="linha-btn"><button class="btn lig" data-a="medEditar" data-id="${esc(m.id)}">Editar</button><button class="btn lig perigo" data-a="medApagar" data-id="${esc(m.id)}">Apagar</button></div></div>`).join('')}` : '<p class="vazio">Ainda não tens registos. Começa pelo peso: é o que entra no volume dos treinos.</p>'}`;
}
function desenharMedidas() {
  const el = $('#graf-med'); if (!el) return;
  desenharLinha(el, S.medidas.filter(m => m[metMed] != null).map(m => ({ x: m.data, y: m[metMed] })), el.dataset.un, false);
}

// ---------- definições ----------
const DEF_BASE = { id: 'geral', cor: '', tema: 'auto', descanso: 90, incKg: 2.5, sugestoes: true, som: true, vibrar: true, ecra: true, notif: true };
let DEF = { ...DEF_BASE };
try { const g = JSON.parse(lerLocal('definicoes') || 'null'); if (g) DEF = { ...DEF, ...g }; } catch { }
const CORES = [['', 'Laranja'], ['#d7263d', 'Vermelho'], ['#d6336c', 'Rosa'], ['#7b4fd6', 'Roxo'], ['#2563eb', 'Azul'], ['#0e9f9a', 'Turquesa'], ['#2f9e44', 'Verde'], ['#c98a00', 'Mostarda']];
function aplicarDef() {
  const r = document.documentElement.style;
  const por = (k, v) => v ? r.setProperty(k, v) : r.removeProperty(k); // sem valor: fica o laranja do estilo.css
  const cor = /^#[0-9a-f]{6}$/i.test(DEF.cor) ? DEF.cor.toLowerCase() : '', c = cor && paletaDestaque(cor, false), e = cor && paletaDestaque(cor, true);
  const par = k => cor && `light-dark(${k(c)},${k(e)})`;
  por('--acc', par(p => p.acc)); por('--acc-ink', par(p => p.tinta)); por('--acc-f', cor && 'color-mix(in srgb,var(--acc) 16%,var(--bg))');
  for (let i = 0; i < 6; i++) por('--ss' + i, par(p => p.ss[i]));
  r.colorScheme = DEF.tema === 'claro' ? 'light' : DEF.tema === 'escuro' ? 'dark' : '';
  if (DEF.tema === 'auto') document.documentElement.removeAttribute('data-theme'); else document.documentElement.dataset.theme = DEF.tema === 'claro' ? 'light' : 'dark';
  gravarLocal('definicoes', JSON.stringify(DEF));
}
aplicarDef();
let tDef, largarDef = null;
function mudarDef(k, v) {
  DEF[k] = v; aplicarDef(); clearTimeout(tDef);
  largarDef ??= reter('definicoes/geral');
  tDef = setTimeout(() => { const l = largarDef; largarDef = null; guardar('PUT', 'definicoes/geral', DEF).catch(() => {}); l(); }, 150);
}
function vDefinicoes() {
  const p = pesoEm(Date.now());
  const caixa = (k, t, d) => `<label class="opcao"><input type="checkbox" data-def="${k}" ${DEF[k] ? 'checked' : ''}> <span>${t}${d ? `<span class="meta" style="display:block">${d}</span>` : ''}</span></label>`;
  return `<button class="voltar" data-a="voltar"><svg viewBox="0 0 24 24" aria-hidden="true"><path d="M15 6l-6 6 6 6"/></svg>Voltar</button>
    <div class="topo"><h1>Definições</h1></div>
    <a class="cartao clic med-resumo" href="#perfil"><span><b>Perfil</b><span class="meta">${esc(S.conta?.perfil?.nome || '@' + (S.conta?.nome || ''))} · dados pessoais, palavra-passe e sessão</span></span><span aria-hidden="true">›</span></a>
    ${S.conta?.admin ? `<a class="cartao clic med-resumo" href="#contas"><span><b>Contas</b><span class="meta">Gerir as contas dos outros e a criação de contas novas</span></span><span aria-hidden="true">›</span></a>` : ''}
    <div class="cartao"><h3>Partilha</h3><label class="opcao"><input type="checkbox" id="partilha" ${S.conta?.partilha ? 'checked' : ''}> <span>Mostrar os meus treinos às outras contas<span class="meta" style="display:block">Aparecem no menu Treinos de quem tem conta nesta BIGorna: nome, data, exercícios e séries. As notas, o peso, as medidas e o perfil nunca são mostrados.</span></span></label></div>
    <div class="cartao"><h3>Cor de destaque</h3><div class="cores">${CORES.map(([c, t]) => `<button class="cor ${DEF.cor === c ? 'on' : ''}" data-a="defCor" data-c="${c}" style="--c:${c || '#c63f0b'}" aria-label="${t}" title="${t}"></button>`).join('')}
      <label class="cor outra" title="Outra cor"><input type="color" id="d-cor" value="${esc(DEF.cor || '#c63f0b')}" aria-label="Outra cor"></label></div></div>
    <div class="cartao"><h3>Tema</h3><div class="tabs">${[['auto', 'Automático'], ['claro', 'Claro'], ['escuro', 'Escuro']].map(([k, t]) => `<button class="${DEF.tema === k ? 'on' : ''}" data-a="defTema" data-t="${k}">${t}</button>`).join('')}</div></div>
    <div class="cartao"><h3>Treino</h3>
      <label class="rotulo" for="d-desc">Descanso por defeito nos exercícios novos</label><select class="entrada" id="d-desc">${DESCANSOS.map(d => `<option value="${d}" ${d === DEF.descanso ? 'selected' : ''}>${d ? fmtDesc(d) : 'Sem descanso'}</option>`).join('')}</select>
      <label class="rotulo" for="d-inc">Aumento de peso sugerido</label><select class="entrada" id="d-inc">${[0.5, 1, 1.25, 2, 2.5, 5].map(d => `<option value="${d}" ${d === DEF.incKg ? 'selected' : ''}>${fmtN(d)} kg</option>`).join('')}</select>
      ${caixa('sugestoes', 'Sugerir quando subir o peso ou as repetições', 'Aparece quando chegas ao topo das repetições da rotina em todas as séries, duas vezes seguidas.')}
      ${caixa('som', 'Som no fim do descanso')}${caixa('vibrar', 'Vibrar no fim do descanso', 'Só em telemóveis Android.')}${caixa('notif', 'Notificação com o tempo de descanso', !temNotif() ? 'Só funciona pelo endereço https do Tailscale (guia 4).' : Notification.permission === 'denied' ? 'Bloqueaste as notificações: ativa-as nas definições do Chrome para este site.' : 'Mostra a contagem quando sais da aplicação ou bloqueias o ecrã, com +15 s e Saltar.')}${caixa('ecra', 'Manter o ecrã ligado durante o treino', 'Funciona com a aplicação instalada ou com o ajuste do Chrome.')}</div>
    <a class="cartao clic med-resumo" href="#medidas"><span><b>Medidas e peso corporal</b><span class="meta">${p ? 'Peso atual: ' + fmtKg(p) + ' kg' : 'Ainda sem peso registado'}</span></span><span aria-hidden="true">›</span></a>
    ${htmlCopias()}
    <div class="secao"><h2>Aplicação</h2></div><div class="cartao"><p class="meta" style="margin-top:0">Para a teres com ícone próprio, no telemóvel ou no computador.</p><button class="btn" data-a="ajudaInstalar">Como instalar</button></div>`;
}

// ---------- perfil e contas ----------
const SEXOS = ['Feminino', 'Masculino', 'Outro', 'Prefiro não dizer'];
const OBJETIVOS = ['Ganhar força', 'Ganhar massa muscular', 'Perder gordura', 'Melhorar a resistência', 'Manter a forma e a saúde'];
const EXPERIENCIA = ['Iniciante (menos de 1 ano)', 'Intermédio (1 a 3 anos)', 'Avançado (mais de 3 anos)'];
function idade(nasc) {
  if (!nasc) return null;
  const n = new Date(nasc + 'T12:00'), h = new Date();
  if (isNaN(n)) return null;
  let a = h.getFullYear() - n.getFullYear();
  if (h.getMonth() < n.getMonth() || (h.getMonth() === n.getMonth() && h.getDate() < n.getDate())) a--;
  return a >= 0 && a < 130 ? a : null;
}
function htmlFormPerfil(p = {}) {
  const sel = (id, lista, v) => `<select class="entrada" id="${id}"><option value="">Não indicar</option>${lista.map(o => `<option ${o === v ? 'selected' : ''}>${esc(o)}</option>`).join('')}</select>`;
  const anos = idade(p.nascimento);
  return `<div class="grelha-perfil">
    <label class="rotulo">Nome<input class="entrada" id="p-nome" maxlength="60" autocomplete="given-name" value="${esc(p.nome || '')}" placeholder="Como queres ser tratada/o"></label>
    <label class="rotulo">Sexo${sel('p-sexo', SEXOS, p.sexo)}</label>
    <label class="rotulo">Data de nascimento <span id="p-idade">${anos != null ? `(${anos} anos)` : ''}</span><input class="entrada" id="p-nasc" type="date" max="${hojeLocal()}" value="${esc(p.nascimento || '')}"></label>
    <label class="rotulo">Altura (cm)<input class="entrada" id="p-altura" inputmode="decimal" value="${p.altura != null ? esc(fmtN(p.altura, 1)) : ''}"></label>
    <label class="rotulo">Objetivo principal${sel('p-obj', OBJETIVOS, p.objetivo)}</label>
    <label class="rotulo">Experiência de treino${sel('p-exp', EXPERIENCIA, p.experiencia)}</label></div>`;
}
function lerFormPerfil() {
  return { nome: $('#p-nome').value.trim(), sexo: $('#p-sexo').value, nascimento: $('#p-nasc').value, altura: num($('#p-altura').value), objetivo: $('#p-obj').value, experiencia: $('#p-exp').value };
}
async function gravarPerfil() {
  const p = lerFormPerfil();
  if (p.altura != null && (p.altura < 50 || p.altura > 260)) { aviso('A altura deve estar entre 50 e 260 cm'); return false; }
  try { const r = await guardar('PUT', 'perfil', p); S.conta.perfil = r.perfil; } catch { return false; }
  return true;
}
function vBemvindo() {
  const c = S.conta || {}, temMed = S.medidas.length > 0;
  return `<div class="topo"><div><h1>Olá, ${esc(c.perfil?.nome || c.nome)}!</h1><p>Conta-nos um pouco sobre ti. É tudo opcional e podes mudar mais tarde em Definições → Perfil.</p></div></div>
    <div class="cartao"><h3>Sobre ti</h3>${htmlFormPerfil(c.perfil)}</div>
    ${temMed ? '' : `<div class="cartao"><h3>Medidas iniciais</h3><p class="meta">Ficam como o primeiro registo em Medidas, para veres a evolução. O peso entra no volume dos exercícios de peso corporal.</p>
      <div class="grelha-med">${CAMPOS_MED.map(([k, t, u]) => `<label class="rotulo">${t} (${u})<input class="entrada" id="mi-${k}" inputmode="decimal"></label>`).join('')}</div></div>`}
    <p class="meta">Quem tem conta nesta BIGorna vê os treinos uns dos outros no menu Treinos, sem notas, peso ou medidas. Podes desligar os teus em Definições.</p>
    <div class="linha-btn fim-perfil"><button class="btn lig" data-a="perfilSaltar">Saltar</button><button class="btn pri" data-a="perfilComecar">Guardar e começar</button></div>`;
}
function vPerfil() {
  const c = S.conta || {}, p = pesoEm(Date.now());
  return `<button class="voltar" data-a="voltarDef"><svg viewBox="0 0 24 24" aria-hidden="true"><path d="M15 6l-6 6 6 6"/></svg>Voltar</button>
    <div class="topo"><div><h1>Perfil</h1><p>@${esc(c.nome)}${c.admin ? ' · conta principal' : ''}${c.criado ? ' · desde ' + esc(fDataAno.format(c.criado * 1000)) : ''}</p></div></div>
    <div class="cartao"><h3>Sobre ti</h3><p class="meta">Tudo opcional. Os outros só veem o teu nome, no menu Treinos.</p>${htmlFormPerfil(c.perfil)}
      <div class="linha-btn"><button class="btn pri" data-a="perfilGuardar">Guardar</button></div></div>
    <a class="cartao clic med-resumo" href="#medidas"><span><b>Medidas e peso corporal</b><span class="meta">${p ? 'Peso atual: ' + fmtKg(p) + ' kg' : 'Ainda sem medidas registadas'}</span></span><span aria-hidden="true">›</span></a>
    <div class="secao"><h2>Conta</h2></div>
    <div class="cartao"><h3>Mudar a palavra-passe</h3>
      <input type="text" autocomplete="username" value="${esc(c.nome)}" hidden>
      <label class="rotulo" for="c-atual">Palavra-passe atual</label><input class="entrada" id="c-atual" type="password" autocomplete="current-password">
      <label class="rotulo" for="c-nova">Nova palavra-passe (mínimo 8 caracteres)</label><input class="entrada" id="c-nova" type="password" autocomplete="new-password">
      <label class="rotulo" for="c-nova2">Repete a nova palavra-passe</label><input class="entrada" id="c-nova2" type="password" autocomplete="new-password">
      <div class="linha-btn"><button class="btn" data-a="mudarSenha">Mudar palavra-passe</button></div></div>
    <div class="cartao"><h3>Sessão</h3><p class="meta">Se entraste num telemóvel ou computador que não é teu, termina lá a sessão, ou termina-a aqui em todos os outros.</p>
      <div class="linha-btn"><button class="btn" data-a="sair">Terminar sessão</button><button class="btn lig" data-a="sairOutros">Terminar nos outros dispositivos</button></div></div>
    ${c.admin ? '' : `<div class="cartao"><h3>Apagar conta</h3><p class="meta">Apaga a conta e todos os teus treinos, rotinas e medidas. Não dá para desfazer: se quiseres guardar os dados, descarrega primeiro uma cópia em Definições.</p>
      <div class="linha-btn"><button class="btn perigo" data-a="apagarConta">Apagar a minha conta</button></div></div>`}`;
}
let listaContas = null;
function lerContas() { api('GET', 'contas').then(l => { listaContas = l; if (location.hash === '#contas') render(); }).catch(e => aviso(e.message)); }
function vContas() {
  if (!S.conta?.admin) return '<p class="vazio">Só a conta principal pode gerir contas.</p>';
  if (!listaContas) lerContas();
  const quando = s => s ? fDataAno.format(s * 1000) : 'nunca';
  return `<button class="voltar" data-a="voltarDef"><svg viewBox="0 0 24 24" aria-hidden="true"><path d="M15 6l-6 6 6 6"/></svg>Voltar</button>
    <div class="topo"><div><h1>Contas</h1><p>${listaContas ? `${listaContas.length} ${listaContas.length === 1 ? 'conta' : 'contas'}` : 'A carregar…'}</p></div></div>
    <div class="cartao"><label class="opcao"><input type="checkbox" id="reg-abertos" ${S.conta.registos_abertos ? 'checked' : ''}> <span>Permitir criar contas novas<span class="meta" style="display:block">Desliga quando os teus amigos já tiverem conta. Quem já tem conta continua a entrar normalmente.</span></span></label></div>
    ${(listaContas || []).map(u => `<div class="cartao conta-linha"><div><b>@${esc(u.nome)}</b>${u.admin ? ' <span class="meta">· conta principal (tu)</span>' : ''}
      <p class="meta" style="margin:4px 0 0">${u.treinos} ${u.treinos === 1 ? 'treino' : 'treinos'} · criada a ${esc(quando(u.criado))} · última entrada ${esc(quando(u.visto))}</p></div>
      ${u.admin ? '' : `<div class="linha-btn"><button class="btn lig" data-a="contaSenha" data-id="${u.id}" data-n="${esc(u.nome)}">Nova palavra-passe</button><button class="btn lig perigo" data-a="contaApagar" data-id="${u.id}" data-n="${esc(u.nome)}">Apagar</button></div>`}</div>`).join('')}
    <p class="meta">Se alguém se esquecer da palavra-passe, carrega em <b>Nova palavra-passe</b>: aparece uma palavra-passe temporária para lhe dares. Depois de entrar, a pessoa muda-a em Definições → Perfil.</p>`;
}
async function terminarSessao() {
  try { await fetch('/api/sair', { method: 'POST', headers: { 'Content-Type': 'application/json' }, body: 'null' }); } catch { }
  try { localStorage.removeItem('definicoes'); } catch { }
  location.href = '/entrar.html';
}

// ---------- navegação ----------
const SECAO = { medidas: 'progresso', definicoes: '', perfil: '', contas: '', bemvindo: '', treino: '', treinos: 'treinos', amigo: 'treinos', rotinas: 'rotinas', rotina: 'rotinas', historico: 'historico', treinoH: 'historico', progresso: 'progresso', exercicios: 'exercicios', exercicio: 'exercicios' };
function render() {
  let [v, arg, arg2] = (location.hash.slice(1) || 'rotinas').split('/');
  if (v === 'treino' && !edicao && !S.ativo) { // o treino acabou ou foi descartado (aqui ou noutro dispositivo)
    v = 'rotinas'; setTimeout(() => { if (secaoAtual() === 'treino' && !edicao && !S.ativo) irSecao('rotinas'); });
  }
  const id = arg ? decodeURIComponent(arg) : '';
  document.querySelectorAll('.nav a').forEach(a => a.classList.toggle('on', a.dataset.v === (v in SECAO ? SECAO[v] : 'rotinas')));
  if (v !== 'rotina') rotEd = null;
  if (v !== 'rotinas') ordenando = false;
  const html = { treino: htmlEditor, treinos: vTreinos, amigo: () => vAmigo(id, decodeURIComponent(arg2 || '')), rotinas: vRotinas, rotina: () => vRotina(id), historico: vHistorico, treinoH: () => vTreinoH(id), progresso: vProgresso, exercicios: vExercicios, exercicio: () => vExercicio(id), medidas: vMedidas, definicoes: vDefinicoes, perfil: vPerfil, contas: vContas, bemvindo: vBemvindo }[v] || vRotinas;
  const faixa = S.ativo && !edicao && v !== 'treino' ? `<a class="em-curso" href="#treino"><span>Treino em curso: <b>${esc(S.ativo.nome)}</b></span><span class="relogio" id="relogio2">${fmtRelogio(Date.now() - S.ativo.inicio)}</span></a>` : '';
  vista.innerHTML = faixa + html();
  olhos(vista);
  vista.querySelectorAll('.numeros b, .resumo-vivo b').forEach(b => { if (/\d,\d/.test(b.innerHTML) && !b.querySelector('.vg')) b.innerHTML = b.innerHTML.replace(/(\d),(\d)/g, '$1<span class="vg">,</span>$2'); });
  if (v === 'exercicio') desenharGrafico();
  if (v === 'medidas') desenharMedidas();
  if (PRINCIPAIS.includes(v)) vista.querySelector('.topo')?.insertAdjacentHTML('beforeend', '<a class="btn lig def-link" href="#definicoes" aria-label="Definições"><svg viewBox="0 0 24 24" aria-hidden="true"><path d="M19.14 12.94c.04-.3.06-.61.06-.94 0-.32-.02-.64-.07-.94l2.03-1.58a.49.49 0 0 0 .12-.61l-1.92-3.32a.488.488 0 0 0-.59-.22l-2.39.96c-.5-.38-1.03-.7-1.62-.94l-.36-2.54a.484.484 0 0 0-.48-.41h-3.84c-.24 0-.43.17-.47.41l-.36 2.54c-.59.24-1.13.57-1.62.94l-2.39-.96c-.22-.08-.47 0-.59.22L2.74 8.87c-.12.21-.08.47.12.61l2.03 1.58c-.05.3-.09.63-.09.94s.02.64.07.94l-2.03 1.58a.49.49 0 0 0-.12.61l1.92 3.32c.12.22.37.29.59.22l2.39-.96c.5.38 1.03.7 1.62.94l.36 2.54c.05.24.24.41.48.41h3.84c.24 0 .44-.17.47-.41l.36-2.54c.59-.24 1.13-.56 1.62-.94l2.39.96c.22.08.47 0 .59-.22l1.92-3.32c.12-.22.07-.47-.12-.61l-2.01-1.58zM12 15.6c-1.98 0-3.6-1.62-3.6-3.6s1.62-3.6 3.6-3.6 3.6 1.62 3.6 3.6-1.62 3.6-3.6 3.6z"/></svg></a>');
  manterEcra();
  document.title = (S.ativo && !edicao ? '● ' : '') + 'BIGorna';
}
// Navegação: Rotinas é a base. As outras secções ficam por cima dela, por isso o "voltar"
// do telemóvel leva sempre a Rotinas; os ecrãs de detalhe voltam ao ecrã de onde vieste.
const PRINCIPAIS = ['treinos', 'rotinas', 'historico', 'progresso', 'exercicios'];
const secaoAtual = () => (location.hash.slice(1) || 'rotinas').split('/')[0];
let dAtual = 0, depoisDeVoltar = null, ultimoHash = location.hash;
{
  const alvo = location.hash && location.hash !== '#' ? location.hash : '#rotinas';
  history.replaceState({ d: 0 }, '', '#rotinas');
  if (alvo !== '#rotinas') { history.pushState({ d: 1 }, '', alvo); dAtual = 1; }
}
function ir(h) { esperar().then(() => { if (location.hash !== h) location.hash = h; else render(); }); }
function voltar(alternativa) { esperar().then(() => { if (dAtual > 0) history.back(); else ir(alternativa); }); }
function irSecao(v) {
  esperar().then(() => {
    if (location.hash === '#' + v) return;
    if (v === 'rotinas') { if (dAtual > 0) history.go(-dAtual); else ir('#rotinas'); return; }
    if (dAtual === 0) return ir('#' + v);
    if (dAtual === 1) { history.replaceState({ d: 1 }, '', '#' + v); return mudouHash(); }
    depoisDeVoltar = '#' + v; history.go(-(dAtual - 1));
  });
}
function mudouHash() {
  if (history.state == null) { dAtual++; history.replaceState({ d: dAtual }, '', location.hash); }
  else dAtual = history.state.d || 0;
  if (depoisDeVoltar) { const h = depoisDeVoltar; depoisDeVoltar = null; history.replaceState({ d: dAtual }, '', h); }
  if (edicao && !location.hash.startsWith('#treino')) edicao = null;
  if (location.hash === '#treinos' && ultimoHash !== location.hash) { if (!/^#(amigo|treinoH)/.test(ultimoHash)) feed.ver = PAG_FEED; lerFeed(); }
  render();
  animarEntrada();
  if (location.hash !== ultimoHash) window.scrollTo(0, 0);
  ultimoHash = location.hash;
}
window.addEventListener('hashchange', mudouHash);
document.querySelector('.nav').addEventListener('click', ev => { const a = ev.target.closest('a[data-v]'); if (!a) return; ev.preventDefault(); irSecaoAnimado(a.dataset.v); });
// deslizar para o lado muda de secção: o ecrã acompanha o dedo e assenta com uma animação suave
const reduzMov = () => matchMedia('(prefers-reduced-motion: reduce)').matches;
const SUAVE = 'cubic-bezier(.22,.8,.3,1)';
let entrada = 0, saidaPend = null; // direção da próxima entrada animada (1 = vem da direita, -1 = da esquerda)
function animarEntrada() {
  const dir = entrada; entrada = 0;
  if (saidaPend) { saidaPend.cancel(); saidaPend = null; }
  if (!dir || reduzMov() || !vista.animate) return;
  vista.animate([{ transform: `translateX(${dir * 56}px)`, opacity: 0 }, { transform: 'none', opacity: 1 }], { duration: 320, easing: SUAVE });
}
function irSecaoAnimado(v) {
  const i = PRINCIPAIS.indexOf(secaoAtual()), j = PRINCIPAIS.indexOf(v);
  entrada = i < 0 || j < 0 || i === j ? 0 : (j > i ? 1 : -1);
  irSecao(v);
}
{
  let x0 = null, y0 = 0, t0 = 0, dx = 0, modo = null, temProx = false, ultX = 0, ultT = 0, vel = 0;
  const larg = () => vista.clientWidth || innerWidth;
  const por = (x, op) => { vista.style.transform = x ? `translateX(${x}px)` : ''; vista.style.opacity = op == null ? '' : op; };
  vista.addEventListener('touchstart', ev => {
    const t = ev.target;
    if (ev.touches.length !== 1 || fecharModal || t.closest('input,textarea,select,.tabs,.scroll,.fig,.series,.filtros,.cal-grelha,.a-ordenar') || PRINCIPAIS.indexOf(secaoAtual()) < 0) { x0 = null; return; }
    x0 = ultX = ev.touches[0].clientX; y0 = ev.touches[0].clientY; t0 = ultT = Date.now(); dx = 0; vel = 0; modo = null;
    vista.getAnimations?.().forEach(a => a.cancel());
  }, { passive: true });
  vista.addEventListener('touchmove', ev => {
    if (x0 == null) return;
    const x = ev.touches[0].clientX, y = ev.touches[0].clientY;
    if (!modo) {
      const ax = Math.abs(x - x0), ay = Math.abs(y - y0);
      if (ax < 8 && ay < 8) return;
      modo = ax > ay * 1.3 ? 'h' : 'v';
      if (modo === 'v') { x0 = null; return; }
      const i = PRINCIPAIS.indexOf(secaoAtual());
      temProx = d => !!PRINCIPAIS[i + d];
      vista.style.willChange = 'transform';
    }
    const agora = Date.now(); vel = (x - ultX) / Math.max(1, agora - ultT) * .6 + vel * .4; ultX = x; ultT = agora;
    dx = x - x0;
    const pode = temProx(dx < 0 ? 1 : -1);
    const mov = pode ? dx : dx * .2; // resistência quando não há secção para esse lado
    if (!reduzMov()) por(mov, pode ? 1 - Math.min(.35, Math.abs(mov) / larg() * .5) : null);
  }, { passive: true });
  const fim = () => {
    if (x0 == null || modo !== 'h') { x0 = null; return; }
    x0 = null; vista.style.willChange = '';
    const dir = dx < 0 ? 1 : -1, w = larg();
    const vai = temProx(dir) && (Math.abs(dx) > w * .28 || (Math.abs(vel) > .45 && Math.sign(vel) === -dir && Math.abs(dx) > 30));
    const atual = vista.style.transform, op = vista.style.opacity || 1;
    por(0);
    if (reduzMov() || !vista.animate) { if (vai) irSecao(PRINCIPAIS[PRINCIPAIS.indexOf(secaoAtual()) + dir]); return; }
    if (!vai) { if (atual) vista.animate([{ transform: atual, opacity: op }, { transform: 'none', opacity: 1 }], { duration: 300, easing: SUAVE }); return; }
    const n = PRINCIPAIS[PRINCIPAIS.indexOf(secaoAtual()) + dir];
    const saida = vista.animate([{ transform: atual || 'none', opacity: op }, { transform: `translateX(${-dir * w * .45}px)`, opacity: 0 }], { duration: 200, easing: 'cubic-bezier(.4,0,1,1)', fill: 'forwards' });
    saidaPend = saida;
    saida.onfinish = () => { entrada = dir; irSecao(n); setTimeout(() => { if (saidaPend === saida) { saida.cancel(); saidaPend = null; } }, 800); };
  };
  vista.addEventListener('touchend', fim, { passive: true });
  vista.addEventListener('touchcancel', () => { if (x0 != null && modo === 'h') { dx = 0; fim(); } x0 = null; }, { passive: true });
}

// ---------- ações ----------
const A = {
  vazio: () => comecar(null),
  feedQuem: el => { feed.quem = el.dataset.q; feed.ver = PAG_FEED; render(); },
  async feedMais() { feed.ver += PAG_FEED; if (feed.mais && feed.quem !== 'eu') await lerFeed(true); render(); },
  voltarFeed: () => voltar('#treinos'),
  voltarHist: () => voltar('#historico'),
  rotOrdenar: () => { ordenando = !ordenando; render(); },
  async menuRot(el) {
    const id = el.closest('[data-id]').dataset.id, r = S.rotinas.find(x => x.id === id); if (!r) return;
    const o = await opcoes(r.nome, [['ed', 'Editar'], ['ord', 'Mudar a ordem']]);
    if (o === 'ed') ir('#rotina/' + id); else if (o === 'ord') { ordenando = true; render(); }
  },
  rotOrdemMover(el) {
    const id = el.closest('[data-id]').dataset.id, ids = S.rotinas.map(r => r.id), k = ids.indexOf(id), j = k + +el.dataset.d;
    if (j < 0 || j >= ids.length) return;
    [ids[k], ids[j]] = [ids[j], ids[k]]; gravarOrdem(ids); render();
    vista.querySelector(`.rot-linha[data-id="${CSS.escape(id)}"] [data-d="${el.dataset.d}"]:not([disabled])`)?.focus();
  },
  aplicarSug(el) { const e = T().exercicios[el.closest('[data-i]').dataset.i]; e.sugKg = +el.dataset.kg; mudou(); render(); },
  fecharDica(el) { const e = T().exercicios[el.closest('[data-i]').dataset.i]; e[el.dataset.k] = true; mudou(); render(); },
  addAquec(el) { const e = T().exercicios[el.closest('[data-i]').dataset.i], aq = aquecimento(e); if (aq) e.series.unshift(...aq); mudou(); render(); },
  calMes: el => { calDesl += +el.dataset.d; render(); },
  async calDia(el) {
    const ts = S.treinos.filter(t => diaLocal(t.inicio) === el.dataset.dia);
    if (ts.length === 1) return ir('#treinoH/' + ts[0].id);
    const r = await opcoes('Treinos deste dia', ts.map(t => [t.id, `${fHora.format(t.inicio)} · ${t.nome}`])); if (r) ir('#treinoH/' + r);
  },
  exportarCSV: () => descarregar(csvTreinos(), nomeFich('treinos') + '.csv'),
  exportarMedidas: () => descarregar(csvMedidas(), nomeFich('medidas') + '.csv'),
  async instalar() { if (!pedidoInstalar) return ajudaInstalar(); pedidoInstalar.prompt(); const r = await pedidoInstalar.userChoice.catch(() => null); pedidoInstalar = null; if (r?.outcome !== 'accepted') render(); },
  ajudaInstalar: () => ajudaInstalar(),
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
    const u = e.series[e.series.length - 1], nova = { tipo: 'N', feito: false };
    if (u) for (const [f] of COLS[ex(e.exId).tipo] || COLS.kg) if (u[f] != null) nova[f] = u[f];
    e.series.push(nova);
    mudou(); render();
  },
  tipoSerie(el) {
    fecharPop();
    const i = el.closest('[data-i]').dataset.i, j = +el.closest('[data-s]').dataset.s, s = T().exercicios[i].series[j];
    const pop = document.createElement('div'); pop.className = 'pop-serie'; pop.setAttribute('role', 'menu');
    pop.innerHTML = [['N', '1', 'Normal'], ['A', 'A', 'Aquecimento'], ['F', 'F', 'Até à falha'], ['D', 'D', 'Drop set']].map(([k, c, t]) => `<button class="${s.tipo === k ? 'on' : ''}" data-t="${k}" role="menuitem"><span class="n-serie ${k}">${c}</span>${t}</button>`).join('') + '<button class="mais-op" data-t="mais" role="menuitem">Mais opções…</button>';
    document.body.append(pop);
    const b = el.getBoundingClientRect(), alt = pop.offsetHeight;
    pop.style.left = Math.min(innerWidth - pop.offsetWidth - 8, b.left) + 'px';
    pop.style.top = (b.bottom + 6 + alt > innerHeight - 70 ? b.top - alt - 6 : b.bottom + 6) + scrollY + 'px';
    pop.addEventListener('click', ev => {
      const t = ev.target.closest('[data-t]')?.dataset.t; if (!t) return; fecharPop();
      if (t === 'mais') return A.menuSerie(el);
      s.tipo = t; mudou(); render();
    });
    setTimeout(() => document.addEventListener('pointerdown', fecharPopFora, true));
  },
  async menuSerie(el) {
    const e = T().exercicios[el.closest('[data-i]').dataset.i], j = +el.closest('[data-s]').dataset.s;
    const s = e.series[j];
    const r = await opcoes('Série', [['N', 'Normal'], ['A', 'Aquecimento'], ['F', 'Até à falha'], ['D', 'Drop set'], ['rpe', s.rpe ? `Esforço (RPE): ${fmtN(s.rpe)}` : 'Esforço (RPE)…'], ['nota', s.nota ? 'Editar nota da série' : 'Nota da série…'], ['del', 'Remover série', 'perigo']]);
    if (!r) return;
    if (r === 'del') e.series.splice(j, 1);
    else if (r === 'rpe') {
      const v = await opcoes('Esforço (RPE)', [['0', 'Sem RPE'], ...[10, 9.5, 9, 8.5, 8, 7.5, 7, 6.5, 6].map(n => [String(n), `${fmtN(n)}${{ 10: ' · nada mais', 9: ' · mais 1 repetição', 8: ' · mais 2', 7: ' · mais 3', 6: ' · mais 4' }[n] || ''}`])]);
      if (v === null) return; if (+v) s.rpe = +v; else delete s.rpe;
    }
    else if (r === 'nota') { const v = await pedirTexto('Nota da série', s.nota || ''); if (v === null) return; if (v) s.nota = v; else delete s.nota; }
    else s.tipo = r;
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
      const faltam = (COLS[ex(e.exId).tipo] || COLS.kg).filter(([f]) => s[f] == null && !(OPCIONAL[ex(e.exId).tipo] || []).includes(f));
      if (faltam.length) return aviso('Preenche ' + faltam.map(c => c[1]).join(' e ') + ' antes de marcar');
      s.feito = true;
      if (!edicao) { const r = recordeAoVivo(T(), e, j); if (r) mostrarRecorde(r); }
      const lista = T().exercicios, i = lista.indexOf(e);
      if (!edicao) {
        if (ligadoAoSeguinte(lista, i)) { mudou(); render(); return irPara(i + 1); }
        iniciarDescanso(e.descanso);
        let g = i; while (g > 0 && ligadoAoSeguinte(lista, g - 1)) g--;
        if (g < i && lista[g].series.some(x => !x.feito)) { mudou(); render(); return irPara(g); }
      }
    } else s.feito = false;
    mudou(); render();
  },
  async menuEx(el) {
    const i = +el.closest('[data-i]').dataset.i, t = T(), e = t.exercicios[i];
    const ops = [['desc', 'Tempo de descanso: ' + fmtDesc(e.descanso)]];
    if (t.exercicios[i + 1]) ops.push(['ss', ligadoAoSeguinte(t.exercicios, i) ? 'Separar do exercício seguinte' : 'Fazer superset com o seguinte']);
    if (e.ss) ops.push(['semss', 'Tirar do superset']);
    ops.push(['nota', notaFixa(e.exId) ? 'Editar nota fixa' : 'Adicionar nota fixa'], ['hist', 'Ver histórico e progresso'], ['sub', 'Subir'], ['desce', 'Descer'], ['troca', 'Trocar exercício'], ['del', 'Remover exercício', 'perigo']);
    const r = await opcoes(ex(e.exId).nome, ops);
    if (r === 'desc') { const d = await opcoes('Descanso', DESCANSOS.map(d => [String(d), d ? fmtDesc(d) : 'Sem descanso'])); if (d != null) e.descanso = +d; }
    else if (r === 'sub' && i > 0) t.exercicios.splice(i - 1, 0, t.exercicios.splice(i, 1)[0]);
    else if (r === 'desce' && i < t.exercicios.length - 1) t.exercicios.splice(i + 1, 0, t.exercicios.splice(i, 1)[0]);
    else if (r === 'troca') { const ids = await escolher(false); if (ids?.[0]) { const n = novoExTreino(ids[0]); n.series = e.series.map(s => ({ tipo: s.tipo, feito: false })); n.ss = e.ss; t.exercicios[i] = n; } }
    else if (r === 'del') t.exercicios.splice(i, 1);
    else if (r === 'ss') alternarSS(t.exercicios, i);
    else if (r === 'semss') { e.ss = null; }
    else if (r === 'hist') return A.verEx(el);
    else if (r === 'nota') return editarNotaFixa(e.exId);
    else return;
    normalizarSS(t.exercicios);
    mudou(); render();
  },
  notaFixa: el => editarNotaFixa(el.dataset.ex),
  verEx: el => { ir('#exercicio/' + encodeURIComponent(T().exercicios[el.closest('[data-i]').dataset.i].exId)); },
  async descartar() {
    if (!await confirmar('Descartar este treino? O que registaste perde-se.', 'Descartar')) return;
    S.ativo = null; pararDescanso(); guardarAtivo(); render();
  },
  async terminar() {
    const t = S.ativo;
    const preenchida = s => !s.feito && ['kg', 'reps', 'seg', 'km', 'min'].some(f => s[f] != null);
    const nPreench = t.exercicios.reduce((a, e) => a + e.series.filter(preenchida).length, 0);
    const nFeitas = t.exercicios.reduce((a, e) => a + e.series.filter(s => s.feito).length, 0);
    let escolha = null;
    if (!nFeitas) {
      const ops = [];
      if (nPreench) ops.push(['marcar', nPreench === 1 ? 'Marcar a série preenchida como feita e guardar' : `Marcar as ${nPreench} séries preenchidas como feitas e guardar`]);
      ops.push(['vazio', 'Guardar só a duração, sem séries'], ['descartar', 'Descartar o treino', 'perigo']);
      escolha = await opcoes('Não marcaste nenhuma série', ops);
      if (!escolha) return;
      if (escolha === 'descartar') return A.descartar();
    }
    const construir = marcar => {
      const f = copia(t);
      if (marcar) f.exercicios.forEach((e, i) => e.series.forEach((s, j) => {
        if (!preenchida(s)) return;
        for (const [c] of COLS[ex(e.exId).tipo] || COLS.kg) if (s[c] == null) { const p = placeholder(t.exercicios[i], j, c); if (p != null) s[c] = p; }
        s.feito = true;
      }));
      f.exercicios = escolha === 'vazio' ? [] : f.exercicios.map(e => ({ ...e, series: e.series.filter(s => s.feito) })).filter(e => e.series.length);
      normalizarSS(f.exercicios);
      f.fim = Date.now();
      return f;
    };
    let final = construir(escolha === 'marcar');
    const recs = recordes(final), { v, n } = estatTreino(final);
    const rot = S.rotinas.find(r => r.id === t.rotinaId);
    const mudouRot = rot && escolha !== 'vazio' && JSON.stringify(rot.exercicios.map(e => [e.exId, +e.series, !!e.ss])) !== JSON.stringify(final.exercicios.map(e => [e.exId, e.series.length, !!e.ss]));
    const ok = await modal(`<h2>Terminar treino</h2>
      <div class="numeros"><div><b>${fmtDur(final.fim - final.inicio)}</b><span>duração</span></div><div><b>${fmtKg(v)}</b><span>kg de volume</span></div><div><b>${n}</b><span>séries</span></div>${recs.size ? `<div><b style="color:var(--verm)">${recs.size}</b><span>${recs.size === 1 ? 'recorde' : 'recordes'}</span></div>` : ''}</div>
      ${recs.size ? `<p>Recordes: ${[...recs.keys()].map(i => esc(ex(final.exercicios[i].exId).nome)).join(', ')}.</p>` : ''}
      ${escolha === 'vazio' ? '<p class="meta">O treino fica no histórico com a duração e as notas, sem séries.</p>' : nFeitas && nPreench ? `<label class="opcao"><input type="checkbox" id="t-preench"> Guardar também ${nPreench === 1 ? 'a série preenchida que não marcaste' : `as ${nPreench} séries preenchidas que não marcaste`}</label>` : t.exercicios.some(e => e.series.some(s => !s.feito)) ? '<p class="meta">As séries não marcadas não são guardadas.</p>' : ''}
      <label class="rotulo" for="t-notas">Notas do treino</label><textarea class="entrada" id="t-notas" rows="2" placeholder="Como correu?"></textarea>
      ${mudouRot ? `<label style="display:flex;gap:10px;align-items:center;margin-top:12px"><input type="checkbox" id="t-rot" style="width:22px;height:22px"> Atualizar a rotina "${esc(rot.nome)}" com estes exercícios e séries</label>` : ''}
      <div class="linha-btn" style="justify-content:flex-end;margin-top:18px"><button class="btn lig" data-r="0">Continuar a treinar</button><button class="btn pri" data-r="1">Guardar treino</button></div>`,
      (c, f) => c.addEventListener('click', ev => { const b = ev.target.closest('[data-r]'); if (b) f(b.dataset.r === '1' ? { notas: $('#t-notas').value.trim(), rot: $('#t-rot')?.checked, preench: $('#t-preench')?.checked } : null); }));
    if (!ok) return;
    if (ok.preench) final = construir(true);
    final.notas = ok.notas; final.prs = recordes(final).size;
    for (const e of final.exercicios) delete e.alvo;
    try { await guardar('PUT', 'treinos/' + final.id, final); } catch { return; }
    S.treinos.unshift(final); S.treinos.sort((a, b) => b.inicio - a.inicio);
    if (ok.rot && rot) {
      rot.exercicios = final.exercicios.map(e => { const old = rot.exercicios.find(x => x.exId === e.exId); return { exId: e.exId, series: e.series.filter(s => s.tipo !== 'A').length || e.series.length, reps: old?.reps ?? String(e.series.at(-1).reps ?? e.series.at(-1).seg ?? ''), kg: old?.kg ?? null, descanso: e.descanso, ss: e.ss || null }; });
      guardar('PUT', 'rotinas/' + rot.id, rot).catch(() => {});
    }
    S.ativo = null; pararDescanso(); guardarAtivo();
    aviso(final.prs ? `Treino guardado, com ${final.prs} ${final.prs === 1 ? 'recorde' : 'recordes'}!` : 'Treino guardado');
    ir('#treinoH/' + final.id);
  },
  repetir: el => { const t = S.treinos.find(x => x.id === el.dataset.id); comecar({ nome: t.nome, rotinaId: t.rotinaId, exercicios: t.exercicios.map(e => ({ exId: e.exId, series: e.series.length, descanso: e.descanso, ss: e.ss || null })) }); },
  editarT: el => { edicao = copia(S.treinos.find(x => x.id === el.dataset.id)); edicao.exercicios.forEach(e => e.series.forEach(s => { if (s.feito === undefined) s.feito = true; })); ir('#treino'); },
  cancelarEd: () => { edicao = null; voltar('#historico'); },
  async guardarEd() {
    const t = copia(edicao);
    t.exercicios = t.exercicios.map(e => ({ ...e, series: e.series.filter(s => s.feito) })).filter(e => e.series.length);
    normalizarSS(t.exercicios);
    if (!t.exercicios.length) return aviso('O treino tem de ter pelo menos uma série feita');
    t.prs = recordes(t).size;
    try { await guardar('PUT', 'treinos/' + t.id, t); } catch { return; }
    S.treinos = S.treinos.map(x => x.id === t.id ? t : x).sort((a, b) => b.inicio - a.inicio);
    edicao = null; aviso('Alterações guardadas'); voltar('#treinoH/' + t.id);
  },
  async apagarT(el) {
    if (!await confirmar('Apagar este treino do histórico? Não dá para desfazer.', 'Apagar')) return;
    try { await guardar('DELETE', 'treinos/' + el.dataset.id); } catch { return; }
    S.treinos = S.treinos.filter(x => x.id !== el.dataset.id); voltar('#historico');
  },
  async paraRotina(el) {
    const t = S.treinos.find(x => x.id === el.dataset.id);
    const doc = { id: uid(), nome: t.nome, notas: '', ordem: proximaOrdem(), exercicios: t.exercicios.map(e => ({ exId: e.exId, series: e.series.filter(s => s.tipo !== 'A').length || e.series.length, reps: String(e.series.at(-1).reps ?? e.series.at(-1).seg ?? ''), kg: e.series.at(-1).kg ?? null, descanso: e.descanso ?? 90, ss: e.ss || null })) };
    try { await guardar('PUT', 'rotinas/' + doc.id, doc); } catch { return; }
    S.rotinas.push(doc); ir('#rotina/' + doc.id);
  },
  // rotinas
  async rotAdd() { const ids = await escolher(true); if (!ids?.length) return; for (const id of ids) rotEd.exercicios.push({ exId: id, series: 3, reps: ex(id).tipo === 'tempo' ? '30' : '10', kg: null, descanso: DEF.descanso }); render(); },
  rotMover(el) { const i = +el.closest('[data-i]').dataset.i, d = +el.dataset.d, l = rotEd.exercicios; l.splice(i + d, 0, l.splice(i, 1)[0]); normalizarSS(l); render(); },
  rotRemover(el) { rotEd.exercicios.splice(+el.closest('[data-i]').dataset.i, 1); normalizarSS(rotEd.exercicios); render(); },
  rotSS(el) { alternarSS(rotEd.exercicios, +el.closest('[data-i]').dataset.i); render(); },
  rotCancelar: () => { rotEd = null; voltar('#rotinas'); },
  async rotGuardar() {
    const r = copia(rotEd); r.nome = r.nome.trim();
    if (!r.nome) return aviso('Dá um nome à rotina');
    delete r.nova;
    try { await guardar('PUT', 'rotinas/' + r.id, r); } catch { return; }
    { const k = S.rotinas.findIndex(x => x.id === r.id); if (k >= 0) S.rotinas[k] = r; else S.rotinas.push(r); } ordenarRotinas(); rotEd = null; aviso('Rotina guardada'); voltar('#rotinas');
  },
  async rotDuplicar() {
    const r = copia(rotEd); r.id = uid(); r.nome += ' (cópia)'; r.ordem = proximaOrdem(); delete r.nova;
    try { await guardar('PUT', 'rotinas/' + r.id, r); } catch { return; }
    S.rotinas.push(r); rotEd = null; ir('#rotina/' + r.id);
  },
  async rotApagar() {
    if (!await confirmar(`Apagar a rotina "${rotEd.nome}"? Os treinos já feitos ficam no histórico.`, 'Apagar')) return;
    try { await guardar('DELETE', 'rotinas/' + rotEd.id); } catch { return; }
    S.rotinas = S.rotinas.filter(x => x.id !== rotEd.id); rotEd = null; voltar('#rotinas');
  },
  // perfil e contas
  voltarDef: () => voltar('#definicoes'),
  async perfilGuardar() { if (await gravarPerfil()) { aviso('Perfil guardado'); render(); } },
  perfilSaltar: () => voltar('#rotinas'),
  async perfilComecar() {
    if (!await gravarPerfil()) return;
    const doc = { id: uid(), data: Date.now(), notas: 'Medidas iniciais' };
    let algum = false;
    for (const [c] of CAMPOS_MED) { const el = $('#mi-' + c), v = el ? num(el.value) : null; if (v != null) { doc[c] = v; algum = true; } }
    if (algum) { try { await guardar('PUT', 'medidas/' + doc.id, doc); } catch { return; } S.medidas.push(doc); }
    aviso('Perfil guardado'); voltar('#rotinas');
  },
  async mudarSenha() {
    const atual = $('#c-atual').value, nova = $('#c-nova').value;
    if (!atual || !nova) return aviso('Preenche a palavra-passe atual e a nova');
    if (nova.length < 8) return aviso('A nova palavra-passe tem de ter pelo menos 8 caracteres');
    if (nova !== $('#c-nova2').value) return aviso('As duas palavras-passe novas não são iguais');
    try { await api('POST', 'senha', { atual, nova }); } catch (e) { return aviso(e.message); }
    aviso('Palavra-passe mudada. As outras sessões foram terminadas.'); render();
  },
  async sair() { if (await confirmar('Terminar a sessão neste dispositivo?', 'Terminar sessão', false)) terminarSessao(); },
  async sairOutros() {
    try { const r = await api('POST', 'sair-outros'); aviso(r.terminadas ? `Terminadas ${r.terminadas} ${r.terminadas === 1 ? 'sessão' : 'sessões'}` : 'Não havia outras sessões abertas'); } catch (e) { aviso(e.message); }
  },
  async apagarConta() {
    const senha = await modal(`<h2>Apagar a conta</h2><p>Todos os teus treinos, rotinas e medidas vão ser apagados. Escreve a tua palavra-passe para confirmar.</p>
      <input class="entrada" id="ac-senha" type="password" autocomplete="current-password">
      <div class="linha-btn" style="justify-content:flex-end;margin-top:14px"><button class="btn lig" data-r="0">Cancelar</button><button class="btn perigo" data-r="1">Apagar tudo</button></div>`,
      (c, f) => c.addEventListener('click', ev => { const b = ev.target.closest('[data-r]'); if (b) f(b.dataset.r === '1' ? $('#ac-senha').value : null); }));
    if (!senha) return;
    try { await api('POST', 'apagar-conta', { senha }); } catch (e) { return aviso(e.message); }
    try { localStorage.removeItem('definicoes'); } catch { }
    location.href = '/entrar.html';
  },
  async contaSenha(el) {
    if (!await confirmar(`Criar uma palavra-passe temporária para @${el.dataset.n}? A atual deixa de funcionar e a pessoa sai de todos os dispositivos.`, 'Criar', false)) return;
    let r; try { r = await api('POST', `contas/${el.dataset.id}/senha`); } catch (e) { return aviso(e.message); }
    await modal(`<h2>Palavra-passe temporária</h2><p>Dá esta palavra-passe a <b>@${esc(el.dataset.n)}</b>:</p><p class="senha-temp">${esc(r.senha)}</p>
      <p class="meta">Depois de entrar, a pessoa deve mudá-la em Definições → Perfil. Esta palavra-passe não volta a aparecer.</p>
      <div class="linha-btn" style="justify-content:flex-end;margin-top:14px"><button class="btn pri" data-r="1">Feito</button></div>`,
      (c, f) => c.addEventListener('click', ev => { if (ev.target.closest('[data-r]')) f(null); }));
  },
  async contaApagar(el) {
    if (!await confirmar(`Apagar a conta @${el.dataset.n} e todos os treinos dessa pessoa? Não dá para desfazer.`, 'Apagar conta')) return;
    try { await api('DELETE', 'contas/' + el.dataset.id); } catch (e) { return aviso(e.message); }
    listaContas = listaContas.filter(u => String(u.id) !== el.dataset.id); aviso('Conta apagada'); render();
  },
  // medidas e definições
  metMed: el => { metMed = el.dataset.m; render(); },
  medEditar: el => { medEd = el.dataset.id; render(); window.scrollTo(0, 0); },
  medCancelar: () => { medEd = null; render(); },
  async medGuardar() {
    const doc = { id: medEd || uid(), data: new Date($('#m-data').value + 'T12:00').getTime() || Date.now(), notas: $('#m-notas').value.trim() };
    let algum = false;
    for (const [c] of CAMPOS_MED) { const v = num($('#m-' + c).value); if (v != null) { doc[c] = v; algum = true; } }
    if (!algum) return aviso('Preenche pelo menos uma medida');
    try { await guardar('PUT', 'medidas/' + doc.id, doc); } catch { return; }
    S.medidas = S.medidas.filter(m => m.id !== doc.id).concat(doc).sort((a, b) => a.data - b.data); medEd = null;
    aviso('Medidas guardadas'); render();
  },
  async medApagar(el) {
    if (!await confirmar('Apagar este registo de medidas?', 'Apagar')) return;
    try { await guardar('DELETE', 'medidas/' + el.dataset.id); } catch { return; }
    S.medidas = S.medidas.filter(m => m.id !== el.dataset.id); render();
  },
  defCor: el => { mudarDef('cor', el.dataset.c); render(); },
  defTema: el => { mudarDef('tema', el.dataset.t); render(); },
  // progresso e exercícios
  metSem: el => { metSem = el.dataset.m; render(); },
  metEx: el => { metEx = el.dataset.m; render(); },
  abrirEx: el => { ir('#exercicio/' + encodeURIComponent(el.dataset.id)); },
  voltar: () => voltar('#exercicios'),
  async novoEx() { const d = await formEx(); if (d) render(); },
  async editarEx(el) { const d = await formEx(S.exercicios.find(e => e.id === el.dataset.id)); if (d) render(); },
  async apagarEx(el) {
    const x = S.exercicios.find(e => e.id === el.dataset.id);
    if (!await confirmar(`Apagar "${x.nome}"? Os treinos antigos continuam a mostrá-lo.`, 'Apagar')) return;
    const doc = { ...x, apagado: true };
    try { await guardar('PUT', 'exercicios/' + x.id, doc); } catch { return; }
    S.exercicios = S.exercicios.map(e => e.id === x.id ? doc : e); mapaEx = null; voltar('#exercicios');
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
  if (ev.target.dataset.def) { mudarDef(ev.target.dataset.def, ev.target.checked); if (ev.target.dataset.def === 'notif' && ev.target.checked && temNotif()) Notification.requestPermission().then(() => render()).catch(() => {}); return; }
  if (ev.target.id === 'reg-abertos') {
    const abertos = ev.target.checked;
    try { await guardar('PUT', 'registos', { abertos }); S.conta.registos_abertos = abertos; aviso(abertos ? 'Já se podem criar contas novas' : 'Criação de contas novas fechada'); } catch { ev.target.checked = !abertos; }
    return;
  }
  if (ev.target.id === 'partilha') {
    const ligada = ev.target.checked;
    try { S.conta.partilha = (await guardar('PUT', 'partilha', { ligada })).partilha; aviso(ligada ? 'Os outros já veem os teus treinos' : 'Os outros deixaram de ver os teus treinos'); } catch { ev.target.checked = !ligada; }
    return;
  }
  if (ev.target.id === 'p-nasc') { const a = idade(ev.target.value), el = $('#p-idade'); if (el) el.textContent = a != null ? `(${a} anos)` : ''; return; }
  if (ev.target.id === 'd-desc') { mudarDef('descanso', +ev.target.value); return; }
  if (ev.target.id === 'd-inc') { mudarDef('incKg', +ev.target.value); return; }
  if (ev.target.id === 'd-cor') { mudarDef('cor', ev.target.value); render(); return; }
  if (ev.target.dataset.re === 'descanso' && rotEd) rotEd.exercicios[ev.target.closest('[data-i]').dataset.i].descanso = +ev.target.value;
  if (ev.target.id === 'importarHevy' && ev.target.files[0]) { const f = ev.target.files[0]; ev.target.value = ''; return importarHevy(f); }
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

// ao voltar à aplicação o telemóvel pode ter cortado a ligação sem avisar: liga outra vez e recebe o que falta
document.addEventListener('visibilitychange', async () => {
  if (document.visibilityState !== 'visible') return;
  if (secaoAtual() === 'treinos' && S.conta) lerFeed();
  if (vivo.seq != null) return ligarVivo();
  if (pendente || edicao || rotEd || fecharModal) return;
  const antes = JSON.stringify([S.ativo, S.treinos.length, S.rotinas, S.exercicios.length]);
  try { await carregar(); } catch { return; }
  if (JSON.stringify([S.ativo, S.treinos.length, S.rotinas, S.exercicios.length]) !== antes) render();
});
window.addEventListener('online', () => { if (vivo.seq != null) ligarVivo(); });

carregar().then(() => { render(); if (secaoAtual() === 'treinos') lerFeed(); }).catch(e => { vista.innerHTML = `<div class="cartao"><h2>Sem ligação ao servidor</h2><p>Confirma que o portátil está ligado e que estás na rede de casa.</p><p class="meta">${esc(e.message)}</p><button class="btn pri" onclick="location.reload()">Tentar outra vez</button></div>`; });
}
