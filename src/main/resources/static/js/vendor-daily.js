(() => {
  const nav = document.querySelector('.vd-nav');
  if (!nav) return;
  const panel = nav.parentElement, find = s => panel.querySelector(s);
  const day = find('.vd-day'), plot = find('.vd-plot'), select = find('.vd-tools select');
  const range = find('.vd-day input'), note = find('.vd-note'), body = find('.vd-body');
  let data, loading = false, start;
  async function show(daily) {
    find('.vd-month').hidden = daily;
    day.hidden = !daily;
    nav.querySelectorAll('button').forEach((b,i) => b.setAttribute('aria-pressed', String(Boolean(i) === daily)));
    if (!daily || loading) return;
    if (data) return draw();
    loading = true;
    note.textContent = '일별 주문을 집계하고 있습니다.';
    try {
      const response = await fetch(nav.dataset.url, {cache:'no-store'});
      if (!response.ok) throw Error();
      data = await response.json();
      if (!data.days) return draw();
      const products = new Set([...Object.keys(data.own), ...Object.keys(data.others)]);
      products.delete('매출액');
      select.add(new Option('매출액','매출액'));
      for (const name of products) select.add(new Option(name + ' · 수량',name));
      range.max = data.days;
      range.value = data.days;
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
      note.textContent = '일별 주문 조회는 2026년 7월부터 오늘까지 가능합니다.';
      return;
    }
    const key = select.value, n = data.days, h = data.history, peers = data.peers;
    const money = key === '매출액';
    const fmt = x => x.toLocaleString('ko-KR',{maximumFractionDigits:money?0:2}) + (money?'원':'');
    const own = data.own[key] || Array(n+h).fill(0);
    const avg = (data.others[key] || Array(n+h).fill(0)).map(x => x/(peers || 1));
    body.hidden = false;
    find('.vd-key b+b').hidden = !peers;
    note.textContent = (peers ? '이름에 마트가 포함된 다른 거래처 중 이달 주문이 있는 '+peers+'곳의 일평균(매장당). ' :
      data.mart ? '이번 달 비교할 다른 마트가 없습니다. ' : '') +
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
    for(let i=0;i<n;i+=step) add('text',{x:x(i),y:222,'text-anchor':'middle',fill:'#516477','font-size':11},i+1+'일');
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
      const now=arr[index], before=arr[index-7];
      let line=label+'  '+fmt(now);
      if(before == null) return line+' · 비교 기록 없음';
      const diff = now-before;
      return line+' · '+(diff>0?'+':'')+fmt(diff)+(before>0?' ('+(diff>0?'+':'')+(100*diff/before).toFixed(1)+'%)':'');
    }
    find('.vd-read').textContent = nav.dataset.month+'-'+String(pos+1).padStart(2,'0')+'  |  전주 같은 요일 대비\n'+
      describe('이 거래처',own)+(peers?'\n'+describe('다른 마트 평균',avg):'');
    svg.onclick = e => {
      range.value = 1+Math.round(((e.clientX-svg.getBoundingClientRect().left)*w/svg.clientWidth-left)/span*(n-1));
      draw();
    };
  }
  range.oninput = select.onchange = draw;
  window.addEventListener('resize',draw);
})();