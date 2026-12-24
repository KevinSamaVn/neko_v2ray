// ---- the guide, as on you.nekovpn.org: everything goes dark but the place it talks about, and Neko says
// in a bubble what it is for, letter by letter with a pip each. {name} in a text is a pixel icon of ART.
const PARTS = {
  welcome: ['wave', 'open', null, 'Chào mừng tân thủ!', '{paw} Neko sẽ dẫn bạn đi một vòng app Neko v2ray nè! Bấm chuột vào bất kỳ đâu để xem bước tiếp theo nhé :3 {heart}'],
  add: ['point', 'grin', '[data-tour=add]', 'Thêm gói VPN', '{key} Sao chép Link máy chủ hoặc Link đăng ký, bấm nút này rồi dán vào là xong nha~ {star}'],
  groups: ['stand', 'happy', '.chips', 'Các gói của bạn', '{box} Mỗi gói đăng ký có một nút riêng. Bấm vào để chỉ xem máy chủ của gói đó.'],
  usage: ['cheer', 'star', '.usage', 'Dung lượng và hạn dùng', '{gauge} Xem đã dùng bao nhiêu dung lượng và còn bao nhiêu ngày. Nhớ gia hạn sớm để không bị rớt mạng nha~'],
  server: ['point', 'grin', '.server', 'Chọn máy chủ', '{pin} Bấm vào máy chủ bạn muốn dùng. Số ms là thời gian phản hồi, càng nhỏ thì càng nhanh {bolt}'],
  more: ['think', 'wink', '.server .more', 'Chép link, sửa, xoá', '{scroll} Bấm dấu ⋮ để sao chép link, sửa cấu hình hoặc xoá máy chủ. Cẩn thận nút xoá nha!'],
  measure: ['present', 'cute', '[data-tour=measure]', 'Đo tất cả', '{gauge} Đo độ trễ của mọi máy chủ đang hiện trong danh sách, để biết máy nào nhanh nhất.'],
  address: ['present', 'star', '[data-tour=address]', 'Thay Đổi Address', '{bolt} Đổi address cho nhiều cấu hình cùng lúc: chọn cấu hình, nhập address mới rồi bấm xác nhận là xong!'],
  connect: ['cheer', 'star', '.big', 'Kết nối thôi!', '{rocket} Bấm vào đây để bật VPN cho cả máy tính. Bấm lần nữa để ngắt. Đóng cửa sổ thì VPN vẫn chạy ở khay hệ thống nha.'],
  speed: ['hug', 'uwu', '#rates', 'Tốc độ mạng', '{bolt} Kết nối thành công rồi! Tốc độ tải xuống và tải lên hiện ở đây, cập nhật mỗi giây.'],
  settings: ['wave', 'open', '#tabs button:nth-child(2)', 'Cài đặt', '{home} Các tính năng khác nằm hết trong này. Để Neko mở ra cho bạn xem nha!'],
  together: ['cheer', 'star', '[data-tour=together]', 'Gộp tốc độ', '{users} Dùng nhiều máy chủ cùng lúc để tải nhiều luồng nhanh hơn. Vào ngân hàng thì nhớ tắt nha!', 'settings'],
  subs: ['stand', 'cute', '[data-tour=subs]', 'Gói đăng ký', '{box} Cập nhật máy chủ mới hoặc xoá gói cũ ở đây.', 'settings'],
  look: ['shy', 'shy', '[data-tour=look]', 'Giao diện và âm thanh', '{snd} Thấy Neko ồn quá hả? Tắt âm thanh ở đây nè. Hình nền cũng đổi ở đây luôn~', 'settings'],
  site: ['hug', 'love', '[data-tour=site]', 'Trang web Neko', '{globe} Chưa có gói? Vào đây mua gói, sao chép Link máy chủ rồi quay lại dán vào app nha {heart}', 'settings'],
  help: ['cheer', 'uwu', '[data-tour=help]', 'Xem lại hướng dẫn', '{star} Quên thì bấm nút ? này, Neko dẫn bạn đi lại từ đầu nha. Chúc bạn lướt mạng vui vẻ! {heart}'],
};
const calm = () => matchMedia('(prefers-reduced-motion:reduce)').matches;
const guide = () => document.getElementById('guide');

// The letters come faster than an audio element can start again, so they have a player of their own.
const pips = { context: null, sound: null };
function pip() {
  if (!S.settings.sounds) return;
  if (!pips.context) {
    pips.context = new AudioContext();
    const raw = Uint8Array.from(atob(SOUNDS.talk.split(',')[1]), c => c.charCodeAt(0));
    pips.context.decodeAudioData(raw.buffer).then(sound => { pips.sound = sound; });
  }
  // Nothing may sound in the page before the first click. The program plays these itself.
  if (pips.context.state !== 'running') { pips.context.resume(); call('pip').catch(() => {}); return; }
  if (!pips.sound) return;
  const source = pips.context.createBufferSource();
  source.buffer = pips.sound; source.playbackRate.value = .94 + Math.random() * .14;
  source.connect(pips.context.destination); source.start();
}

function sprite(rows, colours, width = Math.max(0, ...rows.map(r => r.length)), height = rows.length, paint) {
  const canvas = document.createElement('canvas'); canvas.width = width || 1; canvas.height = height || 1;
  const c = canvas.getContext('2d');
  const put = (left, top, lines) => lines.forEach((line, y) => [...line].forEach((letter, x) => {
    if (letter !== '.') { c.fillStyle = colours[letter]; c.fillRect(left + x, top + y, 1, 1); }
  }));
  if (paint) paint(put, c); else put(0, 0, rows);
  return canvas;
}
function pixelIcon(name) {
  const canvas = sprite(ART.icons[name], ART.iconPal);
  canvas.style.width = canvas.width * 2 + 'px'; canvas.style.height = canvas.height * 2 + 'px';
  return canvas;
}

/** Neko acting on a canvas of 60 x 70 cells: breathes, blinks, twitches an ear, hops, talks. */
function actor(canvas, cell) {
  const N = ART.neko, made = {}, dpr = devicePixelRatio || 1, k = Math.max(1, Math.round(cell * dpr));
  canvas.width = 60 * k; canvas.height = 70 * k; canvas.style.width = 60 * k / dpr + 'px'; canvas.style.height = 70 * k / dpr + 'px';
  const c = canvas.getContext('2d');
  const part = (key, data) => made[key] ||= { x: data[0], y: data[1], image: sprite(data[2], N.pal) };
  const face = (name, mouth) => made[name + ' ' + mouth] ||= { x: 0, y: 0, image: sprite([], N.pal, 34, 31, (put, c) => {
    const f = N.faces[name] || N.faces.base;
    put(N.eyeL, N.eyeY, N.eyes[f[0]]); put(N.eyeR, N.eyeY, N.eyes[f[1]]);
    if (f[3]) { c.fillStyle = N.pal.b; for (const x of [5, 6, 27, 28]) c.fillRect(x, 23, 1, 1); }
    put(...N.mouths[mouth || f[2]]);
  }) };
  let pose = 'stand', look = 'base', time = 0, lift = 0, speed = 0, squash = 0, blinkAt = 2, twitchAt = 4, sparks = [], hearts = [], last = 0;
  const me = {
    talking: false, mirrored: false,
    set(p, f) { pose = p; look = f; me.mirrored = false; },
    jump(strength) { if (lift >= -1) speed = -strength; },
    hearts(n) { for (let i = 0; i < n; i++) hearts.push({ x: 18 + Math.random() * 24, y: 20 + Math.random() * 6 + i * 2, age: -i * .12, phase: Math.random() * 6, colour: ['#ff6fa1', '#ff9cc2', '#ffd34d'][i % 3] }); },
  };
  function step(dt) {
    time += dt;
    if (time > blinkAt + .13) blinkAt = time + 2.2 + Math.random() * 3;
    if (time > twitchAt + .16) twitchAt = time + 3 + Math.random() * 5;
    if (lift < 0 || speed < 0) {
      speed += 150 * dt; lift += speed * dt;
      if (lift >= 0) { lift = 0; if (speed > 15) squash = 1; speed = 0; }
    }
    squash = Math.max(0, squash - dt * 6);
    if (Math.random() < dt * 2.2 && sparks.length < 4) sparks.push({ x: 2 + Math.random() * 54, y: 2 + Math.random() * 30, age: 0 });
    sparks = sparks.filter(s => (s.age += dt) < .6);
    hearts = hearts.filter(b => { b.age += dt; b.y -= dt * 16; b.x += Math.cos(b.age * 6 + b.phase) * dt * 6; return b.age < 1.6; });
  }
  function paint() {
    const block = (x, y, w, h, colour) => { c.fillStyle = colour; c.fillRect(Math.round(x * k), Math.round(y * k), Math.round(w * k), Math.round(h * k)); };
    const put = (p, x, y) => c.drawImage(p.image, Math.round((x + p.x) * k), Math.round((y + p.y) * k), p.image.width * k, p.image.height * k);
    c.setTransform(1, 0, 0, 1, 0, 0); c.globalAlpha = 1; c.clearRect(0, 0, canvas.width, canvas.height); c.imageSmoothingEnabled = false;
    const high = Math.min(1, -lift / 10), shadow = 22 - 8 * high;
    c.globalAlpha = .22 - .1 * high; block(30 - shadow / 2, 62, shadow, 2, '#140a28'); block(33 - shadow / 2, 64, shadow - 6, 1, '#140a28'); c.globalAlpha = 1;
    if (me.mirrored) { c.translate(canvas.width, 0); c.scale(-1, 1); }
    c.translate(0, Math.round((4 + lift + squash * 2.1) * k));
    if (squash) { c.translate(30 * k, 58 * k); c.scale(1 + squash * .07, 1 - squash * .07); c.translate(-30 * k, -58 * k); }
    const x = 2 + N.head[0], y = N.head[1] + Math.round(Math.sin(time * 3.2) * 1.2) / 2;
    const [body, arm] = N.poses[pose] || N.poses.stand;
    put(part('hair', N.hairback), 2 + Math.sin(time * 1.7) * .4, 0);
    put(part('body ' + pose, body), 2, 0);
    const up = time > twitchAt ? 'flick' : 'up'; put(part(up, N.heads[up]), x, y);
    put(face(look === 'base' && time > blinkAt ? 'blink' : look, me.talking && (time * 9 | 0) % 2 ? 'open' : ''), x, y);
    put(part('arm ' + pose, arm), 2, 0);
    c.setTransform(1, 0, 0, 1, 0, 0);
    for (const s of sparks) {
      const p = Math.sin(s.age / .6 * Math.PI) * 3;
      if (p > .4) block(s.x, s.y, 1, 1, '#fff3a0');
      if (p > 1.2) { block(s.x - 1, s.y, 3, 1, '#fff3a0'); block(s.x, s.y - 1, 1, 3, '#fff3a0'); }
    }
    for (const b of hearts) {
      c.globalAlpha = Math.max(0, Math.min(1, (1.6 - b.age) * 2));
      for (const [dx, dy] of [[1, 0], [3, 0], [0, 1], [1, 1], [2, 1], [3, 1], [4, 1], [1, 2], [2, 2], [3, 2], [2, 3]]) block(b.x + dx, b.y + dy, 1, 1, b.colour);
    }
  }
  requestAnimationFrame(function frame(now) {
    if (!canvas.isConnected) return;
    step(last ? Math.min(.05, (now - last) / 1000) : 0); last = now; paint();
    requestAnimationFrame(frame);
  });
  return me;
}

/** Runs through the parts that can be shown now, then calls done. */
function tour(names, done) {
  if (guide()) return;
  const before = view;
  const place = selector => selector && [...document.querySelectorAll(selector)].find(e => e.getClientRects().length);
  const steps = names.map(name => PARTS[name]).filter(([, , selector, , , where]) => !selector || (where && where !== view) || place(selector));
  let index = -1, typing = 0, letters = [];
  const hole = h('div', { class: 'hole none' }), head = h('h2'), said = h('p', { 'aria-hidden': 'true' }), spoken = h('p', { class: 'spoken', 'aria-live': 'polite' });
  const arrow = h('i'), count = h('span'), next = h('b', {}, '▼'), cat = h('canvas', { 'aria-hidden': 'true' });
  const skip = h('button', { class: 'b plain', onclick: e => { e.stopPropagation(); end(); } }, t('Bỏ qua'));
  const tip = h('div', { class: 'tip' }, arrow, h('div', { class: 'box' }, h('div', { class: 'says' }, head, said, spoken, h('footer', {}, count, next, skip))), cat);
  const all = h('dialog', { id: 'guide', 'aria-label': t('Hướng dẫn') }, hole, tip);
  document.body.append(all); all.showModal();
  const neko = actor(cat, 2.2);
  const follow = setInterval(put, 100);
  addEventListener('resize', put);

  function put() {
    const [pose, , selector] = steps[index], target = place(selector), pad = 8;
    const b = target?.getBoundingClientRect();
    const r = b ? { x: b.left - pad, y: b.top - pad, w: b.width + 2 * pad, h: b.height + 2 * pad } : { x: innerWidth / 2, y: innerHeight * .42, w: 0, h: 0 };
    hole.classList.toggle('none', !b);
    Object.assign(hole.style, { left: r.x + 'px', top: r.y + 'px', width: r.w + 'px', height: r.h + 'px' });
    const w = tip.offsetWidth, tall = tip.offsetHeight, middle = r.x + r.w / 2, left = Math.min(innerWidth - w - 10, Math.max(10, middle - w / 2));
    // Neko looks out over the top of the bubble and must not stand in the light.
    const over = Math.max(0, cat.offsetHeight + 6 - tall), first = 10 + over, final = innerHeight - 10 - tall;
    const covers = r.x < left + cat.offsetWidth && r.x + r.w > left;
    const under = r.y + r.h + 14 + (covers ? over : 0), above = r.y - 14 - tall, below = under <= final || above < first && innerHeight - r.y - r.h > r.y;
    const top = Math.min(final, Math.max(first, b ? below ? under : above : innerHeight * .42 - tall / 2));
    Object.assign(tip.style, { left: left + 'px', top: top + 'px' });
    arrow.hidden = !b || !(top >= r.y + r.h || top + tall <= r.y); arrow.className = below ? '' : 'down';
    arrow.style.left = Math.min(w - 26, Math.max(10, middle - left - 8)) + 'px';
    neko.mirrored = pose === 'point' && !!b && middle < left + cat.offsetWidth / 2;
  }
  function type(text) {
    said.replaceChildren(); letters = [];
    for (const piece of text.split(/(\{[a-z]+\})/)) {
      const icon = /^\{([a-z]+)\}$/.exec(piece)?.[1];
      if (icon) { const e = h('span', { class: 'icon' }, pixelIcon(icon)); said.append(e); letters.push(e); continue; }
      for (const word of piece.split(/( +)/)) {
        if (!word.trim()) { said.append(word); continue; }
        const e = h('span', { class: 'word' }, [...word].map(letter => { const l = h('span', {}, letter); letters.push(l); return l; }));
        said.append(e);
      }
    }
    // Read out as a sentence, not as letters.
    spoken.textContent = text.replace(/\{[a-z]+\}/g, '').trim();
    let at = 0;
    neko.talking = true; tip.classList.remove('done');
    typing = setInterval(() => {
      if (at >= letters.length) return finish();
      const e = letters[at++]; e.classList.add('on');
      if (e.className.includes('icon') || /[\p{L}\p{N}]/u.test(e.textContent)) pip();
    }, 30);
    if (calm()) finish();
  }
  function finish(fast) {
    clearInterval(typing); typing = 0; neko.talking = false;
    letters.forEach(e => { e.classList.add('on'); if (fast) e.classList.add('still'); });
    tip.classList.add('done');
  }
  function go() {
    if (typing) return finish(true);
    if (++index >= steps.length) return end();
    const [pose, look, selector, title, text, where = 'home'] = steps[index];
    play(index ? 'swipe' : 'open');
    if (view !== where) { view = where; draw(); document.getElementById('page').scrollTop = 0; }
    head.textContent = t(title); count.textContent = index + 1 + '/' + steps.length;
    place(selector)?.scrollIntoView({ block: 'center' });
    neko.set(pose, look); neko.jump(index ? 38 : 54); if (pose === 'cheer' || pose === 'hug') neko.hearts(3);
    type(t(text).normalize('NFC')); put();
    if (calm()) return;
    tip.animate([{ opacity: 0, transform: 'translateY(14px) scale(.94)' }, { opacity: 1, transform: 'none' }], { duration: 280, easing: 'cubic-bezier(.3,1.4,.5,1)' });
    cat.animate([{ transform: 'translateY(40px) scale(.6)' }, { transform: 'translateY(-6px) scale(1.06)', offset: .65 }, { transform: 'none' }], { duration: index ? 320 : 520, easing: 'cubic-bezier(.3,1.5,.5,1)' });
  }
  function end() {
    clearInterval(typing); clearInterval(follow); removeEventListener('resize', put); play('close');
    all.close(); all.remove();
    if (view !== before) { view = before; draw(); }
    done();
  }
  all.onclick = go;
  all.oncancel = e => { e.preventDefault(); end(); };
  all.onkeydown = e => { if (e.key === 'ArrowRight' || (e.key === 'Enter' || e.key === ' ') && e.target !== skip) { e.preventDefault(); go(); } };
  go();
}

const MAIN = Object.keys(PARTS), SERVERS = ['groups', 'usage', 'server', 'more', 'measure', 'address', 'connect'];
function remember(parts) {
  S.settings.tour = [...new Set([...S.settings.tour || [], ...parts])];
  save({});
}
function showGuide() {
  if (view !== 'home') { view = 'home'; draw(); }
  const parts = ['main', S.servers.length && 'servers', live() && 'connected'].filter(Boolean);
  tour(MAIN.filter(name => name !== 'speed' || live()), () => remember(parts));
}
// Each part shows by itself once: when the window is in front, and nothing else is open.
let guideTimer = 0;
function guideDue() {
  const seen = S.settings.tour || [];
  if (view !== 'home') return null;
  if (!seen.includes('main')) return showGuide;
  if (!seen.includes('servers') && S.servers.length) return () => tour(SERVERS, () => remember(['servers']));
  if (!seen.includes('connected') && S.status === 'on') return () => tour(['speed'], () => remember(['connected']));
  return null;
}
function guideIfDue() {
  if (guideTimer || !guideDue()) return;
  guideTimer = setTimeout(() => {
    guideTimer = 0;
    if (!document.querySelector('dialog[open]') && document.hasFocus()) guideDue()?.();
  }, 900);
}
