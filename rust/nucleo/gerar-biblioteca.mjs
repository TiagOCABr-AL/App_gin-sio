// Gera src/biblioteca_dados.rs a partir de ../../static/biblioteca.js (a mesma biblioteca da app web).
// Correr nesta pasta: node gerar-biblioteca.mjs
import fs from 'fs';
const fonte = fs.readFileSync(new URL('../../static/biblioteca.js', import.meta.url), 'utf8');
const d = new Function(fonte + '; return { GRUPOS, EQUIPAMENTOS, PCT_CORPORAL, BIBLIOTECA, ROTINAS_EXEMPLO, HEVY };')();
const t = v => JSON.stringify(v);
const TIPO = { kg: 'Kg', pc: 'Pc', reps: 'Reps', tempo: 'Tempo', dist: 'Dist' };
const num = n => Number.isInteger(n) ? n + '.0' : String(n);
const linhas = [
  '// GERADO por gerar-biblioteca.mjs a partir de static/biblioteca.js. Não editar à mão.',
  '#![cfg_attr(rustfmt, rustfmt_skip)]',
  'use crate::modelo::TipoEx;', '',
  `pub const GRUPOS: [&str; ${d.GRUPOS.length}] = [${d.GRUPOS.map(t).join(', ')}];`,
  `pub const EQUIPAMENTOS: [&str; ${d.EQUIPAMENTOS.length}] = [${d.EQUIPAMENTOS.map(t).join(', ')}];`, '',
  '/// Parte aproximada do peso corporal que cada exercício levanta (slug sem `b-` → fração).',
  `pub const PCT_CORPORAL: [(&str, f64); ${Object.keys(d.PCT_CORPORAL).length}] = [`,
  ...Object.entries(d.PCT_CORPORAL).map(([k, v]) => `    (${t(k)}, ${num(v)}),`), '];', '',
  '/// (id, nome, grupo, equipamento, tipo)',
  `pub const EXERCICIOS: [(&str, &str, &str, &str, TipoEx); ${d.BIBLIOTECA.length}] = [`,
  ...d.BIBLIOTECA.map(e => `    (${t(e.id)}, ${t(e.nome)}, ${t(e.grupo)}, ${t(e.equip)}, TipoEx::${TIPO[e.tipo]}),`), '];', '',
  '/// (nome, [(id do exercício, séries, reps)])',
  'pub type RotinaExemplo = (&\'static str, &\'static [(&\'static str, i32, &\'static str)]);',
  `pub const ROTINAS_EXEMPLO: [RotinaExemplo; ${d.ROTINAS_EXEMPLO.length}] = [`,
  ...d.ROTINAS_EXEMPLO.map(r => `    (${t(r.nome)}, &[${r.exs.map(([a, b, c]) => `(${t(a)}, ${b}, ${t(String(c))})`).join(', ')}]),`), '];', '',
  '/// Nome no Hevy → slug na biblioteca.',
  `pub const HEVY: [(&str, &str); ${Object.keys(d.HEVY).length}] = [`,
  ...Object.entries(d.HEVY).map(([k, v]) => `    (${t(k)}, ${t(v)}),`), '];', '',
];
fs.writeFileSync(new URL('src/biblioteca_dados.rs', import.meta.url), linhas.join('\n'));
