/**
 * The version of the project, read from its only home, `pom.xml` in the repo root. Prints it for a build that cannot
 * read the file itself: `node scripts/version.mjs name` gives 1.2.3, `node scripts/version.mjs code` gives 10203.
 */
import { readFileSync } from 'node:fs';
import { argv } from 'node:process';
import { pathToFileURL } from 'node:url';

const POM = new URL('../../pom.xml', import.meta.url);

/** The version of the project itself, not the one of its parent or of a dependency. */
export function projectVersion(pom) {
  const own = pom
    .replace(/<!--[\s\S]*?-->/g, '')
    .replace(/<(parent|dependencies|dependencyManagement|build|profiles)>[\s\S]*?<\/\1>/g, '');
  const version = /<version>([^<]*)<\/version>/.exec(own)?.[1].trim();
  if (!/^\d+\.\d{1,2}\.\d{1,2}$/.test(version ?? '')) {
    throw new Error(
      `The version in pom.xml must be X.Y.Z with Y and Z below 100, not "${version}"`,
    );
  }
  return version;
}

/** 1.2.3 becomes 10203: grows with every version, as Android and iOS want. `app/build.gradle` counts the same. */
export function versionCode(version) {
  const [major, minor, patch] = version.split('.').map(Number);
  return major * 10_000 + minor * 100 + patch;
}

export function currentVersion() {
  return projectVersion(readFileSync(POM, 'utf8'));
}

if (argv[1] && import.meta.url === pathToFileURL(argv[1]).href) {
  const version = currentVersion();
  if (argv[2] !== 'name' && argv[2] !== 'code') {
    throw new Error('Usage: version.mjs name|code');
  }
  console.log(argv[2] === 'name' ? version : versionCode(version));
}
