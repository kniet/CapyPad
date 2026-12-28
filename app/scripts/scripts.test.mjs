import assert from 'node:assert/strict';
import { readFileSync } from 'node:fs';
import { test } from 'node:test';
import { problemWith } from './check-web.mjs';
import { currentVersion, projectVersion, versionCode } from './version.mjs';

const read = (path) => readFileSync(new URL(`../${path}`, import.meta.url), 'utf8');
const pom = (version) => `<project>
  <parent><version>4.1.4</version></parent>
  <!-- <version>9.9.9</version> -->
  <version>${version}</version>
  <dependencies><dependency><version>2.2.0</version></dependency></dependencies>
</project>`;

test('the version is that of the project, not of its parent or a dependency', () => {
  assert.equal(projectVersion(pom('1.2.3')), '1.2.3');
  const parent = /<parent>[\s\S]*?<version>([^<]+)/.exec(read('../pom.xml'))[1];
  assert.notEqual(currentVersion(), parent);
});

test('a version that is not X.Y.Z is refused', () => {
  for (const version of ['1.2.3-SNAPSHOT', '1.2', '1.100.0', '1.0.100', '']) {
    assert.throws(() => projectVersion(pom(version)), /must be X\.Y\.Z/);
  }
});

test('the code grows with the version', () => {
  const codes = ['0.1.0', '0.1.1', '0.99.99', '1.0.0', '1.2.3', '2.0.0'].map(versionCode);
  assert.deepEqual(codes, [100, 101, 9999, 10000, 10203, 20000]);
});

test('no other file holds a version of its own', () => {
  assert.equal(JSON.parse(read('package.json')).version, '0.0.0');

  const gradle = read('android/app/build.gradle');
  assert.match(gradle, /pom\.xml/);
  assert.match(gradle, /versionName appVersionName\s/);
  assert.match(gradle, /versionCode appVersionCode\s/);

  // Placeholders: the iOS workflow passes the real ones to xcodebuild.
  const project = read('ios/App/App.xcodeproj/project.pbxproj');
  assert.deepEqual(
    new Set(project.match(/MARKETING_VERSION = .*;/g)),
    new Set(['MARKETING_VERSION = 0.0.0;']),
  );
  assert.deepEqual(
    new Set(project.match(/CURRENT_PROJECT_VERSION = .*;/g)),
    new Set(['CURRENT_PROJECT_VERSION = 0;']),
  );
  const plist = read('ios/App/App/Info.plist');
  assert.match(plist, /CFBundleShortVersionString<\/key>\s*<string>\$\(MARKETING_VERSION\)</);
  assert.match(plist, /CFBundleVersion<\/key>\s*<string>\$\(CURRENT_PROJECT_VERSION\)</);

  assert.doesNotMatch(read('src/app/settings/settings-page.ts'), /Capypad \d/);
});

test('the iOS project keeps the bundle ID of its certificate and the URL scheme of its Google client', () => {
  const project = read('ios/App/App.xcodeproj/project.pbxproj');
  const ids = new Set(project.match(/PRODUCT_BUNDLE_IDENTIFIER = .*;/g));
  assert.deepEqual(ids, new Set(['PRODUCT_BUNDLE_IDENTIFIER = net.sunrise600.moonstone8027;']));

  const client = /googleIosClientId: '([^']+)\.apps\.googleusercontent\.com'/.exec(
    read('src/environments/environment.ts'),
  )[1];
  assert.ok(
    read('ios/App/App/Info.plist').includes(
      `<string>com.googleusercontent.apps.${client}</string>`,
    ),
  );
});

test('web files with live reload or no public backend are not for a release', () => {
  const good = 'x="https://capypad.sigma-kuba.top"';
  assert.equal(problemWith(['', good], {}), null);
  assert.match(problemWith([good], { server: { url: 'http://192.0.2.1:4200' } }), /live reload/);
  assert.match(problemWith(['nothing'], {}), /public backend/);
});

test('every plugin but the keyboard, which is for iOS only, is part of the Android app', () => {
  const plugins = Object.keys(JSON.parse(read('package.json')).dependencies).filter((name) => {
    const { capacitor } = JSON.parse(read(`node_modules/${name}/package.json`));
    return capacitor?.android || capacitor?.ios;
  });
  const listed = /includePlugins: \[([^\]]*)\]/.exec(read('capacitor.config.ts'))[1];
  assert.deepEqual(
    [...listed.matchAll(/'([^']+)'/g)].map(([, name]) => name).sort(),
    plugins.filter((name) => name !== '@capacitor/keyboard').sort(),
  );
  // Committed on Windows, where `cap sync ios` cannot write it.
  const swift = read('ios/App/CapApp-SPM/Package.swift');
  for (const name of plugins) {
    assert.ok(swift.includes(`node_modules/${name}"`), name);
  }
});

test('nothing of the app leaves an Android phone in a backup, and no other app can join its task', () => {
  const manifest = read('android/app/src/main/AndroidManifest.xml');
  assert.match(manifest, /<application\s[^>]*android:allowBackup="false"/);
  assert.match(manifest, /android:dataExtractionRules="@xml\/data_extraction_rules"/);
  const [launcher] = manifest.match(/<activity\s[^>]*android:name="\.MainActivity"[^>]*>/);
  assert.match(launcher, /android:taskAffinity=""/);

  const rules = read('android/app/src/main/res/xml/data_extraction_rules.xml');
  for (const way of ['cloud-backup', 'device-transfer']) {
    const [, excluded] = new RegExp(`<${way}>([\\s\\S]*?)</${way}>`).exec(rules);
    assert.doesNotMatch(excluded, /<include/);
    for (const domain of ['root', 'file', 'database', 'sharedpref', 'external']) {
      assert.ok(excluded.includes(`<exclude domain="${domain}" path="." />`), `${way} ${domain}`);
      if (domain !== 'external') {
        assert.ok(excluded.includes(`<exclude domain="device_${domain}" path="." />`), domain);
      }
    }
  }
});

test('the colours the phone paints around the page are the backgrounds of the themes', () => {
  const styles = read('src/styles.scss');
  const colors = /THEME_COLORS[^{]*\{([^}]*)\}/.exec(read('src/app/ui/theme.service.ts'))[1];
  const themes = [...colors.matchAll(/(\w+): '(#\w+)'/g)];
  assert.equal(themes.length, 3);
  for (const [, theme, color] of themes) {
    const [, background] = new RegExp(`data-theme='${theme}'\\][^}]*?--bg: (#\\w+);`).exec(styles);
    assert.equal(color, background, theme);
  }
  // Until ThemeService has read the chosen theme.
  const [, fallback] = /name="theme-color" content="(#\w+)"/.exec(read('src/index.html'));
  assert.equal(fallback, themes.find(([, theme]) => theme === 'capy')[2]);
});
