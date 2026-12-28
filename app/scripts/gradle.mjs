/** Runs the Gradle wrapper of the Android project with the given tasks, the same way on Windows and elsewhere. */
import { spawnSync } from 'node:child_process';
import { argv, exit, platform } from 'node:process';
import { fileURLToPath } from 'node:url';

const windows = platform === 'win32';
const { status } = spawnSync(windows ? '.\\gradlew.bat' : './gradlew', argv.slice(2), {
  cwd: fileURLToPath(new URL('../android', import.meta.url)),
  shell: windows,
  stdio: 'inherit',
});
exit(status ?? 1);
