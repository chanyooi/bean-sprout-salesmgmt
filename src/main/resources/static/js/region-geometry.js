'use strict';
(function(root){
 const zones={"봉곡권":["봉곡동","부곡동","도량동","선기동","수점동","지산동","고아읍","선산읍","무을면","옥성면","도개면"],"옥계권":["옥계동","거의동","구포동","금전동","양호동","산동읍","해평면","장천면","구평동","인의동","황상동","진평동","신동"],"공단권":["공단동","비산동","신평동","광평동","임수동","시미동"],"상모권":["상모동","사곡동","임은동","오태동"],"송정·형곡권":["송정동","형곡동","원평동","남통동"]};
 const names=Object.keys(zones);
 const aliases={'인동':'옥계권','인동동':'옥계권','양포동':'옥계권','진미동':'옥계권','선주원남동':'봉곡권','상모사곡동':'상모권','임오동':'상모권','형곡1동':'송정·형곡권','형곡2동':'송정·형곡권','신평1동':'공단권','신평2동':'공단권','산동면':'옥계권'};
 const byName=new Map(names.flatMap(z=>zones[z].map(n=>[n,z])));
 const clean=n=>(n||'').trim().replace(/^.*(?:구미시|김천시|칠곡군)\s+/,'');
 const cityOf=r=>['구미시','김천시','칠곡군'].find(city=>(r.address||'').includes(city))||null;
 const polygons=f=>f.geometry.type==='Polygon'?[f.geometry.coordinates]:f.geometry.coordinates;
 function ringContains(ring,x,y){
   let inside=false;
   for(let i=0,j=ring.length-1;i<ring.length;j=i++){
     const a=ring[i],b=ring[j];
     if((a[1]>y)!==(b[1]>y)&&x<(b[0]-a[0])*(y-a[1])/(b[1]-a[1])+a[0])inside=!inside;
   }
   return inside;
 }
 const contains=(f,x,y)=>polygons(f).some(p=>p.length&&ringContains(p[0],x,y)&&!p.slice(1).some(r=>ringContains(r,x,y)));
 function district(r,features){
   const n=clean(r.region),city=cityOf(r);
   let candidates=features.filter(f=>f.properties.name===n&&(!city||f.properties.city===city));
   const located=r.lat!=null&&r.lng!=null&&Number.isFinite(Number(r.lat))&&Number.isFinite(Number(r.lng));
   if(candidates.length===1)return candidates[0];
   if(located){
     const matching=(candidates.length?candidates:features.filter(f=>(!city||f.properties.city===city)&&(f.properties.admin===n||n==='인동'||n.startsWith('지역 미')))).find(f=>contains(f,Number(r.lng),Number(r.lat)));
     if(matching)return matching;
   }
   if(!city&&candidates.length>1){const g=candidates.filter(f=>f.properties.city==='구미시');if(g.length===1&&byName.has(n))return g[0];}
   const administrative=features.filter(f=>f.properties.admin===n&&(!city||f.properties.city===city));
   return administrative.length===1?administrative[0]:null;
 }
 function key(r,features,mode){
   const f=district(r,features),n=clean(r.region),city=f?.properties.city||cityOf(r);
   const actual=f?.properties.name||n;
   if(mode==='zone'){
     if(city&&city!=='구미시')return '구미 외 지역';
     if(n.startsWith('지역 미')&&!f)return n;
     return byName.get(actual)||aliases[n]||'구미 외·권역 미지정';
   }
   if(f)return f.properties.key;
   return city&&!n.startsWith('지역 미')?city+' '+n:n;
 }
 function featureKey(f,mode){return mode==='zone'?(f.properties.city==='구미시'?(byName.get(f.properties.name)||'구미 외·권역 미지정'):'구미 외 지역'):f.properties.key;}
 // Merge adjacent edges for an outer boundary outline. Filled polygons keep their actual geometry.
 // Shared edges use six decimal precision as provided by the dataset. If simplification differs,
 // small residual internal edges can remain; no invented geometry is used.
 function outlines(features){
   const edges=new Map(),point=p=>p.map(x=>Number(x).toFixed(6)).join(',');
   for(const f of features)for(const poly of polygons(f))for(const ring of poly){
     for(let i=1;i<ring.length;i++){
       const a=ring[i-1],b=ring[i],ak=point(a),bk=point(b),k=ak<bk?ak+'|'+bk:bk+'|'+ak;
       if(edges.has(k))edges.delete(k);else edges.set(k,[a,b]);
     }
   }
   // Join consecutive exterior edges into paths, rather than creating a map overlay per segment.
   const adjacency=new Map();
   for(const [id,[a,b]] of edges){
     for(const p of [a,b]){const k=point(p);if(!adjacency.has(k))adjacency.set(k,[]);adjacency.get(k).push(id);}
   }
   const used=new Set(),paths=[];
   function walk(id,start){
     const line=[start];let current=start;
     while(id&&!used.has(id)){
       used.add(id);const [a,b]=edges.get(id);current=point(a)===point(current)?b:a;line.push(current);
       id=(adjacency.get(point(current))||[]).find(x=>!used.has(x));
     }
     return line;
   }
   for(const [id,[a,b]] of edges)if(!used.has(id)){
     const start=(adjacency.get(point(a))||[]).length===1?a:b;
     paths.push(walk(id,start));
   }
   return paths;
 }
 const api={zones,names,aliases,byName,polygons,contains,district,key,featureKey,outlines};
 if(typeof module!=='undefined'&&module.exports)module.exports=api;else root.SongcheonRegions=api;
})(typeof window!=='undefined'?window:globalThis);
