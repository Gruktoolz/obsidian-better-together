// Tests of the pure parts of obsidian-users.gs (what a notice or a rule is for, how an error is grouped).
// Run: node tools/google-apps-script/test_users.js
const assert = require('assert');
const fs = require('fs');
const path = require('path');
const vm = require('vm');

const context = vm.createContext({
  console, Date, Math, Number, String, Array, Object, JSON, RegExp,
  Utilities: {
    DigestAlgorithm: { MD5: 'MD5' }, Charset: { UTF_8: 'UTF_8' },
    computeDigest: (algorithm, text) => Array.from(require('crypto').createHash('md5').update(text).digest()).map((b) => (b > 127 ? b - 256 : b)),
  },
});
vm.runInContext(fs.readFileSync(path.join(__dirname, 'obsidian-users.gs'), 'utf8'), context);
const run = (code) => vm.runInContext(code, context);

// ---- error signatures: the parts that change are gone, so equal errors group
const sig = (e, x) => run(`errorSignature_(${JSON.stringify(e)}, ${JSON.stringify(x || '')})`);
assert.strictEqual(
  sig('[00:01:35] [Render thread/ERROR]: Obsidian crashed: item models: DecodeError("invalid resource identifier")'),
  sig('[10:05:46] [Render thread/ERROR]: Obsidian crashed: item models: DecodeError("invalid resource identifier")'),
);
assert.ok(sig('[20:18:12] [unnamed/ERROR]: Caught previously unhandled exception in thread Render thread: panicked at /home/u/.cargo/registry/src/x/wgpu-30.0.1/src/backend/wgpu_core.rs:1414:26:').includes('wgpu_core.rs:#:#'));
assert.strictEqual(sig('', 'not_responding'), 'cierre: not_responding');
assert.strictEqual(sig('', 'user_requested'), '');
assert.strictEqual(sig('', 'exit_unmatched'), '');
assert.ok(!sig('id 8efb3647-5c69-4b20-8d2f-93c9f07fca98 failed at 0x7f12ab').match(/8efb3647|7f12ab/));
assert.strictEqual(run('errorKey_("a").length'), 12);
assert.notStrictEqual(run('errorKey_("a")'), run('errorKey_("b")'));

// ---- how a report's exit counts in the summary
assert.strictEqual(run('exitColumn_("normal_exit")'), 7);
assert.strictEqual(run('exitColumn_("user_requested")'), 7);
assert.strictEqual(run('exitColumn_("not_responding")'), 8);
assert.strictEqual(run('exitColumn_("low_memory")'), 9);
assert.strictEqual(run('exitColumn_("native_crash")'), 10);
assert.strictEqual(run('exitColumn_("exit_unmatched")'), 13);
assert.strictEqual(run('exitColumn_("something_new")'), 14);

// ---- sets
assert.strictEqual(run('addToSet_("a, b", "b", 5)'), 'a, b');
assert.strictEqual(run('addToSet_("a, b", "c", 5)'), 'a, b, c');
assert.strictEqual(run('addToSet_("a, b", "c", 2)'), 'a, b');
assert.deepStrictEqual(Array.from(run('splitList_(" A, b ,,C ")')), ['a', 'b', 'c']);

// ---- which notices a player gets
const ID = '8efb3647-5c69-4b20-8d2f-93c9f07fca98';
const who = { id: ID, model: '2109119dg', gpu: 'adreno (tm) 642l', version: '0.7.0-beta.2', tags: ['probador'] };
const now = new Date('2026-12-11T12:00:00Z');
const notice = (over) => {
  const row = new Array(20).fill('');
  Object.assign(row, { 0: 'n1', 1: 'SI', 4: 'Hola', 5: 'Texto' }, over);
  return row;
};
const fits = (row) => run(`noticeFits_(${JSON.stringify(row)}.map((v, i) => (i === 2 || i === 3) && v ? new Date(v) : v), ${JSON.stringify(who)}, new Date("${now.toISOString()}"))`);
assert.strictEqual(fits(notice({})), true, 'for everyone');
assert.strictEqual(fits(notice({ 1: 'NO' })), false, 'inactive');
assert.strictEqual(fits(notice({ 2: '2026-12-12T00:00:00Z' })), false, 'not yet');
assert.strictEqual(fits(notice({ 3: '2026-12-10T00:00:00Z' })), false, 'expired');
assert.strictEqual(fits(notice({ 13: '2109119DG, otro' })), true, 'model in list');
assert.strictEqual(fits(notice({ 13: 'otro' })), false, 'model not in list');
assert.strictEqual(fits(notice({ 14: 'Adreno' })), true, 'gpu contains');
assert.strictEqual(fits(notice({ 14: 'Mali' })), false, 'gpu does not contain');
assert.strictEqual(fits(notice({ 15: '0.7.0-beta.1' })), false, 'other version');
assert.strictEqual(fits(notice({ 16: ID + ',' + '11111111-1111-1111-1111-111111111111' })), true, 'by id');
assert.strictEqual(fits(notice({ 16: '11111111-1111-1111-1111-111111111111' })), false, 'other id');
assert.strictEqual(fits(notice({ 17: 'probador' })), true, 'by tag');
assert.strictEqual(fits(notice({ 17: 'otro' })), false, 'other tag');

// ---- a notice as the launcher gets it: only https links, at most three buttons
const json = JSON.parse(run(`JSON.stringify(noticeToJson_(${JSON.stringify(notice({
  6: 'http://x/img.png', 7: 'Abrir', 8: 'https://a.example/x', 9: 'Mal', 10: 'http://b.example', 11: 'Discord', 12: 'https://discord.gg/x', 19: 'NO', 18: 7,
}))}))`));
assert.strictEqual(json.image, '');
assert.deepStrictEqual(json.buttons.map((b) => b.text), ['Abrir', 'Discord']);
assert.strictEqual(json.dismissible, false);
assert.strictEqual(json.priority, 7);

console.log('obsidian-users.gs: todo bien');
