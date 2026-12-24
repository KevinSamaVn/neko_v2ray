'use strict';
const lang = document.documentElement.lang === 'en' ? 'en' : 'vi';
const t = (text, ...values) => { let i = 0; return ((lang === 'en' && EN[text]) || text).replace(/%s/g, () => values[i++]); };
const PRESET = 'www.speedtest.net';
let S = null, view = 'home', filter = '', group = '', traffic = null, measuring = 0, tuned = '', logs = '';

// ---- the program behind the window
const waiting = new Map(); let calls = 0;
const call = (method, argument = '') => new Promise((ok, fail) => {
  waiting.set(++calls, [ok, fail]);
  nekoCall(calls, method, JSON.stringify(argument));
});
window.neko = {
  answer({ id, result, error }) {
    const [ok, fail] = waiting.get(id); waiting.delete(id);
    error ? fail(new Error(error)) : ok(result);
  },
  event(name, data) {
    if (name === 'state') {
      const was = S?.status; S = data;
      if (was && was !== S.status) {
        if (S.status === 'on') play(S.message ? 'error' : was === 'connecting' ? 'connect' : 'success');
        if (S.status === 'off') { play(S.message ? 'error' : 'disconnect'); traffic = null; }
      }
      draw();
    } else if (name === 'traffic') { traffic = data; drawTraffic(); }
    else if (name === 'delay' && S) {
      const server = S.servers.find(s => s.id === data.id);
      if (server) { server.delay = data.delay; draw(); }
    }
  },
};
// An error of the program is a text to translate, sometimes with a status code behind it.
const explain = error => { const [, text, rest] = /^(.*?)( \(\d+\))?$/s.exec(error.message); return t(text) + (rest || ''); };
const attempt = async (method, argument, done) => {
  try { const result = await call(method, argument); if (done) { play('success'); toast(t(done)); } return [result]; }
  catch (error) { play('error'); toast(explain(error)); return null; }
};

const players = {};
function play(name) {
  if (!S?.settings.sounds || !SOUNDS[name]) return;
  const p = players[name] ||= new Audio(SOUNDS[name]);
  p.currentTime = 0; p.play().catch(() => {});
}
let toastTimer;
function toast(text) {
  const box = document.getElementById('toast'); box.textContent = text; box.classList.add('show');
  clearTimeout(toastTimer); toastTimer = setTimeout(() => box.classList.remove('show'), 4000);
}

// ---- building the page. Texts only ever become text nodes, so names in links cannot carry markup.
function h(tag, props, ...children) {
  const e = document.createElement(tag);
  for (const [key, value] of Object.entries(props || {})) {
    if (key.startsWith('on')) e[key] = value;
    else if (key === 'value' || key === 'checked' || key === 'disabled') e[key] = value;
    else if (value !== false && value != null) e.setAttribute(key, value);
  }
  e.append(...children.flat().filter(c => c != null && c !== false));
  return e;
}
const button = (text, onclick, kind = '', props) => h('button', { class: 'b ' + kind, onclick: event => { play('tap'); onclick(event); }, ...props }, t(text));
const size = n => { let i = 0; while (n >= 1024 && i < 4) { n /= 1024; i++; } return (i && n < 10 ? n.toFixed(1) : Math.round(n)) + ' ' + ['B', 'KB', 'MB', 'GB', 'TB'][i]; };
const delayText = ms => ms == null ? '' : ms < 0 ? '—' : ms + ' ms';
// The delay on its own light ground: green is fast, yellow slow, red very slow or no answer.
const delayTag = ms => ms != null && h('span', { class: 'ms ' + (ms < 0 || ms > 999 ? 'bad' : ms >= 400 ? 'slow' : 'good') }, ms < 0 ? t('LỖI') : ms + ' ms');
const mask = address => {
  const parts = address.split('.');
  return parts.length > 1 ? [...parts.slice(0, -1), '***'].join('.') : address.slice(0, 6) + '***';
};
// The servers that share the connections right now, if the selected one is among them.
const shared = () => { const ids = S.settings.together || []; return ids.length > 1 && ids.includes(S.selected) ? ids : []; };
const live = () => S.status === 'on' || S.status === 'recovering';

function draw() {
  if (!S) return;
  const root = document.documentElement.style;
  root.setProperty('--veil', document.getElementById('picture').style.backgroundImage ? S.settings.veil / 100 : 1);
  const page = document.getElementById('page');
  const typing = document.activeElement?.dataset?.keep, at = document.activeElement?.selectionStart;
  const scroll = page.querySelector('.list')?.scrollTop, top = page.scrollTop;
  document.getElementById('tabs').replaceChildren(...[['home', 'Máy chủ'], ['settings', 'Cài đặt'], ['log', 'Nhật ký']].map(([id, name]) =>
    h('button', { class: 'chip ' + (view === id ? '' : 'plain'), 'aria-current': view === id ? 'page' : null, onclick: () => go(id) }, t(name))),
    h('button', { class: 'chip plain', 'data-tour': 'help', 'aria-label': t('Xem lại hướng dẫn'), title: t('Xem lại hướng dẫn'), onclick: showGuide }, '?'));
  page.replaceChildren(view === 'home' ? home() : view === 'settings' ? settings() : log());
  page.scrollTop = top;
  const list = page.querySelector('.list'); if (list && scroll) list.scrollTop = scroll;
  if (typing) { const field = page.querySelector(`[data-keep="${typing}"]`); field?.focus(); if (at != null) field?.setSelectionRange?.(at, at); }
  drawTraffic(); guideIfDue();
}
async function go(id) {
  play('open'); view = id; draw(); document.getElementById('page').scrollTop = 0;
  if (id === 'log') { logs = await call('logs'); draw(); }
}

// ---- servers
function home() {
  const servers = S.servers.filter(s => (!group || s.sub === group) && s.name.toLowerCase().includes(filter.toLowerCase()));
  const current = S.servers.find(s => s.id === S.selected), plan = S.subscriptions.find(s => s.id === (group || current?.sub));
  if (group && !S.subscriptions.some(s => s.id === group)) group = '';
  return h('div', { class: 'home' },
    h('section', { class: 'left' },
      h('div', { class: 'tools' },
        h('input', { type: 'text', placeholder: t('Tìm máy chủ'), value: filter, 'data-keep': 'filter', 'aria-label': t('Tìm máy chủ'), oninput: e => { filter = e.target.value; draw(); } }),
        button('Đo tất cả', () => measure(servers.map(s => s.id)), 'sky', { disabled: measuring > 0 || !servers.length, 'data-tour': 'measure' }),
        S.servers.length > 0 && button('Thay Đổi Address', changeAddress, 'mint', { 'data-tour': 'address' }),
        button('Thêm', add, '', { 'data-tour': 'add' })),
      S.subscriptions.length > 0 && h('div', { class: 'chips' }, [{ id: '', name: t('Tất cả') }, ...S.subscriptions].map(s =>
        h('button', { class: 'chip ' + (group === s.id ? '' : 'plain'), onclick: () => { play('select'); group = s.id; draw(); } }, s.name))),
      plan && usagePanel(plan),
      h('div', { class: 'list' }, servers.length ? servers.map(row) : S.servers.length ? h('p', { class: 'soft' }, t('Không tìm thấy máy chủ nào.')) :
        h('div', { class: 'box empty' }, h('img', { src: LOGO, alt: '' }), h('p', { class: 'name' }, t('Chưa có máy chủ nào.')), button('Thêm máy chủ', add)))),
    h('aside', { class: 'box panel' },
      h('div', { class: 'box cat ' + (S.status === 'on' ? 'live' : '') }, h('img', { src: LOGO, alt: '' })),
      h('div', { class: 'status ' + (S.status === 'on' ? 'good' : S.status === 'recovering' ? 'bad' : '') }, t({ off: 'CHƯA KẾT NỐI', connecting: 'ĐANG KẾT NỐI…', on: 'ĐÃ KẾT NỐI', recovering: 'ĐANG KHÔI PHỤC…', stopping: 'ĐANG NGẮT…' }[S.status])),
      h('div', { class: 'line soft', style: 'text-align:center' }, shared().length ? t('Gộp tốc độ: %s máy chủ', shared().length) : current ? current.name : t('Hãy thêm máy chủ để bắt đầu.')),
      S.message && h('div', { class: 'bad', style: 'font-size:19px' }, explain({ message: S.message })),
      button(live() ? 'NGẮT' : 'KẾT NỐI', () => attempt(live() ? 'disconnect' : 'connect'), 'big ' + (live() ? 'pink' : ''), { disabled: !live() && S.status !== 'off' }),
      button(measuring ? 'Đang đo…' : 'ĐO TRỄ', () => measure([S.selected]), 'sky', { disabled: measuring > 0 || !current }),
      h('div', { class: 'rates', id: 'rates' })));
}
function drawTraffic() {
  const box = document.getElementById('rates'); if (!box) return;
  const n = traffic || { up: 0, down: 0, sent: 0, received: 0 };
  box.replaceChildren(h('div', {}, h('b', {}, '↓ ' + size(n.down) + '/s'), h('span', { class: 'soft' }, size(n.received))),
    h('div', {}, h('b', {}, '↑ ' + size(n.up) + '/s'), h('span', { class: 'soft' }, size(n.sent))));
}
function row(s) {
  const chosen = s.id === S.selected;
  const choose = () => { if (!chosen) { play('select'); attempt('select', s.id); } };
  return h('div', { class: 'box server' + (chosen ? ' on' : ''), role: 'button', tabindex: 0, 'aria-pressed': String(chosen), onclick: choose,
    onkeydown: e => { if (e.target === e.currentTarget && (e.key === 'Enter' || e.key === ' ')) { e.preventDefault(); choose(); } },
    oncontextmenu: e => { e.preventDefault(); menu(s); } },
  h('div', { class: 'main' },
    h('div', { class: 'line name' }, s.name),
    h('div', { class: 'line soft' }, mask(s.address) + ' : ' + s.port),
    h('div', { class: 'line accent' }, s.summary, s.decoy && h('span', { class: 'tag' }, 'SPOOF SNI'), (S.settings.together || []).includes(s.id) && h('span', { class: 'tag' }, t('GỘP')))),
  delayTag(s.delay),
  h('button', { class: 'more', 'aria-label': t('Thêm lựa chọn'), onclick: e => { e.stopPropagation(); play('open'); menu(s); } }, '⋮'));
}
/** Data allowance and expiry of a subscription, light in both themes so that it is not taken for a server. */
function usagePanel(s) {
  const known = s.used || s.total || s.expires, share = s.total ? Math.min(1, s.used / s.total) : 0, left = Math.floor((s.expires - Date.now() / 1000) / 86400);
  const stat = (name, value, detail, alarm) => h('div', {}, h('div', { class: 'label' }, t(name)), h('div', { class: 'value line' + (alarm ? ' alarm' : '') }, value), h('div', { class: 'line' }, detail));
  let site = ''; try { site = new URL(s.url).host; } catch { /* no website */ }
  return h('div', { class: 'box usage' },
    stat('DUNG LƯỢNG', known ? size(s.used) : '—', !known ? t('Chưa có thông tin') : '/ ' + (s.total ? size(s.total) : t('Không giới hạn')), share >= .9),
    stat('HẠN DÙNG', !known ? '—' : !s.expires ? t('Không hết hạn') : left < 0 ? t('Đã hết hạn') : left < 1 ? t('Hết hạn hôm nay') : t('Còn %s ngày', left),
      !known ? t('Chưa có thông tin') : s.expires ? new Date(s.expires * 1000).toLocaleDateString(lang) : '', s.expires && left < 3),
    s.total > 0 && h('div', { class: 'blocks', role: 'img', 'aria-label': Math.round(share * 100) + '%' }, Array.from({ length: 20 }, (_, i) =>
      h('i', { class: i < share * 20 && (i === 0 || i + .5 < share * 20) ? share >= .9 ? 'alarm' : share >= .7 ? 'gold' : 'full' : '' }))),
    site && h('button', { class: 'line site', onclick: () => { play('tap'); attempt('site', s.id); } }, site));
}
async function measure(ids) { measuring++; draw(); await attempt('measure', ids); measuring--; play('success'); draw(); }

// ---- dialogs
function open(...content) {
  const d = document.getElementById('dialog');
  d.replaceChildren(h('div', { class: 'box form' }, ...content));
  d.onclick = e => { if (e.target === d) d.close(); };
  if (!d.open) d.showModal();
}
const close = () => document.getElementById('dialog').close();
const cancel = () => button('Đóng', close, 'plain');
function menu(s) {
  open(h('h2', { class: 'line' }, s.name),
    button('Sao chép link', async () => { const r = await attempt('link', s.id); if (r) { copy(r[0]); close(); } }, 'sky'),
    button('Sửa', () => edit(s)),
    button('Xoá', () => open(h('h2', {}, t('Xoá máy chủ này?')), h('p', { class: 'line' }, s.name),
      h('div', { class: 'buttons' }, cancel(), button('Xoá', async () => { close(); if (await attempt('delete', s.id)) play('delete'); }, 'pink'))), 'pink'),
    cancel());
}
function together() {
  const chosen = new Set(S.settings.together || []), problem = h('p', { class: 'bad' });
  const use = async ids => { problem.textContent = ''; try { await call('together', ids); play('success'); close(); } catch (error) { play('error'); problem.textContent = explain(error); } };
  open(h('h2', {}, t('Gộp tốc độ')), h('p', { class: 'soft' }, t('Các kết nối được chia đều cho những máy chủ bạn chọn. Tải nhiều luồng nhanh hơn, còn một luồng đơn thì không. Trang web sẽ thấy nhiều IP, nên hãy tắt khi vào ngân hàng.')),
    h('div', { class: 'pick' }, S.servers.map(s => h('label', { class: 'check' }, h('input', { type: 'checkbox', checked: chosen.has(s.id), onchange: e => { play('select'); e.target.checked ? chosen.add(s.id) : chosen.delete(s.id); } }),
      h('span', { class: 'line' }, s.name), delayTag(s.delay)))),
    problem, h('div', { class: 'buttons' }, cancel(), shared().length > 0 && button('Bỏ gộp', () => use([]), 'pink'), button('Gộp', () => use([...chosen]))));
}
/** Two steps in one window: which servers, then the address they all get. */
function changeAddress() {
  const chosen = new Set(), main = s => s.proto === 'vless' && s.options?.type === 'ws' && s.options.security === 'tls';
  const from = s => S.subscriptions.find(g => g.id === s.sub)?.name;
  const field = h('input', { type: 'text', placeholder: 'www.speedtest.net', spellcheck: 'false', 'aria-label': 'Address' });
  function pick() {
    const all = [], next = button('', type);
    const count = () => { next.textContent = t('Tiếp tục (%s)', chosen.size); next.disabled = !chosen.size; all.forEach(f => f()); };
    const group = (name, servers) => {
      if (!servers.length) return [];
      const boxes = servers.map(s => h('input', { type: 'checkbox', checked: chosen.has(s.id), onchange: e => { play('select'); e.target.checked ? chosen.add(s.id) : chosen.delete(s.id); count(); } }));
      const top = h('input', { type: 'checkbox', onchange: e => { play('select'); servers.forEach((s, i) => { boxes[i].checked = e.target.checked; e.target.checked ? chosen.add(s.id) : chosen.delete(s.id); }); count(); } });
      all.push(() => { const n = boxes.filter(b => b.checked).length; top.checked = n === boxes.length; top.indeterminate = n > 0 && n < boxes.length; });
      return [h('label', { class: 'check accent' }, top, h('span', { class: 'line' }, `${name} (${servers.length})`)),
        ...servers.map((s, i) => h('label', { class: 'check' }, boxes[i], h('span', { class: 'line' }, s.name, h('small', { class: 'line' }, [mask(s.address), from(s), !main(s) && s.summary].filter(Boolean).join(' · ')))))];
    };
    open(h('h2', {}, t('Thay Đổi Address')), h('p', { class: 'soft' }, t('Chọn các cấu hình muốn đổi address.')),
      h('div', { class: 'pick' }, group('VLESS / WS / TLS', S.servers.filter(main)), group(t('Cấu hình khác'), S.servers.filter(s => !main(s)))),
      h('div', { class: 'buttons' }, cancel(), next));
    count();
  }
  function type() {
    const problem = h('p', { class: 'bad' });
    const ok = button('Xác nhận', async () => {
      ok.disabled = true; problem.textContent = '';
      try { const address = field.value.trim(), n = await call('address', { ids: [...chosen], address }); play('success'); close(); toast(t('Đã đổi %s cấu hình sang %s', n, address)); }
      catch (error) { play('error'); problem.textContent = explain(error); }
      ok.disabled = false;
    });
    field.onkeydown = e => { if (e.key === 'Enter' && !ok.disabled) { e.preventDefault(); ok.click(); } };
    open(h('h2', {}, t('Thay Đổi Address')), h('p', { class: 'soft' }, t('Nhập tên miền hoặc IP mới cho %s cấu hình:', chosen.size)), field, problem,
      h('div', { class: 'buttons' }, button('Quay lại', pick, 'plain'), ok));
    field.focus();
  }
  pick();
}
async function copy(text) { try { await navigator.clipboard.writeText(text); } catch { const area = h('textarea', { value: text }); document.getElementById('dialog').append(area); area.select(); document.execCommand('copy'); area.remove(); } toast(t('Đã chép.')); }
function add() {
  const field = h('textarea', { rows: 5, spellcheck: 'false', placeholder: 'vless://…\nhttps://…', 'aria-label': t('Dán link máy chủ hoặc link đăng ký') });
  const problem = h('p', { class: 'bad' });
  const ok = button('Thêm', async () => {
    ok.disabled = true; problem.textContent = t('Đang tải…');
    try { await call('add', field.value); play('success'); close(); } catch (error) { play('error'); problem.textContent = explain(error); }
    ok.disabled = false;
  });
  open(h('h2', {}, t('Thêm máy chủ')), h('p', { class: 'soft' }, t('Dán link máy chủ hoặc link đăng ký'), '. ', t('Hỗ trợ vless, vmess, trojan, ss và link đăng ký https.')), field, problem, h('div', { class: 'buttons' }, cancel(), ok));
  field.focus();
}
function edit(s) {
  const fields = {}, copyOf = structuredClone(s); copyOf.options ||= {};
  const field = (key, name, type = 'text', value = copyOf.options[key] || '') => h('label', { class: 'field' }, fields[key] = h('input', { type, value, placeholder: ' ', spellcheck: 'false' }), h('span', { class: 'line' }, t(name)));
  const problem = h('p', { class: 'bad' });
  // With the address www.speedtest.net the decoy is on without being asked, see neko.PresetDomain.
  const preset = address => address.trim().replace(/\.$/, '').toLowerCase() === PRESET, wasPreset = preset(s.address);
  let spoofed = !!(copyOf.options.spoof || s.decoy), touched = false;
  const decoy = h('div', { class: 'pair' }, field('spoof', 'Tên miền giả', 'text', copyOf.options.spoof || s.decoy), field('spoofTTL', 'TTL gói giả (trống = tự đo)', 'number', copyOf.options.spoof ? copyOf.options.spoofTTL || '' : s.decoy && wasPreset ? '1' : ''));
  const lure = h('button', { class: 'row', type: 'button', role: 'switch', onclick: () => { touched = true; play(spoofed ? 'toggle_off' : 'toggle_on'); setSpoof(!spoofed); } }, caption('SNI giả (Spoof SNI)', t('Tên miền mà nhà mạng nhìn thấy. Phải khác với SNI thật.')), h('span', { class: 'box switch' }));
  const setSpoof = on => {
    spoofed = on; lure.setAttribute('aria-checked', String(on)); decoy.hidden = !on;
    if (on && !fields.spoof.value.trim() && preset(fields.address?.value ?? s.address)) { fields.spoof.value = PRESET; fields.spoofTTL.value = '1'; }
  };
  setSpoof(spoofed);
  const keepSpoof = () => {
    const o = copyOf.options, name = fields.spoof.value.trim(), ttl = fields.spoofTTL.value.trim();
    const automatic = preset(copyOf.address) ? name.toLowerCase() === PRESET && ttl === '1' : !s.options?.spoof && s.decoy && s.address === copyOf.address && name === s.decoy && !ttl;
    if (!spoofed && !touched && !o.spoof) return;
    delete o.spoof; delete o.spoofTTL; if (!spoofed || o.spoofMethod === 'off') delete o.spoofMethod;
    if (!spoofed) o.spoofMethod = 'off'; else if (!automatic) { if (name) o.spoof = name; if (name && ttl) o.spoofTTL = ttl; }
  };
  open(h('h2', {}, t('Sửa máy chủ')), field('name', 'Tên', 'text', s.name),
    h('div', { class: 'pair' }, field('address', 'Địa chỉ', 'text', s.address), field('port', 'Cổng', 'number', s.port)),
    field('secret', s.proto === 'vless' || s.proto === 'vmess' ? 'UUID' : 'Mật khẩu', 'text', s.secret),
    h('div', { class: 'pair' }, field('sni', 'SNI'), field('host', 'Host')), field('path', 'Đường dẫn (path)'),
    copyOf.options.security === 'tls' && [lure, decoy],
    problem, h('div', { class: 'buttons' }, cancel(), button('Lưu', async () => {
      for (const [key, input] of Object.entries(fields)) {
        const value = input.value.trim(); if (key.startsWith('spoof')) continue;
        if (key === 'port') copyOf.port = Number(value) | 0;
        else if (['name', 'address', 'secret'].includes(key)) copyOf[key] = value;
        else if (value) copyOf.options[key] = value; else delete copyOf.options[key];
      }
      if (copyOf.options.security === 'tls') keepSpoof();
      try { await call('edit', copyOf); play('success'); close(); } catch (error) { play('error'); problem.textContent = explain(error); }
    })));
  let last = s.address;
  fields.address.oninput = () => { const now = fields.address.value; if (!touched && preset(now) && !preset(last) && copyOf.options.security === 'tls') setSpoof(true); last = now; };
}

// ---- settings
const save = change => attempt('settings', { ...S.settings, ...change });
const section = (name, ...rows) => h('section', { class: 'section', 'data-tour': { 'GÓI ĐĂNG KÝ': 'subs', 'GIAO DIỆN': 'look' }[name] }, h('h2', { class: 'box' }, t(name)), h('div', { class: 'box rows' }, ...rows));
const caption = (name, detail) => h('span', {}, t(name), detail && h('small', {}, detail));
const toggle = (name, detail, on, change) => h('button', { class: 'row', role: 'switch', 'aria-checked': String(!!on), onclick: () => { play(on ? 'toggle_off' : 'toggle_on'); change(!on); } }, caption(name, t(detail)), h('span', { class: 'box switch' }));
const setting = (key, name, detail) => toggle(name, detail, S.settings[key], v => save({ [key]: v }));
const line = (name, detail, value, placeholder, change) => h('label', {}, caption(name, t(detail)),
  h('input', { type: 'text', value, placeholder, spellcheck: 'false', 'data-keep': name, style: 'margin-top:6px', onchange: e => change(e.target.value.trim()) }));

function settings() {
  return h('div', { class: 'settings' },
    section('TỐC ĐỘ VÀ ỔN ĐỊNH',
      h('div', { class: 'row' }, caption('Đo và giảm độ trễ', tuned || t('Đo máy chủ đang chọn rồi tự dùng cách mở kết nối nhanh hơn.')), button('Đo', tune, 'sky', { disabled: measuring > 0 })),
      h('div', { class: 'row', 'data-tour': 'together' }, caption('Gộp tốc độ', shared().length ? t('Đang gộp %s máy chủ.', shared().length) : t('Dùng nhiều máy chủ cùng lúc để tải nhanh hơn.')), button('Chọn', together, 'sky', { disabled: S.servers.length < 2 })),
      setting('autoRecover', 'Tự nối lại', 'Khi VPN báo đã kết nối nhưng không vào được mạng, app tự khôi phục mà không tắt VPN.'),
      setting('keepAlive', 'Giữ kết nối lâu dài', 'Giữ các kết nối đang chờ, ít bị ngắt khi nhắn tin và gọi điện.'),
      setting('boost', 'Tăng tốc tải và DNS', 'Bộ đệm lớn hơn và trả lời ngay tên miền đã biết.'),
      setting('blockQUIC', 'Chặn QUIC (UDP 443)', 'Nên thử khi YouTube hoặc Facebook chậm.')),
    section('KHỞI ĐỘNG',
      toggle('Mở cùng Windows', 'App tự mở ẩn ở khay hệ thống khi bạn đăng nhập.', S.autostart, v => attempt('autostart', v)),
      setting('autoConnect', 'Tự kết nối khi mở app', 'Dùng máy chủ đang chọn.')),
    S.subscriptions.length > 0 && section('GÓI ĐĂNG KÝ', ...S.subscriptions.map(s => h('div', {},
      h('div', { class: 'line' }, s.name), h('small', { class: 'note' }, usage(s)),
      h('div', { class: 'buttons', style: 'margin-top:8px' }, button('Cập nhật', () => attempt('refresh', s.id, 'Đã cập nhật.'), 'sky'),
        button('Xoá', () => open(h('h2', {}, t('Xoá gói này và các máy chủ của nó?')), h('p', { class: 'line' }, s.name), h('div', { class: 'buttons' }, cancel(),
          button('Xoá', async () => { close(); if (await attempt('deleteSubscription', s.id)) play('delete'); }, 'pink'))), 'pink'))))),
    section('SPOOF SNI VÀ MẠNG',
      setting('autoSpoof', 'Tự động Spoof SNI', 'Server TLS kết nối tới tên miền khác với SNI sẽ dùng tên miền đó làm SNI mồi. Máy chủ có sẵn Spoof trong link luôn được dùng.'),
      setting('fragment', 'Phân mảnh (Fragment)', 'Cắt nhỏ gói mở đầu TLS. Nên thử khi nhà mạng chặn theo tên miền.'),
      line('DNS từ xa', 'Mọi truy vấn DNS đi qua máy chủ.', S.settings.remoteDNS, '1.1.1.1', v => save({ remoteDNS: v })),
      line('Ứng dụng không đi qua VPN', 'Tên tệp, cách nhau bằng dấu phẩy.', (S.settings.directApps || []).join(', '), 'zalo.exe, steam.exe', v => save({ directApps: v.split(',').map(n => n.trim()) })),
      toggle('Chia sẻ cho máy khác', 'Mở proxy HTTP và SOCKS cho các máy cùng mạng. Không có mật khẩu, chỉ bật ở mạng bạn tin tưởng.', S.settings.lan, v => save({ lan: v })),
      S.settings.lan && h('p', { class: 'good' }, (S.lanAddress || '?') + ':10808')),
    section('GIAO DIỆN',
      setting('sounds', 'Hiệu ứng âm thanh', 'Âm thanh 8-bit khi bấm và khi kết nối.'),
      h('div', {}, caption('Hình nền ứng dụng', t('Chọn ảnh trong máy hoặc dán link ảnh https.')),
        h('div', { class: 'buttons', style: 'margin-top:8px' }, button('Chọn ảnh', pickPicture, 'sky'), button('Dán link', linkPicture, 'sky'),
          hasPicture() && button('Bỏ hình nền', () => setPicture(''), 'pink'))),
      hasPicture() && h('label', {}, t('Độ phủ nền'), h('input', { type: 'range', min: 0, max: 90, value: S.settings.veil,
        oninput: e => document.documentElement.style.setProperty('--veil', e.target.value / 100), onchange: e => save({ veil: Number(e.target.value) }) }))),
    section('GIỚI THIỆU', h('p', {}, 'Neko V2ray made by Tnvan & Opus.'), h('p', { class: 'soft' }, `Neko v2ray ${S.version} · Xray-core ${S.core}`),
      h('button', { class: 'accent', 'data-tour': 'site', style: 'text-decoration:underline', onclick: () => attempt('website') }, 'nekovpn.org')));
}
const usage = s => [s.used || s.total ? size(s.used) + (s.total ? ' / ' + size(s.total) : '') : '', s.expires ? t('Hết hạn %s', new Date(s.expires * 1000).toLocaleDateString(lang)) : ''].filter(Boolean).join(' · ');
async function tune() {
  measuring++; tuned = t('Đang đo…'); draw();
  try {
    const r = await call('tune');
    tuned = !r.possible ? t('Máy chủ này không cần hoặc không dùng được Mux.') : r.useIt ? t('Kết nối mới: %s → %s với Mux. Đã bật Mux cho máy chủ này.', delayText(r.plain), delayText(r.mux))
      : t('Kết nối mới: %s, với Mux: %s. Giữ nguyên, không dùng Mux.', delayText(r.plain), delayText(r.mux));
    play('success');
  } catch (error) { tuned = explain(error); play('error'); }
  measuring--; draw();
}

const hasPicture = () => !!document.getElementById('picture').style.backgroundImage;
const showPicture = url => { document.getElementById('picture').style.backgroundImage = url && `url("${url}")`; draw(); };
// Drawn again at a sensible size, so that whatever was chosen ends up as a plain JPEG.
async function setPicture(source) {
  let url = '';
  if (source) {
    const image = new Image(); image.src = source;
    try { await image.decode(); } catch { play('error'); return toast(t('Link này không phải là ảnh.')); }
    const scale = Math.min(1, 1920 / Math.max(image.width, image.height)), canvas = h('canvas', { width: Math.round(image.width * scale), height: Math.round(image.height * scale) });
    canvas.getContext('2d').drawImage(image, 0, 0, canvas.width, canvas.height);
    url = canvas.toDataURL('image/jpeg', .85);
  }
  if (await attempt('savePicture', url)) showPicture(url);
}
function pickPicture() {
  const input = h('input', { type: 'file', accept: 'image/*' });
  input.onchange = () => { if (!input.files[0]) return; const url = URL.createObjectURL(input.files[0]); setPicture(url).finally(() => URL.revokeObjectURL(url)); };
  input.click();
}
function linkPicture() {
  const field = h('input', { type: 'text', placeholder: 'https://…', spellcheck: 'false' });
  open(h('h2', {}, t('Hình nền từ link')), field, h('div', { class: 'buttons' }, cancel(), button('Tải ảnh', async () => {
    const r = await attempt('fetchPicture', field.value.trim()); if (r) { await setPicture(r[0]); close(); }
  })));
  field.focus();
}

function log() {
  return h('div', { class: 'box', style: 'display:grid;gap:12px' },
    h('p', { class: 'bad' }, t('Nhật ký có thể chứa tên trang web và địa chỉ máy chủ. Hãy xoá trước khi gửi cho người khác.')),
    h('div', { class: 'buttons' }, button('Tải lại', async () => { logs = await call('logs'); draw(); }, 'sky'), button('Chép', () => copy(logs))),
    h('pre', {}, logs || t('Chưa có nhật ký.')));
}

addEventListener('load', async () => { S = await call('state'); draw(); showPicture(await call('picture')); });
addEventListener('focus', () => S && guideIfDue());
addEventListener('pointerdown', () => S && setTimeout(guideIfDue));
