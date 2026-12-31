(() => {
  const nav = document.querySelector('.vd-nav');
  if (!nav) return;
  const panel = nav.parentElement, find = s => panel.querySelector(s);
  const day = find('.vd-day'), plot = find('.vd-plot'), select = find('.vd-tools select');
  const range = find('.vd-day input[type=range]'), note = find('.vd-note'), body = find('.vd-body');
  let data, loading = false, start;
  const picker = find('.vd-picker'), options = find('.vd-options'), search = find('.vd-picker input');
  const storageKey = 'vendor-peers:' + location.pathname;
  let requested = [], temporary = false;
  try {
    const saved = JSON.parse(localStorage.getItem(storageKey));
    if (saved === "auto") requested = null;
    if (Array.isArray(saved)) requested = saved.filter(x => /^\d+$/.test(x));
  } catch { temporary = true; }
  function updatePicker() {
    picker.hidden = !data.mart;
    if (!picker.hidden && requested !== null && !requested.length) picker.open = true;
    search.value = '';
    options.replaceChildren();
    const selected = new Set(data.selected.map(String));
    for (const [id,name] of Object.entries(data.options).sort((a,b)=>a[1].localeCompare(b[1],'ko'))) {
      const label = document.createElement('label'), box = document.createElement('input');
      box.type = 'checkbox';
      box.checked = selected.has(id);
      box.value = id;
      label.append(box, name);
      options.append(label);
    }
    find('.vd-picker summary').textContent = '비교 거래처 설정 · 전체 '+Object.keys(data.options).length+'곳 중 '+(requested === null?'자동 ':'직접 선택 ')+data.peers+'곳';
  }
  search.oninput = () => {
    for (const label of options.children) label.hidden = !label.textContent.includes(search.value.trim());
  };
  find('.vd-clear').onclick = () => options.querySelectorAll('input').forEach(box => box.checked=false);
  function apply(ids) {
    if (loading) return;
    requested = ids;
    try {
      if (ids === null) localStorage.setItem(storageKey, JSON.stringify("auto"));
      else localStorage.setItem(storageKey, JSON.stringify(ids));
    } catch { temporary = true; }
    data = null;
    picker.open = false;
    body.hidden = true;
    show(true);
  }
  find('.vd-save').onclick = () => apply(Array.from(options.querySelectorAll('input:checked'), box => box.value));
  find('.vd-auto').onclick = () => apply(null);
  async function show(daily) {
    find('.vd-month').hidden = daily;
    day.hidden = !daily;
    nav.querySelectorAll('button').forEach((b,i) => b.setAttribute('aria-pressed', String(Boolean(i) === daily)));
    if (!daily || loading) return;
    if (data) return draw();
    loading = true;
    note.textContent = '일별 주문을 집계하고 있습니다.';
    try {
      const url = new URL(nav.dataset.url, location.href);
      if (requested !== null) url.searchParams.set('peers',requested.join(',') || '-1');
      const response = await fetch(url, {cache:'no-store'});
      if (!response.ok) throw Error();
      data = await response.json();
      updatePicker();
      if (!data.days) return draw();
      const previous = select.value;
      select.replaceChildren();
      const products = new Set([...Object.keys(data.own), ...Object.keys(data.others)]);
      products.delete('매출액');
      select.add(new Option('매출액','매출액'));
      for (const name of products) select.add(new Option(name + ' · 수량',name));
      if (products.has(previous)) select.value = previous;
      range.max = data.days;
      if (!previous) range.value = data.days;
      draw();
    } catch {
      data = null;
      note.textContent = '일별 조회 실패 · 로그인 상태를 확인하고 일별을 다시 눌러주세요.';
    } finally { loading = false; }
  }
  nav.children[0].onclick = () => show(false);
  nav.children[1].onclick = () => show(true);
  panel.addEventListener('touchstart', e => {
    start = e.target.closest('input,select,button') ? null : e.touches[0];
  }, {passive:true});
  panel.addEventListener('touchend', e => {
    if (!start) return;
    const dx = e.changedTouches[0].clientX - start.clientX;
    if (Math.abs(dx) > Math.max(60, Math.abs(e.changedTouches[0].clientY-start.clientY)*1.5)) show(dx < 0);
    start = null;
  });
  function draw() {
    if (!data || day.hidden) return;
    if (!data.days) {
      note.textContent = '선택한 달에 조회 가능한 배송일이 없습니다. (2026년 7월부터 일요일 제외)';
      return;
    }
    const key = select.value, n = data.days, h = data.history, peers = data.peers;
    const money = key === '매출액';
    const fmt = x => x.toLocaleString('ko-KR',{maximumFractionDigits:money?0:2}) + (money?'원':'');
    const own = data.own[key] || Array(n+h).fill(0);
    const avg = (data.others[key] || Array(n+h).fill(0)).map(x => x/(peers || 1));
    body.hidden = false;
    find('.vd-key b+b').hidden = !peers;
    note.textContent = (temporary?'설정이 이 화면에서만 유지됩니다. ':'')+'일요일 제외 · '+(peers ? (requested === null?'이달 주문이 있는 다른 마트 ':'직접 선택한 거래처 ')+peers+'곳의 거래처당 평균. ' :
      data.mart ? '비교 대상 없음. ' : '') +
      '주문 기록이 없는 날은 0으로 계산합니다.' + (!data.own[key] ? ' 해당 항목의 거래 기록이 없습니다.' : '');
    const w = Math.max(300,plot.clientWidth), left = w<500?64:90, span = w-left-14;
    const values = own.slice(h).concat(peers ? avg.slice(h):[]);
    const lo = Math.min(0,...values), hi = Math.max(0,...values) || (lo ? 0 : 1);
    const x = i => left + span*(n===1?.5:i/(n-1)), y = v => 200-180*(v-lo)/(hi-lo);
    const svg = document.createElementNS('http://www.w3.org/2000/svg','svg');
    svg.setAttribute('viewBox','0 0 '+w+' 234');
    function add(tag,attrs,label) {
      const el = document.createElementNS(svg.namespaceURI,tag);
      for (const [k,v] of Object.entries(attrs)) el.setAttribute(k,v);
      if (label != null) el.textContent = label;
      svg.append(el);
    }
    for(let i=0;i<=4;i++){
      const v = lo+(hi-lo)*i/4;
      add('line',{x1:left,x2:w-14,y1:y(v),y2:y(v),stroke:'#dae4ed'});
      add('text',{x:left-6,y:y(v)+4,'text-anchor':'end',fill:'#516477','font-size':11},
        v.toLocaleString('ko-KR',{notation:'compact',maximumFractionDigits:2}));
    }
    const pos = Number(range.value)-1;
    add('line',{x1:x(pos),x2:x(pos),y1:10,y2:206,stroke:'#62778c','stroke-dasharray':'3 3'});
    const step = Math.max(1,Math.ceil(n*34/span));
    for(let i=0;i<n;i+=step) add('text',{x:x(i),y:222,'text-anchor':'middle',fill:'#516477','font-size':11},data.dates[i]+'일');
    function series(arr,color,dash) {
      const pts = arr.slice(h).map((v,i)=>x(i)+','+y(v)).join(' ');
      add('polyline',{points:pts,stroke:color,'stroke-width':2.5,'stroke-dasharray':dash,fill:'none'});
      add('circle',{cx:x(pos),cy:y(arr[h+pos]),r:4,fill:color});
    }
    series(own,'#165bc0','none');
    if(peers) series(avg,'#bb560d','6 4');
    plot.replaceChildren(svg);
    const index = h+pos;
    function describe(label,arr) {
      const now=arr[index], before=arr[index-6] // Six delivery days per calendar week.;
      let line=label+'  '+fmt(now);
      if(before == null) return line+' · 비교 기록 없음';
      const diff = now-before;
      return line+' · '+(diff>0?'+':'')+fmt(diff)+(before>0?' ('+(diff>0?'+':'')+(100*diff/before).toFixed(1)+'%)':'');
    }
    find('.vd-read').textContent = nav.dataset.month+'-'+String(data.dates[pos]).padStart(2,'0')+'  |  전주 같은 요일 대비\n'+
      describe('이 거래처',own)+(peers?'\n'+describe('비교 거래처 평균',avg):'');
    svg.onclick = e => {
      range.value = 1+Math.round(((e.clientX-svg.getBoundingClientRect().left)*w/svg.clientWidth-left)/span*(n-1));
      draw();
    };
  }
  range.oninput = select.onchange = draw;
  window.addEventListener('resize',draw);
})();