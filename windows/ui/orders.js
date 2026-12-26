// ---- the orders of the account, as in "Đơn hàng" on you.nekovpn.org
let orders = null, orderFilter = 'Tất cả';
const KINDS = { 'Tất cả': null, 'Hoàn tất': ['completed'], 'Đang xử lý': ['processing'], 'Chờ xử lý': ['pending'], 'Đã huỷ': ['cancelled', 'cancelled_no_refund'] };
const money = n => Number(n || 0).toLocaleString('vi-VN') + '₫';
// The website writes local times as "2026-12-01 10:20:30".
const orderTime = text => { const [, y, m, d, time] = /^(\d+)-(\d+)-(\d+)[T ](\d+:\d+)/.exec(text || '') || []; return y ? `${time} ${d}/${m}/${y}` : text || ''; };
const remaining = s => s < 3600 ? t('%s phút', Math.max(1, Math.floor(s / 60))) : s < 86400 ? t('%s giờ %s phút', Math.floor(s / 3600), Math.floor(s % 3600 / 60)) : t('%s ngày %s giờ', Math.floor(s / 86400), Math.floor(s % 86400 / 3600));
const pill = (text, kind) => h('span', { class: 'pill ' + kind }, text);
function statusPill(status) {
  const name = Object.keys(KINDS).find(k => KINDS[k]?.includes(status));
  return pill(name ? t(name) : status, status === 'completed' ? 'mint' : name === 'Đã huỷ' ? 'pink' : 'gold');
}
async function loadOrders(more) {
  const user = S.account?.user;
  if (orders?.loading) return;
  orders = more ? { ...orders, loading: true, problem: '' } : { user, list: null, loading: true };
  draw();
  try {
    const r = await call('orders', String(more ? orders.list.length : 0));
    orders = { user, list: [...more ? orders.list : [], ...r.orders || []], more: r.more };
  } catch (error) { orders = { ...orders, loading: false, problem: explain(error) }; }
  draw();
}
function ordersPanel() {
  if (orders?.user !== S.account.user) queueMicrotask(() => loadOrders());
  const o = orders || {}, wanted = KINDS[orderFilter], shown = (o.list || []).filter(x => !wanted || wanted.includes(x.status));
  return h('div', { class: 'orders' }, h('p', { class: 'note' }, t('Bấm vào đơn để xem UUID và các link đăng ký.')),
    h('div', { class: 'chips' }, Object.keys(KINDS).map(k => h('button', { class: 'chip ' + (k === orderFilter ? '' : 'plain'), onclick: () => { play('select'); orderFilter = k; draw(); } }, t(k)))),
    !o.list && !o.problem && h('p', { class: 'soft waiting' }, t('Đang tải…')), o.list && !shown.length && h('p', { class: 'soft' }, t('Không có đơn nào ở mục này.')),
    shown.map(orderRow), o.problem && h('p', { class: 'bad' }, o.problem),
    (o.more || o.problem) && button(o.list ? 'Xem thêm đơn cũ' : 'Tải lại', () => loadOrders(!!o.list), 'plain', { disabled: !!o.loading }));
}
function orderRow(o) {
  const alerts = (o.alerts || []).filter((a, i, all) => all.findIndex(b => b.kind === a.kind) === i);
  return h('button', { class: 'order', onclick: () => { play('open'); showOrder(o); } },
    h('span', { class: 'ordermain' }, h('span', { class: 'line' }, o.plan || o.product), h('small', { class: 'note line' }, [o.plan && o.product, orderTime(o.created)].filter(Boolean).join(' · ')),
      h('span', { class: 'pills' }, statusPill(o.status), o.renewed > 0 && pill(t('Đã gia hạn %s lần', o.renewed), 'sky'),
        alerts.map(a => pill(a.kind === 'data' ? a.level >= 2 ? t('Đã hết dung lượng') : t('Đã dùng %s% dung lượng', a.pct) : a.level >= 2 ? t('Đã hết hạn') : remaining(a.left), a.level > 0 ? 'pink' : 'gold')))),
    h('b', { class: 'accent' }, money(o.amount)));
}
const fact = (name, value) => h('div', { class: 'fact' }, h('span', { class: 'soft' }, t(name)), h('span', {}, value));
const copyLine = (name, value) => h('div', {}, h('small', { class: 'note' }, t(name)), h('button', { class: 'copyline', title: t('Sao chép'), onclick: () => { play('tap'); copy(value); } }, h('span', {}, value), h('span', { class: 'accent' }, t('Sao chép'))));
async function showOrder(o) {
  const body = h('div', { class: 'form inner' }, h('p', { class: 'soft waiting' }, t('Đang tải…')));
  open(h('h2', {}, o.plan || o.product), h('div', {}, fact('Mã đơn', o.trans_id || '#' + o.id), fact('Trạng thái', statusPill(o.status)), fact('Số lượng', o.quantity), fact('Thanh toán', money(o.amount)),
    fact('Ngày đặt', orderTime(o.created)), o.completed && fact('Hoàn tất', orderTime(o.completed))), body, h('div', { class: 'buttons' }, cancel()));
  try {
    const full = (await call('order', String(o.id))).order, ends = full.lifetime ? t('Vĩnh viễn') : orderTime(full.ends);
    body.replaceChildren(...[ends && fact('Hạn theo gói', ends),
      !full.keys?.length && !full.texts?.length && h('p', {}, t(full.status === 'completed' ? 'Đơn này chưa có chìa khóa hiển thị. Bạn nhắn Neko hỗ trợ giúp nhé!' : 'Đơn đang được xử lý, chìa khóa sẽ hiện ở đây khi Neko chuẩn bị xong.')),
      ...(full.keys || []).map(keyCard), full.keys?.some(usable) && h('p', { class: 'soft' }, t('Bấm đồng bộ, app tự thêm mỗi loại cấu hình một gói: TIKTOK, VNPT và VIETTEL.')), full.keys?.some(usable) && button('Đồng bộ ngay', () => { close(); sync(); }, 'sky'), ...(full.texts || []).map(text => copyLine('Thông tin tài khoản', text)), renewals(full.renewals || [])].filter(Boolean));
  } catch (error) { play('error'); body.replaceChildren(h('p', { class: 'bad' }, explain(error))); }
}
const usable = key => key.url && !['expired', 'gone', 'disabled'].includes(key.status);
function keyCard(key) {
  const now = Date.now() / 1000, groups = (key.groups || []).filter(g => g.url);
  const [state, kind] = { pending: [t('Chưa kích hoạt · gói %s ngày, tính từ lần kết nối đầu tiên', key.days), 'accent'], expired: [t('Đã hết hạn'), 'bad'], depleted: [t('Đã hết dung lượng'), 'bad'], busy: [t('Chưa xem được hạn dùng lúc này.'), 'accent'],
    gone: [t('không còn trên hệ thống'), 'bad'], disabled: [t('đang bị tạm khóa, hãy nhắn Admin'), 'bad'] }[key.status]
    || [t('Còn %s · hết hạn lúc %s', remaining(key.expires - now), new Date(key.expires * 1000).toLocaleString(lang)), key.expires - now < 86400 ? 'bad' : 'good'];
  return h('div', { class: 'form inner' }, copyLine('UUID', key.uuid), h('p', { class: kind }, state),
    !['busy', 'gone'].includes(key.status) && h('p', { class: 'soft' }, `${t('Dung lượng')}: ${size(key.used)} / ${key.quota ? size(key.quota) : t('Không giới hạn')}`),
    key.region && h('p', { class: 'soft' }, t('Máy chủ: %s', key.region)), ...groups.length ? groups.map(g => copyLine(`${g.key.toUpperCase()} · ${t('%s cấu hình', g.count)}`, g.url)) : [key.url && copyLine('Link đăng ký', key.url)]);
}
function renewals(list) {
  if (!list.length) return null;
  const row = r => h('div', { class: 'renewal' }, h('div', {}, `${r.kind === 'reset' ? t('Đặt lại GB') : t('+%s ngày', r.days)} · ${money(r.amount)} · ${t(r.refunded ? 'Đã hoàn tiền' : r.status === 'completed' ? 'Thành công' : 'Đang xử lý')}`),
    h('small', {}, `${orderTime(r.at)} · ${r.trans_id} · UUID ${r.uuid8}…`), r.expires && h('small', {}, t('Hạn mới: %s', orderTime(r.expires))));
  const older = h('div', { class: 'form inner', hidden: '' }, list.slice(1).map(row));
  return h('div', { class: 'form inner' }, h('p', {}, t('Lịch sử gia hạn (%s)', list.length)), row(list[0]), older,
    h('small', {}, t('Tổng đã trả: %s', money(list.filter(r => !r.refunded && r.status === 'completed').reduce((sum, r) => sum + Number(r.amount), 0)))),
    list.length > 1 && button(t('Xem thêm %s lần trước', list.length - 1), e => { older.hidden = false; e.currentTarget.remove(); }, 'plain'));
}
// ---- the avatar: a large view, and the window "Đổi avatar" of the website
/** Swings in with a flash, a ring and sparks. */
function pop(box) {
  box.classList.remove('popped'); void box.offsetWidth; box.classList.add('popped');
  if (matchMedia('(prefers-reduced-motion: reduce)').matches) return;
  for (let i = 0; i < 16; i++) {
    const angle = 2 * Math.PI * i / 16, far = 70 + i * 7 % 5 * 14, spark = h('i', { class: 'spark', style: `--x:${Math.cos(angle) * far}px;--y:${Math.sin(angle) * far}px;background:var(--${['gold', 'pink', 'mint', 'sky'][i % 4]})` });
    spark.onanimationend = () => spark.remove(); box.append(spark);
  }
}
function showAvatar() {
  const a = S.account, box = h('div', { class: 'preview large' }, avatar(a)), link = a.image && a.link;
  open(h('h2', {}, t('Avatar của bạn')), box,
    button('Lưu ảnh về máy', async () => {
      // The cat has 15 × 14 pixels, so it is drawn larger. A picture is saved as it came.
      let url = face.url;
      if (!a.image || !url) { const big = h('canvas', { width: 600, height: 560 }), c = big.getContext('2d'); c.imageSmoothingEnabled = false; c.drawImage(cat(a.seed), 0, 0, 600, 560); url = big.toDataURL(); }
      const r = await attempt('saveAvatar', url); if (r) { play('success'); toast(t('Đã lưu: %s', r[0])); }
    }, 'mint'),
    button('Sao chép link ảnh', () => copy(link), 'sky', { disabled: !link }), !link && h('small', { class: 'note' }, t('Mèo pixel do Neko tự vẽ nên không có link nha.')),
    h('div', { class: 'buttons' }, cancel()));
  pop(box);
}
function changeAvatar() {
  const a = S.account, box = h('div', { class: 'preview' }, avatar(a)), problem = h('p', { class: 'bad', role: 'alert' });
  let pick = null, busy = false;
  const show = (kind, val, picture, sound) => { pick = { kind, val }; save.disabled = false; problem.textContent = ''; box.replaceChildren(picture); play(sound); pop(box); };
  const fail = text => { problem.textContent = text; play('error'); row.classList.remove('shake'); void row.offsetWidth; row.classList.add('shake'); };
  const random = button('Random avatar mới', () => { const seed = Array.from(crypto.getRandomValues(new Uint8Array(10)), n => (n % 36).toString(36)).join(''); show('rand', seed, cat(seed), 'select'); }, 'gold');
  const first = button('Về avatar mặc định', () => show('reset', '', cat(a.cat || a.seed), 'select'), 'mint');
  const field = h('input', { type: 'url', maxlength: 300, placeholder: 'https://... (link ảnh .png .jpg .gif)', spellcheck: 'false', autocomplete: 'off', 'aria-label': t('Link ảnh'), value: a.image && a.link || '',
    oninput: () => { clear.hidden = !field.value; }, onkeydown: e => { if (e.key === 'Enter') { e.preventDefault(); look.click(); } } });
  const clear = h('button', { class: 'accent', 'aria-label': t('Xoá link'), onclick: () => { field.value = problem.textContent = ''; clear.hidden = true; play('close'); field.focus(); } }, '✕'); clear.hidden = !field.value;
  const look = button('Xem thử', async () => {
    const link = field.value.trim(); if (busy) return;
    if (!/^https:\/\/[^\s"'<>\\`]{4,}$/.test(link)) return fail(t('Link ảnh phải bắt đầu bằng https:// nha.'));
    busy = look.disabled = true; problem.textContent = t('Đang tải…');
    const image = h('img', { class: 'avatar', alt: '' });
    try { image.src = await call('fetchPicture', link); await image.decode(); show('url', link, image, 'success'); }
    catch { fail(t('Neko không tải được ảnh này. Link phải là ảnh trực tiếp (.jpg .png .gif .webp), không phải trang web chứa ảnh.')); }
    busy = look.disabled = false;
  }, 'sky');
  const row = h('div', { class: 'linkrow' }, field, clear, look);
  const save = button('Lưu avatar', async () => {
    save.disabled = true; problem.textContent = t('Đang tải…');
    try { await call('setAvatar', pick); play('success'); close(); toast(t('Đã đổi avatar, trên web cũng đổi theo.')); const now = document.querySelector('.who .face'); if (now) pop(now); }
    catch (error) { fail(explain(error)); save.disabled = false; }
  }, 'pink', { disabled: true });
  open(h('h2', {}, t('Đổi avatar')), box, h('div', { class: 'buttons' }, random, first), h('p', {}, t('Hoặc dùng link ảnh trực tiếp')), row, problem,
    h('details', { ontoggle: e => play(e.target.open ? 'open' : 'close') }, h('summary', { class: 'accent' }, t('Lấy link ảnh thế nào?')),
      h('ol', {}, ['Mở Google, tìm ảnh muốn đặt làm avatar.', 'Bấm vào ảnh rồi chọn "Mở hình ảnh trong thẻ mới".', 'Copy link của thẻ mới đó rồi dán vào ô trên là xong nhé.'].map(step => h('li', {}, t(step)))), h('p', { class: 'soft' }, t('Ảnh từ Pinterest thì không lấy được nha.'))),
    h('small', { class: 'note' }, t('Avatar hiện ở góc tài khoản của bạn. Khi bạn lọt Top băng thông hoặc Top nạp tiền, mọi người xem BXH đều thấy avatar này.')),
    h('small', { class: 'bad' }, t('⚠ Hệ thống AI Neko tự động quét ảnh và sẽ khoá tài khoản vĩnh viễn nếu bạn sử dụng ảnh 18+ hoặc ảnh có nội dung đồi trụy.')),
    h('div', { class: 'buttons' }, cancel(), save));
}

// ---- a newer version on GitHub
let offered = '';
function offerUpdate() {
  const u = S.update;
  if (!u || offered === u.version || guide() || document.getElementById('dialog').open) return;
  offered = u.version;
  const bar = h('i'), share = h('p', { class: 'soft', id: 'download' }), problem = h('p', { class: 'bad' });
  const now = button('Cập nhật ngay', async () => {
    now.disabled = later.disabled = true; problem.textContent = ''; share.textContent = t('Đang tải %s%', 0);
    window.neko.download = n => { share.textContent = t('Đang tải %s%', n); bar.style.width = n + '%'; };
    try { await call('update'); close(); } catch (error) { play('error'); share.textContent = ''; bar.style.width = 0; problem.replaceChildren(explain(error), ' ', h('button', { class: 'accent link', onclick: () => attempt('releases') }, t('Mở trang tải'))); }
    now.disabled = later.disabled = false;
  });
  const later = button('Để sau', () => { close(); attempt('later'); }, 'plain');
  play('success');
  open(h('h2', {}, t('Đã có Neko v2ray %s', u.version)), h('p', {}, t('Bạn đang dùng bản %s. Cập nhật phiên bản mới nhất để sử dụng nhé, máy chủ và cài đặt vẫn giữ nguyên.', S.version)),
    u.notes && h('div', { class: 'notes' }, u.notes), share, h('div', { class: 'loading' }, bar), problem, h('div', { class: 'buttons' }, later, now));
}
