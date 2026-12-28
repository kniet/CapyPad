/**
 * Refuses web files that must not reach a phone, for the iOS build; `checkWebAssets` in `android/app/build.gradle` is
 * the same check for Android. Usage: `node scripts/check-web.mjs <web folder> <capacitor.config.json>`.
 */
import { readdirSync, readFileSync } from 'node:fs';
import { join } from 'node:path';
import { argv } from 'node:process';
import { pathToFileURL } from 'node:url';

/** Why these files may not be released, or `null` when they may. */
export function problemWith(scripts, config) {
  if (config.server?.url) {
    return 'the config loads the app from a live reload server';
  }
  if (!scripts.some((script) => script.includes('https://capypad.sigma-kuba.top'))) {
    return 'the files do not know the public backend';
  }
  return null;
}

if (argv[1] && import.meta.url === pathToFileURL(argv[1]).href) {
  const [, , folder, configFile] = argv;
  const scripts = readdirSync(folder)
    .filter((name) => name.endsWith('.js'))
    .map((name) => readFileSync(join(folder, name), 'utf8'));
  const problem = problemWith(scripts, JSON.parse(readFileSync(configFile, 'utf8')));
  if (problem) {
    throw new Error(`Not for a release: ${problem}`);
  }
  console.log('The web files are fit for a release');
}
