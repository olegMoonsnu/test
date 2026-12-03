import {check, plain, readOwn} from '../utils/data.js';

export async function requestTablePage(request, params) {
  const {cursor,signal}=params;
  signal.throwIfAborted();
  const controller=new AbortController();
  let cancel,timer;
  const interrupted=new Promise((_,reject)=>{
    cancel=()=>{
      controller.abort(signal.reason);
      reject(signal.reason);
    };
    signal.addEventListener('abort',cancel,{once:true});
    timer=setTimeout(()=>{
      controller.abort(new Error('Список не ответил за 30 секунд. Повторите загрузку.'));
      reject(controller.signal.reason);
    },30000);
  });
  let page;
  try {
    page=await Promise.race([interrupted,Promise.resolve().then(()=>{
      controller.signal.throwIfAborted();
      return request({cursor,signal:controller.signal});
    })]);
  } catch (error) {
    signal.throwIfAborted();
    controller.signal.throwIfAborted();
    throw new Error('Не удалось получить данные списка. Повторите загрузку или обновите список.', {cause:error});
  } finally {
    clearTimeout(timer);
    signal.removeEventListener('abort',cancel);
  }
  signal.throwIfAborted();
  if(typeof page==='string') {
    const maxBytes=4*1024*1024;
    check(page.length<=maxBytes && new TextEncoder().encode(page).length<=maxBytes,
      'Ответ сервера превышает 4 МиБ. Уменьшите размер страницы.');
    try { page=JSON.parse(page); }
    catch { throw new Error('Сервер вернул ответ в неверном формате'); }
  }
  check(plain(page) && Array.isArray(page.rows) && page.rows.length<=2000 &&
    (page.nextCursor===null || (typeof page.nextCursor==='string' && page.nextCursor.length<=2048)),
    'Сервер вернул некорректную страницу списка');
  return page;
}

export async function* readPages(loadPage, total, signal) {
  const cursors = new Set();
  const ids = new Set();
  let cursor = null;
  do {
    signal.throwIfAborted();
    const page = await loadPage({cursor, signal});
    signal.throwIfAborted();
    check(plain(page) && Array.isArray(page.rows), 'Источник вернул некорректную страницу');
    const {rows, nextCursor} = page;
    check(ids.size + rows.length <= total, 'Источник вернул больше объектов, чем заявлено');
    for (let index = 0; index < rows.length; index++) {
      const row = readOwn(rows, index);
      check(plain(row), 'Строка страницы должна быть объектом');
      const uuid = readOwn(row, 'uuid');
      check(typeof uuid === 'string' && uuid.trim(), 'В строке страницы отсутствует UUID');
      check(!ids.has(uuid), 'В выборке повторяется UUID объекта');
      ids.add(uuid);
    }

    if (nextCursor === null) {
      check(ids.size === total, 'Источник завершил выдачу до получения всех объектов');
    } else {
      check(typeof nextCursor === 'string' && nextCursor && !cursors.has(nextCursor),
        'Источник вернул некорректный или повторный курсор');
      check(rows.length > 0 && ids.size < total, 'Курсор не соответствует размеру выборки');
      cursors.add(nextCursor);
    }

    yield rows;
    cursor = nextCursor;
  } while (cursor !== null);
}
