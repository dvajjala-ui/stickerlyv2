// One command for all of StickerDock's repositories. They stand side by side in this folder, and each stays a repository of its own.
//
//   node tools/all.mjs get              fetch every repository that is missing here
//   node tools/all.mjs status           branch, open changes, and what is not sent or not fetched yet
//   node tools/all.mjs pull             bring all up to date; one that can't simply move forward is left as it is
//   node tools/all.mjs share            copy contracts and other shared files from their owner to everybody who holds a copy
//   node tools/all.mjs share --check    only say which copies differ
//
// It never sends anything to GitHub, never commits, and never deletes a file.
import { spawn } from 'node:child_process';
import { existsSync, readFileSync, readdirSync, statSync, writeFileSync } from 'node:fs';
import { dirname, join, resolve } from 'node:path';
import { fileURLToPath } from 'node:url';

const HOME = resolve(dirname(fileURLToPath(import.meta.url)), '..');
const GITHUB = process.env.STICKERDOCK_GIT ?? 'https://github.com/dvajjala-ui/';
const DATABASE = 'stickerdock-database';
const BACKEND = 'stickerdock-backend';
const REPOS = ['stickerdock-app', 'stickerdock-site', 'stickerdock-admin', DATABASE, BACKEND, 'stickerdock-factory', 'handNavigation'];

// Who owns which shared file. A path that ends in / is a whole folder. Whoever already has the file or folder holds a copy.
const SHARED = {
  [DATABASE]: ['contracts/RULES.md', 'contracts/catalogue.json', 'contracts/catalogue.sample.json', 'contracts/account.json',
    'contracts/admin-actions.json', 'docs/CONTENT_POLICY.md', 'backend/supabase/migrations/'],
  [BACKEND]: ['contracts/intake.json', 'backend/supabase/functions/intake/lib.ts'],
};
// The shared rules also stand at the end of every service's AGENTS.md, one heading deeper.
const RULES = '\n## Rules every service keeps';

const at = (repo, ...path) => join(HOME, repo, ...path);
const isRepo = (repo) => existsSync(at(repo, '.git'));
const text = (file) => readFileSync(file, 'utf8').replaceAll('\r\n', '\n');
const label = (repo) => (repo === '.' ? 'this one (main)' : repo);

function git(cwd, ...args) {
  return new Promise((done) => {
    const run = spawn('git', args, { cwd, windowsHide: true });
    let out = '';
    let err = '';
    run.stdout.on('data', (part) => (out += part));
    run.stderr.on('data', (part) => (err += part));
    run.on('error', (error) => done({ ok: false, out: '', err: error.message }));
    run.on('close', (code) => done({ ok: code === 0, out: out.trim(), err: err.trim() }));
  });
}

const some = (count, one, many = `${one}s`) => `${count} ${count === 1 ? one : many}`;
const say = (repo, words) => console.log(`${label(repo).padEnd(22)} ${words}`);

async function get() {
  const missing = REPOS.filter((repo) => !isRepo(repo));
  if (!missing.length) console.log('All seven repositories are here.');
  const results = await Promise.all(missing.map(async (repo) => {
    const made = await git(HOME, 'clone', '--quiet', `${GITHUB}${repo}.git`, repo);
    say(repo, made.ok ? 'fetched' : `not fetched: ${made.err.split('\n').pop()}`);
    return made.ok;
  }));
  return results.every(Boolean);
}

async function status() {
  const lines = await Promise.all(['.', ...REPOS].map(async (repo) => {
    if (!isRepo(repo)) return [repo, 'not here. Run: node tools/all.mjs get'];
    const fetched = await git(at(repo), 'fetch', '--quiet');
    const branch = (await git(at(repo), 'branch', '--show-current')).out || 'no branch';
    const open = (await git(at(repo), 'status', '--porcelain')).out.split('\n').filter(Boolean).length;
    const apart = await git(at(repo), 'rev-list', '--left-right', '--count', 'HEAD...@{upstream}');
    const words = [open ? `${some(open, 'open change')}` : 'no open changes'];
    if (apart.ok) {
      const [ahead, behind] = apart.out.split(/\s+/).map(Number);
      if (ahead) words.push(`${some(ahead, 'commit')} to send`);
      if (behind) words.push(`${some(behind, 'commit')} to fetch`);
    } else {
      words.push('this branch is not on GitHub');
    }
    if (!fetched.ok) words.push('GitHub was not reached');
    return [repo, `${branch}: ${words.join(', ')}`];
  }));
  for (const [repo, words] of lines) say(repo, words);
  return true;
}

async function pull() {
  const results = await Promise.all(['.', ...REPOS].filter(isRepo).map(async (repo) => {
    const before = (await git(at(repo), 'rev-parse', 'HEAD')).out;
    const pulled = await git(at(repo), 'pull', '--ff-only', '--quiet');
    const after = (await git(at(repo), 'rev-parse', 'HEAD')).out;
    if (pulled.ok) return [repo, before === after ? 'already up to date' : `updated to ${after.slice(0, 7)}`, true];
    return [repo, `left as it is: ${pulled.err.split('\n')[0]}`, false];
  }));
  for (const [repo, words] of results) say(repo, words);
  return results.every(([, , ok]) => ok);
}

/** Every file of a folder, with its path below that folder. */
function below(folder) {
  return readdirSync(folder, { recursive: true }).map((name) => String(name).replaceAll('\\', '/'))
    .filter((name) => statSync(join(folder, name)).isFile());
}

/** [file, wanted text] for each shared file that a repository holds, besides the owner. Reports files only the copy has. */
function* copies(only) {
  for (const [owner, paths] of Object.entries(SHARED)) {
    if (!isRepo(owner)) throw new Error(`${owner} is not here. Run: node tools/all.mjs get`);
    for (const path of paths) {
      for (const repo of ['.', ...REPOS].filter((name) => name !== owner && isRepo(name) && existsSync(at(name, path)))) {
        if (!path.endsWith('/')) {
          yield [repo, path, text(at(owner, path))];
          continue;
        }
        const wanted = below(at(owner, path));
        for (const name of wanted) yield [repo, path + name, text(at(owner, path, name))];
        for (const name of below(at(repo, path))) if (!wanted.includes(name)) only(repo, path + name);
      }
    }
  }
  const rules = text(at(DATABASE, 'contracts/RULES.md')).replaceAll('\n## ', '\n### ').replace('# Rules every', '## Rules every');
  for (const repo of REPOS.filter((name) => isRepo(name) && existsSync(at(name, 'AGENTS.md')))) {
    const guide = text(at(repo, 'AGENTS.md'));
    if (guide.includes(RULES)) yield [repo, 'AGENTS.md', `${guide.slice(0, guide.indexOf(RULES) + 1)}${rules.trimEnd()}\n`];
  }
}

async function share(checkOnly) {
  let differ = 0;
  let left = 0;
  const only = (repo, file) => say(repo, `${file} is not at its owner's any more. Look at it yourself`);
  for (const [repo, file, wanted] of copies(only)) {
    const target = at(repo, file);
    if (existsSync(target) && text(target) === wanted) continue;
    differ += 1;
    if (checkOnly) {
      say(repo, `${file} differs`);
    } else if ((await git(at(repo), 'status', '--porcelain', '--', file)).out) {
      left += 1;
      say(repo, `${file} has open changes and was left as it is`);
    } else {
      writeFileSync(target, wanted);
      say(repo, `${file} is up to date now`);
    }
  }
  if (!differ) console.log('Every copy is the same as its original.');
  else if (!checkOnly) console.log('Now run the tests of these repositories and commit there.');
  return checkOnly ? differ === 0 : left === 0;
}

const commands = { get, status, pull, share: () => share(process.argv.includes('--check')) };
const command = commands[process.argv[2]];
if (!command) {
  console.log('Use one of: get, status, pull, share, share --check');
  process.exitCode = 2;
} else {
  try {
    if (!(await command())) process.exitCode = 1;
  } catch (error) {
    console.error(error.message);
    process.exitCode = 1;
  }
}
