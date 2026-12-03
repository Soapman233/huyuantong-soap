const { test } = require('node:test');
const assert = require('node:assert/strict');
const fs = require('node:fs');
const path = require('node:path');
const vm = require('node:vm');
const root = path.join(__dirname, '..');
const source = fs.readFileSync(path.join(root, 'app/src/main/assets/web/bridge.js'), 'utf8');
const appSource = fs.readFileSync(path.join(root, 'app/src/main/assets/web/app.js'), 'utf8');
function harness(window) {
  const context = vm.createContext({ window });
  vm.runInContext(source, context);
  vm.runInContext(appSource.slice(0, appSource.indexOf('  function toast')) +
    'window.test = { api, native, pending: () => Object.keys(waiting).length + Object.keys(waiting2).length }; })();', context);
  return window;
}
test('Android retains separate data and native transports', async () => {
  const calls = [];
  const w = harness({ Android: { api(...args) { calls.push(['data', ...args]); } }, Native: { api(...args) { calls.push(['native', ...args]); } } });
  const data = w.test.api('/timetable', {refresh: true});
  const native = w.test.native('/pinWidget', {});
  assert.deepEqual(calls[0].slice(0, 3), ['data', '/timetable', '{"refresh":true}']);
  assert.equal(calls[1][0], 'native');
  w.__api(calls[1][3], {ok:true, data: {opened:true}});
  w.__api(calls[0][3], '{"ok":true,"data":{"slots":[]}}');
  assert.equal((await data).slots.length, 0);
  assert.equal((await native).opened, true);
  assert.equal(w.test.pending(), 0);
});
test('iOS sends versioned objects and matches out-of-order replies', async () => {
  const calls = [];
  const w = harness({webkit: {messageHandlers: {campus: {postMessage(x) {calls.push(x);}}}}});
  const a = w.test.api('/status', {}), b = w.test.api('/timetable', {});
  assert.equal(calls[0].version, 1); assert.equal(calls[0].channel, 'data');
  w.__api(calls[1].id, {ok:true,data: {slots:[]}});
  w.__api(calls[0].id, {ok:true,data: {bound:false,offlineDemo:true}});
  assert.equal((await a).offlineDemo, true); assert.equal((await b).slots.length, 0);
  w.__api('unknown', {ok:true});
  assert.equal(w.test.pending(), 0);
});
test('native unsupported replies reject instead of pretending success', async () => {
  let message;
  const w = harness({webkit:{messageHandlers:{campus:{postMessage(x){message=x;}}}}});
  const result = w.test.native('/pinWidget', {});
  w.__api(message.id, {ok:false,kind:'unsupported',error:'Not implemented'});
  await assert.rejects(result, e => e.kind === 'unsupported');
  assert.equal(w.test.pending(), 0);
});
test('missing or throwing transport never leaves a pending request', async () => {
  for (const window of [{}, {Android:{api(){throw new Error('failed');}}}]) {
    const w = harness(window);
    await assert.rejects(w.test.api('/status', {}));
    assert.equal(w.test.pending(), 0);
  }
});
test('malformed response rejects and clears its request', async () => {
  let id;
  const w = harness({Android:{api(p,b,i){id=i;}}});
  const promise = w.test.api('/status'); w.__api(id, '{broken');
  await assert.rejects(promise); assert.equal(w.test.pending(), 0);
});
test('fixture is a clearly marked offline account with valid period and week ranges', () => {
  const fixture = JSON.parse(fs.readFileSync(path.join(root, 'shared/fixtures/offline-timetable.json'), 'utf8'));
  assert.equal(fixture.schemaVersion, 1); assert.equal(fixture.status.bound, false);
  assert.equal(fixture.status.offlineDemo, true);
  assert.ok(fixture.timetable.slots.length > 0);
  for (const slot of fixture.timetable.slots) {
    assert.ok(slot.weekday >= 1 && slot.weekday <= 7);
    assert.ok(slot.start >= 1 && slot.end <= 12 && slot.start <= slot.end);
    assert.ok(slot.weeks.every(w => w >= 1 && w <= fixture.status.termWeeks));
  }
});
