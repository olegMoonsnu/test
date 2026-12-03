'use strict';
async function launchDemo(measure, paged=false) {
  const status=document.getElementById('timing');
  try {
    const kind=document.getElementById('dataset').value,n=document.getElementById('count').valueAsNumber;
    const t0=performance.now(),data=NSDDemo.generate(kind,n),t1=performance.now();
    const config=NSDDemo.config(kind);
    const result=paged
      ? await NSDAnalytics.openTable(({cursor})=>{
          const start=Number(cursor ?? 0), end=Math.min(start+1000,data.length);
          const page={rows:data.slice(start,end),nextCursor:end<data.length?String(end):null};
          if(cursor===null)Object.assign(page,{version:1,total:data.length,columns:config.columns});
          return JSON.stringify(page);
        },config)
      : await NSDAnalytics.open(data,config);
    if(!result)return;
    const t2=performance.now();
    status.textContent='Объектов '+n+' · генерация '+Math.round(t1-t0)+' мс · открытие дашборда '+Math.round(t2-t1)+' мс · '+result.mode;
    if(measure)NSDAnalytics.close();
  } catch(e){status.textContent=e.message;}
}
document.getElementById('launch').onclick=()=>launchDemo(false);
document.getElementById('paged').onclick=()=>launchDemo(false,true);
document.getElementById('bench').onclick=()=>launchDemo(true);
launchDemo(false);
