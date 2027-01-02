// Cores calculadas a partir do destaque: legíveis nos dois temas, distintas entre si e iguais às da app Android,
// que lê o mesmo cores.json (PaletaDestaqueTest.kt). Uso: node testes/cores.js [--gravar]
const fs = require('fs'), path = require('path'), assert = require('assert');
const { paletaDestaque, contraste, oklch, PALETA } = require('../static/cores.js');
const CORES = ['#c63f0b', '#d7263d', '#d6336c', '#7b4fd6', '#2563eb', '#0e9f9a', '#2f9e44', '#c98a00', '#ffff00', '#00ff00', '#0000ff', '#000000', '#101010', '#ffffff', '#888888'];
const ficheiro = path.join(__dirname, 'cores.json');
const calc = CORES.flatMap(cor => [false, true].map(escuro => ({ cor, escuro, ...paletaDestaque(cor, escuro) })));
if (process.argv.includes('--gravar')) fs.writeFileSync(ficheiro, '[\n' + calc.map(x => '  ' + JSON.stringify(x)).join(',\n') + '\n]\n');
assert.deepStrictEqual(calc, JSON.parse(fs.readFileSync(ficheiro, 'utf8')), 'mudaste as contas: corre com --gravar e acerta a app Android');
const ponto = hex => { const [L, C, h] = oklch(hex), r = h * Math.PI / 180; return [L, C * Math.cos(r), C * Math.sin(r)]; };
for (const p of calc) {
  const t = p.escuro ? PALETA.escuro : PALETA.claro, nome = `${p.cor} ${p.escuro ? 'escuro' : 'claro'}`;
  assert(contraste(p.acc, t.bg) >= 4.5, nome + ': destaque sobre o fundo');
  assert(contraste(p.acc, p.tinta) >= 4.5, nome + ': texto sobre o destaque');
  for (const s of p.ss) assert(contraste(s, t.sup) >= 4.5, `${nome}: superset ${s}`);
  const todas = [p.acc, ...p.ss].map(ponto);
  for (let i = 0; i < todas.length; i++) for (let j = 0; j < i; j++)
    assert(Math.hypot(...todas[i].map((v, k) => v - todas[j][k])) > .06, `${nome}: cores ${i} e ${j} parecidas de mais`);
}
console.log('OK');
