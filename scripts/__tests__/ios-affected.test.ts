import assert from 'node:assert/strict';
import { execFileSync } from 'node:child_process';
import {
  mkdirSync,
  mkdtempSync,
  readFileSync,
  rmSync,
  writeFileSync,
} from 'node:fs';
import { tmpdir } from 'node:os';
import { dirname, join } from 'node:path';
import { test, type TestContext } from 'node:test';
import { changedFiles, iosAffected } from '../ios-affected.ts';
import { ROOT } from '../lib.ts';

const git = (cwd: string, ...args: string[]) =>
  execFileSync('git', args, { cwd, encoding: 'utf8' }).trim();

/** The variables that tie git to one repository, whatever folder it runs in. Git hooks get some. */
const REPOSITORY_VARIABLES = git(ROOT, 'rev-parse', '--local-env-vars').split(
  '\n'
);

/** Runs the rest of the test without the variables that tie git to a repository. */
function clearRepositoryVariables(t: TestContext) {
  const before = { ...process.env };
  t.after(() => Object.assign(process.env, before));
  for (const name of REPOSITORY_VARIABLES)
    Reflect.deleteProperty(process.env, name);
}

/**
 * A throwaway repository: one commit per `{path: text}` map; returns each commit's SHA. Only the
 * throwaway one is written to, also when the tests run in a git hook.
 */
function scratchRepo(
  t: TestContext,
  ...commits: Record<string, string | null>[]
): {
  dir: string;
  shas: string[];
} {
  clearRepositoryVariables(t);
  const dir = mkdtempSync(join(tmpdir(), 'ios-affected-'));
  t.after(() => {
    rmSync(dir, { recursive: true, force: true });
  });
  git(dir, 'init', '-q', '-b', 'main');
  git(dir, 'config', 'user.email', 'test@example.com');
  git(dir, 'config', 'user.name', 'test');
  git(dir, 'config', 'commit.gpgsign', 'false');
  const shas: string[] = [];
  for (const files of commits) {
    for (const [path, text] of Object.entries(files)) {
      if (text === null) {
        git(dir, 'rm', '-q', path);
      } else {
        mkdirSync(dirname(join(dir, path)), { recursive: true });
        writeFileSync(join(dir, path), text);
        git(dir, 'add', path);
      }
    }
    git(dir, 'commit', '-q', '--no-verify', '-m', 'c');
    shas.push(git(dir, 'rev-parse', 'HEAD'));
  }
  return { dir, shas };
}

await test('only documentation, Android and tooling changes skip the iOS build', () => {
  assert.equal(
    iosAffected([
      'README.md',
      'CONTRIBUTING.md',
      'docs/preview.jpg',
      'android/src/main/java/com/remotecompose/RemoteComposeViewManager.kt',
      'example/android/app/build.gradle',
      'example-expo/android/app/build.gradle',
      'tools/remote-compose-json/build.gradle.kts',
      'e2e/flows/host-values.yaml',
      '.github/dependabot.yml',
    ]),
    false
  );
});

await test('any file the iOS build may read runs it, including near misses', () => {
  for (const path of [
    'ios/HostValue.swift',
    'ios/RemoteComposeView.mm',
    'RemoteCompose.podspec',
    'src/index.tsx',
    'package.json',
    'yarn.lock',
    'example/ios/Podfile.lock',
    'example-expo/ios/Podfile', // only example-expo/android is irrelevant
    'example/README.md', // a turbo build:ios input; only top-level Markdown is skipped
    'ios/Tests/NOTES.md',
    'example/src/App.tsx',
    'example-shared/src/screens/Host.tsx',
    '.github/workflows/ci.yml', // a CI change must run the job it changes
    '.github/actions/setup/action.yml',
    'app.plugin.js',
    'turbo.json',
  ]) {
    assert.equal(iosAffected(['README.md', path]), true, path);
  }
});

await test('a scratch repository leaves the repository of a git hook alone', async (t) => {
  const { dir } = scratchRepo(t, { 'README.md': 'a' });
  const settings = join(dir, '.git', 'config');
  git(dir, 'config', 'user.name', 'the user');
  const snapshot = () => ({
    settings: readFileSync(settings, 'utf8'),
    head: git(dir, 'rev-parse', 'HEAD'),
    index: git(dir, 'ls-files', '--stage'),
    objects: git(dir, 'count-objects'),
  });
  const before = snapshot();
  const hook = {
    GIT_DIR: join(dir, '.git'),
    GIT_WORK_TREE: dir,
    GIT_INDEX_FILE: join(dir, '.git', 'index'),
    GIT_CONFIG: settings,
    GIT_OBJECT_DIRECTORY: join(dir, '.git', 'objects'),
  };

  for (const [name, value] of Object.entries(hook)) {
    process.env[name] = value;
    await t.test(name, (hookTest) => {
      scratchRepo(hookTest, { 'README.md': 'b' });
      assert.deepEqual(snapshot(), before);
    });
    assert.equal(process.env[name], value, 'given back after the test');
    Reflect.deleteProperty(process.env, name);
  }
});

await test('an empty change runs the build rather than skipping it', () => {
  assert.equal(iosAffected([]), true);
});

await test('no tracked file that turbo counts as a build:ios input is ever skipped', () => {
  // turbo.json build:ios: the example apps' own files except android/, plus these root paths.
  const turboInput =
    /^(example|example-expo)\/(?!android\/)|^(package\.json|yarn\.lock|app\.plugin\.js|react-native\.config\.js|[^/]+\.podspec)$|^(src|plugin|example-shared|ios)\//;
  const tracked = git(ROOT, 'ls-files').split('\n');
  const wronglySkipped = tracked.filter(
    (path) => turboInput.test(path) && !iosAffected([path])
  );
  assert.deepEqual(wronglySkipped, []);
});

await test('a real range: docs only skips, a moved iOS file and an iOS edit build', (t) => {
  const { dir, shas } = scratchRepo(
    t,
    { 'README.md': 'a', 'ios/fixture.json': '{}' },
    { 'README.md': 'b' }, // docs only
    { 'ios/fixture.json': null, 'docs/fixture.json': '{}' }, // moved out of ios/
    { 'ios/HostValue.swift': 'let x = 1' } // iOS edit
  );
  const [first, docs, moved, edit] = shas as [string, string, string, string];
  assert.deepEqual(changedFiles(first, docs, dir), ['README.md']);
  assert.equal(iosAffected(changedFiles(first, docs, dir) ?? []), false);
  const movedFiles = changedFiles(docs, moved, dir) ?? [];
  assert.ok(movedFiles.includes('ios/fixture.json'), movedFiles.join(','));
  assert.equal(iosAffected(movedFiles), true);
  assert.equal(iosAffected(changedFiles(moved, edit, dir) ?? []), true);
  assert.equal(changedFiles('0'.repeat(40), edit, dir), null);
});

await test('the CLI writes its decision to GITHUB_OUTPUT', (t) => {
  const { dir, shas } = scratchRepo(
    t,
    { 'README.md': 'a' },
    { 'README.md': 'b' }
  );
  const output = join(dir, 'github-output');
  writeFileSync(output, '');
  const run = (...args: string[]) =>
    execFileSync(
      process.execPath,
      [join(ROOT, 'scripts', 'ios-affected.ts'), ...args],
      {
        cwd: dir,
        encoding: 'utf8',
        env: { ...process.env, GITHUB_OUTPUT: output },
      }
    );
  assert.match(run(shas[0] ?? '', shas[1] ?? ''), /^ios=false \(1 files\)/);
  assert.match(run('0'.repeat(40), 'HEAD'), /^ios=true \(range/);
  assert.equal(readFileSync(output, 'utf8'), 'ios=false\nios=true\n');
});
