// Duas janelas da aplicação web com a mesma conta: o que se faz numa aparece na outra.
// Correr, na pasta do projeto (precisa do Playwright e do bin/bigorna-servidor):  node testes/web_ao_vivo.js
const { chromium } = require('playwright');
const { spawn } = require('child_process');
const fs = require('fs'), os = require('os'), path = require('path'), assert = require('assert');

const RAIZ = path.resolve(__dirname, '..'), PORTA = 18080 + process.pid % 1000;
const URL_BASE = `http://127.0.0.1:${PORTA}`;
const dados = fs.mkdtempSync(path.join(os.tmpdir(), 'bigorna-web-'));
const BIN = process.env.TESTES_RUST || path.join(RAIZ, 'bin/bigorna-servidor');
// Cópia do site em que o teste consegue ver o interior da aplicação (no site verdadeiro está tudo fechado).
const SITE = path.join(dados, 'site');
fs.cpSync(path.join(RAIZ, 'static'), SITE, { recursive: true });
const app = fs.readFileSync(path.join(SITE, 'app.js'), 'utf8').trimEnd();
fs.writeFileSync(path.join(SITE, 'app.js'), app.slice(0, -1) + `for (const [k, f] of Object.entries({ S: () => S, DEF: () => DEF, pendente: () => pendente })) Object.defineProperty(window, k, { get: f });
  Object.assign(window, { mudou, guardar, mudarDef }); }`);
const PYTHON = process.argv.includes('--python');
const espera = ms => new Promise(r => setTimeout(r, ms));

let srv;
async function arrancar() {
  const env = { ...process.env, TREINOS_DADOS: dados, TREINOS_PORTA: String(PORTA), TREINOS_SITE: SITE, TREINOS_SERVIDOR: 'python' };
  srv = PYTHON ? spawn('python3', [path.join(RAIZ, 'server.py')], { env, stdio: 'ignore' }) : spawn(BIN, [], { env, stdio: 'ignore' });
  for (let i = 0; i < 100; i++) { try { await fetch(URL_BASE + '/api/saude'); return; } catch { await espera(30); } }
  throw new Error('o servidor não arrancou');
}
const parar = () => new Promise(r => { srv.once('exit', r); srv.kill(); });

(async () => {
  await arrancar();
  const nav = await chromium.launch();
  const erros = [];
  try {
    const janela = async () => {
      const ctx = await nav.newContext({ viewport: { width: 400, height: 850 }, hasTouch: true, serviceWorkers: 'block' });
      const p = await ctx.newPage(); p.setDefaultTimeout(8000);
      p.on('pageerror', e => erros.push(String(e)));
      return p;
    };
    const A = await janela(), B = await janela();
    const r = await A.request.post(URL_BASE + '/api/registar', { data: { nome: 'ana', senha: 'senha-de-teste-123' } });
    assert(r.ok());
    assert((await B.request.post(URL_BASE + '/api/entrar', { data: { nome: 'ana', senha: 'senha-de-teste-123' } })).ok());
    for (const p of [A, B]) { await p.goto(URL_BASE + '/#rotinas'); await p.waitForSelector('[data-a=vazio]'); }
    const clicar = (p, a, n = 0) => p.locator(`#vista [data-a=${a}]`).nth(n).click();
    const naB = (sel, n = 1) => B.waitForFunction(([s, n]) => document.querySelectorAll(s).length === n, [sel, n], { timeout: 3000, polling: 'raf' });
    const juntar = async (p, texto) => { await clicar(p, 'addEx'); await p.fill('#modal input', texto); await p.locator('#modal [data-id]').first().click(); await p.locator('#modal .btn.pri').last().click(); await p.waitForSelector('#modal', { state: 'hidden' }); };

    if (PYTHON) { // servidor de reserva: sem ao vivo, sincroniza ao voltar à aplicação
      await clicar(A, 'vazio'); await A.waitForSelector('[data-a=terminar]'); await espera(300);
      assert.equal(await B.locator('[data-a=terminar]').count(), 0);
      await B.evaluate(() => document.dispatchEvent(new Event('visibilitychange')));
      await B.locator('.em-curso').click(); await naB('[data-a=terminar]');
      assert.deepEqual(erros, []); console.log('OK (servidor de reserva)'); return;
    }

    // 1. começar um treino e juntar um exercício
    await clicar(A, 'vazio'); await B.locator('.em-curso').click(); await naB('[data-a=terminar]');
    await juntar(A, 'supino'); await naB('.campo[data-f=kg]', 3);

    // 2. valores e séries feitas, com o tempo até aparecer na outra janela
    await B.evaluate(() => { window.visto = []; new MutationObserver(() => visto.push(Date.now())).observe(document.querySelector('#vista'), { childList: true }); });
    const tempos = [];
    for (let j = 0; j < 3; j++) {
      await A.locator('.campo[data-f=kg]').nth(j).fill(String(60 + j)); await A.locator('.campo[data-f=reps]').nth(j).fill('8');
      await espera(250);
      const t0 = await A.evaluate(j => { const t = Date.now(); document.querySelectorAll('#vista [data-a=feito]')[j].click(); return t; }, j);
      await B.waitForFunction(n => S.ativo?.exercicios[0].series.filter(s => s.feito).length === n, j + 1, { polling: 'raf' });
      tempos.push(await B.evaluate(t0 => visto.find(t => t >= t0) - t0, t0));
    }
    console.log('tocar em ✓ numa janela → desenhado na outra (ms):', tempos.join(', '));
    assert.equal(await B.locator('.campo[data-f=kg]').nth(2).inputValue(), '62');

    // 3. a pessoa está a escrever na B quando chega uma mudança da A: não perde o campo nem o que escreveu
    await B.locator('.campo[data-f=reps]').nth(1).focus(); await B.keyboard.press('End'); await B.keyboard.type(',');
    await espera(300);
    await A.locator('[data-a=addSerie]').first().click(); await naB('.campo[data-f=kg]', 4);
    assert.deepEqual(await B.evaluate(() => [document.activeElement.dataset.f, document.activeElement.closest('[data-s]').dataset.s, document.activeElement.value, document.activeElement.selectionStart]), ['reps', '1', '8,', 2]);
    await B.evaluate(() => document.activeElement.blur());

    // 4. com um menu aberto na B a mudança espera que ele feche
    await B.locator('[data-a=menuEx]').first().click(); await B.waitForSelector('#modal .caixa');
    await A.locator('.campo[data-f=kg]').nth(3).fill('77'); await espera(400);
    assert.equal(await B.evaluate(() => S.ativo.exercicios[0].series[3].kg), 62);
    await B.keyboard.press('Escape');
    await B.waitForFunction(() => S.ativo.exercicios[0].series[3].kg === 77 && document.querySelectorAll('.campo[data-f=kg]')[3].value === '77', null, { timeout: 3000 });

    // 5. muitas teclas seguidas dos dois lados: acabam iguais, e iguais ao servidor
    await Promise.all([A, B].map(async (p, k) => { for (let i = 0; i < 25; i++) { await p.evaluate(([k, i]) => { S.ativo.exercicios[0].series[k].reps = i; mudou(); }, [k, i]); await espera(15); } }));
    await espera(600);
    const [ea, eb, es] = [await A.evaluate(() => JSON.stringify(S.ativo)), await B.evaluate(() => JSON.stringify(S.ativo)), JSON.stringify((await (await A.request.get(URL_BASE + '/api/dados')).json()).ativo)];
    assert.equal(ea, eb); assert.equal(ea, es);

    // 6. o servidor reinicia: as duas voltam a ligar-se sozinhas; a falha a meio é repetida
    await parar();
    await A.evaluate(() => { S.ativo.exercicios[0].series[0].kg = 99; mudou(); });
    await espera(400); await arrancar();
    await B.waitForFunction(() => S.ativo.exercicios[0].series[0].kg === 99, null, { timeout: 8000 });

    // 7. terminar: a outra janela sai do treino e fica com ele no histórico
    await clicar(A, 'terminar'); await A.locator('#modal [data-r="1"]').click();
    await naB('[data-a=vazio]'); await B.waitForFunction(() => S.treinos.length === 1 && S.ativo === null && location.hash === '#rotinas');

    // 8. rotinas, medidas a meio de preencher, definições e importação grande
    await B.evaluate(() => { location.hash = '#rotinas'; }); await A.evaluate(() => { location.hash = '#rotinas'; });
    await clicar(A, 'exemplos'); await B.waitForFunction(() => S.rotinas.length > 1 && document.querySelectorAll('#vista .rot-linha').length === S.rotinas.length);
    await B.evaluate(() => { location.hash = '#medidas'; }); await B.fill('#m-peso', '70,5'); await B.evaluate(() => document.activeElement.blur());
    await A.evaluate(() => guardar('PUT', 'medidas/m1', { id: 'm1', data: Date.now(), peso: 71 })); await B.waitForFunction(() => S.medidas.length === 1);
    assert.equal(await B.inputValue('#m-peso'), '70,5');
    await A.evaluate(() => mudarDef('descanso', 120)); await B.waitForFunction(() => DEF.descanso === 120);
    await A.evaluate(() => guardar('POST', 'importar', { formato: 'treinos-v1', treinos: Array.from({ length: 400 }, (_, i) => ({ id: 'h' + i, nome: 'Antigo ' + i, inicio: 1.7e12 + i * 864e5, fim: 1.7e12 + i * 864e5 + 36e5, notas: 'x'.repeat(900), exercicios: [] })) }));
    await B.waitForFunction(() => S.treinos.length === 401, null, { timeout: 5000 });

    // 9. menu Treinos: os meus e os de outra conta por ordem, filtro, páginas, e a partilha que se desliga
    const C = await janela();
    assert((await C.request.post(URL_BASE + '/api/registar', { data: { nome: 'rui', senha: 'senha-de-teste-123' } })).ok());
    const agora = Date.now(), dele = (id, min, ex) => C.request.put(`${URL_BASE}/api/treinos/${id}`, { data: { id, nome: 'Rui ' + id, inicio: agora - min * 6e4, fim: agora, exercicios: [{ exId: 'c-rui', nota: '<segredo>', series: [{ tipo: 'N', feito: true, kg: 40, reps: 5 }] }] } });
    await C.request.put(URL_BASE + '/api/exercicios/c-rui', { data: { id: 'c-rui', nome: 'Remo <b>do Rui</b>', grupo: 'Costas', tipo: 'kg' } });
    await dele('r1', -5); await dele('r2', 60 * 24 * 3);
    await B.evaluate(() => { location.hash = '#rotinas'; }); await B.locator('.nav [data-v=treinos]').click(); await B.waitForSelector('.feed:not(.meu)');
    const inicio = await B.locator('.feed').evaluateAll(l => l.slice(0, 3).map(x => x.getAttribute('href').split('/').slice(0, 1) + (x.classList.contains('meu') ? '' : x.getAttribute('href').split('/')[2])));
    assert.deepEqual(inicio, ['#amigor1', '#treinoH', '#amigor2']);
    assert.equal(await B.locator('.feed').count(), 30); await clicar(B, 'feedMais'); await B.waitForFunction(() => document.querySelectorAll('.feed').length === 60);
    assert(await B.evaluate(() => scrollY > 300));
    await B.locator('.quem button', { hasText: 'rui' }).click(); assert.equal(await B.locator('.feed').count(), 2);
    await B.locator('.feed').first().click(); await B.waitForSelector('.ex.visto'); assert.match(await B.locator('#vista').innerText(), /remo <b>do rui<\/b>/i); assert.doesNotMatch(await B.locator('#vista').innerText(), /segredo/);
    await B.reload(); await B.waitForSelector('.ex.visto'); // abrir diretamente o treino de outra pessoa
    await B.locator('.nav [data-v=treinos]').click(); await B.waitForSelector('.feed');
    await C.goto(URL_BASE + '/#definicoes'); await C.locator('#partilha').uncheck(); await C.waitForFunction(() => S.conta.partilha === false);
    await B.evaluate(() => document.dispatchEvent(new Event('visibilitychange'))); await B.waitForFunction(() => !document.querySelector('.feed:not(.meu), .quem'));
    assert.equal(await B.locator('.feed').count(), 30);
    await espera(200);
    assert.equal(await B.evaluate(() => pendente), 0); assert.equal(await A.evaluate(() => pendente), 0);
    assert.deepEqual(erros, []);
    console.log('OK');
  } finally { await nav.close(); await parar().catch(() => {}); fs.rmSync(dados, { recursive: true, force: true }); }
})().catch(e => { console.error(e); process.exitCode = 1; });
