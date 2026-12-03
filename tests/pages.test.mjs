import assert from 'node:assert/strict';
import test from 'node:test';
import {config} from '../src/core/config.js';
import {Session} from '../src/core/session.js';

const row = uuid => ({uuid});

test('Пустой список имеет точный итог и сохраняет объявленные колонки', async () => {
  const session = new Session();
  const result = await session.loadPaged({
    total: 0,
    loadPage({cursor}) {
      assert.equal(cursor, null);
      return {rows: [], nextCursor: null};
    }
  }, config({columns: [{code: 'dueAt', title: 'Срок', type: 'date'}]}));
  assert.equal(result.count, 0);
  assert.equal(result.columns[0].title, 'Срок');
  assert.equal(result.columns[0].type, 'date');
});

for (const [name, total, pages, message] of [
  ['оборванная выборка', 2, [{rows: [row('a')], nextCursor: null}], /до получения всех/],
  ['дубли объектов', 2, [
    {rows: [row('a')], nextCursor: 'second'},
    {rows: [row('a')], nextCursor: null}
  ], /повторяется UUID/],
  ['цикл курсоров', 3, [
    {rows: [row('a')], nextCursor: 'second'},
    {rows: [row('b')], nextCursor: 'second'}
  ], /повторный курсор/],
  ['лишние объекты', 1, [{rows: [row('a'), row('b')], nextCursor: null}], /больше объектов/]
]) {
  test('Источник страниц отклоняет ' + name, async () => {
    const session = new Session();
    await assert.rejects(session.loadPaged({total, loadPage: () => pages.shift()}, config()), message);
    session.dispose();
  });
}

test('Закрытие отчёта отменяет запрос очередной страницы', async () => {
  const session = new Session();
  let markStarted;
  const started = new Promise(resolve => { markStarted = resolve; });
  const loading = session.loadPaged({
    total: 2,
    loadPage({cursor, signal}) {
      if (cursor === null) return {rows: [row('a')], nextCursor: 'second'};
      markStarted();
      return new Promise((resolve, reject) => {
        signal.addEventListener('abort', () => reject(signal.reason), {once: true});
      });
    }
  }, config());
  await started;
  session.dispose();
  await assert.rejects(loading, {name: 'AbortError'});
});
