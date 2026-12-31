(() => {
  const nav = document.querySelector('.vd-nav');
  if (!nav) return;
  const panel = nav.parentElement, find = s => panel.querySelector(s);
  const day = find('.vd-day'), plot = find('.vd-plot'), select = find('.vd-tools select');
  const range = find('.vd-day input[type=range]'), note = find('.vd-note'), body = find('.vd-body');
  let data, loading = false, start;
  const picker = find('.vd-picker'), options = find('.vd-options'), search = find('.vd-picker input');
  const storageKey = 'vendor-peers:shared-v1';
  const mode = find('.vd-scale');
  let relative = true, configured = false;
  Array.from(mode.children).forEach((button,i) => button.onclick = () => {
    relative = i === 0;
    draw();
  });
  let requested = [], temporary = false;
  try {
    let saved = JSON.parse(localStorage.getItem(storageKey));
    if (saved === null) {
      const keys = Object.keys(localStorage).filter(k => k.startsWith('vendor-peers:/'));
      keys.sort((a,b) => Number(b === 'vendor-peers:'+location.pathname)-Number(a === 'vendor-peers:'+location.pathname));
      for (const k of keys) {
        let old;
        try { old = JSON.parse(localStorage.getItem(k)); } catch { continue; }
        if (Array.isArray(old) && old.length) { saved = old; break; }
        if (old === 'auto') saved = old;
      }
      if (saved !== null) localStorage.setItem(storageKey, JSON.stringify(saved));
    }
    configured = saved !== null;
    if (saved === "auto") requested = null;
    if (Array.isArray(saved)) requested = saved.filter(x => /^\d+$/.test(x));
  } catch { temporary = true; }
  function updatePicker() {
    picker.hidden = !data.mart;
    if (!picker.hidden && !configured) picker.open = true;
    search.value = '';
    options.replaceChildren();
    const selected = new Set(requested === null ? data.selected.map(String) : requested);
    const choices = {...data.options, [nav.dataset.current]:nav.dataset.name+" (현재)"};
    for (const [id,name] of Object.entries(choices).sort((a,b)=>a[1].localeCompare(b[1],'ko'))) {
      const label = document.createElement('label'), box = document.createElement('input');
      box.type = 'checkbox';
      box.checked = selected.has(id);
      box.value = id;
      label.append(box, name);
      options.append(label);
    }
    find('.vd-picker summary').textContent = '공통 비교 설정 · '+(requested === null?'자동 평균':selected.size+'곳 선택')+' · 현재 비교 '+data.peers+'곳';
  }
  search.oninput = () => {
    for (const label of options.children) label.hidden = !label.textContent.includes(search.value.trim());
  };
  find('.vd-clear').onclick = () => options.querySelectorAll('input').forEach(box => box.checked=false);
  function apply(ids) {
    if (loading) return;
    configured = true;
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
    const mean = a => a.slice(h).reduce((sum,value) => sum+value,0)/n;
    const aBase = mean(own), bBase = mean(avg);
    const valid = aBase > 0 && (!peers || bBase > 0);
    const percent = relative && valid;
    mode.children[0].disabled = !valid;
    mode.children[0].setAttribute('aria-pressed',String(percent));
    mode.children[1].setAttribute('aria-pressed',String(!percent));
    find('.vd-base').textContent = percent
      ? '0% = 각 그래프의 조회 월 일평균 · 이 거래처 '+fmt(aBase)+(peers?' / 비교 그룹 '+fmt(bBase):'')
      : (valid?'':'평균이 0 이하인 항목은 실제 값으로 표시합니다. ')+(money?'단위: 원':'단위: 품목별 수량');
    const scale = (arr,base) => percent ? arr.map(v => (v/base-1)*100) : arr;
    const a = scale(own,aBase), b = scale(avg,bBase);
    const values = a.slice(h).concat(peers ? b.slice(h):[]);
    const lo = Math.min(percent?-1:0,...values), hi = Math.max(percent?1:0,...values) || (lo ? 0 : 1);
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
        percent ? +v.toFixed(1)+'%' : v.toLocaleString('ko-KR',{notation:'compact',maximumFractionDigits:2}));
    }
    if (percent) add('line',{x1:left,x2:w-14,y1:y(0),y2:y(0),stroke:'#718299','stroke-width':1.5});
    const pos = Number(range.value)-1;
    add('line',{x1:x(pos),x2:x(pos),y1:10,y2:206,stroke:'#62778c','stroke-dasharray':'3 3'});
    const step = Math.max(1,Math.ceil(n*34/span));
    for(let i=0;i<n;i+=step) add('text',{x:x(i),y:222,'text-anchor':'middle',fill:'#516477','font-size':11},data.dates[i]+'일');
    function series(arr,color,dash) {
      const pts = arr.slice(h).map((v,i)=>x(i)+','+y(v)).join(' ');
      add('polyline',{points:pts,stroke:color,'stroke-width':2.5,'stroke-dasharray':dash,fill:'none'});
      add('circle',{cx:x(pos),cy:y(arr[h+pos]),r:4,fill:color});
    }
    series(a,'#165bc0','none');
    if(peers) series(b,'#bb560d','6 4');
    plot.replaceChildren(svg);
    const index = h+pos;
    function describe(label,arr) {
      const now=arr[index], before=arr[index-6] // Six delivery days per calendar week.;
      let line=label+'  '+fmt(now);
      if (percent) {
        const change = (arr === own ? a : b)[index];
        line += ' (월평균 대비 '+(change>0?'+':'')+change.toFixed(1)+'%)';
      }
      if(before == null) return line+' · 비교 기록 없음';
      const diff = now-before;
      return line+' · 전주 대비 '+(diff>0?'+':'')+fmt(diff)+(before>0?' ('+(diff>0?'+':'')+(100*diff/before).toFixed(1)+'%)':'');
    }
    find('.vd-read').textContent = nav.dataset.month+'-'+String(data.dates[pos]).padStart(2,'0')+'  |  전주 비교는 같은 요일 기준\n'+
      describe('이 거래처',own)+(peers?'\n'+describe('비교 거래처 평균',avg):'');
    svg.onclick = e => {
      range.value = 1+Math.round(((e.clientX-svg.getBoundingClientRect().left)*w/svg.clientWidth-left)/span*(n-1));
      draw();
    };
  }
  range.oninput = select.onchange = draw;
  window.addEventListener('resize',draw);
})();