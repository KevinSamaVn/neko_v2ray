'use strict';
const lang = document.documentElement.lang === 'en' ? 'en' : 'vi';
const t = (text, ...values) => { let i = 0; return ((lang === 'en' && EN[text]) || text).replace(/%s/g, () => values[i++]); };
const PRESET = 'www.speedtest.net';
let S = null, view = 'home', filter = '', group = '', traffic = null, measuring = 0, tuned = '', logs = { errors: [], usual: [] };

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
      if (orders && orders.user !== S.account?.user) orders = null;
      draw(); offerUpdate();
    } else if (name === 'traffic') { traffic = data; drawTraffic(); }
    else if (name === 'download') neko.download?.(data);
    else if (name === 'delay' && S) {
      const server = S.servers.find(s => s.id === data.id);
      if (server) { server.delay = data.delay; drawSoon(); }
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
    if (key.startsWith('on')) { e[key] = value; (e.handlers ||= []).push(key); }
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

/** Makes the page like the new one but keeps what is there, so that changes can move and typing goes on. */
function morph(old, now) {
  if (old.nodeType !== now.nodeType || old.nodeName !== now.nodeName || old.nodeName === 'CANVAS' || old.className?.split(' ')[0] !== now.className?.split(' ')[0]) return old.replaceWith(now);
  if (old.nodeType === 3) { if (old.data !== now.data) old.data = now.data; return; }
  for (const { name } of [...old.attributes]) if (!now.hasAttribute(name)) old.removeAttribute(name);
  for (const { name, value } of now.attributes) if (old.getAttribute(name) !== value) old.setAttribute(name, value);
  for (const name of old.handlers || []) old[name] = null;
  for (const name of now.handlers || []) old[name] = now[name];
  old.handlers = now.handlers;
  for (const name of ['value', 'checked', 'disabled']) if (name in now && old[name] !== now[name] && !(name === 'value' && old === document.activeElement)) old[name] = now[name];
  const mine = [...old.childNodes], theirs = [...now.childNodes];
  theirs.forEach((child, i) => mine[i] ? morph(mine[i], child) : old.append(child));
  mine.slice(theirs.length).forEach(child => child.remove());
}
let drawn = '', drawing = 0;
// Many results at once are drawn once.
const drawSoon = () => { drawing ||= requestAnimationFrame(() => { drawing = 0; draw(); }); };
function draw() {
  if (!S) return;
  const root = document.documentElement.style;
  root.setProperty('--veil', document.getElementById('picture').style.backgroundImage ? S.settings.veil / 100 : 1);
  const page = document.getElementById('page');
  document.getElementById('tabs').replaceChildren(...[['home', 'Máy chủ'], ['settings', 'Cài đặt']].map(([id, name]) =>
    h('button', { class: 'chip ' + (view === id ? '' : 'plain'), 'aria-current': view === id ? 'page' : null, onclick: () => go(id) }, t(name))),
    h('button', { class: 'chip plain', 'data-tour': 'help', 'aria-label': t('Xem lại hướng dẫn'), title: t('Xem lại hướng dẫn'), onclick: showGuide }, '?'));
  const now = view === 'home' ? home() : view === 'settings' ? settings() : log();
  if (drawn === view && page.firstChild) morph(page.firstChild, now);
  else { drawn = view; now.classList.add('enter'); now.addEventListener('animationend', e => e.target === now && now.classList.remove('enter')); page.replaceChildren(now); }
  drawTraffic(); guideIfDue();
}
async function go(id) {
  play('select'); view = id; draw(); document.getElementById('page').scrollTop = 0;
  if (id === 'log') readLog();
  if (id === 'settings' && S.account && !S.account.ended) loadOrders();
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
        h('div', { class: 'box empty' }, h('button', { class: 'floating', 'aria-label': 'Neko', onclick: e => { play('select'); pop(e.currentTarget); } }, h('img', { src: LOGO, alt: '' })), h('p', { class: 'name' }, t('Chưa có máy chủ nào.')), button('Đăng nhập Neko', signIn), button('Thêm máy chủ', add, 'sky')))),
    h('aside', { class: 'box panel' },
      h('div', { class: 'box cat ' + (S.status === 'on' ? 'live' : '') }, h('img', { src: LOGO, alt: '' })),
      h('div', { class: 'status ' + (S.status === 'on' ? 'good' : S.status === 'recovering' ? 'bad' : '') }, t({ off: 'CHƯA KẾT NỐI', connecting: 'ĐANG KẾT NỐI…', on: 'ĐÃ KẾT NỐI', recovering: 'ĐANG KHÔI PHỤC…', stopping: 'ĐANG NGẮT…' }[S.status])),
      h('div', { class: 'line soft', style: 'text-align:center' }, shared().length ? t('Gộp tốc độ: %s máy chủ', shared().length) : current ? current.name : t('Hãy thêm máy chủ để bắt đầu.')),
      S.message && h('div', { class: 'bad', style: 'font-size:19px' }, explain({ message: S.message })),
      h('div', { class: 'rates', id: 'rates' }),
      h('div', { class: 'keys' }, button(measuring ? 'Đang đo…' : 'ĐO TRỄ', () => measure([S.selected]), 'sky', { disabled: measuring > 0 || !current }),
        button('Nhật ký', () => go('log'), 'plain'),
        h('button', { class: 'b plain', 'aria-label': t('Hiệu ứng âm thanh'), title: t('Hiệu ứng âm thanh'), 'aria-pressed': String(S.settings.sounds), onclick: async () => { play('toggle_off'); await save({ sounds: !S.settings.sounds }); play('toggle_on'); } }, pixelIcon('snd'))),
      button(live() ? 'NGẮT' : 'KẾT NỐI', () => attempt(live() ? 'disconnect' : 'connect'), 'big ' + (live() ? 'pink' : ''), { disabled: !live() && S.status !== 'off' }),
    ));
}
function drawTraffic() {
  const box = document.getElementById('rates'); if (!box) return;
  const n = traffic || { up: 0, down: 0, sent: 0, received: 0 };
  const seconds = live() && S.since > 0 ? Math.max(0, Math.floor((Date.now() - S.since) / 1000)) : 0, two = n => String(n).padStart(2, '0');
  const cell = (name, value, detail, kind) => h('div', { class: kind }, h('small', {}, t(name)), h('b', {}, value), h('small', {}, detail));
  const now = [cell('Thời gian', (seconds >= 3600 ? Math.floor(seconds / 3600) + ':' : '') + two(Math.floor(seconds % 3600 / 60)) + ':' + two(seconds % 60), seconds ? new Date(S.since).toLocaleTimeString(lang, { hour: '2-digit', minute: '2-digit' }) : '', 'time'),
    cell('↓ Tải xuống', size(n.down) + '/s', size(n.received), 'down'), cell('↑ Tải lên', size(n.up) + '/s', size(n.sent), 'up')];
  if (box.children.length) now.forEach((c, i) => morph(box.children[i], c)); else box.replaceChildren(...now);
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
    h('div', { class: 'line accent' }, s.summary, s.decoy && h('span', { class: 'tag' }, 'SPOOF SNI'), s.plain && h('span', { class: 'tag plaintag', title: t('Không có mã hoá') }, 'N.T/E'), (S.settings.together || []).includes(s.id) && h('span', { class: 'tag' }, t('GỘP')))),
  delayTag(s.delay),
  h('button', { class: 'more', 'aria-label': t('Thêm lựa chọn'), onclick: e => { e.stopPropagation(); play('open'); menu(s); } }, '⋮'));
}
/** Data allowance and expiry of a subscription, light in both themes so that it is not taken for a server. */
function usagePanel(s) {
  const share = s.total > 0 ? Math.min(1, s.used / s.total) : 0, left = Math.floor((s.expires - Date.now() / 1000) / 86400);
  const stat = (name, value, detail, alarm) => h('div', {}, h('div', { class: 'label' }, t(name)), h('div', { class: 'value line' + (alarm ? ' alarm' : '') }, value), h('div', { class: 'line' }, detail));
  let site = ''; try { site = new URL(s.url).host; } catch { /* no website */ }
  return h('div', { class: 'box usage' },
    stat('DUNG LƯỢNG', s.total < 0 && !s.used ? t('Hem biết nữa') : size(s.used), s.total < 0 ? '' : '/ ' + (s.total ? size(s.total) : t('Không giới hạn')), share >= .9),
    stat('HẠN DÙNG', s.expires < 0 ? t('Hem biết nữa') : !s.expires ? t('Chưa kích hoạt') : left < 0 ? t('Đã hết hạn') : left < 1 ? t('Hết hạn hôm nay') : t('Còn %s ngày', left),
      s.expires > 0 ? new Date(s.expires * 1000).toLocaleDateString(lang) : '', s.expires > 0 && left < 3),
    (s.total < 0 || s.expires < 0) && h('div', { class: 'note unknown' }, t('Neko hong đọc được thông tin của link này :(')),
    s.total > 0 && h('div', { class: 'blocks', role: 'img', 'aria-label': Math.round(share * 100) + '%' }, Array.from({ length: 20 }, (_, i) =>
      h('i', { class: i < share * 20 && (i === 0 || i + .5 < share * 20) ? share >= .9 ? 'alarm' : share >= .7 ? 'gold' : 'full' : '' }))),
    site && h('button', { class: 'line site', onclick: () => { play('tap'); attempt('site', s.id); } }, site));
}
async function measure(ids) { measuring++; play('test'); draw(); await attempt('measure', ids); measuring--; play('success'); draw(); }

// ---- dialogs
function open(...content) {
  const d = document.getElementById('dialog');
  d.replaceChildren(h('div', { class: 'box form' }, ...content));
  d.onclick = e => { if (e.target === d) d.close(); };
  if (!d.open) { d.showModal(); d.onclose = () => { play('close'); offerUpdate(); }; }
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
  open(h('h2', {}, t('Thêm máy chủ')), h('p', { class: 'soft' }, t('Dán link máy chủ hoặc link đăng ký'), '. ', t('Hỗ trợ vless, vmess, trojan, ss và link đăng ký.')), field, problem, h('div', { class: 'buttons' }, !S.account && button('Đăng nhập Neko', signIn, 'sky'), cancel(), ok));
  field.focus();
}
/** The customer account of you.nekovpn.org. The password goes to the portal once and is not kept. */
function signIn() {
  const input = (name, props) => { const field = h('input', { type: 'text', placeholder: ' ', spellcheck: 'false', ...props }); return [field, h('label', { class: 'field' }, field, h('span', { class: 'line' }, t(name)))]; };
  const [user, userBox] = input('Tài khoản hoặc email', { autocomplete: 'username', value: S.account?.user || '' }), [password, passwordBox] = input('Mật khẩu', { type: 'password', autocomplete: 'current-password' });
  const [otp, otpBox] = input('Mã 2FA 6 số', { inputmode: 'numeric', maxlength: 6, autocomplete: 'one-time-code' }); otpBox.hidden = true;
  const problem = h('p', { class: 'bad' });
  const ok = button('Đăng nhập', async () => {
    if (!user.value.trim() || !password.value) { problem.textContent = t('Hãy nhập tài khoản và mật khẩu.'); return (user.value.trim() ? password : user).focus(); }
    ok.disabled = true; problem.textContent = t('Đang đăng nhập…');
    try {
      const r = await call('signIn', { username: user.value.trim(), password: password.value, otp: otpBox.hidden ? '' : otp.value.trim() });
      if (r.otp) { problem.textContent = otpBox.hidden ? '' : r.message; otpBox.hidden = false; otp.value = ''; otp.focus(); }
      else { play('success'); close(); toast(r.plans ? t('Đã đăng nhập và đồng bộ %s gói còn hạn.', r.plans) : t('Đã đăng nhập. Tài khoản chưa có gói nào còn hạn.')); }
    } catch (error) {
      play('error');
      // Signed in, but the plans could not be fetched yet: the app tries again by itself.
      if (S.account && !S.account.ended) { close(); toast(explain(error)); } else problem.textContent = explain(error);
    }
    ok.disabled = false;
  });
  open(h('form', { class: 'form', onsubmit: e => { e.preventDefault(); if (!ok.disabled) ok.click(); } }, h('h2', {}, t('Đăng nhập Neko')), h('p', { class: 'soft' }, t('Dùng tài khoản của you.nekovpn.org. App tự thêm các gói còn hạn của bạn. App không lưu mật khẩu.')),
    userBox, passwordBox, otpBox, problem, h('button', { hidden: '', type: 'submit' }),
    h('button', { class: 'accent link', type: 'button', onclick: () => attempt('portal') }, t('Tạo tài khoản hoặc quên mật khẩu')), h('div', { class: 'buttons' }, cancel(), ok)));
  (user.value ? password : user).focus();
}
function signOut() {
  const problem = h('p', { class: 'bad' });
  const leave = (text, how, kind) => button(text, async () => { problem.textContent = t('Đang đăng xuất…'); try { await call('signOut', how); play('delete'); close(); } catch (error) { play('error'); problem.textContent = explain(error); } }, kind);
  open(h('h2', {}, t('Đăng xuất tài khoản này?')), h('p', { class: 'soft' }, t('Các gói do tài khoản thêm vào sẽ bị xoá khỏi app. Máy chủ và gói đăng ký bạn tự thêm vẫn còn.')), problem,
    leave('Đăng xuất máy này', 'here', 'pink'), leave('Đăng xuất mọi máy', 'all', 'pink'), cancel());
}
async function sync() {
  measuring++; draw();
  const r = await attempt('sync'); measuring--; draw();
  if (r) { play('success'); toast(r[0].added || r[0].gone ? t('Đã đồng bộ: thêm %s gói, bỏ %s gói.', r[0].added, r[0].gone) : t('Đã đồng bộ, không có thay đổi.')); }
}
/** The pixel cat the website draws for an account, from the same code: the same seed gives the same cat. */
const CAT = ['.k.........k.', 'kFk.......kFk', 'kPFk.....kFPk', 'kFFFkkkkkFFFk', 'kFFFFFFFFFFFk', 'kFFFFFFFFFFFk', 'kFEEFFFFFEEFk', 'kFEwFFFFFEwFk', 'kbbFFFnFFFbbk', 'kFFFmFmFmFFFk', '.kFFFmFmFFFk.', '..kkkkkkkkk..'];
const FUR = [['#f5a35b', '#c8702e'], ['#9aa3b5', '#6b7385'], ['#fff6ea', '#e0cdb4'], ['#3a3346', '#211c2a'], ['#f2d7a6', '#c9a66d'], ['#c98a5a', '#8f5a36'], ['#b9c8ff', '#8091d6'], ['#ffb3cf', '#d97aa0'], ['#e8e0d0', '#ff9a4d']];
const EYES = ['#2e8a4a', '#2a7fd4', '#d48a12', '#8a4fd0', '#d0405f'], BEHIND = ['#ffe6a8', '#cdeeff', '#ffd6e6', '#d9f5c9', '#e6dcff', '#ffe0cc'];
function cat(seed) {
  let x = 2166136261; for (const c of seed) x = Math.imul(x ^ c.charCodeAt(0), 16777619) >>> 0;
  const pick = n => { x ^= x << 13; x >>>= 0; x ^= x >>> 17; x ^= x << 5; x >>>= 0; return Math.floor(x / 4294967296 * n); };
  const fur = FUR[pick(9)], eye = EYES[pick(5)], behind = BEHIND[pick(6)], pattern = pick(4), wears = pick(4), black = fur[0] === '#3a3346', g = CAT.map(r => [...r]);
  const put = (c, ...cells) => cells.forEach(([row, column]) => g[row][column] = c);
  if (pattern === 1) put('D', [4, 5], [4, 7], [5, 6], [4, 3], [4, 9]);
  if (pattern === 2) for (let row = 4; row < 9; row++) for (let c = 1; c < 5; c++) if (g[row][c] === 'F') g[row][c] = 'D';
  if (pattern === 3) put('w', [8, 5], [8, 7], [9, 5], [9, 7], [10, 6]);
  if (wears === 1) { put('A', [1, 5], [1, 7], [2, 5], [2, 7]); put('B', [2, 6]); }
  if (wears === 2) put('G', [1, 6], [2, 6], [1, 7]);
  if (wears === 3) put('Q', [1, 4], [1, 6], [1, 8], [2, 4], [2, 5], [2, 6], [2, 7], [2, 8]);
  const colours = { k: '#2a1830', F: fur[0], D: fur[1], P: '#ff9cc2', E: black ? '#ffd44a' : eye, w: '#ffffff', b: '#ff9cc2', n: '#ff6f9a', m: black ? '#ffe6f0' : '#5a2030', A: '#ff6f9a', B: '#e0477f', G: '#5fc26a', Q: '#ffd44a' };
  const canvas = h('canvas', { class: 'avatar', width: 15, height: 14 }), c = canvas.getContext('2d'); c.fillStyle = behind; c.fillRect(0, 0, 15, 14);
  g.forEach((row, y) => row.forEach((cell, at) => { if (cell !== '.') { c.fillStyle = colours[cell]; c.fillRect(at + 1, y + 2, 1, 1); } }));
  return canvas;
}
let face = { image: '', url: '' };
function avatar(a) {
  if (a.image && face.image !== a.image) { face = { image: a.image, url: '' }; call('avatar').then(url => { face.url = url; draw(); }).catch(() => {}); }
  if (a.image && face.url) return h('img', { class: 'avatar', alt: '', src: face.url });
  return a.seed ? cat(a.seed) : null;
}
const WHY = { expired: 'Hết hạn', disabled: 'đang bị tạm khóa, hãy nhắn Admin', gone: 'không còn trên hệ thống', empty: 'đơn hàng không ghi UUID, hãy nhắn Admin' };
function account() {
  const a = S.account;
  if (!a) return h('div', { class: 'row' }, caption('Chưa đăng nhập', t('Đăng nhập để xem đơn hàng và tự thêm gói của bạn vào app. Không bắt buộc.')), button('Đăng nhập', signIn));
  const when = new Date(a.synced), detail = a.ended ? t('Phiên đăng nhập đã hết hạn, hãy đăng nhập lại.') : a.message ? explain(a) : when.getFullYear() > 2000 ? t('Đồng bộ lúc %s', when.toLocaleString(lang)) : '';
  const plans = S.subscriptions.filter(s => s.plan), unusable = a.unusable || [];
  return h('div', {}, h('div', { class: 'who' }, a.ended || !a.seed ? avatar(a) : h('button', { class: 'face', 'aria-label': t('Xem avatar'), title: t('Xem avatar'), onclick: () => { play('open'); showAvatar(); } }, avatar(a)), h('div', {}, h('div', { class: 'line' }, a.name === a.user ? a.user : `${a.name} (${a.user})`), h('small', { class: a.ended || a.message ? 'bad' : 'note' }, detail)), !a.ended && button('✎ Đổi avatar', () => { play('open'); changeAvatar(); }, 'sky')),
    !a.ended && (plans.length ? plans.map(s => h('div', { class: 'plan' }, h('div', { class: 'line' }, s.name), h('small', { class: 'note' }, usage(s)))) : h('p', { class: 'soft' }, t('Chưa có gói nào đang chạy.'))),
    !a.ended && unusable.length > 0 && h('div', { class: 'plan' }, h('small', { class: 'note' }, t('Không dùng được')), unusable.map(p => h('small', { class: 'note', style: 'display:block' }, `${p.name}: ${t(WHY[p.why] || WHY.gone)}`))),
    h('div', { class: 'buttons', style: 'margin-top:8px' }, a.ended ? button('Đăng nhập lại', signIn) : button('Đồng bộ', sync, 'sky', { disabled: measuring > 0 }), button('Đăng xuất', signOut, 'pink')),
    !a.ended && h('h3', {}, t('Đơn hàng')), !a.ended && ordersPanel());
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

const sharing = () => h('div', {},
  h('p', { class: 'good' }, (S.lanAddress || '?') + ':10808'),
  h('small', { class: 'note' }, t('Trên máy kia, vào cài đặt Wi-Fi, mục Proxy chọn Thủ công rồi nhập địa chỉ và cổng này. VPN ở máy này phải đang bật.')),
  h('div', { class: 'buttons', style: 'margin-top:8px' }, button('Chép địa chỉ', () => copy(S.lanAddress), 'sky', { disabled: !S.lanAddress }), button('Chép cổng', () => copy('10808'), 'sky')));

function settings() {
  return h('div', { class: 'settings' },
    section('TÀI KHOẢN NEKO', account()),
    section('TỐC ĐỘ VÀ ỔN ĐỊNH',
      h('div', { class: 'row' }, caption('🐱 Neko Mux Auto', tuned || t('Đo máy chủ đang chọn khi có và không có Mux, rồi tự dùng cách nhanh hơn.')), button('Đo', tune, 'sky', { disabled: measuring > 0 })),
      h('div', { class: 'row', 'data-tour': 'together' }, caption('Gộp tốc độ', shared().length ? t('Đang gộp %s máy chủ.', shared().length) : t('Dùng nhiều máy chủ cùng lúc để tải nhanh hơn.')), button('Chọn', together, 'sky', { disabled: S.servers.length < 2 })),
      setting('autoRecover', 'Tự nối lại', 'Khi VPN báo đã kết nối nhưng không vào được mạng, app tự khôi phục mà không tắt VPN.'),
      setting('keepAlive', 'Giữ kết nối lâu dài', 'Giữ các kết nối đang chờ, ít bị ngắt khi nhắn tin và gọi điện.'),
      setting('boost', 'Tăng tốc tải và DNS', 'Bộ đệm lớn hơn và trả lời ngay tên miền đã biết.')),
    section('KHỞI ĐỘNG',
      toggle('Mở cùng Windows', 'App tự mở ẩn ở khay hệ thống khi bạn đăng nhập.', S.autostart, v => attempt('autostart', v)),
      setting('autoConnect', 'Tự kết nối khi mở app', 'Dùng máy chủ đang chọn.')),
    S.subscriptions.length > 0 && section('GÓI ĐĂNG KÝ', ...S.subscriptions.map(s => h('div', {},
      h('div', { class: 'line' }, s.name), h('small', { class: 'note' }, [usage(s), s.plan && t('Từ tài khoản Neko')].filter(Boolean).join(' · ')),
      h('div', { class: 'buttons', style: 'margin-top:8px' }, button('Cập nhật', () => attempt('refresh', s.id, 'Đã cập nhật.'), 'sky'),
        !s.plan && button('Xoá', () => open(h('h2', {}, t('Xoá gói này và các máy chủ của nó?')), h('p', { class: 'line' }, s.name), h('div', { class: 'buttons' }, cancel(),
          button('Xoá', async () => { close(); if (await attempt('deleteSubscription', s.id)) play('delete'); }, 'pink'))), 'pink'))))),
    section('SPOOF SNI VÀ MẠNG',
      setting('autoSpoof', 'Tự động Spoof SNI', 'Server TLS kết nối tới tên miền khác với SNI sẽ dùng tên miền đó làm SNI mồi. Máy chủ có sẵn Spoof trong link luôn được dùng.'),
      setting('fragment', 'Phân mảnh (Fragment)', 'Cắt nhỏ gói mở đầu TLS. Nên thử khi nhà mạng chặn theo tên miền.'),
      line('DNS từ xa', 'Mọi truy vấn DNS đi qua máy chủ.', S.settings.remoteDNS, '1.1.1.1', v => save({ remoteDNS: v })),
      line('Ứng dụng không đi qua VPN', 'Tên tệp, cách nhau bằng dấu phẩy.', (S.settings.directApps || []).join(', '), 'zalo.exe, steam.exe', v => save({ directApps: v.split(',').map(n => n.trim()) })),
      toggle('Chia sẻ mạng LAN', 'Mở proxy HTTP và SOCKS cho các máy cùng mạng. Không có mật khẩu, chỉ bật ở mạng bạn tin tưởng.', S.settings.lan, v => save({ lan: v })),
      S.settings.lan && sharing()),
    section('GIAO DIỆN',
      setting('sounds', 'Hiệu ứng âm thanh', 'Âm thanh 8-bit khi bấm và khi kết nối.'),
      h('div', {}, caption('Hình nền ứng dụng', t('Chọn ảnh trong máy hoặc dán link ảnh https.')),
        h('div', { class: 'buttons', style: 'margin-top:8px' }, button('Chọn ảnh', pickPicture, 'sky'), button('Dán link', linkPicture, 'sky'),
          hasPicture() && button('Bỏ hình nền', () => setPicture(''), 'pink'))),
      hasPicture() && h('label', {}, t('Độ phủ nền'), h('input', { type: 'range', min: 0, max: 90, value: S.settings.veil,
        oninput: e => document.documentElement.style.setProperty('--veil', e.target.value / 100), onchange: e => save({ veil: Number(e.target.value) }) }))),
    section('GIỚI THIỆU', h('p', {}, 'Neko V2ray made by Tnvan & Opus.'), h('p', { class: 'soft' }, `Neko v2ray ${S.version} · Xray-core ${S.core}`),
      h('button', { class: 'accent', 'data-tour': 'site', style: 'text-decoration:underline', onclick: () => attempt('website') }, 'nekovpn.org')),
    section('GHI CÔNG', h('div', { class: 'credits' }, [['Husky', 'Spoof SNI (Magic V2ray)'], ['Tnvan', 'Neko v2ray'], ['Opus', 'Neko v2ray'], ['carlelieser', 'Hotspot (Shizzi)'], ['2dust', 'Xray Core (V2rayNG)'], ['40hara', 'Artist']].map(([name, part]) => h('span', {}, '★ ' + name, h('small', {}, ' ' + t(part)))))));
}
const usage = s => s.total < 0 && s.expires < 0 ? t('Hem biết nữa') : [s.used || s.total > 0 ? size(s.used) + (s.total > 0 ? ' / ' + size(s.total) : '') : '', s.expires > 0 ? t('Hết hạn %s', new Date(s.expires * 1000).toLocaleDateString(lang)) : s.expires ? '' : t('Chưa kích hoạt')].filter(Boolean).join(' · ');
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

setInterval(() => { if (S && live() && !document.hidden) drawTraffic(); }, 1000);
// A tick for every stretch that is scrolled.
let tickAt = 0;
addEventListener('scroll', e => {
  const box = e.target; if (!(box instanceof Element)) return;
  if (box.tickTop == null) box.tickTop = 0;
  if (Math.abs(box.scrollTop - box.tickTop) < 220 || e.timeStamp - tickAt < 90) return;
  box.tickTop = box.scrollTop; tickAt = e.timeStamp; play('scroll');
}, { capture: true, passive: true });

addEventListener('load', async () => { S = await call('state'); draw(); showPicture(await call('picture')); offerUpdate(); });
addEventListener('focus', () => { if (S) { guideIfDue(); call('syncIfOld').catch(() => {}); } });
addEventListener('pointerdown', () => S && setTimeout(guideIfDue));
