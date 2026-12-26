// ---- the log: errors first, each kind once, with what it means and what to do. The first match counts.
const CAUSES = [
  ['App bị dừng đột ngột', 'Mở lại app. Nếu còn bị, xuất file .txt rồi gửi cho Neko.', /^panic:|fatal error:/i],
  ['Cổng đang bị app khác dùng', 'Tắt các app VPN hoặc proxy khác rồi kết nối lại.', /address already in use|only one usage of each socket/i],
  ['Không tạo được bộ điều hợp mạng', 'Tắt các app VPN khác rồi khởi động lại máy tính.', /wintun|adapter|WinDivert|autoSystemRouting/i],
  ['Cấu hình máy chủ không đúng', 'Cập nhật gói đăng ký hoặc chọn máy chủ khác.', /failed to (load|parse|build) config|invalid config/i],
  ['Máy chủ không nhận tài khoản của bạn', 'Gói có thể đã hết hạn hoặc đổi UUID. Cập nhật gói đăng ký hoặc gia hạn nhé.', /invalid (request )?user|user do(es)? not exist|not found in users|authentication failed|proxy auth/i],
  ['Máy tính đang mất mạng', 'Kiểm tra Wi-Fi hoặc dây mạng. Có mạng lại thì app tự nối.', /network is unreachable|unreachable (network|host)|no route to host|connection abort/i],
  ['Không tìm thấy địa chỉ máy chủ', 'Kiểm tra mạng rồi cập nhật gói đăng ký. Có thể đổi DNS trong Cài đặt.', /no such host|failed to resolve|lookup .*(fail|no |server misbehaving)/i],
  ['Máy chủ từ chối kết nối', 'Máy chủ đang tắt hoặc đã đổi cổng. Chọn máy chủ khác hoặc cập nhật gói đăng ký.', /connection refused|actively refused/i],
  ['Quá lâu không có phản hồi', 'Mạng yếu hoặc đang chặn máy chủ này. Thử máy chủ khác hoặc đổi mạng.', /timeout|timed out|deadline exceeded|did not properly respond/i],
  ['Lỗi chứng chỉ bảo mật', 'Đặt ngày giờ máy tính thành tự động rồi cập nhật gói đăng ký.', /x509|certificate|tls: |handshake fail|REALITY/i],
  ['Máy chủ trả lời không đúng', 'Đường dẫn hoặc tên miền đã đổi. Cập nhật gói đăng ký nhé.', /bad handshake|unexpected (http )?(response )?status|unexpected response|failed to dial websocket|server gave HTTP response/i],
  ['Lỗi khác', 'Kết nối lại hoặc đổi máy chủ. Nếu vẫn bị, xuất file .txt rồi gửi cho Neko.', /^/],
];
const CHANGING = /\[?[0-9a-f]{0,4}(?::[0-9a-f]{0,4}){3,}\]?|\b[\w-]+(?:\.[\w-]+)+\b|0x[0-9a-f]+|\d+/gi;
const stamp = 20;

/** Lines that say the same, newest first. Usual lines have no cause. */
function groupLog({ errors, usual }) {
  const groups = new Map();
  const put = (key, cause, text) => { const g = groups.get(key); g ? g.lines.push(text) : groups.set(key, { key, cause, lines: [text] }); };
  const shape = text => text.slice(stamp).replace(CHANGING, '#').slice(0, 200);
  for (const text of [...errors].reverse()) {
    const cause = CAUSES.find(c => c[2].test(text.slice(stamp)));
    put(cause === CAUSES.at(-1) ? 'e:' + shape(text) : 'e:' + cause[0], cause, text);
  }
  for (const text of [...usual].reverse()) put('n:' + shape(text), null, text);
  return [...groups.values()];
}
function logText() {
  const bad = groupLog(logs).filter(g => g.cause), all = [...logs.errors, ...logs.usual].sort((a, b) => a.slice(0, stamp) < b.slice(0, stamp) ? -1 : a.slice(0, stamp) > b.slice(0, stamp) ? 1 : 0);
  return [`Neko v2ray ${S.version} · Xray-core ${S.core} · Windows`, '', `=== ${t('%s loại lỗi', bad.length)} ===`,
    ...bad.flatMap(g => ['', `[×${g.lines.length}] ${t(g.cause[0])} (${g.lines[0].slice(0, 19)})`, '  → ' + t(g.cause[1]), '  ' + g.lines[0].slice(stamp)]),
    '', `=== ${t('Toàn bộ nhật ký, %s dòng', all.length)} ===`, ...all, ''].join('\n');
}
const opened = new Set();
function fold(key, head, lines) {
  const isOpen = opened.has(key), shown = lines.slice(0, 30);
  return h('div', { class: 'fold' }, h('button', { class: 'foldhead', 'aria-expanded': String(isOpen), onclick: () => { play(isOpen ? 'close' : 'open'); isOpen ? opened.delete(key) : opened.add(key); draw(); } }, head, h('span', { class: 'mark' }, '▾')),
    isOpen && h('pre', {}, shown.join('\n') + (lines.length > shown.length ? '\n' + t('và %s dòng cũ hơn', lines.length - shown.length) : '')));
}
function log() {
  const groups = groupLog(logs), bad = groups.filter(g => g.cause), usual = groups.filter(g => !g.cause);
  return h('div', { class: 'logs' },
    h('div', { class: 'loghead' }, h('h2', { class: bad.length ? 'bad' : 'good' }, bad.length ? t('%s loại lỗi', bad.length) : t('Không có lỗi nào, Neko tự hào ghê~')),
      h('div', { class: 'buttons' }, button('Tải lại', readLog, 'sky'), button('Xuất file .txt', exportLog), button('Xoá nhật ký', async () => { await attempt('clearLogs'); play('delete'); readLog(); }, 'pink'))),
    bad.map(g => h('div', { class: 'box cause' }, h('div', { class: 'causehead' }, h('span', { class: 'name' }, t(g.cause[0])), h('span', { class: 'count' }, '×' + g.lines.length), h('small', {}, g.lines[0].slice(0, 19))),
      h('p', { class: 'good' }, t('Cách sửa: %s', t(g.cause[1]))), fold(g.key, h('span', { class: 'line soft' }, g.lines[0].slice(stamp)), g.lines))),
    h('div', { class: 'box' }, fold('usual', h('span', {}, t('Nhật ký bình thường, %s dòng', logs.usual.length)), usual.map(g => g.lines[0] + (g.lines.length > 1 ? `  (×${g.lines.length})` : '')))));
}
async function readLog() { const r = await attempt('logs'); if (r) { logs = r[0]; draw(); } }
function exportLog() {
  open(h('h2', {}, t('Xuất file .txt')), h('p', { class: 'soft' }, t('File có thể ghi tên máy chủ và trang bạn đã mở, chỉ nên gửi cho người bạn tin tưởng.')),
    button('Lưu về máy', async () => { const r = await attempt('saveLog', logText()); if (r) { play('success'); close(); toast(t('Đã lưu: %s', r[0])); } }),
    button('Chia sẻ sang ứng dụng khác', async () => {
      const file = new File([logText()], 'NekoV2ray_log.txt', { type: 'text/plain' });
      // Where Windows offers no share window the text is copied, ready to paste.
      if (!navigator.canShare?.({ files: [file] })) { copy(logText()); return close(); }
      try { await navigator.share({ files: [file] }); close(); } catch (e) { if (e.name !== 'AbortError') { copy(logText()); close(); } }
    }, 'sky'), cancel());
}
