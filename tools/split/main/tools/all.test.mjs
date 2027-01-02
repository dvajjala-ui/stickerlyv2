// Runs all.mjs on made-up repositories in a temporary folder. Start it with: node --test tools/
import assert from 'node:assert/strict';
import { execFileSync, spawnSync } from 'node:child_process';
import { cpSync, existsSync, mkdirSync, mkdtempSync, readFileSync, rmSync, writeFileSync } from 'node:fs';
import { tmpdir } from 'node:os';
import { dirname, join } from 'node:path';
import { after, before, test } from 'node:test';
import { fileURLToPath, pathToFileURL } from 'node:url';

const HERE = dirname(fileURLToPath(import.meta.url));
const NAMES = ['stickerdock-app', 'stickerdock-site', 'stickerdock-admin', 'stickerdock-database', 'stickerdock-backend', 'stickerdock-factory', 'handNavigation'];
const RULES = '# Rules every service keeps\n\nWhy.\n\n## Content\n- One.\n';
let box;
let home;
let hub;

const git = (cwd, ...args) => execFileSync('git', ['-c', 'core.safecrlf=false', '-c', 'user.name=Test', '-c', 'user.email=test@example.invalid', ...args], { cwd, encoding: 'utf8' });
const put = (file, words) => {
  mkdirSync(dirname(file), { recursive: true });
  writeFileSync(file, words);
};
const read = (...path) => readFileSync(join(home, ...path), 'utf8').replaceAll('\r\n', '\n');
const all = (...args) => {
  const run = spawnSync(process.execPath, [join(home, 'tools', 'all.mjs'), ...args],
    { encoding: 'utf8', env: { ...process.env, STICKERDOCK_GIT: `${pathToFileURL(hub).href}/` } });
  return { code: run.status, out: run.stdout + run.stderr };
};
const commit = (repo, words) => {
  git(join(home, repo), 'add', '-A');
  git(join(home, repo), 'commit', '-q', '-m', words);
};

before(() => {
  box = mkdtempSync(join(tmpdir(), 'stickerdock-all-'));
  home = join(box, 'home');
  hub = join(box, 'hub');
  mkdirSync(hub, { recursive: true });
  put(join(home, '.gitignore'), '/stickerdock-*/\n/handNavigation/\n');
  cpSync(join(HERE, 'all.mjs'), join(home, 'tools', 'all.mjs'), { recursive: true });
  for (const name of NAMES) {
    const made = join(box, 'made', name);
    put(join(made, 'README.md'), `${name}\n`);
    if (name !== 'handNavigation') {
      put(join(made, 'contracts', 'RULES.md'), RULES);
      put(join(made, 'AGENTS.md'), `# ${name}\n\nIts own words.\n\n## Rules every service keeps\n\nWhy.\n\n### Content\n- One.\n`);
    }
    if (['stickerdock-app', 'stickerdock-site', 'stickerdock-database', 'stickerdock-factory'].includes(name)) {
      put(join(made, 'contracts', 'catalogue.json'), '{"fields": ["id"]}\n');
    }
    for (const file of ['contracts/catalogue.sample.json', 'contracts/account.json', 'contracts/admin-actions.json', 'docs/CONTENT_POLICY.md']) {
      if (name === 'stickerdock-database') put(join(made, file), 'x\n');
    }
    if (name === 'stickerdock-backend') {
      put(join(made, 'contracts', 'intake.json'), '{}\n');
      put(join(made, 'backend', 'supabase', 'functions', 'intake', 'lib.ts'), '// rules\n');
    }
    if (['stickerdock-database', 'stickerdock-factory'].includes(name)) put(join(made, 'backend', 'supabase', 'migrations', '1_core.sql'), 'create;\n');
    git(made, 'init', '-q', '-b', 'main');
    git(made, 'add', '-A');
    git(made, 'commit', '-q', '-m', 'first');
    git(box, 'clone', '-q', '--bare', made, join(hub, `${name}.git`));
  }
  git(home, 'init', '-q', '-b', 'main');
  git(home, 'add', '-A');
  git(home, 'commit', '-q', '-m', 'main');
});
after(() => rmSync(box, { recursive: true, force: true, maxRetries: 5 }));

test('get fetches what is missing, and only that', () => {
  assert.match(all('status').out, /stickerdock-app\s+not here/);
  const first = all('get');
  assert.equal(first.code, 0, first.out);
  for (const name of NAMES) assert.ok(existsSync(join(home, name, 'README.md')), name);
  assert.match(all('get').out, /All seven repositories are here/);
  assert.equal(git(home, 'status', '--porcelain'), '', 'the seven folders are no part of the main repository');
});

test('status counts open changes, commits to send and commits to fetch', () => {
  put(join(home, 'stickerdock-site', 'new.txt'), 'new\n');
  put(join(home, 'stickerdock-admin', 'README.md'), 'changed\n');
  commit('stickerdock-admin', 'a change');
  const other = join(box, 'other');
  git(box, 'clone', '-q', join(hub, 'stickerdock-app.git'), other);
  put(join(other, 'README.md'), 'from elsewhere\n');
  git(other, 'commit', '-q', '-am', 'from elsewhere');
  git(other, 'push', '-q');
  const { out } = all('status');
  assert.match(out, /stickerdock-site\s+main: 1 open change\n/);
  assert.match(out, /stickerdock-admin\s+main: no open changes, 1 commit to send\n/);
  assert.match(out, /stickerdock-app\s+main: no open changes, 1 commit to fetch\n/);
  assert.match(out, /this one \(main\)\s+main: no open changes, this branch is not on GitHub/);
});

test('pull moves forward and leaves a repository alone that has grown apart', () => {
  const mainRemote = join(hub, 'stickerdock-main.git');
  git(box, 'clone', '-q', '--bare', home, mainRemote);
  git(home, 'remote', 'add', 'origin', mainRemote);
  git(home, 'fetch', '-q', 'origin');
  git(home, 'branch', '--set-upstream-to=origin/main');
  const otherMain = join(box, 'other-main');
  git(box, 'clone', '-q', mainRemote, otherMain);
  put(join(otherMain, 'docs', 'ARCHITECTURE.md'), 'Updated architecture\n');
  git(otherMain, 'add', '-A');
  git(otherMain, 'commit', '-q', '-m', 'Update architecture');
  git(otherMain, 'push', '-q');
  git(join(home, 'stickerdock-admin'), 'reset', '-q', '--hard', 'HEAD~1');
  put(join(home, 'stickerdock-factory', 'mine.txt'), 'mine\n');
  commit('stickerdock-factory', 'mine');
  const other = join(box, 'other-factory');
  git(box, 'clone', '-q', join(hub, 'stickerdock-factory.git'), other);
  put(join(other, 'theirs.txt'), 'theirs\n');
  git(other, 'add', '-A');
  git(other, 'commit', '-q', '-m', 'theirs');
  git(other, 'push', '-q');
  const { code, out } = all('pull');
  assert.equal(code, 1);
  assert.match(out, /this one \(main\)\s+updated to /);
  assert.equal(read('docs', 'ARCHITECTURE.md'), 'Updated architecture\n');
  assert.match(out, /stickerdock-app\s+updated to /);
  assert.match(out, /stickerdock-database\s+already up to date/);
  assert.match(out, /stickerdock-factory\s+left as it is/);
  assert.equal(read('stickerdock-app', 'README.md'), 'from elsewhere\n');
  assert.ok(existsSync(join(home, 'stickerdock-factory', 'mine.txt')));
  git(join(home, 'stickerdock-factory'), 'reset', '-q', '--hard', 'origin/main');
});

test('share brings every copy to its owner\'s state, new files too, and keeps open changes', () => {
  assert.equal(all('share', '--check').code, 0);
  const database = join(home, 'stickerdock-database');
  put(join(database, 'contracts', 'catalogue.json'), '{"fields": ["id", "mood"]}\n');
  put(join(database, 'contracts', 'RULES.md'), `${RULES}\n## Credit\n- Two.\n`);
  put(join(database, 'backend', 'supabase', 'migrations', '2_more.sql'), 'alter;\n');
  put(join(home, 'stickerdock-site', 'contracts', 'catalogue.json'), '{"mine": true}\n');
  put(join(home, 'stickerdock-factory', 'backend', 'supabase', 'migrations', '0_old.sql'), 'old;\n');

  const check = all('share', '--check');
  assert.equal(check.code, 1);
  assert.match(check.out, /stickerdock-app\s+contracts\/catalogue\.json differs/);
  assert.equal(read('stickerdock-app', 'contracts', 'catalogue.json'), '{"fields": ["id"]}\n', 'a check changes nothing');

  const done = all('share');
  assert.equal(done.code, 1, 'one copy had open changes');
  assert.match(done.out, /stickerdock-site\s+contracts\/catalogue\.json has open changes and was left as it is/);
  assert.match(done.out, /0_old\.sql is not at its owner's any more/);
  assert.equal(read('stickerdock-site', 'contracts', 'catalogue.json'), '{"mine": true}\n');
  assert.equal(read('stickerdock-app', 'contracts', 'catalogue.json'), '{"fields": ["id", "mood"]}\n');
  assert.equal(read('stickerdock-factory', 'backend', 'supabase', 'migrations', '2_more.sql'), 'alter;\n');
  assert.ok(existsSync(join(home, 'stickerdock-factory', 'backend', 'supabase', 'migrations', '0_old.sql')), 'nothing is deleted');
  for (const name of NAMES.slice(0, 6)) {
    assert.equal(read(name, 'AGENTS.md'),
      `# ${name}\n\nIts own words.\n\n## Rules every service keeps\n\nWhy.\n\n### Content\n- One.\n\n### Credit\n- Two.\n`, name);
  }
  assert.ok(!existsSync(join(home, 'stickerdock-admin', 'contracts', 'catalogue.json')), 'nobody gets a file they did not hold');
});

test('an unknown command explains itself', () => {
  const { code, out } = all('publish');
  assert.equal(code, 2);
  assert.match(out, /get, status, pull, share/);
});
