(function(){
  function money(value){return new Intl.NumberFormat('ko-KR',{maximumFractionDigits:0}).format(value)+'원';}
  function svgEl(name,attrs){var n=document.createElementNS('http://www.w3.org/2000/svg',name);Object.keys(attrs||{}).forEach(function(k){n.setAttribute(k,attrs[k]);});return n;}
  function signedScale(amounts){
    var min=Math.min(0,...amounts),max=Math.max(0,...amounts);
    if(min===max) max=10000;
    var raw=(max-min)/4, power=Math.pow(10,Math.floor(Math.log10(raw)));
    var step=([1,2,2.5,5,10].find(function(n){return n*power>=raw;})||10)*power;
    var low=Math.floor(min/step), high=Math.ceil(max/step);
    return {min:low*step,max:high*step,ticks:Array.from({length:high-low+1},function(_,i){return (low+i)*step;})};
  }
  document.querySelectorAll('[data-sales-trend]').forEach(function(container){
    var points=Array.from(container.querySelectorAll('.sales-trend-data')).map(function(e){
      var amount=Number(e.dataset.amount);
      return {label:e.dataset.label,amount:Number.isFinite(amount)?amount:0};
    });
    if(!points.length){container.textContent='금액 데이터가 없습니다.';return;}
    var payable=container.dataset.payable==='true';
    var scale=signedScale(points.map(function(p){return p.amount;}));
    var svg=svgEl('svg',{viewBox:'0 0 760 270',role:'img','aria-label':payable?'월별 지급액 추이':'월별 매출 추이',preserveAspectRatio:'xMidYMid meet'});
    var bottom=222,top=24,left=65,right=748,step=(right-left)/points.length;
    var yFor=function(v){return top+(scale.max-v)/(scale.max-scale.min)*(bottom-top);};
    var zero=yFor(0),useMan=Math.max(Math.abs(scale.min),Math.abs(scale.max))>=10000;
    var axisFmt=new Intl.NumberFormat('ko-KR',{maximumFractionDigits:2});
    var color=function(amount){return amount<0?'#c95656':'#428bfa';};
    scale.ticks.forEach(function(v){
      var y=yFor(v);
      svg.appendChild(svgEl('line',{x1:left,y1:y,x2:right,y2:y,stroke:v===0?'#94a3b8':'#e7edf4','stroke-width':v===0?1.5:1}));
      var text=svgEl('text',{x:left-8,y:y+4,'text-anchor':'end',fill:'#66758a','font-size':'10'});
      text.textContent=axisFmt.format(v/(useMan?10000:1))+(useMan?'만':'원');svg.appendChild(text);
    });
    var poly=[];
    points.forEach(function(p,i){
      var x=left+step*(i+.5),y=yFor(p.amount);
      if(container.dataset.salesTrend==='bar'){
        var bar=p.amount===0?svgEl('circle',{cx:x,cy:zero,r:3,fill:color(0)}):svgEl('rect',{x:x-step*.31,y:Math.min(zero,y),width:step*.62,height:Math.abs(zero-y),rx:3,fill:color(p.amount)});
        var tip=svgEl('title');tip.textContent=p.label+' '+money(p.amount);bar.appendChild(tip);svg.appendChild(bar);
      } else {poly.push(x+','+y);}
      var label=svgEl('text',{x:x,y:250,'text-anchor':'middle',fill:'#66758a','font-size':'11'});label.textContent=p.label.slice(5)+'월';svg.appendChild(label);
    });
    if(container.dataset.salesTrend==='line'){
      svg.appendChild(svgEl('polyline',{points:poly.join(' '),fill:'none',stroke:'#428bfa','stroke-width':3,'stroke-linecap':'round','stroke-linejoin':'round'}));
      points.forEach(function(p,i){var x=left+step*(i+.5),y=yFor(p.amount);var circle=svgEl('circle',{cx:x,cy:y,r:5,fill:'#fff',stroke:color(p.amount),'stroke-width':3});var tip=svgEl('title');tip.textContent=p.label+' '+money(p.amount);circle.appendChild(tip);svg.appendChild(circle);});
    }
    container.replaceChildren(svg);
  });
})();
