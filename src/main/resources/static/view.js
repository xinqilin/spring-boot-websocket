/** 各頁面共用的畫面。這裡只負責顯示，連線邏輯都在頁面自己的 script。 */
const view = (() => {
  const STATE_NAMES = { CONNECTING: '連線中', OPEN: '已連線', BACKOFF: '等待重連', CLOSING: '關閉中', CLOSED: '未連線',
    LOGIN: '需要登入' };
  const CHART_QUOTES = 60;
  const LOG_LIMIT = 500;
  const $ = (id) => document.getElementById(id);
  let points = [];
  let replayedCount = 0;
  let missedCount = 0;
  let pointerX = null;

  function state(name) {
    document.body.dataset.state = name;
    $('state').textContent = `${STATE_NAMES[name]} ${name}`;
  }

  /** kind 是 quote、heartbeat、message、event 或 bad。後兩種是連線事件，也會顯示在狀態旁邊。 */
  function log(line, kind = 'event') {
    if (kind === 'event' || kind === 'bad') {
      $('detail').textContent = line;
    }
    const time = document.createElement('time');
    time.textContent = new Date().toLocaleTimeString('zh-TW', { hour12: false });
    const text = document.createElement('span');
    text.textContent = line;
    const row = document.createElement('li');
    row.className = kind;
    row.append(time, text);
    $('log').append(row);
    if ($('log').childElementCount > LOG_LIMIT) {
      $('log').firstElementChild.remove();
    }
    $('log').scrollTop = $('log').scrollHeight;
  }

  function quote({ seq, symbol, price }, replayed = false) {
    const previous = points.at(-1);
    if (previous && seq <= previous.seq) {
      points = [];
    } else if (previous) {
      missedCount += seq - previous.seq - 1;
      const change = price - previous.price;
      $('change').textContent = `${change < 0 ? '▼' : '▲'} ${Math.abs(change).toFixed(2)}`;
    }
    replayedCount += replayed ? 1 : 0;
    points = [...points.filter((point) => point.seq > seq - CHART_QUOTES), { seq, price }];
    $('symbol').textContent = symbol;
    $('price').textContent = price.toFixed(2);
    $('seq').textContent = seq;
    $('replayed').textContent = replayedCount;
    $('missed').textContent = missedCount;
    drawChart();
  }

  /** ms 是 null 時代表目前沒有連線。 */
  function silence(ms, limitMs) {
    $('quiet').textContent = ms === null ? '--' : `${Math.floor(ms / 1000)} / ${limitMs / 1000} 秒`;
    $('quiet-bar').style.width = `${ms === null ? 0 : Math.min(100, (ms / limitMs) * 100)}%`;
    $('quiet-meter').classList.toggle('near', ms > limitMs / 2);
  }

  function layout() {
    const { clientWidth: width, clientHeight: height } = $('chart');
    const prices = points.map((point) => point.price);
    const low = Math.min(...prices);
    const span = Math.max(...prices) - low || 1;
    const lastSeq = points.at(-1).seq;
    return points.map(({ seq, price }) => ({
      seq,
      price,
      x: 16 + ((seq - lastSeq + CHART_QUOTES - 1) / (CHART_QUOTES - 1)) * (width - 40),
      y: height - 24 - ((price - low) / span) * (height - 64),
    }));
  }

  /** seq 不連續的地方會斷開，漏收的報價才看得出來。 */
  function drawChart() {
    if (points.length === 0) {
      return;
    }
    const placed = layout();
    const height = $('chart').clientHeight;
    const segments = [];
    let gaps = '';
    placed.forEach((point, i) => {
      const previous = placed[i - 1];
      if (previous && point.seq === previous.seq + 1) {
        segments.at(-1).push(point);
        return;
      }
      segments.push([point]);
      if (previous) {
        gaps += `<text x="${(previous.x + point.x) / 2}" y="${height - 8}">漏 ${point.seq - previous.seq - 1} 筆</text>`;
      }
    });
    const lines = segments.map((segment) => {
      const line = segment.map(({ x, y }) => `${x} ${y}`).join('L');
      return `<path class="area" d="M${segment[0].x} ${height}L${line}L${segment.at(-1).x} ${height}Z"/><path d="M${line}"/>`;
    });
    const { x, y } = placed.at(-1);
    $('chart').innerHTML = `${lines.join('')}${gaps}<circle cx="${x}" cy="${y}" r="6"/>`;
    drawTip(placed);
  }

  /** 滑鼠停在圖上時，每次重畫都要更新，數值才不會停在舊的報價。 */
  function drawTip(placed) {
    $('tip').hidden = pointerX === null;
    if (pointerX === null) {
      return;
    }
    const nearest = placed.reduce((a, b) => (Math.abs(b.x - pointerX) < Math.abs(a.x - pointerX) ? b : a));
    const { clientWidth: width, clientHeight: height } = $('chart');
    $('chart').insertAdjacentHTML('beforeend',
      `<line x1="${nearest.x}" y1="32" x2="${nearest.x}" y2="${height}"/><circle cx="${nearest.x}" cy="${nearest.y}" r="5"/>`);
    $('tip').textContent = `${nearest.price.toFixed(2)}  seq ${nearest.seq}`;
    $('tip').style.left = `${Math.max(8, Math.min(nearest.x - 60, width - 150))}px`;
  }

  function movePointer(x) {
    pointerX = x;
    drawChart();
  }

  if ($('chart')) {
    new ResizeObserver(drawChart).observe($('chart'));
    $('chart').addEventListener('pointermove', (event) =>
      movePointer(event.clientX - $('chart').getBoundingClientRect().left));
    $('chart').addEventListener('pointerleave', () => movePointer(null));
  }

  return { state, log, quote, silence };
})();
