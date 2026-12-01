# APK Inspector — full project context

**Read this file first.** It is the complete handoff for the project: what the app is, how
every part works, every decision already made, the traps that cost time, and what is left
to do. With this file you can continue the work in a fresh conversation without re-reading
the code.

- **Project root:** `C:\Users\PROTECTT-118\AndroidStudioProjects\ApkInspector`
- **Application id / namespace:** `ai.protectt.apkinspector`
- **Current version:** `versionCode 2`, `versionName "1.1"`
- **Language / UI:** Kotlin + XML views (no Compose), Material 3, ViewBinding
- **minSdk 26 · targetSdk 35 · compileSdk 35 · AGP 8.9.1 · Gradle 8.13 · Kotlin 2.0.21 · JVM target 11**
- **Status:** debug + release build clean with zero compiler warnings; 8 JVM unit tests pass.
  The UI has **never been run on an emulator** by the assistant (none available on this
  machine) — everything visual is verified by build + code review only.

---

## 1. What the app does

An on-device APK explorer and decompiler. Nothing is uploaded; the app declares **no
INTERNET permission**.

Primary flow, in the order the user walks it:

```
APK  →  packages  →  classes  →  fields & methods  →  Java | smali
```

Screen by screen:

| Screen | Class | What it shows |
| --- | --- | --- |
| Landing | `ui/MainActivity` | Gradient hero, "Open an APK" (SAF picker), "Installed apps" bottom sheet, recents list, Settings/About in the toolbar. Also handles `VIEW`/`SEND` intents for `.apk`. |
| Installed apps sheet | `ui/MainActivity.showInstalledApps` | Tabs **User / System / All** with live counts; rows marked `system app` / `updated system app`; icons loaded lazily per row (`AppsAdapter` has an `LruCache`). |
| APK overview | `ui/ApkOverviewActivity` | Collapsing header (icon, label, package, version, min→target) + stat pills (classes, dex, files, size) + 6 tabs. |
| ├ Code | `ui/CodeFragment` | Package tree with breadcrumbs, class counts, search over all classes, "Synthetic hidden" filter. Single-child package chains collapse into one hop. |
| ├ Files | `ui/FilesFragment` | Unpacked ZIP tree, size + compression ratio, search. `.dex` opens the per-DEX class list. |
| ├ Info | `ui/InfoFragment` | Identity, SDK levels, flags, contents, file hashes (tap to copy), signing certificates. |
| ├ Manifest | `ui/ManifestFragment` | Decoded binary `AndroidManifest.xml`, highlighted. |
| ├ Permissions | `ui/PermissionsFragment` | Searchable permission list. |
| └ DEX | `ui/DexFragment` | One card per `classes*.dex`: version, class count, method refs vs the 65 536 limit, string/type/proto/field counts. |
| Per-DEX classes | `ui/DexClassesActivity` | Flat class list for one DEX, sort by name or method count, "Export all smali (.zip)". |
| Class | `ui/ClassActivity` | Tabs **Members / Java / Smali** over one `ClassViewModel`. |
| ├ Members | `ui/MembersFragment` | Header card (kind, modifiers, super, interfaces, source file, dex) + fields + methods with Java-style signatures and instruction counts. **Tap → jump in Java, long-press → jump in Smali.** |
| └ Java / Smali | `ui/SourceFragment` | Shared code viewer. |
| File viewer | `ui/FileViewerActivity` | Text / compiled-XML decoded, images previewed, everything else hex-dumped. |
| Settings | `ui/SettingsActivity` | Theme, Material You, code font size, wrap, line numbers, Java decompiler on/off, hide synthetic. |
| About | `ui/AboutActivity` | Version, what the app does, the internal pipeline, **Open source licences** dialog, privacy note. |

---

## 2. Architecture

### core/ — everything that touches an APK

| File | Role |
| --- | --- |
| `ApkOpener.kt` | Copies the picked APK into `cacheDir/current.apk`, unpacks **every** ZIP entry to `cacheDir/apk_work/`, builds the `ApkNode` tree, decodes the manifest, reads package info. Reports progress as `OpenProgress(stage, percent)`. Has a zip-slip guard (`sanitize()` + canonical-path check). |
| `ApkSession.kt` | Singleton holding the open APK: file, work dir, node tree, `ApkInfo`, icon, dex list. `clear()` also resets `IndexLoader`, `SmaliEngine` caches and `JavaDecompiler`. |
| `ApkInfoReader.kt` | `PackageManager.getPackageArchiveInfo` on the cached file for label/icon/version/SDK/permissions/signatures; falls back to regexing our own decoded manifest if the platform refuses the archive. Computes MD5/SHA-1/SHA-256 in one pass. |
| `AxmlDecoder.kt` | **Written from scratch.** Binary XML → indented text: string pool (UTF-8 and UTF-16), resource map, namespaces, start/end tag, CDATA, typed values (`dimension`, `fraction`, colours, refs). Used for the manifest and every compiled `res/*.xml`. |
| `AndroidAttrNames.kt` | Framework attribute-id → name table, used only when an APK's binary XML has no attribute-name strings (aapt2 `--optimize`). |
| `CodeIndex.kt` | The package tree. Reads only class_def tables from every DEX (cheap), builds `PackageDir` / `ClassRef`, sorts, measures. `detailOf(ref)` reads one class's fields/methods on demand and renders Java-ish signatures. `search()` ranks simple-name matches first. |
| `IndexLoader.kt` | Runs `CodeIndex.build` once per session on its own `CoroutineScope(SupervisorJob + Dispatchers.IO)`, exposes `StateFlow<State>` (Idle / Working / Ready / Failed) so the overview header and the Code tab both watch the same job. `@Synchronized ensure()`. |
| `SmaliEngine.kt` | DEX loading (`DexBackedDexFile`, LRU of 3), per-class smali, whole-DEX disassembly zipped for export, and a hand-rolled 112-byte DEX header parser. |
| `JavaDecompiler.kt` | Loads the APK into the Java engine once, then `javaFor(fqName, descriptor)`. **See §4 for the Android XML-parser fix.** Never required by anything else. |

### ui/

`MainActivity`, `ApkOverviewActivity`, `ClassActivity` (+ `ClassViewModel`), `CodeFragment`,
`FilesFragment`, `InfoFragment`, `ManifestFragment`, `PermissionsFragment`, `DexFragment`,
`MembersFragment`, `SourceFragment`, `DexClassesActivity`, `FileViewerActivity`,
`SettingsActivity`, `AboutActivity`, plus:

- `Rows.kt` — `ItemRowBinding.bindRow(...)`: **one row layout for every list in the app**
  (badge + title + subtitle + meta + trailing pill + chevron). This is what makes the
  screens look like one product. Use it for any new list.
- `Adapters.kt` — `RecentsAdapter`, `AppsAdapter`, `FilesAdapter`, `PermissionsAdapter`,
  `RowHolder`, `KindStyle` (badge letter + colour per class kind).
- `CodeAdapter.kt` / `CodeViewController.kt` — the code viewer: one RecyclerView row per
  source line (this is why 200 000-line dumps scroll), wrap toggle, line numbers, font
  size, find-in-file with next/previous, `focusLine`, `findLine`.

### util/

`Formatters` (bytes, counts, dates, SDK names, access flags, type→Java name, file-type
badges), `Highlighters` (`CodeColors` from theme attrs + `SmaliHighlighter`,
`JavaHighlighter`, `XmlHighlighter`, `PlainHighlighter`), `Prefs` (SharedPreferences +
recents JSON), `Errors` (turns raw exception text into readable, de-branded messages),
`Insets` (`padForSystemBars()` — required because targetSdk 35 forces edge-to-edge),
`Views` (dp/sp, show, clipboard, share, `saveToDownloads` via MediaStore).

### Dependencies (`app/build.gradle`)

AndroidX core/appcompat/activity/fragment/recyclerview/viewpager2/constraintlayout/
lifecycle, `core-splashscreen`, Material 1.12, coroutines 1.9,
`com.android.tools.smali:smali-baksmali:3.0.9` + `smali-dexlib2:3.0.9` (DEX + smali),
`io.github.skylot:jadx-core:1.5.6` + `jadx-dex-input:1.5.6` (Java), `slf4j-nop`,
`desugar_jdk_libs:2.1.3`, JUnit 4.13.2.

Global config that matters:

```gradle
configurations.configureEach {
    resolutionStrategy.force 'com.google.guava:guava:33.6.0-android'   // JRE flavour breaks on Android
    exclude group: 'com.beust', module: 'jcommander'                   // CLI-only dependency
}
packagingOptions { resources { pickFirsts += ['META-INF/services/jadx.api.plugins.JadxPlugin'] } }
```

---

## 3. Branding policy (important)

The product must read as **our own work**. Rules to keep following:

- **No engine or competitor names in anything a user sees**: no "jadx", "baksmali",
  "dexlib2", "MT Manager", "apktool" in strings, About, errors, dialogs or the README
  narrative. Say "the decompiler", "the disassembler", "the class indexer".
- `util/Errors.kt` strips internal package prefixes (`jadx.`, `com.android.tools.smali.`,
  `org.jf.`) out of any exception text before it reaches the UI, and maps
  `NoClassDefFoundError` / `OutOfMemoryError` / `StackOverflowError` to plain sentences.
  **Route every new user-visible error through `Errors.userMessage(t)`.**
- "Smali" itself is kept — it is the name of the bytecode format (like "Java"), not a product.
- **The one deliberate exception:** `About → Open source licences` lists the components and
  their licences. Apache-2.0 and BSD-3-Clause require those notices to ship with the
  binary; removing them would breach the licences. It is a normal dialog behind one row,
  not front-page text. **Do not delete it.**
- What genuinely cannot be hidden: the Gradle dependency coordinates in `app/build.gradle`,
  the `import jadx.api.…` lines in `core/JavaDecompiler.kt`, and library class names inside
  a stack trace if one ever escapes. Anyone reading the repo sees them; the *app* does not
  show them.

---

## 4. The bug that was fixed on 7 Sep 2026 (and how)

**Symptom:** every class's Java tab showed the error
`jadx.api.security.impl.JadxSecurity$SecureDBFHolder`.

**Cause:** the decompiler's default security profile builds a "secure"
`DocumentBuilderFactory` and calls
`setFeature("http://apache.org/xml/features/disallow-doctype-decl", …)` and four similar
features. Android's XML parser does not support them and throws
`ParserConfigurationException`, so the holder class's static initialiser fails →
`ExceptionInInitializerError`, then `NoClassDefFoundError` on every later touch. The XML
parser is used while *loading* the APK (manifest inspection), so the whole load failed even
with `isSkipResources = true`.

**Fix** (`core/JavaDecompiler.kt`): pass an explicit security object with the
`SECURE_XML_PARSER` flag removed and everything else on, and retry once with all flags off
if the first attempt still fails:

```kotlin
private fun relaxedSecurity(): JadxSecurity {
    val flags = EnumSet.noneOf(JadxSecurityFlag::class.java)
    flags.addAll(JadxSecurityFlag.all())
    flags.remove(JadxSecurityFlag.SECURE_XML_PARSER)
    return JadxSecurity(flags)
}
```

**Proof:** `app/src/test/java/.../DecompilerSecurityTest.kt` installs a fake
`DocumentBuilderFactory` that behaves like Android's (works, but throws on every
`setFeature`) via the `javax.xml.parsers.DocumentBuilderFactory` system property, then
asserts: the default profile reproduces the exact failure chain
(`ExceptionInInitializerError → "Fail to build secure XML DocumentBuilderFactory" →
"Unrecognized feature: …disallow-doctype-decl"`), the shipped profile parses XML fine, and
a full load + decompile succeeds with that parser installed.

---

## 5. Traps already hit — do not rediscover these

1. **Gradle cannot start in this sandbox** without
   `JAVA_TOOL_OPTIONS="-Djdk.net.unixdomain.tmpdir=C:/Temp"`. Java 17's selector pipe uses
   an AF_UNIX socket that fails here (`IOException: Unable to establish loopback
   connection`). Android Studio itself is fine. Always build with:
   ```bash
   JAVA_TOOL_OPTIONS="-Djdk.net.unixdomain.tmpdir=C:/Temp" ./gradlew assembleDebug
   ```
2. **`local.properties` must use forward slashes**: `sdk.dir=C:/Users/.../Android/Sdk`.
   Single backslashes are eaten by the properties parser and AGP fails with
   "The filename, directory name, or volume label syntax is incorrect".
3. **`com.android.tools.smali:*` lives on Google's Maven**, not Maven Central. `google()`
   is already in `settings.gradle`.
4. **`$` inside Kotlin string literals** silently becomes a template. Any literal
   containing `$$` (R8 lambda names) must be built from char codes — see
   `CodeFragment.DD` and `MembersFragment.DOLLAR` — or written as `\u0024` in a *raw*
   string for regexes (`util/Highlighters.kt`).
5. **`""""…""""`** (raw string ending in a quote) is ambiguous; the string regexes in
   `Highlighters.kt` use escaped normal strings instead.
6. **minSdk is 26** because both engines call `java.nio.file`. Do not lower it.
7. **Guava must be the `-android` flavour** (forced in `build.gradle`); the `-jre` one uses
   APIs Android does not have.
8. **`ServiceLoader`** is how the DEX input plugin is found, so `META-INF/services/...` must
   stay in the packaged APK and `minifyEnabled` stays `false` for release.
9. **Two fragments in one ViewPager2 both register an `OnBackPressedCallback`**
   (`CodeFragment`, `FilesFragment`). They must enable it only while resumed —
   `syncBackCallback()` + `onResume`/`onPause` — otherwise back navigates the invisible tab.
10. **Package-chain collapsing must not run on "back"**, or back gets stuck bouncing into
    the collapsed child. `CodeFragment.open(node, collapse = false)` for back and crumbs.
11. **targetSdk 35 forces edge-to-edge**; every activity calls `padForSystemBars()`.
12. Some `/system/priv-app` APKs are unreadable by a normal app — `MainActivity`
    checks `canRead()` and explains instead of failing.

---

## 6. Tests

`./gradlew testDebugUnitTest` (build the debug APK first — the tests inspect it):

| Test | Proves |
| --- | --- |
| `CoreSmokeTest.decodesBinaryManifest` | `AxmlDecoder` turns a real binary manifest into correct XML |
| `CoreSmokeTest.decodesEveryCompiledResourceXml` | 400 compiled `res/*.xml` decode with 0 failures |
| `CoreSmokeTest.disassemblesFirstClass` | DEX header parse, class listing, smali output |
| `CodeEngineTest.buildsPackageTreeAndMembers` | 9 dex → 12 000+ classes indexed, tree total matches flat list, member signatures render as Java |
| `CodeEngineTest.memberJumpNeedlesResolveInBothPanes` | every method's jump target is findable in **both** the smali and Java text |
| `CodeEngineTest.decompilesJavaSource` | end-to-end Java decompilation |
| `DecompilerSecurityTest` (3 tests) | the Android XML-parser bug and its fix (§4) |

Point them at another APK with `-Dsample.apk=/path/to/other.apk`.

---

## 7. Known gaps / next steps

- **Never run on a device by the assistant.** Visual polish, scroll behaviour under the
  collapsing app bar, and on-device decompiler performance still need a human pass.
- **`resources.arsc` is not parsed**, so manifest resource references print as
  `@0x7f10002a`. Writing an ARSC parser would resolve them to real names and also give a
  resources browser.
- **Release APK is unsigned.** Add a `signingConfigs` block + `bundleRelease` before Play.
- No screenshots in the README yet (`docs/shot-*.png` placeholders).
- Memory on very large APKs: decompiling loads the whole APK into the engine. `largeHeap`
  is on and failures are caught, but a streaming/lazy mode would be better.
- Possible additions: string/constant search across a DEX, cross-references ("find usages"),
  bookmarks, a resources tab, dark-mode code themes, method-level diffing between two APKs.

---

## 8. How to work on this in a new chat

Say something like:

> Read `CONTEXT.md` in `C:\Users\PROTECTT-118\AndroidStudioProjects\ApkInspector`, then
> <task>.

Conventions worth keeping: Kotlin + XML views, one `bindRow` for lists, all user-visible
error text through `Errors`, no engine names in the UI, background work on
`Dispatchers.IO` with a `StateFlow` for progress, and a unit test for anything that can be
tested without a device.
