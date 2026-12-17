const test = require('node:test');
const assert = require('node:assert/strict');
const { mkdtempSync, rmSync } = require('node:fs');
const { tmpdir } = require('node:os');
const { join } = require('node:path');
const { spawnSync } = require('node:child_process');

test('Bluetooth widget session follows FYT metadata, playback and connection changes', () => {
  const output = mkdtempSync(join(tmpdir(), 'dashphonic-playback-'));
  const javaTool = name => process.env.JAVA_HOME ? join(process.env.JAVA_HOME, 'bin', name) : name;
  try {
    const build = spawnSync(javaTool('javac'), ['--release', '17', '-d', output,
      'app/src/main/java/app/sidewave/BluetoothPlayback.java',
      'tests/java/app/sidewave/BluetoothPlaybackTest.java'], { encoding: 'utf8' });
    assert.equal(build.status, 0, build.error?.message || build.stderr);
    const run = spawnSync(javaTool('java'), ['-ea', '-cp', output, 'app.sidewave.BluetoothPlaybackTest'], { encoding: 'utf8' });
    assert.equal(run.status, 0, run.error?.message || run.stderr);
  } finally {
    rmSync(output, { recursive: true, force: true });
  }
});
