'use strict';
// Cor de destaque: a partir da cor que a pessoa escolheu, acerta tudo o que depende dela nos temas claro e escuro.
// A app Android faz as mesmas contas (core/util/PaletaDestaque.kt); testes/cores.json confirma que dão o mesmo.
const PALETA = {
  claro: { bg: '#f6f3ee', sup: '#ffffff', laranja: '#c63f0b', min: 4.5, ss: ['#0f7d78', '#6d3fc4', '#1d5fd1', '#2f7a2a', '#b0236a', '#8a6400'] },
  escuro: { bg: '#121110', sup: '#1b1a18', laranja: '#ff6a2b', min: 5, ss: ['#3cc9c0', '#a887f0', '#6c9ff5', '#6ccb5f', '#f27ab7', '#e0b234'] },
};
const rgbDe = hex => [1, 3, 5].map(i => parseInt(hex.slice(i, i + 2), 16) / 255);
const hexDeRgb = rgb => '#' + rgb.map(v => Math.round(Math.min(1, Math.max(0, v)) * 255).toString(16).padStart(2, '0')).join('');
const linear = v => v <= .04045 ? v / 12.92 : ((v + .055) / 1.055) ** 2.4;
const gama = v => v <= .0031308 ? 12.92 * v : 1.055 * v ** (1 / 2.4) - .055;
const luz = hex => { const [r, g, b] = rgbDe(hex).map(linear); return .2126 * r + .7152 * g + .0722 * b; };
const contraste = (a, b) => { const x = luz(a), y = luz(b); return (Math.max(x, y) + .05) / (Math.min(x, y) + .05); };
// OKLCH: claridade, intensidade e matiz (graus) como o olho as vê
function oklch(hex) {
  const [r, g, b] = rgbDe(hex).map(linear);
  const l = Math.cbrt(.4122214708 * r + .5363325363 * g + .0514459929 * b), m = Math.cbrt(.2119034982 * r + .6806995451 * g + .1073969566 * b), s = Math.cbrt(.0883024619 * r + .2817188376 * g + .6299787005 * b);
  const A = 1.9779984951 * l - 2.428592205 * m + .4505937099 * s, B = .0259040371 * l + .7827717662 * m - .808675766 * s;
  return [.2104542553 * l + .793617785 * m - .0040720468 * s, Math.hypot(A, B), Math.atan2(B, A) * 180 / Math.PI];
}
// devolve a cor em hex; se não existir no ecrã com essa intensidade, baixa-a até existir
function deOklch(L, C, h) {
  for (;; C -= .004) {
    const c = Math.max(0, C), a = c * Math.cos(h * Math.PI / 180), b = c * Math.sin(h * Math.PI / 180);
    const l = (L + .3963377774 * a + .2158037573 * b) ** 3, m = (L - .1055613458 * a - .0638541728 * b) ** 3, s = (L - .0894841775 * a - 1.291485548 * b) ** 3;
    const rgb = [4.0767416621 * l - 3.3077115913 * m + .2309699292 * s, -1.2684380046 * l + 2.6097574011 * m - .3413193965 * s, -.0041960863 * l - .7034186147 * m + 1.707614701 * s];
    if (c === 0 || rgb.every(v => v > -.0005 && v < 1.0005)) return hexDeRgb(rgb.map(v => gama(Math.min(1, Math.max(0, v)))));
  }
}
// clareia (tema escuro) ou escurece (tema claro) até se ler bem sobre o fundo
function legivel(hex, [L, C, h], fundo, min, escuro) {
  while (contraste(hex, fundo) < min && (escuro ? L < 1 : L > 0)) { L += escuro ? .01 : -.01; hex = deOklch(L, C, h); }
  return hex;
}
/** Cores que dependem do destaque `cor` ('#rrggbb') num tema: { acc, tinta, ss: [6 cores de superset] }. */
function paletaDestaque(cor, escuro) {
  const t = escuro ? PALETA.escuro : PALETA.claro, lch = oklch(cor);
  const acc = legivel(cor, lch, t.bg, t.min, escuro);
  // As cores dos supersets guardam entre si, e em relação ao destaque, a distância que têm do laranja de origem.
  const roda = lch[1] < .03 ? 0 : lch[2] - oklch(t.laranja)[2]; // cinzentos não têm matiz
  const ss = t.ss.map(s => { const [L, C, h] = oklch(s), novo = [L, C, h + roda]; return roda ? legivel(deOklch(...novo), novo, t.sup, t.min, escuro) : s; });
  return { acc, tinta: contraste(acc, '#1b1916') > contraste(acc, '#ffffff') ? '#1b1916' : '#ffffff', ss };
}
if (typeof module !== 'undefined') module.exports = { paletaDestaque, contraste, oklch, PALETA };
