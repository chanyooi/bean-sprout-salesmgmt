const assert = require('node:assert/strict');
const fs = require('node:fs');
const vm = require('node:vm');
const source = fs.readFileSync('src/main/resources/static/js/sales-trend.js','utf8');
function render(amounts,mode,payable){
  function element(tag){return {tag,attrs:{},children:[],setAttribute(k,v){this.attrs[k]=Number.isFinite(Number(v))?Number(v):v;},appendChild(n){this.children.push(n);}};}
  const container={dataset:{salesTrend:mode,payable:String(payable)},querySelectorAll(){return amounts.map((amount,i)=>({dataset:{label:'2026-'+String(i+1).padStart(2,'0'),amount}}));},replaceChildren(svg){this.svg=svg;}};
  vm.runInNewContext(source,{document:{querySelectorAll(){return [container];},createElementNS(_,tag){return element(tag);}},Intl});
  return container.svg.children;
}
for(const [values,mode,payable] of [
  [[-906000,-1293000,0,-1405000],'bar',true],
  [[-100000,200000,0],'bar',true],
  [[-100000,200000,0],'line',false],
  [[100000,200000,0],'line',false],
  [[0,0,0],'bar',true]
]){
  const children=render(values,mode,payable);
  for(const n of children){
    if(n.tag==='rect'){assert(n.attrs.y>=24-1e-8);assert(n.attrs.height>=0);assert(n.attrs.y+n.attrs.height<=222+1e-8);}
    if(n.tag==='circle'){assert(n.attrs.cy>=24-1e-8);assert(n.attrs.cy<=222+1e-8);}
  }
  assert.equal(children.filter(n=>n.tag==='rect'||n.tag==='circle').length,values.length);
  assert(children.some(n=>n.tag==='text'&&n.textContent==='0'+(Math.max(...values.map(Math.abs))>=10000||values.every(v=>v===0)?'만':'원')));
  if(values.some(v=>v<0)) assert(children.some(n=>n.tag==='text'&&n.textContent.startsWith('-')));
}
console.log('Signed sales trend tests passed');
