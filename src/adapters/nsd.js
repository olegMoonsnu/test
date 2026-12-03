import {Studio} from '../components/studio.js';
import {config} from '../core/config.js';
import {check,plain} from '../utils/data.js';
let current;
function close(){if(current){current.dispose();current=null;}}
function split(options){
  check(plain(options),'Некорректная конфигурация');
  const {mount,onOpenObject,storageKey,persistFilterFields,worker,fullscreen,urlField,messages,nonce,...settings}=options;
  if(mount!=null)check(mount instanceof Element,'mount должен быть DOM-элементом');
  if(onOpenObject!=null)check(typeof onOpenObject==='function','Некорректный callback');
  const cfg=config(settings);
  return {cfg,host:{mount,onOpenObject,storageKey,persistFilterFields,worker,fullscreen,urlField,messages,nonce}};
}
async function launch(data,cfg,host){
  close();
  const instance=new Studio(cfg,host,close);current=instance;
  try{await instance.load(data);return instance.closed?null:{count:instance.count,mode:instance.session.mode};}
  catch(e){
    if(instance.closed&&e?.name==='AbortError')return null;
    instance.failLoad(e,typeof data==='function'?()=>launch(data,cfg,host):null);
    throw e;
  }
}
async function launchRows(data,cfg,host){
  check(Array.isArray(data),'Ожидается массив объектов');
  return launch(data,cfg,host);
}
const api=Object.freeze({
  version:'0.1.0',
  open(data,options={}){const {cfg,host}=split(options);return launchRows(data,cfg,host);},
  async openPaged(source,options={}){
    check(plain(source),'Ожидается источник страниц');
    const {cfg,host}=split(options);
    return launch(source,cfg,host);
  },
  async openTable(request,options={}){
    check(typeof request==='function','Укажите функцию запроса данных списка');
    const {cfg,host}=split(options);
    return launch(request,cfg,host);
  },
  update(data){check(current,'Сначала откройте аналитику');return launchRows(data,current.exportConfig(),current.options);},
  close,destroy:close,
  exportConfig(){check(current,'Аналитика закрыта');return current.exportConfig();},
  importConfig(value){check(current?.columns,'Дождитесь загрузки данных');return current.importConfig(value);}
});
if(!window.NSDAnalytics || window.NSDAnalytics.version!==api.version || !window.NSDAnalytics.openTable)window.NSDAnalytics=api;
