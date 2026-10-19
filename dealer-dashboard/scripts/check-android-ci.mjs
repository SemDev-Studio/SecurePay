import { spawnSync } from 'node:child_process';
import { fileURLToPath } from 'node:url';

// The existing APK workflow publishes production update manifests even on PRs.
// Compile debug variants in dashboard CI until the reviewed workflow patch is
// applied. Never compile Android as a side effect of local dashboard checking.
if (process.env.GITHUB_ACTIONS !== 'true') process.exit(0);
const env = { ...process.env };
if (env.JAVA_HOME_17_X64) {
  env.JAVA_HOME = env.JAVA_HOME_17_X64;
  env.PATH = `${env.JAVA_HOME}/bin:${env.PATH}`;
}
for (const module of ['agent-app', 'customer-app']) {
  console.log(`::group::Compile ${module} debug variant (no publication)`);
  const result = spawnSync('bash', ['./gradlew', ':app:assembleDebug', '--no-daemon', '--stacktrace'], {
    cwd: fileURLToPath(new URL(`../../${module}/`, import.meta.url)),
    env,
    stdio: 'inherit'
  });
  console.log('::endgroup::');
  if (result.error) throw result.error;
  if (result.status !== 0) process.exit(result.status ?? 1);
}
