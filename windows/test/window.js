// Drives the installed program through the debugging port of WebView2. Usage: node window.js <link file>
const { chromium } = require('playwright-core'), fs = require('fs'), { execSync } = require('child_process');
const run = c => { try { return execSync(c, { encoding: 'utf8', timeout: 25000 }).trim(); } catch (e) { return 'failed: ' + e.message.slice(0, 200); } };
const check = (name, ok) => { console.log((ok ? 'PASS ' : 'FAIL ') + name); if (!ok) process.exitCode = 1; };
const trace = () => run('curl.exe -s -m 15 https://www.cloudflare.com/cdn-cgi/trace').includes('h=www.cloudflare.com');
const adapter = () => run('powershell -NoProfile -Command "(Get-NetAdapter -Name \'Neko v2ray\' -ErrorAction SilentlyContinue).Status"');
const shot = name => { run(`powershell -NoProfile -File test/shot.ps1 ${name}.png`); console.log('SHOT ' + name + ' ' + fs.readFileSync(name + '.png').toString('base64')); };
(async () => {
  let browser;
  for (let i = 0; i < 30 && !browser; i++) { try { browser = await chromium.connectOverCDP('http://127.0.0.1:9222'); } catch { await new Promise(r => setTimeout(r, 500)); } }
  if (!browser) {
    console.log(run('powershell -NoProfile -Command "Get-CimInstance Win32_Process | ? Name -match \'Neko|webview\' | % { $_.Name + \' \' + $_.CommandLine } | Out-String -Width 900"'));
    shot('failed'); throw new Error('no debugging port');
  }
  let page;
  for (let i = 0; i < 40 && !page; i++) { page = browser.contexts().flatMap(c => c.pages())[0]; if (!page) await new Promise(r => setTimeout(r, 250)); }
  page.setDefaultTimeout(20000);
  page.on('pageerror', e => { console.log('page error', e.message); process.exitCode = 1; });
  await page.waitForSelector('.empty');
  check('font', await page.evaluate(() => document.fonts.check('20px VT323')));
  // The guide starts by itself while the window is in front, and each part only once.
  const guide = async name => {
    if (!await page.locator('#guide').count()) await page.click('h1', { force: true }); await page.waitForSelector('#guide'); const audio = await page.evaluate(() => pips.context?.state); await page.waitForTimeout(900); shot(name);
    let steps = 0; while (await page.locator('#guide').count() && steps < 40) { await page.mouse.click(4, 300); steps++; await page.waitForTimeout(60); }
    check(`${name} went through ${steps} clicks, sound ${audio}`, steps > 0 && steps < 40);
  };
  await guide('guide'); check('window answers a pip', await page.evaluate(() => call('pip').then(() => true)));
  await page.click('.tools button:last-child');
  await page.fill('dialog textarea', fs.readFileSync(process.argv[2], 'utf8') + '\nvless://12345678-1234-1234-1234-1234567890ab@cdn.example.com:443?type=ws&security=tls&sni=real.example.net&spoof=m.example.org#🇸🇬 Neko Singapore');
  await page.click('dialog .buttons button:last-child'); await page.waitForSelector('.server');
  await guide('servers');
  await page.click('.big'); await page.waitForSelector('.status.good', { timeout: 30000 });
  check('connected without a message', await page.locator('.panel > .bad').count() === 0);
  check('adapter ' + adapter(), adapter() === 'Up');
  check('another program has internet', trace());
  await guide('speed');
  await page.click('.panel .sky'); await page.waitForFunction(() => /\d ms/.test(document.querySelector('.server .good')?.textContent));
  await page.waitForTimeout(1500); shot('window');
  await page.click('#tabs button:nth-child(2)'); await page.click('text=Mở cùng Windows, Start with Windows'.split(', ')[await page.evaluate(() => document.documentElement.lang === 'en' ? 1 : 0)].replace(/^(text=)?/, 'text='));
  await page.waitForTimeout(1500);
  const task = run('schtasks /query /tn "Neko v2ray" /xml'); check('autostart', task.includes('-hidden') && task.includes('PT0S'));
  await page.waitForTimeout(300); shot('settings');
  await page.locator('.settings .row button').nth(0).click(); await page.waitForSelector('dialog input[type=password]'); await page.waitForTimeout(200); shot('signin'); await page.locator('dialog .buttons button').first().click();
  // Together with the server that does not exist: it has to be left out, and the VPN has to stay usable.
  await page.locator('.settings .row button').nth(2).click(); for (const i of [0, 1]) await page.locator('.check input').nth(i).check();
  await page.click('dialog .buttons button:last-child'); await page.waitForFunction(() => !document.getElementById('dialog').open && S.status === 'on', null, { timeout: 40000 });
  await page.waitForTimeout(8000); check('two servers together', [1, 2, 3, 4].every(trace) && adapter() === 'Up');
  await page.click('#tabs button:nth-child(1)'); await page.waitForTimeout(300); shot('together');
  await page.click('#tabs button:nth-child(2)'); await page.locator('.settings .row button').nth(2).click(); await page.click('dialog .buttons .pink');
  await page.waitForFunction(() => !document.getElementById('dialog').open && S.status === 'on', null, { timeout: 40000 }); check('alone again', trace());
  // The server in use keeps its address, the other one gets www.speedtest.net and with it a decoy.
  await page.click('#tabs button:nth-child(1)'); await page.click('[data-tour=address]'); await page.locator('.check', { hasText: 'Singapore' }).locator('input').check();
  await page.locator('dialog .buttons button').last().click(); await page.fill('dialog input[type=text]', 'www.speedtest.net'); await page.keyboard.press('Enter');
  await page.waitForFunction(() => !document.getElementById('dialog').open && S.servers.some(s => s.address === 'www.speedtest.net'));
  check('address changed, VPN untouched', await page.evaluate(() => S.status === 'on' && S.servers.filter(s => s.address === 'www.speedtest.net').length === 1) && trace());
  await page.waitForTimeout(500); shot('address');
  check('time counts', await page.evaluate(() => /[1-9]/.test(document.querySelector('.rates .time b').textContent)));
  await page.locator('.keys .b').nth(1).click(); await page.waitForSelector('.logs'); await page.waitForTimeout(800); shot('log');
  await page.locator('.loghead .b').nth(1).click(); await page.locator('dialog .b').first().click(); await page.waitForFunction(() => !document.getElementById('dialog').open);
  check('log saved', fs.readdirSync(process.env.USERPROFILE + '/Downloads').some(n => n.startsWith('NekoV2ray_log_')));
  await page.click('#tabs button:nth-child(1)');
  run('powershell -NoProfile -Command "(Get-Process Neko).CloseMainWindow()"'); await page.waitForTimeout(1500);
  check('closing the window keeps the VPN', trace() && adapter() === 'Up');
  // Installing over the running program has to end it first.
  const before = Date.now(); run(`powershell -NoProfile -Command "Start-Process -Wait (Get-Item dist/*setup.exe) /S"`);
  check('installed again in ' + (Date.now() - before) + ' ms', !run('tasklist').includes('Neko.exe'));
  check('adapter gone', adapter() === ''); check('internet afterwards', trace());
  process.exit();
})().catch(e => { console.log('FAIL', e.message); process.exit(1); });
